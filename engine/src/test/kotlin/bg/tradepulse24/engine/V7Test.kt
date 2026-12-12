package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

/**
 * Версия 7: сигналите като напътствие — един план на инструмент и посока, шанс (висок/среден/нисък с %), рискът сега,
 * дневна или суинг и колко държи, кой е най-добрият, новините (преди входа и преди новината за отворените сделки),
 * поръчките при брокера и стопове, които се казват само когато си струва.
 */
class V7Test {
    /** Сряда 11:00 по София — пазарът е отворен. */
    private val now = ZonedDateTime.of(2026, 12, 9, 11, 0, 0, 0, MarketTime.SOFIA).toEpochSecond()

    /** Тест със 100 сделки и зададен „Шарп на сделка“ (както в OddsTest): 45% печеливши, фактор на печалбата 1,6. */
    private fun pe(pair: String, sharpe: Double) = PairEval(pair, trades = 100, avgR = 1.0, tStat = 10.0, stressR = sharpe, winRate = 45.0, profitFactor = 1.6)
    private fun entry(id: String, vararg p: PairEval, provisional: Boolean = false) = CatalogEntry(id, id, "H1", "day", id, pairs = p.toList(), provisional = provisional)

    /** strong и close — почти равни (висок шанс), weak — ясно по-слаба, prov — предварителна; фон от слаби — за общото разпределение. */
    private val catalog = Catalog(entries = (1..20).map { entry("n$it", PairEval("NZDUSD", trades = 400, avgR = 1.0, tStat = 20.0, stressR = -0.25 + it * 0.01, winRate = 30.0 + it)) } +
        listOf(entry("strong", pe("EURUSD", 0.29), pe("XAUUSD", 0.29)), entry("close", pe("EURUSD", 0.28)), entry("weak", pe("EURUSD", 0.02)),
            entry("prov", pe("GBPUSD", 0.29), provisional = true)))

    private fun sig(id: String, strategy: String, dir: Int, entry: Double, stop: Double, tp: Double, pair: String = "EURUSD", name: String = "EUR/USD",
                    style: String = "day", time: Long = now - 300) =
        Signal(id, strategy, strategyName = strategy.replaceFirstChar { it.uppercase() }, pair = pair, pairName = name, tf = "H1", tfLabel = "1 час", style = style,
            status = "pending", signalTime = time, validUntil = now + 4 * 3600, orders = listOf(Order(dir, entry = entry, stop = stop, tp1 = tp)))

    private fun q(vararg p: Pair<String, Double>) = p.associate { it.first to Quote(it.second, now) }

    private fun setups(signals: List<Signal>, quotes: Map<String, Quote>, news: List<CalendarEvent> = emptyList(), trades: TradeBook = TradeBook(),
                       moves: List<Chance.NewsMove> = emptyList()) = Guide.setups(signals, emptyList(), now, Settings(), quotes, news, null, false, trades, catalog, moves)

    private fun nfp(at: Long) = CalendarEvent("nfp", at, "USD", "Non-Farm Employment Change", "high", "150K", "120K", null, "Нови работни места")

    private fun move(typical: Double) = listOf(Chance.NewsMove("EURUSD", "USD", 10, typical = typical, most = typical * 2))

    private fun trade(todo: List<String> = emptyList()) = MyTrade("t1", "a", "strong", "Strong", "EURUSD", "EUR/USD", dir = 1, entry = 1.1000, lots = 0.1,
        stop = 1.0980, tp1 = 1.1040, openedAt = now - 3600, risk = 0.0020, todo = todo)

    @Test fun chanceHighMediumLow() {
        assertEquals(Guide.Level.HIGH, Guide.chanceLevel(0.80)); assertEquals(Guide.Level.MEDIUM, Guide.chanceLevel(0.79))
        assertEquals(Guide.Level.MEDIUM, Guide.chanceLevel(Odds.GOOD)); assertEquals(Guide.Level.LOW, Guide.chanceLevel(0.649))
        assertEquals(99, Guide.pct(0.9999)); assertEquals(1, Guide.pct(0.001)); assertEquals(91, Guide.pct(0.9199))
        val strong = Guide.quality("strong|EURUSD", catalog)
        val weak = Guide.quality("weak|EURUSD", catalog)
        assertEquals(Guide.Level.HIGH, strong.level)
        assertTrue(strong.label, strong.label.matches(Regex("шанс висок · \\d\\d%")))
        assertTrue("${strong.edge} ${weak.edge}", strong.edge!! - weak.edge!! >= Guide.CONFLICT_GAP)
        assertEquals("шанс неясен", Guide.quality("nope|EURUSD", catalog).label)
        // Какво значи процентът — честно: не е шансът точно тази сделка да е на печалба.
        val why = Guide.explain(strong, "EUR/USD")
        assertTrue(why, why.startsWith("${strong.pct}% — колко вероятно е стратегията наистина да печели на EUR/USD. Сметнато от теста (100 сделки)"))
        assertTrue(why, why.contains("Това не е шансът точно тази сделка да е на печалба: печелят ~45 от 100 сделки, а печелившите са средно 2 пъти по-големи от губещите."))
        val prov = Guide.quality("prov|GBPUSD", catalog)
        assertTrue(prov.provisional); assertTrue(Guide.explain(prov, "GBP/USD").contains("предварителна"))
        assertTrue(Guide.explain(Guide.quality("nope|EURUSD", catalog), "EUR/USD").startsWith("Шансът е неясен"))
    }

