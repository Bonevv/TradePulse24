"use strict";
/* Честна оценка на всички стратегии за приложението.
   node tools/build-catalog.js <папка с цени> <изходен catalog.json>
   Цените са във формата на TradePulse24: {PAIR}_{M15|H1|D1}.json = {"bars": [[t,o,h,l,c], ...]}.
   За всяка стратегия × инструмент: исторически тест, периоди, по-високи разходи, покупки/продажби
   и сравнение с 60 случайни стратегии със същия изход. */
const fs = require("node:fs"), path = require("node:path"), vm = require("node:vm");
const root = path.resolve(__dirname, "..");
const [pricesDir, outFile] = process.argv.slice(2);
if (!pricesDir || !outFile) { console.error("Употреба: node tools/build-catalog.js <папка с цени> <catalog.json>"); process.exit(2); }
const JS = ["fx-core", "fx-costs", "fx-indicators", "fx-series", "fx-backtest", "fx-strategies", "fx-builder", "fx-library", "fx-candidates",
  "fx-book-candidates", "fx-revisions", "fx-catalog", "fx-new-candidates", "fx-v8-candidates", "fx-evaluation", "fx-entry", "fx-engine"];
const context = vm.createContext({ console, Date, Math, Number, Array, Set, Map, JSON, Object, String });
context.self = context;
for (const name of JS) vm.runInContext(fs.readFileSync(path.join(root, "engine/src/main/resources/js", name + ".js"), "utf8"), context, { filename: name + ".js" });
const FX = context.FX;
const prices = {}, history = {};
let end = 0;
for (const pair of FX.PAIR_KEYS) {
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
const list = [];
for (const strat of [...FX.CODED, ...FX.LIBRARY, ...FX.RESEARCH]) for (const tf of strat.tfs) if (!FX.isRetired(strat, tf)) list.push([strat, tf]);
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
list.forEach(([strat, tf], k) => {
  const res = engine.trades(strat, tf);
  if (!res.start) return;
  const entry = engine.entry(strat, tf, res);
  FX.reviewEntry(entry, strat, res, now, engine);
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
      ...extras(res.trades, p.pair, !!p.assessment.allowed),
    })),
  });
  if ((k + 1) % 10 === 0 || k + 1 === list.length) console.log(`${k + 1}/${list.length} · ${Math.round((Date.now() - started) / 1000)} s`);
});
const approved = entries.flatMap((e) => e.pairs.filter((p) => p.allowed).map((p) => `${e.id}|${p.pair}`));
fs.writeFileSync(outFile, JSON.stringify({ schema: 1, generated_at: Math.floor(Date.now() / 1000), data_end: end, history,
  thresholds: { bench: FX.BENCH, stress: FX.STRESS }, approved, entries }) + "\n");
const counts = {};
for (const e of entries) for (const p of e.pairs) counts[p.status] = (counts[p.status] || 0) + 1;
console.log(`OK: ${entries.length} стратегии × графики; одобрени комбинации: ${approved.length}; ` + JSON.stringify(counts));
