package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class FeaturesTest {
    private fun near(a: Double, b: Double, eps: Double = 1e-6) = kotlin.math.abs(a - b) < eps

    @Test fun riskSizingFx() {
        // 5000 USD, риск 1% = 50 USD, стоп 20 пипса на EURUSD (10 USD на пипс за 1 лот) → 0,25 лота.
        val z = Risk.size("EURUSD", 1.1000, 1.0980, 5000.0, 1.0, "USD") { null }!!
        assertTrue(z.toString(), near(z.lots, 0.25) && near(z.stopPips, 20.0, 1e-3))
        assertEquals("USD", z.currency)
        val half = Risk.size("EURUSD", 1.1000, 1.0980, 5000.0, 0.5, "USD") { null }!!
        assertTrue(near(half.lots, 0.12)) // 0,125 се закръгля надолу
    }

    @Test fun riskSizingJpyGoldAndEurAccount() {
        // USDJPY: 30 пипса, 1 лот = 100000 × 0,01 / 150 ≈ 6,67 USD на пипс → 50 / 200 = 0,25.
        val jpy = Risk.size("USDJPY", 150.00, 149.70, 5000.0, 1.0, "USD") { null }!!
        assertTrue(jpy.toString(), near(jpy.lots, 0.25))
        // Злато: стоп 10$ = 100 пипса по 0,1; 1 лот = 100 унции → 1000 USD риск на лот → 50 USD = 0,05.
        val gold = Risk.size("XAUUSD", 2000.0, 1990.0, 5000.0, 1.0, "USD") { null }!!
        assertTrue(gold.toString(), near(gold.lots, 0.05))
        // Сметка в EUR: 5000 EUR при EURUSD 1,10 → 55 USD риск → 0,27 лота.
        val eur = Risk.size("EURUSD", 1.1000, 1.0980, 5000.0, 1.0, "EUR") { if (it == "EURUSD") 1.10 else null }!!
        assertTrue(eur.toString(), near(eur.lots, 0.27))
        // Малка сметка: дори 0,01 лота е над риска.
        val tiny = Risk.size("XAUUSD", 2000.0, 1950.0, 100.0, 1.0, "USD") { null }!!
        assertTrue(tiny.tooSmall && near(tiny.lots, 0.01))
    }

    @Test fun targetSuggestions() {
        val t = Risk.targets(1.1000, 1.0980, 1, listOf("Цел 1" to 1.1030, "Цел 2" to null))
        assertTrue(t.toString(), t.any { it.label.contains("2R") && near(it.price, 1.1040) })
        assertTrue(t.toString(), t.any { it.label.contains("Цел 1") && near(it.r, 1.5) })
        val sell = Risk.targets(1.1000, 1.1020, -1, emptyList())
        assertTrue(sell.first().price < 1.1000)
    }

    @Test fun releasesFromTitles() {
        val r = Releases.fromTitle("Canada Employment Change: 25.3K (Dec) vs 15.0K expected")
        assertNotNull(r); r!!
        assertEquals("CAD", r.currency); assertEquals("25.3K", r.actual); assertEquals("15.0K", r.forecast)
        val us = Releases.fromTitle("US Nonfarm Payrolls rise 210K in November, expected 180K")
        assertEquals("USD", us?.currency)
        assertNull(Releases.fromTitle("EUR/USD rallies as traders eye the Fed"))
    }

    @Test fun calendarResultsFromHeadlines() {
        val at = ZonedDateTime.of(2026, 12, 4, 15, 30, 0, 0, MarketTime.SOFIA).toEpochSecond()
        val ev = CalendarEvent(id = "cad-emp", title = "Employment Change", currency = "CAD", time = at, impact = "high", forecast = "15.0K", previous = "10.1K")
        val other = CalendarEvent(id = "cad-unemp", title = "Unemployment Rate", currency = "CAD", time = at, impact = "high", forecast = "6.8%")
        val state = CalendarState(events = listOf(ev, other))
        val h = Headline(id = "1", feed = "fxstreet", title = "Canada Employment Change: 25.3K vs 15.0K expected", source = "FXStreet", time = at + 120,
            release = Releases.fromTitle("Canada Employment Change: 25.3K vs 15.0K expected"))
        val (next, filled) = Calendar.applyReleases(state, listOf(h), at + 600)
        assertEquals(listOf("cad-emp"), filled.map { it.id })
        val got = next.events.first { it.id == "cad-emp" }
        assertEquals("25.3K", got.actual); assertTrue(got.released); assertEquals("FXStreet", got.source)
        assertNull(next.events.first { it.id == "cad-unemp" }.actual)
        // Заглавие от преди събитието не се брои.
        val early = h.copy(time = at - 3600)
        assertTrue(Calendar.applyReleases(state, listOf(early), at + 600).second.isEmpty())
        // Друга валута не се брои.
        val us = h.copy(release = h.release!!.copy(currency = "USD"))
        assertTrue(Calendar.applyReleases(state, listOf(us), at + 600).second.isEmpty())
    }

    @Test fun updateParsing() {
        assertEquals(7, Updates.code("v1.0.7")); assertNull(Updates.code("latest"))
        assertTrue(Updates.valid("someone/tradepulse24-mobile")); assertFalse(Updates.valid("https://x"))
        val body = """{"tag_name":"v1.0.7","name":"TradePulse24 1.0.7","body":"Нова версия","assets":[
            {"name":"notes.txt","url":"https://api.github.com/a/1","browser_download_url":"https://github.com/a/1","size":5},
            {"name":"TradePulse24-1.0.7.apk","url":"https://api.github.com/a/2","browser_download_url":"https://github.com/a/2","size":9000000}]}"""
        val info = Updates.parse(body)!!
        assertEquals(7, info.code); assertEquals("https://api.github.com/a/2", info.apiUrl); assertEquals(9000000L, info.size)
        val http = FakeHttp().on("releases/latest", 200, body)
        assertEquals(7, Updates.check(http, "a/b", "").code)
        val denied = FakeHttp().on("releases/latest", 404, "{}")
        val error = runCatching { Updates.check(denied, "a/b", "") }.exceptionOrNull()
        assertTrue(error?.message ?: "", (error?.message ?: "").contains("токен") || (error?.message ?: "").contains("Private") || (error?.message ?: "").contains("частн"))
    }

    @Test fun groupedAnnouncement() {
        val now = 10_000L
        val buy = Signal("a", "s1-H1", strategyName = "Пробив", pair = "XAUUSD", pairName = "XAU/USD", tf = "H1", tfLabel = "1 час", status = "pending", signalTime = now - 60,
            orders = listOf(Order(1, entry = 2010.0, stop = 2000.0, tp1 = 2020.0)))
        val sell = buy.copy(id = "b", strategy = "s2-H1", orders = listOf(Order(-1, entry = 1990.0, stop = 2000.0, tp1 = 1980.0)))
        val events = SignalDiff.events(emptyList(), listOf(buy, sell), now)
        val t = Speech.group(events, now, { "" }) { true }
        assertTrue(t.title, t.title.startsWith("XAU/USD · 2 нови сигнала") && t.title.contains("1 за покупка") && t.title.contains("1 за продажба"))
        assertTrue(t.body.startsWith("⚠"))
        assertTrue(t.speech.contains("различни посоки"))
        val silent = Speech.group(events, now, { "" }) { false }
        assertEquals("", silent.speech)
    }

    @Test fun voiceSettings() {
        val s = Settings()
        val sig = Signal("a", "s1-H1", pair = "EURUSD", tf = "H1", status = "closed", signalTime = 0)
        assertFalse("изходите мълчат по подразбиране", s.speaks(SignalEvent.Closed(sig)))
        assertTrue(s.speaks(SignalEvent.New(sig)))
        assertFalse(s.copy(voiceOn = false).speaks(SignalEvent.New(sig)))
    }

    @Test fun catalogStyle() {
        val catalog = Catalog.load()
        val day = catalog.defaults(style = "day"); val swing = catalog.defaults(style = "swing")
        assertTrue(day.isNotEmpty() && swing.isNotEmpty())
        assertTrue(day.all { catalog.styleOk(it.substringBefore('|'), "day") })
        assertTrue(swing.all { catalog.styleOk(it.substringBefore('|'), "swing") })
        val settings = Settings(tradeStyle = "swing", selected = (day + swing).toSet())
        assertEquals(swing.toSet(), settings.selection(catalog).intersect(swing.toSet()))
        assertTrue(settings.selection(catalog).none { it in day && it !in swing })
    }

    @Test fun entryAdviceOpen() {
        val now = ZonedDateTime.of(2026, 12, 4, 12, 0, 0, 0, MarketTime.SOFIA).toEpochSecond()
        val open = Signal("a", "s1-H1", pair = "EURUSD", tf = "H1", status = "open", signalTime = now - 3600, dir = 1,
            fillPrice = 1.1000, fillTime = now - 1800, stop = 1.0980, stop0 = 1.0980, tp1 = 1.1040, tp2 = 1.1060)
        assertEquals(Entry.Kind.ENTER, Entry.advice(open, 1.1002, now)!!.kind)
        val wait = Entry.advice(open, 1.1006, now)!! // 0,3R
        assertEquals(Entry.Kind.WAIT, wait.kind); assertEquals("Buy Limit", wait.order); assertTrue(near(wait.level!!, 1.1003))
        assertEquals(Entry.Kind.LATE, Entry.advice(open, 1.1012, now)!!.kind) // 0,6R
        assertEquals(Entry.Kind.LATE, Entry.advice(open, 1.1045, now)!!.kind) // мина целта
        assertEquals(Entry.Kind.AGAINST, Entry.advice(open, 1.0990, now)!!.kind) // −0,5R
        assertEquals(Entry.Kind.TOO_CLOSE, Entry.advice(open, 1.0983, now)!!.kind) // −0,85R
        assertEquals(Entry.Kind.STOPPED, Entry.advice(open, 1.0979, now)!!.kind)
        assertEquals(Entry.Kind.LATE, Entry.advice(open.copy(stop = 1.1000), 1.1001, now)!!.kind) // стопът е на входа
        // Продажба: цената под входа е в посоката на сделката.
        val sell = open.copy(dir = -1, fillPrice = 1.1000, stop = 1.1020, stop0 = 1.1020, tp1 = 1.0960, tp2 = null)
        assertEquals(Entry.Kind.ENTER, Entry.advice(sell, 1.0998, now)!!.kind)
        assertEquals(Entry.Kind.LATE, Entry.advice(sell, 1.0985, now)!!.kind)
        // Дневна сделка, която се затваря в 12:30 — остават 30 мин.
        val day = open.copy(exitRules = listOf("Стоп: 1 × ATR.", "Сделката се затваря в 12:00."))
        assertEquals(12, Entry.closeHour(day))
        assertEquals(Entry.Kind.LATE, Entry.advice(day, 1.1001, now + 1800 - 3600)!!.kind)
        assertNull(Entry.advice(open, null, now))
    }

    @Test fun entryAdvicePending() {
        val now = 10_000L
        val pending = Signal("a", "s1-H1", pair = "EURUSD", tf = "H1", status = "pending", signalTime = now - 60,
            orders = listOf(Order(1, type = "stop", entry = 1.1000, stop = 1.0980, tp1 = 1.1040)))
        val place = Entry.advice(pending, 1.0990, now)!!
        assertEquals(Entry.Kind.PLACE, place.kind); assertEquals("Buy Stop", place.order)
        assertEquals(Entry.Kind.ENTER, Entry.advice(pending, 1.1001, now)!!.kind) // брокерът вече е над входа
        assertEquals(Entry.Kind.LATE, Entry.advice(pending, 1.1015, now)!!.kind)
        assertEquals(Entry.Kind.VOID, Entry.advice(pending, 1.0975, now)!!.kind)
        val limit = pending.copy(orders = listOf(Order(-1, type = "limit", entry = 1.1000, stop = 1.1020, tp1 = 1.0960)))
        assertEquals("Sell Limit", Entry.advice(limit, 1.0990, now)!!.order)
    }
}

