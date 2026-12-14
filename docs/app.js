/* TFT 메타 도우미 — 휴대폰용 웹앱
 * 자료: stats2.json (수집기가 6시간마다 만드는 통계), meta.json (덱 공략·시너지·아이템 이름), stats.json (랭킹표)
 */
"use strict";
const APP_NAME = "순방각";
const RAW = "https://raw.githubusercontent.com/rjbcom4263-lgtm/tft-meta-data/main/docs/";

let S = null, M = null, L = null;
const ui = {comps: {tier: "all", sort: "tier"}, units: {cost: 0, sort: "avg", q: ""},
            items: {kind: "full", sort: "avg", q: ""}, traits: {uq: false}, build: {q: ""}, augs: {q: ""}};

// ---------- 도우미 ----------
const $ = (s) => document.querySelector(s);
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({"&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"}[c]));
const enc = encodeURIComponent;
const nm = (id) => (S.names && S.names[id]) || String(id).replace(/^(x|uq|e):/, "");
const cost = (u) => (M.U[u] ? M.U[u][1] : 0);
const pct = (x) => (x * 100).toFixed(x >= 0.1 ? 0 : 1) + "%";
const avg = (x) => Number(x).toFixed(2);
const baseItem = (id) => id.split("+")[0];

function delta(d, kind) {
  if (!d) return "";
  if (kind === "avg") {
    const v = d[1];
    if (Math.abs(v) < 0.03) return "";
    return `<span class="d ${v < 0 ? "good" : "bad"}">${v < 0 ? "▲" : "▼"}${Math.abs(v).toFixed(2)}</span>`;
  }
  const v = d[0] * 100;
  if (Math.abs(v) < 0.3) return "";
  return `<span class="d ${v > 0 ? "good" : "bad"}">${v > 0 ? "▲" : "▼"}${Math.abs(v).toFixed(1)}%p</span>`;
}

function rel(t) {
  const s = (Date.now() - Date.parse(t)) / 1000;
  if (!(s >= 0)) return "";
  if (s < 3600) return `${Math.max(1, Math.round(s / 60))}분 전`;
  if (s < 86400) return `${Math.round(s / 3600)}시간 전`;
  return `${Math.round(s / 86400)}일 전`;
}

const img = (id) => (S.img && S.img[id]) || null;
// 그림이 안 열리면 글자 아이콘으로 돌아가요.
const imgTag = (id, cls) => (img(id) ? `<img class="${cls}" src="${esc(img(id))}" alt="" loading="lazy" decoding="async" onerror="this.remove()">` : "");
const itemIcon = (id) => (img(id) ? `<span class="ii">${imgTag(id, "")}</span>` : "");
const traitIcon = (id) => (img(id) ? `<span class="ti">${imgTag(id, "")}</span>` : "");

function itemChar(id) {
  const b = baseItem(id);
  if (M.CS && M.CS[b]) return M.CS[b].slice(0, 1);
  return nm(id).replace(/^(빛나는|유물:)\s*/, "").slice(0, 1);
}

function unitIcon(u, o = {}) {
  const c = cost(u);
  const n = nm(u);
  const short = n.replace(/\s*\(.*\)/, "").slice(0, n.length > 4 ? 3 : 4);
  const star = o.star ? `<span class="st">${"★".repeat(o.star)}</span>` : "";
  const its = (o.items || []).slice(0, 3).map((i) => `<i title="${esc(nm(i))}">${esc(itemChar(i))}${imgTag(i, "")}</i>`).join("");
  const label = o.label ? `<div class="n">${esc(o.label)}</div>` : o.name ? `<div class="nm">${esc(n.replace(/\s*\(.*\)/, "").slice(0, 4))}</div>` : "";
  return `<div class="u${o.big ? " big" : ""}${o.sel ? " sel" : ""}" ${o.attr || ""}>${star}<div class="p k${c}">${esc(short)}${imgTag(u, "")}</div>${its ? `<div class="it">${its}</div>` : ""}${label}</div>`;
}

function statGrid(r, extra = []) {
  const cells = [["평균 등수", avg(r.avg) + delta(r.d, "avg")], ["순방률", pct(r.top4)], ["1등률", pct(r.win)],
                 ["픽률", pct(r.pick) + delta(r.d, "pick")], ...extra];
  return `<div class="stats${cells.length === 5 ? " s5" : ""}">${cells.map(([k, v]) => `<div><b>${v}</b><span>${k}</span></div>`).join("")}</div>`;
}

function chips(list, cur, attr) {
  return list.map(([v, label]) => `<button class="chip${String(v) === String(cur) ? " on" : ""}" data-${attr}="${esc(v)}">${esc(label)}</button>`).join("");
}

function spark(h) {
  if (!h || h.length < 2) return "";
  const W = 300, H = 60, P = 6;
  const xs = h.map((_, i) => P + (i * (W - 2 * P)) / (h.length - 1));
  const line = (vals, invert) => {
    const lo = Math.min(...vals), hi = Math.max(...vals), span = hi - lo || 1;
    return vals.map((v, i) => `${xs[i].toFixed(1)},${(P + ((invert ? v - lo : hi - v) / span) * (H - 2 * P)).toFixed(1)}`).join(" ");
  };
  return `<svg class="spark" viewBox="0 0 ${W} ${H}" preserveAspectRatio="none">
    <polyline fill="none" stroke="var(--acc)" stroke-width="2" points="${line(h.map((x) => x[1]), false)}"/>
    <polyline fill="none" stroke="var(--A)" stroke-width="2" stroke-dasharray="4 3" points="${line(h.map((x) => x[2]), true)}"/>
  </svg><div class="mut"><span style="color:var(--acc)">━</span> 픽률 &nbsp; <span style="color:var(--A)">┅</span> 평균 등수 (위로 갈수록 좋음) · ${h.length}번 기록</div>`;
}

function traitInfo(t) { return M.T.find((x) => x[0] === t); }

// ---------- 자료 불러오기 ----------
// 안드로이드 앱 안에서는 앱에 넣어 둔 자료가 오래됐을 수 있어서 GitHub에서 먼저 받아요.
const IN_APP = location.host === "appassets.androidplatform.net";

async function getJSON(name) {
  for (const base of IN_APP ? [RAW, ""] : ["", RAW]) {
    try {
      const r = await fetch(base + name, {cache: "no-cache"});
      if (r.ok) return await r.json();
    } catch (e) { /* 다음 주소로 */ }
  }
  throw new Error(name + " 을 받지 못했어요");
}

let loadedAt = 0;
async function load(quiet) {
  try {
    const [s, m] = await Promise.all([getJSON("stats2.json"), getJSON("meta.json")]);
    S = s; M = m.data; loadedAt = Date.now();
    if (S.aug_tiers && S.aug_tiers.length) M.AUG = S.aug_tiers;   // MetaTFT 증강 등급표(매일 갱신)가 있으면 그걸 써요
    augPool.cache = null;
    $("#sub").textContent = `패치 ${S.patch || "?"} · ${S.matches.toLocaleString()}판 · ${rel(S.updated)} 갱신`;
    route(quiet === true);
  } catch (e) {
    if (quiet === true) return;      // 조용히 새로 받기가 실패하면 보던 화면을 그대로 둬요
    $("#view").innerHTML = `<div class="empty">자료를 받지 못했어요.<br><small>${esc(e.message)}</small><br><br><button class="btn" onclick="location.reload()">다시 시도</button></div>`;
  }
}

// ---------- 화면: 덱 ----------
const TIER_ORDER = {S: 0, A: 1, B: 2, C: 3, D: 4, "-": 5};
const TANK = new Set(["garg", "warmog", "sunfire", "bramble", "dclaw", "crown", "even", "steadfast", "pv", "visage", "adaptive"]);
const pinned = () => localStorage.getItem("pin") || "";
const tierBox = (t, cls = "") => `<div class="tier ${t === "-" ? "x" : t} ${cls}">${t}</div>`;

// 덱에 자주 나오는 시너지 아이콘(오른쪽 위)
function traitRow(c) {
  return c.traits.slice(0, 6).map(([t, n]) => `<span class="tb" title="${esc(nm(t))} ${n}">${img(t) ? imgTag(t, "") : esc(nm(t).slice(0, 1))}<b>${n}</b></span>`).join("");
}

// 게임 도우미처럼 촘촘한 덱 한 줄
function compRow(c) {
  const us = c.units.filter((u) => u.f >= 0.45).slice(0, 10);
  const icons = us.map((u) => unitIcon(u.u, {star: u.s3 >= 0.5 ? 3 : 0, name: true,
    items: c.carries.includes(u.u) || (u.i.length && u.i[0][1] >= 0.35) ? u.i.map((x) => x[0]) : []})).join("");
  const pin = pinned() === c.id;
  return `<a class="crow${pin ? " pinned" : ""}" href="#/comp/${enc(c.id)}">
    <div class="row">${tierBox(c.tier, "sm")}<div class="grow"><span class="name">${esc(c.name)}</span>${pin ? '<span class="tag pin">고정</span>' : ""}</div><div class="tbs">${traitRow(c)}</div></div>
    <div class="row" style="gap:6px;margin:4px 0 0"><span class="tag">${esc(c.style || c.auto_style || "")}</span>${c.src === "auto" ? '<span class="tag">자동 발견</span>' : ""}
      <span class="mut grow" style="text-align:right">평균 <b class="w">${avg(c.avg)}</b>${delta(c.d, "avg")} · 순방 ${pct(c.top4)} · 픽 ${pct(c.pick)}</span></div>
    <div class="units">${icons}</div></a>`;
}

