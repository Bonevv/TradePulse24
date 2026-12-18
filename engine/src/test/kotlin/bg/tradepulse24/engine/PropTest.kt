package bg.tradepulse24.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId

/** Числата са от примерите в официалните страници на фирмите (виж docs/PROP_RULES.md). */
class PropTest {
    private fun at(dt: String, zone: String = "Europe/Prague"): Long = LocalDateTime.parse(dt).atZone(ZoneId.of(zone)).toEpochSecond()
    private var n = 0
    private fun closed(acc: String, at: Long, money: Double, pair: String = "EURUSD", opened: Long = at - 1800) =
        MyTrade("c${n++}", "s$n", "x", "X", pair, pair, dir = 1, entry = 1.1, lots = 1.0, openedAt = opened, status = "closed", closedAt = at, money = money, account = acc)
    private fun openTrade(acc: String, opened: Long, pair: String = "EURUSD", dir: Int = 1, entry: Double = 1.1, lots: Double = 1.0, stop: Double? = 1.095, signal: String = "s${n++}") =
        MyTrade("o${n++}", signal, "x", "X", pair, pair, dir = dir, entry = entry, lots = lots, stop = stop, openedAt = opened, account = acc)
    private fun account(program: String, size: Double, start: Long, stage: Int = 1, rules: PropRules = PropFirms.get(program)!!) =
        Prop.create("a", "A", rules, size, "USD", stage, start, 0.0, "", start)
    private fun q(vararg p: Pair<String, Double>) = p.associate { it.first to Quote(it.second, 0) }
    private val none = emptyMap<String, Quote>()
    private fun near(expected: Double, actual: Double?) = assertEquals(expected, actual!!, 0.01)
    /** Без „Моите правила“ (освен риск 0,5%) — за правилата на фирмите. */
    private val off = MyRules(riskPct = 0.5, dayLosses = 0, dayPct = 0.0, weekPct = 0.0, openPct = 0.0, currencyPct = 0.0, drawdownPct = 0.0, needStop = true)
    private fun status(a: PropAccount, book: TradeBook, quotes: Map<String, Quote>, now: Long, rules: MyRules = off) = Prop.status(a, book, quotes, now, rules)

    @Test fun templatesAreComplete() {
        assertEquals(setOf(PropFirms.FTMO, PropFirms.THE5ERS, PropFirms.FUNDEDNEXT, PropFirms.FUNDINGPIPS), PropFirms.ALL.map { it.firm }.toSet())
        for (r in PropFirms.ALL) {
            assertEquals(r.name, r.phases, r.targets.size)
            assertTrue(r.name, r.sources.isNotEmpty() && r.asOf == PropFirms.AS_OF)
            assertTrue(r.name, ZoneId.of(r.zone) != null && r.payoutOptions.isNotEmpty())
        }
        assertEquals(PropFirms.ALL.size, PropFirms.ALL.map { it.program }.distinct().size)
        // FundingPips не може да се прочете автоматично — всичко е за проверка.
        assertTrue(PropFirms.byFirm(PropFirms.FUNDINGPIPS).all { it.unclear.any { u -> u.contains("провери", true) } })
        // The5ers 50K и 100K имат по-малки лимити.
        val hs = PropFirms.get("the5ers-hs-new")!!
        assertEquals(4.0, hs.daily(100_000.0), 0.0); assertEquals(8.0, hs.max(100_000.0), 0.0); assertEquals(5.0, hs.daily(25_000.0), 0.0)
        // Сериализацията пази всичко (сметката носи копие на правилата).
        val a = account("ftmo-1step", 100_000.0, at("2026-12-07T10:00"))
        assertEquals(a, JSON.decodeFromString(PropAccount.serializer(), JSON.encodeToString(PropAccount.serializer(), a)))
    }

