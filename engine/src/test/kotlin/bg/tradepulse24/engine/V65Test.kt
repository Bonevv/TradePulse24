package bg.tradepulse24.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.Instant

/** Версия 6.5: всички валутни двойки (EUR/CHF и кръстосаните) и среброто — за твои сделки и „🧮 Колко лота?“. */
class V65Test {
    private val usd = setOf("USD")

    /** 28 двойки от осемте валути (всяка по веднъж) + златото и среброто; сигналите са само за осемте основни. */
    @Test fun everyPairIsThere() {
        val cur = Instruments.CURRENCIES
        for (i in cur.indices) for (j in i + 1 until cur.size) {
            val found = Instruments.KEYS.count { it == cur[i] + cur[j] || it == cur[j] + cur[i] }
            assertEquals("${cur[i]}/${cur[j]}", 1, found)
        }
        assertEquals(30, Instruments.ALL.count { !it.cfd })
        assertEquals(Instruments.ALL.size, Instruments.KEYS.toSet().size)
        assertEquals(listOf("EURUSD", "GBPUSD", "USDJPY", "AUDUSD", "USDCHF", "USDCAD", "NZDUSD", "XAUUSD"), Instruments.CORE.map { it.key })
        assertEquals("EURUSD", Instruments.ALL.first().key)
        val chf = Instruments.get("EURCHF")!!
        assertEquals("EUR/CHF", chf.name); assertEquals(5, chf.digits); assertEquals(0.0001, chf.pip, 0.0); assertEquals(100_000.0, chf.contract, 0.0)
        assertEquals("CHF", chf.quote); assertEquals("EUR", chf.base); assertFalse(chf.core); assertFalse(chf.metal)
        assertEquals(listOf("EUR", "CHF"), chf.currencies)
        assertEquals("eurchf", chf.tiingoTicker); assertEquals("EUR/CHF", chf.twelveSymbol)
        val gj = Instruments.get("GBPJPY")!!
        assertEquals(3, gj.digits); assertEquals(0.01, gj.pip, 0.0)
        val silver = Instruments.get("XAGUSD")!!
        assertTrue(silver.metal); assertFalse(silver.core); assertEquals(5000.0, silver.contract, 0.0); assertEquals(0.01, silver.pip, 0.0)
        assertEquals("среброто", Instruments.asset("XAG")); assertEquals("златото", Instruments.asset("XAU")); assertEquals("CHF", Instruments.asset("CHF"))
    }

    /** Какви курсове трябват, за да се превърне печалбата във валутата на сметката. */
    @Test fun conversionPairs() {
        assertEquals(setOf("USDCHF"), Risk.needs("EURCHF", usd))
        assertEquals(setOf("USDJPY"), Risk.needs("GBPJPY", usd))
        assertEquals(setOf("GBPUSD"), Risk.needs("EURGBP", usd))
        assertEquals(setOf("USDCAD"), Risk.needs("AUDCAD", usd))
        assertEquals(emptySet<String>(), Risk.needs("EURUSD", usd))
        assertEquals(emptySet<String>(), Risk.needs("XAGUSD", usd))
        assertEquals(setOf("EURUSD"), Risk.needs("XAGUSD", setOf("EUR")))
        assertEquals(setOf("USDCHF", "EURUSD"), Risk.needs("EURCHF", setOf("USD", "EUR")))
        // Сметка в EUR за EUR/GBP: GBP → EUR през USD.
        assertEquals(setOf("GBPUSD", "EURUSD"), Risk.needs("EURGBP", setOf("EUR")))
        assertEquals(emptySet<String>(), Risk.needs("НЕЩО", usd))
    }

    /** 1 CHF в USD: от USD/CHF, а ако го няма — от EUR/USD ÷ EUR/CHF. Металът няма такъв заобиколен път. */
    @Test fun crossRateFallback() {
        val chf = Instruments.get("EURCHF")!!
        assertEquals(1.25, Risk.conv(chf, "USD", 0.94) { p -> mapOf("USDCHF" to 0.8)[p] }!!, 1e-12)
        assertEquals(1.10 / 0.94, Risk.conv(chf, "USD", 0.94) { p -> mapOf("EURUSD" to 1.10)[p] }!!, 1e-12)
        assertNull(Risk.conv(chf, "USD", 0.94) { null })
        // Сметка в EUR: CHF → EUR директно от самата двойка.
        assertEquals(1 / 0.94, Risk.conv(chf, "EUR", 0.94) { null }!!, 1e-12)
        val silver = Instruments.get("XAGUSD")!!
        assertEquals(1.0, Risk.conv(silver, "USD", 31.0) { null }!!, 0.0)
        assertNull("XAG не е валута", Risk.conv(silver, "EUR", 31.0) { null })
        assertEquals(1 / 1.1, Risk.conv(silver, "EUR", 31.0) { p -> mapOf("EURUSD" to 1.1)[p] }!!, 1e-12)
    }