function viewComps() {
  const st = ui.comps;
  let list = S.comps.filter((c) => st.tier === "all" || c.tier === st.tier);
  const sorters = {
    tier: (a, b) => TIER_ORDER[a.tier] - TIER_ORDER[b.tier] || a.score - b.score,
    avg: (a, b) => a.avg - b.avg, top4: (a, b) => b.top4 - a.top4, pick: (a, b) => b.pick - a.pick,
    rise: (a, b) => ((b.d && b.d[0]) || 0) - ((a.d && a.d[0]) || 0),
  };
  list = list.slice().sort(sorters[st.sort]);
  const p = pinned();
  list.sort((a, b) => (b.id === p) - (a.id === p));
  return `<div class="bar">${chips([["all", "전체"], ["S", "S"], ["A", "A"], ["B", "B"], ["C", "C"], ["D", "D"]], st.tier, "tier")}
    <select class="sort" data-sort="comps">${[["tier", "티어순"], ["avg", "평균 등수"], ["top4", "순방률"], ["pick", "픽률"], ["rise", "오름세"]].map(([v, l]) => `<option value="${v}"${v === st.sort ? " selected" : ""}>${l}</option>`).join("")}</select></div>
    <div class="list">${list.map(compRow).join("") || '<div class="empty">조건에 맞는 덱이 없어요</div>'}</div>
    <div class="mut" style="text-align:center;padding:8px">${S.comps_src === "metatft"
      ? `MetaTFT 기준 덱이에요: 전 세계 다이아 이상 최근 3일 ${(S.comps_games || 0).toLocaleString()}판.<br>픽률 0.3%보다 적은 덱은 티어 없이(–) 보여 줘요.`
      : `한국 챌린저·그랜드마스터 ${S.matches.toLocaleString()}판 · 어느 덱에도 넣지 못한 판 ${S.other.g.toLocaleString()}개는 빼고 보여 줘요.<br>판수가 30판보다 적은 덱은 티어 없이(–) 보여 줘요.`}</div>`;
}

// ---------- 배치판 (자동 배치, 참고용) ----------
function tankShare(u) {
  const r = S.units.find((x) => x.u === u);
  if (!r || !r.items.length) return 0.5;
  let t = 0, all = 0;
  for (const [i, g] of r.items) { all += g; if (TANK.has(baseItem(i))) t += g; }
  return all ? t / all : 0.5;
}

function place(row) {
  // row: [[유닛, 별, [아이템]]] -> {"r,c": 유닛줄}. 앞줄(0)은 탱커, 뒷줄(3)은 딜러를 양 끝부터.
  const cells = {};
  const put = (r, order, x) => { for (const c of order) { const k = `${r},${c}`; if (!cells[k]) { cells[k] = x; return true; } } return false; };
  const front = [3, 2, 4, 1, 5, 0, 6], backCarry = [0, 6, 1, 5, 2, 4, 3], backMid = [3, 2, 4, 1, 5, 0, 6];
  const units = row.map((x) => {
    const its = x[2] || [];
    const tankItems = its.filter((i) => TANK.has(baseItem(i))).length;
    const dmg = its.length - tankItems;
    const ts = tankShare(x[0]);
    const role = tankItems >= 1 && tankItems >= dmg ? "tank" : dmg >= 2 ? "carry" : ts >= 0.5 ? "tank" : "back";
    return {x, role};
  });
  const order = {tank: 0, carry: 1, back: 2};
  units.sort((a, b) => order[a.role] - order[b.role] || cost(b.x[0]) - cost(a.x[0]));
  for (const {x, role} of units) {
    if (role === "tank") put(0, front, x) || put(1, front, x);
    else if (role === "carry") put(3, backCarry, x) || put(2, backCarry, x);
    else put(3, backMid, x) || put(2, backMid, x) || put(1, front, x);
  }
  return cells;
}

function hexBoard(row) {
  const cells = place(row);
  let h = "";
  for (let r = 0; r < 4; r++) {
    h += `<div class="hrow${r % 2 ? " odd" : ""}">`;
    for (let c = 0; c < 7; c++) {
      const x = cells[`${r},${c}`];
      h += x ? `<a class="hex k${cost(x[0])}" href="#/unit/${enc(x[0])}">${x[1] > 1 ? `<span class="st">${"★".repeat(x[1])}</span>` : ""}<span class="hn">${esc(nm(x[0]).replace(/\s*\(.*\)/, "").slice(0, 4))}</span>${imgTag(x[0], "")}${x[2].length ? `<span class="hi">${x[2].slice(0, 3).map((i) => `<i>${imgTag(i, "") || esc(itemChar(i))}</i>`).join("")}</span>` : ""}</a>`
                : `<span class="hex hx0"></span>`;
    }
    h += "</div>";
  }
  return `<div class="hboard">${h}</div>`;
}

// 레벨 보드에서 켜지는 시너지: 아이콘 + 이름 + 유닛 수
function traitStrip(row) {
  return activeTraits(row.map((x) => x[0])).filter((t) => t.lv > 0 || t.t.startsWith("uq:")).map((t) => {
    const cls = t.t.startsWith("uq:") ? "l3" : t.lv >= t.max ? "l3" : t.lv >= 2 ? "l2" : "l1";
    return `<a class="tchip ${cls}" href="#/trait/${enc(t.t)}">${imgTag(t.t, "")}<span>${esc(nm(t.t))}</span><b>${t.n}</b></a>`;
  }).join("");
}

// 레벨 보드의 아이템: 필요한 재료 개수 + 완성 아이템과 조합식
function itemPanel(row) {
  const full = [];
  for (const x of row) for (const i of x[2] || []) full.push(i);
  if (!full.length) return "";
  const comp = {};
  for (const i of full) {
    const r = M.I && M.I[baseItem(i)] ? M.I[baseItem(i)][1].split(" ") : [];
    for (const c of r) comp[c] = (comp[c] || 0) + 1;
  }
  const comps = Object.entries(comp).sort((a, b) => b[1] - a[1]).map(([c, n]) => `<span title="${esc((M.C && M.C[c]) || c)}">${imgTag(c, "") || esc(((M.CS && M.CS[c]) || c).slice(0, 1))}<b>${n}</b></span>`).join("");
  const seen = new Set();
  const grid = full.filter((i) => !seen.has(i) && seen.add(i)).map((i) => {
    const r = M.I && M.I[baseItem(i)] ? M.I[baseItem(i)][1].split(" ") : [];
    const rec = r.map((c) => `<span class="ii">${imgTag(c, "") || esc(((M.CS && M.CS[c]) || c).slice(0, 1))}</span>`).join("+");
    return `<div><span class="ii">${imgTag(i, "")}</span><span class="in">${esc(nm(i))}</span><span class="rc">${rec}</span></div>`;
  }).join("");
  return `<h3>이 레벨 아이템</h3>${comps ? `<div class="comps">${comps}</div>` : ""}<div class="igrid">${grid}</div>`;
}

// 1~10레벨 모두: 기록이 있는 레벨은 그대로, 없는 레벨은 그 덱 유닛으로 추정해요.
function allLevels(c) {
  const real = c.levels || {};
  const freq = {};
  for (const u of c.units) freq[u.u] = u.f;
  const canBuy = (L, u) => {
    const odds = (M.ODDS && M.ODDS[String(Math.min(L, 10))]) || [100, 100, 100, 100, 100];
    const k = cost(u);
    return k >= 1 && k <= 5 && odds[k - 1] > 0;
  };
  const out = {};
  const have = Object.keys(real).map(Number).sort((a, b) => a - b);
  for (let L = 1; L <= 10; L++) {
    if (real[L]) { out[L] = {row: real[L], est: false}; continue; }
    const up = have.find((x) => x > L), down = [...have].reverse().find((x) => x < L);
    let row;
    if (up) {
      // 위 레벨 보드에서 그 레벨에 살 수 있고 자주 쓰는 유닛부터 L명
      row = real[up].filter((x) => canBuy(L, x[0])).sort((a, b) => (freq[b[0]] || 0) - (freq[a[0]] || 0) || cost(a[0]) - cost(b[0]));
      if (row.length < L) {
        const more = c.units.filter((u) => canBuy(L, u.u) && !row.some((x) => x[0] === u.u)).map((u) => [u.u, 1, []]);
        row = row.concat(more);
      }
      row = row.slice(0, L).map((x) => [x[0], L <= 3 ? 1 : Math.min(x[1], 2), L >= 5 ? x[2] : []]);
    } else if (down) {
      row = real[down].slice();
      for (const u of c.units) if (row.length < L && !row.some((x) => x[0] === u.u)) row.push([u.u, 1, []]);
    } else {
      row = c.units.filter((u) => canBuy(L, u.u)).slice(0, L).map((u) => [u.u, 1, []]);
    }
    if (row.length) out[L] = {row, est: true};
  }
  return out;
}