    /** FTMO 2 фази: дневно дъно = баланс в 00:00 Прага − 5% от началния. 95 000 → 97 000 → 96 000. Максимално — 90 000. */
    @Test fun ftmoTwoStepDailyAndMax() {
        val start = at("2026-12-07T10:00")
        val a = account("ftmo-2step", 100_000.0, start)
        var book = TradeBook()
        var st = status(a, book, none, start + 60)
        near(95_000.0, st.dailyFloor); near(90_000.0, st.maxFloor); near(10_000.0, st.target)
        // +2 000 в 23:30 Прага (00:30 в София) — още е първият ден на FTMO.
        book = book.copy(closed = listOf(closed("a", at("2026-12-07T23:30"), 2_000.0)))
        st = status(a, book, none, at("2026-12-08T09:00"))
        near(97_000.0, st.dailyFloor); near(102_000.0, st.dayStartBalance); near(90_000.0, st.maxFloor)
        book = book.copy(closed = book.closed + closed("a", at("2026-12-08T15:00"), -1_000.0))
        st = status(a, book, none, at("2026-12-09T09:00"))
        near(96_000.0, st.dailyFloor)
        // Нулирането е в 00:00 Прага: в 00:30 Прага денят вече е нов, в 23:59 — още не.
        assertEquals(at("2026-12-10T00:00"), st.resetAt)
        assertEquals(2, st.days)
    }

    /** FTMO 1 фаза: дневно 3% (97 000 → 99 000 → 98 000) и плаващо максимално дъно в края на деня: 90 000 → 94 000 → 94 000. */
    @Test fun ftmoOneStepTrailing() {
        val start = at("2026-12-07T10:00")
        val a = account("ftmo-1step", 100_000.0, start)
        var book = TradeBook(closed = listOf(closed("a", at("2026-12-07T15:00"), 2_000.0)))
        near(97_000.0, status(a, TradeBook(), none, start + 60).dailyFloor)
        near(99_000.0, status(a, book, none, at("2026-12-08T09:00")).dailyFloor)
        book = book.copy(closed = book.closed + closed("a", at("2026-12-08T15:00"), -1_000.0))
        near(98_000.0, status(a, book, none, at("2026-12-09T09:00")).dailyFloor)

        book = TradeBook(closed = listOf(closed("a", at("2026-12-07T15:00"), 4_000.0)))
        near(90_000.0, status(a, book, none, at("2026-12-07T20:00")).maxFloor)
        near(94_000.0, status(a, book, none, at("2026-12-08T09:00")).maxFloor)
        book = book.copy(closed = book.closed + closed("a", at("2026-12-08T15:00"), -1_000.0))
        near(94_000.0, status(a, book, none, at("2026-12-09T09:00")).maxFloor)
        // След награда дъното се нулира: балансът пада с изтеглената печалба, дъното е пак 90 000.
        val funded = a.copy(stage = 0, fundedAt = start)
        val paid = Prop.payout(funded, 3_000.0, 2_700.0, at("2026-12-09T12:00"))
        near(90_000.0, status(paid, book, none, at("2026-12-10T09:00")).maxFloor)
    }

    /** FTMO постоянство: нови поръчки — най-добрият ден / нетна печалба (60% → нужни 12 000); стари — / печелившите дни (62,5% → 20 000). */
    @Test fun ftmoConsistency() {
        val z = ZoneId.of("Europe/Prague")
        val days = listOf(6_000.0, -2_000.0, 4_000.0, 2_000.0).mapIndexed { i, m -> closed("a", at("2026-12-0${i + 1}T12:00"), m) }
        val c = Prop.consistency(50.0, "total", days, 0, z)
        near(0.6, c.ratio); near(12_000.0, c.required); assertFalse(c.ok)
        val old = listOf(-2_000.0, 10_000.0, -2_000.0, -2_000.0, 6_000.0).mapIndexed { i, m -> closed("a", at("2026-09-0${i + 1}T12:00"), m) }
        val l = Prop.consistency(50.0, "positive_days", old, 0, z)
        near(16_000.0, l.total); near(0.625, l.ratio); near(20_000.0, l.required)
        // Сметка, купена преди 12.10.2026, ползва старото правило; след това — новото.
        val before = account("ftmo-1step", 100_000.0, at("2026-10-01T10:00"))
        val after = account("ftmo-1step", 100_000.0, at("2026-10-20T10:00"))
        assertEquals("positive_days", status(before, TradeBook(), none, at("2026-10-21T10:00")).consistency!!.kind)
        assertEquals("total", status(after, TradeBook(), none, at("2026-10-21T10:00")).consistency!!.kind)
        // The5ers: само печелившите сделки — +1000, +500, −300, +200 → 1 700.
        val t5 = listOf(1_000.0, 500.0, -300.0, 200.0).map { closed("a", at("2026-12-01T12:00"), it) }
        near(1_700.0, Prop.consistency(50.0, "winning_trades", t5, 0, z).total)
    }