    @Test fun dayOrSwingAndHowLong() {
        assertEquals("45 мин", Guide.span(45 * 60)); assertEquals("1,5 ч", Guide.span(90 * 60)); assertEquals("5 ч", Guide.span(5 * 3600))
        assertEquals("1,5 дни", Guide.span(36 * 3600)); assertEquals("2,5 дни", Guide.span(60 * 3600)); assertEquals("4 дни", Guide.span(4 * 86_400))
        val day = sig("a", "strong", 1, 1.1000, 1.0980, 1.1040)
        val held = Hold("strong|EURUSD", 20, 5 * 3600, 8 * 3600, 0.0)
        val d = Guide.style(day, held)
        assertFalse(d.swing); assertEquals("☀ Дневна · обикновено ~5 ч · в рамките на деня", d.full)
        val swing = Guide.style(day.copy(style = "swing"), Hold("strong|EURUSD", 20, 60 * 3600, 4 * 86_400, 0.32))
        assertTrue(swing.swing); assertEquals("🌙 Суинг · обикновено ~2,5 дни · държи и през нощта · ~3 от 10 остават през уикенда", swing.full)
        // Малко сделки — без число; часът на затваряне — от правилата на стратегията.
        assertEquals("☀ Дневна · часове", Guide.style(day, Hold("strong|EURUSD", 3, 3600, 7200, 0.0)).full)
        val closes = day.copy(exitRules = listOf("Затваряне до 22:00 Europe/Sofia."))
        assertEquals("☀ Дневна · часове · затваря до 22:00", Guide.style(closes, null).full)
        // Колко ще е отворена (за новините по пътя ѝ): 3/4 от сделките плюс чакането на поръчката, до часа на затваряне.
        assertEquals(14 * 3600L, Guide.horizon(day, null, now))
        assertEquals(12 * 3600L, Guide.horizon(day, held, now))
        assertEquals(11 * 3600L + 1800, Guide.horizon(closes, null, now))
    }

    @Test fun waitLongerBeforeNewsThatMovesMoreThanHalfTheStop() {
        val s = sig("a", "strong", 1, 1.1000, 1.0980, 1.1040)                       // стоп 20 п.
        val news = listOf(nfp(now + 40 * 60))
        assertEquals(60, Guide.waitBefore(s, news, move(0.0015), now, 15))             // мести 15 п. — над половин стоп
        assertEquals(60, Guide.waitBefore(s, news, emptyList(), now, 15))              // не се знае колко — по-сигурно
        assertEquals(15, Guide.waitBefore(s, news, move(0.0005), now, 15))
        assertEquals(0, Guide.waitBefore(s, news, move(0.0015), now, 0))
        val quotes = q("EURUSD" to 1.0990)
        val v = SignalNews.verdict(s, now, Settings(), quotes, news, null, false, TradeBook(), move(0.0015))!!
        assertTrue(v.action, v.news && v.action.startsWith("Изчакай — след 40 мин новина за USD"))
        assertEquals(1, SignalNews.verdict(s, now, Settings(), quotes, news, null, false, TradeBook(), move(0.0005))!!.tone)
    }

    @Test fun newsOnTheWayOfTheTrade() {
        fun at(min: Int, m: List<Chance.NewsMove>) = Guide.newsAhead("EURUSD", 0.0020, 10 * 3600L, listOf(nfp(now + min * 60L)), m, now)
        assertEquals(Guide.Level.HIGH, at(40, move(0.0015))!!.level); assertEquals(Guide.Level.MEDIUM, at(40, move(0.0005))!!.level)
        assertEquals(Guide.Level.MEDIUM, at(120, move(0.0015))!!.level); assertEquals(Guide.Level.LOW, at(120, move(0.0005))!!.level)
        assertEquals(Guide.Level.MEDIUM, at(300, move(0.0025))!!.level); assertEquals(Guide.Level.LOW, at(300, move(0.0015))!!.level)
        assertEquals(Guide.Level.HIGH, at(40, emptyList())!!.level)
        assertNull(at(11 * 60, move(0.0015)))                                           // след като сделката обикновено е затворена
        assertEquals("USD · Нови работни места — в 12:40 (след 1 ч 40 мин). Обикновено мести EUR/USD ~15 п. за 30 мин; стопът е на 20 п.",
            Guide.newsLine(at(100, move(0.0015))!!, "EURUSD", now))
    }

    @Test fun onePlanForTheSameTrade() {
        val a = sig("a", "strong", 1, 1.1000, 1.0980, 1.1040)
        val twin = sig("b", "close", 1, 1.1001, 1.0981, 1.1040, time = now - 200)      // същите нива (до 0,1 от риска)
        val other = sig("c", "weak", 1, 1.1010, 1.0970, 1.1060, time = now - 100)      // същата посока, други нива
        val quotes = q("EURUSD" to 1.0990)
        val su = setups(listOf(a, twin, other), quotes).single()
        assertEquals("a", su.lead.id); assertEquals(setOf("b"), su.twins); assertEquals(listOf("b", "c"), su.others.map { it.id })
        // Едно известие за трите.
        val (n, keys) = SignalNews.build(emptyList(), listOf(a, twin, other), now, Settings(), quotes, catalog = catalog) { false }.single()
        assertEquals(setOf("sig:a:new", "sig:b:new", "sig:c:new"), keys.toSet())
        assertTrue(n.body, n.body.contains("+ още 2 в същата посока"))
        // Нов сигнал за вече обявения план — тихо.
        val later = sig("d", "weak", 1, 1.1005, 1.0985, 1.1045)
        assertTrue(SignalNews.build(listOf(a, twin, other), listOf(a, twin, other, later), now, Settings(), quotes, catalog = catalog) { it == "sig:a:new" }.isEmpty())
    }