function viewComp(id) {
  const c = S.comps.find((x) => x.id === id);
  if (!c) return `<div class="empty">이 덱을 찾지 못했어요</div>`;
  setTitle(c.name);
  const tab = ui.compTab || "board";
  const LV = allLevels(c);
  const lvKeys = Object.keys(LV);
  const realKeys = Object.keys(c.levels || {});
  let lv = ui.compLv && LV[ui.compLv] ? ui.compLv : (realKeys.includes("8") ? "8" : realKeys[realKeys.length - 1] || lvKeys[lvKeys.length - 1]);
  const head = `<div class="crow static"><div class="row">${tierBox(c.tier, "sm")}<div class="grow"><span class="name">${esc(c.name)}</span></div><div class="tbs">${traitRow(c)}</div></div>
      <div class="row ov-only" style="gap:6px;margin:4px 0 0"><span class="tag">${esc(c.style || c.auto_style || "")}</span><span class="mut cline">평균 <b>${c.avg.toFixed(2)}</b> · 순방 ${pct(c.top4)} · 픽 ${pct(c.pick)}</span><span class="grow"></span>
<button class="btn sm" data-act="tcode" data-units="${esc(((LV[lv] || {}).row || []).map((r) => r[0]).join(","))}" data-what="Lv.${lv}">팀 코드</button><button class="btn ghost sm" data-act="pin" data-id="${esc(c.id)}">${pinned() === c.id ? "고정 풀기" : "고정"}</button></div>
      <div class="row ov-hide" style="gap:6px;margin:4px 0 0"><span class="tag">${esc(c.style || c.auto_style || "")}</span>${c.src === "auto" ? '<span class="tag">자동 발견</span>' : ""}<span class="grow"></span>
      <button class="btn sm" data-act="tcode" data-units="${esc(((LV[lv] || {}).row || []).map((r) => r[0]).join(","))}" data-what="Lv.${lv}">팀 코드</button><button class="btn ghost sm" data-act="pin" data-id="${esc(c.id)}">${pinned() === c.id ? "고정 풀기" : "이 덱 고정"}</button></div>
      <div class="ov-hide" style="margin-top:8px">${statGrid(c, [["평균 레벨", c.lv]])}</div></div>`;
  const tabs = [["board", "배치"], ["units", "유닛·아이템"], ["opts", "옵션"], ["augs", "증강"], ["guide", "공략·흐름"]];
  let body = "";
  if (tab === "board") {
    const lvd = Object.entries(c.lvd || {}).map(([k, v]) => `<div class="lvd"><span>${k}레벨</span><div class="pbar"><i style="width:${(v * 100).toFixed(0)}%"></i></div><span>${pct(v)}</span></div>`).join("");
    const cur = LV[lv];
    body = lvKeys.length ? `<div class="lvtabs">${lvKeys.map((k) => `<button class="${k === String(lv) ? "on" : ""}${LV[k].est ? " est" : ""}" data-lv="${k}">Lv.${k}</button>`).join("")}</div>
      <div class="trow">${traitStrip(cur.row)}</div>
      ${hexBoard(cur.row)}
      <div class="mut" style="margin:6px 2px">${cur.est ? "<b class=\"w\">추정</b> 이 레벨은 게임 기록이 없어서, 이 덱 유닛 중 이 레벨 상점에 나오는 코스트로 구성을 추정했어요." : "이 레벨에서 상위권이 가장 많이 쓴 유닛·별·아이템이에요."} 자리는 아이템을 보고 자동으로 놓은 참고용이에요.</div>
      ${itemPanel(cur.row)}
      <h3>마지막 레벨 분포</h3><div class="sec">${lvd}</div>` : `<div class="empty">판수가 적어 레벨별 구성을 아직 못 만들었어요</div>`;
  } else if (tab === "units") {
    body = `<div class="sec"><table class="t"><tr><th>유닛 · 자주 든 아이템</th><th>등장</th><th>3성</th></tr>${c.units.map((u) => `<tr class="link" data-href="#/unit/${enc(u.u)}"><td><div class="row">${unitIcon(u.u, {star: u.s3 >= 0.5 ? 3 : 0})}<div><div>${esc(nm(u.u))}</div><div class="mut">${u.i.map((x) => itemIcon(x[0]) + esc(nm(x[0]))).join(" ")}</div></div></div></td><td>${pct(u.f)}</td><td>${pct(u.s3)}</td></tr>`).join("")}</table></div>
      ${carryRecipes(c)}`;
  } else if (tab === "opts") {
    body = (c.opts || []).length ? `<div class="sec">${c.opts.map((o) => `<div class="kv"><span class="row" style="gap:4px">${o.add.map((u) => unitIcon(u)).join("")}</span><span class="mut" style="text-align:right">${o.g.toLocaleString()}판<br>평균 <b class="w">${avg(o.avg)}</b>${o.top4 != null ? ` · 순방 ${pct(o.top4)}` : ""}</span></div>`).join("")}</div>
      <div class="mut">${c.src === "mt" ? "가장 많이 가는 레벨에서 핵심 유닛 말고 함께 쓴 유닛 조합이에요 (그 구성의 평균 등수)." : "8레벨 이상에서 핵심 유닛 말고 함께 쓴 유닛 조합이에요."}</div>` : `<div class="empty">옵션을 만들 만큼 판수가 모이지 않았어요</div>`;
  } else if (tab === "augs") {
    const dag = (c.augs || []).map(([a, why]) => `<div class="kv"><span>${augTier(a)}${esc(a)}</span><span class="mut">${esc(why)}</span></div>`).join("");
    body = `${dag ? `<h3>이 덱 추천 증강</h3><div class="sec">${dag}</div>` : '<div class="note">이 덱은 공략 자료에 추천 증강이 없어요. 아래 전체 등급표를 참고하세요.</div>'}
      <a class="btn ghost" href="#/augs">증강 등급표 전체 보기</a>`;
  } else {
    const g = c.guide || {};
    const guide = [["운영", g.p], ["배치", g.pos], ["참고", g.nt]].filter((x) => x[1]).map(([k, v]) => `<div class="note"><b>${k}</b> ${esc(v)}</div>`).join("");
    body = `${guide || '<div class="note">공략 글이 없는 덱이에요.</div>'}${c.h && c.h.length > 1 ? `<h3>흐름</h3><div class="sec">${spark(c.h)}</div>` : ""}`;
  }
  const core = c.units.filter((u) => u.f >= 0.5).map((u) => u.u).slice(0, 10);
  return `${head}<div class="ctabs">${tabs.map(([k, l]) => `<button class="${k === tab ? "on" : ""}" data-ctab="${k}">${l}</button>`).join("")}</div>${body}
    <div class="actions"><button class="btn" data-act="tcode" data-units="${esc(((LV[lv] || {}).row || []).map((r) => r[0]).join(","))}" data-what="Lv.${lv}">팀 코드 복사 (Lv.${lv})</button><button class="btn ghost" data-act="share">링크 공유</button><a class="btn ghost" href="#/build/${core.map(enc).join(",")}">덱 짜기에서 열기</a></div>`;
}

// ---------- 게임 "팀 코드 붙여넣기"용 코드 ----------
// 모양: "02" + 챔피언 10칸(16진수 3글자, 빈칸 000) + 시즌 이름. 번호표는 teamcodes.json
let TC = null;
async function teamCodes() {
  if (TC === null) { try { TC = await getJSON("teamcodes.json"); } catch (e) { TC = false; } }
  return TC;
}
teamCodes();
function teamCode(units) {
  if (!TC || !TC.c) return "";
  const codes = units.map((u) => TC.c[u]).filter(Boolean).slice(0, 10);
  if (!codes.length) return "";
  while (codes.length < 10) codes.push("000");
  return "02" + codes.join("") + (TC.set || "TFTSet19");
}
async function copyText(t) {
  if (window.Clip && window.Clip.copy && window.Clip.copy(t)) return true;   // 안드로이드 앱
  try { await navigator.clipboard.writeText(t); return true; } catch (e) { /* 아래 방법으로 */ }
  const ta = document.createElement("textarea");
  ta.value = t; ta.style.position = "fixed"; ta.style.opacity = "0";
  document.body.appendChild(ta); ta.select();
  let ok = false;
  try { ok = document.execCommand("copy"); } catch (e) { ok = false; }
  ta.remove();
  return ok;
}
function toast(msg) {
  let el = document.querySelector(".toast");
  if (!el) { el = document.createElement("div"); el.className = "toast"; document.body.appendChild(el); }
  el.textContent = msg; el.classList.add("on");
  clearTimeout(toast.t); toast.t = setTimeout(() => el.classList.remove("on"), 2600);
}
async function copyTeam(units, what) {
  await teamCodes();
  const code = teamCode(units);
  if (!code) { toast("팀 코드 번호표를 아직 받지 못했어요"); return; }
  const ok = await copyText(code);
  toast(ok ? `${what} 팀 코드를 복사했어요. 게임 › 내 팀 › 팀 코드 붙여넣기` : "복사하지 못했어요: " + code);
}

function augTier(name) {
  const a = (M.AUG || []).find((x) => x[2] === name);
  return a ? `<span class="tier ${esc(a[0])} xs">${esc(a[0])}</span>` : "";
}

// 딜러 아이템과 재료 조합
function carryRecipes(c) {
  const rows = c.units.filter((u) => u.i.length >= 2 && u.f >= 0.4).slice(0, 4).map((u) => {
    const its = u.i.map(([i]) => {
      const b = baseItem(i);
      const rec = M.I && M.I[b] ? M.I[b][1].split(" ").map((x) => `${itemIcon(x)}${esc((M.CS && M.CS[x]) || x)}`).join(" + ") : "";
      return `<div class="kv"><span>${itemIcon(i)}${esc(nm(i))}</span><span class="mut">${rec}</span></div>`;
    }).join("");
    return `<div class="sec"><div class="row" style="margin-bottom:4px">${unitIcon(u.u)}<b>${esc(nm(u.u))}</b></div>${its}</div>`;
  }).join("");
  return rows ? `<h3>딜러 아이템과 재료</h3>${rows}` : "";
}

