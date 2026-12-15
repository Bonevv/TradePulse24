package bg.tradepulse24.engine

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.sqrt

/** Версия 10: как се управлява сделката, кръстосаните двойки от основните и препоръката като портфейл. */
class V10Test {
    companion object {
        lateinit var engine: SignalEngine

        @BeforeClass @JvmStatic fun start() = runBlocking { engine = SignalEngine.create() }
        @AfterClass @JvmStatic fun stop() = engine.close()
    }

    private val now = 1_796_821_800L

    private fun pending(dir: Int, entry: Double, stop: Double, tp1: Double?, tp2: Double? = null, pair: String = "EURUSD", tf: String = "H1", manage: Manage) =
        Signal("s-$pair-$dir", "x-$tf", "X", pair, pair, tf, if (tf == "H4") "4 часа" else "1 час", status = "pending", signalTime = now - 3600,
            validUntil = now + 3 * 3600, orders = listOf(Order(dir, "stop", entry, stop, tp1, tp2)), manage = manage)

    private fun texts(lines: List<Management.Line>) = lines.map { it.full }

    // ——— План за управление ———

    @Test fun fixedStopAndTarget() {
        val m = Manage(stop = "fixed", parts = listOf(listOf(1.0, 2.0)), closeAt = 22 * 60, maxBars = 14, bar = "1 час")
        val s = pending(1, 1.1000, 1.0950, 1.1100, manage = m)
        val lines = texts(Management.lines(s, Management.levels(s), now, be1 = -0.03))
        assertEquals(listOf(
            "🛡 Стоп 1,095 — фиксиран: стратегията не го мести, не го мести и ти.",
            "🎯 Цел 1,11 (+2R) — фиксирана: сложи я при брокера и не я мести.",
            "⏰ Ако още е отворена — затвори до 22:00 (по София).",
            "💡 Стоп на входа при +1R (1,105)? В теста — по-лошо: −0,03R на сделка. Стратегията печели, като държи стопа на място.",
        ), lines)
        // По-добре / без разлика — по желание, с уговорката, че не е проверено отделно.
        assertTrue(Management.lines(s, Management.levels(s), now, be1 = 0.04).last().text.contains("дава +0,04R на сделка — по желание. Не е част от проверената стратегия"))
        assertTrue(Management.lines(s, Management.levels(s), now, be1 = 0.005).last().text.contains("не променя резултата"))
        assertEquals("🧭 Стоп фиксиран · цел 2R · затваря до 22:00", Management.short(s))
    }

    @Test fun splitTargetsMoveTheStopAfterTheFirst() {
        val m = Manage(stop = "tp1", afterFirst = true, parts = listOf(listOf(0.5, 1.0), listOf(0.5, 2.0)), closeAt = 23 * 60, maxBars = 14, bar = "1 час")
        val s = pending(-1, 1.2500, 1.2550, 1.2450, 1.2400, pair = "GBPUSD", manage = m)
        val lines = texts(Management.lines(s, Management.levels(s), now, be1 = 0.2))
        assertEquals("🛡 Стоп 1,255. След Цел 1 — на входа (1,25).", lines[0])
        assertEquals("🎯 Цел 1 1,245 (+1R) — затвори половината и премести стопа на входа.", lines[1])
        assertEquals("🎯 Цел 2 1,24 (+2R) — останалото. Целите са фиксирани: при брокера сложи Цел 2, а при Цел 1 ще ти кажа.", lines[2])
        assertEquals("⏰ Ако още е отворена — затвори до 23:00 (по София).", lines[3])
        assertTrue("сравнението с +1R е само при фиксиран стоп", lines.none { it.startsWith("💡") })
        // Две поръчки в двете посоки: без цени — в R.
        val both = s.copy(orders = listOf(Order(1, "stop", 1.26, 1.25, 1.27, 1.28), Order(-1, "stop", 1.25, 1.26, 1.24, 1.23)))
        val r = texts(Management.lines(both, Management.levels(both, 0), now))
        assertEquals("🛡 Стопът. След Цел 1 — на входа.", r[0])
        assertEquals("🎯 Цел 1 при +1R — затвори половината и премести стопа на входа; Цел 2 при +2R — останалото. Фиксирани.", r[1])
    }

