package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class NewsTest {
    private val now = OffsetDateTime.parse("2026-12-04T14:00:00Z").toEpochSecond()

    private val ff = """[
      {"title":"Non-Farm Employment Change","country":"USD","date":"2026-12-04T08:30:00-05:00","impact":"High","forecast":"150K","previous":"120K","actual":"210K"},
      {"title":"Unemployment Rate","country":"USD","date":"2026-12-04T08:30:00-05:00","impact":"High","forecast":"4.3%","previous":"4.3%","actual":"4.1%"},
      {"title":"ECB President Lagarde Speaks","country":"EUR","date":"2026-12-04T10:00:00-05:00","impact":"High","forecast":"","previous":""},
      {"title":"Bank Holiday","country":"JPY","date":"2026-12-03T00:00:00-05:00","impact":"Holiday","forecast":"","previous":""},
      {"title":"Future","country":"CAD","date":"2026-12-05T08:30:00-05:00","impact":"Medium","forecast":"0.2%","previous":"0.1%","actual":"9%"}
    ]"""

    @Test fun parsesCalendar() {
        val events = Calendar.parse(ff, now)
        assertEquals(5, events.size)
        val nfp = events.first { it.title.startsWith("Non-Farm") }
        assertEquals(OffsetDateTime.parse("2026-12-04T13:30:00Z").toEpochSecond(), nfp.time)
        assertEquals("high", nfp.impact); assertEquals("210K", nfp.actual)
        assertNull("бъдещо събитие няма резултат", events.first { it.title == "Future" }.actual)
        assertEquals("holiday", events.first { it.title == "Bank Holiday" }.impact)
    }

    @Test fun mergeKeepsArchiveAndTranslations() {
        val old = CalendarEvent(Calendar.id("Old", "USD", now - 20 * 86400), now - 20 * 86400, "USD", "Old", "high", titleBg = "Старо")
        val ancient = CalendarEvent("x", now - 90 * 86400, "USD", "Ancient")
        var asked = emptyList<String>()
        val merged = Calendar.merge(CalendarState(listOf(old, ancient)), Calendar.parse(ff, now), now) { titles -> asked = titles; titles.map { "BG $it" to "обяснение" } }
        assertTrue(merged.events.any { it.id == old.id })
        assertFalse("по-стари от 45 дни се изчистват", merged.events.any { it.id == "x" })
        assertEquals(5, asked.size)
        assertEquals("BG Non-Farm Employment Change", merged.events.first { it.title.startsWith("Non-Farm") }.titleBg)
        assertEquals(listOf(60000.0), merged.history["USD|Non-Farm Employment Change"])
        // Повторно сливане не превежда и не добавя история отново.
        val again = Calendar.merge(merged, Calendar.parse(ff, now), now) { error("не трябва") }
        assertEquals(listOf(60000.0), again.history["USD|Non-Farm Employment Change"])
    }

    @Test fun surpriseDirection() {
        val events = Calendar.parse(ff, now)
        val nfp = Calendar.surprise(events.first { it.title.startsWith("Non-Farm") }, emptyMap())!!
        assertEquals(true, nfp.good); assertTrue(nfp.text, nfp.text.contains("над"))
        val unemployment = Calendar.surprise(events.first { it.title == "Unemployment Rate" }, emptyMap())!!
        assertEquals("по-ниска безработица е добре за валутата", true, unemployment.good)
        val history = mapOf("USD|Non-Farm Employment Change" to listOf(-50e3, 40e3, -20e3, 30e3, 10e3, -30e3, 60e3))
        assertNotNull(Calendar.surprise(events.first { it.title.startsWith("Non-Farm") }, history)!!.z)
        assertEquals(0.3, Calendar.number("<0.3%")!!, 1e-9)
        assertEquals(-1.2e9, Calendar.number("-1.2B")!!, 1e-3)
        assertNull(Calendar.number(""))
    }

    private val rss = """<?xml version="1.0"?><rss><channel><title>x</title>
      <item><title><![CDATA[Fed's Powell: rates to stay higher &amp; longer]]></title><link>https://example.com/a</link>
        <pubDate>Fri, 04 Dec 2026 13:10:00 GMT</pubDate><description><![CDATA[<p>The dollar rose.</p>]]></description></item>
      <item><title>Gold climbs to record - Reuters</title><link>https://news.google.com/x</link><source url="https://reuters.com">Reuters</source>
        <pubDate>Fri, 04 Dec 2026 12:00:00 +0000</pubDate></item>
    </channel></rss>"""

    private val atom = """<feed xmlns="http://www.w3.org/2005/Atom"><entry><title type="html">ECB keeps rates unchanged</title>
      <link href="https://ecb.europa.eu/p"/><updated>2026-12-04T12:45:00+01:00</updated><summary>Euro area</summary></entry></feed>"""

    @Test fun parsesRssAndAtom() {
        val google = Feed("google", "Google News", "https://news.google.com/rss/search?q=x")
        val items = Rss.parse(rss, google, now)
        assertEquals(2, items.size)
        assertEquals("Fed's Powell: rates to stay higher & longer", items[0].title)
        assertTrue(items[0].currencies.contains("USD"))
        assertEquals("Reuters", items[1].source); assertEquals("Gold climbs to record", items[1].title)
        assertTrue(items[1].currencies.contains("XAU"))
        val ecb = Rss.parse(atom, Feed("ecb", "ЕЦБ", "https://ecb", currencies = listOf("EUR")), now)
        assertEquals(1, ecb.size)
        assertEquals("https://ecb.europa.eu/p", ecb[0].link)
        assertEquals(OffsetDateTime.parse("2026-12-04T11:45:00Z").toEpochSecond(), ecb[0].time)
        assertEquals(listOf("EUR"), ecb[0].currencies)
        val merged = Rss.merge(items, items + ecb, now)
        assertEquals(3, merged.size)
        assertEquals(listOf("EURUSD", "GBPUSD", "USDJPY", "AUDUSD", "USDCHF", "USDCAD", "NZDUSD", "XAUUSD"), Feeds.pairsFor(listOf("USD")))
        assertEquals(listOf("XAUUSD"), Feeds.pairsFor(listOf("XAU")))
    }

    @Test fun spokenNumbers() {
        assertEquals("215 хиляди", Speech.spokenValue("215K"))
        assertEquals("минус 0,3 процента", Speech.spokenValue("-0.3%"))
        assertEquals("под 0,1 процента", Speech.spokenValue("<0.1%"))
        assertEquals("1,08523", Speech.price(1.085234, "EURUSD"))
        assertEquals("2650,5", Speech.price(2650.50, "XAUUSD"))
        val e = Calendar.parse(ff, now).first { it.title.startsWith("Non-Farm") }
        val r = Speech.reminder(e, e.time - 14 * 60)
        assertTrue(r.speech, r.speech.startsWith("След 14 минути") && r.speech.contains("150 хиляди"))
    }

    @Test fun quietHoursAndSettings() {
        val s = Settings(quietFrom = 23, quietTo = 7)
        assertTrue(s.quiet(OffsetDateTime.parse("2026-12-04T23:30:00Z").toEpochSecond())) // 01:30 София
        assertFalse(s.quiet(now)) // 16:00 София
        assertTrue(Settings(eventImpact = "medium").impactOk("medium"))
        assertFalse(Settings().impactOk("medium"))
    }
}