// ---------- 화면: 챔피언 ----------
function viewUnits() {
  const st = ui.units;
  const q = st.q.trim();
  let list = S.units.filter((u) => (!st.cost || u.c === st.cost) && (!q || nm(u.u).includes(q) || u.u.toLowerCase().includes(q.toLowerCase())));
  const so = {avg: (a, b) => a.avg - b.avg, top4: (a, b) => b.top4 - a.top4, pick: (a, b) => b.pick - a.pick,
              rise: (a, b) => ((b.d && b.d[0]) || 0) - ((a.d && a.d[0]) || 0)};
  list = list.slice().sort(so[st.sort]);
  const rows = list.map((u) => `<tr class="link" data-href="#/unit/${enc(u.u)}"><td><div class="row">${unitIcon(u.u)}<span>${esc(nm(u.u))}</span></div></td>
    <td>${avg(u.avg)}${delta(u.d, "avg")}</td><td>${pct(u.top4)}</td><td>${pct(u.win)}</td><td>${pct(u.pick)}</td></tr>`).join("");
  return `<input class="search" data-q="units" placeholder="챔피언 이름" value="${esc(st.q)}">
    <div class="bar">${chips([[0, "전체"], [1, "1코"], [2, "2코"], [3, "3코"], [4, "4코"], [5, "5코"], [7, "특수"]], st.cost, "cost")}
    <select class="sort" data-sort="units">${[["avg", "평균 등수"], ["top4", "순방률"], ["pick", "픽률"], ["rise", "오름세"]].map(([v, l]) => `<option value="${v}"${v === st.sort ? " selected" : ""}>${l}</option>`).join("")}</select></div>
    <div class="sec"><table class="t"><tr><th>챔피언</th><th>평균</th><th>순방</th><th>1등</th><th>픽률</th></tr>${rows}</table></div>`;
}

function viewUnit(u) {
  const r = S.units.find((x) => x.u === u);
  setTitle(nm(u));
  const traits = (S.unit_traits[u] || []).map((t) => `<a class="trait" href="#/trait/${enc(t)}">${traitIcon(t)}${esc(nm(t))}</a>`).join("");
  const lock = M.LOCK && M.LOCK[u] ? `<div class="note"><b>해금</b> ${esc(M.LOCK[u])}</div>` : "";
  if (!r) return `<div class="sec"><div class="row">${unitIcon(u, {big: true})}<div><div class="name">${esc(nm(u))}</div><div class="mut">${cost(u)}코스트</div></div></div><div style="margin-top:8px">${traits}</div>${lock}</div><div class="empty">아직 통계가 없어요</div>`;
  const stars = Object.entries(r.star).map(([s, [g, a]]) => `<tr><td>${"★".repeat(+s)}</td><td>${g.toLocaleString()}</td><td>${avg(a)}</td></tr>`).join("");
  const items = r.items.map(([i, g, a, t4]) => `<tr class="link" data-href="#/item/${enc(i)}"><td>${itemIcon(i)}${esc(nm(i))}</td><td>${g}</td><td>${avg(a)}</td><td>${pct(t4)}</td></tr>`).join("");
  const inComps = S.comps.map((c) => [c, c.units.find((x) => x.u === u)]).filter(([, x]) => x && x.f >= 0.4)
    .sort((a, b) => a[0].score - b[0].score).slice(0, 8)
    .map(([c, x]) => `<a class="kv" href="#/comp/${enc(c.id)}"><span><span class="tier ${c.tier === "-" ? "x" : c.tier}" style="display:inline-grid;width:22px;height:22px;font-size:12px;margin-right:6px">${c.tier}</span>${esc(c.name)}</span><span class="mut">등장 ${pct(x.f)}</span></a>`).join("");
  return `<div class="sec"><div class="row">${unitIcon(u, {big: true})}<div class="grow"><div class="name">${esc(nm(u))}</div><div class="mut t${cost(u)}">${cost(u)}코스트 · ${r.g.toLocaleString()}판</div></div></div>
      <div style="margin:8px 0">${traits}</div>${lock}${statGrid(r)}</div>
    <h2>별 단계별</h2><div class="sec"><table class="t"><tr><th>단계</th><th>판수</th><th>평균</th></tr>${stars}</table></div>
    <h2>추천 아이템</h2><div class="sec"><table class="t"><tr><th>아이템</th><th>판수</th><th>평균</th><th>순방</th></tr>${items || '<tr><td colspan="4" class="mut">자료가 적어요</td></tr>'}</table></div>
    ${inComps ? `<h2>이 챔피언이 들어가는 덱</h2><div class="sec">${inComps}</div>` : ""}`;
}

// ---------- 화면: 아이템 ----------
const KINDS = [["full", "완성"], ["emblem", "상징"], ["artifact", "유물"], ["radiant", "빛나는"], ["comp", "재료"], ["other", "기타"]];

function viewItems() {
  const st = ui.items;
  const q = st.q.trim();
  let list = S.items.filter((i) => i.k === st.kind && (!q || nm(i.i).includes(q)));
  const so = {avg: (a, b) => a.avg - b.avg, dp: (a, b) => a.dp - b.dp, top4: (a, b) => b.top4 - a.top4, pick: (a, b) => b.g - a.g};
  list = list.slice().sort(so[st.sort]);
  const rows = list.map((i) => `<tr class="link" data-href="#/item/${enc(i.i)}"><td>${itemIcon(i.i)}${esc(nm(i.i))}</td><td>${avg(i.avg)}</td><td class="${i.dp < -0.05 ? "good" : i.dp > 0.05 ? "bad" : ""}">${i.dp > 0 ? "+" : ""}${i.dp.toFixed(2)}</td><td>${pct(i.top4)}</td><td>${i.g.toLocaleString()}</td></tr>`).join("");
  return `<input class="search" data-q="items" placeholder="아이템 이름" value="${esc(st.q)}">
    <div class="bar">${chips(KINDS, st.kind, "kind")}
    <select class="sort" data-sort="items">${[["avg", "평균 등수"], ["dp", "등수 변화"], ["top4", "순방률"], ["pick", "많이 쓴 순"]].map(([v, l]) => `<option value="${v}"${v === st.sort ? " selected" : ""}>${l}</option>`).join("")}</select></div>
    <div class="sec"><table class="t"><tr><th>아이템</th><th>평균</th><th>변화</th><th>순방</th><th>판수</th></tr>${rows || '<tr><td colspan="4" class="mut">없어요</td></tr>'}</table></div>
    <div class="mut">평균은 그 아이템을 든 판의 평균 등수예요. 변화는 그 아이템을 든 챔피언이 평소보다 몇 등 좋아지는지(−가 좋음)예요.</div>`;
}

function viewItem(id) {
  const r = S.items.find((x) => x.i === id);
  setTitle(nm(id));
  const b = baseItem(id);
  const recipe = M.I && M.I[b] ? M.I[b][1].split(" ").map((c) => (M.C && M.C[c]) || c).join(" + ") : "";
  if (!r) return `<div class="empty">아직 통계가 없어요</div>`;
  const by = r.by.map(([u, c]) => `<a href="#/unit/${enc(u)}" style="display:inline-block;margin:0 6px 6px 0;text-align:center">${unitIcon(u, {label: `${c}판`})}</a>`).join("");
  return `<div class="sec"><div class="row">${img(id) ? `<span class="ii big">${imgTag(id, "")}</span>` : ""}<div class="name">${esc(nm(id))}</div></div><div class="mut">${recipe ? esc(recipe) + " · " : ""}${r.g.toLocaleString()}판</div>
      <div style="margin-top:10px">${statGrid(r)}</div></div>
    <h2>많이 드는 챔피언</h2><div class="grid">${by}</div>`;
}

// ---------- 화면: 시너지 ----------
function viewTraits() {
  const st = ui.traits;
  const list = S.traits.filter((t) => t.uq === st.uq);
  const cards = list.map((t) => {
    const info = traitInfo(t.t);
    const rows = t.levels.map((l) => `<tr><td>${l.n ? `${l.n}명` : `${l.lv}단계`}</td><td>${avg(l.avg)}</td><td>${pct(l.top4)}</td><td>${pct(l.pick)}</td></tr>`).join("");
    return `<a class="card" href="#/trait/${enc(t.t)}"><div class="row">${img(t.t) ? `<span class="ti big">${imgTag(t.t, "")}</span>` : ""}<div class="grow"><div class="name">${esc(nm(t.t))}</div>
      <div class="mut">${info ? esc(info[2]) + " · " : ""}${t.g.toLocaleString()}판</div></div></div>
      <table class="t" style="margin-top:6px"><tr><th>단계</th><th>평균</th><th>순방</th><th>픽률</th></tr>${rows}</table></a>`;
  }).join("");
  return `<div class="bar">${chips([[false, "일반 시너지"], [true, "고유 시너지"]], st.uq, "uq")}</div>${cards}`;
}