    @Test fun signalsAgainstEachOther() {
        val buy = sig("a", "strong", 1, 1.1000, 1.0980, 1.1040)
        val sell = sig("b", "weak", -1, 1.0980, 1.1000, 1.0940)
        val quotes = q("EURUSD" to 1.0990)
        // Ясно по-силната печели (с риск „среден“), по-слабата — пропусни.
        val list = setups(listOf(buy, sell), quotes)
        val win = list.first { it.dir > 0 }
        val lose = list.first { it.dir < 0 }
        assertEquals(Guide.Group.NOW, win.group); assertNull(win.skip)
        assertTrue(win.hazards.toString(), win.hazards.any { it.code == "conflict" && it.level == Guide.Level.MEDIUM && it.text.startsWith("По-слаба стратегия продава (Weak") })
        assertEquals(Guide.Group.SKIP, lose.group)
        assertTrue(lose.skip!!, lose.skip!!.startsWith("по-силна стратегия купува: Strong (шанс висок"))
        // Почти равни — пропусни и двете.
        val close = sell.copy(strategy = "close", strategyName = "Close")
        val both = setups(listOf(buy, close), quotes)
        assertTrue(both.all { it.group == Guide.Group.SKIP })
        assertTrue(both[0].skip!!, both[0].skip!!.startsWith("стратегиите спорят: Strong купува, Close продава."))
        assertEquals("⛔", Guide.step(both[0], now).icon)
    }

    @Test fun bestOfSeveralSignals() {
        val gold = sig("g", "strong", 1, 2010.0, 2000.0, 2030.0, pair = "XAUUSD", name = "XAU/USD")
        val eur = sig("e", "close", 1, 1.1000, 1.0980, 1.1040)
        val gbp = sig("p", "prov", 1, 1.2700, 1.2680, 1.2740, pair = "GBPUSD", name = "GBP/USD")
        val quotes = q("XAUUSD" to 2005.0, "EURUSD" to 1.0990, "GBPUSD" to 1.2690)
        val list = setups(listOf(eur, gbp, gold), quotes)
        assertEquals(listOf("g", "e", "p"), list.map { it.id })
        assertEquals(listOf(1, 2, 3), list.map { it.rank }); assertTrue(list[0].best); assertFalse(list[1].best)
        assertTrue(list[2].hazards.any { it.code == "provisional" })
        assertTrue(Guide.announce(list[0], now, MyNews.SIGNAL).body.contains("🏆 Най-добрият от 3 сигнала сега"))
        // Един-единствен — без „най-добър“.
        assertFalse(setups(listOf(eur), quotes).single().best)
    }

