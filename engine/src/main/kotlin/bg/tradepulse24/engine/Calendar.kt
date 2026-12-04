package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.security.MessageDigest
import java.time.OffsetDateTime
import kotlin.math.abs
import kotlin.math.sqrt

@Serializable
data class CalendarEvent(
    val id: String,
    val time: Long,
    val currency: String,
    val title: String,
    val impact: String = "low",
    val forecast: String = "",
    val previous: String = "",
    val actual: String? = null,
    val titleBg: String = "",
    val explain: String = "",
) {
    val high: Boolean get() = impact == "high"
    val released: Boolean get() = !actual.isNullOrBlank()
}

/** Изненада: колко се отклонява резултатът от прогнозата и в коя посока е за валутата. */
@Serializable
data class Surprise(val diff: Double, val z: Double? = null, val good: Boolean? = null, val text: String = "")

@Serializable
data class CalendarState(
    val events: List<CalendarEvent> = emptyList(),
    val updated: Long = 0,
    val attempt: Long = 0,
    val error: String? = null,
    /** История на изненадите по "валута|заглавие" за z-оценката. Пази се постоянно. */
    val history: Map<String, List<Double>> = emptyMap(),
)

object Calendar {
    const val URL = "https://nfs.faireconomy.media/ff_calendar_thisweek.json"
    private const val KEEP_DAYS = 45L
    private val IMPACT = mapOf("High" to "high", "Medium" to "medium", "Low" to "low", "Holiday" to "holiday")

    fun id(title: String, currency: String, time: Long): String {
        val digest = MessageDigest.getInstance("SHA-1").digest("$title|$currency|$time".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(12)
    }

    /** Седмичният JSON на ForexFactory (faireconomy). Резултат се приема само за минали събития. */
    fun parse(body: String, now: Long): List<CalendarEvent> {
        val root = JSON.parseToJsonElement(body) as? JsonArray ?: throw IllegalStateException("непонятен отговор от календара")
        return root.mapNotNull { row ->
            val e = row as? JsonObject ?: return@mapNotNull null
            fun s(name: String) = (e[name] as? JsonPrimitive)?.contentOrNull?.trim() ?: ""
            val t = runCatching { OffsetDateTime.parse(s("date")).toEpochSecond() }.getOrNull() ?: return@mapNotNull null
            val title = s("title"); val cur = s("country").uppercase()
            if (title.isEmpty()) return@mapNotNull null
            val actual = s("actual").takeIf { it.isNotEmpty() && t <= now }
            CalendarEvent(id(title, cur, t), t, cur, title, IMPACT[s("impact")] ?: "low", s("forecast"), s("previous"), actual)
        }.sortedBy { it.time }
    }

    /** Новото заменя старото; събития извън фийда се пазят до 45 дни назад. Историята на изненадите расте постоянно. */
    fun merge(state: CalendarState, fresh: List<CalendarEvent>, now: Long, translate: (List<String>) -> List<Pair<String, String>>): CalendarState {
        val old = state.events.associateBy { it.id }
        val firstNew = fresh.minOfOrNull { it.time } ?: now
        val out = LinkedHashMap<String, CalendarEvent>()
        val missing = fresh.filter { e -> old[e.id]?.titleBg.isNullOrEmpty() }.map { it.title }.distinct()
        val bg = if (missing.isEmpty()) emptyMap() else missing.zip(runCatching { translate(missing) }.getOrDefault(emptyList())).toMap()
        val history = state.history.toMutableMap()
        for (e in fresh) {
            val before = old[e.id]
            val (titleBg, explain) = bg[e.title] ?: ((before?.titleBg ?: "") to (before?.explain ?: ""))
            val merged = e.copy(titleBg = titleBg, explain = explain, actual = e.actual ?: before?.actual)
            if (merged.released && before?.released != true) {
                val d = diff(merged)
                if (d != null) {
                    val k = merged.currency + "|" + merged.title
                    history[k] = ((history[k] ?: emptyList()) + d).takeLast(36)
                }
            }
            out[e.id] = merged
        }
        for (e in state.events) if (!out.containsKey(e.id) && e.time >= now - KEEP_DAYS * 86400 && e.time < firstNew) out[e.id] = e
        return state.copy(events = out.values.sortedBy { it.time }, updated = now, attempt = now, error = null, history = history)
    }

    /** "215K" → 215000, "0.3%" → 0.3, "-1.2B" → -1.2e9, "<0.1%" → 0.1. */
    fun number(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        val m = Regex("""(-?\d+(?:\.\d+)?)\s*([KMBT%])?""", RegexOption.IGNORE_CASE).find(text.replace(",", "")) ?: return null
        val v = m.groupValues[1].toDoubleOrNull() ?: return null
        return when (m.groupValues[2].uppercase()) { "K" -> v * 1e3; "M" -> v * 1e6; "B" -> v * 1e9; "T" -> v * 1e12; else -> v }
    }

    private fun diff(e: CalendarEvent): Double? {
        val a = number(e.actual) ?: return null
        val f = number(e.forecast.ifBlank { e.previous }) ?: return null
        return a - f
    }

    /** При безработица и молби за помощи по-ниското е по-добро за валутата. */
    fun lowerIsBetter(title: String): Boolean = Regex("unemploy|jobless|claims|claimant", RegexOption.IGNORE_CASE).containsMatchIn(title)

    fun surprise(e: CalendarEvent, history: Map<String, List<Double>>): Surprise? {
        val d = diff(e) ?: return null
        val list = history[e.currency + "|" + e.title].orEmpty().dropLast(1)
        val z = if (list.size >= 6) {
            val mean = list.average(); val sd = sqrt(list.sumOf { (it - mean) * (it - mean) } / (list.size - 1))
            if (sd > 0) d / sd else null
        } else null
        if (abs(d) < 1e-12) return Surprise(0.0, z, null, "точно според прогнозата")
        val good = if (lowerIsBetter(e.title)) d < 0 else d > 0
        val strength = when { z == null -> ""; abs(z) >= 2 -> "силно "; abs(z) >= 1 -> "осезаемо "; else -> "леко " }
        val base = if (e.forecast.isBlank()) "спрямо предишната стойност" else "спрямо прогнозата"
        return Surprise(d, z, good, "${strength}${if (d > 0) "над" else "под"} очакванията ($base) — ${if (good) "по-добре" else "по-зле"} за ${e.currency}")
    }

    fun load(file: File): CalendarState = runCatching { JSON.decodeFromString(CalendarState.serializer(), file.readText()) }.getOrDefault(CalendarState())
    fun save(file: File, state: CalendarState) = writeAtomic(file, JSON.encodeToString(CalendarState.serializer(), state))
}