function viewTrait(t) {
  setTitle(nm(t));
  const info = traitInfo(t);
  const uq = (M.UQ || []).find((q) => "uq:" + q[0] === t);
  const r = S.traits.find((x) => x.t === t);
  const units = info ? info[4].split(" ") : uq ? [uq[1]] : [];
  const icons = units.sort((a, b) => cost(a) - cost(b)).map((u) => `<a href="#/unit/${enc(u)}" style="display:inline-block;margin:0 6px 6px 0">${unitIcon(u, {label: nm(u)})}</a>`).join("");
  const rows = r ? r.levels.map((l) => `<tr><td>${l.n ? `${l.n}명` : `${l.lv}단계`}</td><td>${l.g.toLocaleString()}</td><td>${avg(l.avg)}</td><td>${pct(l.top4)}</td><td>${pct(l.win)}</td></tr>`).join("") : "";
  return `<div class="sec"><div class="row">${img(t) ? `<span class="ti big">${imgTag(t, "")}</span>` : ""}<div class="name">${esc(nm(t))}</div></div>${info ? `<div class="mut">${esc(info[2])}</div><div class="note">${esc(info[3])}</div>` : ""}${uq ? `<div class="note">${esc(uq[2])}</div>` : ""}</div>
    <h2>챔피언</h2><div class="grid">${icons}</div>
    ${rows ? `<h2>단계별 통계</h2><div class="sec"><table class="t"><tr><th>단계</th><th>판수</th><th>평균</th><th>순방</th><th>1등</th></tr>${rows}</table></div>` : ""}`;
}

// ---------- 화면: 덱 짜기 ----------
let board = [];

function activeTraits(units) {
  const cnt = {};
  for (const u of new Set(units)) for (const t of S.unit_traits[u] || []) cnt[t] = (cnt[t] || 0) + 1;
  return Object.entries(cnt).map(([t, n]) => {
    const bp = S.trait_bp[t] || (t.startsWith("uq:") ? [1] : []);
    let lv = 0;
    bp.forEach((b, i) => { if (n >= b) lv = i + 1; });
    const next = bp.find((b) => b > n);
    return {t, n, lv, bp, next, max: bp.length};
  }).sort((a, b) => (b.lv > 0) - (a.lv > 0) || b.lv / (b.max || 1) - a.lv / (a.max || 1) || b.n - a.n);
}

function viewBuild(arg) {
  if (arg !== undefined) board = arg ? arg.split(",").map(decodeURIComponent).filter((u) => M.U[u]).slice(0, 12) : [];
  const set = new Set(board);
  const tr = activeTraits(board);
  const style = (x) => (x.lv === 0 ? "off" : x.lv >= x.max ? "on3" : x.lv >= 2 ? "on2" : "on1");
  const traits = tr.map((x) => `<span class="trait ${style(x)}">${traitIcon(x.t)}<b>${x.n}</b>${esc(nm(x.t))}<span class="mut">${x.bp.join("/")}</span></span>`).join("");
  const match = S.comps.map((c) => {
    const core = c.units.filter((u) => u.f >= 0.5).map((u) => u.u);
    const hit = core.filter((u) => set.has(u)).length;
    return {c, core, hit, score: core.length ? hit / core.length : 0};
  }).filter((m) => m.hit >= 2).sort((a, b) => b.score - a.score || a.c.score - b.c.score).slice(0, 4);
  const matches = match.map((m) => {
    const missing = m.core.filter((u) => !set.has(u));
    return `<div class="card"><a class="row" href="#/comp/${enc(m.c.id)}"><div class="tier ${m.c.tier === "-" ? "x" : m.c.tier}">${m.c.tier}</div><div class="grow"><div class="name">${esc(m.c.name)}</div><div class="mut">핵심 유닛 ${m.hit}/${m.core.length} · 평균 ${avg(m.c.avg)}등</div></div></a>
      ${missing.length ? `<div class="mut" style="margin-top:6px">더하면 좋은 유닛</div><div class="units">${missing.map((u) => `<span data-add="${esc(u)}">${unitIcon(u)}</span>`).join("")}</div>` : ""}</div>`;
  }).join("");
  const q = ui.build.q.trim();
  const pool = Object.keys(M.U).filter((u) => !q || nm(u).includes(q) || u.toLowerCase().includes(q.toLowerCase()))
    .sort((a, b) => cost(a) - cost(b) || nm(a).localeCompare(nm(b), "ko"));
  const grid = pool.map((u) => `<span data-toggle="${esc(u)}">${unitIcon(u, {label: nm(u), sel: set.has(u)})}</span>`).join("");
  const slots = board.map((u) => `<span data-del="${esc(u)}">${unitIcon(u)}</span>`).join("") || '<span class="mut" style="padding:12px">비어 있어요. 넣은 챔피언을 다시 누르면 빠져요.</span>';
  const n = board.length;
  return `<div class="bhead"><b>내 덱</b><span class="mut">${n ? `챔피언 ${n}명` : "아래 챔피언을 눌러 넣어 보세요"}</span></div>
    <div class="slots">${slots}</div>
    ${n ? `<div class="bacts"><button class="btn sm" data-act="tcode" data-units="${esc(board.join(","))}" data-what="이 덱">팀 코드 복사</button><button class="btn ghost sm" data-act="share">링크 공유</button><button class="btn ghost sm" data-act="clear">비우기</button></div>` : ""}
    <div style="margin:10px 0">${traits || ""}</div>
    ${matches ? `<h2>비슷한 덱</h2>${matches}` : ""}
    <h2>챔피언</h2><input class="search" data-q="build" placeholder="챔피언 이름" value="${esc(ui.build.q)}">
    <div class="grid">${grid}</div>`;
}

function setBoard(next) {
  board = next;
  history.replaceState(null, "", "#/build/" + board.map(enc).join(","));
  render(viewBuild(), true);
}

// ---------- 화면: 더보기 ----------
// ---------- 전체 메뉴 ----------
function viewMore() {
  setTitle("메뉴");
  const g = (title, items) => `<div class="mgrp"><h3>${title}</h3><div class="mgrid">${items.map(([href, label, hot, sub]) =>
    `<a class="mitem" href="${href}"><span>${hot ? '<i class="hot">●</i>' : ""}${esc(label)}</span>${sub ? `<small>${esc(sub)}</small>` : ""}</a>`).join("")}</div></div>`;
  return g("조합", [["#/comps", "덱 티어", 1, "MetaTFT 다이아 이상"], ["#/early", "초반 빌드업", 1, "스테이지별 초반 조합"], ["#/build", "덱 짜기", 0, "팀 코드 복사"]])
    + g("통계", [["#/augs", "증강 등급", 1, "전체 증강 티어"], ["#/units", "챔피언", 0], ["#/items", "아이템", 0], ["#/traits", "시너지", 0], ["#/trend", "추세", 1, "뜨는 덱·지는 덱"]])
    + g("도구", [["#/scan", "증강 고르기 도우미", 0, "화면 읽고 등급 띄우기"], ["#/ladder", "랭킹표", 0, "한국 챌린저·그마"]])
    + g("정보", [["#/odds", "확률·시즌 정보", 1, "상점 확률·챔피언 수·해금"], ["#/info", "자료 정보", 0]])
    + `<h2>휴대폰 홈 화면에 추가</h2>
    <div class="note">아이폰: 사파리 아래 공유 버튼 › <b>홈 화면에 추가</b><br>안드로이드: 크롬 오른쪽 위 ⋮ › <b>홈 화면에 추가</b> 또는 <b>앱 설치</b><br>그러면 앱처럼 전체 화면으로 열려요.</div>`;
}

// ---------- 추세: 최근 며칠 동안 픽률·평균 등수가 어떻게 바뀌었는지 ----------
function viewTrend() {
  setTitle("추세");
  const rows = S.comps.filter((c) => (c.trend || []).length >= 3).map((c) => {
    const t = c.trend, f = t[0], l = t[t.length - 1];
    return {c, dp: l[1] - f[1], da: l[2] - f[2], days: t.length};
  });
  if (!rows.length) return `<div class="empty">추세 자료가 아직 없어요</div>`;
  const mode = ui.trend || "up";
  const sorted = rows.slice().sort(mode === "up" ? (x, y) => y.dp - x.dp : mode === "down" ? (x, y) => x.dp - y.dp : (x, y) => x.da - y.da);
  const sign = (v, d) => (v > 0 ? "+" : "") + v.toFixed(d);
  const list = sorted.slice(0, 15).map(({c, dp, da, days}) => `<a class="card" href="#/comp/${enc(c.id)}">
      <div class="row">${tierBox(c.tier, "sm")}<div class="grow"><span class="name">${esc(c.name)}</span></div>
        <span class="mut" style="text-align:right">픽 <b class="${dp >= 0 ? "up" : "dn"}">${sign(dp * 100, 1)}%p</b><br>평균 <b class="${da <= 0 ? "up" : "dn"}">${sign(da, 2)}</b></span></div>
      ${spark(c.trend.map((x) => [x[0], x[1], x[2]]))}</a>`).join("");
  return `<div class="bar">${chips([["up", "뜨는 덱"], ["down", "지는 덱"], ["better", "성적이 좋아진 덱"]], mode, "trend")}</div>
    ${list}<div class="mut" style="text-align:center;padding:8px">MetaTFT 날짜별 자료 (최근 ${Math.max(...rows.map((r) => r.days))}일) · 처음 날과 마지막 날을 비교해요.</div>`;
}

