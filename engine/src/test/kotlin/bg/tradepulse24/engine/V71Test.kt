package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Версия 7.1: смесен режим — стопът следва стратегията (само към по-малък риск), целите са мои. */
class V71Test {
    /** Начало на 15-минутна свещ (кратно на 900). Входът е 5 мин след него — тази свещ не се проверява. */
    private val b = 1_700_001_000L
    private val opened = b + 300
    private val none = { _: String -> null as Double? }

    /** EUR/USD покупка: вход 1,1000, стоп 1,0950 (1R = 50 пипса = 50 $ при 0,1 лота); моите цели 1,1040 и 1,1080 (на стратегията — 1,1050 и 1,1100). */
    private fun mixed(stop: Double? = 1.0950, tp1: Double? = 1.1040, tp2: Double? = 1.1080) =
        MyTrade(id = "t1", signalId = "s1", strategy = "x-H1", strategyName = "X", pair = "EURUSD", pairName = "EUR/USD", dir = 1, entry = 1.1000, lots = 0.1,
            stop = stop, tp1 = tp1, tp2 = tp2, openedAt = opened, risk = 0.0050, modelStop = 1.0950, stopFollow = true)

    private fun model(status: String = "open", stop: Double = 1.0950, exit: Long? = null, reason: String? = null) =
        Signal("s1", "x-H1", "X", "EURUSD", "EUR/USD", "H1", "1 час", status = status, signalTime = b - 7200, dir = 1, fillPrice = 1.1000, fillTime = b - 3600,
            stop = stop, stop0 = 1.0950, tp1 = 1.1050, tp2 = 1.1100, parts = listOf(Part(0.5, 1.1050), Part(0.5, 1.1100)), exitTime = exit, reason = reason)

    private fun bar(i: Int, o: Double, h: Double, l: Double) = bar(b + i * 900L, o, h, l, o)

    private fun track(t: MyTrade, s: Signal?, bars: List<Bar> = emptyList(), now: Long = b + 10 * 900) = MyTrades.track(t, s, bars, null, now, none)

    @Test fun levelsMapping() {
        assertEquals(Levels.STRATEGY, Levels.of(follow = true, stopFollow = true))
        assertEquals(Levels.MIXED, Levels.of(follow = false, stopFollow = true))
        assertEquals(Levels.MINE, Levels.of(follow = false, stopFollow = false))
        assertEquals(Levels.MIXED, mixed().levels)
        for (l in Levels.entries) assertEquals(l, Levels.of(l.follow, l.stopFollow))
        // „Следвай стратегията“ има предимство: двете заедно не се записват.
        val s = model()
        assertFalse(MyTrades.open(s, 1, 1.1000, 0.1, 1.0950, 1.1050, 1.1100, opened, "USD", follow = true, stopFollow = true).stopFollow)
        val t = MyTrades.open(s, 1, 1.1000, 0.1, 1.0950, 1.1040, 1.1080, opened, "USD", follow = false, stopFollow = true)
        assertTrue(t.stopFollow); assertFalse(t.follow); assertEquals(1.1040, t.tp1!!, 1e-9)
        // Поръчката го пренася в сделката, когато се изпълни.
        val o = MyTrades.place(s.copy(status = "pending"), 1, "stop", 1.1000, 0.1, 1.0950, 1.1040, 1.1080, opened, "USD", follow = false, stopFollow = true)
        assertEquals(Levels.MIXED, o.levels)
        assertEquals(Levels.MIXED, MyTrades.fromOrder(o, 1.1001, opened + 60, s).levels)
    }

