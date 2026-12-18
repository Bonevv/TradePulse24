package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDateTime

/**
 * Версия 7.1: индексите (US30, US500, US100, GER40, UK100) и петролът (WTI, Brent) — за твои сделки и „🧮 Колко лота?“.
 * Договорът е различен при всеки брокер: въвежда се („Размер на договора“), без него — само пунктове, без лот и пари.
 * Цената е само от OANDA; сделката не се затваря от приложението (цената при брокера е различна) — само напомняния.
 */
class V71CfdTest {
    /** Сряда 9.12.2026, 15:10 по София — не е петък, пазарът е отворен. */
    private val now = LocalDateTime.parse("2026-12-09T15:10").atZone(MarketTime.SOFIA).toEpochSecond()
    private val none = { _: String -> null as Double? }
    private val dowSpec = ContractSpec(1.0, "USD")

    /** US30 покупка: вход 42 000, стоп 41 900 (100 пункта), цел 42 200; 0,5 лота при договор 1 → 1R = 50 $. */
    private fun cfd(pair: String = "US30", dir: Int = 1, entry: Double = 42_000.0, stop: Double? = 41_900.0, tp1: Double? = 42_200.0, lots: Double = 0.5,
                    spec: ContractSpec? = dowSpec) =
        MyTrades.manual(MyTrades.manualGroup(pair, now), pair, dir, entry, lots, stop, tp1, null, now - 600, now, "USD", spec = spec)

    @Test fun indicesAndOil() {
        assertEquals(37, Instruments.ALL.size)
        val cfds = Instruments.ALL.filter { it.cfd }
        assertEquals(listOf("US30", "US500", "US100", "GER40", "UK100", "USOIL", "UKOIL"), cfds.map { it.key })
        // Без сигнали, а договорът не е известен, докато не го въведеш.
        assertTrue(cfds.none { it.core || it.known })
        val dow = Instruments.get("US30")!!
        assertEquals(AssetKind.INDEX, dow.kind); assertEquals(1.0, dow.pip, 0.0); assertEquals(2, dow.digits)
        assertEquals("USD", dow.quote); assertEquals(listOf("USD"), dow.currencies)
        assertEquals("пункт", dow.unit); assertEquals("пункта", dow.units); assertEquals("Dow Jones", dow.title)
        assertEquals(listOf(Instruments.US_INDICES to 1), dow.legs)
        val dax = Instruments.get("GER40")!!
        assertEquals("EUR", dax.quote); assertEquals(listOf("EUR"), dax.currencies); assertEquals(listOf("GER40" to 1), dax.legs)
        // Договорът от брокера: размер и валута на печалбата (при някои брокери DAX е в USD).
        val usdDax = dax.with(ContractSpec(1.0, "USD"))
        assertTrue(usdDax.known); assertEquals(1.0, usdDax.contract, 0.0); assertEquals("USD", usdDax.quote)
        assertFalse("размер 0", dax.with(ContractSpec(0.0, "EUR")).known)
        assertFalse("непозната валута", dax.with(ContractSpec(1.0, "BTC")).known)
        assertEquals("двойката е със стандартния договор", 100_000.0, Instruments.get("EURUSD")!!.with(ContractSpec(1.0, "USD")).contract, 0.0)
        val wti = Instruments.get("USOIL")!!
        assertEquals("WTI", wti.name); assertEquals(AssetKind.OIL, wti.kind); assertEquals(0.01, wti.pip, 0.0); assertEquals(3, wti.digits)
        assertEquals("пипса", wti.units); assertEquals(listOf(Instruments.OIL to 1), wti.legs); assertEquals(listOf("USD"), wti.currencies)
        assertEquals("Brent", Instruments.get("UKOIL")!!.name)
        // Двойките и металите — както досега.
        assertEquals(listOf("EUR" to 1, "USD" to -1), Instruments.get("EURUSD")!!.legs)
        assertEquals(listOf("XAU" to 1, "USD" to -1), Instruments.get("XAUUSD")!!.legs)
        assertEquals(AssetKind.METAL, Instruments.get("XAGUSD")!!.kind)
        assertEquals("US индексите се качат", Instruments.assetMove(Instruments.US_INDICES, true))
        assertEquals("петролът поевтинее", Instruments.assetMove(Instruments.OIL, false))
        assertEquals("GER40 падне", Instruments.assetMove("GER40", false))
        assertEquals("USD поскъпне", Instruments.assetMove("USD", true))
        assertEquals("златото поевтинее", Instruments.assetMove("XAU", false))
    }

