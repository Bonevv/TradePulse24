package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Версия 6: сделките от „Влязох“ се следят и затварят сами в дневника; „колко може да спечели“; напомняния за новина и уикенд. */
class V6Test {
    /** Начало на 15-минутна свещ (кратно на 900). Входът е 5 мин след него — тази свещ не се проверява. */
    private val b = 1_700_001_000L
    private val opened = b + 300
    private val none = { _: String -> null as Double? }

    /** EUR/USD покупка: вход 1,1000, стоп 1,0950 (50 пипса), 0,1 лота → 1 пипс = 1 $; 1R = 50 $. */
    private fun mine(tp1: Double? = 1.1050, tp2: Double? = null, lots: Double = 0.1, follow: Boolean = false, signal: String = "s1") =
        MyTrade(id = "t1", signalId = signal, strategy = "x-H1", strategyName = "X", pair = "EURUSD", pairName = "EUR/USD", dir = 1, entry = 1.1000, lots = lots,
            stop = 1.0950, tp1 = tp1, tp2 = tp2, openedAt = opened, risk = 0.0050, follow = follow)

    private fun bar(i: Int, o: Double, h: Double, l: Double, c: Double = o) = bar(b + i * 900L, o, h, l, c)

    private fun track(t: MyTrade, bars: List<Bar>, s: Signal? = null, quote: Quote? = null, now: Long = b + 10 * 900) = MyTrades.track(t, s, bars, quote, now, none)

    @Test fun stopByCandleLow() {
        // Свещта на входа (дъно 1,0900) е преди входа — не се брои; стопът е ударен в третата.
        val bars = listOf(bar(0, 1.1000, 1.1010, 1.0900), bar(1, 1.1000, 1.1020, 1.0970), bar(2, 1.0990, 1.0995, 1.0949))
        val r = track(mine(), bars)
        val t = r.trade
        assertFalse(t.open); assertTrue(t.auto); assertFalse(t.unclear); assertFalse(t.gap)
        assertEquals("sl", t.exitReason); assertEquals(1.0950, t.exitPrice!!, 1e-9)
        assertEquals(-50.0, t.money!!, 1e-6); assertEquals(-1.0, t.r!!, 1e-9)
        assertEquals(b + 3 * 900, t.closedAt)
        assertEquals("auto:close", r.notes.single().key)
        assertTrue(r.notes.single().body, r.notes.single().body.contains("поправи"))
        // Без удар — остава отворена; последната свещ се проверява пак (може да расте).
        val calm = track(mine(), bars.take(2)).trade
        assertTrue(calm.open); assertEquals(b + 900, calm.checkedTo)
    }

    @Test fun gapAndUnclear() {
        // Отваря под стопа → на цената след прескока.
        val gap = track(mine(), listOf(bar(1, 1.0930, 1.0940, 1.0920))).trade
        assertTrue(gap.gap); assertEquals(1.0930, gap.exitPrice!!, 1e-9); assertEquals(-70.0, gap.money!!, 1e-6)
        // Стоп и цел в една свещ → стоп и „неясно“.
        val both = track(mine(), listOf(bar(1, 1.1000, 1.1060, 1.0940)))
        assertTrue(both.trade.unclear); assertEquals("sl", both.trade.exitReason)
        assertTrue(both.notes.single().body.contains("Неясно"))
        // Цел → затваря на целта, не на върха.
        val win = track(mine(), listOf(bar(1, 1.1000, 1.1070, 1.0990))).trade
        assertEquals("tp1", win.exitReason); assertEquals(1.1050, win.exitPrice!!, 1e-9); assertEquals(50.0, win.money!!, 1e-6)
        // Прескок над целта → на по-добрата цена.
        assertEquals(1.1060, track(mine(), listOf(bar(1, 1.1060, 1.1065, 1.1055))).trade.exitPrice!!, 1e-9)
        // Само текущата цена (без свещи): докосната цел → на нивото.
        val q = track(mine(), emptyList(), quote = Quote(1.1052, b + 1000)).trade
        assertEquals(1.1050, q.exitPrice!!, 1e-9)
        // Стара цена (над 3 ч) или цена отпреди входа — нищо.
        assertTrue(track(mine(), emptyList(), quote = Quote(1.1052, b - 100)).trade.open)
    }

