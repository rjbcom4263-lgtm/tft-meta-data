#!/usr/bin/env python3
"""TFT 메타 도우미 자료 수집기.

한국 서버 챌린저·그랜드마스터의 최근 랭크 게임을 라이엇 공식 API로 모아
docs/stats.json (메타 통계와 랭킹표)을 만들어요.

- 라이엇 API 키는 환경 변수 RIOT_API_KEY 에서만 읽어요. 파일에 적지 마세요.
- 개인용 키 한도(1초 20번, 2분 100번)보다 조금 낮게 천천히 불러요.
- 외부 라이브러리 없이 파이썬 3.9 이상 기본 기능만 써요.
"""
import datetime
import gzip
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter, defaultdict, deque

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DOCS = os.path.join(ROOT, "docs")
DATA = os.path.join(ROOT, "data")

PLATFORM = os.environ.get("RIOT_PLATFORM_URL", "https://kr.api.riotgames.com")
REGION = os.environ.get("RIOT_REGION_URL", "https://asia.api.riotgames.com")
KEY = os.environ.get("RIOT_API_KEY", "").strip()

N_PLAYERS = int(os.environ.get("N_PLAYERS", "80"))      # 게임을 모을 상위 플레이어 수
N_LADDER = int(os.environ.get("N_LADDER", "100"))       # 랭킹표에 보여 줄 사람 수
MAX_NEW = int(os.environ.get("MAX_NEW", "400"))         # 한 번에 새로 받을 게임 수
TIME_BUDGET = int(os.environ.get("TIME_BUDGET", "2400"))  # 초 (기본 40분)
KEEP_DAYS = int(os.environ.get("KEEP_DAYS", "7"))
KEEP_MAX = int(os.environ.get("KEEP_MAX", "4000"))
RANKED = 1100

START = time.time()


def log(*a):
    print(*a, flush=True)


# ---------- 호출 속도 제한 ----------
class Limiter:
    def __init__(self, rules):
        self.rules = [(n, w, deque()) for n, w in rules]

    def wait(self):
        while True:
            now = time.time()
            sleep = 0
            for n, w, q in self.rules:
                while q and now - q[0] >= w:
                    q.popleft()
                if len(q) >= n:
                    sleep = max(sleep, w - (now - q[0]) + 0.05)
            if sleep <= 0:
                for _, _, q in self.rules:
                    q.append(now)
                return
            time.sleep(sleep)


LIM = Limiter([(18, 1.0), (95, 120.0)])


class RiotError(Exception):
    def __init__(self, code):
        super().__init__(code)
        self.code = code


