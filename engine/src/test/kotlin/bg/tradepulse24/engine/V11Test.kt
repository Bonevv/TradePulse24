package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.Instant

class V11Test {
    private fun t(s: String) = Instant.parse(s).epochSecond

    // ---------- Сигналите навреме ----------

    @Test fun checksAtBarCloses() {
        assertTrue("сряда 12:15 София — 15-минутна", Timing.checks(t("2026-10-28T10:15:00Z")))
        assertFalse("23:15 София — нощем само на час", Timing.checks(t("2026-10-28T21:15:00Z")))
        assertTrue("23:00 София — часова", Timing.checks(t("2026-10-28T21:00:00Z")))
        assertFalse("събота", Timing.checks(t("2026-10-31T10:00:00Z")))
        assertTrue("петък 17:00 Ню Йорк — последната свещ преди затварянето", Timing.checks(t("2026-10-30T21:00:00Z")))
        assertFalse("след затварянето", Timing.checks(t("2026-10-30T21:15:00Z")))
        assertFalse("не е затваряне на свещ", Timing.checks(t("2026-10-28T10:10:00Z")))
    }

    @Test fun wakesRightAfterTheClose() {
        val s = PriceState()
        assertEquals(t("2026-10-28T10:30:00Z") + Timing.SETTLE, Timing.wake(s, t("2026-10-28T10:17:00Z")))
        assertEquals("75 секунди след затварянето в 10:15", t("2026-10-28T10:15:00Z") + Timing.SETTLE, Timing.wake(s, t("2026-10-28T10:16:00Z")))
        assertEquals("преди SETTLE — още същото затваряне", t("2026-10-28T10:00:00Z") + Timing.SETTLE, Timing.wake(s, t("2026-10-28T10:00:30Z")))
        assertEquals("нощем — на час", t("2026-10-28T22:00:00Z") + Timing.SETTLE, Timing.wake(s, t("2026-10-28T21:05:00Z")))
        // Уикенд: пазарът отваря в неделя 17:00 Ню Йорк (22:00 UTC след смяната на часа) — първата проверка е на часа (01:00 София).
        assertEquals(t("2026-11-01T23:00:00Z") + Timing.SETTLE, Timing.wake(s, t("2026-10-30T21:05:00Z")))
        // Закъсняла свещ: нов опит след RETRY, но само до RETRY_WINDOW след затварянето.
        val close = t("2026-10-28T10:15:00Z")
        val late = PriceState(attempt = close + 75, covered = close - 900)
        assertEquals(close + 200 + Timing.RETRY, Timing.wake(late, close + 200))
        assertEquals(t("2026-10-28T10:30:00Z") + Timing.SETTLE, Timing.wake(late, close + Timing.RETRY_WINDOW + 1))
    }

    private fun tiingo(bars: (String) -> List<Long>) = FakeHttp().on("api.tiingo.com") { url, _ ->
        val pair = Regex("fx/([a-z]+)/prices").find(url)!!.groupValues[1]
        HttpResponse(200, bars(pair).joinToString(",", "[", "]") { s ->
            """{"date":"${Instant.ofEpochSecond(s)}","open":1.1,"high":1.2,"low":1.0,"close":1.15}"""
        })
    }