    @Test fun risksNow() {
        val s = sig("a", "strong", 1, 1.1000, 1.0980, 1.1040)
        val quotes = q("EURUSD" to 1.0990)
        assertTrue(setups(listOf(s), mapOf("EURUSD" to Quote(1.0990, now - 3600))).single().hazards.any { it.code == "stale" })
        // Току-що излязла новина.
        val just = setups(listOf(s), quotes, news = listOf(nfp(now - 600))).single()
        assertTrue(just.hazards.toString(), just.hazards.any { it.code == "just" && it.text.startsWith("Преди 10 мин излезе новина за USD") })
        // Петък следобед, суинг — уикендът.
        val friday = ZonedDateTime.of(2026, 12, 11, 18, 0, 0, 0, MarketTime.SOFIA).toEpochSecond()            // 11:00 в Ню Йорк
        val swing = s.copy(style = "swing", signalTime = friday - 300, validUntil = friday + 4 * 3600)
        val w = Guide.setups(listOf(swing), emptyList(), friday, Settings(), mapOf("EURUSD" to Quote(1.0990, friday)), emptyList(), null, false, TradeBook(), catalog,
            emptyList()).single()
        assertTrue(w.hazards.toString(), w.hazards.any { it.code == "weekend" })
        // Моя сделка на инструмента: в същата посока — удвоява риска; в обратната — указанието е „не отваряй и двете“.
        val mine = MyTrade("t1", "z", "x-H1", "EMA", "EURUSD", "EUR/USD", dir = 1, entry = 1.0950, lots = 0.1, stop = 1.0920, openedAt = now - 3600)
        val same = setups(listOf(s), quotes, trades = TradeBook(open = listOf(mine))).single()
        assertTrue(same.hazards.any { it.code == "same" && it.text == "Вече имаш покупка EUR/USD (EMA) — втора сделка удвоява риска" }); assertEquals(listOf("t1"), same.mine)
        val against = setups(listOf(s), quotes, trades = TradeBook(open = listOf(mine.copy(dir = -1, stop = 1.0980)))).single()
        assertEquals(Guide.Level.HIGH, against.risk)
        assertEquals("Имаш сделка в обратната посока — не отваряй и двете", Guide.step(against, now).text)
        // Моя поръчка в обратната посока.
        val order = MyTrades.place(sig("z", "weak", -1, 1.0970, 1.0990, 1.0930), -1, "stop", 1.0970, 0.1, 1.0990, 1.0930, null, now - 60, "USD")
        val withOrder = setups(listOf(s), quotes, trades = TradeBook(orders = listOf(order))).single()
        assertEquals("Имаш поръчка в обратната посока — не дръж и двете", Guide.step(withOrder, now).text)
        assertTrue(withOrder.hazards.any { it.text == "Имаш поръчка Sell Stop на 1,097 в обратната посока — не дръж и двете" })
        // Сигналът, по който имам поръчка, не е план — той е в „Моите сделки“.
        val placed = MyTrades.place(s, 1, "stop", 1.1000, 0.1, 1.0980, 1.1040, null, now, "USD")
        assertTrue(setups(listOf(s), quotes, trades = TradeBook(orders = listOf(placed))).isEmpty())
        // Нисък шанс — казва се направо като риск (не само с цвета); при висок — не.
        val weak = setups(listOf(sig("w", "weak", 1, 1.1000, 1.0980, 1.1040)), quotes).single()
        assertEquals(Guide.Level.LOW, weak.quality.level)
        assertTrue(weak.hazards.toString(), weak.hazards.any { it.code == "chance" && it.level == Guide.Level.MEDIUM &&
            it.text == "Шансът е нисък — стратегията може изобщо да не печели на EUR/USD. По-сигурно: по-силен сигнал или пропусни" })
        assertTrue(setups(listOf(s), quotes).single().hazards.none { it.code == "chance" })
        // „Късно — не влизай“ казва и защо (под указанието).
        val open = Signal("o", "strong", strategyName = "Strong", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", tfLabel = "1 час", status = "open",
            signalTime = now - 3600, dir = 1, fillPrice = 1.1000, fillTime = now - 3000, stop = 1.0980, stop0 = 1.0980, tp1 = 1.1040)
        val lateSu = setups(listOf(open), q("EURUSD" to 1.1015)).single()
        val late = Guide.step(lateSu, now)
        assertEquals("Късно — не влизай", late.text); assertEquals(-1, late.tone)
        assertEquals("Цената избяга с повече от половин риск — печалбата спрямо риска вече е лоша. Цената е 0,75R над входа на модела 1,1 (в посоката на сделката).", late.detail)
        // Късно — не се влиза, затова и „Лот по сметки“ няма; навреме — лотът е за входа сега (текущата цена), като в „СЕГА“.
        assertTrue(Guide.sizeLegs(lateSu).isEmpty())
        assertEquals(listOf(Guide.SizeLeg("", 1, 1.1002, 1.0980)), Guide.sizeLegs(setups(listOf(open), q("EURUSD" to 1.1002)).single()))
    }

    @Test fun oneClearNotificationPerPlan() {
        val s = sig("a", "strong", 1, 1.1000, 1.0980, 1.1040)
        val quotes = q("EURUSD" to 1.0990)
        val (n, keys) = SignalNews.build(emptyList(), listOf(s), now, Settings(), quotes, catalog = catalog) { false }.single()
        val pct = Guide.quality("strong|EURUSD", catalog).pct
        assertEquals("📡 EUR/USD · КУПИ · ☀ Дневна · шанс висок · $pct%", n.title)
        val lines = n.body.split("\n")
        assertEquals("✅ Сложи Buy Stop на 1,1 · стоп 1,098 · цел 1,104", lines[0])
        assertEquals("☀ Дневна · часове · Strong (1 час)", lines[1])
        assertEquals("Риск сега: нисък", lines[2])
        assertTrue(lines[3], lines[3].startsWith("👉 Сложиш ли поръчката — натисни „✅ Сложих поръчката“"))
        assertEquals("EUR/USD: покупка, дневна. Шанс висок, $pct процента. Сложи Buy Stop на 1,1. Стоп 1,098, цел 1,104.", n.speech)
        assertEquals(listOf("sig:a:new"), keys); assertTrue(n.notify && n.speak)
        // Изпълнената поръчка на обявения сигнал и преместеният стоп — тихо; изходът и отмяната — само в историята.
        val open = s.copy(status = "open", dir = 1, fillPrice = 1.1000, fillTime = now - 60, stop = 1.0980, stop0 = 1.0980, tp1 = 1.1040)
        assertTrue(SignalNews.build(listOf(s), listOf(open), now, Settings(), quotes, catalog = catalog) { it == "sig:a:new" }.isEmpty())
        assertTrue(SignalNews.build(listOf(open), listOf(open.copy(stop = 1.0990)), now, Settings(speakStops = true), quotes, catalog = catalog) { false }.isEmpty())
        val gone = SignalNews.build(listOf(s), listOf(s.copy(status = "cancelled", reason = "expired", exitTime = now - 60)), now, Settings(), quotes, catalog = catalog) { false }
            .single().first
        assertFalse(gone.notify); assertFalse(gone.speak)
    }

