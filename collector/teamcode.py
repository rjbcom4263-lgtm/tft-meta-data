"""게임의 "팀 코드 붙여넣기"용 챔피언 번호표.

팀 코드 모양: "02" + 챔피언 10칸(칸마다 16진수 3글자, 빈칸 000) + 시즌 이름(예: TFTSet19)
번호는 MetaTFT 공개 자료(data.metatft.com/lookups)의 units[].code 를 써요.
(게임에서 직접 복사한 코드 023e93fa442…TFTSet19 = 아리·드레이븐·자크 로 맞는지 확인했어요.)
결과는 docs/teamcodes.json 에 두고 하루에 한 번쯤 새로 받아요.
"""
import json
import time
import urllib.request

LOOKUP = "https://data.metatft.com/lookups/{set}_latest_en_us.json"


def build(path, unit_key, set_name, log, max_age=20 * 3600):
    try:
        with open(path, encoding="utf-8") as f:
            old = json.load(f)
        if time.time() - old.get("t", 0) < max_age and old.get("set") == set_name:
            return old
    except Exception:  # noqa: BLE001
        old = None
    try:
        req = urllib.request.Request(LOOKUP.format(set=set_name), headers={"User-Agent": "tft-meta-data-collector"})
        with urllib.request.urlopen(req, timeout=60) as r:
            data = json.loads(r.read().decode("utf-8"))
    except Exception as e:  # noqa: BLE001
        log(f"  [팀 코드] 번호표를 받지 못했어요: {e!r}")
        return old
    codes = {}
    for u in data.get("units", []):
        code, api = u.get("code"), u.get("apiName") or ""
        if not code or not api.startswith("DA_"):
            continue
        k = unit_key(api)
        if k and k not in codes:
            codes[k] = str(code).lower().zfill(3)
    if not codes:
        log("  [팀 코드] 번호가 하나도 없어요. 예전 표를 그대로 써요")
        return old
    out = {"t": int(time.time()), "set": (data.get("_metadata") or {}).get("set") or set_name, "c": codes}
    with open(path, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    log(f"  [팀 코드] {out['set']}: 챔피언 {len(codes)}명")
    return out