    @Test fun lotNeedsTheContract() {
        // Без договора — лот няма: размерът е различен при всеки брокер, не го гадая.
        assertNull(Risk.size("US30", 42_000.0, 41_900.0, 10_000.0, 0.5, "USD") { null })
        // US30 с договор 1 → 1 лот = 1 $ на пункт. Стоп 100 пункта, риск 50 $ → 0,5 лота.
        val dow = Risk.size("US30", 42_000.0, 41_900.0, 10_000.0, 0.5, "USD", dowSpec) { null }!!
        assertEquals(0.5, dow.lots, 1e-9); assertEquals(100.0, dow.stopPips, 1e-9); assertEquals(1.0, dow.pipValue, 1e-9)
        val text = Risk.explain(dow, 10_000.0).replace(' ', ' ')
        assertTrue(text, text.contains("стоп 100 пункта · 1 пункт = 0,5 $"))
        // DAX в EUR, сметка в USD: EUR/USD 1,1 → 1 пункт при 1 лот = 1,1 $. Стоп 50 пункта, риск 55 $ → 1 лот.
        val eur = ContractSpec(1.0, "EUR")
        val dax = Risk.size("GER40", 20_000.0, 19_950.0, 11_000.0, 0.5, "USD", eur) { p -> mapOf("EURUSD" to 1.1)[p] }!!
        assertEquals(1.1, dax.pipValue, 1e-9); assertEquals(1.0, dax.lots, 1e-9)
        // Без курс — не гадая (индексът не е валута, през която да се превърне).
        assertNull(Risk.size("GER40", 20_000.0, 19_950.0, 11_000.0, 0.5, "USD", eur) { null })
        // Петрол: договор 100 барела → 1 $ на пипс (0,01). Стоп 0,50 = 50 пипса, риск 50 $ → 1 лот.
        val oil = Risk.size("USOIL", 70.00, 69.50, 10_000.0, 0.5, "USD", ContractSpec(100.0, "USD")) { null }!!
        assertEquals(50.0, oil.stopPips, 1e-9); assertEquals(1.0, oil.pipValue, 1e-9); assertEquals(1.0, oil.lots, 1e-9)
        assertTrue(Risk.explain(oil, 10_000.0).contains("стоп 50 пипса · 1 пипс = 1"))
        // Курсовете за превръщане: DAX в EUR за сметка в USD → EUR/USD; с договор в USD — нищо.
        assertEquals(setOf("EURUSD"), Risk.needs("GER40", setOf("USD")))
        assertEquals(emptySet<String>(), Risk.needs("GER40", setOf("USD"), ContractSpec(1.0, "USD")))
        assertEquals(emptySet<String>(), Risk.needs("US30", setOf("USD")))
        assertEquals(setOf("EURUSD"), Risk.needs("US30", setOf("EUR")))
        // „Колко може да спечели“: 1R при 0,5 лота US30 и стоп 100 пункта = 50 $; без договор — само R.
        assertEquals(50.0, Payoff.perR("US30", 42_000.0, 41_900.0, 0.5, "USD", dowSpec) { null }!!, 1e-9)
        assertNull(Payoff.perR("US30", 42_000.0, 41_900.0, 0.5, "USD") { null })
    }

    @Test fun moneyOnlyWithTheContract() {
        val t = cfd()
        assertEquals(dowSpec, t.spec)
        val p = MyTrades.pnl(t, 42_100.0, none)
        assertEquals(100.0, p.pips, 1e-9); assertEquals(50.0, p.money!!, 1e-9); assertEquals(1.0, p.r!!, 1e-9)
        // Без договора — пунктовете и R, без пари.
        val bare = MyTrades.pnl(cfd(spec = null), 42_100.0, none)
        assertEquals(100.0, bare.pips, 1e-9); assertNull(bare.money); assertEquals(1.0, bare.r!!, 1e-9)
        // Договор към двойка не се записва (там е стандартният); невалиден — също.
        assertNull(MyTrades.manual("g", "EURUSD", 1, 1.1, 0.1, 1.095, null, null, now, now, "USD", spec = dowSpec).spec)
        assertNull(cfd(spec = ContractSpec(-1.0, "USD")).spec)
        // Затворена: пари по договора. Петрол 100 барела, +0,30 = +30 пипса = +30 $ при 1 лот.
        val oil = cfd("USOIL", entry = 70.00, stop = 69.50, tp1 = null, lots = 1.0, spec = ContractSpec(100.0, "USD"))
        val done = MyTrades.close(TradeBook(open = listOf(oil)), oil.id, 70.30, now, "manual") { null }.closed.single()
        assertEquals(30.0, done.money!!, 1e-6)
        // Equity на сметката: сделка без договор е „без сума“, не „без стоп“.
        val start = now - 86_400
        val a = Prop.create("a", "A", PropFirms.get("ftmo-2step")!!, 100_000.0, "USD", 1, start, 0.0, "", start)
        val st = Prop.status(a, TradeBook(open = listOf(cfd(spec = null).copy(account = "a"))), mapOf("US30" to Quote(42_050.0, now)), now, MyRules())
        assertNull(st.equity)
        assertTrue(st.notes.toString(), st.notes.any { it.contains("без сума до стопа") } && st.notes.none { it.contains("без стоп —") })
    }

