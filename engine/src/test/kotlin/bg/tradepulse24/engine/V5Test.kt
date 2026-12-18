package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Версия 5: рискът само в „Сметки“, „Моите правила“, изречението при сигнала и треньорът. */
class V5Test {
    private fun at(dt: String): Long = LocalDateTime.parse(dt).atZone(MarketTime.SOFIA).toEpochSecond()
    private var n = 0
    private fun near(expected: Double, actual: Double?) = assertEquals(expected, actual!!, 0.01)
    private fun q(vararg p: Pair<String, Double>) = p.associate { it.first to Quote(it.second, 0) }
    private val none = emptyMap<String, Quote>()

    /** Затворена сделка по EURUSD: 0,1 лот, стоп 50 пипса (риск 50 $ = 1R при сметка 10 000 и 0,5%). */
    private fun closed(acc: String?, at: Long, money: Double, signal: String = "s${n++}", paper: Boolean = false, reason: String = "manual",
                       lots: Double = 0.1, suggested: Double? = 0.1, riskPct: Double? = 0.5, planR: Double? = null, overrode: Boolean = false) =
        MyTrade(id = "c${n++}", signalId = signal, strategy = "x", strategyName = "X", pair = "EURUSD", pairName = "EUR/USD", dir = 1, entry = 1.1, lots = lots,
            stop = 1.095, openedAt = at - 1800, risk = 0.005, status = "closed", closedAt = at, exitReason = reason, money = money, r = money / 50,
            account = acc, paper = paper, suggestedLots = suggested, riskPct = riskPct, overrode = overrode, planR = planR)

    private fun open(acc: String, opened: Long, pair: String = "EURUSD", dir: Int = 1, entry: Double = 1.1, lots: Double = 0.1, stop: Double = 1.095) =
        MyTrade(id = "o${n++}", signalId = "s${n++}", strategy = "x", strategyName = "X", pair = pair, pairName = pair, dir = dir, entry = entry, lots = lots,
            stop = stop, openedAt = opened, risk = kotlin.math.abs(entry - stop), account = acc)

    private fun personal(size: Double, start: Long, id: String = "p") = Prop.create(id, "Лична", null, size, "USD", 0, start, 0.0, "", start)

    @Test fun migrationMovesRiskIntoAccounts() {
        val now = at("2026-12-09T10:00")
        val v4 = Settings(balance = 5_000.0, accountCurrency = "EUR", riskPct = 0.5)
        val prop = Prop.create("f", "FTMO", PropFirms.get("ftmo-2step"), 100_000.0, "USD", 1, now - 86_400, 0.0, "", now - 86_400)
            .copy(riskPct = 0.5, stopLosses = 3, stopDayPct = 2.0)
        val loose = open("x", now - 3600).copy(account = null, currency = "EUR")
        val paper = closed(null, now - 7200, 120.0, paper = true)
        val d = Migrate.v5(Migrate.Data(v4, AccountBook(listOf(prop)), TradeBook(open = listOf(loose), closed = listOf(paper))), now)
        val mine = d.accounts.accounts.single { it.kind == "personal" }
        assertEquals(5_000.0, mine.size, 0.0); assertEquals("EUR", mine.currency)
        assertEquals("избраният риск остава", 0.5, mine.riskPct!!, 0.0)
        assertEquals(mine.id, d.accounts.main?.id); assertEquals(0.0, d.settings.balance, 0.0)
        assertEquals(mine.id, d.trades.open.single().account)
        // Личният стоп на сметката → „Моите правила“; рискът по подразбиране от версия 4 → по правилата.
        assertEquals(3, d.settings.rules.dayLosses); assertEquals(2.0, d.settings.rules.dayPct, 0.0)
        assertNull(d.accounts.get("f")!!.riskPct); assertEquals(0, d.accounts.get("f")!!.stopLosses)
        // Хартията — отделна сметка.
        val p = d.accounts.accounts.single { it.paper }
        assertEquals(p.id, d.trades.closed.single().account)
        near(5_120.0, Prop.status(p, d.trades, none, now, MyRules()).balance)
        assertEquals(5, d.accounts.version)
        assertEquals("втори път — нищо", d, Migrate.v5(d, now + 60))
    }