    @Test fun trailingStopOnAnOpenTrade() {
        val m = Manage(stop = "trail", trailR = 1.0, parts = listOf(listOf(1.0, null)), bar = "4 часа", maxBars = 30)
        val s = Signal("g", "x-H4", "X", "XAUUSD", "XAU/USD", "H4", "4 часа", "swing", "open", signalTime = now - 8 * 3600, dir = -1, fillPrice = 2000.0,
            fillTime = now - 4 * 3600, stop = 2004.0, stop0 = 2010.0, manage = m.copy(deadline = now + 3 * 86400))
        val lines = texts(Management.lines(s, Management.levels(s), now))
        assertEquals("🛡 Стоп 2010, после плъзгащ: в края на всяка свещ (4 часа) — на 100 п. от най-добрата цена досега. " +
            "На входа е, когато цената стигне 1990 (+1R); след това е на печалба.", lines[0])
        assertEquals("🛡 Сега стопът е 2004 (при стопа загубата е −0,4R вместо −1R).", lines[1])
        assertEquals("🎯 Без фиксирана цел — не слагай цел при брокера: изходът е от плъзгащия стоп.", lines[2])
        assertTrue(lines[3], lines[3].startsWith("⏳ Най-късно до ") && lines[3].endsWith("(30 свещи от входа) — тогава затвори."))
        // Стопът вече на печалба.
        val locked = texts(Management.lines(s.copy(stop = 1995.0), Management.levels(s.copy(stop = 1995.0)), now))
        assertEquals("🛡 Сега стопът е 1995 (заключва +0,5R).", locked[1])
        val even = texts(Management.lines(s.copy(stop = 2000.0), Management.levels(s.copy(stop = 2000.0)), now))
        assertEquals("🛡 Сега стопът е 2000 (на входа — сделката вече не може да е на загуба).", even[1])
        assertEquals("🧭 Плъзгащ стоп · без цел", Management.short(s))
    }

    @Test fun stopAlongALineAndExitByRule() {
        val m = Manage(stop = "line", lineBuy = "линията на Supertrend (10, 3)", lineSell = "линията на Supertrend (10, 3)",
            parts = listOf(listOf(1.0, null)), exitsBuy = listOf("Supertrend обърне надолу"), exitsSell = listOf("Supertrend обърне нагоре"), bar = "1 час", maxBars = 200)
        val s = pending(1, 150.20, 149.80, null, pair = "USDJPY", manage = m)
        val lines = texts(Management.lines(s, Management.levels(s), now))
        assertEquals(listOf(
            "🛡 Стоп 149,8 = линията на Supertrend (10, 3). В края на всяка свещ (1 час) се мести с линията — само към печалбата.",
            "🎯 Без фиксирана цел — не слагай цел при брокера: изходът е по правилото долу.",
            "🚪 Изход, когато Supertrend обърне надолу — гледа се при затваряне на свещ (1 час). Ще ти кажа.",
        ), lines)
        assertEquals("🧭 Стопът следва линия · без цел — изход по правило", Management.short(s))
    }

    @Test fun breakEvenByAtrAndByRule() {
        val be = Manage(stop = "be", beAtr = 0.0020, beOffset = 0.0, parts = listOf(listOf(1.0, 2.0)), bar = "1 час", maxBars = 14)
        val s = pending(1, 1.1000, 1.0950, 1.1100, manage = be)
        assertEquals("🛡 Стоп 1,095 → на входа (1,1), когато цената стигне 1,102.", Management.lines(s, Management.levels(s), now)[0].full)
        assertEquals(1.1020, Management.beTrigger(be, Management.levels(s))!!, 1e-9)
        // По R и при затваряне на свещ (правилото на Елдер): цената е от риска.
        val rule = Manage(stop = "rule", beR = 1.0, beClose = true, rule = "После пази половината от най-голямата печалба (по затварянията).", bar = "1 ден")
        val r = pending(-1, 1.3000, 1.3100, null, pair = "USDCAD", tf = "D1", manage = rule)
        assertEquals("🛡 Стоп 1,31. Когато свещ затвори под 1,29 (+1R), стопът отива на входа. После пази половината от най-голямата печалба (по затварянията).",
            Management.lines(r, Management.levels(r), now)[0].full)
        // В сделката без срок до 60 свещи — не се казва срок.
        val pendingDay = texts(Management.lines(s.copy(manage = be.copy(maxBars = 200)), Management.levels(s), now))
        assertTrue(pendingDay.none { it.startsWith("⏳") })
        val pendingH1 = texts(Management.lines(s, Management.levels(s), now))
        assertTrue(pendingH1.toString(), pendingH1.any { it == "⏳ Най-късно 14 свещи след входа (~14 ч) — тогава затвори." })
    }