class ReleaseFormatsTest {
    @Test fun fxstreetFormats() {
        val a = Releases.fromTitle("Canada Employment Change came in at 25.3K, above expectations (15K) in November")!!
        assertEquals("CAD", a.currency); assertEquals("Employment Change", a.indicator); assertEquals("25.3K", a.actual); assertEquals("15K", a.forecast)
        val b = Releases.fromTitle("Germany Factory Orders s.a. (MoM) came in at -1.5%, below expectations (0.2%) in October")!!
        assertEquals("EUR", b.currency); assertEquals("-1.5%", b.actual); assertEquals("0.2%", b.forecast)
        val c = Releases.fromTitle("US: Nonfarm Payrolls rise by 210K in November vs. 180K expected")!!
        assertEquals("USD", c.currency); assertEquals("Nonfarm Payrolls", c.indicator); assertEquals("210K", c.actual); assertEquals("180K", c.forecast)
        val d = Releases.fromTitle("Canadian Unemployment Rate rises to 6.9% in November, expected 6.8%")!!
        assertEquals("6.9%", d.actual); assertEquals("6.8%", d.forecast)
    }
}

class SignalNewsTest {
    private val now = java.time.ZonedDateTime.of(2026, 12, 4, 11, 0, 0, 0, MarketTime.SOFIA).toEpochSecond()
    private val pending = Signal("a", "s1-H1", strategyName = "Пробив", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", tfLabel = "1 час", status = "pending", signalTime = now - 300,
        orders = listOf(Order(1, entry = 1.1000, stop = 1.0980, tp1 = 1.1040)))