    @Test fun neverClosedByTheApp() {
        val t = cfd()
        val q = mapOf("US30" to Quote(41_850.0, now - 60, "OANDA"))
        val start = Math.floorDiv(now, 900L) * 900 - 900
        // Свещта минава отвъд стопа — двойка би се затворила в дневника; индексът — не.
        val bars = listOf(bar(start, 42_000.0, 42_010.0, 41_800.0, 41_850.0))
        val (book, alerts) = MyTrades.check(TradeBook(open = listOf(t)), q, emptyList(), now, false, auto = true) { bars }
        assertTrue(book.open.single().open)
        val a = alerts.single()
        assertTrue(a.key, a.key.endsWith(":sl"))
        assertTrue(a.body, a.body.contains("по цената от OANDA") && a.body.contains("отбележи „Затвори“") && a.body.contains("−75 USD"))
        // В „СЕГА“ — казва, че не я затваря сам; без цена — откъде идва цената.
        val step = Guide.forTrade(t, null, q["US30"], emptyList(), emptyList(), now)
        assertTrue(step.detail, step.detail.contains("Не я затварям сам"))
        assertTrue(Guide.forTrade(t, null, null, emptyList(), emptyList(), now).detail.contains("идва само от OANDA"))
        // Цел 1 при сделка без сигнал — не „стратегията обикновено…“.
        val (_, up) = MyTrades.check(TradeBook(open = listOf(t)), mapOf("US30" to Quote(42_250.0, now - 60)), emptyList(), now, false)
        assertTrue(up.single().body, up.single().body.contains("отбележи „Затвори“") && !up.single().body.contains("Стратегията"))
    }

    @Test fun riskByGroup() {
        val us30 = cfd().copy(account = "a")                                                                   // 100 пункта × 0,5 = 50 $
        val us500 = cfd("US500", entry = 6_000.0, stop = 5_980.0, tp1 = null, lots = 1.0).copy(account = "a")    // 20 × 1 = 20 $
        val dax = cfd("GER40", dir = -1, entry = 20_000.0, stop = 20_050.0, tp1 = null, lots = 1.0, spec = ContractSpec(1.0, "EUR")).copy(account = "a") // 50 € = 55 $
        val q = mapOf("EURUSD" to Quote(1.1, now))
        val ex = Prop.exposure(listOf(us30, us500, dax), q, 10_000.0)
        assertEquals(setOf(Instruments.US_INDICES, "GER40"), ex.map { it.currency }.toSet())
        val us = ex.first { it.currency == Instruments.US_INDICES }
        assertEquals(70.0, us.ifFalls, 1e-6); assertEquals(0.0, us.ifRises, 1e-9); assertEquals(2, us.trades)
        val de = ex.first { it.currency == "GER40" }
        assertEquals(55.0, de.ifRises, 1e-6)
        assertTrue(Prop.exposureText(us, "USD"), Prop.exposureText(us, "USD").startsWith("Ако US индексите паднат: −0,7%"))
        assertTrue(Prop.exposureText(de, "USD").startsWith("Ако GER40 се качи"))
        // Двойка и злато — по валути, както досега.
        val eu = MyTrade("e", "s", "x", "X", "EURUSD", "EUR/USD", dir = 1, entry = 1.1, lots = 1.0, stop = 1.095, openedAt = now)
        assertEquals(setOf("EUR", "USD"), Prop.exposure(listOf(eu), emptyMap(), null).map { it.currency }.toSet())
    }

