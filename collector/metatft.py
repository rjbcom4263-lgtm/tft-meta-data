"""MetaTFT 공개 자료로 덱 목록 만들기.

MetaTFT(metatft.com)가 전 세계 다이아 이상 게임을 묶어 둔 덱(클러스터)을 받아서
앱의 덱 모양(stats2.json 의 comps)으로 바꿔요. 우리가 모은 게임(수백 판)보다 훨씬 많은
판(수십만 판)으로 만든 덱이라 구성·티어가 안정적이에요.

쓰는 주소 (모두 공개, 로그인 없음)
- tft-comps-api/comps_data            덱 목록·이름·아이템 빌드·운영(Fast 8 등)
- tft-comps-api/comps_stats           다이아 이상 최근 3일 등수 분포
- tft-comps-api/comp_options          레벨(칸 수)마다 가장 많이 쓴 배치
- tft-comps-api/comp_augment_tiers    덱마다 추천 증강
- tft-comps-api/comp_details          유닛 등장률·별·마지막 레벨 (덱마다 한 번)
받지 못하면 None 을 돌려주고, 앱은 우리가 모은 게임으로 만든 덱을 그대로 써요.
"""
import json
import re
import time
import urllib.request
from collections import defaultdict

API = "https://api-hc.metatft.com/tft-comps-api"
DD = "https://ddragon.leagueoflegends.com"
UA = {"User-Agent": "tft-meta-data-collector"}
RANKS = "CHALLENGER,DIAMOND,GRANDMASTER,MASTER"
MIN_PICK = 0.002      # 다이아 이상 판의 0.2% 미만인 덱은 빼요
TIER_PICK = 0.003     # 0.3% 미만이면 티어 없음(-)
TIER_CUTS = (("S", 4.35), ("A", 4.55), ("B", 4.75), ("C", 5.0))


def get(url, timeout=90):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read().decode("utf-8"))


def fetch(set_name, log):
    """-> 원자료 dict 또는 None"""
    try:
        cd = get(f"{API}/comps_data?queue=1100")
        data = cd["results"]["data"]
        cid = data.get("cluster_id") or cd.get("cluster_id") or ""
        if cd.get("tft_set") and cd["tft_set"] != set_name:
            log(f"  [MetaTFT] 시즌이 달라요({cd['tft_set']} != {set_name}). 쓰지 않아요")
            return None
        cid = cid or str(next(iter(data["cluster_details"])))[:3]
        cs = get(f"{API}/comps_stats?queue=1100&patch=current&days=3&rank={RANKS}&permit_filter_adjustment=true")
        co = get(f"{API}/comp_options?cluster_id={cid}")
        try:
            cat = get(f"{API}/comp_augment_tiers").get("results", {})
        except Exception:  # noqa: BLE001
            cat = {}
        raw = {"cid": cid, "cd": data, "cs": cs, "co": co.get("results", {}).get("options", {}), "cat": cat,
               "det": {}, "aug": {}}
        try:
            ver = get(f"{DD}/api/versions.json")[0]
            aug = get(f"{DD}/cdn/{ver}/data/ko_KR/tft-augments.json").get("data", {})
            raw["aug"] = {k.rsplit("/", 1)[-1]: v.get("name") for k, v in aug.items() if v.get("name")}
        except Exception as e:  # noqa: BLE001
            log(f"  [MetaTFT] 증강 이름을 받지 못했어요: {e!r}")
        # 덱마다 자세한 자료는 남길 덱만 받아요
        total, counts = stats_of(cs)
        keep = [k for k in data["cluster_details"] if counts.get(k, (0,))[0] / max(total, 1) >= MIN_PICK]
        for k in keep:
            try:
                raw["det"][k] = get(f"{API}/comp_details?comp={k}&cluster_id={cid}")["results"]
            except Exception as e:  # noqa: BLE001
                log(f"  [MetaTFT] {k} 자세한 자료 실패: {e!r}")
            time.sleep(0.25)
        raw["total"] = total
        log(f"  [MetaTFT] 덱 {len(data['cluster_details'])}개 중 {len(keep)}개 (다이아 이상 {total:,}판)")
        return raw
    except Exception as e:  # noqa: BLE001
        log(f"  [MetaTFT] 덱 자료를 받지 못했어요: {e!r}")
        return None