    private fun q(p: Double) = mapOf("EURUSD" to Quote(p, now))

    /** Известието казва същото изречение като екрана — с лота за основната сметка (5 000 $, риск 1%, стоп 20 пипса → 0,25). */
    @Test fun singleNewSignalIsAnnouncedWithLot() {
        val acc = Prop.create("p", "Лична", null, 5000.0, "USD", 0, now - 86_400, 0.0, "", now - 86_400).copy(riskPct = 1.0)
        val main = Prop.status(acc, TradeBook(), q(1.0990), now, MyRules())
        val out = SignalNews.build(emptyList(), listOf(pending), now, Settings(), q(1.0990), main = main) { false }
        val (a, keys) = out.single()
        assertEquals("sig:a:new", a.key); assertEquals(listOf("sig:a:new"), keys)
        assertTrue(a.speak); assertTrue(a.speech, a.speech.contains("Сложи Buy Stop 0,25 лота на 1,1."))
        // Без сметка — без лот.
        val bare = SignalNews.build(emptyList(), listOf(pending), now, Settings(), q(1.0990)) { false }.single().first
        assertTrue(bare.speech, bare.speech.contains("Сложи Buy Stop на 1,1."))
        // Вече обявено — нищо.
        assertTrue(SignalNews.build(emptyList(), listOf(pending), now, Settings(), emptyMap()) { it == "sig:a:new" }.isEmpty())
    }

