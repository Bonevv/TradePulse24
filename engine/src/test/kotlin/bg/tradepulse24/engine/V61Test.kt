package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Версия 6.1: от известието се вижда дали засяга моя сделка (💼) или е само сигнал (📡); без двойни известия. */
class V61Test {
    private val now = java.time.ZonedDateTime.of(2026, 12, 8, 11, 0, 0, 0, MarketTime.SOFIA).toEpochSecond()
    private val none = { _: String -> null as Double? }

    /** Сигналът „a“: EUR/USD покупка, отворена. */
    private val open = Signal("a", "s1-H1", strategyName = "Пробив", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", tfLabel = "1 час", status = "open",
        signalTime = now - 7200, dir = 1, fillPrice = 1.1000, fillTime = now - 3600, stop = 1.0950, stop0 = 1.0950, tp1 = 1.1050)

    private fun trade(id: String = "t1", signal: String = "a", dir: Int = 1, pair: String = "EURUSD", name: String = "EUR/USD", strategy: String = "Пробив",
                      account: String? = null, accountName: String = "", paper: Boolean = false, follow: Boolean = false) =
        MyTrade(id = id, signalId = signal, strategy = "s1-H1", strategyName = strategy, pair = pair, pairName = name, dir = dir, entry = 1.1000, lots = 0.1,
            stop = 1.0950, tp1 = 1.1050, openedAt = now - 3000, risk = 0.0050, account = account, accountName = accountName, paper = paper, follow = follow)

    /** Гласът за преместен стоп е включен — да се види и изговореното. */
    private fun build(prev: Signal, cur: Signal, book: TradeBook) = SignalNews.build(listOf(prev), listOf(cur), now, Settings(speakStops = true), emptyMap(), trades = book) { false }

    @Test fun stopAndExitOfMySignalComeOnlyAsMyTrade() {
        val moved = open.copy(stop = 1.1000)
        val closed = open.copy(status = "closed", reason = "tp1", r = 1.0, exitTime = now - 60)
        val book = TradeBook(open = listOf(trade()))
        // Сигналът, по който съм влязъл: общото „Нов стоп“ не идва — казва го „💼 Твоята сделка“.
        assertTrue(build(open, moved, book).isEmpty())
        assertTrue(build(open, closed, book).isEmpty())
        // Версия 7: без моя сделка преместеният стоп не се казва изобщо (не правиш нищо), а изходът е само в историята.
        assertTrue(build(open, moved, TradeBook()).isEmpty())
        val (a, keys) = build(open, closed, TradeBook()).single()
        assertTrue(a.title, a.title.startsWith("📡 Изход"))
        assertTrue(a.body, a.body.contains("Нямаш сделка по него — не правиш нищо"))
        assertFalse(a.notify); assertFalse(a.speak)
        assertTrue(a.about.isEmpty()); assertFalse(a.mine); assertEquals(listOf("sig:a:closed"), keys)
        // Сделка на същия инструмент, но по друг сигнал — не се засяга.
        val other = build(open, closed, TradeBook(open = listOf(trade(signal = "z", strategy = "EMA")))).single().first
        assertTrue(other.body, other.body.contains("(твоята покупка EUR/USD е по друг сигнал)"))
        assertTrue(other.title.startsWith("📡"))
    }

    @Test fun newSignalAgainstMyOpenTrade() {
        val sell = Signal("b", "s2-H1", strategyName = "Връщане", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", tfLabel = "1 час", status = "pending",
            signalTime = now - 300, orders = listOf(Order(-1, entry = 1.0990, stop = 1.1010, tp1 = 1.0950)))
        val book = TradeBook(open = listOf(trade(id = "t9", signal = "z", strategy = "EMA")))
        val quotes = mapOf("EURUSD" to Quote(1.1000, now), "XAUUSD" to Quote(2000.0, now))
        val (a, _) = SignalNews.build(emptyList(), listOf(sell), now, Settings(), quotes, trades = book) { false }.single()
        assertTrue(a.title, a.title.startsWith("💼 EUR/USD · ПРОДАЙ"))
        assertTrue(a.body, a.body.startsWith("⚠ Имаш сделка в обратната посока — не отваряй и двете"))
        assertTrue(a.body, a.body.contains("Имаш покупка EUR/USD (EMA) — този сигнал е срещу нея"))
        assertEquals(listOf("t9"), a.about); assertTrue(a.mine)
        // В същата посока — за риска; на друг инструмент — нищо.
        val buy = sell.copy(orders = listOf(Order(1, entry = 1.1010, stop = 1.0990, tp1 = 1.1050)))
        val same = SignalNews.build(emptyList(), listOf(buy), now, Settings(), quotes, trades = book) { false }.single().first
        assertTrue(same.body, same.body.contains("Вече имаш покупка EUR/USD (EMA) — втора сделка удвоява риска"))
        val gold = SignalNews.build(emptyList(), listOf(sell.copy(pair = "XAUUSD", pairName = "XAU/USD", orders = listOf(Order(-1, entry = 1995.0, stop = 2005.0, tp1 = 1980.0)))),
            now, Settings(), quotes, trades = book) { false }.single().first
        assertTrue(gold.title, gold.title.startsWith("📡")); assertTrue(gold.about.isEmpty())
        // Вход по сигнала, по който вече съм влязъл (на чакащата поръчка) — казва го известието за сделката, общото не идва.
        val pending = open.copy(status = "pending", fillPrice = null, fillTime = null, orders = listOf(Order(1, entry = 1.1000, stop = 1.0950, tp1 = 1.1050)))
        assertTrue(build(pending, open, TradeBook(open = listOf(trade()))).isEmpty())
    }