    @Test fun waitForTheNewsThenGo() {
        val s = sig("a", "strong", 1, 1.1000, 1.0980, 1.1040)
        val quotes = q("EURUSD" to 1.0990)
        val news = listOf(nfp(now + 40 * 60))
        // Първото предупреждение — в самия сигнал: изчакай, и с какви нива след новината.
        val (w, keys) = SignalNews.build(emptyList(), listOf(s), now, Settings(), quotes, news, catalog = catalog) { false }.single()
        assertTrue(w.title, w.title.endsWith("· ☀ Дневна · изчакай новината"))
        assertTrue(w.body, w.body.startsWith("⏳ Изчакай — след 40 мин новина за USD"))
        assertTrue(w.body, w.body.contains("\nСлед новината: Buy Stop 1,1 · стоп 1,098 · цел 1,104\n"))
        assertEquals(listOf("sig:a:new", "sig:a:wait"), keys)
        val seen = keys.toMutableSet()
        // Още преди новината — нищо ново.
        val mid = now + 1200
        assertTrue(SignalNews.build(listOf(s), listOf(s), mid, Settings(), mapOf("EURUSD" to Quote(1.0990, mid)), news, catalog = catalog) { it in seen }.isEmpty())
        // 16 мин след новината (паузата е 15 мин) — „сега може“ с указанието.
        val after = now + 56 * 60
        val later = mapOf("EURUSD" to Quote(1.0990, after))
        val (go, goKeys) = SignalNews.build(listOf(s), listOf(s), after, Settings(), later, news, catalog = catalog) { it in seen }.single()
        assertTrue(go.title, go.title.endsWith("· сега може"))
        assertTrue(go.body, go.body.startsWith("Новината мина.\n✅ Сложи Buy Stop на 1,1"))
        assertTrue(go.speech, go.speech.startsWith("EUR/USD: новината мина. Покупка, дневна."))
        assertEquals(listOf("sig:a:go"), goKeys); assertTrue(go.speak)
        seen.addAll(goKeys)
        assertTrue(SignalNews.build(listOf(s), listOf(s), after + 900, Settings(), later, news, catalog = catalog) { it in seen }.isEmpty())
        // Цената избяга по време на новината — „пропусни“, без глас.
        val (skip, _) = SignalNews.build(listOf(s), listOf(s), after, Settings(), mapOf("EURUSD" to Quote(1.1020, after)), news, catalog = catalog) { it in keys }.single()
        assertTrue(skip.title, skip.title.endsWith("· пропусни")); assertFalse(skip.speak); assertTrue(skip.notify)
    }

    @Test fun ordersPlacedAtTheBroker() {
        val oco = Signal("o", "strong", strategyName = "Strong", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", tfLabel = "1 час", status = "pending",
            signalTime = now - 900, validUntil = now + 4 * 3600,
            orders = listOf(Order(1, entry = 1.1000, stop = 1.0980, tp1 = 1.1040), Order(-1, entry = 1.0960, stop = 1.0980, tp1 = 1.0920)))
        val buy = MyTrades.place(oco, 1, "stop", 1.1000, 0.1, 1.0980, 1.1040, null, now - 600, "USD")
        val sell = MyTrades.place(oco, -1, "stop", 1.0960, 0.1, 1.0980, 1.0920, null, now - 600, "USD")
        assertEquals("Buy Stop", buy.name); assertEquals("Sell Stop", sell.name); assertEquals(now + 4 * 3600, buy.validUntil)
        assertEquals("stop", MyTrades.orderType(1, 1.1000, 1.0990)); assertEquals("limit", MyTrades.orderType(1, 1.1000, 1.1010))
        assertEquals("stop", MyTrades.orderType(-1, 1.0960, 1.0990)); assertEquals("limit", MyTrades.orderType(-1, 1.1000, 1.0990))
        val book = TradeBook(orders = listOf(buy, sell))
        // Свещта, в която е сложена, не се брои; следващата стига покупката — сделка на 1,1, а продажбата се маха с указание.
        val start = Math.floorDiv(now - 600, 900L) * 900
        val bars = listOf(bar(start, 1.0990, 1.1010, 1.0955, 1.0995), bar(start + 900, 1.0995, 1.1004, 1.0990, 1.1002))
        val (filled, notes) = MyTrades.orders(book, q("EURUSD" to 1.1002), listOf(oco), now, false) { bars }
        assertTrue(filled.orders.isEmpty())
        val t = filled.open.single()
        assertEquals(1.1000, t.entry, 1e-9); assertEquals(1, t.dir); assertTrue(t.follow); assertEquals(0.0020, t.risk!!, 1e-9); assertEquals(now, t.openedAt)
        val n = notes.single()
        assertEquals("💼 Твоята поръчка · EUR/USD се изпълни", n.title)
        assertTrue(n.body, n.body.contains("Изтрий другата поръчка (Sell Stop на 1,096) при брокера — тук я махнах."))
        assertEquals(listOf(t.id), n.about)
        // Стратегията отмени поръчката — „изтрий я“, тук се маха.
        val cancelled = oco.copy(status = "cancelled", reason = "cancel", exitTime = now - 60)
        val (gone, out) = MyTrades.orders(TradeBook(orders = listOf(buy)), q("EURUSD" to 1.0990), listOf(cancelled), now, false)
        assertTrue(gone.orders.isEmpty() && gone.open.isEmpty())
        assertEquals("💼 Твоята поръчка · изтрий я · EUR/USD", out.single().title)
        assertTrue(out.single().body, out.single().body.startsWith("Изтрий Buy Stop 0,1 лота на 1,1 при брокера — стратегията я отмени."))
        // Срокът ѝ мина.
        val expired = MyTrades.orders(TradeBook(orders = listOf(buy.copy(validUntil = now - 60))), q("EURUSD" to 1.0990), listOf(oco), now, false).second.single()
        assertTrue(expired.body, expired.body.contains("изтече в 10:59"))
        // Важна новина след 25 мин, поръчката е на 5 п. от цената, а новината мести ~15 п. — по-сигурно я изтрий до след новината.
        val news = listOf(nfp(now + 25 * 60))
        val (warned, w) = MyTrades.orders(TradeBook(orders = listOf(buy)), q("EURUSD" to 1.0995), listOf(oco), now, false, news, move(0.0015))
        val a = w.single()
        assertEquals("order:${buy.id}:news:nfp", a.key)
        assertTrue(a.body, a.body.contains("Buy Stop 0,1 лота на 1,1 е на 5 п. от цената, а новината обикновено мести EUR/USD ~15 п."))
        assertTrue(a.body, a.body.contains("изтрий я сега и я сложи пак след 11:40"))
        assertTrue(MyTrades.orders(warned, q("EURUSD" to 1.0995), listOf(oco), now + 60, false, news, move(0.0015)).second.isEmpty())
        // Далеч от цената — без съвет.
        assertTrue(MyTrades.orders(TradeBook(orders = listOf(buy)), q("EURUSD" to 1.0950), listOf(oco), now, false, news, move(0.0015)).second.isEmpty())
        // „✅ Изпълни се“ на ръка — с цената от брокера; другата поръчка се маха.
        val manual = MyTrades.fill(book, sell.id, 1.0958, now)
        assertEquals(1.0958, manual.open.single().entry, 1e-9); assertEquals(-1, manual.open.single().dir); assertTrue(manual.orders.isEmpty())
    }

