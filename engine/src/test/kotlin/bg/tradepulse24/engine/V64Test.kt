package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Версия 6.4: лотът по риска се вижда — как е сметнат, при пауза за новина и без текуща цена. */
class V64Test {
    private fun at(dt: String): Long = LocalDateTime.parse(dt).atZone(MarketTime.SOFIA).toEpochSecond()
    private fun q(vararg p: Pair<String, Double>) = p.associate { it.first to Quote(it.second, 0) }
    /** Сумите са с неделим интервал преди знака на валутата — за сравнение с обикновен. */
    private fun plain(s: String?) = s?.replace(' ', ' ')
    private fun personal(size: Double, start: Long, id: String = "p", cur: String = "USD") = Prop.create(id, "Лична", null, size, cur, 0, start, 0.0, "", start)

    /** Лот = риск в пари ÷ (стоп в пипсове × стойност на пипса); закръгля се надолу — тогава и рискът в % е по-малък. */
    @Test fun howTheLotIsComputed() {
        val z = Risk.size("EURUSD", 1.1, 1.0975, 10_000.0, 0.5, "USD") { null }!!
        assertEquals(0.2, z.lots, 1e-9)
        assertEquals("риск 50 $ (0,5% от сметката) · стоп 25 пипса · 1 пипс = 2 $", plain(Risk.explain(z, 10_000.0)))
        val down = Risk.size("EURUSD", 1.1, 1.097, 10_000.0, 0.5, "USD") { null }!!
        assertEquals(0.16, down.lots, 1e-9)
        assertEquals("риск 48 $ (0,48% от сметката) · стоп 30 пипса · 1 пипс = 1,6 $", plain(Risk.explain(down, 10_000.0)))
        // Злато: 1 пипс = 0,1 $ на унция, 100 унции в лот → 10 $ на пипс при 1 лот.
        val gold = Risk.size("XAUUSD", 2650.0, 2640.0, 10_000.0, 0.5, "USD") { null }!!
        assertEquals(0.05, gold.lots, 1e-9)
        assertEquals("риск 50 $ (0,5% от сметката) · стоп 100 пипса · 1 пипс = 0,5 $", plain(Risk.explain(gold, 10_000.0)))
        // Prop: рискът е от размера на сметката, а не от баланса.
        val now = at("2026-12-09T10:00")
        val prop = Prop.create("f", "FTMO", PropFirms.get("ftmo-2step"), 100_000.0, "USD", 1, now - 86_400, 0.0, "", now - 86_400)
        val st = Prop.status(prop, TradeBook(), emptyMap(), now, MyRules.BEGINNER)
        assertEquals(100_000.0, st.base, 1e-9)
        assertTrue(Risk.WHY.contains("Лот = риск в пари ÷ (стоп в пипсове × стойност на 1 пипс при 1 лот)"))
    }

    private val now = at("2026-12-09T11:00")
    private val s = Signal("v", "s1-H1", strategyName = "Пробив", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", status = "open", signalTime = now - 3600,
        dir = 1, fillPrice = 1.1000, fillTime = now - 600, stop = 1.0950, stop0 = 1.0950, tp1 = 1.1100)
    private val quotes = q("EURUSD" to 1.1000)
    private val cpi = CalendarEvent("cpi", now + 600, "USD", "CPI y/y", "high")
    private fun v(st: PropStatus?, many: Boolean = false, news: List<CalendarEvent> = emptyList()) =
        SignalNews.verdict(s, now, Settings(), quotes, news, st, many, TradeBook())!!

    /** Изречението казва лота и го носи отделно — екранът обяснява как е сметнат само когато лотът е казан. */
    @Test fun theSentenceCarriesItsLot() {
        val main = Prop.status(personal(10_000.0, now - 86_400), TradeBook(), quotes, now, MyRules.BEGINNER)
        assertEquals("✅ Купи 0,1 лота сега · стоп 1,095 · цел 1,11", v(main).text)
        assertEquals(0.1, v(main).lots!!, 1e-9)
        assertNull("без сметка — без лот", v(null).lots)
    }

    /** Пауза за новина: изчакай, а лотът след нея е готов в изречението (на екрана; известието и гласът са без него). */
    @Test fun lotAfterTheNews() {
        val main = Prop.status(personal(10_000.0, now - 86_400), TradeBook(), quotes, now, MyRules.BEGINNER)
        val w = v(main, news = listOf(cpi))
        assertEquals("⏳ Изчакай — след 10 мин новина за USD · после 0,1 лота", w.text)
        assertEquals("Изчакай — след 10 мин новина за USD", w.action)
        assertEquals(0.1, w.lots!!, 1e-9)
        assertTrue(w.news)
        assertEquals("⏳ Изчакай — след 10 мин новина за USD · после 0,1 лота (Лична)", v(main, many = true, news = listOf(cpi)).text)
        assertEquals("без сметка — само изчакай", "⏳ Изчакай — след 10 мин новина за USD", v(null, news = listOf(cpi)).text)
    }