// ---------- 초반 빌드업: 스테이지마다 많이 쓰는 초반 조합 ----------
function viewEarly() {
  setTitle("초반 빌드업");
  const E = S.early;
  if (!E || !E.s) return `<div class="empty">초반 빌드업 자료가 아직 없어요</div>`;
  const stages = Object.keys(E.s);
  const st = stages.includes(String(ui.early)) ? String(ui.early) : stages.includes("3") ? "3" : stages[0];
  const next = E.s[String(+st + 1)] || [];
  const card = (r, i) => `<div class="card" id="e${st}-${i}">
      <div class="row" style="justify-content:space-between"><b>라운드 승률 ${pct(r.wr)}</b><span class="mut">최종 평균 ${r.avg.toFixed(2)}등 · 사용 ${pct(r.sh)}</span></div>
      <div class="units">${r.u.map(([u, star]) => `<a href="#/unit/${enc(u)}">${unitIcon(u, {star: star >= 2 ? star : 0, name: true})}</a>`).join("")}</div>
      ${r.nx && r.nx.length && next.length ? `<div class="mut">다음 스테이지로 이어지는 조합</div>${r.nx.map((j) => next[j] ? `<button class="nxt" data-early="${+st + 1}" data-ej="${j}">${next[j].u.slice(0, 5).map(([u]) => esc(nm(u).replace(/\s*\(.*\)/, ""))).join(" · ")} ›</button>` : "").join("")}` : ""}
    </div>`;
  return `<div class="bar">${chips(stages.map((k) => [k, `${k}스테이지`]), st, "early")}</div>
    <div class="mut" style="margin:0 2px 8px">${st}스테이지에 상위권이 많이 쓰는 조합이에요. 라운드 승률이 높은 순서예요.</div>
    ${E.s[st].map(card).join("")}
    <div class="mut" style="text-align:center;padding:8px">MetaTFT 초반 조합 자료 · 표본 ${(E.n || 0).toLocaleString()}판</div>`;
}

// ---------- 확률·시즌 정보 ----------
function viewOdds() {
  setTitle("확률·시즌 정보");
  const odds = M.ODDS || {}, copies = M.COPIES || {}, npool = M.NPOOL || {};
  const head = [1, 2, 3, 4, 5].map((k) => `<th><span class="k${k}c">${k}코</span></th>`).join("");
  const rows = Object.keys(odds).sort((a, b) => a - b).map((lv) => `<tr><td>${lv}</td>${odds[lv].map((v) => `<td class="${v ? "" : "mut"}">${v}%</td>`).join("")}</tr>`).join("");
  const pool = [1, 2, 3, 4, 5].map((k) => `<tr><td><span class="k${k}c">${k}코</span></td><td>${copies[k] || "-"}장</td><td>${npool[k] || "-"}명</td><td>${copies[k] && npool[k] ? (copies[k] * npool[k]).toLocaleString() : "-"}장</td></tr>`).join("");
  const lock = Object.entries(M.LOCK || {}).map(([u, how]) => `<div class="kv" style="align-items:center">${unitIcon(u)}<span class="grow" style="padding-left:10px">${esc(how)}</span></div>`).join("");
  const info = M.INFO || {};
  return `<div class="sec"><div class="kv"><span>패치</span><span>${esc(info.patch || S.patch || "")} ${info.date ? `· ${esc(info.date)}` : ""}</span></div>${info.next ? `<div class="mut" style="padding-top:6px">${esc(info.next)}</div>` : ""}</div>
    <h2>레벨별 상점 확률</h2><div class="sec"><table class="t"><tr><th>레벨</th>${head}</tr>${rows}</table></div>
    <h2>챔피언 수</h2><div class="sec"><table class="t"><tr><th>코스트</th><th>한 챔피언 장수</th><th>챔피언 종류</th><th>전체</th></tr>${pool}</table>
      <div class="mut" style="margin-top:6px">3성 하나에 같은 챔피언 9장이 필요해요. 다른 사람이 들고 있는 만큼 덜 나와요.</div></div>
    ${lock ? `<h2>해금 챔피언</h2><div class="sec">${lock}</div>` : ""}`;
}

async function viewLadder() {
  setTitle("랭킹표");
  if (!L) { try { L = await getJSON("stats.json"); } catch (e) { return `<div class="empty">랭킹표를 받지 못했어요</div>`; } }
  const rows = (L.ladder || []).map((p) => `<tr><td>${p.r}</td><td style="text-align:left">${esc(p.name || "(이름 없음)")}</td><td>${p.tier === "CHALLENGER" ? "챌" : "그마"}</td><td>${p.lp.toLocaleString()}</td><td>${p.w + p.l}</td></tr>`).join("");
  return `<div class="sec"><table class="t"><tr><th>#</th><th style="text-align:left">이름</th><th>티어</th><th>LP</th><th>판</th></tr>${rows}</table></div>`;
}

function viewAugs() {
  setTitle("증강 등급");
  const q = (ui.augs.q || "").trim();
  const ft = ui.augs.t || "all";
  const p = S.comps.find((c) => c.id === pinned());
  const pinAugs = new Set(p ? (p.augs || []).map((a) => a[0]) : []);
  if (AUGALL === null && !augMatch.loading) {     // 증강 그림은 전체 증강 목록(augments.json)에 있어요
    augMatch.loading = getJSON("augments.json").then((j) => { AUGALL = j; }, () => { AUGALL = false; })
      .then(() => { augPool.cache = null; if (location.hash.startsWith("#/augs")) render(viewAugs(), true); });
  }
  const pic = new Map(((AUGALL && AUGALL.a) || []).map((x) => [x[0], x[2]]));
  const all = (M.AUG || []).filter((a) => !q || a[2].includes(q) || chosung(a[2]).includes(q));
  const cnt = {};
  for (const a of all) cnt[a[0]] = (cnt[a[0]] || 0) + 1;
  const tiers = ["S", "A", "B", "C", "D"].filter((t) => cnt[t]);
  const list = all.filter((a) => ft === "all" || a[0] === ft);
  const row = (a) => {
    const src = pic.get(a[2]);
    return `<div class="arow" data-aexp="1">${src ? `<img class="aimg" src="${esc(src)}" alt="" loading="lazy">` : '<span class="aimg"></span>'}
      ${tierBox(a[0], "sm")}<div class="grow"><div class="an">${esc(a[2])}${pinAugs.has(a[2]) ? '<span class="tag pin">고정 덱 추천</span>' : ""}</div><div class="ad">${esc(a[3])}</div></div></div>`;
  };
  const body = ft === "all"
    ? tiers.map((t) => `<div class="ahead">${tierBox(t, "xs")}${cnt[t]}개</div><div class="sec alist">${list.filter((a) => a[0] === t).map(row).join("")}</div>`).join("")
    : `<div class="sec alist">${list.map(row).join("")}</div>`;
  const src = S.aug_src === "metatft" ? "MetaTFT 전문가 등급표 (매일 자동 갱신)" : "공략 자료 전문가 등급";
  return `<input class="search" data-q="augs" placeholder="증강 이름 또는 초성 (예: ㄱㅅㄷ ㅍㅂ)" value="${esc(ui.augs.q || "")}">
    <div class="bar">${chips([["all", `전체 ${all.length}`], ...tiers.map((t) => [t, `${t} ${cnt[t]}`])], ft, "atier")}</div>
    ${p ? `<div class="mut" style="margin:0 2px 6px">고정한 덱 <b>${esc(p.name)}</b>의 추천 증강에 표시가 붙어요</div>` : ""}
    ${list.length ? body : '<div class="empty">찾는 증강이 없어요</div>'}
    <div class="mut" style="text-align:center;padding:8px">${src} · 줄을 누르면 설명을 모두 보여 줘요.<br>라이엇 공식 자료에는 고른 증강이 없어서 승률 통계는 없어요.</div>`;
}

// ---------- 증강 고르기 도우미 ----------
// 안드로이드 앱이 버튼을 누른 순간의 화면 글자(OCR)를 넘겨주면, 증강 이름과 맞춰 등급을 붙여요.
// 화면은 버튼을 누를 때 한 번만 읽고, 등급은 미리 정해 둔 공략 등급표만 써요(실시간 승률 없음).
let lastScan = null;
const normAug = (t) => String(t || "").replace(/[lI1|!]/g, "I").replace(/[^가-힣A-Za-z0-9]/g, "").toUpperCase();
function editDist(a, b) {
  if (a === b) return 0;
  let prev = Array.from({length: b.length + 1}, (_, j) => j);
  for (let i = 1; i <= a.length; i++) {
    const cur = [i];
    for (let j = 1; j <= b.length; j++) cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
    prev = cur;
  }
  return prev[b.length];
}
let AUGALL = null;          // 게임의 전체 증강 이름·설명 (Data Dragon). 등급표에 없는 증강도 알아봐요
function augPool() {
  if (augPool.cache) return augPool.cache;
  const tier = new Map((M.AUG || []).map((a) => [normAug(a[2]), a]));
  const pool = new Map();
  for (const [k, a] of tier) pool.set(k, {n: a[2], t: a[0], d: a[3], full: ""});
  for (const [n, full, img] of (AUGALL && AUGALL.a) || []) {
    const k = normAug(n);
    const e = pool.get(k) || {n, t: "-", d: full};
    e.full = full; e.img = img;
    pool.set(k, e);
  }
  const list = [...pool.entries()].filter(([k]) => k.length >= 2).map(([k, e]) => {
    const fk = normAug(e.full).replace(/\?/g, "");
    const bg = new Set();
    for (let i = 0; i + 1 < fk.length; i++) bg.add(fk.slice(i, i + 2));
    return {k, e, bg};
  });
  // 시너지·아이템·챔피언 이름처럼 증강이 아닌 글자는 건너뛰어요
  const n = new Set();
  const add = (v) => { if (typeof v === "string") { const k = normAug(v); if (k.length >= 2 && !pool.has(k)) n.add(k); } };
  for (const t of M.T || []) { add(t[0]); add(t[1]); }
  for (const [k, v] of Object.entries(M.U || {})) { add(k); add(Array.isArray(v) ? v[0] : v); }
  Object.values(M.CS || {}).forEach(add);
  Object.values(M.I || {}).forEach((v) => add(Array.isArray(v) ? v[0] : v));
  return (augPool.cache = {list, noise: n});
}

