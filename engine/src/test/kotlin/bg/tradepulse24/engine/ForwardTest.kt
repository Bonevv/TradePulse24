package bg.tradepulse24.engine

import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.sqrt

/** Проверката „от теста насам“ (Forward): сделките след края на теста, пазенето им, шансът и препоръката по тях. */
class ForwardTest {
    companion object {
        lateinit var engine: SignalEngine
        val catalog = Catalog.load()

        @BeforeClass @JvmStatic fun start() = runBlocking { engine = SignalEngine.create() }

        @AfterClass @JvmStatic fun stop() = engine.close()
    }

    private fun near(expected: Double, actual: Double, eps: Double = 1e-9) = assertEquals(expected, actual, eps)

    private fun entry(id: String, pair: String = "EURUSD", sharpe: Double = 0.15, n: Int = 100, version: Int = 1, provisional: Boolean = false, win: Double = 50.0) =
        CatalogEntry(id, id, "H1", "day", id, version = version, provisional = provisional,
            pairs = listOf(PairEval(pair, trades = n, avgR = 1.0, tStat = sqrt(n.toDouble()), stressR = sharpe, winRate = win)))

    /** [сигнал, изход, посока, R, R при стрес] — като от TP.forward. */
    private fun raw(t: Long, r: Double) = listOf(t.toDouble(), (t + 3600).toDouble(), 1.0, r, r - 0.05)

    @Test fun mergeKeepsOlderTradesAndReplacesTheRest() {
        val cat = Catalog(dataEnd = 100_000, entries = listOf(entry("a")))
        val start = Forward.start(100_000)
        assertEquals("краят на последната 15-минутна свещ от теста", 100_900L, start)
        var book = Forward.forCatalog(ForwardBook(), cat)
        assertEquals(ForwardBook(since = 100_000), book)
        // Първа проверка: сигнал при затварянето на последната свещ от теста е бил в теста — не се брои; след нея — да.
        book = Forward.merge(book, ForwardRun(results = listOf(ForwardResult("a|EURUSD", from = 50_000, last = 200_000,
            trades = listOf(raw(start, 1.0), raw(start + 900, 0.5), raw(150_000, -1.0))))), cat)
        assertEquals(listOf(start + 900, 150_000L), book.combos["a|EURUSD"]!!.trades.map { it.t })
        // Следващата: свещите в телефона вече започват по-късно (индикаторите „загряват“ до from = 140 000) — по-старите сделки
        // остават от предишната проверка; от from нататък важат новите (поправена свещ: −1R → −0,8R) и идва нова сделка.
        book = Forward.merge(book, ForwardRun(results = listOf(ForwardResult("a|EURUSD", from = 140_000, last = 300_000,
            trades = listOf(raw(150_000, -0.8), raw(250_000, 2.0)))), errors = listOf("e1", "e2", "e3", "e4")), cat)
        val c = book.combos["a|EURUSD"]!!
        assertEquals(listOf(start + 900, 150_000L, 250_000L), c.trades.map { it.t })
        assertEquals(listOf(0.5, -0.8, 2.0), c.trades.map { it.r })
        assertEquals(300_000L, c.checked)
        assertEquals(listOf("e1", "e2", "e3", "e4"), book.errors)
        // Грешките от частите на една обиколка се събират (до 5).
        assertEquals(listOf("e1", "e2", "e3", "e4", "e5"), Forward.merge(book, ForwardRun(errors = listOf("e4", "e5", "e6")), cat).errors)
        val status = Forward.status(book.copy(queue = listOf("x", "y"), doneAt = 7))
        assertEquals(Forward.Status(7, 0, 2, 1, 3, listOf("e1", "e2", "e3", "e4")), status)
        val st = Forward.stats(c)
        assertEquals(3, st.n)
        assertEquals(2, st.wins)
        near(1.7 / 3, st.avgR!!)
        near(1.55 / 3, st.avgStress!!)
        near(1.7, st.totalR)
        // Без резултат за комбинацията (напр. няма свещи) — пазят се досегашните.
        assertEquals(c, Forward.merge(book, ForwardRun(), cat).combos["a|EURUSD"])
        // Същият каталог — нищо не се мени; нова версия на правилата — сделките ѝ отначало; друг край на теста — всичко отначало.
        assertSame(book, Forward.forCatalog(book, cat))
        assertTrue(Forward.forCatalog(book, cat.copy(entries = listOf(entry("a", version = 2)))).combos.isEmpty())
        assertEquals(ForwardBook(since = 500_000), Forward.forCatalog(book, cat.copy(dataEnd = 500_000)))
        // С новата версия старите сделки не се смесват с новите, дори ако проверката ги върне след from.
        val v2 = cat.copy(entries = listOf(entry("a", version = 2)))
        val fresh = Forward.merge(book, ForwardRun(results = listOf(ForwardResult("a|EURUSD", from = 140_000, last = 300_000, trades = listOf(raw(260_000, 1.0))))), v2)
        assertEquals(listOf(260_000L), fresh.combos["a|EURUSD"]!!.trades.map { it.t })
        assertEquals(2, fresh.combos["a|EURUSD"]!!.version)
    }

