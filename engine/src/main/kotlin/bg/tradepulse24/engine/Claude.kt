package bg.tradepulse24.engine

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Claude (Anthropic) — платен доставчик по желание, с ключ на потребителя.
 * Заявката е директно към Messages API през HTTP слоя на приложението: официалната Java библиотека е ~50 MB
 * за един от деветте доставчика. Не се ползва съвместимият с OpenAI адрес — само собственият API на Anthropic.
 */
object Claude {
    const val URL = "https://api.anthropic.com/v1/messages"
    const val VERSION = "2026-10-21"
    const val DEFAULT_MODEL = "claude-opus-5-5"
    /** По-евтини варианти, които потребителят може да впише в полето за модел. */
    val CHEAPER = listOf("claude-sonnet-5-5", "claude-haiku-5-5")

    /** При тези модели, ако защитният филтър откаже заявката, сървърът сам я пуска на подходящ друг модел. */
    private val FALLBACK = setOf("claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5")
    /** Моделите, които приемат output_config.effort (по-старите връщат грешка 400 за него). */
    private val EFFORT = Regex("^claude-(fable|mythos|opus|sonnet|haiku)-5|^claude-opus-4-[5-8]|^claude-sonnet-4-6")

    fun headers(key: String, model: String): Map<String, String> = buildMap {
        put("x-api-key", key.trim())
        put("anthropic-version", VERSION)
        put("Content-Type", "application/json")
        if (model in FALLBACK) put("anthropic-beta", "server-side-fallback-2026-07-01")
    }

    /**
     * Системните съобщения отиват в полето system. Последователни съобщения с една и съща роля се сливат.
     * Мисленето е включено по подразбиране и се брои в max_tokens, затова таванът е широк — плаща се само използваното.
     * effort "low": кратки обяснения и отговори не изискват дълго мислене. Температура не се подава (новата версия на API я отказва).
     */
    fun body(model: String, messages: List<ChatMessage>, maxTokens: Int): String = buildJsonObject {
        put("model", model)
        put("max_tokens", maxOf(maxTokens * 4, 16_000))
        val system = messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        if (system.isNotBlank()) put("system", system)
        val turns = ArrayList<Pair<String, String>>()
        for (m in messages.filter { it.role != "system" }) {
            val role = if (m.role == "assistant") "assistant" else "user"
            if (turns.isNotEmpty() && turns.last().first == role) turns[turns.size - 1] = role to (turns.last().second + "\n\n" + m.content)
            else turns.add(role to m.content)
        }
        // Разговорът трябва да започва с user и да завършва с user (без готово начало на отговора).
        if (turns.firstOrNull()?.first == "assistant") turns.add(0, "user" to "Здравей.")
        if (turns.lastOrNull()?.first == "assistant") turns.add("user" to "Продължи.")
        putJsonArray("messages") { for ((role, text) in turns) addJsonObject { put("role", role); put("content", text) } }
        if (EFFORT.containsMatchIn(model)) putJsonObject("output_config") { put("effort", "low") }
        if (model in FALLBACK) put("fallbacks", "default")
    }.toString()

    /** Текстът от отговора. Първо се гледа stop_reason: при отказ съдържанието може да е празно или недовършено. */
    fun text(body: String): String {
        val root = JSON.parseToJsonElement(body).jsonObject
        val stop = (root["stop_reason"] as? JsonPrimitive)?.contentOrNull
        if (stop == "refusal") {
            val category = ((root["stop_details"] as? JsonObject)?.get("category") as? JsonPrimitive)?.contentOrNull
            throw AiProblem("refusal", "Claude отказа заявката" + (category?.let { " ($it)" } ?: "") + ". Опитва се следващият доставчик.")
        }
        val content = root["content"] as? JsonArray ?: throw AiProblem("server", "Празен отговор от Claude.")
        val text = content.mapNotNull { block ->
            val o = block as? JsonObject ?: return@mapNotNull null
            if ((o["type"] as? JsonPrimitive)?.contentOrNull != "text") return@mapNotNull null
            (o["text"] as? JsonPrimitive)?.contentOrNull
        }.joinToString("").trim()
        if (text.isEmpty()) throw AiProblem("empty", if (stop == "max_tokens") "Claude стигна лимита на дължина, без да отговори." else "Claude върна празен текст.")
        return text
    }
}