    /** Лотът по риска за EUR/CHF, GBP/JPY и среброто. */
    @Test fun lotsForCrossesAndSilver() {
        // EUR/CHF: 1 пипс = 10 CHF при 1 лот = 12,5 $ при USD/CHF 0,8; риск 50 $ при стоп 25 пипса → 0,16 лота.
        val chf = Risk.size("EURCHF", 0.9400, 0.9375, 10_000.0, 0.5, "USD") { p -> mapOf("USDCHF" to 0.8)[p] }!!
        assertEquals(12.5, chf.pipValue, 1e-9)
        assertEquals(25.0, chf.stopPips, 1e-9)
        assertEquals(0.16, chf.lots, 1e-9)
        // Само EUR/USD — пак смята (през EUR).
        val viaEur = Risk.size("EURCHF", 0.9400, 0.9375, 10_000.0, 0.5, "USD") { p -> mapOf("EURUSD" to 1.1)[p] }!!
        assertEquals(10 * 1.1 / 0.94, viaEur.pipValue, 1e-9)
        assertEquals(0.17, viaEur.lots, 1e-9) // 50 / (25 × 11,70) = 0,171 → надолу
        assertNull("без никакъв курс — не гадая", Risk.size("EURCHF", 0.9400, 0.9375, 10_000.0, 0.5, "USD") { null })
        // GBP/JPY: 1 пипс = 1000 JPY = 8 $ при USD/JPY 125; стоп 50 пипса → 50 / (50 × 8) = 0,125 → 0,12 лота.
        val gj = Risk.size("GBPJPY", 190.00, 189.50, 10_000.0, 0.5, "USD") { p -> mapOf("USDJPY" to 125.0)[p] }!!
        assertEquals(8.0, gj.pipValue, 1e-9)
        assertEquals(0.12, gj.lots, 1e-9)
        // Сребро: 1 пипс = 0,01 $ × 5000 унции = 50 $ при 1 лот; стоп 20 пипса → 50 / (20 × 50) = 0,05 лота.
        val silver = Risk.size("XAGUSD", 31.00, 30.80, 10_000.0, 0.5, "USD") { null }!!
        assertEquals(50.0, silver.pipValue, 1e-9)
        assertEquals(20.0, silver.stopPips, 1e-9)
        assertEquals(0.05, silver.lots, 1e-9)
        assertEquals("риск 50 $ (0,5% от 10 000 $) · стоп 20 пипса · 1 пипс = 2,5 $", Risk.explain(silver, 10_000.0).replace('\u00A0', ' '))
    }

    /** Печалбата по сделка на EUR/CHF в сметка в USD — с курса от сега; маржинът на среброто — по ливъриджа за метали. */
    @Test fun pnlAndMargin() {
        val t = MyTrades.manual(MyTrades.manualGroup("EURCHF", 1000), "EURCHF", 1, 0.9400, 0.5, 0.9375, 0.9450, null, 1000, 1000, "USD")
        val p = MyTrades.pnl(t, 0.9420, mapOf("USDCHF" to 0.8)::get)
        assertEquals(20.0, p.pips, 1e-9)
        assertEquals(0.0020 * 100_000 * 0.5 * 1.25, p.money!!, 1e-9)
        val viaEur = MyTrades.pnl(t, 0.9420, mapOf("EURUSD" to 1.1)::get)
        assertEquals(0.0020 * 100_000 * 0.5 * 1.1 / 0.9420, viaEur.money!!, 1e-9)
        assertNull(MyTrades.pnl(t, 0.9420) { null }.money)
        // Маржин: 1 лот сребро = 5000 унции × 31 $ при 1:10 → 15 500 $.
        assertEquals(15_500.0, Prop.margin("XAGUSD", 1.0, 31.0, 10.0, "USD") { null }!!, 1e-9)
        assertEquals(100_000 * 0.94 * 1.25 / 30, Prop.margin("EURCHF", 1.0, 0.94, 30.0, "USD") { p -> mapOf("USDCHF" to 0.8)[p] }!!, 1e-9)
        // Рискът по валута: при сделка в сребро — „среброто“.
        assertTrue(Prop.exposureText(Exposure("XAG", 100.0, 0.0, 1.0, 0.0, 1), "USD").startsWith("Ако среброто поскъпне"))
        val ex = Prop.exposure(listOf(t), mapOf("USDCHF" to Quote(0.8, 0)), 10_000.0)
        assertEquals(setOf("EUR", "CHF"), ex.map { it.currency }.toSet())
    }

