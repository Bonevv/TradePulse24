package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File

/** Ключовете се пазят криптирани от приложението; тук само се подават. Никога не се записват в обикновени файлове. */
data class Keys(val tiingo: String = "", val twelve: String = "", val groq: String = "", val gemini: String = "") {
    val hasPrices: Boolean get() = tiingo.isNotBlank() || twelve.isNotBlank()
    val hasAi: Boolean get() = groq.isNotBlank() || gemini.isNotBlank()
}

@Serializable
data class Settings(
    /** Следени комбинации "стратегия-графика|инструмент". null = препоръчаните от честния тест. */
    val selected: Set<String>? = null,
    val notifySignals: Boolean = true,
    val speakSignals: Boolean = true,
    val notifyEvents: Boolean = true,
    val speakEvents: Boolean = true,
    /** Колко минути преди важна новина да напомня. 0 = без напомняне. */
    val eventMinutes: Int = 15,
    /** "high" — само важните (червените); "medium" — и средните. */
    val eventImpact: String = "high",
    val speakResults: Boolean = true,
    val headlineAi: Boolean = true,
    val speakHeadlines: Boolean = true,
    val briefAuto: Boolean = true,
    val briefHour: Int = 8,
    val briefSpeak: Boolean = false,
    val quietFrom: Int = 23,
    val quietTo: Int = 7,
    val speechRate: Float = 1.0f,
    val shortAnswers: Boolean = true,
    /** Чети отговорите на AI на глас и при писан въпрос (при гласов въпрос — винаги). */
    val speakAnswers: Boolean = false,
    val feeds: List<Feed> = Feeds.DEFAULT,
    val aiOrder: List<String> = listOf(AiClient.GROQ, AiClient.GEMINI),
    val groqModel: String = "",
    val geminiModel: String = "",
) {
    fun selection(catalog: Catalog): Set<String> = selected ?: catalog.defaults().toSet()

    fun quiet(now: Long): Boolean {
        if (quietFrom == quietTo) return false
        val h = MarketTime.sofia(now).hour
        return if (quietFrom < quietTo) h in quietFrom until quietTo else h >= quietFrom || h < quietTo
    }

    fun impactOk(impact: String): Boolean = impact == "high" || (eventImpact == "medium" && impact == "medium")

    companion object {
        fun load(file: File): Settings = runCatching { JSON.decodeFromString(serializer(), file.readText()) }.getOrDefault(Settings())
            .let { s -> s.copy(feeds = Feeds.DEFAULT.map { d -> s.feeds.firstOrNull { it.id == d.id }?.let { d.copy(enabled = it.enabled) } ?: d } + s.feeds.filter { f -> Feeds.DEFAULT.none { it.id == f.id } }) }
        fun save(file: File, settings: Settings) = writeAtomic(file, JSON.encodeToString(serializer(), settings))
    }
}