    @Test fun updatesOncePerCloseAndRetriesOnlyTheLateOnes() {
        val dir = Files.createTempDirectory("timing").toFile()
        val files = AppFiles(dir)
        val close = t("2026-10-28T10:15:00Z")
        val start = maxOf(files.store.bars("EURUSD", "M15").last().time, files.store.bars("USDJPY", "M15").last().time) + 900
        var jpyUpTo = close - 900 // USD/JPY: току-що затворената свещ (10:00–10:15) още я няма при източника
        val http = tiingo { pair -> (start until (if (pair == "usdjpy") jpyUpTo else close) step 900).toList() }
        val up = PriceUpdater(files.store, http, linkedMapOf("tiingo" to "t"), sleep = {})
        val pairs = listOf("EURUSD", "USDJPY")

        val first = up.update(close + Timing.SETTLE, false, pairs)
        assertTrue(first.due)
        assertEquals(2, http.calls.size)
        var state = files.store.state()
        assertEquals("най-старата сред двете", close - 900, state.covered)
        assertTrue(Timing.waiting(state, close + 100))

        assertFalse("твърде скоро за нов опит", up.update(close + 100, false, pairs).due)
        jpyUpTo = close
        val retry = up.update(close + Timing.SETTLE + Timing.RETRY, false, pairs)
        assertTrue(retry.due)
        assertEquals(3, http.calls.size)
        assertTrue("само USD/JPY", http.calls.last().contains("usdjpy"))
        state = files.store.state()
        assertEquals(close, state.covered)
        assertFalse(Timing.waiting(state, close + 300))
        assertFalse("няма нова свещ", up.update(close + 400, false, pairs).due)

        // Следващата свещ — взета 6 минути и 40 секунди след затварянето: закъснението се пази за „Състояние“.
        val next = close + 900
        val http2 = tiingo { (start until next step 900).toList() }
        val report = PriceUpdater(files.store, http2, linkedMapOf("tiingo" to "t"), sleep = {}).update(next + 400, false, pairs)
        assertTrue(report.due)
        state = files.store.state()
        assertEquals(next, state.covered)
        // Първата — по-бавният инструмент (USD/JPY) я даде при втория опит: 225 секунди след затварянето.
        assertEquals(listOf(listOf(close, Timing.SETTLE + Timing.RETRY), listOf(next, 400L)), state.lags)
        val lags = Timing.lags(state)
        assertNotNull(lags)
        assertEquals(400L, lags!!.median)
        assertEquals(1, lags.late)
        dir.deleteRecursively()
    }

    // ---------- Рискът на следените заедно ----------

    /** Сделка за trades_r: сигнал (UTC), минути до входа и до изхода, R при стрес. */
    private fun row(signal: String, fill: Int, hold: Int, r: Double) = listOf((t(signal) / 60).toInt(), fill, hold, Math.round(r * 100).toInt())

    /**
     * Злато H1 (5 сделки) и йена D1 (2 — едната преди общия период) — следени заедно; EUR/USD без сделки (не е одобрена).
     * По изходите: +2, −1, −1, −1 (йената), −1, +4 → най-голям спад 4R, серия 4, на 03.01 три загуби (−3R), 3 отворени наведнъж в 12:40 София.
     */
    private fun portfolioCatalog(): Catalog {
        val gold = PairEval("XAUUSD", trades = 5, status = "suitable", allowed = true, tradesR = listOf(
            row("2024-01-02T10:00:00Z", 0, 60, 2.0),
            row("2024-01-03T10:00:00Z", 0, 60, -1.0),
            row("2024-01-03T10:40:00Z", 0, 60, -1.0),
            row("2024-01-04T10:00:00Z", 0, 60, -1.0),
            row("2024-02-05T10:00:00Z", 0, 60, 4.0),
        ))
        val yen = PairEval("USDJPY", trades = 2, status = "suitable", allowed = true, tradesR = listOf(
            row("2007-12-20T10:00:00Z", 0, 600, -5.0),
            row("2024-01-03T10:30:00Z", 0, 630, -1.0),
        ))
        val eur = PairEval("EURUSD", trades = 40, status = "random")
        val start = t("2024-01-01T00:00:00Z")
        val end = t("2024-04-01T00:00:00Z")
        return Catalog(
            history = mapOf("XAUUSD" to mapOf("H1" to listOf(start, end)), "USDJPY" to mapOf("D1" to listOf(t("2008-01-01T00:00:00Z"), end)),
                "EURUSD" to mapOf("H1" to listOf(start, end))),
            approved = listOf("g|XAUUSD", "y|USDJPY"),
            months = mapOf("XAUUSD" to listOf(listOf(202312.0, 2000.0), listOf(202401.0, 2050.0), listOf(202402.0, 1990.0), listOf(202403.0, 2100.0))),
            entries = listOf(
                CatalogEntry("g", "g", "H1", "day", "Злато", pairs = listOf(gold)),
                CatalogEntry("y", "y", "D1", "swing", "Йена", pairs = listOf(yen)),
                CatalogEntry("e", "e", "H1", "day", "Евро", pairs = listOf(eur)),
            ),
        )
    }

