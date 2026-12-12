package bg.tradepulse24.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.sqrt

/** Версия 9: проверка назад, разходите при брокера, часовете за търговия и общата проверка на следените. */
class V9Test {
    private fun near(expected: Double, actual: Double, eps: Double = 1e-6) = assertEquals(expected, actual, eps)

    /** Комбинация с „Шарп на сделка“ = sharpe (средно 1R, t = √n → разсейване 1R). */
    private fun pe(pair: String, n: Int, sharpe: Double, pipR: Double? = null, hours: List<List<Double>>? = null, win: Double = 50.0) =
        PairEval(pair, trades = n, avgR = 1.0, tStat = sqrt(n.toDouble()), stressR = sharpe, winRate = win, pipR = pipR, hours = hours)

    private fun entry(id: String, tf: String, vararg p: PairEval, provisional: Boolean = false) =
        CatalogEntry(id, id, tf, if (tf == "H4" || tf == "D1") "swing" else "day", id, provisional = provisional, pairs = p.toList())

    // ——— Шансът: назад, предварителните, разходите ———

    @Test fun backwardTradesCountLikeForwardOnes() {
        val e = PairEval("EURUSD", trades = 100, avgR = 0.2, tStat = 2.0, stressR = 0.15)
        val prior = Odds.Prior(-0.1, 0.1, 500)
        val fwd = Odds.chance(e, prior, Forward.Stats(50, 0.25, 0.2, 12.5, 30, 0))!!
        val back = Odds.chance(e, prior, null, Odds.Sample(50, 10.0))!!
        near(fwd.edge, back.edge, 1e-12)
        near(fwd.r, back.r, 1e-12)
        assertEquals(50, back.back)
        assertEquals(0, back.forward)
        assertEquals(50, back.outside)
        // Двете заедно — като 100 сделки със средното им.
        val both = Odds.chance(e, prior, Forward.Stats(50, 0.25, 0.2, 12.5, 30, 0), Odds.Sample(50, -5.0))!!
        val pooled = Odds.chance(e, prior, null, Odds.Sample(100, 5.0))!!
        near(pooled.edge, both.edge, 1e-12)
        assertEquals(100, both.outside)
    }

    @Test fun provisionalIsJudgedOnlyOutsideTheTest() {
        val e = PairEval("XAUUSD", trades = 400, avgR = 0.5, tStat = 10.0, stressR = 0.45)
        val prior = Odds.Prior(-0.05, 0.06, 500)
        val tested = Odds.chance(e, prior, null, null, provisional = true)!!
        assertFalse(tested.fresh)
        assertTrue("по замърсения тест изглежда много добре", tested.edge > 0.99)
        // Под 30 сделки извън теста — още по теста (и не влиза в препоръката, виж Catalog.confirmed).
        val few = Odds.chance(e, prior, null, Odds.Sample(29, 5.8), provisional = true)!!
        assertFalse(few.fresh)
        // От 30 нататък — само общото средно + сделките извън теста: (−0,05/0,0036 + 30·0,2) / (1/0,0036 + 30).
        val fresh = Odds.chance(e, prior, null, Odds.Sample(30, 6.0), provisional = true)!!
        assertTrue(fresh.fresh)
        val w = 1 / 0.0036 + 30
        val mean = (-0.05 / 0.0036 + 30 * 0.2) / w
        near(Odds.phi(mean * sqrt(w)), fresh.edge)
        near(mean, fresh.r)
        assertTrue(fresh.edge < 0.5)
        // Тестът се помни за сравнението със сделките след теста (testR), но не влиза в шанса.
        near(tested.testR, fresh.testR, 1e-12)
        // Неотбелязаната като предварителна — тестът остава.
        assertFalse(Odds.chance(e, prior, null, Odds.Sample(30, 6.0))!!.fresh)
    }

    @Test fun brokerCostsOnlyMakeItStricter() {
        val e = PairEval("XAUUSD", trades = 200, avgR = 0.3, tStat = 3.0, stressR = 0.2)
        val prior = Odds.Prior(-0.05, 0.06, 500)
        val base = Odds.chance(e, prior)!!
        val worse = Odds.chance(e, prior, null, null, cost = 0.05)!!
        near(base.r - 0.05, worse.r, 1e-9)
        near(0.05, worse.cost, 1e-9)
        near(base.testR, worse.testR, 1e-12)
        assertTrue(worse.edge < base.edge)
        assertTrue(worse.after < base.after)
        // Отрицателен „разход“ не вдига шанса.
        near(base.edge, Odds.chance(e, prior, null, null, cost = -0.05)!!.edge, 1e-12)
    }

