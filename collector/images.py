"""챔피언·아이템·시너지 그림 주소 찾기.

라이엇 공식 Data Dragon(tft-champion/tft-item/tft-trait.json)에서 먼저 찾고,
없으면 CommunityDragon(cdragon/tft/ko_kr.json)에서 찾아요. 그림 파일을 저장소에 받지는 않고 주소만 남겨요.
결과는 data/images.json 에 하루 동안 저장해 두고 다시 써요.
"""
import json
import re
import time
import urllib.request

DD = "https://ddragon.leagueoflegends.com"
CD = "https://raw.communitydragon.org/latest"
UA = {"User-Agent": "tft-meta-data-collector"}


def get(url, timeout=60):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read().decode("utf-8"))


def key(s):
    return re.sub(r"[^a-z0-9]", "", str(s or "").lower())


NAMES = {}   # 라이엇 원래 id(정리한 키) -> 공식 한국어 이름 (아이템·시너지)


def from_ddragon(log):
    out = {}
    ver = get(f"{DD}/api/versions.json")[0]
    for kind in ("tft-champion", "tft-item", "tft-trait"):
        try:
            data = get(f"{DD}/cdn/{ver}/data/ko_KR/{kind}.json").get("data", {})
        except Exception as e:  # noqa: BLE001
            log(f"  [그림] Data Dragon {kind} 실패: {e!r}")
            continue
        for k, v in data.items():
            if kind != "tft-champion" and v.get("name"):
                for name in (v.get("id"), k.rsplit("/", 1)[-1]):
                    if name:
                        NAMES.setdefault(key(name), v["name"])
            img = (v.get("image") or {}).get("full")
            if not img:
                continue
            url = f"{DD}/cdn/{ver}/img/{(v.get('image') or {}).get('group') or kind}/{img}"
            for name in (v.get("id"), k.rsplit("/", 1)[-1]):
                if name:
                    out.setdefault(key(name), url)
    log(f"  [그림] Data Dragon {ver}: {len(out)}개")
    return out


def cd_url(path):
    if not path:
        return None
    p = path.lower().replace(".tex", ".png").replace(".dds", ".png")
    return f"{CD}/game/{p}"


RANGES = {}   # 챔피언 사거리 (CommunityDragon), 배치판 자동 배치에 써요


def from_cdragon(log):
    out = {}
    d = get(f"{CD}/cdragon/tft/ko_kr.json", timeout=120)
    for it in d.get("items", []):
        u = cd_url(it.get("icon"))
        if u and it.get("apiName"):
            out.setdefault(key(it["apiName"]), u)
    for s in (d.get("sets") or {}).values():
        for c in s.get("champions", []):
            u = cd_url(c.get("squareIcon") or c.get("tileIcon") or c.get("icon"))
            if u and c.get("apiName"):
                out.setdefault(key(c["apiName"]), u)
            rng = (c.get("stats") or {}).get("range")
            if c.get("apiName") and isinstance(rng, (int, float)):
                RANGES.setdefault(key(c["apiName"]), rng)
        for t in s.get("traits", []):
            u = cd_url(t.get("icon"))
            if u and t.get("apiName"):
                out.setdefault(key(t["apiName"]), u)
    log(f"  [그림] CommunityDragon: {len(out)}개")
    return out


def resolve(raw_by_app, cached, log, max_age=86400):
    """raw_by_app: {앱 id: 라이엇 원래 id} -> ({앱 id: 그림 주소}, {앱 id: 사거리}, 저장할 캐시)"""
    now = time.time()
    table = cached.get("table") if cached and now - cached.get("at", 0) < max_age else None
    ranges = (cached or {}).get("range") or {}
    if not table:
        table = {}
        RANGES.clear()
        NAMES.clear()
        for fn in (from_ddragon, from_cdragon):
            try:
                for k, v in fn(log).items():
                    table.setdefault(k, v)
            except Exception as e:  # noqa: BLE001
                log(f"  [그림] {fn.__name__} 실패: {e!r}")
        if not table and cached and cached.get("table"):
            table = cached["table"]          # 둘 다 실패하면 예전 표를 그대로 써요
        if RANGES:
            ranges = dict(RANGES)
        names = dict(NAMES) or (cached or {}).get("names") or {}
        cached = {"at": now if table else 0, "table": table, "range": ranges, "names": names}
    out, rng = {}, {}
    ko = {}
    names = (cached or {}).get("names") or {}
    for app_id, raw in raw_by_app.items():
        if key(raw) in names:
            ko[app_id] = names[key(raw)]
        cands = [raw, re.sub(r"Radiant$|_Radiant$", "", raw)]
        for c in cands:
            u = table.get(key(c))
            if u:
                out[app_id] = u
                break
        if key(raw) in ranges:
            rng[app_id] = ranges[key(raw)]
    resolve.ko = ko        # 공식 한국어 이름 (collect.py 가 꺼내 써요)
    return out, rng, cached


def clean_desc(t):
    t = re.sub(r"<br\s*/?>", " ", str(t or ""))
    t = re.sub(r"<[^>]+>", "", t)
    t = re.sub(r"@[^@]*@", "?", t)          # 숫자 자리표시(@Value@)는 게임에서 숫자로 바뀌어요
    return re.sub(r"\s+", " ", t).strip()


def augment_list(path, log, max_age=20 * 3600):
    """게임에 나오는 증강 전체 이름·설명·그림(Data Dragon ko_KR). 등급표에 없는 증강도 화면에서 알아보려고 써요.
    결과는 docs/augments.json 에 두고, 하루에 한 번쯤만 새로 받아요."""
    try:
        with open(path, encoding="utf-8") as f:
            old = json.load(f)
        if time.time() - old.get("t", 0) < max_age:
            return old
    except Exception:  # noqa: BLE001
        old = None
    try:
        ver = get(f"{DD}/api/versions.json")[0]
        data = get(f"{DD}/cdn/{ver}/data/ko_KR/tft-augments.json").get("data", {})
    except Exception as e:  # noqa: BLE001
        log(f"  [증강 목록] Data Dragon 실패: {e!r}")
        return old
    seen, rows = set(), []
    for k, v in sorted(data.items()):
        name = (v.get("name") or "").strip()
        if not name or name in seen:
            continue
        seen.add(name)
        img = (v.get("image") or {}).get("full")
        url = f"{DD}/cdn/{ver}/img/{(v.get('image') or {}).get('group') or 'tft-augment'}/{img}" if img else ""
        rows.append([name, clean_desc(v.get("description")), url])
    out = {"t": int(time.time()), "ver": ver, "a": rows}
    with open(path, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    log(f"  [증강 목록] Data Dragon {ver}: {len(rows)}개")
    return out