    @Test fun mainAccount() {
        val p = personal(1_000.0, 0)
        val f = Prop.create("f", "FTMO", PropFirms.get("ftmo-2step"), 100_000.0, "USD", 1, 0, 0.0, "", 0)
        val h = Prop.create("h", "", null, 10_000.0, "USD", 0, 0, 0.0, "", 0, paper = true)
        assertEquals("На хартия", h.name); assertEquals("на хартия", h.stageName())
        assertEquals("p", AccountBook(listOf(h, f, p)).main?.id)
        assertEquals("f", AccountBook(listOf(h, f)).main?.id)
        assertEquals("h", AccountBook(listOf(h, f), mainId = "h").main?.id)
        assertEquals("затворената не е основна", "f", AccountBook(listOf(h.copy(status = "closed"), f), mainId = "h").main?.id)
        assertNull(AccountBook().main)
    }

    /** Общият риск и рискът в една валута режат лота; обратната посока не се ограничава. */
    @Test fun openAndCurrencyCaps() {
        val now = at("2026-12-09T10:00")
        val a = personal(10_000.0, now - 86_400)
        val book = TradeBook(open = listOf(open("p", now - 600, lots = 0.16))) // риск 80 $
        val quotes = q("EURUSD" to 1.1)
        val openCap = Prop.status(a, book, quotes, now, MyRules(openPct = 1.0, currencyPct = 0.0))
        near(80.0, openCap.openRisk)
        val g = Prop.guard(openCap, "GBPUSD", 1, 1.3, 1.295, now, emptyList(), quotes, book = book)
        near(20.0, g.allowed); assertEquals(0.04, g.lots, 1e-9)
        // Причината — с числата: лимитът, какво го е изяло и колко остава (Версия 11).
        assertTrue(g.issues.joinToString { it.text }, g.issues.any { it.code == Prop.CUT && it.text.replace('\u00A0', ' ')
            .contains("Причината — общият риск в отворени сделки до 1% (100 $): отворените рискуват 80 $ (EURUSD −80 $) → остават 20 $.") })
        val cur = Prop.status(a, book, quotes, now, MyRules(openPct = 0.0, currencyPct = 1.0))
        val same = Prop.guard(cur, "EURUSD", 1, 1.1, 1.095, now, emptyList(), quotes, book = book)
        near(20.0, same.allowed)
        assertTrue(same.issues.joinToString { it.text }, same.issues.any { it.code == Prop.CUT && it.text.replace('\u00A0', ' ')
            .contains("Причината — рискът в EUR до 1% (100 $): ако EUR поевтинее, отворените губят 80 $ (EURUSD −80 $) → остават 20 $.") })
        val opposite = Prop.guard(cur, "EURUSD", -1, 1.1, 1.105, now, emptyList(), quotes, book = book)
        near(50.0, opposite.allowed); assertEquals(0.1, opposite.lots, 1e-9)
    }

    @Test fun stopAndNewsRules() {
        val now = at("2026-12-09T10:00")
        val a = personal(10_000.0, now - 86_400)
        val beginner = Prop.status(a, TradeBook(), none, now, MyRules.BEGINNER)
        assertTrue("без стоп — не", Prop.guard(beginner, "EURUSD", 1, 1.1, null, now, emptyList(), none).blocked)
        val pro = Prop.guard(Prop.status(a, TradeBook(), none, now, MyRules.EXPERIENCED), "EURUSD", 1, 1.1, null, now, emptyList(), none)
        assertFalse("опитен — само внимание", pro.blocked); assertTrue(pro.issues.any { it.level == "warn" }); assertEquals(0.0, pro.lots, 0.0)
        val cpi = CalendarEvent("cpi", now + 600, "USD", "CPI y/y", "high")
        val g = Prop.guard(beginner, "EURUSD", 1, 1.1, 1.095, now, listOf(cpi), none, newsMinutes = 15)
        assertTrue(g.blocked); assertEquals("news", g.issues.first { it.level == "stop" }.code)
        assertFalse("пауза 0 — без", Prop.guard(beginner, "EURUSD", 1, 1.1, 1.095, now, listOf(cpi), none, newsMinutes = 0).blocked)
    }

