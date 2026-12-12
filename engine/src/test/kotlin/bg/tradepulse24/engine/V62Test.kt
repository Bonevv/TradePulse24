package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Версия 6.2: „＋ Добави сделка“ — сделка без сигнал се следи като останалите: сметка, лимити, стоп и цели, известия, история. */
class V62Test {
    /** Вторник 08.12.2026, 11:00 по София — началото на 15-минутна свещ. */
    private val now = java.time.ZonedDateTime.of(2026, 12, 8, 11, 0, 0, 0, MarketTime.SOFIA).toEpochSecond()
    private val none = { _: String -> null as Double? }
    private val personal = Prop.create("p", "Лична", null, 10_000.0, "USD", 0, 0, 0.0, "", 0)
    private val second = Prop.create("q", "Втора", null, 5_000.0, "USD", 0, 0, 0.0, "", 0)

    /** XAU/USD покупка: вход 2000, стоп 1990 (10 $ на унция), цел 2020; 0,1 лота = 10 унции → 1R = 100 $. */
    private fun gold(openedAt: Long = now, account: PropAccount? = personal, group: String = MyTrades.manualGroup("XAUUSD", now), stop: Double? = 1990.0, recorded: Long = now) =
        MyTrades.manual(group, "XAUUSD", 1, 2000.0, 0.1, stop, 2020.0, null, openedAt, recorded, "USD", "пробив", account)

    @Test fun manualTradeRecord() {
        val t = gold()
        assertTrue(t.noSignal); assertTrue(t.open)
        assertEquals("XAU/USD", t.pairName); assertEquals(MyTrades.NO_SIGNAL_NAME, t.strategyName)
        assertEquals(10.0, t.risk!!, 1e-9); assertFalse(t.follow); assertNull(t.modelStop)
        assertEquals("p", t.account); assertEquals("Лична", t.accountName); assertEquals("пробив", t.note)
        // Нивата се проверяват от следващата свещ след записа.
        assertEquals(now + 899, t.checkedTo)
        // Час в бъдещето не може — става часът на записа; без стоп — без риск.
        assertEquals(now, gold(openedAt = now + 3600).openedAt)
        assertNull(gold(stop = null).risk)
        // Сделка по сигнал не е „без сигнал“.
        assertFalse(gold().copy(strategy = "s1-H1").noSignal)
    }

    @Test fun trackedByMyLevelsFromTheRecordOn() {
        // Влязъл съм преди 3 часа, записвам сега. Свещите отпреди записа (и тази на записа) не се проверяват — сделката е отворена сега.
        val t = gold(openedAt = now - 3 * 3600)
        val before = listOf(bar(now - 2 * 3600, 2000.0, 2001.0, 1985.0, 1999.0), bar(now, 2000.0, 2001.0, 1985.0, 1999.0))
        assertTrue(MyTrades.track(t, null, before, null, now + 600, none).trade.open)
        // Целта в следващата свещ → затворена на целта, +2R.
        val bars = before + bar(now + 900, 2005.0, 2021.0, 2004.0, 2019.0)
        val (book, out) = MyTrades.check(TradeBook(open = listOf(t)), emptyMap(), emptyList(), now + 1800, true, auto = true) { bars }
        val done = book.closed.single()
        assertEquals("tp1", done.exitReason); assertEquals(2020.0, done.exitPrice!!, 1e-9); assertEquals(2.0, done.r!!, 1e-9); assertEquals(200.0, done.money!!, 1e-6)
        val a = out.single()
        assertTrue(a.title, a.title.startsWith("💼 Твоята сделка · XAU/USD затворена · цел 1"))
        assertEquals(listOf(t.id), a.about); assertTrue(a.speech, a.speech.startsWith("Твоята покупка по XAU/USD е затворена"))
        // Без стратегия няма напомняния за нейния изход или стоп.
        assertTrue(out.none { it.key.endsWith(":exit") || it.key.contains(":stop:") })
    }