    @Test fun portfolioRiskFromTheTestTrades() {
        val c = portfolioCatalog()
        val r = Portfolio.of(c, listOf("g|XAUUSD", "y|USDJPY", "e|EURUSD"))!!
        assertEquals(listOf("g|XAUUSD", "y|USDJPY"), r.keys)
        assertEquals("без сделки в каталога", listOf("e|EURUSD"), r.missing)
        assertEquals("общият период — от началото на часовата история", t("2024-01-01T00:00:00Z"), r.from)
        assertEquals("сделката на йената от 2007 е извън общия период", 6, r.deals)
        assertEquals(2.0, r.totalR, 1e-9)
        assertEquals(4.0, r.dd.r, 1e-9)
        assertEquals(t("2024-01-02T11:00:00Z"), r.dd.peak)
        assertEquals(t("2024-01-04T11:00:00Z"), r.dd.trough)
        assertEquals("върна се до върха с последната", t("2024-02-05T11:00:00Z"), r.dd.recovered)
        assertEquals(java.time.LocalDate.of(2024, 1, 3), r.worstDay.first)
        assertEquals(-3.0, r.worstDay.second, 1e-9)
        assertEquals(java.time.LocalDate.of(2024, 1, 1), r.worstWeek.first)
        assertEquals(-2.0, r.worstWeek.second, 1e-9)
        assertEquals(java.time.YearMonth.of(2024, 1), r.worstMonth.first)
        assertEquals(4, r.streak)
        assertEquals(3, r.maxOpen)
        assertEquals("януари, февруари и март са пълни", 3, r.months)
        assertEquals(1, r.losingMonths)
        assertEquals("1% от 6 сделки — поне една", 1, r.top)
        assertEquals("без най-добрата (+4R)", -2.0, r.withoutTop, 1e-9)
        assertTrue("при разбъркване спадът може да е по-голям", r.dd95 >= r.dd.r)
        assertEquals("същите данни — същият отговор", r.dd95, Portfolio.of(c, listOf("g|XAUUSD", "y|USDJPY"))!!.dd95, 0.0)
        val m = r.moves.single()
        assertEquals("XAUUSD", m.pair)
        assertEquals(5.0 / 6, m.share, 1e-9)
        assertEquals("само февруари е на спад", 1, m.down)
        assertEquals(4.0, m.downR, 1e-9)
        assertEquals(2, m.up)
        assertEquals(-1.0, m.upR, 1e-9)
        assertEquals(java.time.YearMonth.of(2024, 2), m.worst)
        assertEquals(1990.0 / 2050 - 1, m.worstChange, 1e-9)
    }

    @Test fun portfolioRespectsMyHours() {
        // 13:00–20:00 София: сигналите на златото (12:00 и 12:40 София) отпадат; йената (D1) не се реже.
        val c = portfolioCatalog().copy(tradeHours = TradeHours(13, 20))
        val r = Portfolio.of(c, listOf("g|XAUUSD", "y|USDJPY"))!!
        assertEquals(listOf("y|USDJPY"), r.keys)
        assertEquals(listOf("g|XAUUSD"), r.missing)
        assertEquals(1, r.deals)
        assertTrue(r.moves.none { it.pair == "XAUUSD" })
        assertEquals(null, Portfolio.of(c, listOf("e|EURUSD")))
    }