    @Test fun brokerCostInPips() {
        val price = mapOf("EURUSD" to 1.10, "XAUUSD" to 4000.0, "USDJPY" to 150.0)
        val px = { p: String -> price[p] }
        // 7 $ на лот: EUR/USD — 1 пипс = 10 $ → 0,7 пипса; злато — 1 пипс (0,10 $) × 100 унции = 10 $ → 0,7; USD/JPY — 1000 йени = 6,67 $ → 1,05.
        near(0.7, BrokerCosts.commissionPips("EURUSD", 7.0, px)!!)
        near(0.7, BrokerCosts.commissionPips("XAUUSD", 7.0, px)!!)
        near(1.05, BrokerCosts.commissionPips("USDJPY", 7.0, px)!!)
        assertNull("без цена за USD/JPY", BrokerCosts.commissionPips("USDJPY", 7.0) { null })
        // Злато: тестът допуска 6 пипса (двоен спред 3,0).
        assertEquals(0.0, BrokerCosts.extra("XAUUSD", BrokerCost(5.0, 0.0), px), 1e-12)
        near(1.7, BrokerCosts.extra("XAUUSD", BrokerCost(7.0, 7.0), px))
        assertEquals(0.0, BrokerCosts.extra("XAUUSD", null, px), 1e-12)
        assertEquals("тестът смята с 6,0 пипса (двоен спред)", BrokerCosts.line("XAUUSD", null, px))
        assertEquals("твоите 5,0 пипса · тестът смята с 6,0 — шансът не се мени", BrokerCosts.line("XAUUSD", BrokerCost(5.0), px))
        assertEquals("твоите 7,7 пипса · тестът смята с 6,0 — шансът се смята с 1,7 пипса повече", BrokerCosts.line("XAUUSD", BrokerCost(7.0, 7.0), px))
        // Моделните спредове са същите като в двигателя (fx-core.js).
        val js = Catalog::class.java.getResource("/js/fx-core.js")!!.readText()
        for ((pair, spread) in BrokerCosts.MODEL) {
            val m = Regex("""$pair: \{[^}]*spread: ([0-9.]+)""").find(js)
            assertEquals(pair, spread, m!!.groupValues[1].toDouble(), 1e-12)
        }
    }

    @Test fun costsAndHoursInTheCatalog() {
        // 24 часа: 10 сделки в 3 ч., 30 в 10 ч., 60 в 15 ч. (общо 100).
        val hours = List(24) { h -> when (h) { 3 -> listOf(10.0, 1.0); 10 -> listOf(30.0, 3.0); 15 -> listOf(60.0, 9.0); else -> listOf(0.0, 0.0) } }
        val noise = (1..20).map { entry("n$it", "H1", pe("NZDUSD", 400, -0.25 + it * 0.01, win = 30.0 + it)) }
        val day = entry("d", "H1", pe("XAUUSD", 100, 0.3, pipR = 0.01, hours = hours))
        val swing = entry("s", "H4", pe("XAUUSD", 100, 0.3, pipR = 0.01, hours = hours, win = 41.0))
        val base = Catalog(dataEnd = 1000, history = mapOf("XAUUSD" to mapOf("H1" to listOf(0L, (100 * 30.44 * 86400).toLong()))),
            approved = listOf("d|XAUUSD", "s|XAUUSD"), entries = listOf(day, swing) + noise)
        near(1.0, base.perMonth("d|XAUUSD")!!)
        assertNull("часовете не са зададени", base.share("d|XAUUSD"))
        val px = { _: String -> 4000.0 }
        // 9–18 ч.: 90 от 100 сигнала. Суинг — не се реже.
        val nine = base.withMine(Settings(hours = TradeHours(9, 18)), px)
        near(0.9, nine.share("d|XAUUSD")!!)
        assertNull(nine.share("s|XAUUSD"))
        near(0.9, nine.perMonthMine("d|XAUUSD")!!)
        near(nine.chance("d|XAUUSD")!!.r * 0.9, nine.monthlyR("d|XAUUSD")!!)
        assertEquals(90 to 0.1333333333, nine.inHours("d|XAUUSD")!!.let { it.first to Math.round(it.second!! * 1e10) / 1e10 })
        assertTrue(nine.eligible("d|XAUUSD"))
        // 0–5 ч.: само 10% — не се препоръчва.
        val night = base.withMine(Settings(hours = TradeHours(0, 5)), px)
        near(0.1, night.share("d|XAUUSD")!!)
        assertEquals("в часовете ти идват само 10% от сигналите ѝ", night.blocker("d|XAUUSD"))
        assertFalse(night.recommended().contains("d|XAUUSD"))
        assertTrue(night.recommended().contains("s|XAUUSD"))
        // През нощта: 22–10 ч. — 3 ч. (10) влиза, 10 ч. не.
        near(0.1, base.withMine(Settings(hours = TradeHours(22, 10)), px).share("d|XAUUSD")!!)
        // Разходи: злато 9 пипса спред → 3 над допуснатите 6 → 0,03R на сделка (pip_r 0,01).
        val costly = base.withMine(Settings(broker = mapOf("XAUUSD" to BrokerCost(9.0))), px)
        near(3.0, costly.extraPips["XAUUSD"]!!)
        near(base.chance("d|XAUUSD")!!.r - 0.03, costly.chance("d|XAUUSD")!!.r, 1e-9)
        near(0.03, costly.chance("d|XAUUSD")!!.cost, 1e-9)
        // Под допуснатото — нищо не се мени.
        val cheap = base.withMine(Settings(broker = mapOf("XAUUSD" to BrokerCost(2.0, 3.0))), px)
        assertTrue(cheap.extraPips.isEmpty())
        near(base.chance("d|XAUUSD")!!.edge, cheap.chance("d|XAUUSD")!!.edge, 1e-12)
    }

