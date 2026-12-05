package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.Instant
import java.time.OffsetDateTime

/** Версия 3: източници на календара за следващите седмици и още източници на цени. */
class V3Test {
    /** Събота, 5 декември 2026, 14:00 по София. */
    private val now = OffsetDateTime.parse("2026-12-05T14:00:00+02:00").toEpochSecond()
    private fun t(iso: String) = OffsetDateTime.parse(iso).toEpochSecond()

    private val onsRss = """<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>ONS Release Calendar RSS Feed.</title>
        <item><title>GDP monthly estimate, UK: October 2026</title><link>https://www.ons.gov.uk/releases/x</link><pubDate>Fri, 11 Dec 2026 07:00:00 +0000</pubDate></item>
        <item><title>GDP monthly estimate, UK: October 2026 time series</title><pubDate>Fri, 11 Dec 2026 07:00:00 +0000</pubDate></item>
        <item><title>UK Labour Market: December 2026</title><pubDate>Tue, 15 Dec 2026 07:00:00 +0000</pubDate></item>
        <item><title>Consumer price inflation, UK: November 2026</title><pubDate>Wed, 16 Dec 2026 07:00:00 +0000</pubDate></item>
        <item><title>National life tables – life expectancy in the UK: 2023 to 2025</title><pubDate>Thu, 10 Dec 2026 09:30:00 +0000</pubDate></item>
        </channel></rss>"""

    @Test fun onsUpcomingReleases() {
        val url = CalendarSources.onsUrl(now)
        assertTrue(url.contains("release-type=type-upcoming") && url.contains("after-day=05&after-month=12&after-year=2026") && url.contains("before-day=26&before-month=12"))
        val list = CalendarSources.ons(onsRss, now)
        assertEquals(listOf("GDP m/m", "Claimant Count Change", "CPI y/y"), list.map { it.title })
        assertTrue(list.all { it.currency == "GBP" && it.src == CalendarSources.ONS && it.impact == "high" })
        assertEquals(t("2026-12-11T07:00:00Z"), list.first().time)
    }

    @Test fun centralBankDates() {
        val list = CalendarSources.banks(now)
        val byCur = list.associateBy { it.currency }
        assertEquals(setOf("USD", "EUR", "GBP", "JPY", "AUD", "CHF"), byCur.keys)
        assertEquals("ФЕД: 14:00 в Ню Йорк", t("2026-12-09T19:00:00Z"), byCur["USD"]!!.time)
        assertEquals("ЕЦБ: 14:15 във Франкфурт", t("2026-12-17T13:15:00Z"), byCur["EUR"]!!.time)
        assertEquals("РБА: 14:30 в Сидни (лятно време)", t("2026-12-08T03:30:00Z"), byCur["AUD"]!!.time)
        assertTrue("Японската банка — приблизителен час", byCur["JPY"]!!.tentative)
        assertTrue(list.all { it.impact == "high" && it.src == CalendarSources.BANKS })
        assertTrue("до 3 седмици напред", list.none { it.time > now + 21 * 86400 })
        assertEquals(2027, CalendarSources.BANKS_UNTIL.year)
    }

    private fun ffWeek(): List<CalendarEvent> = Calendar.parse(
        """[{"title":"Non-Farm Employment Change","country":"USD","date":"2026-12-04T08:30:00-05:00","impact":"High","forecast":"50K","previous":"40K"},
            {"title":"Retail Sales m/m","country":"GBP","date":"2026-11-30T02:00:00-05:00","impact":"High","forecast":"0.3%","previous":"0.1%"}]""", now)

    @Test fun sourcesMergeWithoutDuplicates() {
        val ff = ffWeek()
        // ONS дава и събитие в седмицата на ForexFactory — то не се показва; FMP и ONS дават един и същ БВП — остава FMP (има прогноза).
        val ons = CalendarSources.ons(onsRss, now) + CalendarEvent(Calendar.id("Retail Sales m/m", "GBP", t("2026-11-30T07:00:00Z")), t("2026-11-30T07:00:00Z"), "GBP", "Retail Sales m/m", "high", src = CalendarSources.ONS)
        val fmp = CalendarSources.fmp("""[{"date":"2026-12-11 07:00:00","country":"GB","event":"GDP MoM","currency":"GBP","previous":0.1,"estimate":0.2,"actual":null,"impact":"High","unit":"%"},
            {"date":"2026-12-09 19:00:00","country":"US","event":"Fed Interest Rate Decision","currency":"USD","previous":3.75,"estimate":3.5,"impact":"High","unit":"%"}]""", now)
        assertEquals("0.2%", fmp.first { it.currency == "GBP" }.forecast)
        val banks = CalendarSources.banks(now)
        val state = Calendar.mergeSources(CalendarState(), mapOf(CalendarSources.FF to ff, CalendarSources.ONS to ons, CalendarSources.BANKS to banks, CalendarSources.FMP to fmp),
            now, CalendarSources.ALL.toSet()) { it.map { t -> t to "" } }
        val titles = state.events.map { "${it.src ?: "ff"}:${it.title}" }
        assertTrue(titles.toString(), "ff:Retail Sales m/m" in titles && "ons:Retail Sales m/m" !in titles)
        assertTrue(titles.toString(), "fmp:GDP MoM" in titles && "ons:GDP m/m" !in titles)
        assertTrue("решението на ФЕД — веднъж (от FMP)", titles.count { it.endsWith("Fed Interest Rate Decision") || it.endsWith("Federal Funds Rate") } == 1)
        assertTrue("ons:CPI y/y" in titles && "banks:Main Refinancing Rate" in titles)

        // ONS не отговаря следващия път — старите му събития остават.
        val again = Calendar.mergeSources(state, mapOf(CalendarSources.FF to ff), now + 3600, CalendarSources.ALL.toSet()) { error("няма нови заглавия") }
        assertTrue(again.events.any { it.src == CalendarSources.ONS && it.title == "CPI y/y" })
        // Изключен източник — бъдещите му събития изчезват.
        val off = Calendar.mergeSources(again, emptyMap(), now + 7200, setOf(CalendarSources.FF, CalendarSources.BANKS, CalendarSources.FMP)) { it.map { t -> t to "" } }
        assertFalse(off.events.any { it.src == CalendarSources.ONS })
        assertTrue(off.events.any { it.src == CalendarSources.BANKS })
    }

