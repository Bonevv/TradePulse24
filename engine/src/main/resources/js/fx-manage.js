/* Версия 10: как стратегията управлява сделката — стопът, целите и изходът, казани като указание за брокера.
   Само описва това, което прави тестът (fx-backtest и изходът на стратегията) — нищо ново не се добавя.
   Телефонът получава описанието с всеки сигнал (manage) и смята цените от нивата на поръчката или на входа. */
(function (FX) {
  "use strict";

  const MONTH = { exits: ["свърши първият ден на следващия месец (тогава посоката се проверява отново)"] };
  const EMA20 = { exits: ["свещ затвори от другата страна на EMA 20"] };

  /* Изходите, писани с код (manage на стратегията), казани с думи. Преработките взимат описанието на оригинала си.
     line — стопът следва линия; rule — стопът се мести по правило; exits — изход при затваряне на свещ;
     tp_rule — целите се местят; reverse — обратният сигнал затваря сделката и отваря обратната; be_close — стоп на входа при затваряне на +1R. */
  const CUSTOM = {
    bb_rsi: { tp_rule: "Цел 1 — половината, когато свещ затвори на средната лента на Bollinger (20, 2). Цел 2 — останалото, на противоположната лента: тя се мести с всяка свещ." },
    gold_sentinel: { reverse: true },
    st_kumo: { line: ["линията на Supertrend (10, 3)", "линията на Supertrend (10, 3)"], exits: ["Supertrend обърне посоката"] },
    squeeze: { exits: ["импулсът на Squeeze Momentum започне да отслабва"] },
    book_elder: { rule: "После пази половината от най-голямата печалба (по затварянията).", be_close: 1,
      exits: ["по-високата графика смени посоката", "свещ затвори, след като е върнала половината от най-голямата печалба"] },
    rev_book_elder: { rule: "Следва най-доброто затваряне на разстояние 2 × ATR(14) — само се затяга, от следващата свещ.",
      exits: ["по-високата графика смени посоката"] },
    book_role_reversal: EMA20,
    book_contraction: EMA20,
    book_nofri: { exits: ["свърши дневната свещ на входа"] },
    test_fractal_alligator: { exits: ["свещ затвори отвъд средната линия на Alligator"] },
    v8_tsmom_3: MONTH, v8_tsmom_6: MONTH, v8_tsmom_12: MONTH,
  };

  let byKey = null;
  const strategies = () => byKey || (byKey = Object.fromEntries(FX.CODED.concat(FX.LIBRARY, FX.RESEARCH || []).map((s) => [s.key, s])));

  /** Стратегията, чийто изход е описан: тази или оригиналът ѝ (по веригата от преработки) — с CUSTOM или с описание от конструктора. */
  function described(strat) {
    let s = strat;
    for (let k = 0; s && k < 6; k++) {
      if (CUSTOM[s.key] || s.spec) return s;
      s = s.parent_key ? strategies()[s.parent_key] : null;
    }
    return strat;
  }

  /** Условието с прости думи: „Supertrend(10, 3) обърне надолу“ вместо „посоката на … е под 0“, „свещ затвори под …“ вместо „цената (затваряне) е под …“. */
  function plain(c) {
    const text = FX.condText(c);
    const dir = /^посоката на (.+) е (под|над) 0$/.exec(text);
    if (dir) return `${dir[1]} обърне ${dir[2] === "под" ? "надолу" : "нагоре"}`;
    const ha = /^затварянето на Хейкин Аши е (под|над) откриването на Хейкин Аши$/.exec(text);
    if (ha) return `свещ на Хейкин Аши затвори ${ha[1] === "под" ? "надолу (червена)" : "нагоре (зелена)"}`;
    return text.replace(/^цената \(затваряне\) (е под|пресича надолу) /, "свещ затвори под ").replace(/^цената \(затваряне\) (е над|пресича нагоре) /, "свещ затвори над ");
  }
  /** Условията за изход (за покупка) — текст за покупка и за продажба (огледалните). Всички трябва да са изпълнени. */
  function exitTexts(conds) {
    const buy = conds.map((c) => plain(c)).join(" и ");
    const sell = conds.map((c) => plain(FX.mirrorCond ? FX.mirrorCond(c) : c)).join(" и ");
    return [buy, sell];
  }

  const cache = new Map();

  /** Описанието на изхода за стратегия и графика (без цени). Виж README „План за управление“. */
  FX.manageOf = function (strat, tf) {
    const id = strat.key + "-" + tf;
    if (cache.has(id)) return cache.get(id);
    const ex = strat.exit || FX.SPLIT, tfc = FX.TIMEFRAMES[tf];
    // Без manage стратегията не прави нищо при затваряне на свещ: стопът и целите са само от описанието на изхода.
    const src = strat.manage ? described(strat) : null;
    const custom = (src && CUSTOM[src.key]) || null, spec = src && !custom ? src.spec : null;
    const out = {
      stop: "fixed", after_first: ex.after_first === "entry", be_r: null, be_atr: null, be_mid: null, be_offset: null, be_close: false,
      trail_r: null, line_buy: null, line_sell: null, rule: null,
      parts: ex.parts.map(([w, r]) => [w, r || null]), tp_rule: (custom && custom.tp_rule) || null,
      exits_buy: [], exits_sell: [], close_at: null, max_bars: null, reverse: !!(custom && custom.reverse), bar: tfc.label,
    };
    const be = ex.be || null;
    if (be && be.atr !== undefined) { out.be_atr = be.atr; out.be_offset = be.offset || 0; }
    else if (be && be.frac_mid !== undefined) out.be_mid = be.frac_mid;
    else if (be && be.r !== undefined) { out.be_r = be.r; out.be_offset = be.offset || 0; }
    // Конструкторът прави „стоп на входа при +R“ при затваряне на свещ (в manage), не при докосване.
    if (spec && spec.exit && spec.exit.be && spec.exit.be.r) { out.be_r = spec.exit.be.r; out.be_close = true; }
    if (custom && custom.be_close) { out.be_r = custom.be_close; out.be_close = true; }
    if (custom && custom.rule) { out.stop = "rule"; out.rule = custom.rule; }
    else if (ex.trail) { out.stop = "trail"; out.trail_r = 1; }
    else if (spec && spec.trail_line) {
      out.stop = "line";
      out.line_buy = FX.opText(spec.trail_line);
      out.line_sell = FX.opText(FX.mirrorOperand ? FX.mirrorOperand(spec.trail_line, "close") : spec.trail_line);
    } else if (custom && custom.line) { out.stop = "line"; [out.line_buy, out.line_sell] = custom.line; }
    else if (out.be_r !== null || out.be_atr !== null || out.be_mid !== null) out.stop = "be";
    else if (out.after_first) out.stop = "tp1";
    if (custom && custom.exits) { out.exits_buy = custom.exits.slice(); out.exits_sell = custom.exits.slice(); }
    else if (spec && spec.exit_when && spec.exit_when.length) { const [b, s] = exitTexts(spec.exit_when); out.exits_buy = [b]; out.exits_sell = [s]; }
    // Час за затваряне (по София, минути след полунощ): собственият час на стратегията; дневните „по сайта“ — в края на свещта, която започва в 22:00.
    const closeHour = strat.close_hour || (tfc.style === "day" ? strat.close_hour_day : null);
    if (closeHour) out.close_at = closeHour * 60;
    else if (strat.session === "site" && tfc.style === "day") out.close_at = FX.DAY_CLOSE_HOUR * 60 + tfc.seconds / 60;
    out.max_bars = strat.max_bars !== undefined ? strat.max_bars : tfc.max_bars;
    cache.set(id, out);
    return out;
  };

  /** Свещта на сигнала (индексът ѝ в серията) — за ATR при сигнала. */
  function barOf(s, time) {
    let lo = 0, hi = s.n - 1;
    while (lo <= hi) {
      const mid = (lo + hi) >>> 1, end = s.t[mid] + s.sec;
      if (end === time) return mid;
      if (end < time) lo = mid + 1; else hi = mid - 1;
    }
    return -1;
  }

  /**
   * Описанието за един сигнал: + разстоянието за „стоп на входа“ по ATR при сигнала (в цена) и, при отворена сделка,
   * най-късният изход по брой свещи (deadline, секунди), когато е до 60 свещи — по-далечният не е практическо ограничение.
   */
  FX.manageFor = function (sig, strat, tf, series) {
    const m = Object.assign({}, FX.manageOf(strat, tf), { deadline: null });
    if (m.be_atr !== null) {
      const i = series ? barOf(series, sig.signal_time) : -1;
      const a = i >= 0 ? series.atr[i] : null;
      m.be_atr = Number.isFinite(a) ? FX.round(m.be_atr * a, series.info.digits) : null;
      if (m.be_atr === null && m.stop === "be") m.stop = m.after_first ? "tp1" : "fixed";
    }
    if (sig.status === "open" && Number.isFinite(sig.fill_time) && m.max_bars && m.max_bars <= 60) {
      const sec = FX.TIMEFRAMES[tf].seconds;
      m.deadline = FX.bt.addBars(Math.floor(sig.fill_time / sec) * sec, m.max_bars + 1, tf);
    }
    return m;
  };
})(self.FX = self.FX || {});
