/* TFT 메타 도우미 — 휴대폰용 웹앱
 * 자료: stats2.json (수집기가 6시간마다 만드는 통계), meta.json (덱 공략·시너지·아이템 이름), stats.json (랭킹표)
 */
"use strict";
const APP_NAME = "TFT 메타 도우미";
const RAW = "https://raw.githubusercontent.com/rjbcom4263-lgtm/tft-meta-data/main/docs/";

let S = null, M = null, L = null;
const ui = {comps: {tier: "all", sort: "tier"}, units: {cost: 0, sort: "avg", q: ""},
            items: {kind: "full", sort: "avg", q: ""}, traits: {uq: false}, build: {q: ""}};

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
  const label = o.label ? `<div class="n">${esc(o.label)}</div>` : "";
  return `<div class="u${o.big ? " big" : ""}${o.sel ? " sel" : ""}" ${o.attr || ""}>${star}<div class="p k${c}">${esc(short)}${imgTag(u, "")}</div>${its ? `<div class="it">${its}</div>` : ""}${label}</div>`;
}

function statGrid(r, extra = []) {
  const cells = [["평균 등수", avg(r.avg) + delta(r.d, "avg")], ["순방률", pct(r.top4)], ["1등률", pct(r.win)],
                 ["픽률", pct(r.pick) + delta(r.d, "pick")], ...extra];
  return `<div class="stats">${cells.map(([k, v]) => `<div><b>${v}</b><span>${k}</span></div>`).join("")}</div>`;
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
async function getJSON(name) {
  for (const base of ["", RAW]) {
    try {
      const r = await fetch(base + name, {cache: "no-cache"});
      if (r.ok) return await r.json();
    } catch (e) { /* 다음 주소로 */ }
  }
  throw new Error(name + " 을 받지 못했어요");
}

async function load() {
  try {
    const [s, m] = await Promise.all([getJSON("stats2.json"), getJSON("meta.json")]);
    S = s; M = m.data;
    $("#sub").textContent = `패치 ${S.patch || "?"} · ${S.matches.toLocaleString()}판 · ${rel(S.updated)} 갱신`;
    route();
  } catch (e) {
    $("#view").innerHTML = `<div class="empty">자료를 받지 못했어요.<br><small>${esc(e.message)}</small><br><br><button class="btn" onclick="location.reload()">다시 시도</button></div>`;
  }
}

// ---------- 화면: 덱 ----------
const TIER_ORDER = {S: 0, A: 1, B: 2, C: 3, D: 4, "-": 5};

function viewComps() {
  const st = ui.comps;
  let list = S.comps.filter((c) => st.tier === "all" || c.tier === st.tier);
  const sorters = {
    tier: (a, b) => TIER_ORDER[a.tier] - TIER_ORDER[b.tier] || a.score - b.score,
    avg: (a, b) => a.avg - b.avg, top4: (a, b) => b.top4 - a.top4, pick: (a, b) => b.pick - a.pick,
    rise: (a, b) => ((b.d && b.d[0]) || 0) - ((a.d && a.d[0]) || 0),
  };
  list = list.slice().sort(sorters[st.sort]);
  const cards = list.map((c) => {
    const us = c.units.filter((u) => u.f >= 0.45).slice(0, 10);
    const icons = us.map((u) => unitIcon(u.u, {star: u.s3 >= 0.5 ? 3 : 0, items: c.carries.includes(u.u) || u.i.length && u.i[0][1] >= 0.35 ? u.i.map((x) => x[0]) : []})).join("");
    return `<a class="card" href="#/comp/${enc(c.id)}">
      <div class="row"><div class="tier ${c.tier === "-" ? "x" : c.tier}">${c.tier}</div>
        <div class="grow"><div class="name">${esc(c.name)}${c.src === "auto" ? '<span class="tag">자동 발견</span>' : ""}</div>
        <div class="mut">${esc(c.style || "")}${c.style ? " · " : ""}${c.g.toLocaleString()}판 · 평균 ${c.lv}레벨</div></div></div>
      <div class="units">${icons}</div>${statGrid(c)}</a>`;
  }).join("");
  return `<div class="bar">${chips([["all", "전체"], ["S", "S"], ["A", "A"], ["B", "B"], ["C", "C"], ["D", "D"]], st.tier, "tier")}
    <select class="sort" data-sort="comps">${[["tier", "티어순"], ["avg", "평균 등수"], ["top4", "순방률"], ["pick", "픽률"], ["rise", "오름세"]].map(([v, l]) => `<option value="${v}"${v === st.sort ? " selected" : ""}>${l}</option>`).join("")}</select></div>
    ${cards || '<div class="empty">조건에 맞는 덱이 없어요</div>'}
    <div class="mut" style="text-align:center;padding:6px">어느 덱에도 넣지 못한 판 ${S.other.g.toLocaleString()}개 (평균 ${avg(S.other.avg)}등)는 빼고 보여 줘요.<br>티어는 판수가 적으면 평균 4.5등 쪽으로 당겨서 매겨요.</div>`;
}

function viewComp(id) {
  const c = S.comps.find((x) => x.id === id);
  if (!c) return `<div class="empty">이 덱을 찾지 못했어요</div>`;
  setTitle(c.name);
  const rows = c.units.map((u) => `<tr class="link" data-href="#/unit/${enc(u.u)}"><td><div class="row">${unitIcon(u.u, {star: u.s3 >= 0.5 ? 3 : 0})}<div><div>${esc(nm(u.u))}</div><div class="mut">${u.i.map((x) => itemIcon(x[0]) + esc(nm(x[0]))).join(" · ")}</div></div></div></td><td>${pct(u.f)}</td><td>${pct(u.s3)}</td></tr>`).join("");
  const traits = c.traits.map(([t, n, f]) => `<span class="trait">${traitIcon(t)}<b>${n}</b>${esc(nm(t))}<span class="mut">${pct(f)}</span></span>`).join("");
  const g = c.guide || {};
  const guide = [["운영", g.p], ["배치", g.pos], ["참고", g.nt]].filter((x) => x[1]).map(([k, v]) => `<div class="note"><b>${k}</b> ${esc(v)}</div>`).join("");
  const augs = (c.augs || []).map(([a, why]) => `<div class="kv"><span>${esc(a)}</span><span class="mut">${esc(why)}</span></div>`).join("");
  const core = c.units.filter((u) => u.f >= 0.5).map((u) => u.u).slice(0, 10);
  return `<div class="sec"><div class="row"><div class="tier ${c.tier === "-" ? "x" : c.tier}">${c.tier}</div>
      <div class="grow"><div class="name">${esc(c.name)}</div><div class="mut">${c.src === "auto" ? "수집한 판에서 자동으로 찾은 덱" : esc(c.style || "공략 덱")} · ${c.g.toLocaleString()}판</div></div></div>
      <div style="margin-top:10px">${statGrid(c, [["평균 레벨", c.lv]])}</div>
      ${c.h && c.h.length > 1 ? `<h3>흐름</h3>${spark(c.h)}` : ""}</div>
    <h2>핵심 유닛</h2><div class="sec"><table class="t"><tr><th>유닛 · 자주 든 아이템</th><th>등장</th><th>3성</th></tr>${rows}</table></div>
    ${traits ? `<h2>시너지</h2><div>${traits}</div>` : ""}
    ${guide ? `<h2>공략</h2>${guide}` : ""}
    ${augs ? `<h2>추천 증강</h2><div class="sec">${augs}</div>` : ""}
    <div style="margin:16px 0"><a class="btn" href="#/build/${core.map(enc).join(",")}">덱 짜기에서 열기</a></div>`;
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
    <td>${avg(u.avg)}${delta(u.d, "avg")}</td><td>${pct(u.top4)}</td><td>${pct(u.pick)}</td></tr>`).join("");
  return `<input class="search" data-q="units" placeholder="챔피언 이름" value="${esc(st.q)}">
    <div class="bar">${chips([[0, "전체"], [1, "1코"], [2, "2코"], [3, "3코"], [4, "4코"], [5, "5코"], [7, "특수"]], st.cost, "cost")}
    <select class="sort" data-sort="units">${[["avg", "평균 등수"], ["top4", "순방률"], ["pick", "픽률"], ["rise", "오름세"]].map(([v, l]) => `<option value="${v}"${v === st.sort ? " selected" : ""}>${l}</option>`).join("")}</select></div>
    <div class="sec"><table class="t"><tr><th>챔피언</th><th>평균</th><th>순방</th><th>픽률</th></tr>${rows}</table></div>`;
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
  const so = {avg: (a, b) => a.avg - b.avg, top4: (a, b) => b.top4 - a.top4, pick: (a, b) => b.g - a.g};
  list = list.slice().sort(so[st.sort]);
  const rows = list.map((i) => `<tr class="link" data-href="#/item/${enc(i.i)}"><td>${itemIcon(i.i)}${esc(nm(i.i))}</td><td>${avg(i.avg)}</td><td>${pct(i.top4)}</td><td>${i.g.toLocaleString()}</td></tr>`).join("");
  return `<input class="search" data-q="items" placeholder="아이템 이름" value="${esc(st.q)}">
    <div class="bar">${chips(KINDS, st.kind, "kind")}
    <select class="sort" data-sort="items">${[["avg", "평균 등수"], ["top4", "순방률"], ["pick", "많이 쓴 순"]].map(([v, l]) => `<option value="${v}"${v === st.sort ? " selected" : ""}>${l}</option>`).join("")}</select></div>
    <div class="sec"><table class="t"><tr><th>아이템</th><th>평균</th><th>순방</th><th>판수</th></tr>${rows || '<tr><td colspan="4" class="mut">없어요</td></tr>'}</table></div>
    <div class="mut">평균 등수는 그 아이템을 1개 이상 든 판의 평균이에요.</div>`;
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
  const slots = board.map((u) => `<span data-del="${esc(u)}">${unitIcon(u)}</span>`).join("") || '<span class="mut" style="padding:12px">아래에서 챔피언을 눌러 넣어요. 넣은 챔피언을 누르면 빠져요.</span>';
  return `<div class="row" style="margin-bottom:8px"><div class="grow"><b>${board.length}명</b> <span class="mut">· ${board.length}레벨에 맞는 인원</span></div>
      <button class="btn ghost" data-act="share">공유</button><button class="btn ghost" data-act="clear">비우기</button></div>
    <div class="slots">${slots}</div>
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
function viewMore() {
  setTitle("더보기");
  return `<div class="sec">
      <a class="kv" href="#/ladder"><span>랭킹표 (챌린저·그랜드마스터)</span><span>›</span></a>
      <a class="kv" href="#/augs"><span>증강 티어</span><span>›</span></a>
      <a class="kv" href="#/info"><span>자료 정보</span><span>›</span></a>
    </div>
    <h2>휴대폰 홈 화면에 추가</h2>
    <div class="note">아이폰: 사파리 아래 공유 버튼 › <b>홈 화면에 추가</b><br>안드로이드: 크롬 오른쪽 위 ⋮ › <b>홈 화면에 추가</b> 또는 <b>앱 설치</b><br>그러면 앱처럼 전체 화면으로 열려요.</div>`;
}

async function viewLadder() {
  setTitle("랭킹표");
  if (!L) { try { L = await getJSON("stats.json"); } catch (e) { return `<div class="empty">랭킹표를 받지 못했어요</div>`; } }
  const rows = (L.ladder || []).map((p) => `<tr><td>${p.r}</td><td style="text-align:left">${esc(p.name || "(이름 없음)")}</td><td>${p.tier === "CHALLENGER" ? "챌" : "그마"}</td><td>${p.lp.toLocaleString()}</td><td>${p.w + p.l}</td></tr>`).join("");
  return `<div class="sec"><table class="t"><tr><th>#</th><th style="text-align:left">이름</th><th>티어</th><th>LP</th><th>판</th></tr>${rows}</table></div>`;
}

function viewAugs() {
  setTitle("증강 티어");
  let stat = "";
  if (S.aug_ok && S.augments.length) {
    stat = `<h2>실제 게임 통계</h2><div class="sec"><table class="t"><tr><th>증강</th><th>판수</th><th>평균</th><th>순방</th></tr>${S.augments.map((a) => `<tr><td>${esc(a.a)}</td><td>${a.g}</td><td>${avg(a.avg)}</td><td>${pct(a.top4)}</td></tr>`).join("")}</table></div>`;
  } else {
    stat = `<div class="note">라이엇 공식 자료에는 어떤 증강을 골랐는지가 나오지 않아서, 증강은 게임 통계 대신 공략 자료의 티어로 보여 줘요.</div>`;
  }
  const groups = {};
  for (const a of M.AUG || []) (groups[a[0]] = groups[a[0]] || []).push(a);
  const tiers = Object.keys(groups).map((t) => `<h3><span class="tier ${esc(t)}" style="display:inline-grid;width:24px;height:24px;font-size:13px;margin-right:6px">${esc(t)}</span>${groups[t].length}개</h3>
    <div class="sec">${groups[t].map((a) => `<div class="kv" style="display:block"><div>${esc(a[2])}</div><div class="mut">${esc(a[3])}</div></div>`).join("")}</div>`).join("");
  return stat + tiers;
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
    <div class="note">6시간마다 라이엇 공식 API로 최근 게임을 모아 다시 계산해요. 덱 티어는 판수가 적은 덱이 운 좋게 위로 올라가지 않도록 평균 4.5등 쪽으로 당겨서 매겨요.</div>
    <div class="mut" style="margin-top:16px">${esc(APP_NAME)} was created under Riot Games' "Legal Jibber Jabber" policy using assets owned by Riot Games. Riot Games does not endorse or sponsor this project.</div>`;
}

// ---------- 길찾기 ----------
function setTitle(t) { $("#title").textContent = t; }

function render(html, keepScroll) {
  const y = window.scrollY;
  $("#view").innerHTML = html;
  window.scrollTo(0, keepScroll ? y : 0);
}

async function route() {
  if (!S) return;
  const [, page = "comps", ...rest] = (location.hash || "#/comps").split("/");
  const arg = rest.length ? decodeURIComponent(rest.join("/")) : undefined;
  const tab = {comp: "comps", unit: "units", item: "items", trait: "traits"}[page] || page;
  document.querySelectorAll(".tabs a").forEach((a) => a.classList.toggle("on", a.dataset.tab === tab));
  const detail = ["comp", "unit", "item", "trait", "ladder", "augs", "info"].includes(page);
  $("#back").hidden = !detail;
  setTitle(APP_NAME);
  const views = {comps: viewComps, comp: viewComp, units: viewUnits, unit: viewUnit, items: viewItems, item: viewItem,
                 traits: viewTraits, trait: viewTrait, build: () => viewBuild(rest.length ? rest.join("/") : (board.length ? undefined : "")),
                 more: viewMore, ladder: viewLadder, augs: viewAugs, info: viewInfo};
  const fn = views[page] || viewComps;
  render(await fn(arg));
}

// ---------- 누르기 ----------
document.addEventListener("click", (e) => {
  const el = e.target.closest("[data-href],[data-tier],[data-cost],[data-kind],[data-uq],[data-toggle],[data-del],[data-add],[data-act]");
  if (!el) return;
  const d = el.dataset;
  if (d.href) { location.hash = d.href; return; }
  if (d.tier !== undefined) { ui.comps.tier = d.tier; render(viewComps(), true); return; }
  if (d.cost !== undefined) { ui.units.cost = +d.cost; render(viewUnits(), true); return; }
  if (d.kind !== undefined) { ui.items.kind = d.kind; render(viewItems(), true); return; }
  if (d.uq !== undefined) { ui.traits.uq = d.uq === "true"; render(viewTraits(), true); return; }
  if (d.toggle) { setBoard(board.includes(d.toggle) ? board.filter((u) => u !== d.toggle) : board.length < 12 ? [...board, d.toggle] : board); return; }
  if (d.del) { setBoard(board.filter((u) => u !== d.del)); return; }
  if (d.add) { if (!board.includes(d.add) && board.length < 12) setBoard([...board, d.add]); return; }
  if (d.act === "clear") { setBoard([]); return; }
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
  render({units: viewUnits, items: viewItems, build: viewBuild}[q](), true);
  const box = document.querySelector(`[data-q="${q}"]`);
  box.focus();
  box.setSelectionRange(pos, pos);
});

$("#back").addEventListener("click", () => (history.length > 1 ? history.back() : (location.hash = "#/comps")));
$("#moreBtn").addEventListener("click", () => (location.hash = "#/more"));
window.addEventListener("hashchange", route);
if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});
load();
