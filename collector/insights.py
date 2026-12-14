"""앱(docs/index.html)이 쓰는 확장 통계 docs/stats2.json 과 흐름 기록 docs/history.json 을 만들어요.

collect.py 가 모아 둔 게임(data/matches.json.gz)만 써서 라이엇 API를 더 부르지 않아요.
라이엇 ID(DA_KSante19, DA_Bodyguard19, DA_InfinityEdge …)를 meta.json 의 이름에 맞춰서
앱은 이름 맞추기를 따로 하지 않아도 돼요.
"""
import re
import time
from collections import Counter, defaultdict

PRIOR_GAMES = 40      # 판수가 적은 덱의 평균 등수를 4.5 쪽으로 당기는 정도
HISTORY_MAX = 120     # 흐름 기록을 몇 번까지 남길지 (6시간마다면 30일)


def nz(s):
    return re.sub(r"[^a-z0-9]", "", str(s or "").lower())


def bare(raw):
    """DA_Bodyguard19 -> Bodyguard, TFT19_Item_X -> X, DA_19_Ahri -> Ahri"""
    s = re.sub(r"^(TFT\d*|DA)_?(Item_)?", "", str(raw or ""), flags=re.I)
    s = re.sub(r"^Set\d+_", "", s, flags=re.I)
    return re.sub(r"\d+", "", s).strip("_")


def pretty(raw):
    """모르는 ID는 읽을 수 있게만: Artifact_GoldCollector -> Gold Collector"""
    s = bare(raw)
    s = re.sub(r"^(Artifact|Component|Item)_", "", s)
    s = s.replace("_", " ")
    return re.sub(r"(?<=[a-z])(?=[A-Z])", " ", s).strip()


class Acc:
    __slots__ = ("g", "s", "t4", "w")

    def __init__(self):
        self.g = self.s = self.t4 = self.w = 0

    def add(self, pl):
        self.g += 1
        self.s += pl
        self.t4 += pl <= 4
        self.w += pl == 1

    def row(self, boards):
        g = max(self.g, 1)
        return {"g": self.g, "pick": round(self.g / max(boards, 1), 4), "avg": round(self.s / g, 3),
                "top4": round(self.t4 / g, 4), "win": round(self.w / g, 4)}


def shrunk_avg(a):
    return (a.s + 4.5 * PRIOR_GAMES) / (a.g + PRIOR_GAMES)


def tier_of(score):
    for t, cut in (("S", 4.10), ("A", 4.35), ("B", 4.55), ("C", 4.75)):
        if score <= cut:
            return t
    return "D"