    @Test fun lateFillSaysDoNotEnter() {
        val open = pending.copy(status = "open", dir = 1, fillPrice = 1.1000, fillTime = now - 600, stop = 1.0980, stop0 = 1.0980, tp1 = 1.1040)
        val (a, _) = SignalNews.build(listOf(pending), listOf(open), now, Settings(), q(1.1015)) { false }.single()
        assertTrue(a.speech, a.speech.contains("Късно — не влизай"))
        val (b, _) = SignalNews.build(listOf(pending), listOf(open), now, Settings(), q(1.1001)) { false }.single()
        assertTrue(b.speech, b.speech.contains("Купи сега"))
    }

    @Test fun closedTradesAreSilentByDefault() {
        val open = pending.copy(status = "open", dir = 1, fillPrice = 1.1000, fillTime = now - 3000, stop = 1.0980, stop0 = 1.0980)
        val closed = open.copy(status = "closed", r = -1.0, reason = "sl", exitTime = now - 60)
        val (a, _) = SignalNews.build(listOf(open), listOf(closed), now, Settings(), emptyMap()) { false }.single()
        assertFalse(a.speak); assertTrue(a.notify)
    }

    @Test fun twoSignalsOnePairOneMessage() {
        val other = pending.copy(id = "b", strategy = "s2-H1", orders = listOf(Order(-1, entry = 1.0950, stop = 1.0970, tp1 = 1.0910)))
        val out = SignalNews.build(emptyList(), listOf(pending, other), now, Settings(), emptyMap()) { false }
        val (a, keys) = out.single()
        assertTrue(a.key.startsWith("grp:EURUSD")); assertEquals(setOf("sig:a:new", "sig:b:new"), keys.toSet())
        assertTrue(a.title.contains("2 нови сигнала")); assertTrue(a.body.startsWith("⚠"))
    }
}

