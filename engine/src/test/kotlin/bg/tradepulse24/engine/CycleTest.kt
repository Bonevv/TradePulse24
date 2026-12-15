package bg.tradepulse24.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.Instant

class CycleTest {
    @Test fun fullCycleWithFakeNetwork() = runBlocking {
        val dir = Files.createTempDirectory("cycle").toFile()
        val files = AppFiles(dir)
        val catalog = Catalog.load()
        val seedEnd = files.store.bars("EURUSD", "M15").last().time
        val now = seedEnd + 900 + 1800 // 30 мин след началото на последната свещ + 15
        val nextBar = seedEnd + 900
        val tiingo = """[{"date":"${Instant.ofEpochSecond(nextBar)}","open":1.1,"high":1.2,"low":1.0,"close":1.15},{"date":"${Instant.ofEpochSecond(nextBar + 900)}","open":1.15,"high":1.16,"low":1.14,"close":1.155}]"""
        val eventTime = now + 10 * 60
        val ff = """[{"title":"CPI m/m","country":"USD","date":"${Instant.ofEpochSecond(eventTime)}","impact":"High","forecast":"0.3%","previous":"0.2%"}]"""
        val http = FakeHttp()
            .on("api.tiingo.com", 200, tiingo)
            .on("faireconomy", 200, ff)
            .on("fxstreet", 200, "<rss><channel><item><title>Dollar jumps after Fed</title><pubDate>${java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochSecond(now - 600).atZone(java.time.ZoneOffset.UTC))}</pubDate></item></channel></rss>")
            .on("api.groq.com/openai/v1/models", 200, """{"data":[{"id":"llama-3.1-8b-instant"},{"id":"openai/gpt-oss-120b"}]}""")
            .on("api.groq.com/openai/v1/chat") { _, body ->
                val text = if (body!!.contains("ЗАГЛАВИЯ")) """{"items":[{"i":0,"bg":"Доларът скача след Фед","impact":"high","tone":{"USD":1},"why":"Решение на Фед"}]}""" else "Обзор: днес е важна инфлацията в САЩ."
                HttpResponse(200, """{"choices":[{"message":{"content":${JSON.encodeToString(kotlinx.serialization.serializer<String>(), text)}}}]}""")
            }
        Settings.save(files.settings, Settings(selected = setOf(catalog.defaults().first()), quietFrom = 0, quietTo = 0))
        val shared = SharedEngine()
        val report = Cycle(files, http, Keys(tiingo = "t", groq = "g"), catalog, shared, sleep = {}).run(now)
        println("Цикъл: ${report.announcements.map { it.key }} грешки: ${report.errors}")
        assertTrue(report.prices != null)
        assertTrue(files.signals.exists())
        val reminder = report.announcements.firstOrNull { it.kind == "event" }
        assertTrue("напомняне за CPI", reminder != null && reminder.speak && reminder.speech.contains("След 10 минути"))
        val headline = files.headlines().items.single()
        assertEquals("Доларът скача след Фед", headline.titleBg)
        assertTrue(report.announcements.any { it.kind == "headline" })
        // Проверката „от теста насам“ започва в първия цикъл: цените на всички одобрени инструменти (не само на избраната) и първите
        // Forward.CHUNK стратегии; останалите — в следващите цикли.
        val pool = Forward.pool(catalog, setOf(catalog.defaults().first()))
        val poolPairs = pool.values.flatten().toSet()
        // Кръстосаните (GBP/JPY…) не се теглят — смятат се от двете основни, а те се теглят.
        assertTrue("цените на всички за проверката", report.prices!!.total >= Crosses.sources(poolPairs).size)
        var fwd = files.forward()
        assertEquals(catalog.dataEnd, fwd.since)
        assertEquals(now, fwd.passAt)
        assertEquals(pool.keys.sorted().drop(Forward.CHUNK), fwd.queue)
        assertEquals(pool.keys.sorted().take(Forward.CHUNK).sumOf { pool[it]!!.size }, fwd.combos.size)
        // Вторият цикъл не повтаря съобщенията.
        val second = Cycle(files, http, Keys(tiingo = "t", groq = "g"), catalog, shared, sleep = {}).run(now + 60)
        assertTrue(second.announcements.none { it.key == reminder!!.key })
        assertTrue(files.cycleState().log.isNotEmpty())
        fwd = files.forward()
        assertEquals(pool.keys.sorted().drop(2 * Forward.CHUNK), fwd.queue)
        assertEquals(now, fwd.passAt)
        // „Провери сега“ — останалите наведнъж; първия път препоръката само се запомня (без известие).
        var t = System.currentTimeMillis()
        val third = Cycle(files, http, Keys(tiingo = "t", groq = "g"), catalog, shared, sleep = {}).run(now + 120, forwardNow = true)
        println("„Провери сега“ за ${pool.size - 2 * Forward.CHUNK} стратегии: ${System.currentTimeMillis() - t} ms")
        fwd = files.forward()
        assertTrue(fwd.queue.isEmpty())
        assertEquals(now + 120, fwd.doneAt)
        assertEquals(pool.values.sumOf { it.size }, fwd.combos.size)
        assertEquals(catalog.withForward(fwd).recommended("all"), fwd.announced["all"])
        assertTrue(third.announcements.none { it.kind == "strategies" })
        // Нова обиколка — след Forward.EVERY; дотогава не.
        Cycle(files, http, Keys(tiingo = "t", groq = "g"), catalog, shared, sleep = {}).run(now + 180)
        assertEquals(now, files.forward().passAt)
        t = System.currentTimeMillis()
        Cycle(files, http, Keys(tiingo = "t", groq = "g"), catalog, shared, sleep = {}).run(now + Forward.EVERY)
        assertEquals(now + Forward.EVERY, files.forward().passAt)
        println("Цикъл с начало на обиколка: ${System.currentTimeMillis() - t} ms")
        // Въпрос към AI с контекст.
        val answer = Assistant(files, http, Keys(groq = "g")).ask("Какво да следя?", now)
        assertTrue(answer.text.isNotBlank())
        assertEquals(2, files.chat().size)
        shared.release()
        dir.deleteRecursively(); Unit
    }