def riot(base, path, params=None, tries=4):
    url = base + path + ("?" + urllib.parse.urlencode(params) if params else "")
    for attempt in range(tries):
        LIM.wait()
        req = urllib.request.Request(url, headers={"X-Riot-Token": KEY, "Accept": "application/json",
                                                   "User-Agent": "tft-meta-data-collector"})
        try:
            with urllib.request.urlopen(req, timeout=20) as r:
                return json.loads(r.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            if e.code == 429:
                wait = int(e.headers.get("Retry-After") or 10)
                log(f"  429 한도 초과, {wait}초 쉬어요")
                time.sleep(wait + 1)
                continue
            if e.code in (500, 502, 503, 504):
                time.sleep(2 + attempt * 3)
                continue
            raise RiotError(e.code)
        except (urllib.error.URLError, TimeoutError):
            time.sleep(2 + attempt * 3)
    raise RiotError(0)


def out_of_time():
    return time.time() - START > TIME_BUDGET


# ---------- 이름 맞추기 ----------
def nz(s):
    return re.sub(r"[^a-z0-9]", "", str(s or "").lower())


def strip(s):
    # TFT19_Vayne, TFT_Item_X, Set19_X 처럼 앞에 붙은 것과, DA_KSante19 처럼 세트 번호가 붙은 것 모두 떼요
    s = re.sub(r"^(TFT\d*|DA)_?(Item_|Augment_)?", "", str(s or ""), flags=re.I)
    return re.sub(r"^Set\d+_", "", s, flags=re.I)


def load_meta():
    with open(os.path.join(DOCS, "meta.json"), encoding="utf-8") as f:
        m = json.load(f)["data"]
    umap = {}
    for k in m["U"]:
        umap[nz(k)] = k
        umap[nz(m.get("UEN", {}).get(k, k))] = k
    comps = []
    for d in m["D"]:
        units = set(d["u"].split())
        carries = {c[0] for c in d["c"]}
        comps.append((d["n"], units | carries, carries))
    return m, umap, comps


def unit_key(umap, cid):
    base = strip(cid)
    nodigit = re.sub(r"\d+", "", base).strip("_")   # Akali_TrueDamage19 -> Akali_TrueDamage, 19_Ahri -> Ahri
    for cand in (base, nodigit, nodigit.split("_")[0]):  # Seraphine19_Indie -> Seraphine
        k = umap.get(nz(cand))
        if k:
            return k
    return None


# ---------- 파일 ----------
def read_json(path, default):
    try:
        if path.endswith(".gz"):
            with gzip.open(path, "rt", encoding="utf-8") as f:
                return json.load(f)
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def write_json(path, obj, gz=False):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = path + ".tmp"
    if gz:
        with gzip.open(tmp, "wt", encoding="utf-8") as f:
            json.dump(obj, f, ensure_ascii=False, separators=(",", ":"))
    else:
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(obj, f, ensure_ascii=False, separators=(",", ":"))
    os.replace(tmp, path)


def clean_txt(s, n=40):
    # 앱이 '<' '>' 가 든 글자를 거부하므로 미리 빼요.
    return re.sub(r"[<>\x00-\x1f]", "", str(s or ""))[:n]


def game_ver(v):
    m = re.search(r"(\d+)\.(\d+)", str(v or ""))
    return f"{m.group(1)}.{m.group(2)}" if m else ""


def ver_key(v):
    try:
        a, b = v.split(".")
        return (int(a), int(b))
    except ValueError:
        return (0, 0)


# ---------- 1. 랭킹 ----------
def ladder_entries():
    out = []
    for tier, path in (("CHALLENGER", "/tft/league/v1/challenger"), ("GRANDMASTER", "/tft/league/v1/grandmaster")):
        try:
            lg = riot(PLATFORM, path, {"queue": "RANKED_TFT"})
        except RiotError as e:
            if e.code in (401, 403):
                raise
            log(f"  {tier} 목록을 못 받았어요 ({e.code})")
            continue
        for e in lg.get("entries", []):
            e["tier"] = tier
            out.append(e)
    out.sort(key=lambda e: (e["tier"] != "CHALLENGER", -int(e.get("leaguePoints", 0))))
    return out


def fill_puuids(entries, cache):
    """오래된 응답처럼 puuid 가 없으면 소환사 ID로 찾아요."""
    s2p = cache.setdefault("s2p", {})
    for e in entries:
        if e.get("puuid"):
            continue
        sid = e.get("summonerId")
        if not sid:
            continue
        if sid not in s2p and not out_of_time():
            try:
                s2p[sid] = riot(PLATFORM, f"/tft/summoner/v1/summoners/{urllib.parse.quote(sid)}")["puuid"]
            except RiotError:
                continue
        if sid in s2p:
            e["puuid"] = s2p[sid]


def riot_names(entries, cache):
    names = cache.setdefault("names", {})
    now = time.time()
    for e in entries:
        p = e.get("puuid")
        if not p:
            continue
        old = names.get(p)
        if old and now - old.get("at", 0) < 3 * 86400:
            continue
        if out_of_time():
            break
        try:
            a = riot(REGION, f"/riot/account/v1/accounts/by-puuid/{urllib.parse.quote(p)}")
            names[p] = {"n": f"{a.get('gameName', '')}#{a.get('tagLine', '')}", "at": now}
        except RiotError as err:
            if err.code in (401, 403):
                raise
    return names


# ---------- 2. 게임 모으기 ----------
def compact(m):
    i = m.get("info", {})
    ps = []
    for p in i.get("participants", []):
        units = [[u.get("character_id", ""), u.get("tier", 1), list(u.get("itemNames") or [])] for u in p.get("units", [])]
        traits = [[t.get("name", ""), t.get("num_units", 0), t.get("style", 0), t.get("tier_current", 0)]
                  for t in p.get("traits", []) if t.get("tier_current", 0) > 0]
        row = [p.get("placement", 8), p.get("level", 0), units, traits]
        augs = p.get("augments") or []
        if augs:
            row.append([str(a) for a in augs])
        ps.append(row)
    return {"id": m.get("metadata", {}).get("match_id", ""), "t": i.get("game_datetime", 0),
            "gv": game_ver(i.get("game_version")), "set": i.get("tft_set_number", 0),
            "q": i.get("queue_id", 0), "p": ps}


def collect_matches(players, store):
    have = {m["id"] for m in store}
    since = int(time.time()) - KEEP_DAYS * 86400
    new_ids = []
    for e in players:
        if out_of_time():
            break
        try:
            ids = riot(REGION, f"/tft/match/v1/matches/by-puuid/{urllib.parse.quote(e['puuid'])}/ids",
                       {"count": 20, "startTime": since})
        except RiotError as err:
            if err.code in (401, 403):
                raise
            continue
        for mid in ids:
            if mid not in have and mid not in new_ids:
                new_ids.append(mid)
    log(f"  새 게임 후보 {len(new_ids)}개")
    got = 0
    for mid in new_ids[:MAX_NEW]:
        if out_of_time():
            log("  시간이 다 돼서 여기까지만 받아요")
            break
        try:
            m = riot(REGION, f"/tft/match/v1/matches/{urllib.parse.quote(mid)}")
        except RiotError as err:
            if err.code in (401, 403):
                raise
            continue
        if got == 0:
            # 확인용: 게임 기록에 증강 칸과 게임 버전이 어떻게 오는지 한 번만 남겨요.
            i = m.get("info", {})
            p0 = (i.get("participants") or [{}])[0]
            log(f"  [확인] game_version={i.get('game_version')!r} 참가자 칸={sorted(p0.keys())}")
            log(f"  [확인] 증강 {'있음' if p0.get('augments') else '없음'}: {p0.get('augments')!r}")
        c = compact(m)
        if c["q"] == RANKED and c["p"]:
            store.append(c)
            got += 1
    log(f"  랭크 게임 {got}개를 새로 모았어요")
    return store


def prune(store):
    if not store:
        return store
    newest_set = max(m.get("set", 0) for m in store)
    store = [m for m in store if m.get("set", 0) == newest_set]
    vers = Counter(m["gv"] for m in store if m["gv"])
    if vers:
        newest = max(vers, key=ver_key)
        # 새 패치 게임이 50판 이상 모이면 이전 패치 게임은 빼요.
        if vers[newest] >= 50:
            store = [m for m in store if m["gv"] == newest]
    cut = (time.time() - KEEP_DAYS * 86400) * 1000
    store = [m for m in store if m["t"] >= cut]
    store.sort(key=lambda m: m["t"], reverse=True)
    return store[:KEEP_MAX]


# ---------- 3. 통계 ----------
class Acc:
    __slots__ = ("g", "s", "t4", "w")

    def __init__(self):
        self.g = self.s = self.t4 = self.w = 0

    def add(self, pl):
        self.g += 1
        self.s += pl
        self.t4 += pl <= 4
        self.w += pl == 1

    def row(self, boards, **kw):
        r = dict(kw)
        r.update(games=self.g, pick=round(self.g / boards, 4) if boards else 0, avg=round(self.s / self.g, 3),
                 top4=round(self.t4 / self.g, 4), win=round(self.w / self.g, 4))
        return r


def assign_comp(keys, comps):
    best, score = "기타", 0.0
    for name, need, carries in comps:
        if not carries & keys:
            continue
        ov = len(need & keys) / len(need)
        if ov >= 0.6 and ov > score:
            best, score = name, ov
    return best


def aggregate(store, umap, comps):
    boards = 0
    comp, combo, units, items = defaultdict(Acc), defaultdict(Acc), defaultdict(Acc), defaultdict(Acc)
    combo_units = defaultdict(Counter)
    unit_items = defaultdict(lambda: defaultdict(Acc))
    for m in store:
        for pl, _lv, us, trs, *_ in m["p"]:
            boards += 1
            keys = {k for k in (unit_key(umap, u[0]) for u in us) if k}
            comp[assign_comp(keys, comps)].add(pl)
            top = sorted(trs, key=lambda t: (-t[2], -t[1]))[:2]
            if top:
                sig = tuple(sorted((t[0], t[3]) for t in top))
                combo[sig].add(pl)
                for t in top:
                    combo_units[(sig, t[0])][t[1]] += 1
            seen_u, seen_i = set(), set()
            for cid, _tier, its in us:
                if cid not in seen_u:
                    seen_u.add(cid)
                    units[cid].add(pl)
                for it in set(its):
                    unit_items[cid][it].add(pl)
                    if it not in seen_i:
                        seen_i.add(it)
                        items[it].add(pl)
    out = {"boards": boards}
    out["comps"] = sorted((a.row(boards, n=n) for n, a in comp.items()), key=lambda r: r["avg"])
    cb = []
    for sig, a in combo.items():
        if a.g < 3:
            continue
        t = [[name, combo_units[(sig, name)].most_common(1)[0][0]] for name, _ in sig]
        t.sort(key=lambda x: -x[1])
        cb.append(a.row(boards, t=t))
    cb.sort(key=lambda r: -r["games"])
    out["combos"] = cb[:60]
    ur = []
    for cid, a in units.items():
        its = sorted(((it, b) for it, b in unit_items[cid].items()), key=lambda x: -x[1].g)
        top = [[it, b.g, round(b.s / b.g, 3)] for it, b in its[:5] if b.g >= max(3, a.g * 0.03)]
        ur.append(a.row(boards, id=cid, items=top))
    ur.sort(key=lambda r: -r["games"])
    out["units"] = ur[:120]
    ir = [a.row(boards, id=it) for it, a in items.items()]
    ir.sort(key=lambda r: -r["games"])
    out["items"] = ir[:120]
    return out


def fresh_enough(hours=5.5):
    """docs/stats.json 이 최근에 만들어졌으면 True."""
    try:
        with open(os.path.join(ROOT, "docs", "stats.json"), encoding="utf-8") as f:
            up = json.load(f).get("updated", "")
        t = datetime.datetime.fromisoformat(up.replace("Z", "+00:00"))
        if t.tzinfo is None:
            t = t.replace(tzinfo=datetime.timezone.utc)
        return (datetime.datetime.now(datetime.timezone.utc) - t).total_seconds() < hours * 3600
    except Exception:
        return False


def write_insights(meta, store, comps, updated=None):
    """앱용 확장 통계(docs/stats2.json)와 흐름 기록(docs/history.json). 실패해도 기존 통계는 그대로 올려요."""
    try:
        import insights
        updated = updated or time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
        hist_path = os.path.join(DOCS, "history.json")
        history = read_json(hist_path, [])
        umap = load_meta()[1]
        img_path = os.path.join(DATA, "images.json")

        def images(raw_by_app):
            import images as im
            out, rng, cache = im.resolve(raw_by_app, read_json(img_path, {}), log)
            write_json(img_path, cache)
            ko = getattr(im.resolve, "ko", {})
            log(f"  [그림] {len(out)}/{len(raw_by_app)}개 찾음, 사거리 {len(rng)}개, 공식 이름 {len(ko)}개")
            return {"img": out, "range": rng, "ko": ko}

        mt = None
        if os.environ.get("METATFT", "1") != "0":
            import metatft
            mt = metatft.fetch(os.environ.get("TFT_SET", "TFTSet19"), log)
        st2, history = insights.build(store, meta, lambda c: unit_key(umap, c), assign_comp, comps,
                                      history, updated, images=images, mt=mt, log=log)
        if os.environ.get("METATFT", "1") != "0":
            import metatft
            at = metatft.aug_tiers(meta.get("AUG", []), log)
            if at:
                st2["aug_tiers"], st2["aug_src"] = at, "metatft"
            ea = metatft.early(lambda c: unit_key(umap, c), os.environ.get("TFT_SET", "TFTSet19"), log)
            if ea:
                st2["early"] = ea
        write_json(os.path.join(DOCS, "stats2.json"), st2)
        try:
            import teamcode
            teamcode.build(os.path.join(DOCS, "teamcodes.json"), lambda c: unit_key(umap, c),
                           os.environ.get("TFT_SET", "TFTSet19"), log)
        except Exception as e:  # noqa: BLE001
            log(f"  [팀 코드] 만들지 못했어요: {e!r}")
        try:
            import images as im
            im.augment_list(os.path.join(DOCS, "augments.json"), log)
        except Exception as e:  # noqa: BLE001
            log(f"  [증강 목록] 만들지 못했어요: {e!r}")
        write_json(hist_path, history)
        log(f"  앱 통계: 덱 {len(st2['comps'])}개, 시너지 {len(st2['traits'])}개, 증강 {len(st2['augments'])}개")
        if st2["unmatched_traits"]:
            log(f"  [확인] 이름을 못 맞춘 시너지: {st2['unmatched_traits']}")
    except Exception as e:  # noqa: BLE001
        log(f"  앱 통계를 만들지 못했어요: {e!r}")
        print(f"::warning::앱 통계(stats2.json)를 만들지 못했어요: {e!r}")


def main():
    if not KEY:
        # 키가 아직 없으면 실패(빨간 X) 대신 조용히 끝내요. 키를 넣으면 다음 정각 실행부터 모아요.
        log("RIOT_API_KEY 가 아직 없어요. 저장소 Settings > Secrets and variables > Actions 에 넣으면 다음 실행부터 모아요.")
        print("::notice::RIOT_API_KEY 가 아직 없어서 이번에는 건너뛰었어요.")
        return 0
    if os.environ.get("GITHUB_EVENT_NAME") == "schedule" and fresh_enough():
        log("통계가 6시간 안에 갱신돼서 이번 정각 실행은 건너뛰어요.")
        return 0
    meta, umap, comps = load_meta()
    cache = read_json(os.path.join(DATA, "cache.json"), {})
    store = read_json(os.path.join(DATA, "matches.json.gz"), [])
    try:
        log("1. 챌린저·그랜드마스터 목록을 받아요")
        entries = ladder_entries()
        fill_puuids(entries[:max(N_PLAYERS, N_LADDER)], cache)
        log(f"  {len(entries)}명")
        log("2. 랭킹표 이름을 받아요")
        names = riot_names(entries[:N_LADDER], cache)
        log("3. 최근 게임을 모아요")
        players = [e for e in entries if e.get("puuid")][:N_PLAYERS]
        store = collect_matches(players, store)
    except RiotError as e:
        if e.code in (401, 403):
            log(f"라이엇 API 키가 거부됐어요 ({e.code}). 키가 만료됐거나 잘못됐어요. 새 키로 저장소 비밀 값을 바꿔 주세요.")
            # 키 내용은 남기지 않고 모양만 알려 줘요 (붙여 넣기 실수 찾기용)
            shape = re.sub(r"[A-Za-z0-9]", "x", KEY)
            log(f"  [키 모양] RGAPI- 로 시작: {KEY.startswith('RGAPI-')}, 글자 수: {len(KEY)} (정상은 42), "
                f"따옴표/공백/= 포함: {any(c in KEY for c in chr(34) + chr(39) + ' =')}, 모양: {shape[:6]}…")
            # 라이엇 키가 없어도 MetaTFT 덱은 새로 받아서 올려요
            log("  덱 목록은 MetaTFT 자료로 새로 만들어요")
            write_insights(meta, store, comps)
            return 3
        raise
    store = prune(store)
    write_json(os.path.join(DATA, "matches.json.gz"), store, gz=True)
    write_json(os.path.join(DATA, "cache.json"), cache)
    st = aggregate(store, umap, comps)
    write_insights(meta, store, comps)
    gv = Counter(m["gv"] for m in store).most_common(1)
    ladder = []
    for r, e in enumerate(entries[:N_LADDER], 1):
        nm = names.get(e.get("puuid", ""), {}).get("n", "")
        ladder.append({"r": r, "name": clean_txt(nm), "tier": e["tier"], "lp": int(e.get("leaguePoints", 0)),
                       "w": int(e.get("wins", 0)), "l": int(e.get("losses", 0))})
    stats = {"v": 1, "updated": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "region": "KR",
             "pool": "챌린저·그랜드마스터", "gv": gv[0][0] if gv else "", "meta": meta["INFO"]["ver"],
             "matches": len(store), "players": len(players), "boards": st["boards"],
             "comps": st["comps"], "combos": st["combos"], "units": st["units"], "items": st["items"],
             "ladder": ladder}
    # 이름과 아이디 글자 정리
    for k in ("combos",):
        for r in stats[k]:
            r["t"] = [[clean_txt(a, 60), b] for a, b in r["t"]]
    for k in ("units", "items"):
        for r in stats[k]:
            r["id"] = clean_txt(r["id"], 80)
            for it in r.get("items", []):
                it[0] = clean_txt(it[0], 80)
    write_json(os.path.join(DOCS, "stats.json"), stats)
    log(f"끝: 게임 {len(store)}판, 덱 {len(stats['comps'])}개, 랭킹 {len(ladder)}명")
    return 0


if __name__ == "__main__":
    sys.exit(main())