    @Test fun guardForIndices() {
        val start = now - 86_400
        val rules = MyRules(riskPct = 0.5, dayLosses = 0, dayPct = 0.0, weekPct = 0.0, openPct = 0.0, currencyPct = 0.0, drawdownPct = 0.0, needStop = true)
        val a = Prop.create("a", "A", PropFirms.get("the5ers-hs-new")!!, 100_000.0, "USD", 1, start, 0.0, "", start)
        val st = Prop.status(a, TradeBook(), emptyMap(), now, rules)
        // Без договора — лот няма, а пазачът казва какво да въведеш.
        val bare = Prop.guard(st, "US30", 1, 42_000.0, 41_900.0, now, emptyList(), emptyMap(), book = TradeBook())
        assertNull(bare.sizing); assertTrue(bare.issues.any { it.code == "contract" && it.text.contains("Размер на договора") })
        // С договор 1: 0,5% от 100 000 = 500 $, стоп 100 пункта → 5 лота.
        val g = Prop.guard(st, "US30", 1, 42_000.0, 41_900.0, now, emptyList(), emptyMap(), book = TradeBook(), spec = dowSpec)
        assertEquals(5.0, g.lots, 1e-9); assertTrue(g.issues.none { it.code == "contract" || it.text.contains("Ливъриджът") })
        // Маржинът — по ливъриджа за индекси на The5ers (1:25): стоп 1 пункт → 500 лота, платформата ще откаже.
        val tight = Prop.guard(st, "US30", 1, 42_000.0, 41_999.0, now, emptyList(), emptyMap(), book = TradeBook(), spec = dowSpec)
        assertTrue(tight.issues.toString(), tight.issues.any { it.text.contains("Маржин") && it.text.contains("1:25 за индексите") })
        assertEquals(42_000.0 / 25, Prop.margin("US30", 1.0, 42_000.0, 25.0, "USD", dowSpec) { null }!!, 1e-6)
        assertNull(Prop.margin("US30", 1.0, 42_000.0, 25.0, "USD") { null })
        // Сметка отпреди версия 7.1 (копието на правилата е без ливъриджа за индекси) — от шаблона на програмата.
        val old = a.copy(rules = a.rules!!.copy(indexLeverage = 0.0))
        val og = Prop.guard(Prop.status(old, TradeBook(), emptyMap(), now, rules), "US30", 1, 42_000.0, 41_999.0, now, emptyList(), emptyMap(), book = TradeBook(), spec = dowSpec)
        assertTrue(og.issues.any { it.text.contains("1:25 за индексите") })
        // FTMO не казва ливъриджа за индексите и петрола — „провери“.
        val ftmo = Prop.create("f", "F", PropFirms.get("ftmo-2step")!!, 100_000.0, "USD", 1, start, 0.0, "", start)
        val fst = Prop.status(ftmo, TradeBook(), emptyMap(), now, rules)
        assertTrue(Prop.guard(fst, "US30", 1, 42_000.0, 41_900.0, now, emptyList(), emptyMap(), book = TradeBook(), spec = dowSpec)
            .issues.any { it.text.contains("Ливъриджът за индексите при FTMO не е известен") })
        assertTrue(Prop.guard(fst, "USOIL", 1, 70.0, 69.5, now, emptyList(), emptyMap(), book = TradeBook(), spec = ContractSpec(100.0, "USD"))
            .issues.any { it.text.contains("Ливъриджът за петрола при FTMO не е известен") })
        // Рискът в „US индексите“ (до 0,6%): отворена US500 с 400 $ до стопа оставя 200 $ за US30 → 2 лота. Продажбата не е в същата посока.
        val mine = rules.copy(currencyPct = 0.6)
        val open = cfd("US500", entry = 6_000.0, stop = 5_980.0, tp1 = null, lots = 20.0).copy(account = "a")
        val book = TradeBook(open = listOf(open))
        val q = mapOf("US500" to Quote(6_000.0, now))
        val st2 = Prop.status(a, book, q, now, mine)
        val capped = Prop.guard(st2, "US30", 1, 42_000.0, 41_900.0, now, emptyList(), q, book = book, spec = dowSpec)
        assertEquals(2.0, capped.lots, 1e-9)
        assertTrue(capped.issues.joinToString { it.text }, capped.issues.any { it.code == Prop.CUT && it.text.replace('\u00A0', ' ').let { t ->
            t.contains("Причината — рискът в US индексите до 0,6% (600 $): ако US индексите паднат, отворените губят 400 $") && t.endsWith("→ остават 200 $.") } })
        assertEquals(5.0, Prop.guard(st2, "US30", -1, 42_000.0, 42_100.0, now, emptyList(), q, book = book, spec = dowSpec).lots, 1e-9)
    }