    /** The5ers: 5% от по-голямото от баланса и equity в полунощ. Equity 110 000 → дъно 104 500; баланс 105 000 / equity 104 000 → база 105 000. */
    @Test fun the5ersHigherOfBalanceAndEquity() {
        val rules = PropFirms.get("the5ers-hs-new")!!.copy(sizes = emptyList()) // примерът на фирмата е с 5%
        val start = at("2026-12-07T10:00", "Europe/Sofia")
        val a = account("", 100_000.0, start, rules = rules)
        var book = TradeBook(closed = listOf(closed("a", at("2026-12-07T15:00", "Europe/Sofia"), 10_000.0)))
        var st = status(a, book, none, at("2026-12-08T09:00", "Europe/Sofia"))
        near(104_500.0, st.dailyFloor); assertFalse(st.dailyApprox)

        // Баланс 105 000, отворена сделка −1 000 в полунощ → базата е балансът.
        val trade = openTrade("a", at("2026-12-07T20:00", "Europe/Sofia"))
        book = TradeBook(open = listOf(trade), closed = listOf(closed("a", at("2026-12-07T15:00", "Europe/Sofia"), 5_000.0)))
        var acc = a
        val evening = at("2026-12-07T23:40", "Europe/Sofia")
        acc = Prop.snapshot(acc, status(acc, book, q("EURUSD" to 1.09), evening), book, evening)
        val morning = at("2026-12-08T00:20", "Europe/Sofia")
        acc = Prop.snapshot(acc, status(acc, book, q("EURUSD" to 1.09), morning), book, morning)
        st = status(acc, book, q("EURUSD" to 1.09), morning + 60)
        near(104_000.0, st.equity); near(105_000.0 * 0.95, st.dailyFloor)

        // Плаваща печалба +2 000 в полунощ → базата е equity 107 000 → дъно 101 650.
        var acc2 = a
        acc2 = Prop.snapshot(acc2, status(acc2, book, q("EURUSD" to 1.12), evening), book, evening)
        acc2 = Prop.snapshot(acc2, status(acc2, book, q("EURUSD" to 1.12), morning), book, morning)
        near(101_650.0, status(acc2, book, q("EURUSD" to 1.12), morning + 60).dailyFloor)

        // Телефонът е спал в полунощ, а е имало отворена сделка → дъното е по баланса и е отбелязано като приблизително.
        val late = at("2026-12-08T10:00", "Europe/Sofia")
        val acc3 = Prop.snapshot(a, status(a, book, q("EURUSD" to 1.12), late), book, late)
        val st3 = status(acc3, book, q("EURUSD" to 1.12), late)
        assertTrue(st3.dailyApprox); near(105_000.0 * 0.95, st3.dailyFloor)
        // Въведеното от таблото дъно е точно.
        val acc4 = Prop.setDayFloor(acc3, 101_000.0, late)
        val st4 = status(acc4, book, q("EURUSD" to 1.12), late)
        near(101_000.0, st4.dailyFloor); assertFalse(st4.dailyApprox); assertTrue(st4.dailyFloorManual)

        // Истинският шаблон за 100K: 4% дневно и 8% максимално.
        val real = account("the5ers-hs-new", 100_000.0, start)
        val s = status(real, TradeBook(closed = listOf(closed("a", at("2026-12-07T15:00", "Europe/Sofia"), 10_000.0))), none, at("2026-12-08T09:00", "Europe/Sofia"))
        near(110_000.0 * 0.96, s.dailyFloor); near(92_000.0, s.maxFloor)
    }

    /** The5ers Hyper Growth: пауза под 3% от 10 500 → 10 185; не е нарушение. Стоп-аут 6% → 9 400. */
    @Test fun hyperGrowthPause() {
        val start = at("2026-12-07T10:00", "Europe/Sofia")
        val a = account("the5ers-hyper", 10_000.0, start)
        var book = TradeBook(closed = listOf(closed("a", at("2026-12-07T15:00", "Europe/Sofia"), 500.0)))
        var st = status(a, book, none, at("2026-12-08T09:00", "Europe/Sofia"))
        near(10_185.0, st.dailyFloor); near(9_400.0, st.maxFloor)
        book = book.copy(closed = book.closed + closed("a", at("2026-12-08T10:00", "Europe/Sofia"), -350.0))
        st = status(a, book, none, at("2026-12-08T11:00", "Europe/Sofia"))
        assertEquals("paused", st.state)
        val g = Prop.guard(st, "EURUSD", 1, 1.1, 1.095, at("2026-12-08T11:00", "Europe/Sofia"), emptyList(), none)
        assertTrue(g.blocked && g.lots == 0.0)
    }