    @Test fun twoTargetsHalfAndBreakeven() {
        val t0 = mine(tp2 = 1.1100)
        // Цел 1: половината на 1,1050, стопът — на входа.
        val r1 = track(t0, listOf(bar(1, 1.1000, 1.1055, 1.1001)))
        val t1 = r1.trade
        assertTrue(t1.open); assertEquals(0.05, t1.lots, 1e-9); assertEquals(0.1, t1.lots0, 1e-9)
        assertEquals(1.1000, t1.stop!!, 1e-9); assertTrue(t1.firstDone)
        t1.fills.single().let { f ->
            assertEquals(0.05, f.lots, 1e-9); assertEquals(1.1050, f.price, 1e-9); assertEquals(b + 2 * 900, f.time); assertEquals("tp1", f.reason)
            assertEquals(25.0, f.money!!, 1e-6); assertEquals(1.0, f.r!!, 1e-9); assertTrue(f.auto)
        }
        assertTrue(r1.notes.single().body, r1.notes.single().body.contains("половината") && r1.notes.single().body.contains("входа"))
        // Останалото — на входа: общо +25 $, +0,5R.
        val t2 = track(t1, listOf(bar(1, 1.1000, 1.1055, 1.1001), bar(2, 1.1010, 1.1020, 1.0995))).trade
        assertFalse(t2.open); assertEquals("be", t2.exitReason); assertFalse(t2.unclear)
        assertEquals(25.0, t2.money!!, 1e-6); assertEquals(0.5, t2.r!!, 1e-9)
        // За баланса по дни: две части.
        val pieces = t2.pieces()
        assertEquals(listOf(25.0, 0.0), pieces.map { Math.round(it.money!! * 1e6) / 1e6 })
        assertEquals(listOf(b + 2 * 900, b + 3 * 900), pieces.map { it.closedAt })
        // Повторната проверка на свещта с цел 1 не вижда „прескок“: тя е отворила на 1,1000 преди стопът да отиде там.
        assertTrue(track(t1, listOf(bar(1, 1.1000, 1.1055, 1.1001))).trade.open)
        // Цел 1 и входът в една свещ: половината и после стоп на входа — „неясно“.
        val same = track(t0, listOf(bar(1, 1.1000, 1.1055, 1.0995))).trade
        assertEquals("be", same.exitReason); assertTrue(same.unclear); assertEquals(25.0, same.money!!, 1e-6)
        // Двете цели в една свещ без връщане: половината на всяка — общо +75 $.
        val run = track(t0, listOf(bar(1, 1.1000, 1.1110, 1.1001))).trade
        assertEquals("tp2", run.exitReason); assertEquals(75.0, run.money!!, 1e-6); assertEquals(1.5, run.r!!, 1e-9)
    }

    @Test fun indivisibleLot() {
        // 0,01 лота не се делят: на цел 1 само стопът отива на входа, цялата позиция — до цел 2.
        val r = track(mine(tp2 = 1.1100, lots = 0.01), listOf(bar(1, 1.1000, 1.1055, 1.1010)))
        val t = r.trade
        assertTrue(t.open); assertEquals(0.01, t.lots, 1e-9); assertTrue(t.fills.isEmpty()); assertTrue(t.firstDone)
        assertEquals(1.1000, t.stop!!, 1e-9)
        assertTrue(r.notes.single().body.contains("не се делят"))
        val done = track(t, listOf(bar(2, 1.1050, 1.1100, 1.1040))).trade
        assertEquals("tp2", done.exitReason); assertEquals(10.0, done.money!!, 1e-6)
        assertNull(MyTrades.split(0.01, 0.5)); assertEquals(0.05, MyTrades.split(0.1, 0.5)!!, 1e-9); assertEquals(0.02, MyTrades.split(0.03, 0.5)!!, 1e-9)
    }

