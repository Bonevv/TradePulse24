/* Основа на двигателя: инструменти, графики, време. Работи и в браузъра, и във Web Worker. */
(function (FX) {
  "use strict";

  // spread = типичен спред + комисиона в пипсове. buf_scale = по-голям отстъп при златото.
  // Злато: 1 пипс = 0.10$, 1 лот = 100 унции, значи 1 пипс на лот = 10$ (като EUR/USD).
  FX.PAIRS = {
    EURUSD: { name: "EUR/USD", pip: 0.0001, digits: 5, spread: 1.0 },
    GBPUSD: { name: "GBP/USD", pip: 0.0001, digits: 5, spread: 1.4 },
    USDJPY: { name: "USD/JPY", pip: 0.01, digits: 3, spread: 1.2 },
    AUDUSD: { name: "AUD/USD", pip: 0.0001, digits: 5, spread: 1.2 },
    USDCHF: { name: "USD/CHF", pip: 0.0001, digits: 5, spread: 1.5 },
    USDCAD: { name: "USD/CAD", pip: 0.0001, digits: 5, spread: 1.5 },
    NZDUSD: { name: "NZD/USD", pip: 0.0001, digits: 5, spread: 1.6 },
    XAUUSD: { name: "XAU/USD", pip: 0.1, digits: 2, spread: 3.0, buf_scale: 10 },
    // Кръстосаните двойки не се теглят отделно: свещите им се смятат от двете основни на същото време (legs: [двойка, +1 умножава / −1 дели]).
    // Откриването и затварянето са точни; върхът и дъното — не (двете основни рядко стигат върха си в един и същи миг).
    // Затова честният тест ги проверява и с най-широката възможна свещ, и с най-тясната (само откриване и затваряне), а сигналите
    // са по средната. Спредът е моделен (типичен спред + комисиона при ECN сметка) — по-висок от основните.
    EURJPY: { name: "EUR/JPY", pip: 0.01, digits: 3, spread: 1.8, legs: [["EURUSD", 1], ["USDJPY", 1]] },
    GBPJPY: { name: "GBP/JPY", pip: 0.01, digits: 3, spread: 2.8, legs: [["GBPUSD", 1], ["USDJPY", 1]] },
    AUDJPY: { name: "AUD/JPY", pip: 0.01, digits: 3, spread: 2.0, legs: [["AUDUSD", 1], ["USDJPY", 1]] },
    EURGBP: { name: "EUR/GBP", pip: 0.0001, digits: 5, spread: 1.5, legs: [["EURUSD", 1], ["GBPUSD", -1]] },
    EURAUD: { name: "EUR/AUD", pip: 0.0001, digits: 5, spread: 2.4, legs: [["EURUSD", 1], ["AUDUSD", -1]] },
    EURCHF: { name: "EUR/CHF", pip: 0.0001, digits: 5, spread: 2.0, legs: [["EURUSD", 1], ["USDCHF", 1]] },
  };
  FX.PAIR_KEYS = Object.keys(FX.PAIRS);
  /** Осемте с отделни цени; кръстосаните се смятат от тях. */
  FX.CORE_KEYS = FX.PAIR_KEYS.filter((p) => !FX.PAIRS[p].legs);
  FX.CROSS_KEYS = FX.PAIR_KEYS.filter((p) => FX.PAIRS[p].legs);
  FX.CROSS_MODES = ["mid", "wide", "narrow"];

  // buffer_pips: отстъп за поръчки; valid_bars: колко свещи чака поръчката; max_bars: най-дълго държане.
  FX.TIMEFRAMES = {
    M15: { label: "15 минути", seconds: 900, style: "day", buffer_pips: 1, valid_bars: 4, max_bars: 96 },
    H1: { label: "1 час", seconds: 3600, style: "day", buffer_pips: 2, valid_bars: 3, max_bars: 14 },
    H4: { label: "4 часа", seconds: 14400, style: "swing", buffer_pips: 4, valid_bars: 3, max_bars: 30 },
    D1: { label: "1 ден", seconds: 86400, style: "swing", buffer_pips: 5, valid_bars: 3, max_bars: 20 },
  };
  FX.TF_KEYS = Object.keys(FX.TIMEFRAMES);

  FX.DAY_FIRST_HOUR = 7;
  FX.DAY_LAST_SETUP_HOUR = 17;
  FX.DAY_CLOSE_HOUR = 22;
  FX.TP1_R = 1.0;
  FX.TP2_R = 2.0;
  FX.STATS_RISK_PCT = 0.5;
  FX.PUBLISH_DELAY = 25 * 60; // за „на живо“: сигналът трябва да е бил видим поне толкова преди входа

  /* ---------------------------------------------------------- време (българско) */
  // ЕС: лятно часово време от последната неделя на март 01:00 UTC до последната неделя на октомври 01:00 UTC.
  const dstCache = {};
  function lastSunday(year, month) {
    const d = new Date(Date.UTC(year, month + 1, 0, 1, 0, 0));
    d.setUTCDate(d.getUTCDate() - d.getUTCDay());
    return d.getTime() / 1000;
  }
  FX.sofiaOffset = function (t) {
    const y = new Date(t * 1000).getUTCFullYear();
    let c = dstCache[y];
    if (!c) c = dstCache[y] = [lastSunday(y, 2), lastSunday(y, 9)];
    return t >= c[0] && t < c[1] ? 10800 : 7200;
  };
  /** Местно (българско) време: час, минута, ден от седмицата (пон = 0), дата като число ГГГГММДД. */
  FX.local = function (t) {
    const d = new Date((t + FX.sofiaOffset(t)) * 1000);
    return {
      hour: d.getUTCHours(), minute: d.getUTCMinutes(), weekday: (d.getUTCDay() + 6) % 7,
      date: d.getUTCFullYear() * 10000 + (d.getUTCMonth() + 1) * 100 + d.getUTCDate(),
      year: d.getUTCFullYear(),
    };
  };
  FX.utc = function (t) {
    const d = new Date(t * 1000);
    return { hour: d.getUTCHours(), weekday: (d.getUTCDay() + 6) % 7 };
  };
  /** Секундите на определен местен час в същия местен ден като t. */
  FX.localAt = function (t, hour) {
    const off = FX.sofiaOffset(t);
    const day = Math.floor((t + off) / 86400) * 86400;
    return day + hour * 3600 - off;
  };

  /** Закръгляне като в Python (по точния десетичен запис на числото, без грешка от умножение). */
  FX.round = function (x, d) {
    return Number(x.toFixed(d));
  };

  /* ---------------------------------------------------------- подготовка на свещите */
  /** Маха уикенд свещите; неделната дневна свещ се слепва с понеделник. */
  FX.cleanWeekend = function (tf, bars) {
    const out = [];
    let sunday = null;
    for (const b of bars) {
      const u = FX.utc(b[0]);
      if (tf === "H1" || tf === "M15") {
        if (u.weekday === 5 || (u.weekday === 6 && u.hour < 20)) continue;
        out.push(b);
      } else {
        if (u.weekday === 5) continue;
        if (u.weekday === 6) { sunday = b; continue; }
        let x = b;
        if (sunday && b[0] - sunday[0] > 0 && b[0] - sunday[0] <= 86400) {
          x = [b[0], sunday[1], Math.max(b[2], sunday[2]), Math.min(b[3], sunday[3]), b[4]];
        }
        sunday = null;
        out.push(x);
      }
    }
    return out;
  };

  /* ---------------------------------------------------------- пазарни часове (Ню Йорк) */
  // САЩ: лятно часово време от втората неделя на март 07:00 UTC до първата неделя на ноември 06:00 UTC.
  const nyCache = {};
  function nthSunday(year, month, n, hourUtc) {
    const first = new Date(Date.UTC(year, month, 1, hourUtc, 0, 0));
    first.setUTCDate(1 + ((7 - first.getUTCDay()) % 7) + (n - 1) * 7);
    return first.getTime() / 1000;
  }
  FX.newYorkOffset = function (t) {
    const y = new Date(t * 1000).getUTCFullYear();
    const c = nyCache[y] || (nyCache[y] = [nthSunday(y, 2, 2, 7), nthSunday(y, 10, 1, 6)]);
    return t >= c[0] && t < c[1] ? -14400 : -18000;
  };
  /** Нюйоркско време: ден от седмицата (нед = 0) и час. */
  FX.newYork = function (t) {
    const d = new Date((t + FX.newYorkOffset(t)) * 1000);
    return { weekday: d.getUTCDay(), hour: d.getUTCHours() };
  };
  /** Валутният пазар работи от неделя 17:00 до петък 17:00 нюйоркско време. */
  FX.marketOpenAt = function (t) {
    const ny = FX.newYork(t);
    return !(ny.weekday === 6 || (ny.weekday === 5 && ny.hour >= 17) || (ny.weekday === 0 && ny.hour < 17));
  };
  /** Златото има дневна почивка 17:00–18:00 нюйоркско време от понеделник до четвъртък. */
  FX.goldBreakAt = function (t) {
    const ny = FX.newYork(t);
    return ny.weekday >= 1 && ny.weekday <= 4 && ny.hour === 17;
  };
  /** Първият петък 17:00 нюйоркско време след t: седмичното затваряне. */
  FX.weekCloseAfter = function (t) {
    const off = FX.newYorkOffset(t), local = t + off, d = new Date(local * 1000);
    const dayStart = Math.floor(local / 86400) * 86400;
    let close = dayStart + ((5 - d.getUTCDay() + 7) % 7) * 86400 + 17 * 3600;
    if (close <= local) close += 7 * 86400;
    return close - FX.newYorkOffset(close - off);
  };

  /**
   * Последната 4-часова свещ е готова, когато има последния си час или когато пазарът
   * е затворил за уикенда преди края ѝ. Иначе cron още не е донесъл всички часове и свещта
   * се изчаква, за да не се появи сигнал, който после се променя. По-ранните свещи не се пипат.
   */
  FX.dropOpenH4 = function (h4, h1) {
    if (!h4.length || !h1.length) return h4;
    const last = h4[h4.length - 1], lastHour = h1[h1.length - 1][0];
    if (lastHour < last[0] || lastHour >= last[0] + 3 * 3600) return h4;
    const close = FX.weekCloseAfter(last[0]);
    if (close < last[0] + 14400 && lastHour + 3600 >= close) return h4;
    return h4.slice(0, -1);
  };

  /* ---------------------------------------------------------- кръстосани двойки */
  const legValue = (x, e) => (e > 0 ? x : 1 / x);
  /**
   * Свещите на кръстосана двойка от свещите на двете основни (само общите времена; уикендът вече е махнат).
   * mode: "wide" — най-широката възможна свещ (върховете на двете основни в един миг), "narrow" — най-тясната
   * (само откриване и затваряне), "mid" (по подразбиране) — средата между тях. Истинската свещ е между двете крайности.
   */
  FX.synthBars = function (pair, legBars, mode) {
    const info = FX.PAIRS[pair], [[, ea], [, eb]] = info.legs, d = info.digits, [A, B] = legBars, out = [];
    const f = (x, y) => legValue(x, ea) * legValue(y, eb);
    for (let i = 0, j = 0; i < A.length; i++) {
      const t = A[i][0];
      while (j < B.length && B[j][0] < t) j++;
      if (j >= B.length) break;
      if (B[j][0] !== t) continue;
      const a = A[i], b = B[j];
      const o = FX.round(f(a[1], b[1]), d), c = FX.round(f(a[4], b[4]), d);
      // Най-високото възможно: при умножение — върхът; при деление — дъното на делителя.
      const hi = f(ea > 0 ? a[2] : a[3], eb > 0 ? b[2] : b[3]), lo = f(ea > 0 ? a[3] : a[2], eb > 0 ? b[3] : b[2]);
      const top = Math.max(o, c), bottom = Math.min(o, c);
      const h = mode === "wide" ? hi : mode === "narrow" ? top : (hi + top) / 2;
      const l = mode === "wide" ? lo : mode === "narrow" ? bottom : (lo + bottom) / 2;
      out.push([t, o, Math.max(FX.round(h, d), top), Math.min(FX.round(l, d), bottom), c]);
    }
    return out;
  };
  /** Цената сега на кръстосана двойка от цените на основните; времето е по-старото от двете. */
  FX.synthQuote = function (pair, quotes) {
    const info = FX.PAIRS[pair], [[a, ea], [b, eb]] = info.legs, qa = quotes[a], qb = quotes[b];
    if (!qa || !qb || !(qa.price > 0) || !(qb.price > 0)) return null;
    return { price: FX.round(legValue(qa.price, ea) * legValue(qb.price, eb), info.digits), time: Math.min(qa.time || 0, qb.time || 0) };
  };

  FX.toH4 = function (h1) {
    const out = [];
    let cur = null;
    for (const [t, o, h, l, c] of h1) {
      const key = t - (t % 14400);
      if (cur && cur[0] === key) {
        cur[2] = Math.max(cur[2], h);
        cur[3] = Math.min(cur[3], l);
        cur[4] = c;
      } else {
        if (cur) out.push(cur);
        cur = [key, o, h, l, c];
      }
    }
    if (cur) out.push(cur);
    return out;
  };
})(self.FX = self.FX || {});
