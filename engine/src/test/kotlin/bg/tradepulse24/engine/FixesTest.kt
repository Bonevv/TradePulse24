package bg.tradepulse24.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Поправки във версия 4: претоварен AI (503) и ограничението на Google News (429). */
class FixesTest {
    private val now = 1_796_000_000L
    private fun ok(text: String) = HttpResponse(200, """{"choices":[{"message":{"role":"assistant","content":${JSON.encodeToString(kotlinx.serialization.serializer<String>(), text)}}}]}""")
    private val busy = HttpResponse(503, """{"error":{"code":503,"message":"The model is overloaded. Please try again later.","status":"UNAVAILABLE"}}""")
    private val geminiModels = """{"object":"list","data":[{"id":"models/gemini-2.5-flash"},{"id":"models/gemini-2.5-flash-lite"}]}"""

    /** Един повторен опит след 3 секунди — ако мине, грешка не се показва и не се записва. */
    @Test fun busyRetriesOnce() {
        val dir = Files.createTempDirectory("ai").toFile()
        var calls = 0
        val http = FakeHttp()
            .on("generativelanguage.googleapis.com/v1beta/openai/models", 200, geminiModels)
            .on("generativelanguage.googleapis.com/v1beta/openai/chat") { _, _ -> calls++; if (calls == 1) busy else ok("Здравей") }
        val slept = ArrayList<Long>()
        val ai = AiClient(http, mapOf(AiClient.GEMINI to "m"), java.io.File(dir, "ai.json"), sleep = { slept.add(it) })
        val answer = ai.complete(listOf(ChatMessage("user", "здрасти")), now)
        assertEquals("Здравей", answer.text)
        assertEquals(listOf(AiClient.BUSY_RETRY_MS), slept)
        assertTrue(ai.state().lastError.isEmpty())
        assertEquals(now, ai.state().okAt[AiClient.GEMINI])
        dir.deleteRecursively()
    }

    /** Два пъти 503: пауза 15 минути, отговаря следващият доставчик; грешката остава само в „Състояние“. */
    @Test fun busyTwicePausesAndFallsBack() {
        val dir = Files.createTempDirectory("ai").toFile()
        val http = FakeHttp()
            .on("generativelanguage.googleapis.com/v1beta/openai/models", 200, geminiModels)
            .on("generativelanguage.googleapis.com/v1beta/openai/chat") { _, _ -> busy }
            .on("api.groq.com/openai/v1/models", 200, """{"data":[{"id":"llama-3.3-70b-versatile"}]}""")
            .on("api.groq.com/openai/v1/chat") { _, _ -> ok("от Groq") }
        val ai = AiClient(http, mapOf(AiClient.GEMINI to "m", AiClient.GROQ to "g"), java.io.File(dir, "ai.json"), listOf(AiClient.GEMINI, AiClient.GROQ), sleep = {})
        val answer = ai.complete(listOf(ChatMessage("user", "x")), now)
        assertEquals(AiClient.GROQ, answer.provider)
        assertEquals(2, http.calls.count { it.contains("generativelanguage") && it.contains("/chat") })
        assertEquals(now + AiClient.BUSY_PAUSE, ai.state().blocked[AiClient.GEMINI])
        assertTrue(ai.state().lastError[AiClient.GEMINI]!!.contains("претоварен"))
        // В следващите 15 минути Gemini не се пита.
        ai.complete(listOf(ChatMessage("user", "пак")), now + 600)
        assertEquals(2, http.calls.count { it.contains("generativelanguage") && it.contains("/chat") })
        dir.deleteRecursively()
    }

    /** Google News: при 429 — пауза 2 часа с ясно съобщение; иначе най-често на 30 минути; „само злато“ не се пита отделно. */
    @Test fun googleNewsLimit() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("feeds").toFile()
        val files = AppFiles(dir)
        val feeds = Feeds.DEFAULT.map { it.copy(enabled = it.id == "google" || it.id == "gold" || it.id == "fxstreet") }
        Settings.save(files.settings, Settings(selected = emptySet(), feeds = feeds, quietFrom = 0, quietTo = 0))
        var limited = true
        val rss = "<rss><channel><item><title>Dollar slips</title><pubDate>Mon, 30 Nov 2026 10:00:00 GMT</pubDate></item></channel></rss>"
        val http = FakeHttp()
            .on("news.google.com") { _, _ -> if (limited) HttpResponse(429, "Too Many Requests") else HttpResponse(200, rss) }
            .on("fxstreet", 200, rss)
        suspend fun run(t: Long) = Cycle(files, http, Keys(), Catalog.load(), SharedEngine(), sleep = {}).run(t, force = true)
        fun google() = http.calls.count { it.contains("news.google.com") }

        run(now)
        assertEquals("едно търсене, не две", 1, google())
        val st = files.headlines().status["google"]!!
        assertFalse(st.ok)
        assertTrue(st.error!!, st.error!!.startsWith("временно ограничен до "))
        assertEquals(now + Feeds.LIMIT_PAUSE, st.until)
        assertTrue(files.headlines().status["fxstreet"]!!.ok)

        limited = false
        run(now + 3600)
        assertEquals("в паузата не се пита", 1, google())
        run(now + Feeds.LIMIT_PAUSE + 60)
        assertEquals(2, google())
        assertTrue(files.headlines().status["google"]!!.ok)
        run(now + Feeds.LIMIT_PAUSE + 60 + 600)
        assertEquals("най-често на 30 минути", 2, google())
        run(now + Feeds.LIMIT_PAUSE + 60 + Feeds.GOOGLE_EVERY)
        assertEquals(3, google())
        dir.deleteRecursively()
    }

    /** Старите настройки с двете търсения на Google минават на новото, освен ако адресът е ръчно променен. */
    @Test fun oldGoogleFeedsMigrate() {
        val old = listOf(Feed("google", "Google News: Forex", "https://news.google.com/rss/search?q=forex+when:1d", true), Feed("gold", "Google News: злато", "https://news.google.com/rss/search?q=gold", true, listOf("XAU")))
        val merged = Feeds.merge(old)
        assertEquals(Feeds.DEFAULT.first { it.id == "google" }.url, merged.first { it.id == "google" }.url)
        val edited = Feeds.merge(listOf(old[0].copy(url = "https://news.google.com/rss/search?q=mine", edited = true)))
        assertEquals("https://news.google.com/rss/search?q=mine", edited.first { it.id == "google" }.url)
    }
}