    @Test fun realCatalogWithCostlyGoldBroker() {
        val c = Catalog.load()
        // Всички двойки имат pip_r; часовете — точно одобрените, със сбор = сделките.
        for (e in c.entries) for (p in e.pairs) {
            if (p.trades > 0) assertTrue("${e.id}|${p.pair}", (p.pipR ?: 0.0) > 0)
            if (p.allowed) assertEquals("${e.id}|${p.pair}", p.trades.toDouble(), p.hours!!.sumOf { it[0] }, 1e-9)
            else assertNull(p.hours)
        }
        val px = { p: String -> if (p == "USDJPY") 150.0 else 1.0 }
        val costly = c.withMine(Settings(broker = mapOf("XAUUSD" to BrokerCost(12.0, 7.0))), px)
        var lower = 0
        for (k in c.ranked()) {
            val a = c.chance(k)!!
            val b = costly.chance(k)!!
            if (k.endsWith("|XAUUSD")) { assertTrue(k, b.edge <= a.edge); if (b.edge < a.edge - 1e-9) lower++ } else near(a.edge, b.edge, 1e-12)
        }
        assertTrue(lower > 10)
        println("Злато 12 + 7 \$: препоръката ${c.recommended()} → ${costly.recommended()}")
        // Часове 9–18: препоръката е по сигналите в тях.
        val nine = c.withMine(Settings(hours = TradeHours(9, 18)), px)
        for (k in nine.recommended()) assertTrue(k, (nine.share(k) ?: 1.0) >= TradeHours.MIN_SHARE)
        println("9–18 ч.: ${nine.recommended().map { "$it ${nine.share(it)?.let { s -> (s * 100).toInt() }}%" }}")
    }

    // ——— Общата проверка на следените ———