    /** Спад 5% → рискът наполовина; връща се чак под 2,5%. Тегленето и поправките не са спад. */
    @Test fun drawdownHalvesRisk() {
        val start = at("2026-12-01T10:00")
        val a = personal(10_000.0, start)
        val list = ArrayList<MyTrade>()
        fun st(t: Long) = Prop.status(a, TradeBook(closed = list.reversed()), none, t, MyRules.BEGINNER)
        list.add(closed("p", at("2026-12-01T12:00"), 1_000.0))
        assertFalse(st(at("2026-12-01T13:00")).halved)
        list.add(closed("p", at("2026-12-02T12:00"), -600.0)) // 10 400 от 11 000: −5,45%
        var s = st(at("2026-12-02T13:00"))
        assertTrue(s.halved); near(5.45, s.drawdownPct); near(0.25, s.riskPct); near(11_000.0, s.peak)
        assertTrue(Prop.guard(s, "EURUSD", 1, 1.1, 1.095, at("2026-12-02T13:00"), emptyList(), none).issues.any { it.text.contains("наполовина") })
        list.add(closed("p", at("2026-12-03T12:00"), 200.0)) // −3,6% — още наполовина
        assertTrue(st(at("2026-12-03T13:00")).halved)
        list.add(closed("p", at("2026-12-04T12:00"), 300.0)) // −0,9% — обратно
        s = st(at("2026-12-04T13:00"))
        assertFalse(s.halved); near(0.5, s.riskPct)
        assertTrue(Prop.reminders(st(at("2026-12-02T13:00")), emptyList(), TradeBook(), at("2026-12-02T13:00"), true).any { it.key.contains(":halved:") })
        // Синхронизиране с −600 (комисиони, теглене) на върха — не е спад.
        val book = TradeBook(closed = listOf(closed("p", at("2026-12-01T12:00"), 1_000.0)))
        val synced = Prop.sync(a, book, 10_400.0, at("2026-12-02T09:00"))
        assertFalse(Prop.status(synced, book, none, at("2026-12-02T10:00"), MyRules.BEGINNER).halved)
    }

    @Test fun dailyAndWeeklyStops() {
        val mon = at("2026-12-07T09:00")
        val a = personal(10_000.0, mon - 86_400)
        val rules = MyRules.BEGINNER
        // −160 днес (над 1,5% от 10 000) → дневен стоп.
        var s = Prop.status(a, TradeBook(closed = listOf(closed("p", mon + 600, -160.0))), none, mon + 900, rules)
        assertEquals("day", s.personalStop?.kind); assertTrue(s.personalStop!!.short.startsWith("Не днес"))
        assertTrue(Prop.guard(s, "EURUSD", 1, 1.1, 1.095, mon + 900, emptyList(), none).blocked)
        // По −140 в понеделник, вторник и сряда: всеки ден е под дневния стоп, но седмицата е −420 (над 4%).
        val week = listOf(closed("p", mon + 600, -140.0), closed("p", mon + 86_400 + 600, -140.0), closed("p", mon + 2 * 86_400 + 600, -140.0)).reversed()
        s = Prop.status(a, TradeBook(closed = week), none, mon + 2 * 86_400 + 900, rules)
        assertEquals("week", s.personalStop?.kind); near(-420.0, s.week); assertTrue(s.personalStop!!.short.contains("седмица"))
        assertTrue(Prop.reminders(s, emptyList(), TradeBook(), mon + 2 * 86_400 + 900, false).any { it.key == "prop:p:week:2026-12-07" })
        // Следващият понеделник — нова седмица.
        assertNull(Prop.status(a, TradeBook(closed = week), none, mon + 7 * 86_400, rules).personalStop)
        // Колко още днес: по-малкото от фирмата и личния стоп (FTMO 100K: −1 500 личен при 5 000 на фирмата).
        val f = Prop.create("f", "FTMO", PropFirms.get("ftmo-2step"), 100_000.0, "USD", 1, mon - 86_400, 0.0, "", mon - 86_400)
        val fs = Prop.status(f, TradeBook(), none, mon, rules)
        near(1_500.0, fs.dailySafe); assertTrue(fs.dailyMine); near(95_000.0, fs.dailyFloor)
    }