    @Test fun paidCalendarFormats() {
        val finnhub = CalendarSources.finnhub("""{"economicCalendar":[{"actual":null,"country":"US","estimate":0.3,"event":"CPI MoM","impact":"high","prev":0.2,"time":"2026-12-10 13:30:00","unit":"%"},
            {"actual":1.2,"country":"CN","event":"Something","impact":"low","time":"2026-12-04 01:30:00"}]}""", now)
        assertEquals(1, finnhub.size)
        assertEquals("0.3%", finnhub[0].forecast); assertEquals("0.2%", finnhub[0].previous); assertEquals(t("2026-12-10T13:30:00Z"), finnhub[0].time)
        val te = CalendarSources.tradingEconomics("""[{"Date":"2026-12-10T13:30:00","Country":"United States","Event":"Inflation Rate MoM","Importance":3,"Actual":"","Forecast":"0.3%","TEForecast":"0.2%","Previous":"0.2%"},
            {"Date":"2026-12-03T10:00:00","Country":"Euro Area","Event":"PPI MoM","Importance":1,"Actual":"0.1%","Forecast":"","TEForecast":"0.2%","Previous":"0.3%"}]""", now)
        assertEquals("high", te[1].impact); assertEquals("USD", te[1].currency); assertEquals("0.3%", te[1].forecast)
        assertEquals("EUR", te[0].currency); assertEquals("0.1%", te[0].actual); assertEquals("0.2%", te[0].forecast)
        val gone = runCatching { CalendarSources.tradingEconomics("<p>We are sorry, but the guest account has been discontinued.</p>", now) }
        assertTrue(gone.exceptionOrNull()?.message.orEmpty().contains("guest account"))
        // Finnhub без платен план.
        val http = FakeHttp().on("finnhub.io/api/v1/calendar", 403, """{"error":"You don't have access to this resource."}""")
        val e = runCatching { CalendarSources.fetch(http, CalendarSources.FINNHUB, Keys(extra = mapOf(DataKeys.FINNHUB to "k")), now) }.exceptionOrNull()
        assertTrue(e?.message.orEmpty().contains("платения план"))
    }

    @Test fun calendarSourcesNeedKeys() {
        val s = Settings(calendarOn = CalendarSources.ALL.toSet())
        assertEquals(listOf(CalendarSources.FF, CalendarSources.ONS, CalendarSources.BANKS), s.calendars(Keys()))
        assertEquals(listOf(CalendarSources.FF, CalendarSources.ONS, CalendarSources.BANKS, CalendarSources.FMP), s.calendars(Keys(extra = mapOf(DataKeys.FMP to "k"))))
        val state = CalendarState(attempt = now - 100, sources = mapOf(CalendarSources.ONS to SourceStatus(now - 3600, now - 3600, 3)))
        assertEquals("нов източник — веднага; ONS — след 6 часа", listOf(CalendarSources.BANKS), CalendarSources.due(state, listOf(CalendarSources.FF, CalendarSources.ONS, CalendarSources.BANKS), now, false))
    }