    @Test fun reasonableRiskByTheLimits() {
        val start = t("2026-12-01T08:00:00Z")
        val base = Portfolio.of(portfolioCatalog(), listOf("g|XAUUSD"))!!
        val risk = base.copy(dd = base.dd.copy(r = 12.0), dd95 = 20.0, worstDay = base.worstDay.first to -5.0, maxOpen = 4)
        val ftmo = Prop.create("a", "A", PropFirms.get("ftmo-2step")!!, 100_000.0, "USD", 1, start, 0.0, "", start)
        val a = Portfolio.advice(risk, ftmo, MyRules())
        assertTrue(a.limits.prop)
        assertEquals(10.0, a.limits.maxPct, 1e-9)
        assertEquals(5.0, a.limits.dayPct!!, 1e-9)
        assertEquals("риск от „Моите правила“", 0.5, a.riskPct, 1e-9)
        assertEquals(6.0, a.ddPct, 1e-9)
        assertEquals(10.0, a.dd95Pct, 1e-9)
        assertEquals(2.5, a.dayPct, 1e-9)
        assertEquals(2.0, a.openPct, 1e-9)
        // 10% − резерв 15% = 8,5% / 20R = 0,425% → 0,40%; дневният: 4,25% / 5R = 0,85%.
        assertEquals(0.40, a.suggested, 1e-9)
        assertEquals("max", a.by)
        assertFalse(a.ok)
        // По-тежък най-лош ден — ограничава дневният лимит: 4,25% / 12R = 0,354% → 0,35%.
        val d = Portfolio.advice(risk.copy(worstDay = risk.worstDay.first to -12.0), ftmo.copy(riskPct = 0.25), MyRules())
        assertEquals(0.35, d.suggested, 1e-9)
        assertEquals("day", d.by)
        assertTrue("рискът на сметката 0,25% е под разумния", d.ok)
        // Лична сметка: спад до 10% без резерв → 10 / 20R = 0,5%.
        val p = Portfolio.advice(risk, null, MyRules())
        assertFalse(p.limits.prop)
        assertEquals(0.5, p.suggested, 1e-9)
        assertTrue(p.ok)
        // Малък спад — не повече от 2% на сделка.
        val cap = Portfolio.advice(risk.copy(dd95 = 2.0), null, MyRules.EXPERIENCED)
        assertEquals(2.0, cap.suggested, 1e-9)
        assertEquals("cap", cap.by)
    }

    @Test fun drawdownWithoutRecovery() {
        fun deal(at: Long, r: Double) = Portfolio.Deal("k", "XAUUSD", at, at, at, r)
        val dd = Portfolio.drawdown(listOf(deal(10, 1.0), deal(20, -2.0), deal(30, 0.5), deal(40, -1.5)), 0)
        assertEquals(3.0, dd.r, 1e-9)
        assertEquals(10L, dd.peak)
        assertEquals(40L, dd.trough)
        assertEquals("не се е върнала до върха", null, dd.recovered)
        assertEquals(0.0, Portfolio.drawdown(listOf(deal(10, 1.0), deal(20, 1.0)), 0).r, 0.0)
        assertEquals(2, Portfolio.streak(listOf(deal(10, -1.0), deal(20, -1.0), deal(30, 0.0), deal(40, -1.0))))
    }

    // ---------- Нивата и от моя вход ----------