    @Test fun savedAndOncePerDay() {
        val dir = Files.createTempDirectory("fwd").toFile()
        val f = File(dir, "forward.json")
        assertEquals("още няма файл", ForwardBook(), Forward.load(f))
        val book = ForwardBook(since = 5, combos = mapOf("a|EURUSD" to FwdCombo(listOf(FwdTrade(10, 20, -1, 1.5, 1.4)), 30, 2)),
            queue = listOf("b-H1"), passAt = 1_790_000_000, doneAt = 1_789_000_000, announced = mapOf("all" to listOf("a|EURUSD")), errors = listOf("x"))
        Forward.save(f, book)
        assertEquals(book, Forward.load(f))
        f.writeText("{повреден")
        assertEquals(ForwardBook(), Forward.load(f))
        // Нова обиколка веднъж на ден и само когато предишната е свършила.
        val b = ForwardBook(since = 1, passAt = 1_790_000_000)
        assertFalse(Forward.due(b, 1_790_000_000 + Forward.EVERY - 1))
        assertTrue(Forward.due(b, 1_790_000_000 + Forward.EVERY))
        assertFalse("текущата още не е свършила", Forward.due(b.copy(queue = listOf("x")), 1_800_000_000))
        assertTrue("първата", Forward.due(ForwardBook(), 1_790_000_000))
        dir.deleteRecursively()
    }

    @Test fun lines() {
        assertEquals("още няма сделки след теста", Forward.line(null))
        assertEquals("още няма сделки след теста", Forward.line(Forward.Stats(0, null, null, 0.0, 0, 5)))
        assertEquals("1 сделка след теста, средно +0,2R", Forward.line(Forward.Stats(1, 0.25, 0.2, 0.25, 1, 0)))
        assertEquals("12 сделки след теста, средно −0,15R", Forward.line(Forward.Stats(12, -0.1, -0.15, -1.2, 5, 0)))
    }