    @Test fun setCheckAddsUpTheSelection() {
        val noise = (1..20).map { entry("n$it", "H1", pe("NZDUSD", 400, -0.25 + it * 0.01, win = 30.0 + it)) }
        val base = Catalog(dataEnd = 1000, approved = listOf("a|EURUSD", "b|GBPUSD"),
            entries = listOf(entry("a", "H1", pe("EURUSD", 100, 0.2)), entry("b", "H1", pe("GBPUSD", 100, 0.2, win = 41.0))) + noise)
        fun trades(n: Int, r: Double) = (1..n).map { FwdTrade(2000L + it * 3600, 2000L + it * 3600 + 1800, 1, r, r) }
        assertNull(Forward.setCheck(base, listOf("a|EURUSD")))
        val ok = base.withForward(ForwardBook(1000, mapOf("a|EURUSD" to FwdCombo(trades(10, 0.3)), "b|GBPUSD" to FwdCombo(trades(10, 0.0)))))
        val ch = ok.setCheck()
        val ea = ok.chance("a|EURUSD")!!; val eb = ok.chance("b|GBPUSD")!!
        assertEquals(20, ch.n)
        assertEquals(2, ch.combos)
        near(3.0, ch.actual)
        near(10 * ea.testR + 10 * eb.testR, ch.expected)
        near(sqrt(10 * ea.sd * ea.sd + 10 * eb.sd * eb.sd), ch.sd)
        assertFalse(ch.alarm)
        assertEquals("Следените след теста: 20 сделки · общо +3,0R при очаквани ${if (ch.expected < 0) "−" else "+"}${Guide.num(Math.abs(ch.expected), 1)}R", ch.line)
        // 30 сделки средно −0,5R — поотделно по 15 (под прага за тревога на комбинация), заедно — ясно под очакваното.
        val bad = base.withForward(ForwardBook(1000, mapOf("a|EURUSD" to FwdCombo(trades(15, -0.5)), "b|GBPUSD" to FwdCombo(trades(15, -0.5)))))
        assertEquals(Forward.State.PENDING, bad.forwardState("a|EURUSD"))
        val alarm = bad.setCheck()
        assertTrue("z=${alarm.z}", alarm.alarm)
        val a = Forward.setAlarm(alarm, 1000, 5000)
        assertEquals("set-weaker:1000", a.key)
        assertTrue(a.notify && !a.speak)
        assertTrue(a.body, a.body.startsWith("Следените след теста: 30 сделки · общо −15,0R"))
    }

    private fun Catalog.setCheck() = Forward.setCheck(this, listOf("a|EURUSD", "b|GBPUSD"))!!

    // ——— Проверка назад ———

    private val TD = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** Twelve Data 1h: до 5000 свещи с край end_date от bars; по-стари няма — грешката им „No data is available…“. */
    private fun twelve(bars: List<Bar>, symbol: String = "XAU%2FUSD"): (String, String?) -> HttpResponse = { url, _ ->
        val end = Regex("end_date=([^&]+)").find(url)?.groupValues?.get(1)?.let { URLDecoder.decode(it, "UTF-8") }
        val until = end?.let { LocalDateTime.parse(it, TD).toEpochSecond(ZoneOffset.UTC) } ?: Long.MAX_VALUE
        val list = bars.filter { it.time <= until }.takeLast(5000)
        if (!url.contains("symbol=$symbol") || list.isEmpty()) HttpResponse(200, """{"code":400,"message":"No data is available on the specified dates. Try setting different start/end dates.","status":"error"}""")
        else HttpResponse(200, """{"meta":{},"values":[""" + list.reversed().joinToString(",") { b ->
            """{"datetime":"${LocalDateTime.ofEpochSecond(b.time, 0, ZoneOffset.UTC).format(TD)}","open":"${b[1]}","high":"${b[2]}","low":"${b[3]}","close":"${b[4]}"}"""
        } + """],"status":"ok"}""")
    }

    /** Началната история на златото, преместена 150 седмици назад — все едно е от преди теста (същите делници и часове). */
    private fun olderGold(): List<Bar> {
        val shift = 150 * 7 * 86400L
        return Bars.fromJson(Catalog::class.java.getResource("/seed/XAUUSD_H1.json")!!.readText()).map { b -> b.copyOf().also { it[0] = b[0] - shift } }
    }

