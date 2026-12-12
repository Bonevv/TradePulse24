package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class OddsTest {
    /** Комбинация с точно зададен „Шарп на сделка“: средно 1R, t = √n → разсейване 1R, значи Шарп = стрес R. */
    private fun pe(pair: String, n: Int, sharpe: Double, win: Double = 50.0) =
        PairEval(pair, trades = n, avgR = 1.0, tStat = sqrt(n.toDouble()), stressR = sharpe, winRate = win)

    private fun entry(id: String, vararg p: PairEval, style: String = "day") = CatalogEntry(id, id, "H1", style, id, pairs = p.toList())

    private fun near(expected: Double, actual: Double, eps: Double = 1e-5) = assertEquals(expected, actual, eps)

    @Test fun normalDistribution() {
        near(0.5, Odds.phi(0.0), 1e-7)
        near(0.8413447, Odds.phi(1.0), 1e-6)
        near(0.9750021, Odds.phi(1.96), 1e-6)
        near(0.0249979, Odds.phi(-1.96), 1e-6)
        near(0.9986501, Odds.phi(3.0), 1e-6)
        for (x in listOf(0.1, 0.7, 2.5, 5.0)) near(1.0, Odds.phi(x) + Odds.phi(-x), 1e-9)
        near(0.5, Odds.phi(Double.NaN), 0.0)
    }

    @Test fun shrinksTowardsAllTested() {
        // Пресметнато на ръка: общо средно −0,1 и разсейване 0,1; 100 сделки, средно 0,2R, t = 2 (разсейване 1R), стрес 0,15R.
        // Свиване наполовина (стандартната грешка 0,1 = разсейването на общото) → 0,025; вероятност Φ(0,025/√0,005).
        val c = Odds.chance(PairEval("EURUSD", trades = 100, avgR = 0.2, tStat = 2.0, stressR = 0.15), Odds.Prior(-0.1, 0.1, 500))!!
        near(0.638163, c.edge)
        near(0.550802, c.after)
        near(0.025, c.r, 1e-9)
        // Повече сделки със същия резултат → по-малко свиване → по-висока вероятност.
        val more = Odds.chance(PairEval("EURUSD", trades = 900, avgR = 0.2, tStat = 6.0, stressR = 0.15), Odds.Prior(-0.1, 0.1, 500))!!
        assertTrue(more.edge > c.edge && more.r > c.r)
        // Под 30 сделки или без t-статистика — без оценка.
        assertNull(Odds.chance(PairEval("EURUSD", trades = 29, avgR = 0.2, tStat = 2.0, stressR = 0.15), Odds.Prior(-0.1, 0.1, 500)))
        assertNull(Odds.chance(PairEval("EURUSD", trades = 100, avgR = 0.2, stressR = 0.15), Odds.Prior(-0.1, 0.1, 500)))
    }

    @Test fun priorFromAllTested() {
        // DerSimonian–Laird, пресметнато отделно: средно 0,029485, разсейване 0,212283.
        val c = Catalog(entries = listOf(
            entry("a", pe("P1", 100, 0.1), pe("P2", 100, -0.2)),
            entry("b", pe("P3", 400, 0.0), pe("P4", 100, -0.1)),
            entry("c", pe("P5", 900, 0.3), pe("P6", 20, 2.0)), // под 30 сделки — не влиза
        ))
        near(0.029485, c.prior.mean)
        near(0.212283, c.prior.sd)
        assertEquals(5, c.prior.tested)
        // Двойник (друго име, еднакви сделки) не се брои втори път.
        val twin = c.copy(entries = c.entries + entry("a2", pe("P1", 100, 0.1)))
        assertEquals(5, twin.prior.tested)
        near(c.prior.mean, twin.prior.mean, 1e-12)
        // Твърде малко данни — без общо разпределение и без препоръки; по подразбиране тогава са първите 5.
        val tiny = Catalog(approved = listOf("a|P1", "a|P2"), entries = listOf(entry("a", pe("P1", 100, 0.1), pe("P2", 100, -0.2))))
        assertEquals(2, tiny.prior.tested)
        assertTrue(tiny.recommended().isEmpty())
        assertEquals(tiny.ranked().take(5), tiny.defaults())
    }

    @Test fun recommendationRules() {
        // Пет силни на злато, една силна на EUR/USD, една слаба на GBP/USD, най-силната — предварителна (на USD/JPY);
        // плюс фон от слаби, за да има общо разпределение.
        // По 100 сделки — вероятностите са различни (проверено отделно: p1 0,9998, g1 0,974 … g5 0,949, e1 0,893, w1 0,004).
        val gold = (1..5).map { entry("g$it", pe("XAUUSD", 100, 0.30 - it * 0.01, win = 40.0 + it)) }
        val strong = listOf(entry("e1", pe("EURUSD", 100, 0.2)), entry("w1", pe("GBPUSD", 100, -0.3)), entry("p1", pe("USDJPY", 100, 0.5)).copy(provisional = true))
        val noise = (1..20).map { entry("n$it", pe("NZDUSD", 400, -0.25 + it * 0.01, win = 30.0 + it)) }
        val all = gold + strong + noise
        val c = Catalog(approved = (gold + strong).map { "${it.id}|${it.pairs[0].pair}" }, entries = all)
        val rec = c.recommended()
        assertEquals(listOf("g1|XAUUSD", "g2|XAUUSD", "e1|EURUSD"), rec)
        assertEquals("предварителната е най-вероятна, но не е препоръчана", listOf("p1|USDJPY", "g1|XAUUSD", "g2|XAUUSD"), c.ranked().take(3))
        near(0.9740078, c.chance("g1|XAUUSD")!!.edge)
        assertEquals(rec, c.defaults())
        assertTrue("слабата е последна", c.ranked().last() == "w1|GBPUSD")
        // Най-много MAX общо.
        val many = (1..12).map { entry("m$it", pe("X$it", 2500, 0.3)) }
        val c2 = Catalog(approved = many.map { "${it.id}|${it.pairs[0].pair}" }, entries = many + noise)
        assertEquals(Odds.MAX, c2.recommended().size)
        assertNull(c2.meanEdge(emptyList()))
    }

    @Test fun bundledCatalog() {
        val c = Catalog.load()
        // Над хиляда тествани; средно на минус след разходите — затова поправката за късмета е нужна.
        assertTrue("${c.prior}", c.prior.tested >= 1000 && c.prior.mean < 0 && c.prior.sd in 0.02..0.3)
        for (style in listOf("all", "day", "swing")) {
            val ranked = c.ranked(style)
            val rec = c.recommended(style)
            val edges = ranked.map { c.chance(it)?.edge ?: -1.0 }
            assertEquals("$style: от най-вероятната", edges.sortedDescending(), edges)
            assertEquals("$style: без двойници", ranked.size, ranked.map { Catalog.twin(c.evalOf(it)!!) }.toSet().size)
            assertTrue(style, rec.isNotEmpty() && rec.size <= Odds.MAX)
            assertEquals("$style: по очаквания резултат на месец", rec.sortedByDescending { c.monthlyR(it) ?: 0.0 }, rec)
            // Без проверка занапред предварителните не влизат.
            assertTrue(style, rec.all { c.chance(it)!!.edge >= Odds.GOOD && !c.entry(it.substringBefore('|'))!!.provisional && c.eligible(it) })
            fun slot(k: String) = k.substringAfter('|') + ":" + c.entry(k.substringBefore('|'))!!.style
            val perSlot = rec.groupingBy(::slot).eachCount()
            assertTrue(style, perSlot.values.all { it <= Odds.PER_PAIR })
            // Пропуснатите над прага са пропуснати само защото са предварителни или заради лимита на инструмент (в стила) или общия.
            for (k in ranked.filter { it !in rec && c.chance(it)!!.edge >= Odds.GOOD })
                assertTrue("$style: $k", c.entry(k.substringBefore('|'))!!.provisional || (perSlot[slot(k)] ?: 0) >= Odds.PER_PAIR || rec.size == Odds.MAX)
            assertTrue("$style: всяка препоръчана дава сигнали", rec.all { (c.perMonth(it) ?: 0.0) > 0 })
            assertEquals(rec, c.defaults(style))
            assertEquals(ranked.take(15), c.top(style = style))
            assertTrue("$style: препоръчаните са по-вероятни от всички", c.meanEdge(rec)!! > c.meanEdge(ranked)!!)
        }
        for (k in c.ranked()) {
            val ch = c.chance(k)!!
            val e = c.evalOf(k)!!
            assertTrue("$k: след поправката е под резултата от теста", ch.r < e.stressR!!)
            assertTrue("$k: след 30 сделки е по-близо до 50%", abs(ch.after - 0.5) <= abs(ch.edge - 0.5) + 1e-12)
        }
        println("Общо: ${c.prior} · препоръчани: " + c.recommended().joinToString { "$it ${(c.chance(it)!!.edge * 100).toInt()}% ${"%.1f".format(c.perMonth(it))}/мес." })
    }

    @Test fun forwardTradesUpdateTheChance() {
        // Същата комбинация като в shrinksTowardsAllTested: по теста 0,025 (разсейване 1R, вариация 0,005 — тежи като 200 сделки).
        // 50 сделки след теста средно +0,2R при стрес → (0,025·200 + 50·0,2) / 250 = 0,06; вариация 1/250 (пресметнато отделно).
        val e = PairEval("EURUSD", trades = 100, avgR = 0.2, tStat = 2.0, stressR = 0.15)
        val prior = Odds.Prior(-0.1, 0.1, 500)
        val up = Odds.chance(e, prior, Forward.Stats(50, 0.25, 0.2, 12.5, 30, 0))!!
        near(0.828609, up.edge)
        near(0.621921, up.after)
        near(0.06, up.r, 1e-9)
        near(0.025, up.testR, 1e-9)
        near(1.0, up.sd, 1e-9)
        assertEquals(50, up.forward)
        val down = Odds.chance(e, prior, Forward.Stats(50, -0.15, -0.2, -7.5, 15, 0))!!
        near(0.375915, down.edge)
        near(-0.02, down.r, 1e-9)
        // Без сделки след теста — както по теста.
        val none = Odds.chance(e, prior, Forward.Stats(0, null, null, 0.0, 0, 0))!!
        near(0.638163, none.edge)
        assertEquals(0, none.forward)
    }

    @Test fun forwardStates() {
        val c = Odds.chance(PairEval("EURUSD", trades = 100, avgR = 0.2, tStat = 2.0, stressR = 0.15), Odds.Prior(-0.1, 0.1, 500))!!
        fun st(n: Int, avg: Double?) = Forward.state(Forward.Stats(n, avg, avg, (avg ?: 0.0) * n, 0, 0), c)
        assertEquals(Forward.State.NONE, Forward.state(null, c))
        assertEquals(Forward.State.NONE, st(0, null))
        assertEquals(Forward.State.PENDING, st(10, 0.3))
        // 25 сделки средно −0,5R: (−0,5 − 0,025) / (1/√25) = −2,6 стандартни грешки — ясно по-слаба.
        assertEquals(Forward.State.WEAKER, st(25, -0.5))
        assertEquals("под 20 сделки не се бие тревога", Forward.State.PENDING, st(19, -0.9))
        assertEquals(Forward.State.PENDING, st(25, -0.2))
        assertEquals(Forward.State.CONFIRMED, st(30, 0.1))
        // На минус, но не ясно под очакваното (z = −0,41): не се потвърждава, без тревога.
        assertEquals(Forward.State.UNCONFIRMED, st(30, -0.05))
    }

    @Test fun forwardDecidesTheRecommendation() {
        // Два силни (EUR/USD и GBP/USD), предварителна още по-силна (USD/JPY) и фон от слаби.
        val noise = (1..20).map { entry("n$it", pe("NZDUSD", 400, -0.25 + it * 0.01, win = 30.0 + it)) }
        val e1 = entry("e1", pe("EURUSD", 100, 0.2))
        val g1 = entry("g1", pe("GBPUSD", 100, 0.21, win = 41.0))
        val p1 = entry("p1", pe("USDJPY", 100, 0.5)).copy(provisional = true)
        val base = Catalog(dataEnd = 1000, approved = listOf("e1|EURUSD", "g1|GBPUSD", "p1|USDJPY"), entries = listOf(e1, g1, p1) + noise)
        assertEquals(setOf("e1|EURUSD", "g1|GBPUSD"), base.recommended().toSet())
        fun trades(n: Int, r: Double) = (1..n).map { FwdTrade(1000L + it * 3600, 1000L + it * 3600 + 1800, 1, r, r) }
        val book = ForwardBook(since = 1000, combos = mapOf(
            "p1|USDJPY" to FwdCombo(trades(30, 0.4), 999_999),
            "g1|GBPUSD" to FwdCombo(trades(25, -0.8), 999_999),
        ), doneAt = 5000)
        val onlyForward = base.withForward(book)
        assertEquals(5000, onlyForward.forwardDone)
        assertEquals(Forward.State.CONFIRMED, onlyForward.forwardState("p1|USDJPY"))
        assertTrue(onlyForward.confirmed("p1|USDJPY"))
        // Предварителна с поне 30 сделки извън теста: шансът е само по тях (общото средно + тези сделки), тестът не се брои.
        val fresh = onlyForward.chance("p1|USDJPY")!!
        assertTrue(fresh.fresh)
        assertTrue("30 сделки не стигат при толкова слаби тествани изобщо: ${fresh.edge}", fresh.edge < Odds.GOOD)
        assertFalse(onlyForward.eligible("p1|USDJPY"))
        assertEquals("шанс под 65%", onlyForward.blocker("p1|USDJPY"))
        // С проверката назад: 200 сделки средно +0,3R — вече е ясно над 65%.
        val c = onlyForward.withBackward(BackBook(since = 1000, combos = mapOf("p1|USDJPY" to BackStats(200, 70.0, 60.0, 120, 100, 900))))
        assertEquals(230, c.chance("p1|USDJPY")!!.outside)
        assertEquals(200, c.chance("p1|USDJPY")!!.back)
        assertEquals(Forward.State.WEAKER, c.forwardState("g1|GBPUSD"))
        assertEquals(Forward.State.NONE, c.forwardState("e1|EURUSD"))
        assertTrue("потвърдената предварителна влиза", c.eligible("p1|USDJPY"))
        assertTrue("ясно по-слабата излиза", !c.eligible("g1|GBPUSD"))
        assertEquals(setOf("p1|USDJPY", "e1|EURUSD"), c.recommended().toSet())
        assertTrue(c.chance("g1|GBPUSD")!!.edge < base.chance("g1|GBPUSD")!!.edge)
        // Проверка за друг край на теста не се смесва с този каталог.
        val other = base.withForward(book.copy(since = 2000))
        assertTrue(other.forward.isEmpty())
        assertEquals(base.recommended(), other.recommended())
    }

    @Test fun recommendationByMonthlyResultWithSlotsPerStyle() {
        // Злато: три дневни (H1) и три суинг (H4). d1 е с най-висок шанс, но дава 10 сделки на месец; d2 и d3 — 30 и 60
        // с по-малко на сделка, но повече на месец (пресметнато отделно: d1 99,5% и 1,93R/мес., d2 93,9% и 2,39R, d3 98,1% и 4,79R).
        val month = (30.44 * 86400).toLong()
        val noise = (1..20).map { entry("n$it", pe("NZDUSD", 400, -0.25 + it * 0.01, win = 30.0 + it)) }
        val day = listOf(100 to 0.40, 300 to 0.12, 600 to 0.10).mapIndexed { i, (n, s) ->
            entry("d${i + 1}", PairEval("XAUUSD", trades = n, avgR = 1.0, tStat = sqrt(n.toDouble()), stressR = s, winRate = 41.0 + i))
        }
        val swing = (1..3).map { k -> entry("s$k", pe("XAUUSD", 100, 0.3 - k * 0.03, win = 50.0 + k), style = "swing").copy(tf = "H4") }
        val c = Catalog(history = mapOf("XAUUSD" to mapOf("H1" to listOf(0L, 10 * month))),
            approved = (day + swing).map { "${it.id}|XAUUSD" }, entries = day + swing + noise)
        // 10 месеца история (H4 се сглобява от H1): d3 — 60 сделки на месец, d1 — 10.
        near(60.0, c.perMonth("d3|XAUUSD")!!, 1e-9)
        near(10.0, c.perMonth("d1|XAUUSD")!!, 1e-9)
        near(10.0, c.perMonth("s1|XAUUSD")!!, 1e-9)
        near(4.79, c.monthlyR("d3|XAUUSD")!!, 0.01)
        near(1.93, c.monthlyR("d1|XAUUSD")!!, 0.01)
        assertNull("без история за графиката — не се знае колко често", c.copy(history = emptyMap()).perMonth("d1|XAUUSD"))
        val rec = c.recommended()
        assertEquals("по две на злато за дневна и две за суинг", listOf("d3|XAUUSD", "d2|XAUUSD", "s1|XAUUSD", "s2|XAUUSD"), rec)
        assertEquals("по шанс d1 е първа", "d1|XAUUSD", c.ranked("day").first())
        assertTrue(c.chance("d2|XAUUSD")!!.edge < c.chance("d1|XAUUSD")!!.edge)
        assertEquals(listOf("d3|XAUUSD", "d2|XAUUSD"), c.recommended("day"))
        assertEquals(listOf("s1|XAUUSD", "s2|XAUUSD"), c.recommended("swing"))
    }
}
