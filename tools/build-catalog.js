"use strict";
/* Честна оценка на всички стратегии за приложението.
   node tools/build-catalog.js <папка с цени> <изходен catalog.json>
   Цените са във формата на TradePulse24: {PAIR}_{M15|H1|D1}.json = {"bars": [[t,o,h,l,c], ...]}.
   За всяка стратегия × инструмент: исторически тест, периоди, по-високи разходи, покупки/продажби
   и сравнение с 60 случайни стратегии със същия изход.
   Кръстосаните двойки (EUR/JPY…) се смятат от основните. Одобрени са само ако минават проверката и със средната свещ
   (тя е в каталога и в сигналите), и с най-широката, и с най-тясната възможна (modes).
   За одобрените: be1 — колко се променя средният резултат (R при стрес теста), ако стопът отиде на входа при +1R
   (само при фиксиран стоп), и corr — седмичната корелация на резултата между одобрените комбинации (от 0.3 нагоре).
   За одобрените и сделките от теста (trades_r): [минута на сигнала, минути до входа, минути в сделката, R при стрес × 100] —
   за риска на следените заедно в телефона (спад, най-лош ден, серия). months — затварянето на всеки месец по инструмент. */
const fs = require("node:fs"), path = require("node:path"), vm = require("node:vm");
const root = path.resolve(__dirname, "..");
const [pricesDir, outFile] = process.argv.slice(2);
if (!pricesDir || !outFile) { console.error("Употреба: node tools/build-catalog.js <папка с цени> <catalog.json>"); process.exit(2); }
const JS = ["fx-core", "fx-costs", "fx-indicators", "fx-series", "fx-backtest", "fx-strategies", "fx-builder", "fx-library", "fx-candidates",
  "fx-book-candidates", "fx-revisions", "fx-catalog", "fx-new-candidates", "fx-v8-candidates", "fx-evaluation", "fx-entry", "fx-engine", "fx-manage"];
const context = vm.createContext({ console, Date, Math, Number, Array, Set, Map, JSON, Object, String, Intl });
context.self = context;
for (const name of JS) vm.runInContext(fs.readFileSync(path.join(root, "engine/src/main/resources/js", name + ".js"), "utf8"), context, { filename: name + ".js" });
const FX = context.FX;
const prices = {}, history = {};
let end = 0;
for (const pair of FX.CORE_KEYS) {
  prices[pair] = {}; history[pair] = {};
  for (const tf of ["M15", "H1", "D1"]) {
    const bars = JSON.parse(fs.readFileSync(path.join(pricesDir, `${pair}_${tf}.json`), "utf8")).bars;
    prices[pair][tf] = bars;
    history[pair][tf] = [bars[0][0], bars[bars.length - 1][0]];
    end = Math.max(end, bars[bars.length - 1][0]);
  }
}
const now = end + 900;
const engine = new FX.Engine(prices, {}, {}).build(now);
/* Кръстосаните: историята е тази на сметнатите свещи; другите две свещи — само за проверката на одобрените. */
for (const pair of FX.CROSS_KEYS) {
  history[pair] = {};
  for (const tf of ["M15", "H1", "D1"]) { const s = engine.get(pair, tf); if (s) history[pair][tf] = [s.t[0], s.t[s.n - 1]]; }
}
const other = {};
const engineFor = (mode) => other[mode] || (other[mode] = new FX.Engine(prices, {}, { crossMode: mode }).build(now));
const list = [];
/* ONLY=ключ1,ключ2 — само тези стратегии (за бърза проба; каталогът тогава не е пълен). */
const only = process.env.ONLY ? new Set(process.env.ONLY.split(",")) : null;
for (const strat of [...FX.CODED, ...FX.LIBRARY, ...FX.RESEARCH]) for (const tf of strat.tfs) if (!FX.isRetired(strat, tf) && (!only || only.has(strat.key))) list.push([strat, tf]);
const entries = [], started = Date.now();
const r3 = (v) => (v === null || v === undefined || !Number.isFinite(v) ? null : Math.round(v * 1000) / 1000);
/* Часът в София на сигнала (часовите зони на София са цели часове, затова кешът е по час). */
const sofiaFormat = new Intl.DateTimeFormat("en-GB", { timeZone: "Europe/Sofia", hour: "2-digit", hourCycle: "h23" }), sofiaCache = new Map();
const sofiaHour = (t) => {
  const k = Math.floor(t / 3600);
  if (!sofiaCache.has(k)) sofiaCache.set(k, Number(sofiaFormat.format(new Date(k * 3600 * 1000))) % 24);
  return sofiaCache.get(k);
};
/* pip_r — един пип в R (средно за приключените сделки): с него телефонът превръща по-високия спред и комисионната
   при твоя брокер в R на сделка. hours — само за одобрените: по час на сигнала (София) [брой сделки, сума R при стрес теста]. */