    @Test fun levelsFromMyOwnEntry() {
        val now = 1_796_821_800L
        fun texts(lines: List<Management.Line>) = lines.map { it.full }
        // Злато, продажба: стратегията влезе на 2000 със стоп 2010 (100 п.), плъзгащ стоп; аз продадох по-ниско — на 1998 (по-лош вход).
        val trail = Manage(stop = "trail", trailR = 1.0, parts = listOf(listOf(1.0, null)), bar = "4 часа", maxBars = 30)
        val g = Signal("g", "x-H4", "X", "XAUUSD", "XAU/USD", "H4", "4 часа", "swing", "open", signalTime = now - 8 * 3600, dir = -1, fillPrice = 2000.0,
            fillTime = now - 4 * 3600, stop = 2010.0, stop0 = 2010.0, manage = trail)
        assertEquals(listOf(
            "📍 Твоят вход 1998 е с 20 п. по-лош от входа на стратегията (2000) — нивата ѝ горе са от нейния вход. От твоя:",
            "📍 Началният стоп 2010 е на 120 п. от твоя вход (от нейния — 100 п.).",
            "📍 +1R за теб е при 1986 (за стратегията — при 1990).",
            "📍 Когато стратегията премести стопа на своя вход (2000), при теб това още е загуба от 20 п. (−0,17R). " +
                "Ако искаш без загуба — твоят вход е 1998, но това вече не е точно стратегията.",
        ), texts(Management.mine(g, Management.levels(g), 1998.0)))

        // EUR/USD, покупка: стопът на входа при +1R на стратегията; аз купих по-ниско (по-добър вход) и рискът ми е 40 п.
        val be = Manage(stop = "be", beR = 1.0, parts = listOf(listOf(1.0, 2.0)), bar = "1 час", maxBars = 14)
        val e = Signal("e", "x-H1", "X", "EURUSD", "EUR/USD", "H1", "1 час", "day", "open", signalTime = now - 3600, dir = 1, fillPrice = 1.1000,
            fillTime = now - 1800, stop = 1.0950, stop0 = 1.0950, tp1 = 1.1100, manage = be)
        fun px(v: Double) = Speech.price(v, "EURUSD")
        val lines = texts(Management.mine(e, Management.levels(e), 1.0990, 0.0040))
        assertEquals("📍 Твоят вход ${px(1.0990)} е с 10 п. по-добър от входа на стратегията (${px(1.1)}) — нивата ѝ горе са от нейния вход. От твоя:", lines[0])
        assertEquals("📍 Началният стоп ${px(1.095)} е на 40 п. от твоя вход (от нейния — 50 п.).", lines[1])
        assertEquals("📍 +1R за теб е при ${px(1.103)} (за стратегията — при ${px(1.105)}).", lines[2])
        assertEquals("📍 Стратегията мести стопа, когато цената стигне ${px(1.105)} — при теб това е +1,5R.", lines[3])
        assertEquals("📍 Когато стратегията премести стопа на своя вход (${px(1.1)}), при теб той заключва 10 п. (+0,25R).", lines[4])
        assertEquals(5, lines.size)

        // Почти същият вход (под 1 п. и под 3% от риска) — нищо.
        assertTrue(Management.mine(e, Management.levels(e), 1.10002).isEmpty())
        // Фиксиран стоп: без реда за „стопа на входа“.
        val fixed = e.copy(manage = be.copy(stop = "fixed", beR = null))
        assertEquals(3, Management.mine(fixed, Management.levels(fixed), 1.0990).size)
        // …и стопът е и сегашният: просто „Стопът“ (при движещ се стоп — „Началният стоп“, горе).
        assertEquals("📍 Стопът ${px(1.095)} е на 40 п. от твоя вход (от нейния — 50 п.).", texts(Management.mine(fixed, Management.levels(fixed), 1.0990))[1])
        // Две поръчки, преди входа — без посока, без нива.
        val both = Signal("b", "x-H1", "X", "EURUSD", "EUR/USD", "H1", "1 час", status = "pending", signalTime = now - 3600, validUntil = now + 3600,
            orders = listOf(Order(1, "stop", 1.1010, 1.0990, 1.1050), Order(-1, "stop", 1.0990, 1.1010, 1.0950)), manage = be)
        assertTrue(Management.mine(both, Management.levels(both, 0), 1.1).isEmpty())
    }

    // ---------- На хартия ----------

    private fun closed(id: String, key: String, signal: Long, r: Double?, status: String = "closed") = Signal(id, key.substringBefore('|'), "X", key.substringAfter('|'),
        key.substringAfter('|'), "H1", "1 час", status = status, signalTime = signal, exitTime = signal + 7200, dir = 1, fillPrice = 1.1, fillTime = signal + 900, r = r)