    /** FundedNext: +2 000 до обяд → може да загубиш до 7 000 общо за деня; ден от 110 000 → дъно 105 000; максимално 90 000. */
    @Test fun fundedNextDaily() {
        val start = at("2026-12-07T08:00", "Europe/Sofia")
        val a = account("fundednext-stellar-2step", 100_000.0, start)
        var book = TradeBook(closed = listOf(closed("a", at("2026-12-07T12:00", "Europe/Sofia"), 2_000.0)))
        var st = status(a, book, none, at("2026-12-07T12:05", "Europe/Sofia"))
        near(7_000.0, st.dailyRoom); near(95_000.0, st.dailyFloor); near(90_000.0, st.maxFloor); near(8_000.0, st.target)
        book = TradeBook(closed = listOf(closed("a", at("2026-12-07T12:00", "Europe/Sofia"), 10_000.0)))
        st = status(a, book, none, at("2026-12-08T09:00", "Europe/Sofia"))
        near(105_000.0, st.dailyFloor); near(90_000.0, st.maxFloor)
        // Целта (8%) е стигната, но липсват дни: 1 от 5.
        assertEquals(1, st.days); assertEquals(5, st.minDays); assertTrue(st.reachedTarget); assertFalse(st.state == "passed")
    }

    /** Лот по сметка: 0,5% от 100 000 при стоп 50 пипса → 1 лот; при малко място до дневното дъно — по-малко. */
    @Test fun guardSizesFromWorstCase() {
        val start = at("2026-12-07T08:00")
        val a = account("ftmo-2step", 100_000.0, start)
        val now = at("2026-12-07T12:00")
        var st = status(a, TradeBook(), none, now)
        var g = Prop.guard(st, "EURUSD", 1, 1.1, 1.095, now, emptyList(), none)
        assertEquals(1.0, g.lots, 1e-9); assertFalse(g.blocked)
        // −4 000 днес: остават 1 000 до дъното, резерв 15% от 5 000 = 750 → 250 → 0,5 лота.
        val book = TradeBook(closed = listOf(closed("a", at("2026-12-07T10:00"), -4_000.0)))
        st = status(a, book, none, now)
        near(250.0, st.dailySafe)
        g = Prop.guard(st, "EURUSD", 1, 1.1, 1.095, now, emptyList(), none)
        assertEquals(0.5, g.lots, 1e-9)
        // Причината с числата: дъното, резервът, балансът и колко остава (Версия 11).
        assertTrue(g.issues.joinToString { it.text }, g.issues.any { it.code == Prop.CUT && it.text.replace('\u00A0', ' ')
            .contains("Причината — дневният лимит на FTMO: дъното днес е 95 000 $ + резерв 15% (750 $); балансът е 96 000 $ → остават 250 $.") })
        // Отворена сделка с риск 500 до стопа → място няма.
        val withOpen = book.copy(open = listOf(openTrade("a", now - 600, stop = 1.095)))
        st = status(a, withOpen, q("EURUSD" to 1.1), now)
        near(500.0, st.openRisk); assertEquals("danger", st.state)
        g = Prop.guard(st, "EURUSD", 1, 1.1, 1.095, now, emptyList(), q("EURUSD" to 1.1))
        assertTrue(g.blocked)
        // Без стоп — не.
        assertTrue(Prop.guard(status(a, TradeBook(), none, now), "EURUSD", 1, 1.1, null, now, emptyList(), none).blocked)
    }