// 이 증강에 어울리는 덱: ① 공략 자료가 추천한 덱 ② 이름·설명에 나오는 시너지/챔피언의 덱. 티어 높은 순 2개
function augDecks(name, full) {
  const rank = (c) => (TIER_ORDER[c.tier] ?? 5) * 10 + (c.avg || 4.5);
  const comps = S.comps.slice().sort((a, b) => rank(a) - rank(b));
  const out = [];
  const push = (c, why) => { if (out.length < 2 && !out.some((o) => o.id === c.id)) out.push({id: c.id, n: c.name, t: c.tier, why}); };
  for (const c of comps) { const a = (c.augs || []).find((x) => x[0] === name); if (a) push(c, a[1]); }
  if (out.length < 2) {
    const text = (name + " " + (full || "")).replace(/\s+/g, "");
    const traits = (M.T || []).filter((t) => t[1] && t[1].length >= 2 && text.includes(t[1].replace(/\s+/g, ""))).map((t) => t[0]);
    const units = Object.entries(M.U || {}).filter(([, v]) => Array.isArray(v) && v[0] && v[0].length >= 2 && text.includes(v[0])).map(([k]) => k);
    for (const c of comps) {
      const tr = (c.traits || []).slice(0, 3).find((t) => traits.includes(t[0]));
      const un = (c.units || []).find((u) => u.f >= 0.5 && units.includes(u.u));
      if (tr) push(c, `${(traitInfo(tr[0]) || [])[1] || tr[0]} 덱`);
      else if (un) push(c, `${M.U[un.u][0]} 덱`);
    }
  }
  if (!out.length) for (const c of comps.filter((c) => c.tier !== "-").slice(0, 2)) out.push({id: c.id, n: c.name, t: c.tier, why: "지금 상위 덱", any: true});
  return out;
}

// 게임 위 창에서는 전체 증강 목록을 미리 받아 둬요 (처음 읽을 때 기다리지 않게)
setTimeout(() => {
  if (AUGALL === null && !augMatch.loading && (window.Overlay || new URLSearchParams(location.search).has("overlay")))
    augMatch.loading = getJSON("augments.json").then((j) => { AUGALL = j; }, () => { AUGALL = false; }).then(() => { augPool.cache = null; });
}, 1500);
function augMatch(p) {
  if (!M || !S || !p) return null;
  if (AUGALL === null) {               // 처음 한 번 전체 증강 목록을 받아요 (못 받으면 등급표만 써요)
    if (!augMatch.loading) augMatch.loading = getJSON("augments.json").then((j) => { AUGALL = j; }, () => { AUGALL = false; }).then(() => { augPool.cache = null; });
    return null;
  }
  const {list: pool, noise} = augPool();
  const W = p.w || 1, H = p.h || 1;
  // 한 줄씩 + 가로로 붙은 조각 + 위아래로 나뉜 두 줄을 후보로 봐요
  const lines = (p.lines || []).filter((l) => l.t && l.t.trim());
  const cands = lines.slice();
  for (const a of lines) for (const b of lines) {
    if (a === b || noise.has(normAug(a.t)) || noise.has(normAug(b.t))) continue;
    const sameRow = Math.abs(a.y - b.y) < Math.max(a.h, b.h) * 0.6 && b.x > a.x && b.x - (a.x + a.w) < Math.max(a.h, b.h) * 1.5;
    const below = Math.abs(a.x + a.w / 2 - (b.x + b.w / 2)) < Math.max(a.w, b.w) * 0.6 && b.y > a.y && b.y - (a.y + a.h) < a.h * 1.2;
    if (sameRow || below) cands.push({t: a.t + b.t, x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), w: Math.max(a.x + a.w, b.x + b.w) - Math.min(a.x, b.x), h: Math.max(a.y + a.h, b.y + b.h) - Math.min(a.y, b.y), j: 1});
  }
  const votes = [];
  for (const c of cands) {
    const k = normAug(c.t);
    if (k.length < 2 || noise.has(k)) continue;
    const cx = c.x + c.w / 2;
    // 이름과 맞춰 보기
    let best = null, bs = 0;
    for (const x of pool) {
      if (Math.abs(x.k.length - k.length) > Math.max(2, x.k.length * 0.35)) continue;
      const sc = 1 - editDist(k, x.k) / Math.max(k.length, x.k.length);
      if (sc > bs) { bs = sc; best = x; }
    }
    if (best && bs >= (best.k.length <= 3 ? 1 : c.j ? 0.85 : 0.75)) votes.push({x: best, s: bs * 2, cx, y: c.y, h: c.h, name: true});
    // 설명 글과 맞춰 보기 (긴 줄만, 두 글자 묶음이 얼마나 겹치는지)
    if (!c.j && k.length >= 8) {
      const g = [];
      for (let i = 0; i + 1 < k.length; i++) g.push(k.slice(i, i + 2));
      let db = null, ds = 0;
      for (const x of pool) {
        if (!x.bg.size) continue;
        let hit = 0;
        for (const q of g) if (x.bg.has(q)) hit++;
        const sc = hit / g.length;
        if (sc > ds) { ds = sc; db = x; }
      }
      if (db && ds >= 0.7) votes.push({x: db, s: ds, cx, y: c.y, h: c.h});
    }
  }
  // 카드(세로 줄)별로 표를 모아 가장 많이 받은 증강을 골라요
  const cols = [];
  for (const v of votes.sort((a, b) => a.cx - b.cx)) {
    let col = cols.find((c) => Math.abs(c.cx - v.cx) < W * 0.09);
    if (!col) cols.push(col = {cx: v.cx, vs: []});
    col.vs.push(v);
    col.cx = col.vs.reduce((t, o) => t + o.cx, 0) / col.vs.length;
  }
  const pc = S.comps.find((c) => c.id === pinned());
  const why = new Map(pc ? (pc.augs || []).map((a) => [a[0], a[1]]) : []);
  const out = [];
  for (const col of cols) {
    const sum = new Map();
    for (const v of col.vs) sum.set(v.x, (sum.get(v.x) || 0) + v.s);
    const [x, score] = [...sum.entries()].sort((a, b) => b[1] - a[1])[0];
    if (score < 1.4) continue;
    const nv = col.vs.filter((v) => v.x === x && v.name).sort((a, b) => b.s - a.s)[0];
    const top = Math.min(...col.vs.filter((v) => v.x === x).map((v) => v.y));
    const e = x.e;
    out.push({n: e.n, t: e.t, d: e.d, img: e.img || "", pin: why.has(e.n), why: why.get(e.n) || "", rec: augDecks(e.n, e.full),
              cx: Math.round(nv ? nv.cx : col.cx), y: nv ? nv.y : top, h: nv ? nv.h : 0, score: +score.toFixed(2)});
  }
  // 같은 증강이 두 번 나오면 점수가 높은 쪽만
  const uniq = new Map();
  for (const o of out) if (!uniq.has(o.n) || uniq.get(o.n).score < o.score) uniq.set(o.n, o);
  const res = [...uniq.values()].sort((a, b) => a.cx - b.cx).slice(0, 4);
  lastScan = {at: Date.now(), list: res, deck: pc ? pc.name : ""};
  if (location.hash.startsWith("#/scan")) route(true);
  return res;
}
window.augMatch = augMatch;

function viewScan() {
  setTitle("증강 고르기");
  const canScan = !!(window.Overlay && window.Overlay.scan);
  const btn = canScan ? `<button class="btn" data-act="scan">화면의 증강 읽기</button>` : "";
  if (!lastScan) {
    return `<div class="note">증강을 고르는 화면에서 떠 있는 버튼을 <b>길게 누르거나</b> 아래 버튼을 누르면, 그 순간 화면에 보이는 증강 이름을 읽어 옆에 등급을 붙여 드려요.</div>
      ${canScan ? `<div class="actions">${btn}</div>` : '<div class="note">이 기능은 안드로이드 앱에서만 쓸 수 있어요.</div>'}
      <div class="mut" style="margin-top:8px">화면은 버튼을 누를 때 한 번만 읽고 어디에도 보내지 않아요. 등급은 공략 등급표 기준이에요.</div>`;
  }
  const cards = lastScan.list.map((a) => `<div class="sec scard${a.pin ? " pinned" : ""}">
      <div style="display:flex;align-items:center;gap:8px">${tierBox(a.t, "sm")}<b style="flex:1">${esc(a.n)}</b>${a.t === "-" ? '<span class="tag">등급 없음</span>' : ""}${a.pin ? '<span class="tag pin">고정 덱 추천</span>' : ""}</div>
      <div class="mut" style="margin-top:4px">${esc(a.d)}</div>
      <div class="recd"><span class="mut">${a.rec && a.rec[0] && a.rec[0].any ? "범용 · 지금 상위 덱" : "추천 덱"}</span> ${a.rec && a.rec.length ? a.rec.map((r) => `<a href="#/comp/${enc(r.id)}">${tierBox(r.t, "xs")}${esc(r.n)}${r.any ? "" : `<small class="mut"> · ${esc(r.why)}</small>`}</a>`).join("") : '<span>범용 (특정 덱 없음)</span>'}</div>${a.why ? `<div class="note" style="margin:6px 0 0">${esc(lastScan.deck)}: ${esc(a.why)}</div>` : ""}</div>`).join("");
  return `${cards || '<div class="empty">증강 이름을 찾지 못했어요.<br><small>증강 세 개가 다 보이는 화면에서 다시 읽어 주세요.</small></div>'}
    ${lastScan.deck ? "" : '<div class="mut">덱을 고정하면 그 덱에 맞는 증강에 표시가 붙어요.</div>'}
    <div class="actions">${btn}<a class="btn ghost" href="#/augs">증강 등급표</a></div>`;
}