    @Test fun twoOrdersWhenOnlyOneStillHolds() {
        // Две поръчки около диапазона: купува над 1,1 (стоп 1,098), продава под 1,096 (стоп 1,0985).
        val oco = Signal("o", "strong", strategyName = "Strong", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", tfLabel = "1 час", status = "pending",
            signalTime = now - 900, validUntil = now + 4 * 3600,
            orders = listOf(Order(1, entry = 1.1000, stop = 1.0980, tp1 = 1.1040), Order(-1, entry = 1.0960, stop = 1.0985, tp1 = 1.0920)))
        // Цената е между двата стопа — важат и двете.
        val both = setups(listOf(oco), q("EURUSD" to 1.0982)).single()
        assertTrue(both.verdict!!.both); assertEquals(0, both.side); assertTrue(both.voided.isEmpty())
        assertEquals("Сложи Buy Stop на 1,1 и Sell Stop на 1,096", both.verdict!!.action)
        assertEquals(2, Guide.levels(oco, 1.0982).size)
        // „Лот по сметки“ — за всяка поръчка, на нейния вход (не на текущата цена).
        assertEquals(listOf(Guide.SizeLeg("Buy Stop 1,1", 1, 1.1000, 1.0980), Guide.SizeLeg("Sell Stop 1,096", -1, 1.0960, 1.0985)), Guide.sizeLegs(both))
        // Цената мина стопа на продажбата — тя не важи: само Buy Stop, посоката е „купи“ и се казва защо не и другата (за да не се сложи и тя).
        val one = setups(listOf(oco), q("EURUSD" to 1.0990)).single()
        val v = one.verdict!!
        assertFalse(v.both); assertEquals(1, one.side); assertEquals(Guide.Group.NOW, one.group)
        assertEquals("Сложи Buy Stop на 1,1", v.action); assertEquals(1, v.plan!!.dir)
        assertEquals(listOf("Buy Stop 1,1 · стоп 1,098 · цел 1,104"), Guide.levels(oco, 1.0990))
        assertEquals(listOf("Sell Stop 1,096 — не: цената мина стопа ѝ (1,0985)"), one.voided)
        assertEquals(listOf(Guide.SizeLeg("", 1, 1.1000, 1.0980)), Guide.sizeLegs(one))
        val n = Guide.announce(one, now, "📡")
        assertTrue(n.title, n.title.startsWith("📡 EUR/USD · КУПИ · "))
        assertTrue(n.body, n.body.startsWith("✅ Сложи Buy Stop на 1,1 · стоп 1,098 · цел 1,104"))
        assertTrue(n.body, n.body.contains("✖ Sell Stop 1,096 — не: цената мина стопа ѝ (1,0985)"))
        assertFalse(n.body, n.body.contains("Нивата:"))
        assertTrue(n.speech, n.speech.startsWith("EUR/USD: покупка, дневна."))
        // Без цена не се знае коя важи — двете нива, „две поръчки“.
        val unknown = setups(listOf(oco), emptyMap()).single()
        assertEquals(0, unknown.side); assertTrue(unknown.voided.isEmpty()); assertEquals(2, Guide.levels(oco, null).size)
        assertEquals(listOf(1.1000, 1.0960), Guide.sizeLegs(unknown).map { it.entry })
    }