    @Test fun myTradeAlertsSayItIsMine() {
        // „Моите нива“: стратегията премести стопа — твоят остава.
        val s = open.copy(stop = 1.1000)
        val t = trade().copy(modelStop = 1.0950)
        val (_, out) = MyTrades.check(TradeBook(open = listOf(t)), emptyMap(), listOf(s), now, true)
        val a = out.single()
        assertTrue(a.title, a.title.startsWith("💼 Твоята сделка · нов стоп"))
        assertTrue(a.body, a.body.contains("твоят стоп остава 1,095")); assertTrue(a.body.contains("премести и ти стопа на входа"))
        assertTrue(a.key, a.key.endsWith(":stop:be"))
        assertTrue(a.speech, a.speech.startsWith("Твоята сделка: стратегията премести стопа"))
        assertEquals(listOf("t1"), a.about)
        // „Следвай стратегията“ без автоматичното следене — местиш го ти при брокера, а в дневника вече е преместен (версия 7.1).
        val (fb, fo) = MyTrades.check(TradeBook(open = listOf(t.copy(follow = true))), emptyMap(), listOf(s), now, true)
        val f = fo.single()
        assertTrue(f.body, f.body.contains("Премести го при брокера (твоят беше 1,095) — тук вече е преместен"))
        assertEquals(1.1000, fb.open.single().stop!!, 1e-9)
        assertTrue(MyTrades.TODO_STOP in fb.open.single().todo)
        // Няколко сметки: за коя е; една и съща в две сметки — едно известие с двете.
        val one = MyTrades.check(TradeBook(open = listOf(t.copy(account = "p", accountName = "Лична"))), emptyMap(), listOf(s), now, true, many = true).second.single()
        assertTrue(one.body, one.body.startsWith("Лична: "))
        val two = MyTrades.check(TradeBook(open = listOf(t.copy(account = "p", accountName = "Лична"), t.copy(id = "t2", account = "f", accountName = "FTMO"))),
            emptyMap(), listOf(s), now, true, many = true).second.single()
        assertTrue(two.title, two.title.endsWith("· 2 сметки")); assertEquals(listOf("t1", "t2"), two.about); assertFalse(two.body.startsWith("Лична"))
        // Хартия.
        val p = MyTrades.check(TradeBook(open = listOf(t.copy(paper = true))), emptyMap(), listOf(s), now, true).second.single()
        assertTrue(p.title, p.title.startsWith("💼 Сделка на хартия")); assertTrue(p.speech, p.speech.startsWith("Твоята сделка на хартия:"))
        // Автоматично следене: затворена в дневника — също 💼 и с гласа „Твоята …“.
        val closed = MyTrades.check(TradeBook(open = listOf(trade())), mapOf("EURUSD" to Quote(1.0940, now - 60)), listOf(open), now, true, auto = true).second
        assertTrue(closed.isNotEmpty()); assertTrue(closed.all { it.title.startsWith("💼 Твоята сделка") && it.speech.startsWith("Твоята") })
    }

    private val nfp = CalendarEvent("nfp", now + 1200, "USD", "Non-Farm Employment Change", "high", "150K", "120K", null, "Нови работни места")