    @Test fun newsWithoutDirection() {
        assertTrue(Impact.touches("US30", "USD")); assertFalse(Impact.touches("GER40", "USD")); assertTrue(Impact.touches("GER40", "EUR"))
        assertTrue(Impact.touches("USOIL", "USD")); assertTrue(Impact.touches("UK100", "GBP")); assertFalse(Impact.touches("НЕЩО", "USD"))
        assertEquals(0, Impact.sign("US30", "USD")); assertEquals(-1, Impact.sign("XAUUSD", "USD")); assertEquals(1, Impact.sign("EURUSD", "EUR"))
        assertEquals(-1, Impact.sign("EURCHF", "CHF"))
        // Сигналите (само осемте основни) — без промяна.
        assertEquals(Instruments.CORE.map { it.key }.toSet(), Impact.moves("USD").map { it.pair }.toSet())
        val e = CalendarEvent("nfp", now + 1200, "USD", "Non-Farm Employment Change", "high", "150K", "120K", null, "Нови работни места")
        assertEquals(listOf(e), Impact.relevant("US30", listOf(e)))
        assertTrue(Impact.relevant("GER40", listOf(e)).isEmpty())
        val t = cfd()
        val before = MyNews.before(e, listOf(t))!!
        assertTrue(before.lines.first(), before.lines.first().contains("посоката за US30 е неясна"))
        assertFalse(before.lines.joinToString(), before.lines.joinToString().contains("в нейна полза"))
        val after = MyNews.after(e.copy(actual = "250K"), listOf(t))!!
        assertTrue(after.lines.single(), after.lines.single().contains("неясно"))
        // Важно заглавие с тон за USD: засяга индекса, но посоката не е ясна.
        val h = Headline("h", "fed", "Fed", "Fed signals higher rates", time = now, currencies = listOf("USD"), tone = mapOf("USD" to 1))
        assertTrue(MyNews.headline(h, listOf(t))!!.lines.single().contains("посоката не е ясна"))
        // Напомнянето за новината при отворените сделки — и за индекса.
        val rem = MyTrades.reminders(TradeBook(open = listOf(t)), emptyList(), listOf(e), now, false)
        assertEquals(1, rem.size); assertTrue(rem.single().about.contains(t.id))
        // Колко мести новината — и за индекса (по свещите му); за DAX новината за USD не се мери.
        val past = e.copy(time = now - 3 * 86_400)
        val slot = Math.floorDiv(past.time, 900L) * 900
        val bars = listOf(bar(slot, 42_000.0, 42_080.0, 41_960.0, 42_050.0), bar(slot + 900, 42_050.0, 42_070.0, 42_000.0, 42_020.0))
        val m = Chance.newsMove("US30", "USD", listOf(past), bars, now)!!
        assertEquals(1, m.count); assertEquals(120.0, m.typical, 1e-9)
        assertNull(Chance.newsMove("GER40", "USD", listOf(past), bars, now))
        assertEquals("120 п.", Chance.pips(120.0, "US30"))
    }