def stats_of(cs):
    """comps_stats -> (전체 판수, {덱: (판수, 평균, 순방, 1등)})"""
    total, out = 0, {}
    for r in cs.get("results", []):
        p = r.get("places") or []
        if not r.get("cluster"):
            total = p[0] if p else 0
            continue
        pl = p[:8]
        n = sum(pl)
        if n:
            out[str(r["cluster"])] = (n, sum((i + 1) * x for i, x in enumerate(pl)) / n, sum(pl[:4]) / n, pl[0] / n)
    return total or sum(v[0] for v in out.values()) // 8 or 1, out


def tier_of(avg, pick):
    if pick < TIER_PICK:
        return "-"
    for t, cut in TIER_CUTS:
        if avg <= cut:
            return t
    return "D"


STYLE = {"Fast 8": "빠른 8", "Fast 9": "빠른 9", "lvl 5": "1코 리롤 (5레벨)", "lvl 6": "2코 리롤 (6레벨)",
         "lvl 7": "3코 리롤 (7레벨)", "Standard": "표준 운영"}


def convert(raw, nm, cost, assign_comp, comps, guide, dag, log):
    """-> 앱 덱 목록 (insights.build 의 out_comps 와 같은 모양) 또는 None"""
    if not raw:
        return None
    total, counts = stats_of(raw["cs"])
    out = []

    def unit(api):
        u = nm.unit_key(api)
        if u:
            nm.raw.setdefault(u, api)
        return u

    def item(api):
        i = nm.item(api)
        nm.raw.setdefault(i, api)
        return i

    for k, c in raw["cd"]["cluster_details"].items():
        det = raw["det"].get(k)
        st = counts.get(k)
        if not det or not st:
            continue
        g, avg, top4, win = st
        pick = g / total
        # 유닛: 등장률·3성 비율·자주 든 아이템
        bitems = defaultdict(lambda: defaultdict(int))
        bsum = defaultdict(int)
        for b in det.get("builds", []) or c.get("builds", []):
            u = unit(b["unit"])
            if not u:
                continue
            bsum[u] += b["count"]
            for i in set(b.get("buildName") or []):
                bitems[u][item(i)] += b["count"]
        units, star, has_items = [], {}, {}
        for us in det.get("unit_stats", []):
            u = unit(us["unit"])
            if not u:
                continue
            tiers = {t["tier"]: t.get("pcnt", 0) for t in us.get("tiers", [])}
            star[u] = max(tiers, key=tiers.get) if tiers else 2
            ni = {x["num_items"]: x.get("pcnt", 0) for x in us.get("num_items", [])}
            has_items[u] = ni.get(3, 0) >= 0.4
            if us.get("pcnt", 0) < 0.25:
                continue
            its = sorted(bitems[u].items(), key=lambda x: -x[1])
            its = [[i, round(n / bsum[u], 3)] for i, n in its[:3] if bsum[u] and n / bsum[u] >= 0.12]
            units.append({"u": u, "f": round(min(us["pcnt"], 1), 3), "s3": round(tiers.get(3, 0), 3), "i": its})
        if len(units) < 4:
            continue
        units.sort(key=lambda x: (-cost(x["u"]), -x["f"]))
        uitems = {x["u"]: [i for i, _ in x["i"]] for x in units}

        # 레벨마다 가장 많이 쓴 배치 (칸 수 = 레벨, 11칸은 10레벨에 상징 하나 더)
        levels, opts = {}, []
        lvd_raw = {int(x["level"]): x["count"] for x in det.get("final_levels", []) if str(x.get("level", "")).isdigit()}
        main_lv = max(lvd_raw, key=lvd_raw.get) if lvd_raw else 8
        for slots, rows in (raw["co"].get(k) or {}).items():
            lv = int(slots)
            if lv < 4 or lv > 10 or not rows:
                continue
            best = max(rows, key=lambda r: r.get("score", 0))
            us = [unit(x) for x in best["units_list"].split("&")]
            us = [u for u in us if u]
            if len(us) < min(lv, 3):
                continue
            us.sort(key=lambda u: (-cost(u), u))
            levels[str(lv)] = [[u, star.get(u, 2), uitems.get(u, []) if has_items.get(u) else []] for u in us]
            if lv == main_lv:
                core = {x["u"] for x in units if x["f"] >= 0.6}
                seen = set()
                for r in sorted(rows, key=lambda r: -r.get("count", 0)):
                    extra = tuple(sorted({unit(x) for x in r["units_list"].split("&")} - core - {None},
                                         key=lambda x: (-cost(x), x))[:3])
                    if extra and extra not in seen and r.get("count", 0) >= 30:
                        seen.add(extra)
                        opts.append({"add": list(extra), "g": r["count"], "avg": round(r["avg"], 3)})
                    if len(opts) >= 5:
                        break
        lsum = sum(lvd_raw.values()) or 1
        lvd = {str(lv): round(n / lsum, 3) for lv, n in sorted(lvd_raw.items()) if n / lsum >= 0.02}

        # 시너지: DA_Jazz19_2 -> (재즈, 2단계 인원)
        traits = []
        for t in c.get("traits_string", "").split(","):
            m = re.match(r"\s*(.+?)_(\d+)$", t)
            if not m:
                continue
            tid, bps = nm.trait(m.group(1))
            nm.raw.setdefault(tid, m.group(1))
            if tid.startswith(("uq:", "x:")):
                continue
            lvl = int(m.group(2))
            n = bps[lvl - 1] if bps and 0 < lvl <= len(bps) else lvl
            traits.append([tid, n, 1.0])
        traits.sort(key=lambda x: -x[1])

        # 이름: MetaTFT 이름(시너지 + 주 딜러) 그대로, 한국어로
        parts, carries = [], []
        present = {x["u"] for x in units if x["f"] >= 0.3}
        for p in [x.strip() for x in c.get("name_string", "").split(",") if x.strip()]:
            hero = p.endswith("_HeroAugment")
            p = re.sub(r"_HeroAugment$", "", p)
            if p in nm.trait_map:
                tid, _ = nm.trait(p)
                nm.raw.setdefault(tid, p)
                if not tid.startswith("x:"):
                    parts.append(tid)
                continue
            u = unit(p)
            if u and (hero or u in present):
                parts.append(u)
                if hero:
                    parts.append("#영웅")
                if u not in carries:
                    carries.append(u)
            elif not u:
                tid, _ = nm.trait(p)
                if not tid.startswith("x:"):
                    parts.append(tid)
        for x in sorted(units, key=lambda x: -sum(f for _, f in x["i"])):
            if not any(p in present for p in parts) and len(carries) == 0 and len(x["i"]) >= 2:
                parts.append(x["u"])
            if len(carries) >= 3:
                break
            if x["u"] not in carries and len(x["i"]) >= 2:
                carries.append(x["u"])

        # 공략·추천 증강: 같은 핵심 유닛을 쓰는 공략 자료가 있으면 붙여요
        gname = assign_comp({x["u"] for x in units if x["f"] >= 0.5}, comps)
        d = guide.get(gname) if gname != "기타" else None
        augs = []
        for a in (raw["cat"].get(k) or {}).get("augments", [])[:6]:
            ko = raw["aug"].get(a.get("id"))
            if ko:
                augs.append([ko, f"MetaTFT {a.get('tier', '')} 증강".replace("  ", " ")])
        if not augs and d:
            augs = dag.get(gname, [])
        lv_avg = sum(lv * n for lv, n in lvd_raw.items()) / lsum if lvd_raw else 8
        out.append({
            "g": g, "pick": round(pick, 4), "avg": round(avg, 3), "top4": round(top4, 4), "win": round(win, 4),
            "lv": round(lv_avg, 2), "levels": dict(sorted(levels.items(), key=lambda x: int(x[0]))), "lvd": lvd,
            "units": units, "traits": traits, "auto_style": STYLE.get(c.get("levelling"), c.get("levelling") or ""),
            "opts": opts, "id": "mt:" + re.sub(r"\s+", "", c.get("name_string", k)), "_np": parts,
            "name": "", "src": "mt", "style": STYLE.get(c.get("levelling"), d.get("s", "") if d else ""),
            "carries": carries, "guide": {kk: d.get(kk, "") for kk in ("p", "pos", "nt")} if d else {},
            "guide_of": gname if d else "", "augs": augs,
            "score": round(avg, 3), "tier": tier_of(avg, pick),
            "trend": [[str(t.get("day", ""))[:10], round(t.get("pick", 0), 4), round(t.get("avg", 0), 3)]
                      for t in c.get("trends", []) if t.get("count", 0) >= 50][-10:],
        })
    if len(out) < 5:
        log(f"  [MetaTFT] 덱이 {len(out)}개뿐이라 쓰지 않아요")
        return None
    # 공략 글은 같은 공략에 묶인 덱 중 가장 많이 쓰는 덱에만
    best = {}
    for r in out:
        if r["guide_of"] and (r["guide_of"] not in best or r["g"] > best[r["guide_of"]]["g"]):
            best[r["guide_of"]] = r
    for r in out:
        if r["guide_of"] and best[r["guide_of"]] is not r:
            r["guide"] = {}
    out.sort(key=lambda r: r["score"])
    return out