    /** Губещите сделки се броят във всички сметки, един сигнал в две сметки е една загуба; хартията се брои отделно. */
    @Test fun lossesCountAcrossAccounts() {
        val now = at("2026-12-09T15:00")
        val a = personal(10_000.0, now - 86_400, "a")
        val b = personal(10_000.0, now - 86_400, "b")
        val h = Prop.create("h", "", null, 10_000.0, "USD", 0, now - 86_400, 0.0, "", now - 86_400, paper = true)
        var book = TradeBook(closed = listOf(closed("a", now - 3600, -20.0, "s1"), closed("b", now - 3600, -20.0, "s1")))
        assertEquals(1, Prop.status(b, book, none, now, MyRules.BEGINNER).lossesToday)
        book = book.copy(closed = book.closed + closed("a", now - 600, -20.0, "s2"))
        val sb = Prop.status(b, book, none, now, MyRules.BEGINNER)
        assertEquals(2, sb.lossesToday); assertEquals("losses", sb.personalStop?.kind)
        assertNull(Prop.status(h, book, none, now, MyRules.BEGINNER).personalStop)
        // Едно общо напомняне за всички сметки.
        val keys = listOf(a, b).flatMap { Prop.reminders(Prop.status(it, book, none, now, MyRules.BEGINNER), emptyList(), book, now, true) }.map { it.key }
        assertEquals(keys.toString(), 1, keys.distinct().count { it.startsWith("prop:losses:") })
    }

    @Test fun verdictSentence() {
        val now = at("2026-12-09T11:00")
        val s = Signal("v", "s1-H1", strategyName = "Пробив", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", status = "open", signalTime = now - 3600,
            dir = 1, fillPrice = 1.1000, fillTime = now - 600, stop = 1.0950, stop0 = 1.0950, tp1 = 1.1100)
        val a = personal(10_000.0, now - 86_400)
        val quotes = q("EURUSD" to 1.1000)
        val main = Prop.status(a, TradeBook(), quotes, now, MyRules.BEGINNER)
        fun v(st: PropStatus?, many: Boolean = false, news: List<CalendarEvent> = emptyList(), sig: Signal = s, qs: Map<String, Quote> = quotes) =
            SignalNews.verdict(sig, now, Settings(), qs, news, st, many, TradeBook())!!
        assertEquals("✅ Купи 0,1 лота сега · стоп 1,095 · цел 1,11", v(main).text)
        assertEquals("Купи 0,1 лота сега (Лична)", v(main, many = true).action)
        assertEquals("без сметка — без лот", "✅ Купи сега · стоп 1,095 · цел 1,11", v(null).text)
        assertEquals(-1, v(main, qs = q("EURUSD" to 1.1040)).tone) // късно
        val stopped = Prop.status(a, TradeBook(closed = listOf(closed("p", now - 600, -200.0))), quotes, now, MyRules.BEGINNER)
        assertEquals("⛔ Не днес — дневният ти стоп е достигнат", v(stopped).text)
        val cpi = CalendarEvent("cpi", now + 600, "USD", "CPI y/y", "high")
        assertTrue(v(main, news = listOf(cpi)).text, v(main, news = listOf(cpi)).text.startsWith("⏳ Изчакай — след 10 мин новина за USD"))
        // „Изчакай новината“ е отбелязано — тогава отделното предупреждение за нея не се повтаря.
        assertTrue(v(main, news = listOf(cpi)).news); assertFalse(v(main).news)
        // Обяснението: изречение след точка започва с главна буква.
        val detail = Entry.advice(s, 1.1, now, listOf(cpi), 15)!!.detail
        assertTrue(detail, detail.contains("y/y. По-") && !Regex("""\. \p{Ll}""").containsMatchIn(detail))
        // Вече си вътре в основната сметка — съвет за вход няма; само на хартия — съветът е за основната; без сметки — която и да е.
        val mine = MyTrades.open(s, 1, 1.1, 0.1, 1.095, null, null, now - 300, "USD", account = a)
        fun entered(t: MyTrade, st: PropStatus?) = SignalNews.verdict(s, now, Settings(), quotes, emptyList(), st, false, TradeBook(open = listOf(t)))
        assertNull(entered(mine, main))
        assertNotNull(entered(mine.copy(account = "h", paper = true), main))
        assertNull(entered(mine.copy(account = null), null))
        // Две поръчки (пробив на диапазон 1,095–1,105): по 0,05 лота на всяка.
        val range = s.copy(status = "pending", dir = null, fillPrice = null, stop = null, stop0 = null, tp1 = null,
            orders = listOf(Order(1, entry = 1.1050, stop = 1.0950, tp1 = 1.1250), Order(-1, entry = 1.0950, stop = 1.1050, tp1 = 1.0750)))
        assertEquals("✅ Сложи Buy Stop 0,05 лота на 1,105 и Sell Stop 0,05 лота на 1,095 · която се задейства първа, отменя другата",
            v(main, sig = range, qs = q("EURUSD" to 1.1)).text)
    }