    @Test fun oandaNames() {
        val at = Instant.parse("2026-12-09T13:20:00Z").epochSecond
        val candles = """{"candles":[{"complete":true,"time":"2026-12-09T13:00:00Z","mid":{"o":"20000.0","h":"20010.0","l":"19990.0","c":"20005.0"}}]}"""
        val http = FakeHttp().on("/instruments/DE30_EUR/", 400, """{"errorMessage":"Invalid value specified for 'instrument'"}""")
            .on("/instruments/DE40_EUR/", 200, candles)
        val dax = Instruments.get("GER40")!!
        assertEquals(20_005.0, Oanda(http, "tok").m15(dax, null, at).price!!, 1e-9)
        assertEquals(2, http.calls.size)
        // Приетото име се помни — следващия път направо него.
        Oanda(http, "tok").m15(dax, null, at)
        assertEquals(3, http.calls.size); assertTrue(http.calls.last().contains("DE40_EUR"))
        assertEquals(listOf("US30_USD"), Oanda.symbols(Instruments.get("US30")!!))
        assertEquals(listOf("EUR_USD"), Oanda.symbols(Instruments.get("EURUSD")!!))
        assertEquals("XAU_USD", Oanda.symbol(Instruments.get("XAUUSD")!!))
        // Нито едно име не става (сметката не дава индекса) — грешка само за него, ключът не е „отказан“.
        val no = FakeHttp().on("/instruments/UK100_GBP/", 403, """{"errorMessage":"forbidden"}""")
        val err = runCatching { Oanda(no, "tok").m15(Instruments.get("UK100")!!, null, at) }.exceptionOrNull()
        assertTrue(err.toString(), err != null && err !is KeyRejected && err.message!!.contains("OANDA не дава UK100"))
        // При двойка 403 си остава отказан ключ.
        val fx = runCatching { Oanda(FakeHttp().on("/instruments/EUR_USD/", 403, "{}"), "tok").m15(Instruments.get("EURUSD")!!, null, at) }.exceptionOrNull()
        assertTrue(fx is KeyRejected)
        assertTrue(PriceSources.supports(PriceSources.OANDA, dax)); assertFalse(PriceSources.supports(PriceSources.TIINGO, dax))
        assertTrue(PriceSources.supports(PriceSources.TWELVE, Instruments.get("EURCHF")!!))
    }

    @Test fun pricesOnlyFromOanda() {
        val dir = Files.createTempDirectory("cfd").toFile()
        val files = AppFiles(dir)
        val at = Instant.parse("2026-12-09T13:20:00Z").epochSecond
        // Само Tiingo: индексът се пропуска тихо — без заявки и без грешка.
        val tiingo = FakeHttp()
        val r = PriceUpdater(files.store, tiingo, linkedMapOf("tiingo" to "t"), sleep = {}).update(at, true, listOf("US30"))
        assertTrue(tiingo.calls.toString(), tiingo.calls.isEmpty()); assertTrue(r.errors.toString(), r.errors.isEmpty()); assertEquals(0, r.total)
        // С OANDA — от нея, без да пита Tiingo и Twelve Data (и за дневните).
        val candles = """{"candles":[{"complete":true,"time":"2026-12-09T13:00:00Z","mid":{"o":"42000.0","h":"42010.0","l":"41990.0","c":"42005.5"}}]}"""
        val http = FakeHttp().on("/instruments/US30_USD/", 200, candles)
        val r2 = PriceUpdater(files.store, http, linkedMapOf("tiingo" to "t", "twelve" to "w", "oanda" to "o"), sleep = {}).update(at, true, listOf("US30"))
        assertEquals(1, r2.ok)
        assertTrue(http.calls.toString(), http.calls.none { it.contains("tiingo") || it.contains("twelvedata") })
        assertEquals("OANDA", files.store.state().quotes["US30"]?.source); assertEquals(42_005.5, files.store.state().quotes["US30"]!!.price, 1e-9)
        dir.deleteRecursively()
    }

    @Test fun oldSavedDataReadsAsBefore() {
        val t = JSON.decodeFromString(MyTrade.serializer(),
            """{"id":"t","signalId":"s","strategy":"own","strategyName":"Без сигнал","pair":"US30","pairName":"US30","dir":1,"entry":42000.0,"lots":0.5,"openedAt":1}""")
        assertNull(t.spec)
        val withSpec = cfd()
        assertEquals(withSpec, JSON.decodeFromString(MyTrade.serializer(), JSON.encodeToString(MyTrade.serializer(), withSpec)))
        assertTrue(JSON.decodeFromString(Settings.serializer(), "{}").contracts.isEmpty())
        val saved = Settings(contracts = mapOf("US30" to dowSpec, "EURUSD" to dowSpec, "UK100" to ContractSpec(0.0, "GBP")))
        val back = JSON.decodeFromString(Settings.serializer(), JSON.encodeToString(Settings.serializer(), saved))
        assertEquals(dowSpec, back.contract("US30")); assertNull(back.contract("EURUSD")); assertNull(back.contract("UK100")); assertNull(back.contract("GER40"))
        // Правилата на фирмата: The5ers — 1:25 за индекси; другите не го казват (0 — „провери“).
        assertEquals(25.0, PropFirms.get("the5ers-hs-new")!!.indexLeverage, 0.0)
        assertEquals(0.0, PropFirms.get("ftmo-2step")!!.indexLeverage, 0.0)
        assertTrue(PropFirms.ALL.all { it.oilLeverage == 0.0 })
        assertNotNull(Instruments.get("US100"))
    }
}