# ---------- 이름 맞추기 ----------
class Names:
    def __init__(self, meta, unit_key):
        self.meta = meta
        self.unit_key = unit_key
        self.T = {t[0]: t for t in meta["T"]}                       # 영어 이름 -> 시너지
        self.tunits = {t[0]: set(t[4].split()) for t in meta["T"]}
        self.UQ = {}                                                  # 유닛 -> 고유 시너지
        for q in meta.get("UQ", []):
            self.UQ.setdefault(q[1], q)
        self.ien = {nz(v): k for k, v in meta.get("IEN", {}).items()}
        self.ko_item = {v[0]: k for k, v in meta.get("I", {}).items()}
        self.trait_map = {}
        self.names = {}   # 앱에 보낼 id -> 표시 이름
        self.raw = {}     # 앱에 보낼 id -> 라이엇 원래 id (그림 찾기용)

    # 시너지: 이름이 같으면 바로, 다르면(DA_Mosher19 = Rock 처럼) 같이 나오는 유닛으로 맞춰요.
    def learn_traits(self, store):
        boards_with = defaultdict(list)   # 라이엇 시너지 -> [(판의 유닛들, 활성 유닛 수)]
        for m in store:
            for p in m["p"]:
                us = {self.unit_key(u[0]) for u in p[2]} - {None}
                for t in p[3]:
                    boards_with[t[0]].append((us, t[1]))
        by_name = {nz(k): k for k in self.T}
        todo = []
        for raw in boards_with:
            b = bare(raw)
            if "UniqueTrait" in raw or raw.endswith("Trait"):
                unit = self.unit_key(re.sub(r"_?[A-Za-z]*Trait$", "", raw))
                q = self.UQ.get(unit)
                if q:
                    self.trait_map[raw] = ("uq", q[0], unit)
                    continue
            if nz(b) in by_name:
                self.trait_map[raw] = ("t", by_name[nz(b)], None)
                continue
            q = next((q for q in self.UQ.values() if nz(q[0]) == nz(b)), None)
            if q:
                self.trait_map[raw] = ("uq", q[0], q[1])
                continue
            todo.append(raw)
        # 이름이 다른 시너지(DA_Mosher19 = Rock 처럼): 판에 있는 그 시너지 유닛 수가
        # 라이엇이 알려 준 활성 유닛 수와 맞는 비율이 가장 높은 것으로, 하나씩만 짝지어요.
        taken = {v[1] for v in self.trait_map.values() if v[0] == "t"}
        cands = []
        for raw in todo:
            rows = boards_with[raw][:3000]
            for name, us in self.tunits.items():
                if name in taken:
                    continue
                hit = sum(1 for bu, n in rows if 0 <= n - len(bu & us) <= 1)
                exact = sum(1 for bu, n in rows if len(bu & us) == n)
                cands.append(((hit + exact) / (2 * len(rows)), raw, name))
        cands.sort(reverse=True)
        used_raw = set()
        for score, raw, name in cands:
            if score < 0.6 or raw in used_raw or name in taken:
                continue
            self.trait_map[raw] = ("t", name, None)
            used_raw.add(raw)
            taken.add(name)

    def trait(self, raw):
        """-> (앱용 id, 단계 목록 또는 None)"""
        m = self.trait_map.get(raw)
        if not m:
            tid = "x:" + bare(raw)
            self.names.setdefault(tid, pretty(raw))
            return tid, None
        kind, name, unit = m
        if kind == "uq":
            tid = "uq:" + name
            self.names.setdefault(tid, name)
            return tid, None
        t = self.T[name]
        self.names.setdefault(name, t[1])
        return name, [int(x) for x in re.findall(r"\d+", t[2])]

    def item(self, raw):
        """-> 앱용 id. 같은 아이템의 빛나는 버전은 '<id>+r'"""
        s = bare(raw)
        radiant = bool(re.search(r"_?Radiant$", s))
        s = re.sub(r"_?Radiant$", "", s)
        key = None
        if s.endswith("_Emblem"):
            tr = self.trait_map.get(re.sub(r"_Emblem$", "", raw))
            if tr and tr[0] == "t":
                ko = self.T[tr[1]][1] + " 상징"
                key = self.ko_item.get(ko)
                if not key:
                    kid = "e:" + tr[1]
                    self.names.setdefault(kid, ("빛나는 " if radiant else "") + ko)
                    return kid + ("+r" if radiant else "")
        if not key:
            key = self.ien.get(nz(re.sub(r"^(Component|Artifact)_", "", s)))
        if key:
            kid = key + ("+r" if radiant else "")
            nm = self.meta["I"][key][0] if key in self.meta.get("I", {}) else self.meta.get("C", {}).get(key, key)
            self.names.setdefault(kid, ("빛나는 " if radiant else "") + nm)
            return kid
        kid = "x:" + re.sub(r"[^A-Za-z0-9_]", "", s)
        nm = pretty(raw)
        if s.startswith("Artifact_"):
            nm = "유물: " + nm
        elif s.endswith("_Emblem"):
            nm = nm.replace(" Emblem", "") + " 상징"
        self.names.setdefault(kid, ("빛나는 " if radiant else "") + nm)
        return kid

    def kind(self, iid):
        base = iid.split("+")[0]
        if iid.endswith("+r"):
            return "radiant"
        if base in self.meta.get("C", {}):
            return "comp"
        if base.startswith(("e_", "e:")) or base.endswith("Emblem"):
            return "emblem"
        if base.startswith("x:Artifact") or base.startswith("x:Item_Artifact"):
            return "artifact"
        if base in self.meta.get("I", {}):
            return "full"
        return "other"


