package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class ImpactTest {
    private val now = ZonedDateTime.of(2026, 12, 4, 15, 0, 0, 0, MarketTime.SOFIA).toEpochSecond()
    private fun ev(cur: String, title: String, at: Long, forecast: String = "", previous: String = "", actual: String? = null, impact: String = "high") =
        CalendarEvent(Calendar.id(title, cur, at), at, cur, title, impact, forecast, previous, actual)

    @Test fun directionsPerCurrency() {
        // USD по-силен: EUR/USD, GBP/USD, AUD/USD, NZD/USD и златото надолу; USD/JPY, USD/CHF, USD/CAD нагоре.
        val usd = Impact.moves("USD").associate { it.pair to it.sign }
        assertEquals(8, usd.size)
        for (p in listOf("EURUSD", "GBPUSD", "AUDUSD", "NZDUSD", "XAUUSD")) assertEquals(p, -1, usd[p])
        for (p in listOf("USDJPY", "USDCHF", "USDCAD")) assertEquals(p, 1, usd[p])
        assertEquals(mapOf("USDCAD" to -1), Impact.moves("CAD").associate { it.pair to it.sign })
        assertEquals(mapOf("EURUSD" to 1), Impact.moves("EUR").associate { it.pair to it.sign })
        assertEquals(0, Impact.sign("XAUUSD", "EUR"))
    }

    @Test fun outlookNormalAndInverse() {
        val cpi = Impact.outlook(ev("USD", "CPI m/m", now + 3600, "0.3%", "0.2%"))!!
        assertTrue(cpi.better, cpi.better.startsWith("По-добре (над 0.3%) → USD поскъпва"))
        assertTrue(cpi.better.contains("EUR/USD ↓") && cpi.better.contains("USD/JPY ↑") && cpi.better.contains("XAU/USD ↓"))
        assertTrue(cpi.worse, cpi.worse.startsWith("По-зле (под 0.3%) → USD поевтинява") && cpi.worse.contains("EUR/USD ↑"))
        // Безработица: по-ниско е по-добре.
        val jobs = Impact.outlook(ev("CAD", "Unemployment Rate", now + 3600, "6.9%"))!!
        assertTrue(jobs.better, jobs.better.startsWith("По-добре (под 6.9%) → CAD поскъпва: USD/CAD ↓"))
        // Без прогноза — спрямо предишната.
        assertTrue(Impact.outlook(ev("GBP", "Retail Sales m/m", now + 3600, "", "0.4%"))!!.better.contains("над предишната 0.4%"))
        // Реч — ястребов / гълъбов тон.
        val talk = Impact.outlook(ev("USD", "Fed Chair Powell Speaks", now + 3600))!!
        assertEquals(Impact.Kind.TALK, talk.kind)
        assertTrue(talk.better.startsWith("Тон за по-високи лихви"))
        assertNull(Impact.outlook(ev("CNY", "GDP q/y", now, "5%")))
    }

    @Test fun afterRelease() {
        assertTrue(Impact.after(ev("USD", "Non-Farm Employment Change", now - 600, "150K", "120K", "250K"))!!.startsWith("По-добре от очакваното → USD обикновено поскъпва"))
        assertTrue(Impact.after(ev("USD", "Unemployment Claims", now - 600, "220K", "", "240K"))!!.startsWith("По-зле от очакваното → USD обикновено поевтинява"))
        assertTrue(Impact.after(ev("EUR", "CPI y/y", now - 600, "2.1%", "", "2.1%"))!!.startsWith("Точно по прогнозата"))
        assertNull(Impact.after(ev("EUR", "CPI y/y", now + 600, "2.1%")))
    }

    @Test fun signalLinks() {
        val buyUsdCad = Signal("a", "s1-H1", pair = "USDCAD", pairName = "USD/CAD", tf = "H1", status = "open", signalTime = now - 3600, dir = 1, fillPrice = 1.40, stop0 = 1.39, stop = 1.39)
        val cad = ev("CAD", "Employment Change", now + 40 * 60, "20K")
        assertEquals("по-добри данни за CAD → USD/CAD ↓ — срещу покупката; по-слаби данни — в нейна полза.", Impact.forSignal(buyUsdCad, cad))
        val usd = ev("USD", "CPI m/m", now + 40 * 60, "0.3%")
        assertTrue(Impact.forSignal(buyUsdCad, usd)!!.contains("USD/CAD ↑ — в полза на покупката"))
        assertNull(Impact.forSignal(buyUsdCad, ev("EUR", "CPI y/y", now, "2%")))
        val w = Impact.warnings(buyUsdCad, listOf(cad, usd.copy(impact = "low")), now)
        assertEquals(1, w.size)
        assertTrue(w[0].text, w[0].text.startsWith("След 40 мин: CAD Employment Change — по-добри данни за CAD"))
        // След резултата: по-добре за CAD → срещу покупката.
        val done = cad.copy(time = now - 300, actual = "60K")
        assertEquals("Излезе по-добре за CAD → USD/CAD ↓ — срещу покупката.", Impact.forSignal(buyUsdCad, done))
        assertEquals("Резултатът е срещу твоя сигнал за USD/CAD покупка.", Impact.spokenForSignal(buyUsdCad, done))
    }

    @Test fun entryWaitsAroundNews() {
        val open = Signal("a", "s1-H1", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", status = "open", signalTime = now - 3600, dir = 1,
            fillPrice = 1.1000, fillTime = now - 1800, stop = 1.0980, stop0 = 1.0980, tp1 = 1.1040)
        val nfp = ev("USD", "Non-Farm Employment Change", now + 10 * 60, "150K")
        val wait = Entry.advice(open, 1.1002, now, listOf(nfp), 15)!!
        assertEquals(Entry.Kind.NEWS, wait.kind)
        assertEquals(0, wait.tone)
        assertEquals("Изчакай — след 10 мин новина за USD", wait.headline)
        assertTrue(wait.detail, wait.detail.contains("15:25") && wait.detail.contains("Може — влез сега"))
        // Извън прозореца, без пауза, ниска важност или друга валута — обичайният съвет.
        assertEquals(Entry.Kind.ENTER, Entry.advice(open, 1.1002, now, listOf(nfp.copy(time = now + 20 * 60)), 15)!!.kind)
        assertEquals(Entry.Kind.ENTER, Entry.advice(open, 1.1002, now, listOf(nfp), 0)!!.kind)
        assertEquals(Entry.Kind.ENTER, Entry.advice(open, 1.1002, now, listOf(nfp.copy(impact = "medium")), 15)!!.kind)
        assertEquals(Entry.Kind.ENTER, Entry.advice(open, 1.1002, now, listOf(ev("JPY", "BOJ", now + 300)), 15)!!.kind)
        // След новината също се чака.
        assertEquals("Изчакай — преди 5 мин излезе новина за USD", Entry.advice(open, 1.1002, now, listOf(nfp.copy(time = now - 300)), 15)!!.headline)
        // „Късно“ остава „късно“.
        assertEquals(Entry.Kind.LATE, Entry.advice(open, 1.1012, now, listOf(nfp), 15)!!.kind)
    }

    @Test fun speechIncludesEffect() {
        val sell = Signal("b", "s2-H1", pair = "EURUSD", pairName = "EUR/USD", strategyName = "Супертренд", tf = "H1", status = "open", signalTime = now - 3600, dir = -1, fillPrice = 1.10, stop0 = 1.11, stop = 1.11)
        val nfp = ev("USD", "Non-Farm Employment Change", now + 15 * 60, "150K", "120K")
        val r = Speech.reminder(nfp, now, listOf(sell))
        assertTrue(r.body, r.body.contains("По-добре (над 150K) → USD поскъпва") && r.body.contains("⚠ EUR/USD (Супертренд)"))
        assertTrue(r.speech, r.speech.contains("По-високо от прогнозата обикновено поскъпва USD") && r.speech.contains("в полза на сделката"))
        val res = Speech.result(nfp.copy(time = now - 60, actual = "250K"), null, listOf(sell))
        assertTrue(res.body, res.body.contains("По-добре от очакваното → USD обикновено поскъпва"))
        assertTrue(res.speech, res.speech.contains("Обикновено това поскъпва USD: EUR/USD надолу") && res.speech.contains("в полза на твоя сигнал"))
        // Без сигнали напомнянето казва кои двойки засяга.
        assertTrue(Speech.reminder(nfp, now).speech.contains("Внимавай с отворените позиции"))
    }

    @Test fun explainStoreAndDue() {
        val a = ev("USD", "CPI m/m", now + 3600, "0.3%")
        val b = ev("USD", "Retail Sales m/m", now - 600, "0.3%", actual = "0.5%")
        val c = ev("EUR", "German Ifo", now + 3600, "90", impact = "medium")
        var state = CalendarState(listOf(a, b, c))
        assertEquals(listOf(a.id, b.id), Explain.due(state.events, now).map { it.id })
        state = Explain.store(state, a.id, "преди", now)
        state = Explain.store(state, b.id, "след", now)
        assertEquals("преди", state.events[0].aiBefore)
        assertEquals("след", state.events[1].aiAfter)
        assertTrue(Explain.due(state.events, now).isEmpty())
        // Сливане с нов календар пази обясненията.
        val merged = Calendar.merge(state, listOf(a, b, c), now) { emptyList() }
        assertEquals("преди", merged.events.first { it.id == a.id }.aiBefore)
        val payload = Explain.payload(a, now, state, emptyList(), emptyList())
        assertTrue(payload, payload.contains("rule_better") && payload.contains("предстои след 60 мин"))
        assertFalse(payload.contains("aiBefore"))
    }
}
