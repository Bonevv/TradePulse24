package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Версия 6.3: „шанс сега“ (целта преди стопа по разстоянието) и колко мести новината — без да се гадае посоката. */
class V63Test {
    private val now = java.time.ZonedDateTime.of(2026, 12, 8, 11, 0, 0, 0, MarketTime.SOFIA).toEpochSecond()

    /** XAU/USD покупка: вход 2000, стоп 1990, цел 1 2040 (пипс = 0,1). */
    private fun gold(tp2: Double? = null) = MyTrade(id = "t1", signalId = "a", strategy = "s1-H1", strategyName = "Пробив", pair = "XAUUSD", pairName = "XAU/USD",
        dir = 1, entry = 2000.0, lots = 0.1, stop = 1990.0, tp1 = 2040.0, tp2 = tp2, openedAt = now - 3600, risk = 10.0)

    @Test fun targetBeforeStopByDistance() {
        // При входа: до стопа 10, до целта 40 → 10 ÷ 50 = 2 от 10.
        val r0 = Chance.reach(gold(), 2000.0)!!
        assertEquals(0.2, r0.p, 1e-9); assertEquals("~2 от 10", Chance.tens(r0.p)); assertEquals(0.2, r0.p0!!, 1e-9)
        assertEquals("Целта преди стопа: ~2 от 10 — по разстоянието: до целта 400 п., до стопа 100 п.", Chance.text(r0, "XAUUSD"))
        // Цената се качва с 20: до целта 20, до стопа 30 → 6 от 10; при входа беше 2.
        val r1 = Chance.reach(gold(), 2020.0)!!
        assertEquals(0.6, r1.p, 1e-9)
        assertEquals("Целта преди стопа: ~6 от 10 (при входа ~2 от 10) — по разстоянието: до целта 200 п., до стопа 300 п.", Chance.text(r1, "XAUUSD"))
        // Близо до стопа — пада; отвъд стопа или целта, без стоп или без цел — няма число.
        assertEquals("под 1 от 10", Chance.tens(Chance.reach(gold(), 1990.5)!!.p))
        assertNull(Chance.reach(gold(), 1989.0)); assertNull(Chance.reach(gold(), 2041.0))
        assertNull(Chance.reach(gold().copy(stop = null), 2000.0)); assertNull(Chance.reach(gold().copy(tp1 = null), 2000.0))
        // Продажба — огледално.
        val sell = gold().copy(dir = -1, stop = 2010.0, tp1 = 1970.0)
        assertEquals(0.25, Chance.reach(sell, 2000.0)!!.p, 1e-9)
    }

    @Test fun nextTargetAfterFirstIsTaken() {
        val two = gold(tp2 = 2060.0)
        assertEquals("цел 1", Chance.reach(two, 2010.0)!!.target)
        // След цел 1: стопът на входа, следващата е цел 2; „при входа“ вече не се сравнява.
        val after = MyTrades.partial(two, 0.05, 2040.0, now, "tp1", { null }).copy(stop = 2000.0)
        val r = Chance.reach(after, 2045.0)!!
        assertEquals("цел 2", r.target); assertEquals(45.0 / 60.0, r.p, 1e-9); assertNull(r.p0)
    }

    @Test fun openSignal() {
        val s = Signal("a", "s1-H1", strategyName = "Пробив", pair = "XAUUSD", pairName = "XAU/USD", tf = "H1", tfLabel = "1 час", status = "open",
            signalTime = now - 7200, dir = 1, fillPrice = 2000.0, fillTime = now - 3600, stop = 1995.0, stop0 = 1990.0, tp1 = 2040.0, tp2 = 2060.0,
            parts = listOf(Part(0.5, 2040.0), Part(0.5, 2060.0)))
        val r = Chance.reach(s, 2015.0)!!
        assertEquals("цел 1", r.target); assertEquals(20.0 / 45.0, r.p, 1e-9); assertEquals(0.2, r.p0!!, 1e-9)
        // Стратегията взе цел 1 — следващата е цел 2.
        val later = s.copy(parts = listOf(Part(0.5, 2040.0, 2040.0, now - 600), Part(0.5, 2060.0)), stop = 2000.0)
        assertEquals("цел 2", Chance.reach(later, 2045.0)!!.target)
        assertNull(Chance.reach(s.copy(status = "pending"), 2015.0))
    }

