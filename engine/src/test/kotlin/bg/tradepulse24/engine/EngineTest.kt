package bg.tradepulse24.engine

import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.nio.file.Files

class EngineTest {
    companion object {
        lateinit var engine: SignalEngine
        val catalog = Catalog.load()

        @BeforeClass @JvmStatic fun start() = runBlocking {
            val t = System.currentTimeMillis()
            engine = SignalEngine.create()
            println("Зареждане на двигателя: ${System.currentTimeMillis() - t} ms")
        }

        @AfterClass @JvmStatic fun stop() = engine.close()
    }

    @Test fun info() = runBlocking {
        val info = engine.info()
        assertTrue(info, info.contains("mobile-1.0") && info.contains("XAUUSD"))
    }

    @Test fun catalogIsHonest() {
        assertTrue(catalog.entries.size > 100)
        assertTrue("има одобрени комбинации", catalog.approved.isNotEmpty())
        for (key in catalog.approved) {
            val (id, pair) = key.split('|')
            val e = catalog.eval(id, pair)!!
            assertTrue("$key е одобрена само над случайните входове", (e.bench?.z ?: 0.0) >= 1.65)
            assertTrue("$key печели и след стрес на разходите", (e.stressR ?: -1.0) > 0)
        }
        for (key in catalog.defaults()) assertTrue(key in catalog.approved)
    }

    @Test fun chartForStrategies() = runBlocking {
        val dir = Files.createTempDirectory("tp").toFile()
        val store = PriceStore(dir)
        val now = store.bars("EURUSD", "M15").last().time + 900
        val items = catalog.items(catalog.defaults())
        var withLines = 0
        var t = System.currentTimeMillis()
        for ((id, pairs) in items.entries.take(8)) {
            val c = engine.chart(now, store, id, pairs.first(), 200)
            assertNull("$id: ${c.error}", c.error)
            assertEquals(id, 200, c.bars.size)
            for (l in c.lines) assertEquals(l.label, c.bars.size, l.values.size)
            if (c.lines.isNotEmpty()) withLines++
            assertTrue(c.trades.all { it.fillTime == null || c.index(it.fillTime!!) >= -1 })
            println("$id ${pairs.first()}: ${c.trades.size} сделки, линии ${c.lines.map { it.label }}, без рисуване ${c.hidden}, код ${c.coded} · ${System.currentTimeMillis() - t} ms")
            t = System.currentTimeMillis()
        }
        assertTrue("поне една стратегия има линии върху цената", withLines > 0)
        // Осцилаторите — в отделно поле, със същия брой стойности и нивата от правилата.
        val rsi = engine.chart(now, store, "lib_rsi_30_70-H1", "EURUSD", 200)
        assertNull(rsi.error)
        val panel = rsi.panels.single()
        assertTrue(panel.label, panel.label.startsWith("RSI(14)"))
        assertEquals(200, panel.lines[0].values.size)
        assertTrue(panel.levels.toString(), panel.levels.containsAll(listOf(30.0, 50.0, 70.0)))
        assertTrue("RSI не е в „без рисуване“", rsi.hidden.none { it.startsWith("RSI") })
        val macd = engine.chart(now, store, "lib_macd_signal-H1", "EURUSD", 200).panels.single()
        assertEquals(listOf(false, false, true), macd.lines.map { it.bars })
        val coded = engine.chart(now, store, "graal-H1", "EURUSD", 200)
        assertEquals(listOf("ADX(14)", "+DI(14)", "−DI(14)"), coded.panels.single().lines.map { it.label })
        println("Полета: ${rsi.panels.map { it.label to it.levels }} · ${macd.label} · ${coded.panels.map { it.label }}")
        val bad = engine.chart(now, store, "няма-H1", "EURUSD")
        assertNotNull(bad.error)
    }

    @Test fun signalsOnSeedHistory() = runBlocking {
        val dir = Files.createTempDirectory("tp").toFile()
        val store = PriceStore(dir)
        val items = catalog.items(catalog.defaults())
        val now = store.bars("EURUSD", "M15").last().time + 900
        val t = System.currentTimeMillis()
        val run = engine.run(now, store, items)
        val ms = System.currentTimeMillis() - t
        println("Сигнали за ${items.values.sumOf { it.size }} комбинации: ${run.signals.size} (${run.signals.count { it.current }} активни) за $ms ms; грешки: ${run.errors}")
        assertEquals(emptyList<String>(), run.errors)
        assertTrue(run.signals.all { it.pair in Instruments.KEYS && it.signalTime <= now })
        for (s in run.signals.filter { it.status == "pending" }) assertTrue(s.id, s.orders.isNotEmpty() && s.orders.all { it.stop != null && it.entry != null })
        for (s in run.signals.filter { it.status == "open" }) assertTrue(s.id, s.fillPrice != null && s.stop != null)
        // Колко държи всяка стратегия (Версия 7, „☀ Дневна · обикновено ~5 ч“): от приключилите сделки по свещите в телефона.
        assertTrue(run.holds.isNotEmpty())
        for (h in run.holds) assertTrue(h.toString(), h.n > 0 && h.median in 1..h.p75 && h.weekend in 0.0..1.0)
        assertTrue("ключът е като на сигнала", run.holds.any { h -> run.signals.any { it.key == h.key } })
        // Повторното изчисление със същите данни дава същия резултат.
        val again = engine.run(now, store, items)
        assertEquals(run.signals.map { it.id to it.status }, again.signals.map { it.id to it.status })
        dir.deleteRecursively(); Unit
    }

    @Test fun translatesCalendarTitles() = runBlocking {
        val out = engine.translate(listOf("Non-Farm Employment Change", "BOC Monetary Policy Report"))
        assertEquals(2, out.size)
        assertTrue(out[1].second, out[1].second.contains("Канада"))
    }
}