    @Test fun announcesWhenTheRecommendationChanges() {
        // Като в OddsTest.forwardDecidesTheRecommendation: по теста e1 69,6%, g1 71,9%, предварителната p1 99,5%.
        val noise = (1..20).map { entry("n$it", "NZDUSD", -0.25 + it * 0.01, n = 400, win = 30.0 + it) }
        val base = Catalog(dataEnd = 1000, approved = listOf("e1|EURUSD", "g1|GBPUSD", "p1|USDJPY"),
            entries = listOf(entry("e1", "EURUSD", 0.2), entry("g1", "GBPUSD", 0.21, win = 41.0), entry("p1", "USDJPY", 0.5, provisional = true)) + noise)
        val before = base.recommended()
        assertEquals(listOf("g1|GBPUSD", "e1|EURUSD"), before)
        fun trades(n: Int, r: Double) = (1..n).map { FwdTrade(2000L + it * 3600, 2000L + it * 3600 + 1800, 1, r + 0.05, r) }
        val fwd = ForwardBook(since = 1000, combos = mapOf("p1|USDJPY" to FwdCombo(trades(30, 0.4), 9_999_999),
            "g1|GBPUSD" to FwdCombo(trades(25, -0.8), 9_999_999)), doneAt = 9_999_999)
        // Предварителната: 30 сделки след теста на плюс, но шансът ѝ вече е само по тях (без теста) — още под 65%, не влиза.
        assertEquals(listOf("e1|EURUSD"), base.withForward(fwd).recommended())
        // С проверката назад (200 сделки средно +0,3R) — потвърдена и с висок шанс.
        val c = base.withForward(fwd).withBackward(BackBook(since = 1000, combos = mapOf("p1|USDJPY" to BackStats(200, 70.0, 60.0, 120, 100, 900))))
        val after = c.recommended()
        assertEquals(listOf("p1|USDJPY", "e1|EURUSD"), after)
        val a = Forward.change(before, after, c, true, 5000)!!
        assertEquals("strategies", a.kind)
        assertEquals("Препоръчаните стратегии се промениха", a.title)
        assertEquals("Препоръчаните стратегии се промениха: 1 нова и 1 махната.", a.speech)
        assertTrue(a.notify && !a.speak)
        val lines = a.body.lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0], lines[0].startsWith("➕ p1 (") && lines[0].endsWith(" · H1) — потвърди се: 230 сделки извън теста (назад 200, след теста 30), средно +0,31R"))
        assertTrue(lines[1], lines[1].startsWith("➖ g1 (") && lines[1].endsWith(" — по-слаба след теста: 25 сделки след теста, средно −0,8R"))
        assertEquals("Следиш препоръчаните — сигналите идват по новия списък.", lines[2])
        // Другите причини: изместена от по-доходна, шансът падна, вече я няма; свой избор — съвет как да го смениш.
        val b = Forward.change(listOf("e1|EURUSD", "n1|NZDUSD", "old-H1|EURUSD"), listOf("p1|USDJPY"), c, false, 6000)!!.body.lines()
        assertTrue(b[1], b[1].startsWith("➖ e1 (") && b[1].endsWith(" — изместена от по-доходна"))
        assertTrue(b[2], b[2].endsWith(" — шансът падна под 65%"))
        assertTrue(b[3], b[3].startsWith("➖ old-H1 (") && b[3].endsWith(") — вече я няма в каталога") && !b[3].contains(" · )"))
        assertEquals("Следиш свой избор — смени го в Настройки → Стратегии, ако искаш.", b.last())
        // Влиза без потвърждение (не е предварителна) — с шанса си.
        val plain = Forward.change(emptyList(), listOf("e1|EURUSD"), c, true, 7000)!!.body.lines()
        assertTrue(plain[0], plain[0].endsWith(" — по-доходна сега · шанс 69%"))
        // Предварителната, която след още сделки вече не е на плюс, излиза с тази причина (не „изместена“).
        val lost = base.withForward(ForwardBook(since = 1000, combos = mapOf("p1|USDJPY" to FwdCombo(trades(40, -0.05), 9_999_999)), doneAt = 9_999_999))
        assertEquals(Forward.State.UNCONFIRMED, lost.forwardState("p1|USDJPY"))
        assertFalse(lost.recommended().contains("p1|USDJPY"))
        val gone = Forward.change(listOf("p1|USDJPY"), lost.recommended(), lost, true, 7500)!!.body.lines()
        assertTrue(gone.toString(), gone.any { it.startsWith("➖ p1 (") && it.endsWith(" — предварителна, вече не е потвърдена: 40 сделки след теста, средно −0,05R") })
        assertNull("без промяна — без известие", Forward.change(after, after.reversed(), c, true, 8000))
    }

    @Test fun forwardOnSeedHistory() = runBlocking {
        val dir = Files.createTempDirectory("fwd").toFile()
        val store = PriceStore(dir)
        val end = store.bars("EURUSD", "M15").last().time
        val now = end + 900
        // Все едно тестът е свършил 45 дни по-рано: сделките от последните 45 дни на началната история са „след теста“.
        val cat = catalog.copy(dataEnd = end - 45 * 86400)
        val pool = Forward.pool(cat, emptyList())
        assertEquals(cat.ranked().map { it.substringBefore('|') }.toSet(), pool.keys)
        var t = System.currentTimeMillis()
        val run = engine.forward(now, store, pool, Forward.start(cat.dataEnd))
        val ms = System.currentTimeMillis() - t
        assertEquals(emptyList<String>(), run.errors)
        assertEquals(pool.values.sumOf { it.size }, run.results.size)
        for (r in run.results) assertTrue(r.key, r.from < cat.dataEnd && r.last in cat.dataEnd..now)
        val book = Forward.merge(Forward.forCatalog(ForwardBook(), cat), run, cat)
        val trades = book.combos.values.flatMap { it.trades }
        assertTrue("има сделки след „теста“", trades.size > 20)
        for ((key, c) in book.combos) for (x in c.trades)
            assertTrue("$key $x", x.t > Forward.start(cat.dataEnd) && x.x >= x.t && x.x <= now && (x.d == 1 || x.d == -1) && x.s <= x.r)
        // Същите свещи — същият резултат.
        t = System.currentTimeMillis()
        val again = engine.forward(now, store, pool, Forward.start(cat.dataEnd))
        assertEquals(run.results, again.results)
        val withFwd = cat.withForward(book.copy(doneAt = now))
        val changed = withFwd.ranked().count { withFwd.chance(it)!!.edge != cat.chance(it)!!.edge }
        assertTrue("шансът отчита сделките след теста", changed > 0)
        println("Проверка занапред: ${pool.size} стратегии, ${run.results.size} комбинации, ${trades.size} сделки за $ms ms (втори път ${System.currentTimeMillis() - t} ms); " +
            "шансът се промени на $changed; препоръчани преди ${cat.recommended()} · след ${withFwd.recommended()}")
        for (k in cat.recommended()) println("  $k: ${Forward.line(withFwd.forwardOf(k))} · ${withFwd.forwardState(k)}")
        // Сигнал след края на свещите — няма сделки; непозната стратегия — грешка.
        val none = engine.forward(now, store, pool.entries.take(3).associate { it.key to it.value }, now)
        assertTrue(none.results.all { it.trades.isEmpty() })
        assertEquals(listOf("Няма стратегия няма-H1"), engine.forward(now, store, mapOf("няма-H1" to listOf("EURUSD")), 0).errors)
        dir.deleteRecursively(); Unit
    }
}