    // ——— Часът на затваряне: от описанието на двигателя, не от текста ———

    @Test fun closingHourComesFromTheEngine() {
        val text = listOf("При дневна графика: затваряне до 22:00")
        val day = pending(1, 1.1, 1.09, 1.12, manage = Manage(closeAt = 23 * 60)).copy(exitRules = text)
        assertEquals(23 * 60, Entry.closeAt(day))
        assertEquals("23:00", Entry.closeLabel(day))
        assertEquals(23, Entry.closeHour(day))
        // Суинг преработка с текста „При дневна графика…“: стратегията на 4 часа не затваря в 22:00 (старата грешка).
        val swing = pending(1, 1.1, 1.09, 1.12, tf = "H4", manage = Manage(closeAt = null, maxBars = 30)).copy(exitRules = text, style = "swing")
        assertNull(Entry.closeAt(swing))
        assertNull(Entry.closeLabel(swing))
        // Стар сигнал без описание — по текста, както досега.
        val old = pending(1, 1.1, 1.09, 1.12, manage = Manage()).copy(manage = null, exitRules = text)
        assertEquals(22 * 60, Entry.closeAt(old))
        // M15 на сайта: затваря в края на свещта, която започва в 22:00 → 22:15.
        val m15 = pending(1, 1.1, 1.09, 1.12, tf = "M15", manage = Manage(closeAt = 22 * 60 + 15))
        assertEquals("22:15", Entry.closeLabel(m15))
    }

    @Test fun everySignalFromTheEngineHasAPlan() = runBlocking {
        val dir = Files.createTempDirectory("tp").toFile()
        val store = PriceStore(dir)
        val catalog = Catalog.load()
        val items = catalog.items(catalog.approved)
        val at = store.bars("EURUSD", "M15").last().time + 900
        val run = engine.run(at, store, items)
        assertEquals(emptyList<String>(), run.errors)
        assertTrue(run.signals.isNotEmpty())
        val kinds = HashSet<String>()
        for (s in run.signals) {
            assertNotNull(s.id, s.manage)
            val m = s.manage!!
            kinds.add(m.stop)
            val side = if (s.direction != 0) s.direction else s.orders.firstOrNull()?.dir ?: 1
            val lines = Management.lines(s, Management.levels(s, side), at)
            assertTrue(s.id, lines.first().icon == "🛡" && lines.any { it.icon == "🎯" })
            assertNotNull(s.id, Management.short(s))
            // Дневните затварят в часа от описанието; суинг — никога по час.
            if (s.style == "swing") assertNull(s.id, m.closeAt)
            if (s.tf == "H4" || s.tf == "D1") assertNull(s.id, Entry.closeAt(s))
        }
        println("Видове стоп в сигналите: $kinds")
        dir.deleteRecursively(); Unit
    }

    // ——— Кръстосаните двойки ———

