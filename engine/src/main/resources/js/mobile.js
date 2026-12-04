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

  function compact(sig, strat) {
    const parts = (sig.parts || []).map((p) => ({ w: p.w, tp: num(p.tp), px: num(p.px) }));
    return {
      id: sig.id, strategy: sig.strategy, strategy_name: sig.strategy_name, pair: sig.pair, pair_name: sig.pair_name,
      tf: sig.tf, tf_label: sig.tf_label, style: sig.style, status: sig.status, reason: sig.reason || null,
      signal_time: sig.signal_time, valid_until: num(sig.valid_until), exit_time: num(sig.exit_time),
      orders: (sig.orders || []).map(order), why: sig.why || "",
      dir: num(sig.dir), fill_price: num(sig.fill_price), fill_time: num(sig.fill_time), stop: num(sig.stop), stop0: num(sig.stop0),
      tp1: num(sig.tp1), tp2: num(sig.tp2), order_type: sig.order_type || null, parts, r: num(sig.r),
      short: strat.short || "", exit_rules: strat.exit_rules || [],
    };
  }

  /** input: { now, prices: {PAIR: {M15, H1, D1}}, quotes: {PAIR: {price, time}}, items: [{ id: "key-TF", pairs: [...] }], keep: [ids] } */
  TP.run = function (text) {
    const input = JSON.parse(text);
    const engine = new FX.Engine(input.prices || {}, input.quotes || {}, { launch: input.launch || 0, keepIds: input.keep || [] }).build(input.now);
    const signals = [], errors = [];
    for (const item of input.items || []) {
      const [key, tf] = split(item.id), strat = strategies[key];
      if (!strat || !strat.tfs.includes(tf)) { errors.push("Няма стратегия " + item.id); continue; }
      const pairs = (item.pairs || []).filter((p) => engine.get(p, tf));
      if (!pairs.length) continue;
      try {
        const res = engine.trades(strat, tf, pairs);
        for (const sig of engine.signals(strat, tf, res.trades)) signals.push(compact(sig, strat));
      } catch (error) {
        errors.push(item.id + ": " + (error && error.message ? error.message : String(error)));
      }
    }
    signals.sort((a, b) => b.signal_time - a.signal_time);
    return JSON.stringify({ now: input.now, market: FX.marketStatus(input.now), signals, errors });
  };

  /** Превод на заглавие от календара: [на български, обяснение]. */
  TP.news = function (text) {
    const titles = JSON.parse(text);
    return JSON.stringify(titles.map((title) => FX.translateNews ? FX.translateNews(title) : [title, ""]));
  };

  TP.info = function () {
    return JSON.stringify({ release: FX.RELEASE, strategies: Object.keys(strategies).length, pairs: FX.PAIR_KEYS });
  };
})(self.FX);