# ---------- 판 하나를 앱용 모양으로 ----------
def boards(store, nm):
    """-> [(등수, 레벨, [(유닛, 별, [아이템])], [(시너지, 단계, 유닛수)], [증강])]"""
    out = []
    for m in store:
        for p in m["p"]:
            us = []
            for cid, star, its in p[2]:
                u = nm.unit_key(cid) or "x:" + bare(cid)
                nm.raw.setdefault(u, cid)
                for i in its:
                    nm.raw.setdefault(nm.item(i), i)
                us.append((u, star, [nm.item(i) for i in its]))
            trs = []
            for t in p[3]:
                tid, _ = nm.trait(t[0])
                # 단계가 바뀌는 시너지(인디 -> 떠오르는 별 -> 슈퍼스타)는 이름이 들어간 첫 단계 id로 이름·그림을 찾아요
                if tid not in nm.raw or (tid.startswith("uq:") and tid[3:].replace(" ", "").lower() in t[0].lower()):
                    nm.raw[tid] = t[0]
                trs.append((tid, t[3], t[1], t[2]))
            augs = [bare(a) for a in (p[4] if len(p) > 4 else [])]
            out.append((p[0], p[1], us, trs, augs))
    return out


def carry_of(us, cost):
    """아이템이 가장 많은 유닛, 같으면 비싼 유닛"""
    best = max(us, key=lambda u: (len([i for i in u[2] if not i.startswith("x:")]), cost(u[0]), u[1]), default=None)
    if best and len(best[2]) >= 2:
        return best[0]
    return None


def comp_detail(bs, boards_n, cost):
    a = Acc()
    ucount, uitems, ustar = Counter(), defaultdict(Counter), defaultdict(Counter)
    tcount, lvl = Counter(), Counter()
    for pl, lv, us, trs, _ in bs:
        a.add(pl)
        lvl[lv] += 1
        for u, star, its in us:
            ucount[u] += 1
            ustar[u][star] += 1
            for i in its:
                uitems[u][i] += 1
        for tid, tier, n, style in trs:
            if style >= 1 and not tid.startswith("uq:"):
                tcount[(tid, n)] += 1
    g = max(a.g, 1)
    units = []
    for u, c in ucount.most_common():
        if c / g < 0.25:
            break
        its = [[i, round(k / c, 3)] for i, k in uitems[u].most_common(3) if k / c >= 0.12]
        units.append({"u": u, "f": round(c / g, 3), "s3": round(ustar[u][3] / c, 3), "i": its})
    units.sort(key=lambda x: (-cost(x["u"]), -x["f"]))
    traits = [[t, n, round(c / g, 3)] for (t, n), c in tcount.most_common(6) if c / g >= 0.3]
    r = a.row(boards_n)
    r["lv"] = round(sum(k * v for k, v in lvl.items()) / g, 2)
    r["levels"] = level_boards(bs)
    r["lvd"] = {str(k): round(v / g, 3) for k, v in sorted(lvl.items()) if v / g >= 0.02}
    r["units"] = units
    r["traits"] = traits
    r["auto_style"] = auto_style(units, lvl, g, cost)
    r["opts"] = variants(bs, units, cost)
    return a, r


def auto_style(units, lvl, g, cost):
    """운영 태그: 3성이 흔한 싼 유닛이 있으면 리롤, 아니면 주로 가는 레벨"""
    rr = [u for u in units if u["s3"] >= 0.45 and u["f"] >= 0.5 and 0 < cost(u["u"]) <= 3]
    if rr:
        c = max(cost(u["u"]) for u in rr)
        return f"{c}코 리롤 ({ {1: 5, 2: 6, 3: 7}[c] }레벨)"
    hi = sum(v for k, v in lvl.items() if k >= 9) / g
    return "빠른 9" if hi >= 0.5 else "빠른 8"


