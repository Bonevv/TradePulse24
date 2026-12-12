/* Версия 8: нови кандидати по публикувани изследвания. Правилата са в docs/STRATEGIES_V8.md — записани преди първия тест.
   Всички са „предварителни“: в препоръчаните влизат само след потвърждение от теста насам в телефона. */
(function (FX) {
  "use strict";
  const finite = Number.isFinite;
  const month = (s, i) => Math.floor(s.date[i] / 100);
  /** Първата дневна свещ на календарния месец (по българска дата). */
  const monthStart = (s, i) => i > 0 && month(s, i) !== month(s, i - 1);
  /** Затварянето на последната свещ до t (двоично търсене). */
  function closeAt(s, t) {
    let lo = 0, hi = s.n - 1, found = -1;
    while (lo <= hi) { const mid = (lo + hi) >>> 1; if (s.t[mid] <= t) { found = mid; lo = mid + 1; } else hi = mid - 1; }
    return found >= 0 ? s.c[found] : null;
  }
  const word = { 3: "3 месеца", 6: "6 месеца", 12: "12 месеца" };

  function momentum(months) {
    const back = Math.round(months * 30.4375) * 86400;
    return (s, i) => {
      if (!monthStart(s, i) || s.t[i] - back < s.t[0]) return null;
      const past = closeAt(s, s.t[i] - back), a = s.atr[i];
      if (!(past > 0) || !(a > 0) || s.c[i] === past) return null;
      const d = s.c[i] > past ? 1 : -1, change = (s.c[i] / past - 1) * 100;
      return [[FX.ord.market(d, s.c[i], 4 * a)], `Нов месец: цената е ${change > 0 ? "над" : "под"} нивото отпреди ${word[months]} (${change > 0 ? "+" : ""}${change.toFixed(1)}%), затова ${d === 1 ? "купуваме" : "продаваме"} до началото на следващия месец.`];
    };
  }
  const monthEnd = (st, s, i) => monthStart(s, i) && i > st.fill_bar ? ["close", "Нов месец: изход и нова проверка на посоката"] : null;

  const SESSIONS = { london: [10, 0, "Лондон", "10:00–10:30"], ny: [15, 30, "Ню Йорк", "15:30–16:00"] };
  function openingRange(session) {
    const [hour, minute, place, span] = SESSIONS[session];
    return (s, i) => {
      // Сигналната свещ е втората от диапазона: 10:15 (Лондон) или 15:45 (Ню Йорк).
      if (i < 1 || s.hour[i - 1] !== hour || s.minute[i - 1] !== minute || s.t[i] - s.t[i - 1] !== s.sec || s.date[i] !== s.date[i - 1]) return null;
      const daily = s.peer("D1"), k = s.align("D1")[i];
      const dayAtr = daily && k >= 0 ? daily.atr[k] : null;
      if (!(dayAtr > 0)) return null;
      const high = Math.max(s.h[i - 1], s.h[i]), low = Math.min(s.l[i - 1], s.l[i]), width = high - low;
      if (!(width >= .1 * dayAtr && width <= .6 * dayAtr)) return null;
      const buyAt = high + s.buf, sellAt = low - s.buf, risk = buyAt - sellAt;
      if (!(risk >= 5 * s.info.spread * s.pip)) return null;
      const activate = s.t[i] + s.sec + FX.PUBLISH_DELAY;
      const buy = { dir: 1, entry: buyAt, stop: sellAt, type: "stop", activate_after: activate };
      const sell = { dir: -1, entry: sellAt, stop: buyAt, type: "stop", activate_after: activate };
      return [[buy, sell], `Диапазонът на първите 30 минути (${place}, ${span}) е ${(width / dayAtr * 100).toFixed(0)}% от дневния ATR. Две стоп поръчки отвъд него; изпълнението на едната отменя другата. Активни 25 минути след сигнала — ранно докосване го отменя.`];
    };
  }

  const literature = "Moskowitz, Ooi, Pedersen (2012), „Time Series Momentum“, Journal of Financial Economics; Hurst, Ooi, Pedersen (2017), „A Century of Evidence on Trend-Following Investing“.";
  const orb = "Toby Crabel (1990), „Day Trading with Short Term Price Patterns and Opening Range Breakout“; Zarattini, Barbon, Aziz (2023), „Can Day Trading Really Be Profitable?“ (SSRN 4416622).";
  const base = { version: 1, provisional: true, origin: "research", group: "За тест", approx: true, spec: null, strict_expiry: true };
  const swing = [3, 6, 12].map((months) => ({ ...base, key: `v8_tsmom_${months}`, name: `Месечен тренд ${months} м.`, tfs: ["D1"],
    family: "trend", session: "free", exit: { parts: [[1, null]] }, valid_bars: 1, max_bars: 31, manage: monthEnd, fn: momentum(months),
    short: `Веднъж месечно: купува, ако цената е над нивото отпреди ${word[months]}, и продава, ако е под него.`,
    rules: [`В края на първия ден от всеки месец се сравнява затварянето със затварянето отпреди ${word[months]}.`,
      "По-високо — покупка; по-ниско — продажба. Вход на следващото отваряне.", "Стоп 4 ATR(14) от входа. Няма фиксирана цел."],
    exit_rules: ["Изход в края на първия ден от следващия месец, когато се проверява новата посока (или на стопа).", "Ако посоката е същата, това е нова сделка от същото място."],
    source: literature, note: "Версия 1, записана преди теста (docs/STRATEGIES_V8.md). Опростяване: спот цена без лихвената разлика и стоп за риск 1R." }));
  const day = ["london", "ny"].map((session) => ({ ...base, key: `v8_orb_${session}`, name: `Пробив на първите 30 минути · ${SESSIONS[session][2]}`, tfs: ["M15"],
    family: "session-break", session: "site", exit: { parts: [[1, null]] }, valid_bars: 8, max_bars: 96, keep_pending: true, fn: openingRange(session),
    close_hour_day: 22, pending_close_hour_day: 21, max_per_day_day: 1, require_session_close: true, strict_daily_fills: true,
    short: `Пробив на диапазона от първите 30 минути на ${SESSIONS[session][2] === "Лондон" ? "Лондон" : "Ню Йорк"} (${SESSIONS[session][3]}), с изход до 22:00.`,
    rules: [`Диапазонът е от двете M15 свещи ${SESSIONS[session][3]} по софийско време.`, "Ширина между 0,1 и 0,6 от дневния ATR(14) и поне 5 спреда.",
      "Стоп поръчки една стъпка над върха и под дъното; изпълнението на едната отменя другата.", "Активни 25 минути след сигнала (време да се поставят); ранно докосване отменя сигнала. Срок 2 часа, най-късно 21:00."],
    exit_rules: ["Стоп на другия край на диапазона. Няма фиксирана цел.", "Останалата позиция се затваря до 22:00 Europe/Sofia."],
    source: orb, note: "Версия 1, записана преди теста (docs/STRATEGIES_V8.md). Доказателствата са главно за акции и фючърси; за валути и злато — неясно." }));
  FX.V8_CANDIDATES = swing.concat(day);
  for (const strat of FX.V8_CANDIDATES) { strat.retired_tfs = []; strat.provisional_tfs = []; }
  FX.RESEARCH = (FX.RESEARCH || []).concat(FX.V8_CANDIDATES);
})(self.FX = self.FX || {});