    /** 10 дни свещи M15 за златото: обикновено размах 0,5; около новините — 4, 6, 8, 10 и 12. */
    private val start = now - 10 * 86400L
    private val newsAt = listOf(2, 3, 5, 7, 8).map { start + it * 86400L + 13 * 3600 + 1800 }
    private val sizes = listOf(4.0, 6.0, 8.0, 10.0, 12.0)
    private val bars: List<Bar> = (0 until 10 * 96).map { i ->
        val t = start + i * 900L
        val k = newsAt.indexOfFirst { t == it || t == it + 900 }
        if (k >= 0) bar(t, 2000.0, 2000.0 + sizes[k] / 2, 2000.0 - sizes[k] / 2, 2000.0) else bar(t, 2000.0, 2000.25, 1999.75, 2000.0)
    }
    private val events = newsAt.mapIndexed { i, t -> CalendarEvent("e$i", t, "USD", "News $i", "high") } +
        CalendarEvent("same", newsAt[0], "USD", "Same time", "high") +                     // в същия час — едно измерване
        CalendarEvent("low", newsAt[1] + 3600, "USD", "Low", "low") +                      // не е важна — не се брои
        CalendarEvent("eur", newsAt[2] + 3600, "EUR", "Euro", "high") +                    // друга валута
        CalendarEvent("future", now + 3600, "USD", "Later", "high")                        // още не е излязла

    @Test fun howMuchTheNewsMoves() {
        val m = Chance.newsMove("XAUUSD", "USD", events, bars, now)!!
        assertEquals(5, m.count); assertEquals(8.0, m.typical, 1e-9); assertEquals(12.0, m.most, 1e-9); assertEquals(0.5, m.normal, 1e-9)
        assertEquals(newsAt[0], m.since)
        // EUR не засяга златото.
        assertNull(Chance.newsMove("XAUUSD", "EUR", events, bars, now))
        val line = Chance.moveLine(m, null)!!
        assertEquals("📏 Около важна новина за USD XAU/USD прави обикновено размах 80 п. за 30 мин (най-много 120 п.; без новина ~5 п.) — от 5 новини. Посоката не се знае предварително.", line)
        // Срещу стопа: по-близо от обичайното, между обичайното и най-голямото, по-далеч от най-голямото.
        assertTrue(Chance.moveLine(m, 6.0)!!.endsWith("До стопа ти има 60 п. — обичаен размах срещу теб би го стигнал."))
        assertTrue(Chance.moveLine(m, 10.0)!!.endsWith("До стопа ти има 100 п. — обичаен размах не го стига, най-големият би го стигнал."))
        assertTrue(Chance.moveLine(m, 30.0, "стопа")!!.endsWith("До стопа има 300 п. — повече от най-големия размах досега."))
        // Под 5 измерени новини — „неясно“.
        val few = Chance.newsMove("XAUUSD", "USD", events.take(3), bars, now)!!
        assertEquals(3, few.count)
        assertTrue(Chance.moveLine(few, 6.0)!!.contains("неясно"))
        // Всички инструменти: за златото само USD, за EUR/USD — EUR и USD.
        val all = Chance.newsMoves(events, now) { if (it == "XAUUSD") bars else emptyList() }
        assertEquals(listOf("XAUUSD|USD"), all.map { it.pair + "|" + it.currency })
    }

    @Test fun newsReminderSaysHowFarTheStopIs() {
        val m = Chance.newsMove("XAUUSD", "USD", events, bars, now)!!
        val nfp = CalendarEvent("nfp", now + 1200, "USD", "Non-Farm Employment Change", "high", "150K", "120K", null, "Нови работни места")
        val t = gold()
        val hit = MyNews.before(nfp, listOf(t, t.copy(id = "t2", account = "x"))) { g -> Chance.moveLine(Chance.find(listOf(m), g.pair, nfp.currency), Chance.stopDistance(g.trades, 1996.0)) }
        assertNotNull(hit)
        // Един ред на инструмент, срещу най-близкия стоп (цена 1996, стоп 1990 → 60 п.).
        val lines = hit!!.lines.filter { it.startsWith("📏") }
        assertEquals(1, lines.size); assertTrue(lines.single(), lines.single().endsWith("До стопа ти има 60 п. — обичаен размах срещу теб би го стигнал."))
        // Без стоп — без сравнение.
        assertNull(Chance.stopDistance(listOf(t.copy(stop = null)), 1996.0))
        // Цикълът пази изчисленото (стар запис без него се чете).
        val st = JSON.decodeFromString(CycleState.serializer(), "{\"lastRun\": 5}")
        assertTrue(st.moves.isEmpty())
    }
}
