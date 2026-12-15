/* Мост между приложението (Kotlin) и двигателя на сигналите.
   Kotlin подава текст с JSON, получава текст с JSON. Никакъв достъп до мрежа или файлове оттук. */
(function (FX) {
  "use strict";
  const TP = (self.TP = {});
  const strategies = {};
  for (const s of FX.CODED.concat(FX.LIBRARY, FX.RESEARCH || [])) strategies[s.key] = s;

  const split = (id) => { const cut = id.lastIndexOf("-"); return [id.slice(0, cut), id.slice(cut + 1)]; };
  const num = (v) => (Number.isFinite(v) ? v : null);

  function order(od) {
    return { dir: od.dir, type: od.type || "stop", entry: num(od.entry), stop: num(od.stop), tp1: num(od.tp1), tp2: num(od.tp2),
      cancel: num(od.cancel), activate_after: num(od.activate_after) };
  }

  function compact(sig, strat, manage) {
    const parts = (sig.parts || []).map((p) => ({ w: p.w, tp: num(p.tp), px: num(p.px), at: num(p.closed_at) }));
    return {
      id: sig.id, strategy: sig.strategy, strategy_name: sig.strategy_name, pair: sig.pair, pair_name: sig.pair_name,
      tf: sig.tf, tf_label: sig.tf_label, style: sig.style, status: sig.status, reason: sig.reason || null,
      signal_time: sig.signal_time, valid_until: num(sig.valid_until), exit_time: num(sig.exit_time),
      orders: (sig.orders || []).map(order), why: sig.why || "",
      dir: num(sig.dir), fill_price: num(sig.fill_price), fill_time: num(sig.fill_time), stop: num(sig.stop), stop0: num(sig.stop0),
      tp1: num(sig.tp1), tp2: num(sig.tp2), order_type: sig.order_type || null, parts, r: num(sig.r),
      short: strat.short || "", exit_rules: strat.exit_rules || [], manage: manage || null,
    };
  }

  const quantile = (sorted, q) => sorted[Math.min(sorted.length - 1, Math.max(0, Math.round((sorted.length - 1) * q)))];

  /** Колко дълго стратегията обикновено държи сделката на инструмента — от всички приключили сделки по свещите в телефона. */
  function holds(id, pair, trades) {
    const own = trades.filter((t) => t.pair === pair && t.status === "closed" && Number.isFinite(t.fill_time) && Number.isFinite(t.exit_time) && t.exit_time > t.fill_time);
    if (!own.length) return null;
    const d = own.map((t) => t.exit_time - t.fill_time).sort((a, b) => a - b);
    // През уикенда: между входа и изхода има събота (по UTC).
    const weekend = own.filter((t) => {
      const day = Math.floor(t.fill_time / 86400), last = Math.floor(t.exit_time / 86400);
      for (let x = day; x <= last; x++) if (new Date(x * 86400000).getUTCDay() === 6) return true;
      return false;
    }).length;
    return { key: id + "|" + pair, n: d.length, median: quantile(d, 0.5), p75: quantile(d, 0.75), weekend: FX.round(weekend / own.length, 3) };
  }

  /** input: { now, prices: {PAIR: {M15, H1, D1}}, quotes: {PAIR: {price, time}}, items: [{ id: "key-TF", pairs: [...] }], keep: [ids] } */
  TP.run = function (text) {
    const input = JSON.parse(text);
    const engine = new FX.Engine(input.prices || {}, input.quotes || {}, { launch: input.launch || 0, keepIds: input.keep || [] }).build(input.now);
    const signals = [], errors = [], held = [];
    for (const item of input.items || []) {
      const [key, tf] = split(item.id), strat = strategies[key];
      if (!strat || !strat.tfs.includes(tf)) { errors.push("Няма стратегия " + item.id); continue; }
      const pairs = (item.pairs || []).filter((p) => engine.get(p, tf));
      if (!pairs.length) continue;
      try {
        const res = engine.trades(strat, tf, pairs);
        for (const sig of engine.signals(strat, tf, res.trades)) signals.push(compact(sig, strat, FX.manageFor ? FX.manageFor(sig, strat, tf, engine.get(sig.pair, tf)) : null));
        for (const pair of pairs) { const h = holds(item.id, pair, res.trades); if (h) held.push(h); }
      } catch (error) {
        errors.push(item.id + ": " + (error && error.message ? error.message : String(error)));
      }
    }
    signals.sort((a, b) => b.signal_time - a.signal_time);
    return JSON.stringify({ now: input.now, market: FX.marketStatus(input.now), signals, errors, holds: held });
  };

  /** Проверка „от теста насам“: приключилите сделки със сигнал след since (без него; краят на теста) по свещите в телефона.
      input: { now, since, prices, items: [{ id, pairs }] } → { results: [{ key, from, last, trades: [[сигнал, изход, посока, R, R при стрес]] }] }.
      from — преди него индикаторите още „загряват“ (първите 300 свещи); по-старите сделки телефонът пази от предишни проверки. */
  TP.forward = function (text) {
    const input = JSON.parse(text), since = input.since || 0;
    const engine = new FX.Engine(input.prices || {}, {}, {}).build(input.now);
    const results = [], errors = [];
    for (const item of input.items || []) {
      const [key, tf] = split(item.id), strat = strategies[key];
      if (!strat || !strat.tfs.includes(tf)) { errors.push("Няма стратегия " + item.id); continue; }
      const pairs = (item.pairs || []).filter((p) => engine.get(p, tf));
      if (!pairs.length) continue;
      try {
        const res = engine.trades(strat, tf, pairs);
        for (const pair of pairs) {
          const s = engine.get(pair, tf);
          const own = res.trades.filter((t) => t.pair === pair && t.status === "closed" && t.signal_time > since && Number.isFinite(t.r) && Number.isFinite(t.exit_time));
          results.push({ key: item.id + "|" + pair, from: s.t[Math.min(s.n - 1, 300)] + s.sec, last: s.t[s.n - 1] + s.sec,
            trades: own.map((t) => [t.signal_time, t.exit_time, t.dir === -1 ? -1 : 1, FX.round(t.r, 3), FX.round(FX.stressR(t), 3)]) });
        }
      } catch (error) {
        errors.push(item.id + ": " + (error && error.message ? error.message : String(error)));
      }
    }
    return JSON.stringify({ now: input.now, since, results, errors });
  };

  /* ---------------------------------------------------------- графика на сигнала */
  // Индикаторите, които се рисуват върху цената (осцилаторите като RSI са в друг мащаб — те са в отделно поле отдолу).
  const OVERLAY = { ema: 1, sma: 1, kama: 1, bb: 1, keltner: 1, donchian: 1, st: ["line"], ichi: 1, ut: 1, chandelier: 1, ssl: 1 };

  // Стратегиите, писани с код, нямат описание; тук са средните и линиите, които ползват правилата им.
  const SMA20_50 = [{ ind: "sma", p: [20] }, { ind: "sma", p: [50] }];
  const CODED_LINES = {
    korekcia3: SMA20_50, obrashtane: SMA20_50, otskok_ma: SMA20_50,
    graal: [{ ind: "ema", p: [20] }], adx_pullback: [{ ind: "ema", p: [20] }],
    cross520: [{ ind: "sma", p: [5] }, { ind: "sma", p: [20] }],
    bb_rsi: [{ ind: "bb", p: [20, 2], line: "upper" }, { ind: "bb", p: [20, 2], line: "mid" }, { ind: "bb", p: [20, 2], line: "lower" }],
    gold_sentinel: [{ ind: "ut", p: [1.5, 10] }, { ind: "st", p: [10, 3], line: "line" }, { ind: "ema", p: [200], tf: "D1" }],
    st_kumo: [{ ind: "st", p: [10, 3], line: "line" }, { ind: "ichi", line: "top" }, { ind: "ichi", line: "bottom" }],
    squeeze: [{ ind: "sma", p: [200] }],
    ema_pullback: [{ ind: "ema", p: [20] }, { ind: "ema", p: [50] }],
  };

  // Осцилаторите (RSI, MACD, ADX…) са в свой мащаб — рисуват се в отделно поле под свещите, със същото приближаване.
  const PANEL = { rsi: 1, stoch: 1, cci: 1, wpr: 1, mom: 1, ao: 1, macd: 1, adx: 1, atr: 1, demarker: 1, rvi: 1, sqz: ["val"] };
  const PANEL_LEVELS = { rsi: [30, 70], stoch: [20, 80], cci: [-100, 100], wpr: [-80, -20], adx: [25], demarker: [0.3, 0.7] };
  const PANEL_NAME = {
    macd: (p) => `MACD(${p.join(", ")})`, adx: (p) => `ADX и DMI(${p[0]})`, stoch: (p) => `Стохастик(${p.join(", ")})`,
    rvi: (p) => `RVI(${p[0]})`, sqz: () => "Импулс на Squeeze",
  };
  const ADX14 = [{ ind: "adx", p: [14] }];
  const CODED_PANELS = {
    graal: ADX14, psar: ADX14, dmi: ADX14, adx_pullback: ADX14,
    bb_rsi: [{ ind: "rsi", p: [14] }], gold_scalper: [{ ind: "rsi", p: [14] }], squeeze: [{ ind: "sqz", line: "val" }],
  };

  /** Индикаторите в правилата (и огледалните им за продажба) + числата, с които се сравняват (нивата на осцилаторите). */
  function operands(spec, levels) {
    const out = [];
    const add = (op) => { if (op && typeof op === "object" && op.ind) out.push(op); };
    const level = (op, x) => {
      if (!levels || !op || typeof op !== "object" || !op.ind || !Number.isFinite(x)) return;
      (levels[op.ind] = levels[op.ind] || {})[x] = 1;
    };
    const walk = (c) => {
      if (!c) return;
      if (c.cond) walk(c.cond);
      add(c.a); add(c.b);
      level(c.a, c.b); level(c.b, c.a);
    };
    const conds = (spec.when || []).concat(spec.exit_when || []);
    for (const c of conds) { walk(c); if (FX.mirrorCond) walk(FX.mirrorCond(c)); }
    add(spec.trail_line);
    return out;
  }

  /** Поле с осцилатор: всички линии на индикатора (MACD: линия, сигнал, хистограма; ADX: ADX, +DI, −DI). */
  function panel(op, s, from, specLevels) {
    const def = FX.BUILDER_IND[op.ind], allow = PANEL[op.ind];
    if (!def || !allow) return null;
    const ser = op.tf && op.tf !== s.tf ? s.peer(op.tf) : s;
    if (!ser) return null;
    const p = op.p || def.params.map((x) => x[1]);
    const raw = def.calc(ser, p);
    if (!raw) return null;
    const map = ser !== s ? s.align(ser.tf) : null;
    const names = def.lines || [null];
    const lines = [];
    names.forEach((name, j) => {
      if (Array.isArray(allow) && !allow.includes(name)) return;
      const v = def.lines ? raw[j] : raw;
      if (!v) return;
      const values = [];
      for (let i = from; i < s.n; i++) {
        const k = map ? map[i] : i;
        const x = k >= 0 ? v[k] : null;
        values.push(Number.isFinite(x) ? x : null);
      }
      if (!values.some((x) => x !== null)) return;
      const bars = name === "hist" || op.ind === "ao" || op.ind === "sqz";
      lines.push({ label: def.label(p, name), values, bars });
    });
    if (!lines.length) return null;
    const lv = Object.assign({}, ...(PANEL_LEVELS[op.ind] || []).map((x) => ({ [x]: 1 })), (specLevels || {})[op.ind] || {});
    if (Number.isFinite(def.center)) lv[def.center] = 1;
    const name = PANEL_NAME[op.ind] ? PANEL_NAME[op.ind](p) : def.label(p, names[0]);
    const label = name + (ser !== s ? " · " + (FX.TIMEFRAMES[ser.tf] ? FX.TIMEFRAMES[ser.tf].label || ser.tf : ser.tf) : "");
    return { key: JSON.stringify([op.ind, p, ser.tf]), label, lines, levels: Object.keys(lv).map(Number).sort((a, b) => a - b) };
  }

  function overlay(op, s, from) {
    const def = FX.BUILDER_IND[op.ind], allow = OVERLAY[op.ind];
    if (!def || !allow) return null;
    const line = op.line || (def.lines ? def.lines[0] : null);
    if (Array.isArray(allow) && !allow.includes(line)) return null;
    const ser = op.tf && op.tf !== s.tf ? s.peer(op.tf) : s;
    if (!ser) return null;
    const p = op.p || def.params.map((x) => x[1]);
    let v = def.calc(ser, p);
    if (def.lines) v = v[Math.max(0, def.lines.indexOf(line))];
    if (!v) return null;
    const map = ser !== s ? s.align(ser.tf) : null;
    // Supertrend и UT Bot прескачат от другата страна на цената: там линията се прекъсва, вместо да се рисува отвесна черта.
    const flips = op.ind === "st" || op.ind === "ut";
    const values = [];
    let side = 0;
    for (let i = from; i < s.n; i++) {
      const k = map ? map[i] : i;
      let x = k >= 0 ? v[k] : null;
      if (!Number.isFinite(x)) x = null;
      if (flips && x !== null) {
        const now = s.c[i] >= x ? 1 : -1;
        if (side && now !== side) { values.push(null); side = now; continue; }
        side = now;
      }
      values.push(x);
    }
    const label = def.label(p, line) + (ser !== s ? " · " + (FX.TIMEFRAMES[ser.tf] ? FX.TIMEFRAMES[ser.tf].label || ser.tf : ser.tf) : "");
    return { key: JSON.stringify([op.ind, p, line, ser.tf]), label, values };
  }

  function exitPrice(tr) {
    const parts = (tr.parts || []).filter((x) => Number.isFinite(x.px));
    const w = parts.reduce((a, x) => a + x.w, 0);
    return w > 0 ? parts.reduce((a, x) => a + x.w * x.px, 0) / w : null;
  }

  /** input: { now, prices: {PAIR: {M15, H1, D1}}, quotes, id: "key-TF", pair, bars, keep } → свещи, сделки на стратегията и линиите ѝ. */
  /* Проверка назад: същите правила върху по-стара часова история (преди началото на теста). Само обобщение, не всяка сделка —
     за години назад сделките може да са хиляди. Броят се сигнали от 300-ната свещ (индикаторите „загряват“) до until (без него).
     Без 15-минутни свещи: в часовата свещ стопът се проверява преди целта (по-строго), затова резултатът е по-скоро занижен. */
  TP.backward = function (text) {
    const input = JSON.parse(text), until = input.until || 0;
    const engine = new FX.Engine(input.prices || {}, {}, {}).build(input.now);
    const results = [], errors = [];
    for (const item of input.items || []) {
      const [key, tf] = split(item.id), strat = strategies[key];
      if (!strat || !strat.tfs.includes(tf)) { errors.push("Няма стратегия " + item.id); continue; }
      const pairs = (item.pairs || []).filter((p) => engine.get(p, tf));
      if (!pairs.length) continue;
      try {
        const res = engine.trades(strat, tf, pairs);
        for (const pair of pairs) {
          const s = engine.get(pair, tf), from = s.t[Math.min(s.n - 1, 300)] + s.sec;
          const own = res.trades.filter((t) => t.pair === pair && t.status === "closed" && t.signal_time >= from && t.signal_time < until && Number.isFinite(t.r) && Number.isFinite(t.exit_time));
          const years = {};
          let sumR = 0, sumS = 0, wins = 0, first = 0, last = 0;
          for (const t of own) {
            const st = FX.stressR(t), y = new Date(t.signal_time * 1000).getUTCFullYear();
            sumR += t.r; sumS += st; if (t.r > 0) wins += 1;
            if (!first || t.signal_time < first) first = t.signal_time;
            if (t.signal_time > last) last = t.signal_time;
            const row = years[y] || (years[y] = [y, 0, 0]);
            row[1] += 1; row[2] += st;
          }
          results.push({ key: item.id + "|" + pair, from, n: own.length, sum_r: FX.round(sumR, 3), sum_s: FX.round(sumS, 3), wins, first, last,
            years: Object.values(years).sort((a, b) => a[0] - b[0]).map(([y, n, sum]) => [y, n, FX.round(sum, 2)]) });
        }
      } catch (error) {
        errors.push(item.id + ": " + (error && error.message ? error.message : String(error)));
      }
    }
    return JSON.stringify({ now: input.now, until, results, errors });
  };

  TP.chart = function (text) {
    const input = JSON.parse(text);
    const [key, tf] = split(input.id), strat = strategies[key];
    if (!strat || !strat.tfs.includes(tf)) return JSON.stringify({ error: "Няма стратегия " + input.id });
    const engine = new FX.Engine(input.prices || {}, input.quotes || {}, { keepIds: input.keep || [] }).build(input.now);
    const s = engine.get(input.pair, tf);
    if (!s) return JSON.stringify({ error: "Няма достатъчно свещи за тази графика." });
    const n = Math.min(input.bars || 240, s.n), from = s.n - n, start = s.t[from];
    const bars = [];
    for (let i = from; i < s.n; i++) bars.push([s.t[i], s.o[i], s.h[i], s.l[i], s.c[i]]);
    const res = engine.trades(strat, tf, [input.pair]);
    const trades = res.trades.filter((t) => t.pair === input.pair && (t.exit_time || input.now) >= start && (t.fill_time || t.status === "pending"))
      .map((t) => ({ id: t.id, status: t.status, dir: num(t.dir), signal_time: t.signal_time, fill_time: num(t.fill_time), fill_price: num(t.fill_price),
        exit_time: num(t.exit_time), exit_price: num(exitPrice(t)), stop0: num(t.stop0), stop: num(t.stop), tp1: num(t.tp1), tp2: num(t.tp2), r: num(t.r),
        reason: t.reason || null, orders: (t.orders || []).map(order) }));
    const lines = [], seen = {}, hidden = {};
    const hide = (op) => {
      const def = FX.BUILDER_IND[op.ind];
      try { hidden[def ? def.label(op.p || def.params.map((x) => x[1]), op.line || (def.lines ? def.lines[0] : null)) : op.ind] = 1; } catch (e) { hidden[op.ind] = 1; }
    };
    const specLevels = {};
    const ops = strat.spec ? operands(strat.spec, specLevels) : (CODED_LINES[strat.key] || []).concat(CODED_PANELS[strat.key] || []);
    const panels = [], panelSeen = {};
    for (const op of ops) {
      if (!PANEL[op.ind] || panels.length >= 3) continue;
      let pn = null;
      try { pn = panel(op, s, from, specLevels); } catch (e) { pn = null; }
      if (!pn || panelSeen[pn.key]) continue;
      panelSeen[pn.key] = 1;
      panels.push({ label: pn.label, lines: pn.lines, levels: pn.levels });
    }
    if (ops.length) {
      const lo = Math.min(...bars.map((b) => b[3])), hi = Math.max(...bars.map((b) => b[2])), pad = (hi - lo) * 0.5;
      for (const op of ops) {
        if (PANEL[op.ind] && panelSeen[JSON.stringify([op.ind, op.p || FX.BUILDER_IND[op.ind].params.map((x) => x[1]), op.tf && op.tf !== s.tf ? op.tf : s.tf])]) continue;
        let line = null;
        try { line = overlay(op, s, from); } catch (e) { line = null; }
        if (!line) { hide(op); continue; }
        if (seen[line.key]) continue;
        seen[line.key] = 1;
        const vals = line.values.filter((x) => x !== null);
        // Само линии в мащаба на цената.
        if (!vals.length || vals.some((x) => x < lo - pad || x > hi + pad)) { delete seen[line.key]; hide(op); continue; }
        lines.push({ label: line.label, values: line.values });
      }
    }
    const q = (input.quotes || {})[input.pair];
    return JSON.stringify({ pair: input.pair, tf, strategy: strat.name, bars, trades, lines, panels, coded: !strat.spec && !CODED_LINES[strat.key] && !CODED_PANELS[strat.key], hidden: Object.keys(hidden),
      quote: q ? num(q.price) : null, digits: s.info ? s.info.digits : null });
  };

  /** Превод на заглавие от календара: [на български, обяснение]. */
  TP.news = function (text) {
    const titles = JSON.parse(text);
    return JSON.stringify(titles.map((title) => FX.translateNews ? FX.translateNews(title) : [title, ""]));
  };

  TP.info = function () {
    return JSON.stringify({ release: FX.RELEASE, strategies: Object.keys(strategies).length, pairs: FX.PAIR_KEYS,
      crosses: Object.fromEntries(FX.CROSS_KEYS.map((p) => [p, FX.PAIRS[p].legs])) });
  };
})(self.FX);
