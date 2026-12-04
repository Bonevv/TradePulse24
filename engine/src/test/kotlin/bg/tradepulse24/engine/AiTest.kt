package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.file.Files

class AiTest {
    private val now = 1_796_000_000L
    private fun ok(text: String) = HttpResponse(200, """{"choices":[{"message":{"role":"assistant","content":${JSON.encodeToString(kotlinx.serialization.serializer<String>(), text)}}}]}""")

    @Test fun picksModels() {
        assertEquals("openai/gpt-oss-120b", AiClient.pick(AiClient.GROQ, listOf("whisper-large-v3", "llama-3.1-8b-instant", "openai/gpt-oss-120b"), false))
        assertEquals("llama-3.1-8b-instant", AiClient.pick(AiClient.GROQ, listOf("whisper-large-v3", "llama-3.1-8b-instant", "openai/gpt-oss-120b"), true))
        assertEquals("qwen/qwen3-32b", AiClient.pick(AiClient.GROQ, listOf("whisper-large-v3", "qwen/qwen3-32b"), false))
        val gemini = listOf("gemini-2.0-flash", "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-flash-preview-05-20", "gemini-2.5-pro", "gemini-2.5-flash-image", "gemini-3-flash-preview")
        assertEquals("gemini-2.5-flash", AiClient.pick(AiClient.GEMINI, gemini, false))
        assertEquals("gemini-2.5-flash-lite", AiClient.pick(AiClient.GEMINI, gemini, true))
    }

    @Test fun fallsBackToGemini() {
        val dir = Files.createTempDirectory("ai").toFile()
        val http = FakeHttp()
            .on("api.groq.com/openai/v1/models", 200, """{"data":[{"id":"llama-3.3-70b-versatile","active":true}]}""")
            .on("api.groq.com/openai/v1/chat", 429, """{"error":{"message":"Rate limit reached. Please try again in 7m30s.","code":"rate_limit_exceeded"}}""")
            .on("generativelanguage.googleapis.com/v1beta/openai/models", 200, """{"object":"list","data":[{"id":"models/gemini-2.5-flash"},{"id":"models/gemini-2.5-flash-lite"}]}""")
            .on("generativelanguage.googleapis.com/v1beta/openai/chat") { _, body -> assertTrue(body!!.contains("gemini-2.5-flash")); ok("Здравей") }
        val ai = AiClient(http, mapOf(AiClient.GROQ to "g", AiClient.GEMINI to "m"), java.io.File(dir, "ai.json"))
        val answer = ai.complete(listOf(ChatMessage("user", "здрасти")), now)
        assertEquals("gemini", answer.provider); assertEquals("Здравей", answer.text)
        // Groq е на пауза ~7,5 мин: следващата заявка не го пита.
        val before = http.calls.count { it.contains("groq.com/openai/v1/chat") }
        ai.complete(listOf(ChatMessage("user", "пак")), now + 60)
        assertEquals(before, http.calls.count { it.contains("groq.com/openai/v1/chat") })
        // След паузата Groq отново е първи.
        http.on("x", 200, "")
        dir.deleteRecursively()
    }

    @Test fun reportsMissingKeysAndRejectedKeys() {
        val dir = Files.createTempDirectory("ai").toFile()
        try { AiClient(FakeHttp(), emptyMap(), java.io.File(dir, "ai.json")).complete(listOf(ChatMessage("user", "x")), now); fail() }
        catch (e: AiProblem) { assertEquals("nokey", e.code) }
        val http = FakeHttp().on("api.groq.com/openai/v1/models", 401, """{"error":{"message":"Invalid API Key"}}""")
        try { AiClient(http, mapOf(AiClient.GROQ to "bad"), java.io.File(dir, "ai.json")).complete(listOf(ChatMessage("user", "x")), now); fail() }
        catch (e: AiProblem) { assertTrue(e.message, e.message!!.contains("отказан")) }
        dir.deleteRecursively()
    }

    @Test fun retriesWhenModelRetired() {
        val dir = Files.createTempDirectory("ai").toFile()
        var lists = 0
        val http = FakeHttp()
            .on("api.groq.com/openai/v1/models") { _, _ -> lists++; HttpResponse(200, if (lists == 1) """{"data":[{"id":"llama-3.3-70b-versatile"}]}""" else """{"data":[{"id":"openai/gpt-oss-20b"}]}""") }
            .on("api.groq.com/openai/v1/chat") { _, body -> if (body!!.contains("llama-3.3")) HttpResponse(400, """{"error":{"message":"The model has been decommissioned","code":"model_decommissioned"}}""") else ok("""{"items":[]}""") }
        val answer = AiClient(http, mapOf(AiClient.GROQ to "k"), java.io.File(dir, "ai.json")).complete(listOf(ChatMessage("user", "x")), now, json = true)
        assertEquals("openai/gpt-oss-20b", answer.model)
        dir.deleteRecursively()
    }

    @Test fun parsesHeadlineAnalysis() {
        val text = "```json\n{\"items\":[{\"i\":0,\"bg\":\"Пауъл: лихвите остават високи\",\"impact\":\"high\",\"tone\":{\"USD\":1,\"XAU\":-1,\"BTC\":1},\"why\":\"Ястребово\"}]}\n```"
        val updates = AiContext.parseHeadlines(text)
        val h = Headline("a", "f", "s", "Powell", time = now).let { updates[0]!!.invoke(it) }
        assertEquals("Пауъл: лихвите остават високи", h.titleBg)
        assertEquals("high", h.impact)
        assertEquals(mapOf("USD" to 1, "XAU" to -1), h.tone)
        assertEquals("Ястребово", h.why)
        assertEquals("Ок", Assistant.plain("**Ок**"))
        assertTrue(AiClient.waitFrom("Please try again in 1h2m3.5s", now) == now + 3723)
    }
}