    @Test fun downloadGoesBackUntilTheSourceRunsOut() {
        val dir = Files.createTempDirectory("past").toFile()
        val store = PriceStore(dir, seed = { null })
        val bars = olderGold()
        // По 1000 свещи на заявка (като малък прозорец), за да се види вървенето назад.
        val http = FakeHttp().on("interval=1h") { url, body ->
            val r = twelve(bars)(url, body)
            if (!r.body.contains("\"values\"")) r else {
                val end = LocalDateTime.parse(URLDecoder.decode(Regex("end_date=([^&]+)").find(url)!!.groupValues[1], "UTF-8"), TD).toEpochSecond(ZoneOffset.UTC)
                val part = bars.filter { it.time <= end }.takeLast(1000)
                twelve(part)(url, body)
            }
        }
        val until = bars.last().time + 30 * 86400
        val now = 1_796_821_800L
        val blocked = HashMap<String, Block>()
        val keys = linkedMapOf(PriceSources.TWELVE to "k")
        var slept = 0L
        val (p1, used1) = Backward.download("XAUUSD", PastPair(until = until), store, http, keys, blocked, now, 2, sleep = { slept += it })
        assertEquals(2, used1)
        assertEquals(20_000L, slept)
        assertFalse(p1.done)
        assertEquals(bars[bars.size - 2000].time, p1.earliest)
        assertEquals(listOf("Twelve Data"), p1.sources)
        assertEquals(2000, store.bars("XAUUSD", Bars.H1).size)
        // Първата заявка е до началото на теста + 10 дни (за сделките, които се затварят в първите му дни).
        assertTrue(http.calls[0], http.calls[0].contains("end_date=" + java.net.URLEncoder.encode(LocalDateTime.ofEpochSecond(until + Backward.AFTER - 3600, 0, ZoneOffset.UTC).format(TD), "UTF-8")))
        val (p2, used2) = Backward.download("XAUUSD", p1, store, http, keys, blocked, now, 10, sleep = {})
        // Още 2 заявки (4000 свещи) и една „няма по-стари“.
        assertEquals(3, used2)
        assertTrue(p2.done)
        assertEquals(listOf(PriceSources.TWELVE), p2.exhausted)
        assertEquals(bars.first().time, p2.earliest)
        assertEquals(bars.size, store.bars("XAUUSD", Bars.H1).size)
        assertTrue("дневните — от часовите", store.bars("XAUUSD", Bars.D1).size > 100)
        // Готово — без заявки.
        assertEquals(0, Backward.download("XAUUSD", p2, store, http, keys, blocked, now, 5, sleep = {}).second)
        dir.deleteRecursively()
    }

    @Test fun downloadFallsBackToTheNextSource() {
        val dir = Files.createTempDirectory("past2").toFile()
        val store = PriceStore(dir, seed = { null })
        val bars = olderGold()
        val now = 1_796_821_800L
        val until = bars.last().time + 86400
        val blocked = HashMap<String, Block>()
        // Tiingo: лимит; Twelve Data: дава. Лимитът се помни (споделя се с текущите цени).
        val http = FakeHttp().on("api.tiingo.com", 429, "too many requests").on("interval=1h", twelve(bars))
        val keys = linkedMapOf(PriceSources.TIINGO to "t", PriceSources.TWELVE to "k")
        val (p, used) = Backward.download("XAUUSD", PastPair(until = until), store, http, keys, blocked, now, 1, sleep = {})
        assertEquals(1, used)
        assertTrue(blocked.containsKey(PriceSources.TIINGO))
        assertEquals(listOf("Twelve Data"), p.sources)
        assertEquals(bars.first().time, p.earliest)
        // Без източник с ключ — нищо, и не се маркира като готово.
        val (none, n0) = Backward.download("EURUSD", PastPair(until = until), store, http, linkedMapOf(), blocked, now, 3, sleep = {})
        assertEquals(0, n0)
        assertFalse(none.done)
        // Индекси и петрол не са за проверката назад.
        assertTrue(Backward.pool(Catalog.load(), setOf("x|US30")).keys.none { Instruments.get(it)?.cfd == true })
        dir.deleteRecursively()
    }

    @Test fun poolTodoAndStatus() {
        val c = Catalog.load()
        val pool = Backward.pool(c, emptySet())
        // Само 1 и 4 часа, без двойниците; дневните и 15-минутните — не.
        val keys = pool.flatMap { (pair, ids) -> ids.map { "$it|$pair" } }
        assertTrue(keys.isNotEmpty())
        assertTrue(keys.all { c.entry(it.substringBefore('|'))!!.tf in Backward.TFS })
        assertEquals(c.ranked().count { c.entry(it.substringBefore('|'))!!.tf in Backward.TFS }, keys.size)
        val until = Backward.until(c, "XAUUSD")!!
        assertEquals(c.history["XAUUSD"]!!["H1"]!![0], until)
        var book = BackBook(since = c.dataEnd)
        assertTrue(Backward.todo(book, pool).isEmpty())
        assertFalse(Backward.complete(book, pool))
        book = book.copy(pairs = mapOf("XAUUSD" to PastPair(until, earliest = Backward.FROM, done = true), "USDJPY" to PastPair(Backward.until(c, "USDJPY")!!, done = true)))
        val todo = Backward.todo(book, pool)
        assertEquals(pool["XAUUSD"]!!.map { "$it|XAUUSD" }, todo)
        val st = Backward.status(book, pool)
        assertEquals(pool.size, st.pairs)
        assertEquals(2, st.ready)
        assertEquals(1, st.empty)
        assertEquals(keys.size - pool["USDJPY"]!!.size, st.combos)
        assertEquals(0, st.done)
        // Друг каталог (друг край на теста) — сделките отначало, свещите остават, ако началото на теста е същото.
        val other = Backward.forCatalog(book.copy(since = 1, combos = mapOf(todo[0] to BackStats(5))), c)
        assertEquals(c.dataEnd, other.since)
        assertTrue(other.combos.isEmpty())
        assertEquals(book.pairs, other.pairs)
        // Друга версия на правилата — само нейното обобщение отначало.
        val kept = Backward.forCatalog(book.copy(combos = mapOf(todo[0] to BackStats(5, version = 99), todo[1] to BackStats(5, version = c.entry(todo[1].substringBefore('|'))!!.version))), c)
        assertEquals(setOf(todo[1]), kept.combos.keys)
        assertEquals("назад (2016–2019): 3 сделки, средно +0,5R", Backward.line(BackStats(3, 1.8, 1.5, 2, 1_451_606_400, 1_546_300_800)))
    }