/** Истински формати на заглавия от FXStreet (взети от адресите на техните новини). */
class FxStreetTitlesTest {
    private fun r(t: String) = Releases.fromTitle(t)

    @Test fun belowExpectationsWithActual() {
        val a = r("United States Average Hourly Earnings (MoM) below expectations (0.3%) in March: Actual (0.2%)")!!
        assertEquals("USD", a.currency); assertEquals("Average Hourly Earnings (MoM)", a.indicator); assertEquals("0.2%", a.actual); assertEquals("0.3%", a.forecast)
        assertEquals(1.0, Calendar.similarity("Average Hourly Earnings m/m", a.indicator), 1e-9)
        assertEquals(0.0, Calendar.similarity("Average Hourly Earnings y/y", a.indicator), 1e-9)
    }

    @Test fun meetsForecasts() {
        val a = r("United States Average Hourly Earnings (MoM) meets forecasts (0.3%) in August")!!
        assertEquals("0.3%", a.actual); assertEquals("0.3%", a.forecast)
        val b = r("United States Average Hourly Earnings (MoM) in line with expectations (0.3%) in May")!!
        assertEquals("0.3%", b.actual)
    }

    @Test fun registeredAndCameIn() {
        assertEquals("0.1%", r("United States Average Hourly Earnings (MoM) registered at 0.1%, below expectations (0.3%) in September")!!.actual)
        val c = r("Canada Net Change in Employment came in at 53.6K, above expectations (5K) in November")!!
        assertEquals("CAD", c.currency); assertEquals("53.6K", c.actual); assertEquals("5K", c.forecast)
        assertEquals(1.0, Calendar.similarity("Employment Change", c.indicator), 1e-9)
        assertEquals(0.0, Calendar.similarity("Unemployment Rate", c.indicator), 1e-9)
    }

    @Test fun breakingAndSigns() {
        val a = r("Breaking: Canadian Unemployment Rate dropped to 6.5% in November")!!
        assertEquals("CAD", a.currency); assertEquals("6.5%", a.actual); assertNull(a.forecast)
        val b = r("Canada: Employment decreased by 71.2K in November vs. +10.0K expected")!!
        assertEquals("-71.2K", b.actual); assertEquals("10.0K", b.forecast)
        assertEquals("130K", r("US Nonfarm Payrolls increased 130K in July vs 158K expected")!!.actual)
        assertEquals("6.8%", r("Canada Unemployment Rate rises to 6.8% in November vs. 6.6% expected")!!.actual)
        assertNull(r("EUR/USD: 1.0850 as traders wait for data"))
        assertNull(r("Gold rises to fresh record as Fed bets grow"))
    }
}
