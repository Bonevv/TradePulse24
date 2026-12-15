/* Едни и същи проверки за оригиналите, преработките и отделните инструменти. */
(function (FX) {
  "use strict";
  const compact = (s) => Object.fromEntries(["trades", "avg_r", "profit_factor", "total_r", "max_dd_r", "win_rate"].filter((k) => s[k] !== undefined).map((k) => [k, s[k]]));
  /* По-високи разходи за стрес теста: още един спред, приплъзване и финансиране за всеки ден
     в позиция (годишен процент от цената). Злато при покупка и продажбата на USD/JPY и USD/CHF
     обикновено плащат повече суап; при кръстосаните — страната срещу по-високата лихва (приблизително, по лихвите
     в края на 2026 + надценка на брокера). Въведеният реален суап заменя предположението. */
  FX.STRESS = { slippage_pips: 0.3, carry_pct: { default: 1, XAUUSD_long: 5, USDJPY_short: 3, USDCHF_short: 3,
    EURJPY_short: 2.5, GBPJPY_short: 4, AUDJPY_short: 3.5, EURCHF_short: 2.5, EURGBP_long: 2.5, EURAUD_long: 2.5 } };
  /* Сравнение със случайни входове: z ≥ 1.65 е над ~95%, z ≥ 2.33 — над ~99% от случайните варианти. */
  FX.BENCH = { runs: 60, watch_z: 1.65, suitable_z: 2.33 };
  FX.stressR = function (t) {
    const info = FX.PAIRS[t.pair], risk = Math.abs(t.fill_price - t.stop0);
    if (!info || !(risk > 0)) return t.r;
    const spread = t.cost_breakdown?.spread ?? info.spread * info.pip / risk;
    const slippage = FX.STRESS.slippage_pips * info.pip / risk;
    const from = t.fill_time || t.signal_time || 0, to = t.exit_time || from, days = Math.max(0, (to - from) / 86400);
    const pct = FX.STRESS.carry_pct[t.pair + (t.dir === -1 ? "_short" : "_long")] ?? FX.STRESS.carry_pct.default;
    const carry = t.cost_breakdown?.swap ? 0 : (pct / 100) * t.fill_price * days / 365 / risk;
    return t.r - spread - slippage - carry;
  };
  FX.evaluate = function (trades, start, end) {
    const closed = trades.filter((t) => t.status === "closed"), cutoff = Math.floor(start + .7 * (end - start));
    const summary = (list, a = start, b = end) => compact(FX.bt.summarize(list, a, b));
    const stress = closed.map((t) => ({ ...t, r: FX.stressR(t) }));
    const side = (d) => {
      const list = closed.filter((t) => (t.dir === -1 ? -1 : 1) === d);
      return { trades: list.length, avg_r: list.length ? FX.round(list.reduce((sum, t) => sum + t.r, 0) / list.length, 3) : null };
    };
    const rs = closed.map((t) => t.r), n = rs.length, mean = n ? rs.reduce((a, b) => a + b, 0) / n : 0;
    const sd = n > 1 ? Math.sqrt(rs.reduce((a, r) => a + (r - mean) ** 2, 0) / (n - 1)) : 0;
    const lastYear = new Date((end - 1) * 1000).getUTCFullYear(), years = [];
    for (let year = lastYear - 2; year <= lastYear; year++) {
      const a = Date.UTC(year, 0, 1) / 1000, b = Date.UTC(year + 1, 0, 1) / 1000;
      years.push({ year, ...summary(closed.filter((t) => t.signal_time >= a && t.exit_time < b), Math.max(a, start), Math.min(b, end)) });
    }
    return { full: { ...summary(closed), t_stat: n > 1 && sd > 0 ? FX.round(mean / sd * Math.sqrt(n), 2) : null },
      training: summary(closed.filter((t) => t.exit_time < cutoff), start, cutoff),
      holdout: summary(closed.filter((t) => t.signal_time >= cutoff), cutoff, end), stress: summary(stress), years, cutoff,
      directions: { long: side(1), short: side(-1) } };
  };
  /** Печели само в едната посока, а другата губи: вероятно печалбата идва от общата посока на пазара. */
  FX.oneSided = (dirs) => !!dirs && [["long", "short"], ["short", "long"]].some(([x, y]) => dirs[x]?.trades >= 10 && dirs[x].avg_r <= 0 && dirs[y]?.avg_r > 0);

  /* Случайни входове със същия изход. Пазим дела на покупките, часовете на сигналите, разстоянието
     до стопа (в ATR) и честотата. Ако стратегията не е по-добра от тях, печалбата ѝ идва от
     посоката на пазара или от случайност, не от момента на входа. */
  const hashText = (text) => { let h = 2166136261; for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619); return h >>> 0; };
  function rnd(seed, i, salt) {
    let x = Math.imul(seed ^ 0x9e3779b9, 0x85ebca6b) ^ Math.imul(i + 1, 0xc2b2ae35) ^ Math.imul(salt + 7, 0x27d4eb2f);
    x ^= x >>> 15; x = Math.imul(x, 0x2c1b3c6d); x ^= x >>> 12; x = Math.imul(x, 0x297a2d39); x ^= x >>> 15;
    return (x >>> 0) / 4294967296;
  }
  const median = (list) => { if (!list.length) return null; const a = [...list].sort((x, y) => x - y); return a[Math.floor((a.length - 1) / 2)]; };
  FX.randomBaseline = function (s, subs, strat, trades, now, runs = FX.BENCH.runs) {
    const closed = trades.filter((t) => t.status === "closed" && t.pair === s.pair && Number.isFinite(t.r));
    const n = closed.length;
    if (n < 30 || !s.n) return null;
    const index = new Map();
    for (let i = 0; i < s.n; i++) index.set(s.t[i] + s.sec, i);
    const ratios = [], hours = new Set(), targets = strat.exit.parts.map(() => []);
    let longs = 0, held = 0;
    for (const t of closed) {
      if (t.dir === 1) longs += 1;
      const i = index.get(t.signal_time), risk = Math.abs(t.fill_price - t.stop0);
      if (i !== undefined) { hours.add(s.hour[i]); const a = s.atr[i]; if (a > 0 && risk > 0) ratios.push(risk / a); }
      held += Math.max(1, ((t.exit_time || 0) - (t.fill_time || t.signal_time || 0)) / s.sec);
      (t.parts || []).forEach((p, k) => { if (targets[k] && p.tp !== null && p.tp !== undefined && risk > 0) targets[k].push((p.tp - t.fill_price) * t.dir / risk); });
    }
    if (ratios.length < 10 || !hours.size) return null;
    const longShare = longs / n;
    const parts = strat.exit.parts.map(([w, r], k) => [w, r || median(targets[k]) || null]);
    const manage = strat.manage ? (st, ser, i) => { const act = strat.manage(st, ser, i); return act && act[0] === "reverse" ? ["close"] : act; } : null;
    let seed = hashText(`${strat.key}|${s.tf}|${s.pair}`), p = 0;
    const random = Object.assign({}, strat, {
      key: strat.key + "~random", origin: "benchmark", own_hours: true, keep_pending: false, strict_expiry: false,
      exit: { ...strat.exit, parts }, manage,
      fn: (ser, i) => {
        if (!hours.has(ser.hour[i]) || rnd(seed, i, 1) >= p) return null;
        const a = ser.atr[i];
        if (!(a > 0)) return null;
        const d = rnd(seed, i, 2) < longShare ? 1 : -1, ratio = ratios[Math.floor(rnd(seed, i, 3) * ratios.length)];
        return [[FX.ord.market(d, ser.c[i], ratio * a)], "Случаен вход за сравнение"];
      },
    });
    const memo = s.memo;
    const once = () => {
      s.memo = {};
      const out = FX.bt.simulate(s, random, now, subs).filter((t) => t.status === "closed");
      return { n: out.length, avg: out.length ? out.reduce((sum, t) => sum + t.r, 0) / out.length : null };
    };
    try {
      let eligible = 0;
      for (let i = 60; i < s.n; i++) if (hours.has(s.hour[i])) eligible += 1;
      const busy = Math.min(0.9, held / Math.max(1, s.n - 60));
      p = Math.min(0.95, n / Math.max(n, eligible * (1 - busy)));
      const pilot = once();
      if (pilot.n > 0) p = Math.min(0.95, Math.max(p / 4, p * n / pilot.n));
      const avgs = [], counts = [];
      for (let k = 0; k < runs; k++) {
        seed = hashText(`${strat.key}|${s.tf}|${s.pair}|${k}`);
        const res = once();
        if (res.n >= 10 && res.avg !== null) { avgs.push(res.avg); counts.push(res.n); }
      }
      if (avgs.length < Math.min(10, runs)) return null;
      const avg = closed.reduce((sum, t) => sum + t.r, 0) / n, mean = avgs.reduce((a, b) => a + b, 0) / avgs.length;
      const sd = Math.sqrt(avgs.reduce((a, x) => a + (x - mean) ** 2, 0) / Math.max(1, avgs.length - 1));
      const sorted = [...avgs].sort((a, b) => a - b);
      const z = sd > 1e-9 ? (avg - mean) / sd : avg > mean ? 99 : 0;
      return { schema: 1, runs: avgs.length, trades: n, random_trades: median(counts), long_share: FX.round(longShare, 2),
        mean_r: FX.round(mean, 3), sd_r: FX.round(sd, 3), p95_r: FX.round(sorted[Math.min(sorted.length - 1, Math.ceil(0.95 * sorted.length) - 1)], 3),
        avg_r: FX.round(avg, 3), z: FX.round(z, 2), percentile: Math.round(100 * avgs.filter((x) => x < avg).length / avgs.length) };
    } finally { s.memo = memo; }
  };
  const fmtR = (v) => (v > 0 ? "+" : "") + Number(v).toFixed(2) + "R";
  FX.benchText = (bench) => bench ? `Случайни входове със същия изход и ${Math.round(bench.long_share * 100)}% покупки дават средно ${fmtR(bench.mean_r)}; стратегията е над ${bench.percentile}% от тях.` : "";
  FX.assessPair = function (review, provisional) {
    const { full: f, training: a, holdout: b, stress, years, benchmark: bench, directions: dirs } = review;
    if (f.trades < 30 || a.trades < 15 || b.trades < 10) return { status: "few", allowed: false, label: "Малко данни", reason: "Нужни са поне 30 сделки общо, 15 в първия и 10 в последния период." };
    if (!(f.avg_r > 0)) return { status: "bad", allowed: false, label: "Отрицателен резултат", reason: "Общият резултат след моделния спред е отрицателен или нулев." };
    const pf = f.profit_factor === null ? Infinity : f.profit_factor;
    if (!(a.avg_r > 0 && b.avg_r > 0 && stress.avg_r > 0 && f.avg_r >= .08 && pf >= 1.1)) return { status: "unstable", allowed: false, label: "Неустойчив резултат", reason: "Не покрива положителни два периода, поне 0.08R средно, PF 1.10 и положителен резултат при по-високи разходи (още един спред, приплъзване и суап)." };
    if (!bench) return { status: "unchecked", allowed: false, label: "Без сравнение", reason: "Липсва сравнението със случайни входове. Без него не знаем дали печалбата не идва само от посоката на пазара." };
    if (!(bench.z >= FX.BENCH.watch_z)) return { status: "random", allowed: false, label: "Като случайни входове", reason: FX.benchText(bench) + " Нужни са поне 95%. Печалбата идва от посоката на пазара или от случайност." };
    const oneSided = FX.oneSided(dirs), recent = years.filter((y) => y.trades >= 10);
    const suitable = !provisional && !oneSided && bench.z >= FX.BENCH.suitable_z && f.trades >= 60 && a.trades >= 30 && b.trades >= 20 && b.avg_r >= .08 && pf >= 1.2 && recent.length >= 2 && recent.every((y) => y.avg_r > 0);
    const side = oneSided ? " Печели само в едната посока, затова може да зависи от общата посока на пазара." : "";
    return suitable ? { status: "suitable", allowed: true, label: "Подходящ в теста", reason: "Покрива двата периода, по-високите разходи, поне две от последните три години и е над 99% от случайните входове. " + FX.benchText(bench) + " Историческа оценка, без гаранция занапред." }
      : { status: "watch", allowed: true, label: "За наблюдение", reason: (provisional ? "Правилата са преработвани по вече разглеждана история. " : "Покрива основната проверка, но още няма по-силно потвърждение. ") + FX.benchText(bench) + side };
  };
  /** engine (по желание) пуска сравнението със случайни входове за двойките с положителен резултат. */
  FX.reviewEntry = function (entry, strat, res, testedAt, engine) {
    entry.evaluation = FX.evaluate(res.trades, res.start, res.end);
    entry.pair_review = { schema: 2, version: strat.version || strat.spec?.version || 1, tested_at: testedAt, data_end: res.end };
    const rows = entry.per_pair || [], provisional = FX.isProvisional ? FX.isProvisional(strat, entry.tf) : !!strat.provisional;
    entry.per_pair = (strat.pairs || FX.PAIR_KEYS).map((pair) => {
      const own = res.trades.filter((t) => t.pair === pair), report = FX.evaluate(own, res.start, res.end);
      if (engine && report.full.trades >= 30 && report.full.avg_r > 0) report.benchmark = engine.benchmark(strat, entry.tf, pair, own);
      const row = rows.find((p) => p.pair === pair) || { verdict: "few", verdict_label: FX.VERDICT_LABELS.few };
      const beaten = report.benchmark && report.benchmark.z >= FX.BENCH.suitable_z;
      const verdict = row.verdict === "good" && !beaten ? { verdict: "weak", verdict_label: FX.VERDICT_LABELS.weak } : {};
      return { ...row, ...verdict, pair, name: FX.PAIRS[pair].name, ...report.full, review: report, benchmark: report.benchmark || null, directions: report.directions, assessment: FX.assessPair(report, provisional) };
    });
    if (entry.stats?.verdict === "good" && !entry.per_pair.some((p) => p.verdict === "good")) Object.assign(entry.stats, { verdict: "weak", verdict_label: FX.VERDICT_LABELS.weak });
    return entry;
  };

  /* Оценка по двойка: същите думи като общата оценка, но само върху сделките на един инструмент.
     „Силна“ за двойката иска повече от общата: и последните 30% от историята, и двойния спред. */
  FX.VERDICT_LABELS = { good: "Силна", tested: "Силна в теста", weak: "Слаба", bad: "Не работи", few: "Недостатъчно сделки" };
  FX.PAIR_VERDICT_REASON = {
    good: "Покрива историческата проверка и има поне 30 сделки след теста, които не са много по-слаби от него. Не е гаранция за бъдещето.",
    tested: "Поне 30 сделки, средно поне +0.08R след спреда, печалба ÷ загуба поне 1.15, печалба в двете половини, в последните 30% и при двоен спред. Това е историческа оценка: „Силна“ става след 30 сделки след теста.",
    weak: "На печалба за този инструмент, но не покрива всички проверки за „Силна“.",
    bad: "Губи на този инструмент след спреда.",
    few: "Под 30 сделки на този инструмент. Не може да се прецени.",
  };
  FX.pairVerdict = function (s, review, provisional) {
    if (!s.trades || s.trades < 30) return "few";
    if (!(s.avg_r > 0)) return "bad";
    const pf = s.profit_factor === null ? Infinity : s.profit_factor, h = review.holdout;
    const strong = s.avg_r >= .08 && pf >= 1.15 && s.avg_first > 0 && s.avg_second > 0 && h.trades >= 10 && h.avg_r > 0 && review.stress.avg_r > 0;
    return strong && !provisional ? "good" : "weak";
  };
  const thin = (curve, n = 30) => {
    if (!curve || curve.length <= n) return curve || [];
    const step = (curve.length - 1) / (n - 1);
    return Array.from({ length: n }, (_, k) => curve[Math.round(k * step)]).map(([t, v]) => [t, FX.round(v, 1)]);
  };
  /** Ред за една двойка в картата на стратегията. */
  FX.pairRow = function (trades, pair, start, end, provisional) {
    const closed = trades.filter((t) => t.status === "closed");
    const s = FX.bt.summarize(closed, start, end), review = FX.evaluate(closed, start, end);
    const verdict = FX.pairVerdict(s, review, provisional), v = (x) => (x === undefined ? null : x);
    return {
      pair, name: FX.PAIRS[pair].name, trades: s.trades, win_rate: v(s.win_rate), avg_r: v(s.avg_r), total_r: v(s.total_r), profit_factor: v(s.profit_factor),
      max_dd_r: v(s.max_dd_r), avg_first: v(s.avg_first), avg_second: v(s.avg_second), holdout: [review.holdout.trades, v(review.holdout.avg_r)],
      stress_r: v(review.stress.avg_r), curve: thin(s.curve), verdict, verdict_label: FX.VERDICT_LABELS[verdict],
    };
  };
  /* Потвърждение занапред. Историческият тест е правен върху вече разгледани данни; при много
     тествани варианта част от тях изглеждат добре случайно. Затова „Силна“ иска и поне 30 сделки
     след замразяването на правилата (края на историята от първия тест на версията). */
  FX.FORWARD_MIN = 30;
  FX.frozenAt = (entry) => entry?.frozen_at || entry?.pair_review?.data_end || entry?.stats?.end || 0;
  /** Добавя към всеки ред сделките след frozenAt. Пуска се в Лабораторията върху цялата история. */
  FX.addForward = function (entry, trades, frozenAt) {
    entry.frozen_at = frozenAt;
    for (const row of entry.per_pair || []) {
      const closed = trades.filter((t) => t.pair === row.pair && t.status === "closed" && t.signal_time >= frozenAt);
      const total = closed.reduce((sum, t) => sum + t.r, 0);
      row.forward = { since: frozenAt, trades: closed.length, avg_r: closed.length ? FX.round(total / closed.length, 3) : null, total_r: FX.round(total, 2) };
    }
    return entry;
  };
  /** pending: още няма 30 сделки; confirmed: положителни и поне половината от теста; weaker; failed. */
  FX.forwardState = function (row) {
    const f = row?.forward, trades = f?.trades || 0, avg = f?.avg_r ?? null;
    if (trades < FX.FORWARD_MIN) return { state: "pending", trades, avg_r: avg };
    if (!(avg > 0)) return { state: "failed", trades, avg_r: avg };
    if (row.avg_r > 0 && avg < row.avg_r / 2) return { state: "weaker", trades, avg_r: avg };
    return { state: "confirmed", trades, avg_r: avg };
  };
  FX.FORWARD_REASON = {
    failed: "Историческият тест е положителен, но поне 30 сделки след него са на загуба. Пусни нов анализ, преди да разчиташ на нея.",
    weaker: "Сделките след теста са на печалба, но под половината от средния резултат в теста.",
  };

  /** Оценка на ред без нов тест (стари резултати): без отделните проверки не може да е „Силна“. */
  FX.rowVerdict = function (row) {
    let verdict;
    if (row?.verdict) verdict = row.verdict;
    else if (!row || !(row.trades >= 30)) return "few";
    else verdict = row.avg_r > 0 ? "weak" : "bad";
    const strongInTest = verdict === "good" || row.historical_verdict === "good";
    if (!strongInTest) return verdict;
    const forward = FX.forwardState(row).state;
    if (forward === "confirmed") return "good";
    if (forward === "failed") return "bad";
    if (forward === "weaker") return "weak";
    return verdict === "good" ? "tested" : verdict;
  };

  /** Изборът за двойката; положителен исторически избор се спира, ако 30+ сделки след теста не го потвърждават. */
  FX.pairChoice = function (entry, pair, now) {
    const choice = historicalChoice(entry, pair, now), row = entry?.per_pair?.find((p) => p.pair === pair);
    if (!row || ["archived", "stale"].includes(choice.status)) return choice;
    const forward = FX.forwardState(row);
    if (choice.allowed && (forward.state === "failed" || forward.state === "weaker"))
      return { status: forward.state === "failed" ? "bad" : "weak", allowed: false, label: forward.state === "failed" ? "Не се потвърди" : "По-слаба след теста", reason: FX.FORWARD_REASON[forward.state], forward };
    if (forward.state === "confirmed" && (choice.allowed || row.historical_verdict === "good"))
      return { status: "good", verdict: "good", allowed: true, label: "Силна", reason: FX.PAIR_VERDICT_REASON.good, forward };
    return { ...choice, forward };
  };

  function historicalChoice(entry, pair, now) {
    if (entry?.retired) return { status: "archived", allowed: false, label: "Архив", reason: "Старите правила се пазят за сравнение и за вече следените сигнали." };
    const row = entry?.per_pair?.find((p) => p.pair === pair);
    if (!row) return { status: "few", allowed: false, label: "Няма тест", reason: "Нужен е тест от Лабораторията върху цялата история." };
    const end = entry.pair_review?.data_end || entry.stats?.end;
    if (!end || now - end > 90 * 86400 || end > now + 60) return { status: "stale", allowed: false, label: "Нужен нов тест", reason: "Ценовата история на оценката е по-стара от 90 дни или има невалидно време." };
    if (entry.pair_review && entry.pair_review.version !== (entry.version || 1)) return { status: "stale", allowed: false, label: "Променени правила", reason: "Резултатът е от друга версия. Пусни нов тест." };
    if (entry.costs_outdated) return { status: "stale", allowed: false, label: "Променени разходи", reason: "Пусни нов тест с текущите разходи." };
    if (entry.provisional) {
      if (row.assessment) return { ...row.assessment, status: row.assessment.allowed ? "watch" : row.assessment.status, ...(row.assessment.allowed ? { label: "За наблюдение" } : {}) };
      const allowed = row.historical_verdict === "good" || row.verdict === "good";
      return { status: allowed ? "watch" : FX.rowVerdict(row), allowed, label: allowed ? "За наблюдение" : "За тест",
        reason: allowed ? "Покрива историческата проверка, но е избрана по вече разглеждани данни. Нужно е проследяване занапред." : "Този кандидат още не покрива проверката за инструмента." };
    }
    if (row.verdict && FX.VERDICT_LABELS[row.verdict]) {
      const shown = row.verdict === "good" ? "tested" : row.verdict;
      return { status: shown, verdict: shown, allowed: row.verdict === "good", label: FX.VERDICT_LABELS[shown], reason: FX.PAIR_VERDICT_REASON[shown] };
    }
    if (entry.pair_review?.schema === 1 && row.assessment && entry.pair_review.version === (entry.version || 1)) return row.assessment;
    const allowed = row.trades >= 30 && row.avg_r >= .08;
    return { status: "unverified", allowed, label: "Непълна архивна проверка", reason: allowed ? "Положителен общ резултат и поне 30 сделки. Липсват отделните периоди и проверката на разходите; пусни нов тест." : "Архивът не покрива поне 30 сделки и 0.08R средно за този инструмент. Пусни нов тест за пълна оценка." };
  };
})(self.FX = self.FX || {});