    @Test fun cycleUsesCalendarSources() = kotlinx.coroutines.runBlocking {
        val dir = Files.createTempDirectory("cal").toFile()
        val files = AppFiles(dir)
        val catalog = Catalog.load()
        val http = FakeHttp().on("faireconomy", 200, """[{"title":"Non-Farm Employment Change","country":"USD","date":"2026-12-04T08:30:00-05:00","impact":"High","forecast":"50K","previous":"40K"}]""")
            .on("ons.gov.uk/releasecalendar", 200, onsRss)
        Settings.save(files.settings, Settings(selected = emptySet(), quietFrom = 0, quietTo = 0))
        val report = Cycle(files, http, Keys(), catalog, SharedEngine(), sleep = {}).run(now)
        val cal = files.calendar()
        assertTrue(report.errors.toString(), cal.events.any { it.src == CalendarSources.ONS && it.title == "CPI y/y" })
        assertTrue(cal.events.any { it.src == CalendarSources.BANKS && it.currency == "USD" })
        assertEquals(1, cal.sources[CalendarSources.FF]?.count)
        assertEquals(3, cal.sources[CalendarSources.ONS]?.count)
        assertTrue("без ключ FMP не се пита", http.calls.none { it.contains("financialmodelingprep") })
        // ONS пада — събитията остават, грешката се записва при източника.
        val broken = FakeHttp().on("faireconomy", 200, """[]""")
        Cycle(files, broken, Keys(), catalog, SharedEngine(), sleep = {}).run(now + 7 * 3600)
        val after = files.calendar()
        assertTrue(after.sources[CalendarSources.ONS]?.error.orEmpty().contains("404"))
        assertTrue(after.events.any { it.src == CalendarSources.ONS && it.title == "CPI y/y" })
        dir.deleteRecursively(); Unit
    }

    // ------------------------------------------------------------------ цени

    @Test fun oandaCandles() {
        val body = """{"instrument":"EUR_USD","granularity":"M15","candles":[
            {"complete":true,"volume":10,"time":"2026-12-04T21:30:00.000000000Z","mid":{"o":"1.05010","h":"1.05100","l":"1.04950","c":"1.05050"}},
            {"complete":true,"volume":12,"time":"2026-12-04T21:45:00.000000000Z","mid":{"o":"1.05050","h":"1.05080","l":"1.05000","c":"1.05020"}},
            {"complete":false,"volume":3,"time":"2026-12-04T22:00:00.000000000Z","mid":{"o":"1.05020","h":"1.05030","l":"1.05010","c":"1.05025"}}]}"""
        val f = Oanda.parse(body, t("2026-12-04T22:05:00Z"))
        assertEquals(2, f.bars.size)
        assertEquals(1.05025, f.price!!, 1e-9)
        assertEquals("EUR_USD", Oanda.symbol(Instruments.ALL.first()))
        assertEquals("XAU_USD", Oanda.symbol(Instruments.get("XAUUSD")!!))
        val bad = runCatching { Oanda.parse("""{"errorMessage":"Insufficient authorization to perform request."}""", now) }
        assertTrue(bad.exceptionOrNull()?.message.orEmpty().contains("Insufficient"))
    }

    @Test fun polygonAggregates() {
        val ms = t("2026-12-04T21:30:00Z") * 1000
        val f = Polygon.parse("""{"ticker":"C:EURUSD","status":"OK","results":[{"o":1.05,"h":1.051,"l":1.049,"c":1.0505,"t":$ms},{"o":1.0505,"h":1.0508,"l":1.05,"c":1.0502,"t":${ms + 900_000}}]}""", t("2026-12-04T22:00:00Z"))
        assertEquals(2, f.bars.size)
        val denied = runCatching { Polygon.parse("""{"status":"NOT_AUTHORIZED","message":"You are not entitled to this data."}""", now) }.exceptionOrNull()
        assertTrue(denied is KeyRejected)
    }

    @Test fun priceOrderAndFallbackToOanda() {
        val dir = Files.createTempDirectory("prices").toFile()
        val files = AppFiles(dir)
        val last = files.store.bars("EURUSD", "M15").last().time
        val at = last + 3 * 900 + 60
        val candles = (1..2).joinToString(",") { i -> """{"complete":true,"time":"${Instant.ofEpochSecond(last + i * 900)}","mid":{"o":"1.1","h":"1.2","l":"1.0","c":"1.15"}}""" }
        val http = FakeHttp().on("api.tiingo.com", 401, """{"detail":"Invalid token"}""")
            .on("api-fxpractice.oanda.com/v3/instruments/EUR_USD", 200, """{"candles":[$candles]}""")
        val report = PriceUpdater(files.store, http, linkedMapOf("tiingo" to "bad", "oanda" to "tok"), sleep = {}).update(at, true, listOf("EURUSD"))
        assertEquals(1, report.ok)
        assertEquals("OANDA", files.store.state().quotes["EURUSD"]?.source)
        assertTrue(http.calls.any { it.contains("api-fxpractice.oanda.com") && it.contains("from=") })
        // Редът от Настройки: изключеният и без ключ не се ползват.
        val s = Settings(priceOrder = listOf("oanda", "tiingo"), priceOff = setOf("tiingo"))
        assertEquals(listOf("oanda"), s.prices(Keys(tiingo = "t", extra = mapOf("oanda" to "o"))))
        assertEquals(listOf("oanda", "tiingo", "twelve", "polygon"), PriceSources.normalize(listOf("oanda", "tiingo")))
        assertTrue(Keys(extra = mapOf("oanda" to "o")).hasPrices)
        dir.deleteRecursively()
    }
}