const extras = (trades, pair, allowed) => {
  const info = FX.PAIRS[pair], closed = trades.filter((t) => t.pair === pair && t.status === "closed" && Number.isFinite(t.r));
  const ratios = closed.map((t) => Math.abs(t.fill_price - t.stop0)).filter((risk) => risk > 0).map((risk) => info.pip / risk);
  const out = { pip_r: ratios.length ? Math.round(ratios.reduce((a, b) => a + b, 0) / ratios.length * 1e5) / 1e5 : null };
  if (allowed) {
    const hours = Array.from({ length: 24 }, () => [0, 0]);
    for (const t of closed) { const h = hours[sofiaHour(t.signal_time)]; h[0] += 1; h[1] += FX.stressR(t); }
    out.hours = hours.map(([n, sum]) => [n, Math.round(sum * 100) / 100]);
  }
  return out;
};
/* Кръстосана двойка, одобрена със средната свещ: същата проверка с най-широката и с най-тясната свещ. */
const modeCheck = (strat, tf, pair, res, provisional) => {
  const out = {};
  for (const mode of ["wide", "narrow"]) {
    const eng = engineFor(mode), own = eng.trades(strat, tf, [pair]).trades.filter((t) => t.pair === pair);
    const report = FX.evaluate(own, res.start, res.end);
    if (report.full.trades >= 30 && report.full.avg_r > 0) report.benchmark = eng.benchmark(strat, tf, pair, own);
    const a = FX.assessPair(report, provisional);
    out[mode] = { trades: report.full.trades || 0, avg_r: r3(report.full.avg_r), stress_r: r3(report.stress.avg_r), z: report.benchmark ? report.benchmark.z : null, status: a.status, allowed: !!a.allowed };
  }
  return out;
};
const MODE_NAMES = { wide: "най-широката", narrow: "най-тясната" };
const stressAvg = (list) => (list.length ? list.reduce((a, t) => a + FX.stressR(t), 0) / list.length : null);
const closedOf = (trades, pair) => trades.filter((t) => t.pair === pair && t.status === "closed" && Number.isFinite(t.r));
/* Стопът на входа при +1R (докосване, от следващата свещ) срещу проверената стратегия — само при фиксиран стоп. */
const be1 = (strat, tf, pair, res) => {
  const m = FX.manageOf(strat, tf);
  if (!m || m.stop !== "fixed") return null;
  const variant = Object.assign({}, strat, { exit: Object.assign({}, strat.exit, { be: { r: 1 } }) });
  const a = stressAvg(closedOf(res.trades, pair)), b = stressAvg(closedOf(engine.trades(variant, tf, [pair]).trades, pair));
  return a === null || b === null ? null : r3(b - a);
};
/* Седмичният резултат (R по седмицата на изхода, от понеделник) на одобрените — за корелацията. */
const WEEK = 7 * 86400, weekOf = (t) => Math.floor((t + 3 * 86400) / WEEK), weekly = new Map();
const modeStats = { checked: 0, passed: 0 };
list.forEach(([strat, tf], k) => {
  const res = engine.trades(strat, tf);
  if (!res.start) return;
  const entry = engine.entry(strat, tf, res);
  FX.reviewEntry(entry, strat, res, now, engine);
  const provisional = FX.isProvisional ? FX.isProvisional(strat, tf) : !!strat.provisional;
  for (const p of entry.per_pair) {
    if (!FX.PAIRS[p.pair].legs || !p.assessment.allowed) continue;
    modeStats.checked += 1;
    p.modes = modeCheck(strat, tf, p.pair, res, provisional);
    const failed = Object.keys(p.modes).filter((m) => !p.modes[m].allowed);
    if (!failed.length) { modeStats.passed += 1; continue; }
    p.assessment = { status: "candle", allowed: false, label: "Зависи от свещта",
      reason: `Кръстосана двойка, сметната от основните: минава със средната свещ, но не и с ${failed.map((m) => MODE_NAMES[m]).join(" и ")} възможна. Резултатът зависи от това къде точно са били върхът и дъното — не е надежден.` };
  }
  for (const p of entry.per_pair) {
    if (!p.assessment.allowed) continue;
    p.be1 = be1(strat, tf, p.pair, res);
    const sums = new Map();
    for (const t of closedOf(res.trades, p.pair)) { const w = weekOf(t.exit_time); sums.set(w, (sums.get(w) || 0) + t.r); }
    weekly.set(`${strat.key}-${tf}|${p.pair}`, { from: weekOf(res.start), to: weekOf(res.end), sums });
    p.trades_r = closedOf(res.trades, p.pair).sort((a, b) => a.signal_time - b.signal_time).map((t) => {
      const s = Math.floor(t.signal_time / 60), f = Math.floor((t.fill_time || t.signal_time) / 60), x = Math.floor(t.exit_time / 60);
      return [s, Math.max(0, f - s), Math.max(0, x - f), Math.round(FX.stressR(t) * 100)];
    });
  }
  entries.push({
    id: `${strat.key}-${tf}`, key: strat.key, tf, style: entry.style, name: strat.name, short: strat.short || "",
    rules: strat.rules || [], exit_rules: strat.exit_rules || [], note: strat.note || null, version: entry.version, provisional: !!entry.provisional,
    pairs: entry.per_pair.map((p) => ({
      pair: p.pair, trades: p.trades || 0, avg_r: r3(p.avg_r), win_rate: p.win_rate ?? null, profit_factor: p.profit_factor ?? null, t_stat: p.t_stat ?? null,
      holdout: p.review ? [p.review.holdout.trades, r3(p.review.holdout.avg_r)] : null, stress_r: r3(p.review?.stress?.avg_r),
      years: (p.review?.years || []).map((y) => [y.year, y.trades || 0, r3(y.avg_r)]),
      long: p.directions?.long || null, short: p.directions?.short || null,
      bench: p.benchmark ? { z: p.benchmark.z, pct: p.benchmark.percentile, mean_r: p.benchmark.mean_r, long_share: p.benchmark.long_share, runs: p.benchmark.runs } : null,
      status: p.assessment.status, allowed: !!p.assessment.allowed, label: p.assessment.label, reason: p.assessment.reason,
      ...(p.modes ? { modes: p.modes } : {}), ...(p.be1 !== undefined && p.be1 !== null ? { be1: p.be1 } : {}),
      ...extras(res.trades, p.pair, !!p.assessment.allowed),
      ...(p.trades_r ? { trades_r: p.trades_r } : {}),
    })),
  });
  if ((k + 1) % 10 === 0 || k + 1 === list.length) console.log(`${k + 1}/${list.length} · ${Math.round((Date.now() - started) / 1000)} s`);
});
const approved = entries.flatMap((e) => e.pairs.filter((p) => p.allowed).map((p) => `${e.id}|${p.pair}`));
/* Корелация (Пиърсън) на седмичния резултат за всяка двойка одобрени — в общите им седмици (без сделки = 0).
   Нужни са поне 26 общи седмици и поне 10 седмици със сделки при всяка; пазят се тези от 0.3 нагоре. */