    private fun model(status: String = "open", stop: Double = 1.0950, parts: List<Part> = listOf(Part(0.5, 1.1050), Part(0.5, 1.1100)), exit: Long? = null, reason: String? = null) =
        Signal("s1", "x-H1", "X", "EURUSD", "EUR/USD", "H1", "1 час", status = status, signalTime = b - 7200, dir = 1, fillPrice = 1.1000, fillTime = b - 3600,
            stop = stop, stop0 = 1.0950, tp1 = 1.1050, tp2 = 1.1100, parts = parts, exitTime = exit, reason = reason)

    @Test fun followTheStrategy() {
        val t0 = mine(tp2 = 1.1100, follow = true)
        // Докато стратегията е в сделката, моите нива не затварят (дъното под стопа не е изход — тя още е вътре).
        val still = track(t0, listOf(bar(1, 1.0990, 1.1000, 1.0940)), model())
        assertTrue(still.mirrored); assertTrue(still.trade.open); assertTrue(still.notes.isEmpty())
        assertEquals(b + 900, still.trade.checkedTo)
        // Половината на цел 1 и стопът на входа → едно съобщение.
        val half = track(t0, emptyList(), model(stop = 1.1000, parts = listOf(Part(0.5, 1.1050, 1.1050, b + 900), Part(0.5, 1.1100))))
        val t1 = half.trade
        assertEquals(0.05, t1.lots, 1e-9); assertEquals(1.1000, t1.stop!!, 1e-9); assertEquals(listOf(0), t1.doneParts)
        val n = half.notes.single()
        assertTrue(n.body, n.key == "auto:part:0" && n.body.contains("Премести стопа на 1,1 при брокера"))
        assertEquals(listOf(MyTrades.TODO_PART + "0", MyTrades.TODO_STOP), t1.todo)
        // Стратегията излиза на входа: останалото на нейната цена, общо +25 $.
        val out = track(t1, emptyList(), model(status = "closed", stop = 1.1000, exit = b + 3600, reason = "be",
            parts = listOf(Part(0.5, 1.1050, 1.1050, b + 900), Part(0.5, 1.1100, 1.1000, b + 3600))))
        val t2 = out.trade
        assertFalse(t2.open); assertEquals("be", t2.exitReason); assertEquals(1.1000, t2.exitPrice!!, 1e-9); assertEquals(25.0, t2.money!!, 1e-6)
        assertEquals(b + 3600, t2.closedAt)
        assertTrue(out.notes.single().body.contains("Стратегията излезе"))
        // Пропуснатите междинни състояния (телефонът е бил изключен): частта и изходът наведнъж.
        val late = track(t0, emptyList(), model(status = "closed", stop = 1.1000, exit = b + 3600, reason = "tp2",
            parts = listOf(Part(0.5, 1.1050, 1.1050, b + 900), Part(0.5, 1.1100, 1.1100, b + 2700)))).trade
        assertEquals(2, late.pieces().size); assertEquals(75.0, late.money!!, 1e-6); assertEquals("tp2", late.exitReason)
        // Изход по индикатор → „затвори и при брокера“.
        val sig = track(mine(tp1 = null, follow = true), emptyList(), model(status = "closed", exit = b + 3600, reason = "exit", parts = listOf(Part(1.0, null, 1.1030, b + 3600))))
        assertEquals("signal", sig.trade.exitReason); assertTrue(sig.notes.single().body.contains("Затвори я и при брокера"))
        // Нов стоп на стратегията → и при мен, с напомняне за брокера.
        val moved = track(t0, emptyList(), model(stop = 1.0980))
        assertEquals(1.0980, moved.trade.stop!!, 1e-9); assertTrue(moved.notes.single().body.contains("Премести го и при брокера"))
        // Версия 7: малко плъзгане (под 0,25 от риска) не се казва — стопът при брокера и в дневника остава, моделът се помни.
        val tiny = track(t0, emptyList(), model(stop = 1.0955))
        assertTrue(tiny.notes.isEmpty()); assertEquals(t0.stop!!, tiny.trade.stop!!, 1e-9); assertEquals(1.0955, tiny.trade.modelStop!!, 1e-9)
    }