    /** „Не“ на пазача е преди „изчакай новината“: след новината пак не може — и лот не се казва. */
    @Test fun noIsBeforeWaitForTheNews() {
        val loss = MyTrade(id = "c", signalId = "x", strategy = "x", strategyName = "X", pair = "EURUSD", pairName = "EUR/USD", dir = 1, entry = 1.1, lots = 0.4,
            stop = 1.095, openedAt = now - 2400, risk = 0.005, status = "closed", closedAt = now - 600, exitReason = "stop", money = -200.0, r = -1.0, account = "p")
        val acc = personal(10_000.0, now - 86_400)
        val stopped = Prop.status(acc, TradeBook(closed = listOf(loss)), quotes, now, MyRules.BEGINNER)
        assertEquals("⛔ Не днес — дневният ти стоп е достигнат", v(stopped, news = listOf(cpi)).text)
        // Сметка 100 $: дори 0,01 лота е над риска — „не“, а не „изчакай“.
        val tiny = Prop.status(personal(100.0, now - 86_400), TradeBook(), quotes, now, MyRules.BEGINNER)
        val t = v(tiny, news = listOf(cpi))
        assertEquals(-1, t.tone)
        assertTrue(t.text, t.text.startsWith("⛔ Дори 0,01 лота рискува"))
        assertNull(t.lots)
    }

    /** Без текуща цена: лотът по входа и стопа на сигнала — за основната сметка. */
    @Test fun lotByTheSignalLevelsWithoutPrice() {
        val gold = Signal("g", "s2-H1", strategyName = "Отскок", pair = "XAUUSD", pairName = "XAU/USD", tf = "H1", status = "pending", signalTime = now - 1800,
            orders = listOf(Order(1, "limit", entry = 2650.0, stop = 2640.0, tp1 = 2670.0)))
        val acc = personal(10_000.0, now - 86_400)
        val main = Prop.status(acc, TradeBook(), emptyMap(), now, MyRules.BEGINNER)
        fun b(st: PropStatus?, sig: Signal = gold, trades: TradeBook = TradeBook()) = plain(SignalNews.byLevels(sig, now, Settings(), emptyMap(), emptyList(), st, trades))
        val text = b(main)!!
        assertTrue(text, text.startsWith("Лот по нивата на сигнала — покупка (вход 2"))
        assertTrue(text, text.contains("): 0,05 лота за Лична · риск 50 $ (0,5% от сметката) · стоп 100 пипса · 1 пипс = 0,5 $. Провери цената при брокера"))
        // Две поръчки в двете посоки — лот за всяка.
        val both = gold.copy(orders = gold.orders + Order(-1, "limit", entry = 2630.0, stop = 2635.0, tp1 = 2620.0))
        val two = b(main, both)!!
        assertTrue(two, two.contains("; продажба (вход 2") && two.contains("): 0,1 лота. Провери"))
        assertNull("без сметка", b(null))
        assertNull("приключил сигнал", b(main, gold.copy(status = "closed")))
        // Вече си вътре в основната сметка — лот за вход не трябва.
        val mine = MyTrades.open(gold, 1, 2650.0, 0.05, 2640.0, 2670.0, null, now - 300, "USD", account = acc)
        assertNull(b(main, trades = TradeBook(open = listOf(mine))))
        // Сметка в евро без курс EUR/USD — честно „не мога“.
        val eur = Prop.status(personal(10_000.0, now - 86_400, "e", "EUR"), TradeBook(), emptyMap(), now, MyRules.BEGINNER)
        assertTrue(b(eur), b(eur)!!.endsWith(": не мога да го сметна — липсва цена за превръщане в EUR."))
        assertTrue(b(eur), !b(eur)!!.contains("Провери цената"))
        // Дневният стоп е ударен — „не“, без лот.
        val loss = MyTrade(id = "c", signalId = "x", strategy = "x", strategyName = "X", pair = "EURUSD", pairName = "EUR/USD", dir = 1, entry = 1.1, lots = 0.4,
            stop = 1.095, openedAt = now - 2400, risk = 0.005, status = "closed", closedAt = now - 600, exitReason = "stop", money = -200.0, r = -1.0, account = "p")
        val book = TradeBook(closed = listOf(loss))
        val stopped = Prop.status(acc, book, emptyMap(), now, MyRules.BEGINNER)
        val no = b(stopped, trades = book)!!
        assertTrue(no, no.contains("): ⛔ ") && !no.contains("лота за") && !no.contains("Провери цената"))
    }
}