    /** Пауза за новина: пазачът казва „изчакай“, но лотът по правилата остава известен — за след новината. */
    @Test fun newsPauseKeepsTheLot() {
        val now = at("2026-12-09T11:00")
        val a = personal(10_000.0, now - 86_400)
        val quotes = q("EURUSD" to 1.1)
        val cpi = CalendarEvent("cpi", now + 600, "USD", "CPI y/y", "high")
        val g = Prop.guard(Prop.status(a, TradeBook(), quotes, now, MyRules.BEGINNER), "EURUSD", 1, 1.1, 1.095, now, listOf(cpi), quotes, 15)
        assertTrue(g.blocked && g.newsOnly); assertEquals(0.0, g.lots, 0.0); assertEquals(0.1, g.ruleLots, 1e-9)
        // Друга пречка освен новината (дневният стоп) — лот няма.
        val stopped = Prop.status(a, TradeBook(closed = listOf(closed("p", now - 600, -200.0))), quotes, now, MyRules.BEGINNER)
        val g2 = Prop.guard(stopped, "EURUSD", 1, 1.1, 1.095, now, listOf(cpi), quotes, 15)
        assertTrue(g2.blocked && !g2.newsOnly); assertEquals(0.0, g2.ruleLots, 0.0)
    }

    @Test fun planResultAndRules() {
        val t1 = open("p", 1000).copy(signalId = "a")
        val t2 = closed("p", 2000, -50.0, "b")
        val t3 = closed("p", 2000, -50.0, "c")
        val sig = Signal("a", "x", pair = "EURUSD", tf = "H1", status = "closed", signalTime = 0, r = 1.5)
        val book = MyTrades.plan(TradeBook(open = listOf(t1), closed = listOf(t2, t3)),
            listOf(sig, sig.copy(id = "b", r = -1.0), sig.copy(id = "c", status = "cancelled", r = null)))
        assertEquals(1.5, book.open.single().planR!!, 0.0); assertEquals(-1.0, book.closed[0].planR!!, 0.0); assertNull(book.closed[1].planR)
        // По правилата: стоп, лот до предложения +10%, без „въпреки“, без отдалечен стоп.
        assertNull(Coach.broken(t2))
        assertEquals("без стоп", Coach.broken(t2.copy(risk = null, stop = null)))
        assertNotNull(Coach.broken(t2.copy(lots = 0.12)))
        assertNull(Coach.broken(t2.copy(lots = 0.11)))
        assertEquals("отдалечен стоп", Coach.broken(t2.copy(stop = 1.09)))
        assertNull("стоп на печалба е наред", Coach.broken(t2.copy(stop = 1.105)))
        assertEquals("въпреки „не“ на пазача", Coach.broken(t2.copy(overrode = true)))
        // „Влязох“ пази какво каза пазачът.
        val s = Signal("z", "x", pair = "EURUSD", tf = "H1", status = "open", signalTime = 0, dir = 1, fillPrice = 1.1, stop = 1.095)
        val t = MyTrades.open(s, 1, 1.1, 0.1, 1.095, null, null, 5, "USD", account = personal(10_000.0, 0), suggested = 0.1, riskPct = 0.5, overrode = true)
        assertTrue(t.overrode && t.suggestedLots == 0.1 && t.riskPct == 0.5 && !t.paper)
    }