def name_comps(out, names):
    """이름표(공식 한국어 이름)가 정해진 뒤에 덱 이름을 붙여요. 같은 이름이면 딜러를 더 붙여요."""
    seen = defaultdict(int)
    for r in out:
        parts = r.pop("_np", [])
        words = []
        for p in parts:
            if p == "#영웅":
                words.append("영웅 증강")
            else:
                words.append(names.get(p, p))
        name = " ".join(words) or (names.get(r["carries"][0], "덱") if r["carries"] else "덱")
        seen[name] += 1
        if seen[name] > 1:
            extra = next((names.get(u, u) for u in r["carries"] if names.get(u, u) not in name), str(seen[name]))
            name = f"{name} {extra}"
        r["name"] = name
        r.pop("guide_of", None)
    return out


def aug_tiers(meta_aug, log):
    """MetaTFT 증강 등급표(전문가 등급, 매일 갱신)를 앱 모양 [[등급, 구분, 이름, 설명]] 으로.
    공식 한국어 이름·설명은 Data Dragon. 우리 공략 자료에만 있는 증강(이름이 달라 못 맞춘 것)은 그대로 둬요."""
    try:
        d = get("https://api-hc.metatft.com/tft-stat-api/augments_tiers")
        tl = d["content"]["content"]["tierList"]
        ver = get(f"{DD}/api/versions.json")[0]
        ko = get(f"{DD}/cdn/{ver}/data/ko_KR/tft-augments.json").get("data", {})
    except Exception as e:  # noqa: BLE001
        log(f"  [증강 등급] MetaTFT 등급표를 받지 못했어요: {e!r}")
        return None
    from images import clean_desc
    ko = {k.rsplit("/", 1)[-1]: v for k, v in ko.items()}
    ours = {a[2]: a for a in meta_aug or []}
    out, seen = [], set()
    for t in tl:
        label = str(t.get("label", "")).strip()[:1].upper()
        if label not in "SABCD" or not label:
            continue
        for x in t.get("content", []):
            v = ko.get(x.get("id"))
            name = (v or {}).get("name", "").strip()
            if not name or name in seen:
                continue
            seen.add(name)
            mine = ours.get(name)
            desc = mine[3] if mine else clean_desc(v.get("description"))
            out.append([label, mine[1] if mine else 0, name, desc])
    if len(out) < 50:
        log(f"  [증강 등급] 등급표가 {len(out)}개뿐이라 쓰지 않아요")
        return None
    extra = [a for n, a in ours.items() if n not in seen]
    out += extra
    out.sort(key=lambda a: "SABCD".index(a[0]) if a[0] in "SABCD" else 9)
    log(f"  [증강 등급] MetaTFT {len(out) - len(extra)}개 + 공략 자료에만 있는 {len(extra)}개")
    return out