    @Test fun stopMovesOnlyWhenTheyMatter() {
        val t = MyTrade("t1", "a", "strong", "Strong", "EURUSD", "EUR/USD", dir = 1, entry = 1.1000, lots = 0.1, stop = 1.0950, tp1 = 1.1050,
            openedAt = now - 3600, risk = 0.0050, modelStop = 1.0950)
        assertFalse(MyTrades.meaningful(t, 1.0955))           // 0,1R — само обърква
        assertTrue(MyTrades.meaningful(t, 1.0965))            // 0,3R
        assertTrue(MyTrades.meaningful(t, 1.1000))            // на входа
        assertTrue(MyTrades.meaningful(t, 1.0940))            // отдалечава се — казва се винаги
        val open = Signal("a", "strong", strategyName = "Strong", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", tfLabel = "1 час", status = "open",
            signalTime = now - 7200, dir = 1, fillPrice = 1.1000, fillTime = now - 3600, stop = 1.0950, stop0 = 1.0950, tp1 = 1.1050)
        fun check(book: TradeBook, stop: Double) = MyTrades.check(book, emptyMap(), listOf(open.copy(stop = stop)), now, false)
        // „Моите нива“: стопът на стратегията се казва веднъж — когато стигне входа.
        val (b1, a1) = check(TradeBook(open = listOf(t)), 1.0970)
        assertTrue(a1.isEmpty()); assertEquals(1.0970, b1.open.single().modelStop!!, 1e-9)
        val (b2, a2) = check(b1, 1.1000)
        assertTrue(a2.single().key, a2.single().key.endsWith(":stop:be"))
        assertTrue(check(b2, 1.1010).second.isEmpty())
        // „Следвай стратегията“ без автоматичното следене: само когато си струва.
        val follow = TradeBook(open = listOf(t.copy(follow = true)))
        assertTrue(check(follow, 1.0955).second.isEmpty())
        assertTrue(check(follow, 1.0970).second.single().body.contains("Премести го при брокера"))
    }

    @Test fun whatToDoWithMyTradeNow() {
        val quote = Quote(1.1004, now)
        val first = Guide.forTrade(trade(listOf(MyTrades.TODO_LEVELS)), null, quote, emptyList(), emptyList(), now)
        assertEquals("Сложи при брокера стоп 1,098 и цел 1,104", first.text); assertEquals(MyTrades.TODO_LEVELS, first.ack)
        var book = MyTrades.ack(TradeBook(open = listOf(trade(listOf(MyTrades.TODO_LEVELS)))), "t1", MyTrades.TODO_LEVELS)
        val t = book.open.single()
        assertTrue(t.todo.isEmpty())
        assertEquals("Държи · стоп 1,098 · цел 1,104", Guide.forTrade(t, null, quote, emptyList(), emptyList(), now).text)
        // Новина след 40 мин: на +0,6R — стопът на входа; на +0,2R, а новината мести повече от разстоянието до стопа — затвори; мести малко — държи.
        val news = listOf(nfp(now + 40 * 60))
        val be = Guide.forTrade(t, null, Quote(1.1012, now), news, move(0.0030), now)
        assertEquals("Премести стопа на входа 1,1 преди новината (USD в 11:40)", be.text); assertEquals("news:nfp", be.ack)
        assertTrue(be.detail, be.detail.startsWith("След 40 мин: USD Нови работни места.\nСделката е на +0,6R"))
        assertEquals("Затвори преди новината (USD в 11:40) — сега си на +0,2R", Guide.forTrade(t, null, quote, news, move(0.0030), now).text)
        assertEquals("Можеш да държиш през новината (USD в 11:40)", Guide.forTrade(t, null, quote, news, move(0.0005), now).text)
        // „✅ Направих го“ — указанието за новината не се повтаря.
        book = MyTrades.ack(book, "t1", "news:nfp")
        assertEquals("Държи · стоп 1,098 · цел 1,104", Guide.forTrade(book.open.single(), null, quote, news, move(0.0030), now).text)
        // Петък следобед — реши за уикенда (дневна: по-сигурно затвори).
        val friday = ZonedDateTime.of(2026, 12, 11, 19, 0, 0, 0, MarketTime.SOFIA).toEpochSecond()
        val w = Guide.forTrade(t, null, Quote(1.1004, friday), emptyList(), emptyList(), friday)
        assertEquals("Петък: реши дали да я държиш през уикенда", w.text); assertTrue(w.detail, w.detail.startsWith("Дневна"))
    }

    @Test fun newsReminderSaysWhatToDo() {
        val book = TradeBook(open = listOf(trade()))
        val advise = { e: CalendarEvent, g: MyNews.Group -> listOf("👉 ${g.name}: " + Guide.beforeNews(g.trades.single(), e, 1.1012, null, now).text) }
        val soon = MyTrades.reminders(book, emptyList(), listOf(nfp(now + 28 * 60)), now, true, advise = advise).single()
        assertTrue(soon.title, soon.title.startsWith("💼 Новина след 28 мин"))
        assertTrue(soon.body, soon.body.contains("👉 EUR/USD: Премести стопа на входа 1,1 преди новината (USD в 11:28)"))
        assertFalse(soon.body, soon.body.contains("не го мести по-близо"))
        assertTrue(soon.speech, soon.speech.endsWith("Съвет: премести стопа на входа 1,1 преди новината (USD в 11:28)."))
        // 40 мин преди — още е рано: указанието идва 30 мин преди новината.
        assertTrue(MyTrades.reminders(book, emptyList(), listOf(nfp(now + 40 * 60)), now, true, advise = advise).isEmpty())
    }