    @Test fun pathSteps() {
        val t = at("2026-12-09T10:00")
        val paper = (1..20).map { closed("h", t - it * 3600L, if (it % 2 == 0) 50.0 else -25.0, paper = true) }
        var path = Coach.path(TradeBook(closed = paper))
        assertTrue(path[0].done); assertFalse(path[1].done); assertEquals("20 от 20 · по правилата 100%", path[0].progress)
        // 2 сделки извън правилата от 20 → 90% (още е изпълнено), 3 → не.
        path = Coach.path(TradeBook(closed = paper.mapIndexed { i, x -> if (i < 3) x.copy(overrode = true) else x }))
        assertFalse(path[0].done)
        // Опитен: 50 истински сделки по правилата на печалба → стъпки 1–3 са изпълнени, без хартия.
        val real = (1..50).map { closed("p", t - it * 3600L, if (it % 2 == 0) 100.0 else -50.0, riskPct = 1.0) }
        path = Coach.path(TradeBook(closed = real))
        assertTrue(path.take(3).all { it.done }); assertEquals(4, path.first { !it.done }.n)
        // Опитен (риск 1%): хартията и малкият риск са по избор — текущата стъпка е „Нормално“.
        val pro = Coach.path(TradeBook(), MyRules.EXPERIENCED)
        assertTrue(pro[0].optional && pro[1].optional && !pro[2].optional)
        assertEquals(3, Coach.current(pro).n); assertFalse(pro[2].goal.contains("след стъпка 2"))
        assertEquals(1, Coach.current(Coach.path(TradeBook())).n)
        // Един сигнал в няколко сметки е едно решение.
        assertEquals(1, Coach.decisions(listOf(closed("a", t, 1.0, "s"), closed("b", t, 1.0, "s"))).size)
    }

    @Test fun eveningReviewAndLessons() {
        val now = at("2026-12-09T21:40")
        assertNull("без сделки днес — без преглед", Coach.evening(TradeBook(closed = listOf(closed("p", now - 2 * 86_400, 50.0))), now, false, emptySet()))
        val stop = closed("p", now - 3600, -50.0, reason = "sl", planR = -1.0)
        val r = Coach.evening(TradeBook(closed = listOf(stop)), now, false, emptySet())!!
        assertEquals("review:day:2026-12-09", r.key); assertEquals("first-stop", r.lesson)
        assertTrue(r.body, r.body.startsWith("Затворени: 1 сделка, печеливши 0, −1R"))
        assertTrue(r.speech, r.speech.contains("минус 1 R"))
        // Вече казан урок — не се повтаря; извън правилата е по-важно от стопа.
        assertNull(Coach.evening(TradeBook(closed = listOf(stop)), now, false, setOf("first-stop"))!!.lesson)
        assertEquals("rules", Coach.evening(TradeBook(closed = listOf(stop.copy(overrode = true))), now, true, emptySet())!!.lesson)
        assertEquals("day-stop", Coach.evening(TradeBook(closed = listOf(stop)), now, true, setOf("first-stop"))!!.lesson)
        // Седмичен преглед в неделя: по стратегии и докъде си по Пътя.
        val sunday = at("2026-12-13T19:00")
        val w = Coach.weekly(TradeBook(closed = listOf(closed("p", sunday - 86_400, 100.0).copy(strategyName = "A"), closed("p", sunday - 2 * 86_400, -50.0).copy(strategyName = "B"))), sunday)!!
        assertEquals("review:week:2026-12-07", w.key)
        assertTrue(w.body, w.body.contains("Най-добре: A (+2R), най-слабо: B (−1R)") && w.body.contains("Пътят: стъпка 1"))
    }

    @Test fun morningLine() {
        val now = at("2026-12-09T08:30")
        val st = Prop.status(personal(10_000.0, now - 86_400), TradeBook(), none, now, MyRules.BEGINNER)
        assertEquals("Днес по правилата (Лична): риск до 50 $ на сделка (0,5%); спри след 2 губещи или при −150 $.", Coach.morning(st).replace('\u00A0', ' '))
    }

    @Test fun percentText() {
        // Рискът 0,25% не бива да излиза „0,3%“; над 1% — един знак.
        assertEquals(listOf("0,25%", "0,5%", "1,5%", "4%", "5,4%", "-0,6%", "—"), listOf(0.25, 0.5, 1.5, 4.0, 5.43, -0.6, null).map { Prop.pct(it) })
    }
}