    /** Целият път в цикъла: тегли старата история, пуска стратегиите върху нея, шансът ги взема предвид. */
    @Test fun backwardInTheCycle() = runBlocking {
        val dir = Files.createTempDirectory("cycle9").toFile()
        val files = AppFiles(dir)
        val catalog = Catalog.load()
        val now = files.store.bars("EURUSD", "M15").last().time + 1800
        val bars = olderGold()
        val http = FakeHttp().on("interval=1h", twelve(bars)).on("interval=15min", 200, """{"values":[],"status":"ok"}""").on("interval=1day", 200, """{"values":[],"status":"ok"}""")
        val gold = catalog.recommended().filter { it.endsWith("|XAUUSD") && catalog.entry(it.substringBefore('|'))!!.tf in Backward.TFS }
        Settings.save(files.settings, Settings(selected = gold.toSet(), quietFrom = 0, quietTo = 0, calendarOn = emptySet(), feeds = emptyList()))
        val shared = SharedEngine()
        var t = System.currentTimeMillis()
        val report = Cycle(files, http, Keys(twelve = "k"), catalog, shared, sleep = {}).run(now)
        println("Цикъл с проверка назад: ${System.currentTimeMillis() - t} ms · грешки: ${report.errors}")
        var back = files.backward()
        val pool = Backward.pool(catalog, gold)
        val p = back.pairs["XAUUSD"]!!
        assertTrue(p.done)
        assertEquals(bars.first().time, p.earliest)
        assertEquals(listOf("Twelve Data"), p.sources)
        assertEquals(Backward.CHUNK, back.combos.size)
        assertTrue(back.combos.keys.all { it.endsWith("|XAUUSD") })
        for ((k, b) in back.combos) {
            assertEquals(k, b.n, b.years.sumOf { it[1] }.toInt())
            near(b.sumS, b.years.sumOf { it[2] }, 0.05)
            if (b.n > 0) assertTrue(k, b.first >= bars[300].time && b.last < Backward.until(catalog, "XAUUSD")!!)
        }
        println("Назад: " + back.combos.entries.joinToString { (k, b) -> "$k ${Backward.line(b)}" })
        // „Провери сега“ — повече заявки и стратегии: другите инструменти нямат стара история (източникът казва „No data“).
        t = System.currentTimeMillis()
        Cycle(files, http, Keys(twelve = "k"), catalog, shared, sleep = {}).run(now + 60, forwardNow = true)
        println("„Провери сега“ назад: ${System.currentTimeMillis() - t} ms")
        back = files.backward()
        val st = Backward.status(back, pool)
        assertEquals(pool.size, st.ready)
        assertEquals(pool.size - 1, st.empty)
        assertEquals(minOf(pool["XAUUSD"]!!.size, Backward.CHUNK + Backward.CHUNK_NOW), st.done)
        // Шансът ги взема предвид.
        val enriched = catalog.forPhone(files.forward(), back, files.settings()) { null }
        val withTrades = back.combos.filterValues { it.n > 0 }.keys
        assertTrue(withTrades.isNotEmpty())
        for (k in withTrades) assertEquals(k, back.combos[k]!!.n, enriched.chance(k)!!.back)
        while (!Backward.complete(back, pool)) {
            Cycle(files, http, Keys(twelve = "k"), catalog, shared, sleep = {}).run(now + 120, forwardNow = true)
            back = files.backward()
        }
        assertTrue(back.doneAt > 0)
        shared.release()
        dir.deleteRecursively(); Unit
    }
}