    @Test fun stopOnlyTightens() {
        // По-близо и поне ¼ от риска → и тук, с напомняне за брокера; целите остават мои.
        val moved = track(mixed(), model(stop = 1.0980))
        val t = moved.trade
        assertFalse(moved.mirrored)
        assertEquals(1.0980, t.stop!!, 1e-9); assertEquals(1.0980, t.modelStop!!, 1e-9)
        assertEquals(1.1040, t.tp1!!, 1e-9); assertEquals(1.1080, t.tp2!!, 1e-9)
        assertTrue(MyTrades.TODO_STOP in t.todo)
        val n = moved.notes.single()
        assertEquals("stop:1,098", n.key)
        assertTrue(n.body, n.body.contains("твоят беше 1,095") && n.body.contains("Целите ти остават"))
        // По-далеч — никога назад: стопът остава, моделът се помни, нищо не се казва.
        val wider = track(mixed(), model(stop = 1.0940))
        assertEquals(1.0950, wider.trade.stop!!, 1e-9); assertEquals(1.0940, wider.trade.modelStop!!, 1e-9); assertTrue(wider.notes.isEmpty())
        val back = track(t.copy(todo = emptyList()), model(stop = 1.0960))
        assertEquals(1.0980, back.trade.stop!!, 1e-9); assertTrue(back.notes.isEmpty())
        // Малко плъзгане (под ¼ от риска) — не се мести и не се казва.
        val tiny = track(mixed(), model(stop = 1.0955))
        assertEquals(1.0950, tiny.trade.stop!!, 1e-9); assertTrue(tiny.notes.isEmpty())
        // Малко, но до входа — казва се: най-лошото вече е 0.
        val be = track(mixed().copy(stop = 1.0990), model(stop = 1.1000))
        assertEquals(1.1000, be.trade.stop!!, 1e-9); assertTrue(be.notes.single().body.contains("на входа"))
        // Сделка без стоп получава стопа на стратегията и риска (за R).
        val bare = track(mixed(stop = null).copy(risk = null), model(stop = 1.0960)).trade
        assertEquals(1.0960, bare.stop!!, 1e-9); assertEquals(0.0040, bare.risk!!, 1e-9)
        // Стратегията още чака изпълнение — нейният стоп не важи.
        assertEquals(1.0950, track(mixed(), model(status = "pending", stop = 1.0990).copy(fillTime = null)).trade.stop!!, 1e-9)
    }

    @Test fun stopStepSaysWhy() {
        // Стъпката „Премести стопа“ казва защо според това къде е новият стоп — „печалба“ само когато наистина я пази.
        fun step(stop: Double) = Guide.forTrade(mixed(stop = stop).copy(todo = listOf(MyTrades.TODO_STOP)), model(stop = stop), null, emptyList(), emptyList(), b + 3600)
        val less = step(1.0980)
        assertEquals("Премести стопа на 1,098", less.text)
        assertTrue(less.detail, less.detail.contains("загубата е по-малка: −0,4R вместо −1R") && !less.detail.contains("печалба"))
        assertTrue(less.detail, less.detail.endsWith("Целите ти остават."))
        val be = step(1.1000)
        assertEquals("Премести стопа на 1,1 (на входа)", be.text)
        assertTrue(be.detail, be.detail.contains("вече не може да е на загуба"))
        val lock = step(1.1025)
        assertEquals("Премести стопа на 1,1025 (заключва +0,5R)", lock.text)
        assertTrue(lock.detail, lock.detail.contains("пазиш част от печалбата"))
        // „Следвай стратегията“ — без „Целите ти остават“ (целите са нейните).
        val follow = Guide.forTrade(mixed(stop = 1.1000).copy(follow = true, stopFollow = false, todo = listOf(MyTrades.TODO_STOP)), model(stop = 1.1000), null, emptyList(), emptyList(), b + 3600)
        assertFalse(follow.detail, follow.detail.contains("Целите ти остават"))
    }