EARLY = "https://api.metatft.com/tft-early-comps/comps_overview"


def early(unit_key, set_name, log, top=12):
    """초반 빌드업: 스테이지(2~5)마다 많이 쓰는 초반 조합과 라운드 승률·최종 평균 등수.
    -> {"n": 표본, "s": {"2": [{"u": [[유닛, 별]], "wr": 라운드 승률, "avg": 최종 평균, "sh": 비율, "nx": [다음 스테이지 조합 번호]}]}}"""
    try:
        d = get(EARLY)
        if d.get("tft_set") and d["tft_set"] != set_name:
            return None
        out = {}
        keep = {}      # 스테이지 -> {원래 번호: 새 번호}
        stages = sorted(d.get("comps_overview", {}), key=lambda k: int(k.split("-")[1]))
        raw = {}
        for sk in stages:
            st = d["comps_overview"][sk]
            total = max((st.get("stats") or {}).get("matchup_count", 0), 1)
            rows = []
            for i, c in enumerate(st.get("comps", [])):
                cs = c.get("stats") or {}
                n = cs.get("matchup_count", 0)
                if n / total < 0.01:
                    continue
                us = []
                for api, stars in (c.get("units") or {}).items():
                    u = unit_key(api)
                    if not u or api not in (c.get("name") or "").split(","):
                        continue
                    best = max(stars.items(), key=lambda x: x[1].get("matchup_count", 0), default=("1-star", {}))
                    us.append([u, int(str(best[0]).split("-")[0] or 1)])
                if len(us) < 2:
                    continue
                rows.append((i, {"u": us, "wr": round(cs.get("matchup_winrate", 0), 3),
                                 "avg": round(cs.get("final_place_avg", 0), 2), "sh": round(n / total, 4),
                                 "hp": round(cs.get("matchup_avg_hp_delta", 0), 1), "_f": c.get("forwards_links") or []}))
            rows.sort(key=lambda x: -x[1]["wr"])
            rows = sorted(rows, key=lambda x: -x[1]["sh"])[:top]
            rows.sort(key=lambda x: -x[1]["wr"])
            keep[sk] = {i: j for j, (i, _) in enumerate(rows)}
            raw[sk] = rows
        for a, sk in enumerate(stages):
            nxt = keep.get(stages[a + 1]) if a + 1 < len(stages) else None
            lst = []
            for _, r in raw[sk]:
                f = r.pop("_f")
                r["nx"] = [nxt[i] for i, _ in sorted(enumerate(f), key=lambda x: -x[1]) if i in nxt][:2] if nxt else []
                lst.append(r)
            out[sk.split("-")[1]] = lst
        if not any(out.values()):
            return None
        log(f"  [MetaTFT] 초반 빌드업: " + ", ".join(f"{k}스테이지 {len(v)}개" for k, v in out.items()))
        return {"n": d.get("sampleSize", 0), "s": out}
    except Exception as e:  # noqa: BLE001
        log(f"  [MetaTFT] 초반 빌드업을 받지 못했어요: {e!r}")
        return None