const corr = [], all = [];
const keys = [...weekly.keys()];
for (let i = 0; i < keys.length; i++) for (let j = i + 1; j < keys.length; j++) {
  const A = weekly.get(keys[i]), B = weekly.get(keys[j]), from = Math.max(A.from, B.from), to = Math.min(A.to, B.to);
  if (to - from < 26) continue;
  let n = 0, sa = 0, sb = 0, saa = 0, sbb = 0, sab = 0, na = 0, nb = 0;
  for (let w = from; w <= to; w++) {
    const a = A.sums.get(w) || 0, b = B.sums.get(w) || 0;
    if (A.sums.has(w)) na += 1;
    if (B.sums.has(w)) nb += 1;
    n += 1; sa += a; sb += b; saa += a * a; sbb += b * b; sab += a * b;
  }
  if (na < 10 || nb < 10) continue;
  const va = saa - sa * sa / n, vb = sbb - sb * sb / n;
  if (!(va > 0 && vb > 0)) continue;
  const rho = (sab - sa * sb / n) / Math.sqrt(va * vb);
  all.push(rho);
  if (rho >= 0.3) corr.push([keys[i], keys[j], Math.round(rho * 100) / 100]);
}
corr.sort((a, b) => b[2] - a[2]);
/* Затварянето на всеки месец (UTC) по основен инструмент, от дневните свещи: [ГГГГММ, цена]. */
const months = {};
for (const pair of FX.CORE_KEYS) {
  const last = new Map();
  for (const b of prices[pair].D1) { const d = new Date(b[0] * 1000); last.set(d.getUTCFullYear() * 100 + d.getUTCMonth() + 1, b[4]); }
  months[pair] = [...last.entries()].sort((a, b) => a[0] - b[0]);
}
fs.writeFileSync(outFile, JSON.stringify({ schema: 1, generated_at: Math.floor(Date.now() / 1000), data_end: end, history,
  thresholds: { bench: FX.BENCH, stress: FX.STRESS }, approved, corr, months, entries }) + "\n");
const counts = {};
for (const e of entries) for (const p of e.pairs) counts[p.status] = (counts[p.status] || 0) + 1;
console.log(`OK: ${entries.length} стратегии × графики; одобрени комбинации: ${approved.length}; ` + JSON.stringify(counts));
const byPair = {};
for (const key of approved) { const pair = key.split("|")[1]; byPair[pair] = (byPair[pair] || 0) + 1; }
console.log("Одобрени по инструмент: " + JSON.stringify(byPair));
console.log(`Кръстосани, минали със средната свещ: ${modeStats.checked}; и с трите: ${modeStats.passed}`);
const q = (x) => { const a = [...all].sort((u, v) => u - v); return a.length ? a[Math.min(a.length - 1, Math.floor(x * a.length))].toFixed(2) : "—"; };
console.log(`Корелации: ${all.length} двойки; медиана ${q(0.5)}, 90% ${q(0.9)}, 99% ${q(0.99)}; от 0.3 нагоре: ${corr.length}; от 0.5 нагоре: ${corr.filter((c) => c[2] >= 0.5).length}`);