    @Test fun targetsAreMine() {
        // Свещите се проверяват с досегашния стоп; новият важи от следващите.
        val r1 = track(mixed(), model(stop = 1.0980), listOf(bar(1, 1.1000, 1.1010, 1.0970)))
        assertTrue(r1.trade.open); assertEquals(1.0980, r1.trade.stop!!, 1e-9)
        val hit = track(r1.trade, model(stop = 1.0980), listOf(bar(1, 1.1000, 1.1010, 1.0970), bar(2, 1.0990, 1.0995, 1.0975))).trade
        assertFalse(hit.open); assertEquals("sl", hit.exitReason); assertEquals(1.0980, hit.exitPrice!!, 1e-9); assertEquals(-20.0, hit.money!!, 1e-6)
        // Моята цел 1 (1,1040, не 1,1050 на стратегията): половината и стопът на входа; после цел 2 — останалото.
        // (Дъното на свещта е над входа — иначе в същата свещ и стопът на входа е стигнат: „неясно“, виж V6Test.)
        val half = track(mixed(), model(), listOf(bar(1, 1.1000, 1.1042, 1.1001))).trade
        assertTrue(half.open); assertEquals(0.05, half.lots, 1e-9); assertEquals(1.1000, half.stop!!, 1e-9)
        assertEquals(1.1040, half.fills.single().price, 1e-9)
        val done = track(half, model(), listOf(bar(2, 1.1050, 1.1085, 1.1040))).trade
        assertEquals("tp2", done.exitReason); assertEquals(1.1080, done.exitPrice!!, 1e-9); assertEquals(60.0, done.money!!, 1e-6)
        // След цел 1 стопът е на входа — стратегията със стоп под него не го връща назад.
        assertEquals(1.1000, track(half, model(stop = 1.0990)).trade.stop!!, 1e-9)
    }

    @Test fun strategyExitOnlyAlerts() {
        val exit = model(status = "closed", stop = 1.0980, exit = b + 3600, reason = "exit")
        val r = track(mixed(), exit)
        assertTrue(r.trade.open); assertFalse(r.mirrored); assertTrue(r.notes.isEmpty())
        val (book, alerts) = MyTrades.check(TradeBook(open = listOf(mixed())), emptyMap(), listOf(exit), b + 3700, false, auto = true)
        assertTrue(book.open.single().open)
        val a = alerts.single()
        assertTrue(a.key, a.key.endsWith(":exit")); assertTrue(a.body.contains("Помисли дали да затвориш и ти"))
        val step = Guide.forTrade(book.open.single(), exit, null, emptyList(), emptyList(), b + 3700)
        assertEquals(Guide.Act.CLOSE, step.act); assertEquals("exit", step.ack)
        assertTrue(step.detail, step.detail.contains("Стопът ти е последният ѝ, а целите са твои"))
    }

    @Test fun timeExitIsAdvice() {
        val now = LocalDateTime.parse("2026-12-09T21:50").atZone(MarketTime.SOFIA).toEpochSecond()
        val s = model().copy(exitRules = listOf("Затваряне до 22:00 Europe/Sofia."), fillTime = now - 3600)
        val t = mixed().copy(openedAt = now - 3000)
        val r = MyTrades.track(t, s, emptyList(), null, now, none)
        assertTrue(r.trade.open)
        val n = r.notes.single()
        assertEquals("time:2026-12-09", n.key); assertTrue(n.title, n.title.contains("след 10 мин")); assertTrue(n.body.contains("не я затварям сам"))
        // В „СЕГА“: „Затвори“ или „Държа я“; „Държа я“ го скрива за днес.
        val step = Guide.forTrade(t, s, null, emptyList(), emptyList(), now)
        assertEquals(Guide.Act.CLOSE, step.act); assertEquals("time:2026-12-09", step.ack)
        assertTrue(step.text, step.text.contains("22:00") && step.text.contains("по-сигурно"))
        val held = MyTrades.ack(TradeBook(open = listOf(t)), "t1", step.ack!!).open.single()
        assertNotEquals("time:2026-12-09", Guide.forTrade(held, s, null, emptyList(), emptyList(), now).ack)
        // „Следвай стратегията“ — тя затваря сама (без „Държа я“).
        assertEquals(Guide.Act.NONE, Guide.forTrade(t.copy(follow = true, stopFollow = false), s, null, emptyList(), emptyList(), now).act)
    }

    @Test fun holdStepSaysWhatFollows() {
        val step = Guide.forTrade(mixed(), model(), null, emptyList(), emptyList(), b + 3600)
        assertEquals("✅", step.icon); assertTrue(step.text, step.text.contains("цел 1,104"))
        assertTrue(step.detail, step.detail.contains("Стопът следва стратегията") && step.detail.contains("Целите са твои"))
    }