    /** Новини: FTMO финансирана — не ±2 мин; изпитанието — позволено. FundedNext — само предупреждение (40% от печалбата). */
    @Test fun guardNewsWeekendAndCopies() {
        val now = at("2026-12-09T14:29", "Europe/Sofia") // сряда
        val cpi = CalendarEvent("cpi", now + 60, "USD", "CPI y/y", "high")
        val challenge = account("ftmo-2step", 100_000.0, now - 86_400)
        val funded = challenge.copy(id = "f", stage = 0, fundedAt = now - 86_400)
        fun g(a: PropAccount, pair: String = "EURUSD", t: Long = now, together: List<PropAccount> = listOf(a)) =
            Prop.guard(status(a, TradeBook(), none, t), pair, 1, if (pair == "XAUUSD") 2000.0 else 1.1, if (pair == "XAUUSD") 1990.0 else 1.095, t, listOf(cpi), q("XAUUSD" to 2000.0), together = together)
        assertTrue(g(funded).blocked)
        assertTrue("златото следва USD", g(funded, "XAUUSD").blocked)
        assertFalse(g(challenge).blocked)
        assertFalse("EUR/GBP няма", Prop.guard(status(funded, TradeBook(), none, now), "USDJPY", 1, 150.0, 149.5, now, listOf(cpi.copy(currency = "EUR")), none).blocked)
        // Петък вечер: FTMO иска финансираната сметка затворена през уикенда.
        val friday = at("2026-12-11T19:00", "Europe/Sofia")
        assertTrue(g(funded, t = friday).issues.any { it.text.contains("уикенд") })
        // Еднакви сделки: FTMO над 400 000 общо.
        val big = listOf(funded.copy(id = "1", size = 200_000.0), funded.copy(id = "2", size = 200_000.0), funded.copy(id = "3", size = 100_000.0))
        assertTrue(g(big[0], together = big).issues.any { it.text.replace('\u00A0', ' ').contains("400 000") })
        // Златото при The5ers: ливъридж 1:25 — маржинът на голям лот се проверява.
        val t5 = account("the5ers-hs-new", 5_000.0, now - 86_400).copy(riskPct = 5.0)
        val st5 = status(t5, TradeBook(), none, now)
        val gold = Prop.guard(st5, "XAUUSD", 1, 2000.0, 1999.0, now, emptyList(), q("XAUUSD" to 2000.0), book = TradeBook())
        assertTrue(gold.issues.joinToString { it.text }, gold.issues.any { it.text.contains("Маржин") })
    }

    /** FundedNext финансирана: отвореният риск ≤ 3% от размера (с резерва — 2,55%). */
    @Test fun fundedNextRiskCap() {
        val now = at("2026-12-09T10:00", "Europe/Sofia")
        val a = account("fundednext-stellar-2step", 100_000.0, now - 86_400, stage = 0).copy(riskPct = 2.0)
        val open = (1..4).map { openTrade("a", now - 600, stop = 1.095) } // 4 × 500 = 2 000 риск
        val st = status(a, TradeBook(open = open), q("EURUSD" to 1.1), now)
        near(2_000.0, st.openRisk)
        val g = Prop.guard(st, "EURUSD", 1, 1.1, 1.095, now, emptyList(), q("EURUSD" to 1.1))
        near(550.0, g.allowed); assertEquals(1.1, g.lots, 1e-9)
    }

    @Test fun payoutsAndScaling() {
        val funded = at("2026-08-03T10:00")
        val a = account("ftmo-2step", 100_000.0, funded, stage = 0)
        val first = at("2026-08-04T10:00")
        var book = TradeBook(closed = listOf(closed("a", at("2026-08-05T12:00"), 5_000.0, opened = first)))
        var st = status(a, book, none, at("2026-08-10T10:00"))
        assertEquals(first + 14 * 86_400L, st.payout!!.dueAt); assertFalse(st.payout!!.ready)
        st = status(a, book, none, at("2026-08-19T10:00"))
        assertTrue(st.payout!!.missing.toString(), st.payout!!.ready); near(4_000.0, st.payout!!.amount)
        // Скалиране FTMO: 4 месеца, +10%, 2 тегления, на печалба → +25%.
        var acc = Prop.payout(a, 5_000.0, 4_000.0, at("2026-08-19T12:00"))
        book = book.copy(closed = book.closed + closed("a", at("2026-09-10T12:00"), 4_000.0) + closed("a", at("2026-11-20T12:00"), 3_000.0))
        acc = Prop.payout(acc, 4_000.0, 3_200.0, at("2026-10-01T12:00"))
        st = status(acc, book, none, at("2026-12-04T10:00"))
        assertTrue(st.scaling!!.text, st.scaling!!.eligible); near(125_000.0, st.scaling!!.nextSize)
        st = status(acc, book, none, at("2026-11-04T10:00"))
        assertFalse("само 3 месеца", st.scaling!!.eligible)
        val scaled = Prop.scale(acc, 125_000.0, at("2026-12-04T11:00"))
        val after = status(scaled, book, none, at("2026-12-05T10:00"))
        near(125_000.0, after.balance); near(125_000.0 - 6_250.0, after.dailyFloor)

        // The5ers 100K: таван 4 000 на теглене, нужни 3 печеливши дни (≥ 0,5% = 500); +10% и 3 дни → 125 000.
        val t5 = account("the5ers-hs-new", 100_000.0, funded, stage = 0)
        val days = listOf(4_000.0, 3_000.0, 300.0, 3_000.0).mapIndexed { i, m -> closed("a", at("2026-08-1${i}T12:00", "Europe/Sofia"), m, opened = at("2026-08-1${i}T10:00", "Europe/Sofia")) }
        val s5 = status(t5, TradeBook(closed = days), none, at("2026-08-20T10:00", "Europe/Sofia"))
        assertTrue(s5.payout!!.missing.toString(), s5.payout!!.ready); near(4_000.0, s5.payout!!.amount)
        assertTrue(s5.scaling!!.eligible); near(125_000.0, s5.scaling!!.nextSize); near(80.0, s5.scaling!!.split)
        // FundingPips при поискване: 35% постоянство и 7 печеливши дни.
        val fp = account("fundingpips-2step", 100_000.0, funded, stage = 0).copy(payoutOption = "ondemand")
        assertFalse(status(fp, TradeBook(closed = days), none, at("2026-08-20T10:00", "Europe/Sofia")).payout!!.ready)
    }