    @Test fun crossRecipesMatchTheEngine() = runBlocking {
        val info = JSON.parseToJsonElement(engine.info()).jsonObject
        val js = info["crosses"]!!.jsonObject.mapValues { (_, v) -> v.jsonArray.map { leg -> leg.jsonArray[0].jsonPrimitive.content to leg.jsonArray[1].jsonPrimitive.int } }
        assertEquals(Crosses.LEGS, js)
        val pairs = info["pairs"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue(pairs.containsAll(Crosses.LEGS.keys))
        for (pair in Crosses.LEGS.keys) {
            val inst = Instruments.get(pair)!!
            assertTrue(pair, inst.synthetic && inst.signals && !inst.core)
            assertTrue("модел на разходите за $pair", BrokerCosts.MODEL.containsKey(pair))
            assertTrue(pair, inst in Instruments.SIGNALS)
        }
        assertEquals(14, Instruments.SIGNALS.size)
        assertEquals("EUR/USD × USD/JPY", Crosses.recipe("EURJPY"))
        assertEquals("EUR/USD ÷ GBP/USD", Crosses.recipe("EURGBP"))
        assertEquals(setOf("EURUSD", "USDJPY", "XAUUSD", "GBPUSD"), Crosses.sources(listOf("EURJPY", "XAUUSD", "EURGBP")))
    }

    @Test fun crossBarsAndQuotes() {
        // EUR/GBP = EUR/USD ÷ GBP/USD: най-високото възможно = връх ÷ дъно, най-ниското = дъно ÷ връх; свещта е по средата до откриване/затваряне.
        val eu = listOf(bar(0, 1.1000, 1.1050, 1.0950, 1.1020), bar(3600, 1.1020, 1.1030, 1.1000, 1.1010))
        val gu = listOf(bar(0, 1.2500, 1.2560, 1.2480, 1.2520), bar(7200, 1.2520, 1.2530, 1.2510, 1.2515))
        val x = Crosses.bars("EURGBP", eu, gu)
        assertEquals("само общите времена", 1, x.size)
        val o = 1.1000 / 1.2500
        val c = 1.1020 / 1.2520
        val hi = 1.1050 / 1.2480
        val lo = 1.0950 / 1.2560
        assertEquals(Bars.round(o, 5), x[0][1], 1e-12)
        assertEquals(Bars.round(c, 5), x[0][4], 1e-12)
        assertEquals(Bars.round((hi + maxOf(Bars.round(o, 5), Bars.round(c, 5))) / 2, 5), x[0][2], 1e-12)
        assertEquals(Bars.round((lo + minOf(Bars.round(o, 5), Bars.round(c, 5))) / 2, 5), x[0][3], 1e-12)
        assertTrue(x[0][2] >= maxOf(x[0][1], x[0][4]) && x[0][3] <= minOf(x[0][1], x[0][4]))
        // Цената сега — от основните; времето е по-старото.
        val quotes = mapOf("EURUSD" to Quote(1.1, 1000, "Tiingo"), "USDJPY" to Quote(150.0, 900, "Tiingo"))
        assertEquals(Quote(165.0, 900, Crosses.SOURCE), Crosses.quote("EURJPY", quotes))
        assertNull(Crosses.quote("EURGBP", quotes))
        // Истинската цена (тегли се за моя сделка) остава, ако е поне толкова нова; иначе — сметнатата.
        assertEquals(Quote(165.1, 950, "OANDA"), Crosses.withQuotes(quotes + ("EURJPY" to Quote(165.1, 950, "OANDA")))["EURJPY"])
        assertEquals(Quote(165.0, 900, Crosses.SOURCE), Crosses.withQuotes(quotes + ("EURJPY" to Quote(165.1, 800, "OANDA")))["EURJPY"])
        assertEquals(Quote(165.0, 900, Crosses.SOURCE), Crosses.withQuotes(quotes + ("EURJPY" to Quote(164.0, 999, Crosses.SOURCE)))["EURJPY"])
    }

    @Test fun storeGivesCrossBarsFromTheLegs() {
        val dir = Files.createTempDirectory("tp").toFile()
        val store = PriceStore(dir)
        val eu = store.raw("EURUSD", Bars.H1)
        val uj = store.raw("USDJPY", Bars.H1)
        assertTrue(store.has("EURJPY", Bars.H1))
        assertFalse("без празен файл", File(dir, "prices/EURJPY_H1.json").exists())
        val synth = store.bars("EURJPY", Bars.H1)
        assertEquals(Crosses.bars("EURJPY", eu, uj).size, synth.size)
        assertTrue(synth.size > 1000)
        assertFalse("четенето не създава файл", File(dir, "prices/EURJPY_H1.json").exists())
        // Истинските свещи (от моя сделка) — само ако стигат поне до същото време.
        val stale = synth.take(10).map { it.copyOf() }
        store.save("EURJPY", Bars.H1, stale)
        assertEquals(synth.last().time, store.bars("EURJPY", Bars.H1).last().time)
        assertEquals(10, store.raw("EURJPY", Bars.H1).size)
        val fresh = synth.map { b -> b.copyOf().also { it[4] = it[4] + 0.001 } }
        store.save("EURJPY", Bars.H1, fresh)
        assertEquals(fresh.last()[4], store.bars("EURJPY", Bars.H1).last()[4], 1e-9)
        dir.deleteRecursively()
    }

    @Test fun engineBuildsTheCrossFromTheLegsLikeKotlin() = runBlocking {
        val dir = Files.createTempDirectory("tp").toFile()
        val store = PriceStore(dir)
        val at = store.bars("EURUSD", "M15").last().time + 900
        val chart = engine.chart(at, store, "lib_ema_9_21-H1", "EURJPY", 120)
        assertNull(chart.error)
        assertEquals(120, chart.bars.size)
        assertEquals("без отделни цени за EUR/JPY", false, File(dir, "prices/EURJPY_H1.json").exists())
        val mine = store.bars("EURJPY", Bars.H1).associateBy { it.time }
        var same = 0
        for (b in chart.bars) {
            val k = mine[b[0].toLong()] ?: continue
            for (i in 1..4) assertEquals("${b[0].toLong()} [$i]", k[i], b[i], 1e-9)
            same++
        }
        assertTrue("същите свещи като в Kotlin ($same)", same >= 100)
        dir.deleteRecursively(); Unit
    }

    @Test fun backwardUsesTheLegsHistory() {
        val until = 1_700_000_000L
        val book = BackBook(pairs = mapOf(
            "EURUSD" to PastPair(until, earliest = 1_450_000_000, done = true, sources = listOf("Twelve Data")),
            "USDJPY" to PastPair(until, earliest = 1_500_000_000, done = false, sources = listOf("OANDA")),
        ))
        val pool = mapOf("EURJPY" to listOf("a-H1", "b-H4"), "EURUSD" to listOf("c-H1"))
        val p = Backward.past(book, "EURJPY")!!
        assertFalse(p.done)
        assertEquals(1_500_000_000, p.earliest)
        assertEquals(listOf("Twelve Data", "OANDA"), p.sources)
        assertEquals(mapOf("EURUSD" to 3, "USDJPY" to 2), Backward.downloads(pool))
        assertEquals(listOf("c-H1|EURUSD"), Backward.todo(book, pool))
        assertFalse(Backward.complete(book, pool))
        val ready = book.copy(pairs = book.pairs + ("USDJPY" to book.pairs["USDJPY"]!!.copy(done = true)))
        assertEquals(setOf("a-H1|EURJPY", "b-H4|EURJPY", "c-H1|EURUSD"), Backward.todo(ready, pool).toSet())
        assertNull("без история за едната основна", Backward.past(BackBook(pairs = mapOf("EURUSD" to book.pairs["EURUSD"]!!)), "EURJPY"))
        val status = Backward.status(ready.copy(combos = mapOf("a-H1|EURJPY" to BackStats(5))), pool)
        assertEquals(2, status.pairs)
        assertEquals(2, status.ready)
        assertEquals(1, status.done)
    }

    // ——— Препоръката като портфейл ———

    /** Комбинация с „Шарп на сделка“ = sharpe (средно 1R, t = √n → разсейване 1R). */
    private fun pe(pair: String, n: Int, sharpe: Double, allowed: Boolean = true) =
        PairEval(pair, trades = n, avgR = 1.0, tStat = sqrt(n.toDouble()), stressR = sharpe, winRate = 50.0 + sharpe, allowed = allowed)

    private fun entry(id: String, tf: String, vararg p: PairEval) =
        CatalogEntry(id, id, tf, if (tf == "H4" || tf == "D1") "swing" else "day", id, pairs = p.toList())

    private fun corr(a: String, b: String, r: Double) = JsonArray(listOf(JsonPrimitive(a), JsonPrimitive(b), JsonPrimitive(r)))

    @Test fun recommendationSkipsNearDuplicates() {
        val noise = (1..30).map { entry("n$it", "H1", pe("NZDUSD", 300, -0.2 + it * 0.005)) }
        val base = Catalog(dataEnd = 1000, history = mapOf("USDJPY" to mapOf("H1" to listOf(0L, (24 * 30.44 * 86400).toLong())),
            "EURUSD" to mapOf("H1" to listOf(0L, (24 * 30.44 * 86400).toLong()))),
            approved = listOf("a-H1|USDJPY", "b-H1|USDJPY", "c-H1|EURUSD"),
            entries = noise + listOf(entry("a-H1", "H1", pe("USDJPY", 600, 0.3)), entry("b-H1", "H1", pe("USDJPY", 500, 0.28)), entry("c-H1", "H1", pe("EURUSD", 400, 0.25))))
        assertEquals(setOf("a-H1|USDJPY", "b-H1|USDJPY", "c-H1|EURUSD"), base.recommended().toSet())
        val linked = base.copy(corr = listOf(corr("a-H1|USDJPY", "b-H1|USDJPY", 0.62), corr("a-H1|USDJPY", "c-H1|EURUSD", 0.31)))
        assertEquals(0.62, linked.corrOf("b-H1|USDJPY", "a-H1|USDJPY")!!, 1e-12)
        assertNull(linked.corrOf("b-H1|USDJPY", "c-H1|EURUSD"))
        assertEquals(listOf("a-H1|USDJPY", "c-H1|EURUSD"), linked.recommended())
        assertEquals("a-H1|USDJPY" to 0.62, linked.similar("b-H1|USDJPY", linked.recommended()))
        assertNull("0.31 е под прага", linked.similar("c-H1|EURUSD", listOf("a-H1|USDJPY")))
        // Причината е тази, с която подборът я прескочи (за „Стратегии“): същият залог като a, не „вече има 2 на USD/JPY“.
        val pick = linked.pick()
        assertEquals(linked.recommended(), pick.keys)
        assertEquals(Catalog.Skip(Catalog.Skip.SIMILAR, "a-H1|USDJPY", 0.62), pick.skipped["b-H1|USDJPY"])
        assertEquals(setOf("b-H1|USDJPY"), pick.skipped.keys)
    }

    /** В истинския каталог: „Парабола + 200 EMA“ на 4 часа по златото е прескочена заради корелацията с KAMA, не заради лимита на инструмента. */
    @Test fun realCatalogSkipsTheGoldTwin() {
        val c = Catalog.load()
        val pick = c.pick()
        val skip = pick.skipped["lib_psar_ema-H4|XAUUSD"]
        assertEquals(Catalog.Skip.SIMILAR, skip?.kind)
        assertEquals("research_kama-H4|XAUUSD", skip?.other)
        assertTrue((skip?.corr ?: 0.0) >= Odds.CORR)
        assertTrue("research_kama-H4|XAUUSD" in pick.keys)
        // Всяка препоръчана е под прага с всяка друга препоръчана.
        for (a in pick.keys) assertNull(a, c.similar(a, pick.keys))
    }

    @Test fun crossesHaveTheirOwnPrior() {
        val core = (1..30).map { entry("c$it", "H1", pe("EURUSD", 300, -0.1 + it * 0.004)) }
        val best = entry("best-H1", "H1", pe("USDJPY", 400, 0.2))
        val alone = Catalog(approved = listOf("best-H1|USDJPY"), entries = core + best)
        // Много по-слаби кръстосани не местят шанса на основните.
        val crosses = (1..40).map { entry("x$it", "H1", pe("EURJPY", 300, -0.4 + it * 0.002)) }
        val both = alone.copy(entries = core + best + crosses)
        assertEquals(alone.prior.mean, both.prior.mean, 1e-12)
        assertEquals(alone.chance("best-H1|USDJPY")!!.edge, both.chance("best-H1|USDJPY")!!.edge, 1e-12)
        assertTrue("кръстосаните се свиват към своето (по-ниско) средно", both.crossPrior.mean < both.prior.mean)
        assertEquals(40, both.crossPrior.tested)
        assertEquals(both.prior.tested + 40, both.tested)
        assertTrue(abs(both.priorFor("EURJPY").mean - both.crossPrior.mean) < 1e-12)
    }

    @Test fun catalogCrossesPassAllThreeCandles() {
        val c = Catalog.load()
        for (key in c.approved) {
            val (id, pair) = key.split('|')
            val e = c.eval(id, pair)!!
            if (!Crosses.isCross(pair)) continue
            assertNotNull(key, e.modes)
            val m = e.modes!!
            assertTrue("$key минава и с най-широката, и с най-тясната свещ", m["wide"]?.allowed == true && m["narrow"]?.allowed == true)
        }
        // Комбинациите на кръстосаните, които не издържат с другите свещи, не са одобрени.
        for (e in c.entries) for (p in e.pairs) if (p.status == "candle") assertFalse("${e.id}|${p.pair}", p.allowed)
        // Корелациите са между одобрени и от 0.3 нагоре.
        val approved = c.approved.toSet()
        for (row in c.corr) {
            assertTrue(row.toString(), row[0].jsonPrimitive.content in approved && row[1].jsonPrimitive.content in approved)
            assertTrue(row.toString(), row[2].jsonPrimitive.content.toDouble() in 0.3..1.0)
        }
        // „Стоп на входа при +1R“ — само при одобрените.
        for (e in c.entries) for (p in e.pairs) if (p.be1 != null) assertTrue("${e.id}|${p.pair}", p.allowed)
    }
}