    @Test fun newsSaysForOrAgainstMyTrade() {
        val buyEur = trade()                                                                         // по-добри данни за USD → EUR/USD ↓ — срещу
        val sellEur = trade(id = "t2", dir = -1, signal = "b")
        val gold = trade(id = "t3", pair = "XAUUSD", name = "XAU/USD", signal = "c", paper = true)
        val jpy = trade(id = "t4", pair = "EURJPY", name = "EUR/JPY", signal = "d")                  // не се засяга от USD
        val hit = MyNews.before(nfp, listOf(buyEur, sellEur, gold, jpy))!!
        assertEquals(listOf("t1", "t2", "t3"), hit.about)
        assertTrue(hit.lines[0], hit.lines[0].contains("Твоята покупка EUR/USD: по-добри данни за USD — срещу нея, по-слаби — в нейна полза"))
        assertTrue(hit.lines[1], hit.lines[1].contains("Твоята продажба EUR/USD: по-добри данни за USD — в нейна полза"))
        assertTrue(hit.lines[2], hit.lines[2].contains("покупка XAU/USD на хартия"))
        assertTrue(hit.speech, hit.speech.startsWith("Имаш отворена покупка по EUR/USD: по-добри данни са срещу нея."))
        assertNull(MyNews.before(nfp, listOf(jpy)))
        // Prop фирма с правило за новини — правилото е в същото известие.
        val five = Prop.create("f", "The5ers", PropFirms.get("the5ers-hs-new"), 100_000.0, "USD", 1, 0, 0.0, "", 0)
        val withRule = MyNews.before(nfp, listOf(buyEur.copy(account = "f")), listOf(five))!!
        assertTrue(withRule.lines.toString(), withRule.lines.any { it.startsWith("📋 The5ers:") })
        // Резултат: по-добре от прогнозата → USD ↑ → EUR/USD ↓: срещу покупката (със стопа), в полза на продажбата.
        val out = nfp.copy(time = now - 60, actual = "250K")
        val after = MyNews.after(out, listOf(buyEur, sellEur))!!
        assertTrue(after.lines[0], after.lines[0].startsWith("⚠ 💼 Резултатът е срещу твоята покупка EUR/USD (EUR/USD ↓). Стопът ти е 1,095."))
        assertTrue(after.lines[1], after.lines[1].startsWith("💼 Резултатът е в полза на твоята продажба EUR/USD"))
        assertTrue(after.speech.contains("Резултатът е срещу твоята покупка по EUR/USD."))
        // Заглавие: XAU ↑ USD ↓ → златото нагоре — в полза на покупката.
        val h = Headline("h", "fx", "FXStreet", "Gold hits record", "", now - 600, currencies = listOf("XAU", "USD"), impact = "high", tone = mapOf("XAU" to 1, "USD" to -1))
        val hh = MyNews.headline(h, listOf(gold, buyEur))!!
        assertTrue(hh.lines[0], hh.lines[0].contains("в полза на твоята покупка XAU/USD на хартия (XAU/USD ↑)"))
        assertTrue(hh.lines[1], hh.lines[1].contains("в полза на твоята покупка EUR/USD (EUR/USD ↑)"))
        assertNull(MyNews.headline(h.copy(currencies = listOf("JPY"), tone = mapOf("JPY" to 1)), listOf(buyEur)))
    }

    @Test fun oneReminderPerNews() {
        val t = trade(account = "p")
        val personal = Prop.create("p", "Лична", null, 10_000.0, "USD", 0, 0, 0.0, "", 0)
        val soon = nfp.copy(time = now + 600)
        // Общото напомняне ще дойде (covered) — отделното за сделката не идва.
        assertTrue(MyTrades.reminders(TradeBook(open = listOf(t)), listOf(personal), listOf(soon), now, false) { true }.none { it.key.startsWith("trades:news:") })
        val alone = MyTrades.reminders(TradeBook(open = listOf(t)), listOf(personal), listOf(soon), now, false).single { it.key.startsWith("trades:news:") }
        assertTrue(alone.title, alone.title.startsWith("💼 Новина след 10 мин")); assertTrue(alone.body.contains("срещу нея")); assertEquals(listOf("t1"), alone.about)
        // Prop правилото за новини — също в общото.
        val five = Prop.create("f", "The5ers", PropFirms.get("the5ers-hs-new"), 100_000.0, "USD", 1, 0, 0.0, "", 0)
        val book = TradeBook(open = listOf(t.copy(account = "f")))
        val st = Prop.status(five, book, mapOf("EURUSD" to Quote(1.1, now)), now, MyRules())
        assertTrue(Prop.reminders(st, listOf(soon), book, now, false).any { it.key == "prop:f:news:nfp" && it.title.startsWith("💼 The5ers") })
        assertTrue(Prop.reminders(st, listOf(soon), book, now, false) { true }.none { it.key == "prop:f:news:nfp" })
        // Общото напомняне с моя сделка — без „внимавай с позициите“; Settings решава дали идва.
        assertFalse(Speech.reminder(nfp, now, emptyList(), trades = true).speech.contains("Внимавай с отворените позиции"))
        assertTrue(Settings().remindsEvent(nfp)); assertFalse(Settings(eventMinutes = 0).remindsEvent(nfp)); assertFalse(Settings().remindsEvent(nfp.copy(tentative = true)))
        // MyNews.apply: 💼 отпред, редовете след първия, гласът накрая.
        val a = Announcement("remind:nfp", "event", now, "След 20 мин · USD", "15:30\nпо-добре…", "След 20 минути.", false)
        val x = MyNews.apply(a, MyNews.before(nfp, listOf(t)))
        assertTrue(x.title.startsWith("💼 След 20 мин")); assertEquals("15:30", x.body.lines()[0]); assertTrue(x.body.lines()[1].startsWith("💼 Твоята покупка"))
        assertTrue(x.speech.startsWith("След 20 минути. Имаш отворена покупка")); assertTrue(x.mine)
        assertEquals(a, MyNews.apply(a, null))
    }

    @Test fun announcementWithoutAboutStillReads() {
        // Стар запис в дневника на известията (без „about“) се чете.
        val old = JSON.decodeFromString(Announcement.serializer(), """{"key":"k","kind":"signal","time":1,"title":"t","body":"b","speech":"","speak":false}""")
        assertTrue(old.about.isEmpty()); assertFalse(old.mine)
        assertTrue(old.copy(kind = "prop").mine)
        assertNotNull(JSON.encodeToString(Announcement.serializer(), old.copy(about = listOf("x"))))
    }
}