    @Test fun signalDiffEvents() {
        val base = Signal("a", "s-H1", pair = "EURUSD", tf = "H1", status = "pending", signalTime = 1000, orders = listOf(Order(1, entry = 1.1, stop = 1.09, tp1 = 1.11)))
        val e1 = SignalDiff.events(emptyList(), listOf(base), 2000)
        assertTrue(e1.single() is SignalEvent.New)
        assertTrue("стар сигнал не се обявява", SignalDiff.events(emptyList(), listOf(base), 1000 + 4 * 3600).isEmpty())
        val open = base.copy(status = "open", dir = 1, fillPrice = 1.1, fillTime = 2500, stop = 1.09)
        assertTrue(SignalDiff.events(listOf(base), listOf(open), 3000).single() is SignalEvent.Filled)
        val moved = open.copy(stop = 1.1)
        assertTrue(SignalDiff.events(listOf(open), listOf(moved), 3000).single() is SignalEvent.StopMoved)
        val closed = moved.copy(status = "closed", r = 1.5, reason = "tp2", exitTime = 2900)
        val t = Speech.event(SignalDiff.events(listOf(moved), listOf(closed), 3000).single(), 3000)
        assertTrue(t.speech, t.speech.contains("плюс 1,5 R") && t.speech.contains("втора цел"))
        // Стар изход (след пауза или първо наваксване на цените) не се обявява.
        assertTrue(SignalDiff.events(listOf(moved), listOf(closed.copy(exitTime = 100)), 3000 + 3 * 3600).isEmpty())
        assertTrue(SignalDiff.events(listOf(base), listOf(open.copy(fillTime = 100)), 3000 + 3 * 3600).isEmpty())
    }
}