    @Test fun followEdgeCases() {
        // Стратегията беше излязла преди моя вход — не я следвам, а моите нива; check напомня за изхода.
        val before = model(status = "closed", exit = b - 600, reason = "sl", parts = listOf(Part(0.5, 1.1050, 1.0950, b - 600), Part(0.5, 1.1100, 1.0950, b - 600)))
        val r = track(mine(follow = true), emptyList(), before)
        assertFalse(r.mirrored); assertTrue(r.trade.open)
        val (book, alerts) = MyTrades.check(TradeBook(open = listOf(mine(follow = true))), emptyMap(), listOf(before), b + 2000, false, auto = true)
        assertTrue(book.open.single().open); assertEquals("exit", alerts.single().key.substringAfterLast(':'))
        // Част, затворена преди входа, не се взема пак (open() я отбелязва).
        val pre = model(stop = 1.1000, parts = listOf(Part(0.5, 1.1050, 1.1050, b - 900), Part(0.5, 1.1100)))
        val t = MyTrades.open(pre, 1, 1.1000, 0.1, 1.1000, 1.1050, 1.1100, opened, "USD", follow = true)
        assertEquals(listOf(0), t.doneParts)
        assertEquals(0.1, track(t, emptyList(), pre).trade.lots, 1e-9)
        // Чакаща поръчка (стратегията още не е влязла): моите нива.
        assertFalse(track(mine(follow = true), listOf(bar(1, 1.1000, 1.1010, 1.0940)), model(status = "pending").copy(fillTime = null)).mirrored)
        // Нивата като на сигнала → „Следвай стратегията“ по подразбиране.
        assertTrue(MyTrades.sameAsSignal(model(), 1, 1.0950, 1.1050, 1.1100))
        assertFalse(MyTrades.sameAsSignal(model(), 1, 1.0940, 1.1050, 1.1100))
    }

    @Test fun timeExitReminder() {
        val now = LocalDateTime.parse("2026-12-09T21:50").atZone(MarketTime.SOFIA).toEpochSecond()
        val s = model().copy(exitRules = listOf("Затваряне до 22:00 Europe/Sofia."), fillTime = now - 3600)
        val t = mine(follow = true).copy(openedAt = now - 3000)
        val n = MyTrades.track(t, s, emptyList(), null, now, none).notes.single()
        assertTrue(n.title, n.title.contains("след 10 мин")); assertTrue(n.body.contains("22:00"))
    }

    @Test fun reopenFixAndManualPartial() {
        val closed = track(mine(), listOf(bar(1, 1.0990, 1.0995, 1.0940))).trade
        var book = TradeBook(closed = listOf(closed))
        // Брокерът не я е затворил → връщам я; автоматичното затваряне спира до смяна на нивата.
        book = MyTrades.reopen(book, "t1")
        val back = book.open.single()
        assertTrue(back.held && back.open && !back.follow); assertNull(back.money)
        val (held, alerts) = MyTrades.check(book, mapOf("EURUSD" to Quote(1.0940, b + 2000)), emptyList(), b + 2000, false, auto = true) { listOf(bar(2, 1.0945, 1.0950, 1.0930)) }
        assertTrue(held.open.single().open); assertEquals("sl", alerts.single().key.substringAfterLast(':'))
        val edited = MyTrades.edit(held.open.single(), 1.0900, 1.1050, null, 0.1, follow = false, now = b + 2000)
        assertFalse(edited.held); assertFalse("sl" in edited.alerts)
        // Новите нива важат от следващата свещ (b + 2700): свещта от b + 1800 с дъно 1,0899 не се брои, следващата — да.
        assertEquals(b + 2699, edited.checkedTo)
        assertTrue(track(edited, listOf(bar(2, 1.0950, 1.0960, 1.0899))).trade.open)
        assertEquals(1.0900, track(edited, listOf(bar(2, 1.0950, 1.0960, 1.0899), bar(3, 1.0950, 1.0960, 1.0899))).trade.exitPrice!!, 1e-9)
        // … а ако следващата отвори под новия стоп — прескок.
        assertTrue(track(edited, listOf(bar(3, 1.0890, 1.0960, 1.0880))).trade.let { it.gap && it.exitPrice == 1.0890 })
        // Поправка на изхода: при брокера 1,0948 → −52 $.
        val fixed = MyTrades.fix(TradeBook(closed = listOf(closed)), "t1", 1.0948, "sl", none).closed.single()
        assertEquals(-52.0, fixed.money!!, 1e-6); assertFalse(fixed.auto)
        // Ръчно: 0,04 лота на 1,1020, после останалите на 1,1040 → +8 + 24 = +32 $, R 0,64.
        var m = MyTrades.closeLots(TradeBook(open = listOf(mine())), "t1", 0.04, 1.1020, b + 1000, "manual", none)
        assertEquals(0.06, m.open.single().lots, 1e-9)
        m = MyTrades.closeLots(m, "t1", 0.06, 1.1040, b + 2000, "manual", none)
        val c = m.closed.single()
        assertEquals(32.0, c.money!!, 1e-6); assertEquals(0.64, c.r!!, 1e-9); assertEquals(0.1, c.lots0, 1e-9)
        // „Следвай стратегията“ отново: нивата идват от нея, върнатата сделка пак се следи.
        assertTrue(MyTrades.edit(back, back.stop, back.tp1, back.tp2, 0.1, follow = true, now = b).let { it.follow && !it.held })
    }