    @Test fun withoutAutoCloseTheStopStillFollows() {
        // Автоматичното затваряне е изключено: казвам го и в дневника стопът вече е преместен; по-далечен — нищо.
        val (book, alerts) = MyTrades.check(TradeBook(open = listOf(mixed())), emptyMap(), listOf(model(stop = 1.0980)), b + 3600, false)
        val a = alerts.single()
        assertTrue(a.key, a.key.endsWith(":stop:1,098"))
        assertTrue(a.body, a.body.contains("тук вече е преместен") && a.body.contains("Целите ти остават"))
        val t = book.open.single()
        assertEquals(1.0980, t.stop!!, 1e-9); assertTrue(MyTrades.TODO_STOP in t.todo); assertEquals(1.1040, t.tp1!!, 1e-9)
        val (wb, wa) = MyTrades.check(TradeBook(open = listOf(mixed())), emptyMap(), listOf(model(stop = 1.0940)), b + 3600, false)
        assertTrue(wa.isEmpty()); assertEquals(1.0950, wb.open.single().stop!!, 1e-9); assertEquals(1.0940, wb.open.single().modelStop!!, 1e-9)
        // С автоматичното следене — едно известие (от следенето), не две.
        val (ab, aa) = MyTrades.check(TradeBook(open = listOf(mixed())), emptyMap(), listOf(model(stop = 1.0980)), b + 3600, false, auto = true)
        assertTrue(aa.single().key.endsWith(":stop:1,098")); assertEquals(1.0980, ab.open.single().stop!!, 1e-9)
    }

    @Test fun editSwitchesModes() {
        val now = b + 3600
        val mine = mixed().copy(stopFollow = false)
        // Моите нива → смесено: целите са въведените, стопът — този в дневника.
        val m = MyTrades.edit(mine, mine.stop, 1.1030, null, 0.1, follow = false, now = now, stopFollow = true)
        assertEquals(Levels.MIXED, m.levels); assertEquals(1.1030, m.tp1!!, 1e-9); assertEquals(null, m.tp2)
        // Смесено → „Следвай стратегията“ → моите нива.
        assertEquals(Levels.STRATEGY, MyTrades.edit(m, m.stop, m.tp1, m.tp2, 0.1, follow = true, now = now, stopFollow = true).levels)
        assertEquals(Levels.MINE, MyTrades.edit(m, m.stop, m.tp1, m.tp2, 0.1, follow = false, now = now).levels)
        // Върната отворена (не се затваря сама): изричният избор на смесеното я пуска пак, дори без нови нива.
        val held = mine.copy(alerts = listOf(MyTrade.HOLD))
        assertTrue(held.held)
        assertFalse(MyTrades.edit(held, held.stop, held.tp1, held.tp2, 0.1, follow = false, now = now, stopFollow = true).held)
        assertTrue(MyTrades.edit(held, held.stop, held.tp1, held.tp2, 0.1, follow = false, now = now).held)
        // Връщането на затворена сделка я прави „моите нива“ и върната.
        val closed = mixed().copy(status = "closed", exitPrice = 1.0950, closedAt = now, exitReason = "sl")
        val back = MyTrades.reopen(TradeBook(closed = listOf(closed)), "t1").open.single()
        assertEquals(Levels.MINE, back.levels); assertTrue(back.held)
    }

    @Test fun oldSavedTradesReadAsBefore() {
        val t = mixed()
        val json = JSON.encodeToString(MyTrade.serializer(), t)
        assertTrue(json, json.contains("\"stopFollow\":true"))
        assertEquals(t, JSON.decodeFromString(MyTrade.serializer(), json))
        // Записано от версия 7 (без полето) — моите нива, както преди.
        val old = JSON.decodeFromString(MyTrade.serializer(), json.replace(",\"stopFollow\":true", ""))
        assertEquals(Levels.MINE, old.levels)
        val o = MyTrades.place(model(status = "pending"), 1, "stop", 1.1000, 0.1, 1.0950, 1.1050, 1.1100, opened, "USD")
        val oj = JSON.encodeToString(MyOrder.serializer(), o).replace(",\"stopFollow\":false", "")
        assertEquals(Levels.STRATEGY, JSON.decodeFromString(MyOrder.serializer(), oj).levels)
    }
}