    /** Новините: картите за валутата са за осемте със сигнали; моята сделка на кръстосана двойка пак получава напомняне. */
    @Test fun newsForCrosses() {
        assertEquals(listOf("USDCHF"), Impact.moves("CHF").map { it.pair })
        assertEquals(listOf("USDCHF"), Feeds.pairsFor(listOf("CHF")))
        assertEquals(-1, Impact.sign("XAGUSD", "USD"))
        assertEquals(1, Impact.sign("EURCHF", "EUR"))
        assertEquals(-1, Impact.sign("EURCHF", "CHF"))
        val t = MyTrades.manual(MyTrades.manualGroup("EURCHF", 1000), "EURCHF", 1, 0.9400, 0.5, 0.9375, 0.9450, null, 1000, 1000, "USD")
        val hit = MyNews.before(CalendarEvent("snb", 5000, "CHF", "SNB Policy Rate", "high"), listOf(t))
        assertNotNull("сделка по EUR/CHF и новина за CHF", hit)
        assertTrue(hit!!.lines.first().contains("EUR/CHF"))
    }

    /** Избраната двойка се следи 24 часа; старите се махат. */
    @Test fun watchedPairsExpire() {
        val t = 1_000_000L
        val s = Settings().watching("EURCHF", t)
        assertEquals(setOf("EURCHF"), s.watched(t + 3600))
        assertEquals(emptySet<String>(), s.watched(t + 25 * 3600))
        val later = s.watching("GBPJPY", t + 25 * 3600)
        assertEquals(setOf("GBPJPY"), later.watch.keys)
        assertEquals(emptySet<String>(), Settings(watch = mapOf("НЕЩО" to t)).watched(t))
        // Записва се и се чете.
        val dir = Files.createTempDirectory("watch").toFile()
        val f = java.io.File(dir, "settings.json")
        Settings.save(f, s)
        assertEquals(setOf("EURCHF"), Settings.load(f).watched(t + 60))
        dir.deleteRecursively()
    }

    /** Кръстосаните двойки нямат свещи в приложението — файл се появява чак когато се теглят. */
    @Test fun storeOnlyKnowsFetchedCrosses() {
        val dir = Files.createTempDirectory("store").toFile()
        val store = PriceStore(dir) { null }
        assertTrue(store.has("EURUSD", Bars.M15))
        // Версия 10: шестте кръстосани със сигнали (EUR/CHF…) се смятат от основните — винаги ги има; другите — само теглените.
        assertTrue(store.has("EURCHF", Bars.M15))
        assertFalse(store.has("EURCAD", Bars.M15))
        assertEquals((Instruments.CORE + Instruments.ALL.filter { it.synthetic }).map { it.key }.toSet(), store.coverage().keys)
        assertFalse("проверката не създава файл", store.has("EURCAD", Bars.M15))
        store.save("EURCAD", Bars.M15, listOf(doubleArrayOf(900.0, 1.47, 1.471, 1.469, 1.4705)))
        assertTrue(store.has("EURCAD", Bars.M15))
        assertTrue("EURCAD" in store.coverage().keys)
        dir.deleteRecursively()
    }

    /** Цикълът тегли избраната двойка и курса за превръщане — и спира след 24 часа. */
    @Test fun cycleFetchesWatchedPairs() = runBlocking {
        val dir = Files.createTempDirectory("cycle65").toFile()
        val files = AppFiles(dir)
        val catalog = Catalog.load()
        val seedEnd = files.store.bars("EURUSD", "M15").last().time
        val now = seedEnd + 900 + 1800
        val tiingo = """[{"date":"${Instant.ofEpochSecond(seedEnd + 900)}","open":0.94,"high":0.941,"low":0.939,"close":0.9405}]"""
        val http = FakeHttp().on("api.tiingo.com", 200, tiingo)
        val strategy = catalog.approved.first { it.endsWith("|EURUSD") }
        Settings.save(files.settings, Settings(selected = setOf(strategy), quietFrom = 0, quietTo = 0, watch = mapOf("EURCHF" to now - 3600, "GBPJPY" to now - 25 * 3600)))
        val shared = SharedEngine()
        Cycle(files, http, Keys(tiingo = "t"), catalog, shared, sleep = {}).run(now)
        val fx = http.calls.filter { "tiingo.com/tiingo/fx/" in it }.map { it.substringAfter("/fx/").substringBefore('/') }.toSet()
        assertTrue("$fx", "eurchf" in fx)
        assertTrue("курсът за превръщане в USD: $fx", "usdchf" in fx)
        assertTrue("$fx", "eurusd" in fx)
        assertFalse("изтекло: $fx", "gbpjpy" in fx)
        assertTrue(files.store.has("EURCHF", Bars.M15))
        assertEquals(0.9405, files.store.state().quotes["EURCHF"]!!.price, 1e-9)
        shared.release()
        dir.deleteRecursively(); Unit
    }
}