    @Test fun personalStopRemindersAndExposure() {
        val now = at("2026-12-09T15:00", "Europe/Sofia")
        val a = account("ftmo-2step", 100_000.0, now - 86_400)
        val book = TradeBook(closed = listOf(closed("a", now - 7200, -300.0), closed("a", now - 3600, -200.0)))
        val st = status(a, book, none, now, MyRules.BEGINNER) // спри след 2 губещи
        assertEquals("losses", st.personalStop?.kind); assertEquals("warn", st.state)
        assertTrue(Prop.guard(st, "EURUSD", 1, 1.1, 1.095, now, emptyList(), none).issues.any { it.level == "stop" && it.text.contains("правилото ти") })
        val rem = Prop.reminders(st, emptyList(), book, now, true)
        assertTrue(rem.map { it.key }.toString(), rem.any { it.key.startsWith("prop:losses:") && it.speak })
        // Неактивност (The5ers: 30 дни без нова сделка) — напомня 5 дни преди.
        val t5 = account("the5ers-hs-new", 10_000.0, now - 26 * 86_400L)
        val r5 = Prop.reminders(status(t5, TradeBook(), none, now), emptyList(), TradeBook(), now, false)
        assertTrue(r5.any { it.key.contains(":inactive:") })
        // Проверка на правилата веднъж месечно.
        assertTrue(Prop.reminders(status(t5.copy(rulesCheckedAt = now - 31 * 86_400L), TradeBook(), none, now), emptyList(), TradeBook(), now, false).any { it.key.contains(":rules:") })

        // Риск по валута: дълга EUR/USD (500) + дълга GBP/USD (500) → ако USD поскъпне: −1% от 100 000.
        val trades = listOf(openTrade("a", now, "EURUSD", 1, 1.1, 1.0, 1.095), openTrade("a", now, "GBPUSD", 1, 1.3, 1.0, 1.295))
        val ex = Prop.exposure(trades, q("EURUSD" to 1.1, "GBPUSD" to 1.3), 100_000.0)
        val usd = ex.first { it.currency == "USD" }
        near(1_000.0, usd.ifRises); near(1.0, usd.risesPct); assertEquals(0.0, usd.ifFalls, 0.0)
        assertEquals("Ако USD поскъпне: −1% (−1 000 $) · 2 сд.", Prop.exposureText(usd, "USD").replace('\u00A0', ' '))
        assertEquals("USD", ex.first().currency)
        // Честен баланс: такси срещу тегления.
        val h = Prop.honest(listOf(a.copy(fee = 540.0, payouts = listOf(PropPayout(now, 1_000.0, 800.0))), t5.copy(fee = 69.0)))["USD"]!!
        near(609.0, h.fees); near(800.0, h.received); near(191.0, h.net)
    }