    @Test fun oneTradeInTwoAccountsIsOneDecision() {
        val group = MyTrades.manualGroup("XAUUSD", now)
        val a = gold(group = group)
        val b = gold(group = group, account = second)
        assertFalse(a.id == b.id)
        val book = TradeBook(open = listOf(a, b))
        assertEquals(1, Coach.decisions(book.open).size)
        // Едно известие за двете сметки.
        val bars = listOf(bar(now + 900, 1995.0, 1996.0, 1989.0, 1990.0))
        val (after, out) = MyTrades.check(book, emptyMap(), emptyList(), now + 1800, false, auto = true, many = true) { bars }
        assertEquals(2, after.closed.size)
        val n = out.single()
        assertTrue(n.title, n.title.endsWith("· 2 сметки")); assertEquals(setOf(a.id, b.id), n.about.toSet())
        // Две загуби в един ден от едно решение — една загуба за „Моите правила“.
        val st = Prop.status(personal, after, emptyMap(), now + 1800, MyRules())
        assertEquals(-100.0, st.today, 1e-6); assertEquals(1, st.lossesToday)
        // Отделна сделка без сигнал (друг запис) е отделно решение.
        assertEquals(2, Coach.decisions(listOf(a, gold(group = MyTrades.manualGroup("XAUUSD", now + 60)))).size)
    }

    @Test fun countsInTheAccountAndItsLimits() {
        val t = gold()
        val st = Prop.status(personal, TradeBook(open = listOf(t)), mapOf("XAUUSD" to Quote(2005.0, now)), now, MyRules())
        // Отвореният риск (до стопа) и плаващата печалба са в сметката.
        assertEquals(100.0, st.openRisk, 1e-6)
        assertEquals(10_050.0, st.equity!!, 1e-6)
        // Хартиената сделка е отделно.
        val paper = Prop.create("h", "Хартия", null, 10_000.0, "USD", 0, 0, 0.0, "", 0, paper = true)
        assertTrue(gold(account = paper).paper)
    }

    @Test fun firstStopGivesTheRisk() {
        val t = gold(stop = null)
        assertNull(t.risk)
        val withStop = MyTrades.edit(t, 1995.0, 2020.0, null, 0.1, false, now + 300)
        assertEquals(5.0, withStop.risk!!, 1e-9)
        // По-късна промяна на стопа не мени риска (R е спрямо първия стоп).
        assertEquals(5.0, MyTrades.edit(withStop, 2001.0, 2020.0, null, 0.1, false, now + 600).risk!!, 1e-9)
        // Стоп от грешната страна не дава риск.
        assertNull(MyTrades.edit(t, 2005.0, 2020.0, null, 0.1, false, now + 300).risk)
    }

    @Test fun signalNewsKnowsTheTradeHasNoSignal() {
        val sig = Signal("g", "s1-H1", strategyName = "Пробив", pair = "XAUUSD", pairName = "XAU/USD", tf = "H1", tfLabel = "1 час", status = "open",
            signalTime = now - 7200, dir = 1, fillPrice = 2000.0, fillTime = now - 3600, stop = 1990.0, stop0 = 1990.0, tp1 = 2020.0)
        val book = TradeBook(open = listOf(gold()))
        // Версия 7: преместен стоп на сигнал без моя сделка — тихо; изходът — в историята, с „без сигнал“.
        assertTrue(SignalNews.build(listOf(sig), listOf(sig.copy(stop = 2000.0)), now, Settings(speakStops = true), emptyMap(), trades = book) { false }.isEmpty())
        val closed = SignalNews.build(listOf(sig), listOf(sig.copy(status = "closed", reason = "sl", r = -1.0, exitTime = now - 60)), now, Settings(), emptyMap(), trades = book) { false }.single().first
        assertTrue(closed.body, closed.body.contains("(твоята покупка XAU/USD е без сигнал)"))
        val sell = sig.copy(id = "h", status = "pending", dir = null, fillPrice = null, fillTime = null, orders = listOf(Order(-1, entry = 1995.0, stop = 2005.0, tp1 = 1980.0)))
        val against = SignalNews.build(emptyList(), listOf(sell), now, Settings(), emptyMap(), trades = book) { false }.single().first
        assertTrue(against.body, against.body.contains("Имаш покупка XAU/USD (без сигнал) — този сигнал е срещу нея"))
    }

    @Test fun entryTime() {
        assertEquals(now, MarketTime.at(now, 0, "11:00"))
        assertEquals(now - 1800, MarketTime.at(now, 0, "10.30"))
        assertEquals(now - 1800, MarketTime.at(now, 0, "1030"))
        assertEquals(now - 86_400 - 6900, MarketTime.at(now, 1, "9:05"))
        assertNull(MarketTime.at(now, 0, "25:00")); assertNull(MarketTime.at(now, 0, "10:75")); assertNull(MarketTime.at(now, 0, "сега"))
        assertEquals("днес", MarketTime.dayAgo(now, 0)); assertEquals("вчера", MarketTime.dayAgo(now, 1)); assertEquals("пт 04.12", MarketTime.dayAgo(now, 4))
        assertEquals("11:00", MarketTime.hm(now))
    }
}