    @Test fun autoCheckClosesAndGroups() {
        // Един сигнал в две сметки — затварят се и двете, съобщението е едно „· 2 сметки“.
        val a = mine().copy(id = "a", account = "x")
        val c = mine().copy(id = "c", account = "y")
        val (book, alerts) = MyTrades.check(TradeBook(open = listOf(a, c)), emptyMap(), emptyList(), b + 3000, true, auto = true) { listOf(bar(1, 1.0990, 1.0995, 1.0940)) }
        assertTrue(book.open.isEmpty()); assertEquals(listOf("a", "c"), book.closed.map { it.id })
        assertTrue(alerts.single().title, alerts.single().title.endsWith("· 2 сметки"))
        // Без автоматично следене — само напомняне, сделката остава.
        val (kept, _) = MyTrades.check(TradeBook(open = listOf(a)), mapOf("EURUSD" to Quote(1.0940, b + 2000)), emptyList(), b + 2000, true) { listOf(bar(1, 1.0990, 1.0995, 1.0940)) }
        assertTrue(kept.open.single().open)
    }

    @Test fun partialCountsInBalanceOnItsDay() {
        val acc = Prop.create("p", "Лична", null, 10_000.0, "USD", 0, b - 86_400, 0.0, "", b - 86_400)
        val t = mine(tp2 = 1.1100).copy(account = "p")
        val half = track(t, listOf(bar(1, 1.1000, 1.1055, 1.0990))).trade
        assertEquals(10_025.0, Prop.balance(acc, TradeBook(open = listOf(half)), b + 3000), 1e-6)
    }

    @Test fun reminders() {
        val friday = LocalDateTime.parse("2026-12-11T14:00").atZone(MarketTime.NEW_YORK).toEpochSecond()
        val news = CalendarEvent("nfp", friday + 600, "USD", "Non-Farm Payrolls", "high", titleBg = "Заети в неселскостопанския сектор")
        val personal = Prop.create("p", "Лична", null, 10_000.0, "USD", 0, 0, 0.0, "", 0)
        val five = Prop.create("f", "The5ers", PropFirms.get("the5ers-hs-new"), 100_000.0, "USD", 1, 0, 0.0, "", 0)
        val ftmoFunded = Prop.create("m", "FTMO", PropFirms.get("ftmo-2step"), 100_000.0, "USD", 0, 0, 0.0, "", 0)
        assertTrue(Prop.newsCovered(five)); assertFalse(Prop.newsCovered(personal))
        assertTrue(Prop.weekendCovered(ftmoFunded)); assertFalse(Prop.weekendCovered(five))
        val book = TradeBook(open = listOf(mine().copy(id = "1", account = "p"), mine().copy(id = "2", account = "f"), mine().copy(id = "3", account = "m"),
            mine().copy(id = "4", paper = true)))
        val out = MyTrades.reminders(book, listOf(personal, five, ftmoFunded), listOf(news), friday, false)
        // Новина: само личната — The5ers и финансираната FTMO я напомнят по правилата си; хартията — не.
        val n = out.single { it.key == "trades:news:nfp" }
        assertTrue(n.title, n.title.contains("след 10 мин")); assertTrue(n.body.contains("EUR/USD"))
        val w = out.single { it.key.startsWith("trades:weekend:") }
        assertTrue(w.title, w.title.contains("2 отворени")) // личната и The5ers; FTMO финансирана и хартията — не
        // Вторник, без новина до 20 мин — нищо.
        assertTrue(MyTrades.reminders(book, listOf(personal, five, ftmoFunded), listOf(news), friday - 3 * 86_400, false).isEmpty())
        assertTrue(MyTrades.reminders(TradeBook(open = listOf(mine().copy(paper = true))), emptyList(), listOf(news), friday, false).isEmpty())
    }