    @Test fun paperAndAccountTrades() {
        val s = Signal(id = "sig", strategy = "x", strategyName = "X", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", status = "open", signalTime = 1000, dir = 1, fillPrice = 1.1, stop = 1.095)
        val a = account("ftmo-2step", 100_000.0, 1000)
        val t = MyTrades.open(s, 1, 1.1, 1.0, 1.095, null, null, 2000, "EUR", account = a)
        assertEquals("a", t.account); assertEquals("USD", t.currency); assertEquals("A", t.accountName)
        val paperAcc = Prop.create("p", "Хартия", null, 10_000.0, "USD", 0, 1000, 0.0, "", 1000, paper = true)
        val p = MyTrades.open(s, 1, 1.1, 1.0, 1.095, null, null, 2000, "USD", account = paperAcc)
        assertTrue(p.paper && p.id != t.id && p.account == "p")
        var book = MyTrades.add(MyTrades.add(TradeBook(), t), p)
        book = MyTrades.close(book, p.id, 1.11, 3000, "manual") { null }
        book = MyTrades.close(book, t.id, 1.09, 3000, "manual") { null }
        assertEquals(1, book.totals().count); near(-1_000.0, book.totals().money)
        assertEquals(1, book.paperTotals().count); near(1_000.0, book.paperTotals().money)
        // Хартиената сделка не влиза в баланса на сметката, а в своята.
        near(99_000.0, status(a, book, none, 4000).balance)
        near(11_000.0, status(paperAcc, book, none, 4000).balance)
        // Един сигнал в две сметки: едно напомняне за стопа с броя сметки.
        val b = a.copy(id = "b", name = "B")
        val two = TradeBook(open = listOf(MyTrades.open(s, 1, 1.1, 1.0, 1.095, null, null, 2000, "USD", account = a), MyTrades.open(s, 1, 1.1, 0.5, 1.095, null, null, 2000, "USD", account = b)))
        val (checked, alerts) = MyTrades.check(two, mapOf("EURUSD" to Quote(1.094, 2100)), listOf(s), 2100, true)
        assertEquals(alerts.map { it.title }.toString(), 1, alerts.count { it.key.endsWith(":sl") })
        assertTrue(alerts.first { it.key.endsWith(":sl") }.title.endsWith("· 2 сметки"))
        assertTrue(checked.open.all { "sl" in it.alerts })
    }

    @Test fun syncAndPhases() {
        val a = account("ftmo-2step", 100_000.0, 1000)
        val book = TradeBook(closed = listOf(closed("a", 2000, 1_500.0)))
        val synced = Prop.sync(a, book, 101_420.0, 3000)
        near(101_420.0, Prop.balance(synced, book, 3000))
        val p2 = Prop.passPhase(synced, 4000)
        assertEquals(2, p2.stage); near(100_000.0, Prop.balance(p2, book, 5000)); near(5_000.0, status(p2, book, none, 5000).target)
        val f = Prop.passPhase(p2, 6000)
        assertEquals(0, f.stage); assertEquals(6000L, f.fundedAt); assertNull(status(f, book, none, 7000).target)
    }

    /** Цикълът: личният стоп от версия 4 (1 загуба) минава в „Моите правила“ → напомняне за дневния стоп и снимка на equity (The5ers). */
    @Test fun cycleRunsAccounts() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("prop").toFile()
        val files = AppFiles(dir)
        val now = at("2026-12-09T15:00", "Europe/Sofia")
        Settings.save(files.settings, Settings(selected = emptySet(), quietFrom = 0, quietTo = 0))
        val a = account("the5ers-hs-new", 10_000.0, now - 86_400).copy(stopLosses = 1)
        files.saveAccounts(AccountBook(listOf(a)))
        files.saveTrades(TradeBook(closed = listOf(closed("a", now - 600, -100.0))))
        val report = Cycle(files, FakeHttp(), Keys(), Catalog.load(), SharedEngine(), sleep = {}).run(now)
        assertEquals(1, files.settings().rules.dayLosses); assertEquals(0, files.accounts().accounts.single().stopLosses)
        assertTrue(report.announcements.map { it.key }.toString(), report.announcements.any { it.kind == "prop" && it.key.contains("losses") })
        assertTrue(files.accounts().accounts.single().snaps.isNotEmpty())
        val again = Cycle(files, FakeHttp(), Keys(), Catalog.load(), SharedEngine(), sleep = {}).run(now + 900)
        assertFalse("без повторение", again.announcements.any { it.kind == "prop" && it.key.contains("losses") })
        dir.deleteRecursively()
    }
}