// 한글 초성 검색: "계산된 패배" -> "ㄱㅅㄷ ㅍㅂ"
function chosung(t) {
  const C = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
  return [...t].map((ch) => { const c = ch.charCodeAt(0) - 0xac00; return c >= 0 && c < 11172 ? C[Math.floor(c / 588)] : ch; }).join("");
}

function viewInfo() {
  setTitle("자료 정보");
  const t = new Date(S.updated);
  return `<div class="sec">
      <div class="kv"><span>갱신</span><span>${t.toLocaleString("ko-KR")} (${rel(S.updated)})</span></div>
      <div class="kv"><span>패치</span><span>${esc(S.patch)} · 공략 ${esc(S.meta)}</span></div>
      <div class="kv"><span>모은 게임</span><span>${S.matches.toLocaleString()}판 (보드 ${S.boards.toLocaleString()}개)</span></div>
      <div class="kv"><span>범위</span><span>한국 챌린저·그랜드마스터 랭크</span></div>
      <div class="kv"><span>오르내림 비교 기준</span><span>${S.base ? new Date(S.base).toLocaleString("ko-KR") : "아직 없음"}</span></div>
    </div>
    <div class="note">약 6시간마다 라이엇 공식 API로 최근 게임을 모아 다시 계산해요. 덱 티어는 판수가 적은 덱이 운 좋게 위로 올라가지 않도록 평균 4.5등 쪽으로 당겨서 매겨요.</div>
    <div class="mut" style="margin-top:16px">${esc(APP_NAME)} was created under Riot Games' "Legal Jibber Jabber" policy using assets owned by Riot Games. Riot Games does not endorse or sponsor this project.</div>`;
}

// ---------- 길찾기 ----------
function setTitle(t) { $("#title").textContent = t; }

function render(html, keepScroll) {
  const y = window.scrollY;
  $("#view").innerHTML = html;
  window.scrollTo(0, keepScroll ? y : 0);
}

async function route(keep) {
  if (!S) return;
  const [, page = "comps", ...rest] = (location.hash || "#/comps").split("/");
  const arg = rest.length ? decodeURIComponent(rest.join("/")) : undefined;
  const tab = {comp: "comps", unit: "units", item: "items", trait: "traits"}[page] || page;
  document.querySelectorAll(".tabs a").forEach((a) => a.classList.toggle("on", a.dataset.tab === tab));
  const detail = ["comp", "unit", "item", "trait", "ladder", "augs", "info", "scan", "trend", "early", "odds"].includes(page);
  $("#back").hidden = !detail;
  setTitle(APP_NAME);
  const views = {comps: viewComps, comp: viewComp, units: viewUnits, unit: viewUnit, items: viewItems, item: viewItem,
                 traits: viewTraits, trait: viewTrait, build: () => viewBuild(rest.length ? rest.join("/") : (board.length ? undefined : "")),
                 more: viewMore, ladder: viewLadder, augs: viewAugs, info: viewInfo, scan: viewScan,
                 trend: viewTrend, early: viewEarly, odds: viewOdds};
  const fn = views[page] || viewComps;
  render(await fn(arg), keep === true);
  const on = document.querySelector(".lvtabs .on");
  if (on) on.scrollIntoView({inline: "center", block: "nearest"});
}

// ---------- 누르기 ----------
document.addEventListener("click", (e) => {
  const ax = e.target.closest("[data-aexp]");
  if (ax) { ax.classList.toggle("open"); return; }
  const el = e.target.closest("[data-trend],[data-early],[data-atier],[data-lv],[data-ctab],[data-href],[data-tier],[data-cost],[data-kind],[data-uq],[data-toggle],[data-del],[data-add],[data-act]");
  if (!el) return;
  const d = el.dataset;
  if (d.lv) { ui.compLv = d.lv; route(true); return; }
  if (d.ctab) { ui.compTab = d.ctab; route(true); return; }
  if (d.act === "pin") { localStorage.setItem("pin", pinned() === d.id ? "" : d.id); route(true); return; }
  if (d.href) { location.hash = d.href; return; }
  if (d.trend !== undefined) { ui.trend = d.trend; render(viewTrend(), true); return; }
  if (d.early !== undefined) {
    ui.early = d.early; render(viewEarly());
    const to = d.ej !== undefined && document.getElementById(`e${d.early}-${d.ej}`);
    if (to) { to.scrollIntoView({block: "center"}); to.classList.add("flash"); }
    return;
  }
  if (d.atier !== undefined) { ui.augs.t = d.atier; render(viewAugs(), true); return; }
  if (d.tier !== undefined) { ui.comps.tier = d.tier; render(viewComps(), true); return; }
  if (d.cost !== undefined) { ui.units.cost = +d.cost; render(viewUnits(), true); return; }
  if (d.kind !== undefined) { ui.items.kind = d.kind; render(viewItems(), true); return; }
  if (d.uq !== undefined) { ui.traits.uq = d.uq === "true"; render(viewTraits(), true); return; }
  if (d.toggle) { setBoard(board.includes(d.toggle) ? board.filter((u) => u !== d.toggle) : board.length < 12 ? [...board, d.toggle] : board); return; }
  if (d.del) { setBoard(board.filter((u) => u !== d.del)); return; }
  if (d.add) { if (!board.includes(d.add) && board.length < 12) setBoard([...board, d.add]); return; }
  if (d.act === "clear") { setBoard([]); return; }
  if (d.act === "scan") { if (window.Overlay && window.Overlay.scan) window.Overlay.scan(); return; }
  if (d.act === "tcode") { const us = (d.units || "").split(",").filter(Boolean); if (us.length) copyTeam(us, d.what || ""); else toast("챔피언을 먼저 넣어 주세요"); return; }
  if (d.act === "share") {
    const url = location.href;
    if (navigator.share) navigator.share({title: APP_NAME, url}).catch(() => {});
    else if (navigator.clipboard) navigator.clipboard.writeText(url).then(() => alert("주소를 복사했어요"));
  }
});

document.addEventListener("change", (e) => {
  const s = e.target.dataset.sort;
  if (!s) return;
  ui[s].sort = e.target.value;
  render({comps: viewComps, units: viewUnits, items: viewItems}[s](), true);
});

document.addEventListener("input", (e) => {
  const q = e.target.dataset.q;
  if (!q) return;
  ui[q].q = e.target.value;
  const pos = e.target.selectionStart;
  render({units: viewUnits, items: viewItems, build: viewBuild, augs: viewAugs}[q](), true);
  const box = document.querySelector(`[data-q="${q}"]`);
  box.focus();
  box.setSelectionRange(pos, pos);
});

// 글자·아이콘 크기: － / ＋ 로 화면 전체 배율을 바꾸고 기억해요.
const ZOOM_KEY = new URLSearchParams(location.search).has("overlay") ? "zoomOverlay" : "zoom";
function setZoom(z) {
  z = Math.round(Math.min(1.4, Math.max(0.7, z)) * 10) / 10;
  document.documentElement.style.zoom = z === 1 ? "" : z;
  try { localStorage.setItem(ZOOM_KEY, z); } catch (e) {}
  return z;
}
let zoom = setZoom(parseFloat(localStorage.getItem(ZOOM_KEY)) || 1);
{
  const box = document.createElement("span");
  box.className = "zoom";
  for (const [t, d, l] of [["－", -0.1, "작게"], ["＋", 0.1, "크게"]]) {
    const b = document.createElement("button");
    b.textContent = t; b.setAttribute("aria-label", "화면 " + l);
    b.addEventListener("click", () => { zoom = setZoom(zoom + d); });
    box.appendChild(b);
  }
  $(".top").insertBefore(box, $("#moreBtn"));
}

// 안드로이드 떠 있는 창 안에서 열면(?overlay=1) 작게 보여 주고, × 로 창을 접어요.
const OVERLAY = new URLSearchParams(location.search).has("overlay");
if (OVERLAY) {
  document.body.classList.add("overlay");
  const x = document.createElement("button");
  x.className = "more"; x.textContent = "×"; x.setAttribute("aria-label", "접기");
  x.addEventListener("click", () => window.Overlay && window.Overlay.collapse());
  if (window.Overlay && window.Overlay.scan) {
    const sc = document.createElement("button");
    sc.className = "scanbtn"; sc.textContent = "증강"; sc.setAttribute("aria-label", "화면의 증강 읽기");
    sc.addEventListener("click", () => window.Overlay.scan());
    $(".top").insertBefore(sc, $(".top .zoom"));
  }
  $(".top").appendChild(x);
}
$("#back").addEventListener("click", () => (history.length > 1 ? history.back() : (location.hash = "#/comps")));
$("#moreBtn").addEventListener("click", () => (location.hash = "#/more"));
window.addEventListener("hashchange", () => { ui.compTab = "board"; ui.compLv = null; route(); });
// 오래 켜 둔 화면은 다시 볼 때 30분이 지났으면 자료를 조용히 새로 받아요 (게임 중 떠 있는 창 포함)
function refreshIfOld() { if (S && Date.now() - loadedAt > 30 * 60 * 1000) load(true); }
window.refreshIfOld = refreshIfOld;
document.addEventListener("visibilitychange", () => { if (!document.hidden) refreshIfOld(); });
if (!IN_APP && "serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});
load();