    @Test fun paperRecordsOnlyClosedTradesSinceAdded() {
        val k = "x-H1|EURUSD"
        val since = mapOf(k to 1_000_000L)
        val signals = listOf(
            closed("a", k, 999_000L, 1.5),            // преди деня на добавяне — не
            closed("b", k, 1_000_100L, -1.0),
            closed("c", k, 1_000_200L, 2.0),
            closed("d", k, 1_000_300L, null),          // без резултат — не
            closed("e", k, 1_000_400L, null, "open"),  // още отворена — не
            closed("f", "y-H1|GBPUSD", 1_000_500L, 1.0), // не е на хартия — не
        )
        val book = Paper.record(PaperBook(), signals, since)
        assertEquals(listOf("b", "c"), book.trades.map { it.id })
        assertEquals("вече записаните не се повтарят", book, Paper.record(book, signals, since))
        val st = Paper.stats(book, k)
        assertEquals(2, st.n)
        assertEquals(1.0, st.sumR, 1e-9)
        assertEquals(1, st.wins)
        assertEquals(0.5, st.avg!!, 1e-9)
        assertEquals(0, Paper.stats(book, "y-H1|GBPUSD").n)
    }

    @Test fun paperKeysAndSuggestions() {
        val c = Catalog.load()
        val eur = Paper.suggest(c, listOf("EURUSD", "GBPUSD"), 2, emptyList(), "day")
        assertEquals("по 2 на двойка", 4, eur.size)
        assertEquals(2, eur.count { it.endsWith("|EURUSD") })
        for (k in eur) {
            val e = c.evalOf(k)!!
            assertTrue(k, e.trades >= Odds.MIN_TRADES)
            assertTrue(k, c.entry(k.substringBefore('|'))!!.tf in setOf("M15", "H1"))
            assertFalse("никоя не е препоръчана: $k", k in c.recommended())
        }
        // Подредени по теста срещу случайните входове; вече избраните се прескачат.
        val first = eur.first()
        assertTrue(c.evalOf(first)!!.bench!!.z >= c.evalOf(eur[1])!!.bench!!.z)
        assertFalse(first in Paper.suggest(c, listOf("EURUSD"), 2, listOf(first), "day"))
        // Следените истински и непознатите не са на хартия.
        val keys = Paper.keys(c, mapOf(first to 5L, "nope|EURUSD" to 5L, c.recommended().first() to 5L), setOf(c.recommended().first()))
        assertEquals(mapOf(first to 5L), keys)
    }

    @Test fun paperSignalsStayOutOfTheRealOnes() = kotlinx.coroutines.runBlocking {
        val dir = Files.createTempDirectory("paper").toFile()
        val files = AppFiles(dir)
        val catalog = Catalog.load()
        val now = files.store.bars("EURUSD", "M15").last().time + 900 + 1800
        val real = catalog.defaults().first()
        val paper = Paper.suggest(catalog, listOf("EURUSD"), 1, emptyList(), "day").single()
        Settings.save(files.settings, Settings(selected = setOf(real), paper = mapOf(paper to 0L), quietFrom = 0, quietTo = 0))
        val shared = SharedEngine()
        val report = Cycle(files, FakeHttp(), Keys(tiingo = "t"), catalog, shared, sleep = {}).run(now)
        shared.release()
        val run = files.run()!!
        val onPaper = files.paperRun()!!
        assertTrue("истинските — само от избраните", run.signals.all { it.key == real })
        assertTrue("на хартия — само нейните", onPaper.signals.all { it.key == paper })
        assertTrue("на хартия има сигнали (поне приключили) по свещите в телефона", onPaper.signals.isNotEmpty())
        assertTrue("без известия за хартията", report.announcements.none { a -> onPaper.signals.any { s -> a.key.contains(s.id) } })
        val recorded = onPaper.signals.count { it.status == "closed" && it.r != null && it.fillTime != null && it.exitTime != null }
        assertEquals("приключилите са записани (добавена от 0)", recorded, files.paper().trades.size)
        // Проверката „от теста насам“ включва и комбинацията на хартия.
        val pool = Forward.pool(catalog, setOf(real, paper))
        assertTrue(paper.substringBefore('|') in pool.keys)
        val fwd = files.forward()
        assertEquals(pool.keys.sorted().drop(Forward.CHUNK), fwd.queue)
        dir.deleteRecursively()
        Unit
    }
}