def variants(bs, units, cost):
    """핵심 유닛(등장 60% 이상) 밖에서 함께 쓰는 유닛 조합 -> 옵션"""
    core = {u["u"] for u in units if u["f"] >= 0.6}
    opts = defaultdict(Acc)
    for pl, lv, us, trs, _ in bs:
        if lv < 8:
            continue
        extra = sorted({u for u, _, _ in us} - core, key=lambda x: (-cost(x), x))[:3]
        if extra:
            opts[tuple(sorted(extra))].add(pl)
    out = [{"add": list(k), "g": a.g, "avg": round(a.s / a.g, 3), "top4": round(a.t4 / a.g, 3)}
           for k, a in opts.items() if a.g >= 5]
    out.sort(key=lambda x: -x["g"])
    return out[:5]


def level_boards(bs):
    """레벨(5~10)마다 이 덱을 쓴 판에서 가장 흔한 유닛·별·아이템 -> {레벨: [[유닛, 별, [아이템]]]}"""
    by = defaultdict(list)
    for b in bs:
        by[min(max(b[1], 5), 10)].append(b)
    out = {}
    for lv, group in sorted(by.items()):
        if len(group) < 5:
            continue
        uc, st, it = Counter(), defaultdict(Counter), defaultdict(Counter)
        sizes = sorted(len(b[2]) for b in group)
        for b in group:
            for u, star, its in b[2]:
                uc[u] += 1
                st[u][star] += 1
                for i in its:
                    it[u][i] += 1
        size = min(sizes[len(sizes) // 2], 10)
        row = []
        for u, c in uc.most_common(size):
            its = [i for i, k in it[u].most_common(3) if k / c >= 0.3]
            row.append([u, st[u].most_common(1)[0][0], its])
        out[str(lv)] = row
    return out


# ---------- 전체 ----------
def build(store, meta, unit_key, assign_comp, comps, history, updated, images=None, mt=None, log=print):
    nm = Names(meta, unit_key)
    nm.learn_traits(store)
    bs = boards(store, nm)
    n = len(bs)
    cost = lambda u: meta["U"].get(u, ["", 0])[1]
    for u, v in meta["U"].items():
        nm.names.setdefault(u, v[0])

    # 1) 덱: meta.json 에 적은 덱으로 먼저 나누고, 남은 판은 (주 시너지, 주 딜러)로 묶어요.
    groups = defaultdict(list)
    for b in bs:
        keys = {u for u, _, _ in b[2]}
        name = assign_comp(keys, comps)
        if name != "기타":
            groups[("m", name)].append(b)
            continue
        main_t = max((t for t in b[3] if not t[0].startswith(("uq:", "x:"))),
                     key=lambda t: (t[3], t[2]), default=None)
        carry = carry_of(b[2], cost)
        if main_t and carry:
            groups[("a", main_t[0], carry)].append(b)
        else:
            groups[("o",)].append(b)
    min_auto = max(15, int(n * 0.004))
    guide = {d["n"]: d for d in meta.get("D", [])}
    dag = dict(zip((d["n"] for d in meta.get("D", [])), meta.get("DAG", [])))
    out_comps, other = [], []
    for key, members in groups.items():
        if key[0] == "o" or (key[0] == "a" and len(members) < min_auto):
            other.extend(members)
            continue
        a, r = comp_detail(members, n, cost)
        if key[0] == "m":
            d = guide[key[1]]
            r.update(id="m:" + key[1], name=key[1], src="meta", style=d.get("s", ""),
                     carries=[c[0] for c in d.get("c", [])], guide={k: d.get(k, "") for k in ("p", "pos", "nt")},
                     augs=dag.get(key[1], []))
        else:
            tname = nm.names.get(key[1], key[1])
            r.update(id=f"a:{key[1]}:{key[2]}", name=f"{tname} {nm.names.get(key[2], key[2])}", src="auto",
                     style=r["auto_style"], carries=[key[2]], guide={}, augs=[])
        r["score"] = round(shrunk_avg(a), 3)
        r["tier"] = tier_of(r["score"]) if a.g >= max(30, n * 0.005) else "-"   # 판이 너무 적으면 티어 없음
        out_comps.append(r)
    out_comps.sort(key=lambda r: r["score"])
    a_other, r_other = comp_detail(other, n, cost)
    # MetaTFT 덱(전 세계 다이아 이상 수십만 판)을 받았으면 그걸 덱 목록으로 써요
    mt_comps = None
    if mt:
        import metatft
        try:
            mt_comps = metatft.convert(mt, nm, cost, assign_comp, comps, guide, dag, log)
        except Exception as e:  # noqa: BLE001
            log(f"  [MetaTFT] 덱으로 바꾸지 못했어요: {e!r}")
    if mt_comps:
        out_comps = mt_comps

    # 2) 유닛
    ua, ustar, uit = defaultdict(Acc), defaultdict(lambda: defaultdict(Acc)), defaultdict(lambda: defaultdict(Acc))
    ia, ius = defaultdict(Acc), defaultdict(Counter)
    ta = defaultdict(lambda: defaultdict(Acc))
    tlevels = {}
    aug = defaultdict(Acc)
    for pl, lv, us, trs, augs in bs:
        seen_u, seen_i = set(), set()
        for u, star, its in us:
            if u not in seen_u:
                seen_u.add(u)
                ua[u].add(pl)
                ustar[u][star].add(pl)
            for i in set(its):
                uit[u][i].add(pl)
                ius[i][u] += 1
                if i not in seen_i:
                    seen_i.add(i)
                    ia[i].add(pl)
        for tid, tier, cnt, style in trs:
            ta[tid][tier].add(pl)
        for x in set(augs):
            aug[x].add(pl)
    for t in meta["T"]:
        tlevels[t[0]] = [int(x) for x in re.findall(r"\d+", t[2])]

    units = []
    for u, a in ua.items():
        r = a.row(n)
        r["u"] = u
        r["c"] = cost(u)
        r["star"] = {str(s): [b.g, round(b.s / b.g, 3)] for s, b in sorted(ustar[u].items()) if b.g}
        its = sorted(uit[u].items(), key=lambda x: -x[1].g)
        r["items"] = [[i, b.g, round(b.s / b.g, 3), round(b.t4 / b.g, 3)] for i, b in its[:8]
                      if b.g >= max(3, a.g * 0.02)]
        units.append(r)
    units.sort(key=lambda r: r["avg"])

    ua_avg = {u: a.s / a.g for u, a in ua.items() if a.g}
    delta = defaultdict(lambda: [0.0, 0])
    for u, per in uit.items():
        for i, b in per.items():
            delta[i][0] += b.s - ua_avg[u] * b.g
            delta[i][1] += b.g
    items = []
    for i, a in ia.items():
        if i.startswith("x:") and a.g < 5:
            continue
        r = a.row(n)
        r["i"] = i
        r["k"] = nm.kind(i)
        r["by"] = [[u, c] for u, c in ius[i].most_common(5)]
        r["dp"] = round(delta[i][0] / delta[i][1], 3) if delta[i][1] else 0
        items.append(r)
    items.sort(key=lambda r: -r["g"])

    traits = []
    for tid, lv in ta.items():
        total = sum(b.g for b in lv.values())
        rows = []
        bps = tlevels.get(tid)
        for tier, b in sorted(lv.items()):
            rr = b.row(n)
            rr["lv"] = tier
            rr["n"] = bps[tier - 1] if bps and 0 < tier <= len(bps) else None
            rows.append(rr)
        traits.append({"t": tid, "uq": tid.startswith("uq:"), "g": total, "levels": rows})
    traits.sort(key=lambda r: -r["g"])

    augments = []
    for x, a in aug.items():
        if a.g >= 5:
            r = a.row(n)
            r["a"] = x
            augments.append(r)
    augments.sort(key=lambda r: r["avg"])

    # 3) 흐름: 이번 결과를 기록에 붙이고, 약 하루 전 기록과 비교해요.
    snap = {"t": updated, "n": n,
            "c": {c["id"]: [c["pick"], c["avg"]] for c in out_comps},
            "u": {u["u"]: [u["pick"], u["avg"]] for u in units}}
    history = [h for h in history if h.get("t") != updated] + [snap]
    history = history[-HISTORY_MAX:]
    now = parse_t(updated)
    base = None
    for h in reversed(history[:-1]):
        if now - parse_t(h["t"]) >= 20 * 3600:
            base = h
            break
    if base is None and len(history) > 1:
        base = history[0]
    for c in out_comps:
        old = base and base["c"].get(c["id"])
        c["d"] = [round(c["pick"] - old[0], 4), round(c["avg"] - old[1], 3)] if old else None
        c["h"] = [[h["t"], h["c"][c["id"]][0], h["c"][c["id"]][1]] for h in history if c["id"] in h["c"]][-30:]
    for u in units:
        old = base and base["u"].get(u["u"])
        u["d"] = [round(u["pick"] - old[0], 4), round(u["avg"] - old[1], 3)] if old else None

    # 시너지 -> 유닛 (덱 짜기용). 수집한 판에서 확인된 것만 더해요.
    unit_traits = defaultdict(set)
    for t in meta["T"]:
        for u in t[4].split():
            unit_traits[u].add(t[0])
    for q in meta.get("UQ", []):
        unit_traits[q[1]].add("uq:" + q[0])
        nm.names.setdefault("uq:" + q[0], q[0])
        nm.raw.setdefault("uq:" + q[0], f"DA_{q[1]}19_UniqueTrait")   # 아직 게임에 안 나온 시너지도 공식 이름·그림 찾기

    pics = images(nm.raw) if images else {}
    # 아이템·시너지 이름은 라이엇 공식 한국어 이름(Data Dragon)을 우선 써요 (챔피언은 공략 자료 이름 그대로)
    unit_ids = set(meta.get("U", {}))
    for app_id, ko in (pics.get("ko") or {}).items():
        if ko and app_id not in unit_ids and not app_id.startswith("e:"):
            nm.names[app_id] = ko
    if mt_comps:
        import metatft
        metatft.name_comps(mt_comps, nm.names)
    # 덱 이름에 있는 챔피언이 실제 그 덱에서 거의 안 쓰이면(30% 미만) 이름에서 빼요
    ko_unit = {v[0]: k for k, v in meta.get("U", {}).items() if isinstance(v, list)}
    for c in out_comps:
        if c.get("src") == "mt":
            continue
        f = {u["u"]: u["f"] for u in c["units"]}
        name = c["name"]
        for ko, k in sorted(ko_unit.items(), key=lambda x: -len(x[0])):
            if len(ko) >= 2 and ko in name and f.get(k, 0) < 0.3:
                name = re.sub(r"\s+", " ", name.replace(ko, "")).strip()
        if name != c["name"] and len(name) >= 2:
            c["name_meta"], c["name"] = c["name"], name
    stats = {
        "v": 2, "updated": updated, "boards": n, "matches": len(store),
        "patch": meta["INFO"].get("patch", ""), "meta": meta["INFO"].get("ver", ""),
        "base": base["t"] if base else None,
        "comps": out_comps, "comps_src": "metatft" if mt_comps else "own",
        "comps_games": mt.get("total", 0) if mt_comps else 0, "other": r_other, "units": units, "items": items, "traits": traits,
        "augments": augments, "aug_ok": bool(augments),
        "unit_traits": {u: sorted(v) for u, v in unit_traits.items()},
        "trait_bp": {k: v for k, v in tlevels.items()},
        "names": nm.names,
        "img": pics.get("img", {}),
        "range": pics.get("range", {}),
        "unmatched_traits": sorted(r for r in {t[0] for m in store for p in m["p"] for t in p[3]}
                                   if r not in nm.trait_map),
    }
    return stats, history


def parse_t(s):
    try:
        return time.mktime(time.strptime(s, "%Y-%m-%dT%H:%M:%SZ"))
    except (TypeError, ValueError):
        return 0