    @Test fun payoffStats() {
        // w 40%, средно 0,2R, PF 1,5 → средна загуба на сделка 0,4R, печалба 0,6R; печеливша 1,5R, губеща 0,667R.
        val s = Payoff.stats(PairEval("EURUSD", trades = 100, avgR = 0.2, winRate = 40.0, profitFactor = 1.5))!!
        assertEquals(0.4, s.win, 1e-12); assertEquals(1.5, s.avgWin, 1e-9); assertEquals(0.4 / 0.6, s.avgLoss, 1e-9)
        assertEquals(0.2, s.win * s.avgWin - (1 - s.win) * s.avgLoss, 1e-9) // връща средното
        assertNull(Payoff.stats(PairEval("EURUSD", avgR = 0.0, winRate = 40.0, profitFactor = 1.0)))
        assertNull(Payoff.stats(PairEval("EURUSD", avgR = 0.2, winRate = 40.0)))
        assertNull(Payoff.stats(PairEval("EURUSD", avgR = 0.2, winRate = 0.0, profitFactor = 1.5)))
        // Одобрените комбинации: губещите средно до ~1,1R (стопът + разходите), печелившите — положителни; почти всички имат оценка.
        val c = Catalog.load()
        val all = c.approved.mapNotNull { k -> c.evalOf(k)?.let { k to Payoff.stats(it) } }
        assertTrue(all.count { it.second != null } >= all.size - 2)
        for ((k, st) in all) st?.let { assertTrue("$k $it", it.avgLoss in 0.05..1.3 && it.avgWin > 0) }
    }

    @Test fun payoffLine() {
        val z = Sizing(0.1, 10_000.0, 50.0, 50.0, 50.0, 10.0, "USD", false)
        val e = PairEval("EURUSD", trades = 100, avgR = 0.2, winRate = 40.0, profitFactor = 1.5)
        val ch = Odds.Chance(0.8, 0.7, 0.1)
        assertEquals(Payoff.Line("При стоп −50 $ · при цел +100 $ (2R) · печелят ~4 от 10 · средно +5 $ на сделка",
            Payoff.line("EURUSD", 1, 1.1000, 1.0950, 1.1100, null, 0.5, z, e, ch)!!.detail, 1), Payoff.line("EURUSD", 1, 1.1000, 1.0950, 1.1100, null, 0.5, z, e, ch))
        assertTrue(Payoff.line("EURUSD", 1, 1.1000, 1.0950, 1.1050, 1.1100, 0.5, z, e, ch)!!.text.contains("при двете цели +75 $ (1,5R)"))
        assertTrue(Payoff.line("EURUSD", 1, 1.1000, 1.0950, null, null, 0.5, z, e, ch)!!.text.contains("без фиксирана цел, печелившите средно +75 $"))
        // Без сметка — в R; продажба; без оценка — тон 0.
        val r = Payoff.line("EURUSD", -1, 1.1000, 1.1050, 1.0900, null, 0.5, null, null, null)!!
        assertEquals("При стоп −1R · при цел +2R", r.text); assertEquals(0, r.tone)
        assertEquals(-1, Payoff.line("EURUSD", 1, 1.1000, 1.0950, 1.1100, null, 0.5, z, e, Odds.Chance(0.4, 0.45, -0.02))!!.tone)
        // Средно под 0,02R — „около 0“, без тон (не „+0 $“).
        Payoff.line("EURUSD", 1, 1.1000, 1.0950, 1.1100, null, 0.5, z, e, Odds.Chance(0.5, 0.5, 0.004))!!.let { assertTrue(it.text.endsWith("средно около 0 на сделка")); assertEquals(0, it.tone) }
        assertTrue(Payoff.line("EURUSD", 1, 1.1000, 1.0950, 1.1100, null, 0.5, z, e, ch)!!.detail.contains("губещите −33\u00A0$ (−0,67R)"))
        assertNull(Payoff.line("EURUSD", 1, 1.1000, null, 1.1100, null, 0.5, z, e, ch))
        assertTrue(Payoff.line("EURUSD", 1, 1.1000, 1.0950, 1.1100, null, 0.5, z, e, ch)!!.detail.contains("често излизат преди стопа"))
        assertEquals("+4,4 $", Payoff.cash(4.37, "USD")); assertEquals("−12 €", Payoff.cash(-12.4, "EUR"))
        assertEquals(0.25, Payoff.half(model(parts = listOf(Part(1.0), Part(3.0)))), 1e-12)
        assertEquals(0.5, Payoff.half(model(parts = emptyList())), 1e-12)
    }

