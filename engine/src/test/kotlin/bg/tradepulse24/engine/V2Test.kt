package bg.tradepulse24.engine

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.OffsetDateTime

/** Версия 2: платени AI доставчици, нови източници, ред на резултатите, прелистване на календара, моите сделки. */
class V2Test {
    private val now = OffsetDateTime.parse("2026-12-04T14:00:00Z").toEpochSecond()
    private fun temp(): File = Files.createTempDirectory("v2").toFile()
    private fun openAi(text: String) = HttpResponse(200, """{"choices":[{"message":{"role":"assistant","content":${JsonPrimitive(text)}}}]}""")
    private fun claude(text: String) = HttpResponse(200, """{"id":"msg_1","type":"message","role":"assistant","content":[{"type":"thinking","thinking":""},{"type":"text","text":${JsonPrimitive(text)}}],"stop_reason":"end_turn"}""")

    // ------------------------------------------------------------------ AI

    @Test fun claudeRequestShape() {
        val body = JSON.parseToJsonElement(Claude.body("claude-opus-5-5", listOf(
            ChatMessage("system", "правила"), ChatMessage("user", "контекст"), ChatMessage("assistant", "Разбрах."), ChatMessage("user", "въпрос"), ChatMessage("user", "още")), 900)).jsonObject
        assertEquals("правила", body["system"]!!.jsonPrimitive.content)
        val roles = body["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("user", "assistant", "user"), roles)
        assertEquals("въпрос\n\nеще".replace("еще", "още"), body["messages"]!!.jsonArray[2].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("low", body["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals("default", body["fallbacks"]!!.jsonPrimitive.content)
        assertEquals(16000, body["max_tokens"]!!.jsonPrimitive.content.toInt())
        assertNull("без температура", body["temperature"])
        val h = Claude.headers(" key ", "claude-opus-5-5")
        assertEquals("key", h["x-api-key"]); assertEquals("2026-10-21", h["anthropic-version"]); assertEquals("server-side-fallback-2026-07-01", h["anthropic-beta"])
        val haiku = JSON.parseToJsonElement(Claude.body("claude-haiku-5-5", listOf(ChatMessage("user", "x")), 100)).jsonObject
        assertNull(haiku["fallbacks"]); assertNull(Claude.headers("k", "claude-haiku-5-5")["anthropic-beta"])
        val old = JSON.parseToJsonElement(Claude.body("claude-haiku-4-5", listOf(ChatMessage("user", "x")), 100)).jsonObject
        assertNull("старите модели не приемат effort", old["output_config"])
    }

    @Test fun claudeResponses() {
        assertEquals("Здравей", Claude.text(claude("Здравей").body))
        try { Claude.text("""{"content":[],"stop_reason":"refusal","stop_details":{"type":"refusal","category":"cyber"}}"""); fail() }
        catch (e: AiProblem) { assertEquals("refusal", e.code); assertTrue(e.message!!.contains("cyber")) }
        try { Claude.text("""{"content":[{"type":"thinking","thinking":""}],"stop_reason":"max_tokens"}"""); fail() }
        catch (e: AiProblem) { assertEquals("empty", e.code) }
    }

    @Test fun paidProvidersOrderLimitAndBulk() {
        val dir = temp()
        var openaiBody = ""
        var claudeCalls = 0
        val http = FakeHttp()
            .on("api.openai.com/v1/models", 200, """{"data":[{"id":"gpt-realtime"},{"id":"gpt-5"},{"id":"gpt-5-mini"},{"id":"gpt-4o-mini"},{"id":"gpt-5-mini-2025-08-07"}]}""")
            .on("api.openai.com/v1/chat") { _, b -> openaiBody = b!!; openAi("от OpenAI") }
            .on("api.anthropic.com/v1/messages") { _, b -> claudeCalls++; assertTrue(b!!.contains("claude-opus-5-5")); claude("от Claude") }
            .on("api.groq.com/openai/v1/models", 200, """{"data":[{"id":"llama-3.3-70b-versatile"}]}""")
            .on("api.groq.com/openai/v1/chat") { _, _ -> openAi("""{"items":[]}""") }
        val keys = mapOf(AiClient.OPENAI to "o", AiClient.CLAUDE to "c", AiClient.GROQ to "g")
        val ai = AiClient(http, keys, File(dir, "ai.json"), listOf(AiClient.OPENAI, AiClient.CLAUDE, AiClient.GROQ), paidLimit = 2)
        // Масовата работа — само безплатните.
        assertEquals(AiClient.GROQ, ai.complete(listOf(ChatMessage("user", "x")), now, bulk = true, json = true).provider)
        assertEquals(0, ai.paidToday(now))
        val a = ai.complete(listOf(ChatMessage("user", "въпрос")), now)
        assertEquals(AiClient.OPENAI, a.provider); assertEquals("gpt-5-mini", a.model); assertTrue(a.paid)
        val body = JSON.parseToJsonElement(openaiBody).jsonObject
        assertNull("моделите с разсъждение не приемат температура", body["temperature"])
        assertEquals("low", body["reasoning_effort"]!!.jsonPrimitive.content)
        assertNotNull(body["max_completion_tokens"])
        assertEquals(1, ai.paidToday(now))
        // OpenAI отказва ключа → Claude.
        http.on("api.openai.com/v1/chat", 401, """{"error":{"message":"Incorrect API key"}}""")
        val ai2 = AiClient(FakeHttp().on("api.openai.com/v1/models", 200, """{"data":[{"id":"gpt-5-mini"}]}""").on("api.openai.com/v1/chat", 401, """{"error":{"message":"bad key"}}""")
            .on("api.anthropic.com/v1/messages") { _, _ -> claudeCalls++; claude("от Claude") }
            .on("api.groq.com/openai/v1/models", 200, """{"data":[{"id":"llama-3.3-70b-versatile"}]}""").on("api.groq.com/openai/v1/chat") { _, _ -> openAi("от Groq") },
            keys, File(dir, "ai.json"), listOf(AiClient.OPENAI, AiClient.CLAUDE, AiClient.GROQ), paidLimit = 2)
        assertEquals(AiClient.CLAUDE, ai2.complete(listOf(ChatMessage("user", "x")), now).provider)
        assertEquals(2, ai2.paidToday(now))
        // Лимитът е достигнат → безплатният Groq.
        val c = ai2.complete(listOf(ChatMessage("user", "x")), now)
        assertEquals(AiClient.GROQ, c.provider); assertFalse(c.paid)
        assertEquals("на следващия ден броячът е нула", 0, ai2.paidToday(now + 86400))
        dir.deleteRecursively()
    }

    @Test fun customProviderAndOrder() {
        val dir = temp()
        var url = ""
        val http = FakeHttp().on("example.com") { u, b -> url = u; assertTrue(b!!.contains("\"my-model\"")); openAi("ок") }
        val ai = AiClient(http, mapOf(AiClient.CUSTOM to "k"), File(dir, "ai.json"), listOf(AiClient.CUSTOM), mapOf(AiClient.CUSTOM to "my-model"), "https://example.com/v1/chat/completions")
        assertEquals("ок", ai.complete(listOf(ChatMessage("user", "x")), now).text)
        assertEquals("https://example.com/v1/chat/completions", url)
        assertNull(AiClient.customUrl("не е адрес"))
        assertEquals(AiClient.ALL.size, AiClient.normalize(listOf(AiClient.GEMINI, "непознат")).size)
        assertEquals(AiClient.GEMINI, AiClient.normalize(listOf(AiClient.GEMINI)).first())
        // Стари настройки само с Groq и Gemini получават и новите доставчици; моделите за Groq/Gemini се пазят.
        val f = File(dir, "settings.json"); f.writeText("""{"aiOrder":["gemini","groq"],"groqModel":"x"}""")
        val s = Settings.load(f)
        assertEquals(listOf(AiClient.GEMINI, AiClient.GROQ), s.aiOrder.take(2)); assertEquals(AiClient.ALL.size, s.aiOrder.size)
        assertEquals("x", s.model(AiClient.GROQ))
        assertTrue(Keys(extra = mapOf("anthropic" to "k")).hasAi); assertFalse(Keys(extra = mapOf("anthropic" to "k")).hasFreeAi)
        dir.deleteRecursively()
    }

    // ------------------------------------------------------------------ източници

    @Test fun feedsMergeKeepsEditsAndCustom() {
        val custom = Feeds.custom("Мой", "https://example.com/rss")
        val saved = listOf(Feeds.DEFAULT.first { it.id == "fxstreet" }.copy(url = "https://my.example/rss", edited = true, enabled = false), custom)
        val merged = Feeds.merge(saved)
        val fx = merged.first { it.id == "fxstreet" }
        assertEquals("https://my.example/rss", fx.url); assertFalse(fx.enabled)
        assertTrue(merged.any { it.id == "statcan" && it.kind == "official" })
        assertTrue(merged.any { it.id == custom.id && it.custom })
        // Върнат стар адрес → вече не е „сменен“.
        assertFalse(Feeds.merge(listOf(fx.copy(url = Feeds.DEFAULT.first { it.id == "fxstreet" }.url))).first { it.id == "fxstreet" }.edited)
    }

    @Test fun newsApis() {
        val feed = Feeds.DEFAULT.first { it.id == Feeds.FINNHUB }
        val fh = NewsApi.finnhub("""[{"category":"forex","datetime":${now - 600},"headline":"Dollar slips as Fed cut bets rise","id":1,"related":"","source":"Reuters","summary":"The dollar fell.","url":"https://x"}]""", feed, now)
        assertEquals(1, fh.size); assertEquals("Reuters · Finnhub", fh[0].source); assertTrue("USD" in fh[0].currencies); assertEquals(now - 600, fh[0].time)
        try { NewsApi.finnhub("""{"error":"Invalid API key"}""", feed, now); fail() } catch (e: IllegalStateException) { assertTrue(e.message!!.contains("Invalid")) }
        val av = Feeds.DEFAULT.first { it.id == Feeds.ALPHA_VANTAGE }
        val list = NewsApi.alphaVantage("""{"items":"1","feed":[{"title":"Euro firms after ECB","url":"https://y","time_published":"20261204T133000","summary":"s","source":"Benzinga",
            "ticker_sentiment":[{"ticker":"FOREX:EUR","ticker_sentiment_score":"0.31"},{"ticker":"FOREX:JPY","ticker_sentiment_score":"0.05"},{"ticker":"AAPL","ticker_sentiment_score":"0.9"}]}]}""", av, now)
        assertEquals(mapOf("EUR" to 1), list[0].tone)
        assertEquals(OffsetDateTime.parse("2026-12-04T13:30:00Z").toEpochSecond(), list[0].time)
        try { NewsApi.alphaVantage("""{"Information":"We have detected your API key and our standard API rate limit is 25 requests per day."}""", av, now); fail() }
        catch (e: IllegalStateException) { assertTrue(e.message!!.contains("25 requests")) }
        assertTrue(NewsApi.alphaUrl("k y", now).endsWith("&apikey=k+y"))
    }

    @Test fun officialStatisticsText() {
        val cad = Official.fromText("Labour Force Survey, November 2026. Employment rose by 50,000 (+0.2%) in November, and the unemployment rate fell 0.1 percentage points to 6.5%.", "CAD")
        assertEquals(listOf("Employment" to "50000", "unemployment rate" to "6.5%"), cad.map { it.indicator to it.actual })
        val usd = Official.fromText("The Consumer Price Index for All Urban Consumers (CPI-U) increased 0.3 percent on a seasonally adjusted basis in October. " +
            "Over the last 12 months, the all items index increased 2.7 percent before seasonal adjustment.", "USD")
        assertEquals("0.3%", usd[0].actual); assertTrue(usd[0].indicator, usd[0].indicator.endsWith("m/m"))
        assertEquals("2.7%", usd[1].actual); assertTrue(usd[1].indicator.endsWith("y/y"))
        assertEquals("-0.4%", Official.fromText("Retail sales decreased 0.4% in October.", "CAD")[0].actual)
        assertEquals("0.3%", Official.fromText("Consumer Price Index: 0.3% in Oct 2026", "USD")[0].actual)
        assertTrue(Official.fromText("Bank Holiday notice", "CAD").isEmpty())
        // RSS от официален източник: резултатите влизат в extra.
        val feed = Feeds.DEFAULT.first { it.id == "statcan" }
        val atom = """<feed><entry><title>Labour Force Survey, November 2026</title><updated>2026-12-04T13:30:00Z</updated><link href="https://statcan"/>
            <summary>Employment rose by 50,000 (+0.2%) in November, and the unemployment rate fell 0.1 percentage points to 6.5%.</summary></entry></feed>"""
        val h = Rss.parse(atom, feed, now).single()
        assertEquals(2, h.extra.size)
    }

    private fun event(title: String, forecast: String, previous: String, cur: String = "CAD", t: Long = OffsetDateTime.parse("2026-12-04T13:30:00Z").toEpochSecond()) =
        CalendarEvent(Calendar.id(title, cur, t), t, cur, title, "high", forecast, previous)

    @Test fun resultSourcesByOrder() {
        val emp = event("Employment Change", "15.0K", "-10.1K")
        val rate = event("Unemployment Rate", "6.6%", "6.6%")
        var state = CalendarState(listOf(emp, rate))
        val t = emp.time
        // Първо заглавие от FXStreet с грешно (ранно) число.
        val fx = Headline("h1", "fxstreet", "FXStreet", "Canada Employment Change rose to 45.0K vs 15K expected", time = t + 60, release = Release("CAD", "Employment Change", "45.0K", "15K"))
        val kinds = Feeds.DEFAULT.associate { it.id to it.kind }
        val (s1, f1) = Calendar.applyReleases(state, listOf(fx), now, Results.DEFAULT_ORDER, kinds)
        assertEquals("45.0K", s1.events.first { it.id == emp.id }.actual); assertEquals(1, f1.size)
        assertEquals(Results.HEADLINES, s1.events.first { it.id == emp.id }.via)
        // После официалната статистика → заменя заглавието; историята не се удвоява.
        val off = Rss.parse("""<feed><entry><title>Labour Force Survey</title><updated>2026-12-04T13:30:00Z</updated>
            <summary>Employment rose by 50,000 (+0.2%) in November, and the unemployment rate fell 0.1 percentage points to 6.5%.</summary></entry></feed>""",
            Feeds.DEFAULT.first { it.id == "statcan" }, now)
        val (s2, f2) = Calendar.applyReleases(s1, listOf(fx) + off, now, Results.DEFAULT_ORDER, kinds)
        val e2 = s2.events.first { it.id == emp.id }
        assertEquals("50.0K", e2.actual); assertEquals(Results.OFFICIAL, e2.via); assertEquals("Статистика Канада (The Daily)", e2.source)
        assertEquals(listOf(35000.0), s2.history["CAD|Employment Change"])
        assertEquals("6.5%", s2.events.first { it.id == rate.id }.actual)
        assertEquals("само безработицата е нов резултат", 1, f2.size)
        assertTrue(Results.label(e2)!!.contains("официална"))
        // AI идва след това — не заменя официалния.
        val ai = Headline("h2", "google", "Reuters", "Canada adds jobs", time = t + 300, release = Release("CAD", "Employment Change", "47K", by = "ai"))
        assertEquals("50.0K", Calendar.applyReleases(s2, listOf(ai), now, Results.DEFAULT_ORDER, kinds).first.events.first { it.id == emp.id }.actual)
        // Изключен източник не се ползва.
        val onlyAi = Calendar.applyReleases(CalendarState(listOf(emp)), listOf(fx, ai), now, listOf(Results.AI), kinds).first
        assertEquals("47K", onlyAi.events.single().actual)
        state = CalendarState(listOf(emp))
        assertEquals(state, Calendar.applyReleases(state, listOf(fx), now, emptyList(), kinds).first)
    }

    @Test fun apiResults() {
        val nfp = event("Non-Farm Employment Change", "150K", "120K", "USD")
        val claims = event("Unemployment Claims", "225K", "230K", "USD")
        val state = CalendarState(listOf(nfp, claims))
        val fmp = Results.fmp("""[{"date":"2026-12-04 13:30:00","country":"US","event":"Nonfarm Payrolls","currency":"USD","previous":120,"estimate":150,"actual":199,"unit":"K"},
            {"date":"2026-12-04 13:30:00","country":"US","event":"Initial Jobless Claims","currency":"USD","actual":null},
            {"date":"2026-12-03 13:30:00","country":"US","event":"Nonfarm Payrolls","currency":"USD","actual":999,"unit":"K"}]""")
        val (s, filled) = Calendar.applyResults(state, fmp, now)
        assertEquals("199K", s.events.first { it.id == nfp.id }.actual); assertEquals("FMP", filled.single().source); assertEquals(Results.API, filled.single().via)
        assertNull(s.events.first { it.id == claims.id }.actual)
        // JBlanked: заглавията са като в календара, без надежден час; прогнозата трябва да съвпада.
        val jb = Results.jblanked("""[{"Name":"Unemployment Claims","Currency":"USD","Actual":"218K","Forecast":"225K","Previous":"230K"},
            {"Name":"Non-Farm Employment Change","Currency":"USD","Actual":"1","Forecast":"999K"}]""")
        val s2 = Calendar.applyResults(state, jb, now).first
        assertEquals("218K", s2.events.first { it.id == claims.id }.actual)
        assertNull("различна прогноза → не е същото събитие", s2.events.first { it.id == nfp.id }.actual)
        try { Results.fmp("""{"Error Message":"Invalid API KEY."}"""); fail() } catch (e: IllegalStateException) { assertTrue(e.message!!.contains("Invalid")) }
        // Мерки и правдоподобност.
        assertEquals("50.0K", Results.like("50000", "15.0K"))
        assertEquals("199K", Results.like("199", "150K"))
        assertEquals("0.3%", Results.like("0.3", "0.2%"))
        assertEquals("-71.2K", Results.like("-71.2K", "10.0K"))
        assertEquals("1.25", Results.like("1.25", "1.10"))
        assertFalse(Results.plausible("5000K", nfp)); assertTrue(Results.plausible("199K", nfp))
        assertTrue(Results.plausible("0.4%", event("CPI m/m", "0.0%", "0.0%")))
    }

    @Test fun nextWeekStaysWhenMissing() {
        val ff = """[{"title":"A","country":"USD","date":"2026-12-04T08:30:00-05:00","impact":"High","forecast":"1","previous":"1"}]"""
        val next = """[{"title":"B","country":"USD","date":"2026-12-09T08:30:00-05:00","impact":"High","forecast":"1","previous":"1"}]"""
        val both = Calendar.merge(CalendarState(), Calendar.parse(ff, now) + Calendar.parse(next, now), now) { it.map { t -> t to "" } }
        assertEquals(2, both.events.size)
        // Следващият път следващата седмица не е изтеглена (404) → събитие B остава.
        val again = Calendar.merge(both, Calendar.parse(ff, now), now) { error("не трябва") }
        assertTrue(again.events.any { it.title == "B" })
        // Отменено събитие в изтегления период изчезва.
        val gone = Calendar.merge(both, Calendar.parse(ff.replace("\"A\"", "\"C\""), now), now) { it.map { t -> t to "" } }
        assertFalse(gone.events.any { it.title == "A" })
    }

    // ------------------------------------------------------------------ календар

    @Test fun calendarNavigation() {
        // Петък, 4 декември 2026, 16:00 по София.
        val day = CalendarNav.range(CalendarNav.Mode.DAY, now, 0)
        assertEquals(OffsetDateTime.parse("2026-12-04T00:00:00+02:00").toEpochSecond(), day.first)
        assertEquals(OffsetDateTime.parse("2026-12-05T00:00:00+02:00").toEpochSecond(), day.last + 1)
        val week = CalendarNav.range(CalendarNav.Mode.WEEK, now, 1)
        assertEquals("седмицата започва в понеделник", OffsetDateTime.parse("2026-12-07T00:00:00+02:00").toEpochSecond(), week.first)
        assertEquals("Следващата седмица · 07.12 – 13.12", CalendarNav.label(CalendarNav.Mode.WEEK, now, 1))
        assertEquals("Днес, петък 04.12", CalendarNav.label(CalendarNav.Mode.DAY, now, 0))
        assertEquals("Вчера, четвъртък 03.12", CalendarNav.label(CalendarNav.Mode.DAY, now, -1))
        val events = listOf(event("A", "1", "1", "USD", now - 86400), event("B", "1", "1", "EUR", now + 3600), event("C", "1", "1", "JPY", now + 7 * 86400).copy(impact = "medium"))
        assertEquals(listOf("B"), CalendarNav.filter(events, CalendarNav.Mode.DAY, now, 0, 2, null).map { it.title })
        assertEquals(listOf("A", "B"), CalendarNav.filter(events, CalendarNav.Mode.WEEK, now, 0, 2, null).map { it.title })
        assertEquals(listOf("C"), CalendarNav.filter(events, CalendarNav.Mode.WEEK, now, 1, 1, null).map { it.title })
        assertTrue(CalendarNav.filter(events, CalendarNav.Mode.WEEK, now, 1, 0, null).isEmpty())
        assertEquals(listOf("B"), CalendarNav.filter(events, CalendarNav.Mode.WEEK, now, 0, 2, setOf("EUR")).map { it.title })
        assertEquals("Утре · събота 05.12", CalendarNav.dayTitle(now + 86400, now))
    }

    // ------------------------------------------------------------------ моите сделки

    private fun signal(id: String = "sig1", status: String = "open", stop: Double? = 1.0800, pair: String = "EURUSD") = Signal(id, "lib_ema_9_21-H1", "EMA 9/21", pair, "", "H1", "1 час",
        status = status, signalTime = now - 3600, dir = 1, fillPrice = 1.0850, stop = stop, stop0 = 1.0800, tp1 = 1.0950, tp2 = 1.1000, reason = if (status == "closed") "signal" else null, r = if (status == "closed") 0.4 else null)

    @Test fun myTrades() {
        val t = MyTrades.open(signal(), 1, 1.0850, 0.5, 1.0800, 1.0950, 1.1000, now, "USD")
        assertEquals("EUR/USD", t.pairName); assertEquals(0.0050, t.risk!!, 1e-9)
        val p = MyTrades.pnl(t, 1.0870, { null })
        assertEquals(20.0, p.pips, 1e-6); assertEquals(100.0, p.money!!, 1e-6); assertEquals(0.4, p.r!!, 1e-9)
        // USD/JPY със сметка в EUR: превръщане през EUR/USD.
        val jpy = MyTrades.open(signal(pair = "USDJPY"), -1, 155.00, 1.0, 155.50, null, null, now, "EUR")
        val pj = MyTrades.pnl(jpy, 154.50, mapOf("EURUSD" to 1.10)::get)
        assertEquals(50.0, pj.pips, 1e-6); assertEquals(100_000 * 0.5 / 154.50 / 1.10, pj.money!!, 1e-6)
        var book = MyTrades.add(TradeBook(), t)
        val q = { price: Double -> mapOf("EURUSD" to Quote(price, now, "t")) }
        // Цел 1 → едно напомняне, не се повтаря.
        val (b1, a1) = MyTrades.check(book, q(1.0955), listOf(signal()), now, true)
        assertEquals(listOf("trade:${t.id}:tp1"), a1.map { it.key }); assertTrue(a1[0].title.contains("цел 1"))
        assertTrue(MyTrades.check(b1, q(1.0956), listOf(signal()), now, true).second.isEmpty())
        // Стратегията мести стопа → напомняне с новия стоп.
        val (b2, a2) = MyTrades.check(b1, q(1.0940), listOf(signal(stop = 1.0850)), now, true)
        assertTrue(a2.single().body.contains("1,08500") || a2.single().body.contains("1.08500") || a2.single().body.contains("1,085"))
        assertEquals(1.0850, b2.open.single().modelStop!!, 1e-9)
        // Стратегията излиза.
        val (b3, a3) = MyTrades.check(b2, q(1.0900), listOf(signal(status = "closed")), now, false)
        assertTrue(a3.single().title.contains("излезе")); assertFalse(a3.single().speak)
        // Стоп.
        assertTrue(MyTrades.check(b3, q(1.0795), emptyList(), now, true).second.single().title.contains("стопа"))
        // Затваряне: пари и R, в историята.
        book = MyTrades.close(b3, t.id, 1.0950, now + 60, "tp1") { null }
        assertTrue(book.open.isEmpty())
        val c = book.closed.single()
        assertEquals(500.0, c.money!!, 1e-6); assertEquals(2.0, c.r!!, 1e-9); assertEquals("tp1", c.exitReason)
        book.totals().let { assertEquals(1, it.count); assertEquals(1, it.wins); assertEquals(500.0, it.money, 1e-6); assertEquals(2.0, it.r, 1e-9) }
        assertTrue(MyTrades.delete(book, t.id).closed.isEmpty())
        // Записва се и се чете.
        val dir = temp(); val f = File(dir, "trades.json")
        MyTrades.save(f, book); assertEquals(book, MyTrades.load(f))
        dir.deleteRecursively()
    }

    @Test fun tradeDraftAndKeyChecks() {
        val open = signal()
        assertEquals(TradeDraft(1, 1.0850, 1.0800, 1.0950, 1.1000), MyTrades.draft(open, null, 1.0860))
        val pending = signal(status = "pending").copy(dir = null, fillPrice = null, orders = listOf(
            Order(1, "stop", 1.0900, 1.0850, 1.0980, 1.1050), Order(-1, "stop", 1.0800, 1.0850, 1.0720, 1.0650)))
        val sell = MyTrades.draft(pending, -1, 1.0805)!!
        assertEquals(-1, sell.dir); assertEquals(1.0805, sell.entry!!, 1e-9); assertEquals(1.0720, sell.tp1!!, 1e-9)
        assertEquals(1, MyTrades.draft(pending, null, null)!!.dir)
        assertEquals(1.0900, MyTrades.draft(pending, 1, null)!!.entry!!, 1e-9)
        // Проверка на ключовете за данни.
        val http = FakeHttp()
            .on("jblanked.com") { _, _ -> HttpResponse(200, """[{"Name":"CPI m/m","Currency":"USD","Actual":"0.3%","Forecast":"0.2%"},{"Name":"X","Currency":"EUR"}]""") }
            .on("financialmodelingprep.com", 401, """{"Error Message":"Invalid API KEY."}""")
            .on("finnhub.io", 200, "[]")
            .on("alphavantage.co", 200, """{"Information":"rate limit is 25 requests per day"}""")
        assertTrue(DataCheck.check(http, DataKeys.JBLANKED, "k", now), DataCheck.check(http, DataKeys.JBLANKED, "k", now).contains("2 събития, от тях с резултат: 1"))
        assertTrue(DataCheck.check(http, DataKeys.FMP, "k", now).contains("401"))
        assertTrue(DataCheck.check(http, DataKeys.FINNHUB, "k", now).contains("Заглавия: 0"))
        assertTrue(DataCheck.check(http, DataKeys.ALPHA_VANTAGE, "k", now).contains("25 requests"))
        assertEquals("Няма запазен ключ.", DataCheck.check(http, DataKeys.FMP, " ", now))
    }
}