    @Test fun buttonsDoWhatTheStepSays() {
        val quote = Quote(1.1004, now)
        val news = listOf(nfp(now + 40 * 60))
        val t = trade()
        // Преди новината: „✅ Преместих го“ (стопът на входа и в дневника), „Затвори“ (формата) или „Разбрах“ (само отбелязва).
        val be = Guide.forTrade(t, null, Quote(1.1012, now), news, move(0.0030), now)
        assertEquals(Guide.Act.BREAKEVEN, be.act)
        assertEquals(Guide.Act.CLOSE, Guide.forTrade(t, null, quote, news, move(0.0030), now).act)
        assertEquals(Guide.Act.DONE, Guide.forTrade(t, null, quote, news, move(0.0005), now).act)
        assertEquals(Guide.Act.DONE, Guide.forTrade(trade(listOf(MyTrades.TODO_LEVELS)), null, quote, emptyList(), emptyList(), now).act)
        assertEquals(Guide.Act.STOP, Guide.forTrade(trade(listOf(MyTrades.TODO_LEVELS)).copy(stop = null), null, quote, emptyList(), emptyList(), now).act)
        assertEquals(Guide.Act.NONE, Guide.forTrade(t, null, quote, emptyList(), emptyList(), now).act)
        val moved = MyTrades.breakeven(TradeBook(open = listOf(t)), "t1", be.ack!!).open.single()
        assertEquals(1.1000, moved.stop!!, 1e-9)
        assertEquals("Държи · стоп 1,1 · цел 1,104", Guide.forTrade(moved, null, Quote(1.1012, now), news, move(0.0030), now).text)
        // „Следвай стратегията“: нейният стоп още е назад — твоят остава на входа и не се казва да го върнеш; щом мине пред него — следва я пак.
        val open = Signal("a", "strong", strategyName = "Strong", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", tfLabel = "1 час", status = "open",
            signalTime = now - 7200, dir = 1, fillPrice = 1.1000, fillTime = now - 3600, stop = 1.0980, stop0 = 1.0980, tp1 = 1.1040)
        val follow = moved.copy(follow = true, modelStop = 1.0980)
        val kept = MyTrades.track(follow, open.copy(stop = 1.0985), emptyList(), null, now) { null }
        assertEquals(1.1000, kept.trade.stop!!, 1e-9); assertEquals(1.0985, kept.trade.modelStop!!, 1e-9); assertTrue(kept.notes.isEmpty())
        assertTrue(MyTrades.check(TradeBook(open = listOf(follow)), emptyMap(), listOf(open.copy(stop = 1.0985)), now, false).second.isEmpty())
        assertEquals(1.1010, MyTrades.track(follow, open.copy(stop = 1.1010), emptyList(), null, now) { null }.trade.stop!!, 1e-9)
        // Стратегията излезе, а ти следиш твоите нива: „Затвори“ или „Държа я“ — после не се повтаря.
        val exit = Guide.forTrade(t, open.copy(status = "closed", reason = "sl", exitTime = now - 60), quote, emptyList(), emptyList(), now)
        assertEquals("Стратегията излезе — помисли дали да затвориш и ти", exit.text); assertEquals(Guide.Act.CLOSE, exit.act)
        val held = MyTrades.ack(TradeBook(open = listOf(t)), "t1", exit.ack!!).open.single()
        assertEquals("Държи · стоп 1,098 · цел 1,104", Guide.forTrade(held, open.copy(status = "closed", reason = "sl", exitTime = now - 60), quote, emptyList(), emptyList(), now).text)
    }

    @Test fun whatToDoWithMyOrderNow() {
        val s = sig("a", "strong", 1, 1.1000, 1.0980, 1.1040)
        val o = MyTrades.place(s, 1, "stop", 1.1000, 0.1, 1.0980, 1.1040, null, now - 600, "USD")
        val wait = Guide.forOrder(o, s, Quote(1.0990, now), emptyList(), emptyList(), now)
        assertEquals("Чака цената: Buy Stop на 1,1", wait.text); assertEquals(1, wait.tone); assertNull(wait.ack)
        assertEquals("Сега 1,099 — на 10 п. от входа. Ще ти кажа, когато се изпълни · важи до 15:00.", wait.detail)
        // Новина след 25 мин, поръчката е на 5 п. от цената, а новината мести ~15 п.: по-сигурно я изтрий. „Оставям я“ — не се повтаря, и известието също.
        val news = listOf(nfp(now + 25 * 60))
        val near = Guide.forOrder(o, s, Quote(1.0995, now), news, move(0.0015), now)
        assertEquals("Новина за USD в 11:25 — по-сигурно изтрий поръчката и я сложи пак след 11:40", near.text); assertEquals("news:nfp", near.ack)
        assertTrue(near.detail, near.detail.contains("Buy Stop 0,1 лота на 1,1 е на 5 п. от цената, а новината обикновено мести EUR/USD ~15 п."))
        val kept = MyTrades.ack(TradeBook(orders = listOf(o)), o.id, near.ack!!)
        assertEquals(wait.text, Guide.forOrder(kept.orders.single(), s, Quote(1.0995, now), news, move(0.0015), now).text)
        assertTrue(MyTrades.orders(kept, q("EURUSD" to 1.0995), listOf(s), now, false, news, move(0.0015)).second.isEmpty())
        // Далеч от цената — новината не я засяга; стратегията я отмени — изтрий я.
        assertEquals(1, Guide.forOrder(o, s, Quote(1.0950, now), news, move(0.0015), now).tone)
        val gone = Guide.forOrder(o, s.copy(status = "cancelled", reason = "cancel"), Quote(1.0990, now), emptyList(), emptyList(), now)
        assertEquals("Изтрий я при брокера — стратегията я отмени", gone.text); assertEquals(-1, gone.tone)
    }
}
