package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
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
            assertEquals("$style: в реда на класирането", ranked.filter { it in rec }, rec)
            assertTrue(style, rec.all { c.chance(it)!!.edge >= Odds.GOOD && !c.entry(it.substringBefore('|'))!!.provisional })
            val perPair = rec.groupingBy { it.substringAfter('|') }.eachCount()
            assertTrue(style, perPair.values.all { it <= Odds.PER_PAIR })
            // Пропуснатите над прага са пропуснати само защото са предварителни или заради лимита на инструмент или общия.
            for (k in ranked.filter { it !in rec && c.chance(it)!!.edge >= Odds.GOOD })
                assertTrue("$style: $k", c.entry(k.substringBefore('|'))!!.provisional || (perPair[k.substringAfter('|')] ?: 0) >= Odds.PER_PAIR || rec.size == Odds.MAX)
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
        println("Общо: ${c.prior} · препоръчани: " + c.recommended().joinToString { "$it ${(c.chance(it)!!.edge * 100).toInt()}%" })
    }
}