    @Test fun payoffOnMyTrade() {
        val st = Payoff.stats(PairEval("EURUSD", trades = 100, avgR = 0.2, winRate = 40.0, profitFactor = 1.5))
        assertEquals("При стоп −50\u00A0$ · при двете цели +75\u00A0$", Payoff.trade(mine(tp2 = 1.1100), 0.5, st, none))
        // След цел 1: взетите +25 $ са в сбора; стопът е на входа.
        val half = track(mine(tp2 = 1.1100), listOf(bar(1, 1.1000, 1.1055, 1.1001))).trade
        assertEquals("При стоп +25\u00A0$ · при цел 2 +75\u00A0$", Payoff.trade(half, 0.5, st, none))
        // R за цялата позиция: половината на +1R и половината на входа — +0,5R.
        assertEquals(0.5, MyTrades.totalR(half, 1.1000)!!, 1e-9)
        assertEquals(1.5, MyTrades.totalR(half, 1.1100)!!, 1e-9)
        assertEquals("При стоп −50\u00A0$ · без фиксирана цел · печелившите при стратегията средно +75\u00A0$", Payoff.trade(mine(tp1 = null), 0.5, st, none))
        assertEquals("При стоп −5\u00A0$ · при двете цели +10\u00A0$", Payoff.trade(mine(tp2 = 1.1100, lots = 0.01), 0.5, st, none))
        assertEquals(50.0, Payoff.perR("EURUSD", 1.1000, 1.0950, 0.1, "USD", quote = none)!!, 1e-6)
        assertEquals(50.0 / 1.1, Payoff.perR("EURUSD", 1.1000, 1.0950, 0.1, "EUR", quote = none)!!, 1e-6) // курсът е самият инструмент
        assertNull(Payoff.perR("EURUSD", 1.1000, 1.0950, 0.1, "GBP", quote = none)) // няма курс GBP/USD
        // Лот на ръка: perR вместо Sizing — същият ред.
        val e = PairEval("EURUSD", trades = 100, avgR = 0.2, winRate = 40.0, profitFactor = 1.5)
        assertEquals(Payoff.line("EURUSD", 1, 1.1000, 1.0950, 1.1100, null, 0.5, Sizing(0.1, 10_000.0, 50.0, 50.0, 50.0, 10.0, "USD", false), e, null),
            Payoff.line("EURUSD", 1, 1.1000, 1.0950, 1.1100, null, 0.5, 50.0, "USD", e, null))
    }

    @Test fun verdictCarriesPlan() {
        val s = model().copy(parts = emptyList())
        val a = Entry.advice(s, 1.1002, b)!!
        assertEquals(Entry.Kind.ENTER, a.kind)
        val v = Entry.verdict(s, a, null, null)
        assertEquals(Entry.Plan(1, 1.1002, 1.0950, 1.1050, 1.1100, null), v.plan)
        // „Късно“ — без план.
        assertNull(Entry.verdict(s, Entry.advice(s, 1.1040, b)!!, null, null).plan)
        assertNotNull(v.plan)
    }
}
