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
    /** Откъде е резултатът (име): безплатният календар обикновено не го подава, затова се търси в други източници. */
    val source: String? = null,
    /** Обяснение от AI преди и след новината (само ако е включено в настройките или е поискано с бутона). */
    val aiBefore: String? = null,
    val aiAfter: String? = null,
    /** Вид на източника на резултата: calendar, official, api, headlines, ai (виж Results). */
    val via: String? = null,
    /** От кой календар е събитието (CalendarSources); null = ForexFactory. */
    val src: String? = null,
    /** Часът е приблизителен (напр. Японската централна банка няма точен час). */
    val tentative: Boolean = false,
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
    /** Кога са питани услугите за резултати. */
    val resultsAt: Long = 0,
    val resultsError: String? = null,
    /** Последната проверка на всеки източник на календара. */
    val sources: Map<String, SourceStatus> = emptyMap(),
)

object Calendar {
    /** ForexFactory (faireconomy) дава безплатно само текущата седмица, неделя – събота. Файл за следващата седмица няма (404). */
    const val URL = "https://nfs.faireconomy.media/ff_calendar_thisweek.json"
    const val KEEP_DAYS = 60L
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
            CalendarEvent(id(title, cur, t), t, cur, title, IMPACT[s("impact")] ?: "low", s("forecast"), s("previous"), actual,
                source = actual?.let { "ForexFactory" }, via = actual?.let { Results.CALENDAR })
        }.sortedBy { it.time }
    }

    /** Само ForexFactory — за съвместимост и тестове. */
    fun merge(state: CalendarState, fresh: List<CalendarEvent>, now: Long, translate: (List<String>) -> List<Pair<String, String>>): CalendarState =
        mergeSources(state, mapOf(CalendarSources.FF to fresh), now, null, translate)

    /**
     * Новото заменя старото, поотделно за всеки изтеглен източник: в периода, който източникът е дал, остава само това, което е в него
     * (отменените изчезват); преди и след него старото се пази (архив до 60 дни назад). Неизтеглените източници остават, както са.
     * Бъдещите събития на изключен източник изчезват. Накрая се махат повторенията (CalendarSources.dedupe). Историята на изненадите расте постоянно.
     */
    fun mergeSources(state: CalendarState, batches: Map<String, List<CalendarEvent>>, now: Long, enabled: Set<String>?, translate: (List<String>) -> List<Pair<String, String>>): CalendarState {
        val old = state.events.associateBy { it.id }
        val fresh = batches.values.flatten().distinctBy { it.id }
        val ranges = batches.filterValues { it.isNotEmpty() }.mapValues { (_, list) -> list.minOf { it.time }..list.maxOf { it.time } }
        val out = LinkedHashMap<String, CalendarEvent>()
        val missing = fresh.filter { e -> old[e.id]?.titleBg.isNullOrEmpty() }.map { it.title }.distinct()
        val bg = if (missing.isEmpty()) emptyMap() else missing.zip(runCatching { translate(missing) }.getOrDefault(emptyList())).toMap()
        val history = state.history.toMutableMap()
        for (e in fresh) {
            val before = old[e.id]
            val (titleBg, explain) = bg[e.title] ?: ((before?.titleBg ?: "") to (before?.explain ?: ""))
            val merged = e.copy(titleBg = titleBg, explain = explain, actual = e.actual ?: before?.actual,
                source = if (e.actual != null) e.source else before?.source, via = if (e.actual != null) e.via else before?.via,
                aiBefore = before?.aiBefore, aiAfter = before?.aiAfter)
            if (merged.released && before?.released != true) {
                val d = diff(merged)
                if (d != null) {
                    val k = merged.currency + "|" + merged.title
                    history[k] = ((history[k] ?: emptyList()) + d).takeLast(36)
                }
            }
            out[e.id] = merged
        }
        for (e in state.events) {
            if (out.containsKey(e.id) || e.time < now - KEEP_DAYS * 86400) continue
            val src = e.src ?: CalendarSources.FF
            if (enabled != null && src !in enabled && e.time > now) continue
            val range = ranges[src]
            if (range != null && e.time in range) continue
            out[e.id] = e
        }
        return state.copy(events = CalendarSources.dedupe(out.values.toList(), now), updated = now, attempt = now, error = null, history = history)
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

    private val PERIOD = setOf("mm", "yy", "qq")
    private val DROP = setOf("the", "in", "of", "for", "and", "sa", "nsa", "prelim", "preliminary", "flash", "final", "advance", "revised", "est", "estimate",
        "us", "u", "s", "usa", "united", "states", "canada", "canadian", "uk", "britain", "british", "kingdom", "eurozone", "euro", "area", "ez", "japan", "japanese",
        "australia", "australian", "aussie", "new", "zealand", "nz", "switzerland", "swiss", "change", "data", "index", "rate", "s.a")
    private val ALIAS = listOf(
        "non-farm" to "nonfarm", "non farm" to "nonfarm", "payrolls" to "nonfarm employment", "nfp" to "nonfarm employment",
        "jobless claims" to "claims", "initial claims" to "claims", "unemployment claims" to "claims",
        "consumer price index" to "cpi", "inflation rate" to "cpi", "inflation" to "cpi", "hicp" to "cpi",
        "producer price index" to "ppi", "gross domestic product" to "gdp", "purchasing managers index" to "pmi", "purchasing managers' index" to "pmi",
        "month over month" to "mm", "month-over-month" to "mm", "m/m" to "mm", "mom" to "mm", "monthly" to "mm",
        "year over year" to "yy", "year-over-year" to "yy", "y/y" to "yy", "yoy" to "yy", "annual" to "yy", "annualized" to "yy",
        "quarter over quarter" to "qq", "q/q" to "qq", "qoq" to "qq", "quarterly" to "qq",
        "net change in employment" to "employment", "employment change" to "employment", "change in employment" to "employment",
        "interest rate decision" to "policy", "rate decision" to "policy", "cash rate" to "policy", "bank rate" to "policy", "policy rate" to "policy",
        "federal funds rate" to "policy", "main refinancing rate" to "policy", "overnight rate" to "policy", "official bank rate" to "policy",
        "germany" to "german", "france" to "french", "italy" to "italian", "spain" to "spanish",
    )

    /** Думите на показателя, приведени към общ вид — за сравнение на заглавие от новина със събитие от календара. */
    fun words(text: String): Set<String> {
        var t = " " + text.lowercase() + " "
        for ((a, b) in ALIAS) t = t.replace(a, " $b ")
        return t.split(Regex("[^a-z0-9]+")).filter { it.length > 0 && it !in DROP }.toSet()
    }

    /** 0..1: колко си приличат показателят от новината и събитието; 0, ако периодите (м/м, г/г) са различни. */
    fun similarity(eventTitle: String, indicator: String): Double {
        val a = words(eventTitle); val b = words(indicator)
        val pa = a intersect PERIOD; val pb = b intersect PERIOD
        if (pa.isNotEmpty() && pb.isNotEmpty() && pa != pb) return 0.0
        val x = a - PERIOD; val y = b - PERIOD
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (y.containsAll(x)) return 1.0
        return (x intersect y).size.toDouble() / (x union y).size
    }

    /**
     * Попълва резултатите от заглавията (FXStreet и др. публикуват „… rose to 6.9% vs 6.8% expected“) и официалните статистики.
     * kinds — вида на всеки източник (feed id → official/news…); order — включените източници на резултати по ред.
     */
    fun applyReleases(state: CalendarState, headlines: List<Headline>, now: Long, order: List<String> = Results.DEFAULT_ORDER, kinds: Map<String, String> = emptyMap()): Pair<CalendarState, List<CalendarEvent>> {
        val candidates = headlines.flatMap { h ->
            (listOfNotNull(h.release) + h.extra).map { r ->
                val kind = when { r.by == "ai" -> Results.AI; kinds[h.feed] == "official" -> Results.OFFICIAL; else -> Results.HEADLINES }
                ResultCandidate(r.currency, r.indicator, r.actual, r.forecast, h.time, h.source, kind)
            }
        }
        return applyResults(state, candidates, now, order)
    }

    /** Мястото на резултата в реда. Стар запис без вид: без източник — от календара, с източник — от заглавие. */
    private fun rank(e: CalendarEvent, order: List<String>): Int = when (e.via) {
        Results.CALENDAR -> -1
        null -> if (e.source == null) -1 else order.indexOf(Results.HEADLINES).takeIf { it >= 0 } ?: order.size
        else -> order.indexOf(e.via).takeIf { it >= 0 } ?: order.size
    }

    /**
     * Съпоставя кандидатите със събитията: същата валута, ясно съвпадение на показателя и време.
     * Заглавие — до 3 ч. след събитието; услуга с точен час — ±10 мин; без надежден час — само в последните 12 ч. и по-строго съвпадение.
     * По-горен в реда източник заменя по-долния; при двама еднакво добри кандидати с различни числа — нищо. Числото се проверява за правдоподобност.
     */
    fun applyResults(state: CalendarState, candidates: List<ResultCandidate>, now: Long, order: List<String> = Results.DEFAULT_ORDER): Pair<CalendarState, List<CalendarEvent>> {
        val usable = candidates.filter { it.kind in order }
        if (usable.isEmpty()) return state to emptyList()
        val history = state.history.toMutableMap()
        val filled = ArrayList<CalendarEvent>()
        val events = state.events.map { e ->
            if (e.time > now || now - e.time > 12 * 3600 || e.impact == "holiday") return@map e
            val current = if (e.released) rank(e, order) else Int.MAX_VALUE
            val scored = usable.filter { c ->
                c.currency == e.currency && order.indexOf(c.kind) < current && when {
                    c.kind == Results.API && c.time != null -> abs(c.time - e.time) <= 600
                    c.time == null -> true
                    else -> c.time >= e.time - 120 && c.time <= e.time + 3 * 3600
                }
            }.map { c -> c to similarity(e.title, c.indicator) }
                .filter { (c, score) -> score >= (if (c.time == null) 0.75 else 0.5) }
                .sortedWith(compareBy({ order.indexOf(it.first.kind) }, { -it.second }))
            val best = scored.firstOrNull() ?: return@map e
            val (cand, score) = best
            // Други събития по-добре ли пасват на същия показател? Тогава той не е за това събитие.
            val rival = state.events.any { o -> o.id != e.id && o.currency == e.currency && abs(o.time - e.time) <= (if (cand.time == null) 12 * 3600 else 3600) && similarity(o.title, cand.indicator) > score }
            if (rival) return@map e
            val actual = Results.like(cand.actual, e.forecast.ifBlank { e.previous })
            val conflict = scored.drop(1).any { it.first.kind == cand.kind && it.second == score && Results.like(it.first.actual, e.forecast.ifBlank { e.previous }) != actual }
            if (conflict || !Results.plausible(actual, e)) return@map e
            // Услуга без точен час: прогнозата ѝ трябва да съвпада с тази в календара, ако я има.
            if (cand.time == null && cand.forecast != null && e.forecast.isNotBlank()) {
                val a = number(Results.like(cand.forecast, e.forecast)); val b = number(e.forecast)
                if (a != null && b != null && abs(a - b) > 1e-9 + abs(b) * 0.01) return@map e
            }
            val out = e.copy(actual = actual, source = cand.source, via = cand.kind)
            val k = e.currency + "|" + e.title
            val d = diff(out)
            if (d != null) {
                val list = history[k].orEmpty()
                val old = if (e.released) diff(e) else null
                history[k] = (if (old != null && list.lastOrNull() == old) list.dropLast(1) else list).plus(d).takeLast(36)
            }
            if (!e.released) filled.add(out)
            out
        }
        return state.copy(events = events, history = history) to filled
    }

    fun load(file: File): CalendarState = runCatching { JSON.decodeFromString(CalendarState.serializer(), file.readText()) }.getOrDefault(CalendarState())
    fun save(file: File, state: CalendarState) = writeAtomic(file, JSON.encodeToString(CalendarState.serializer(), state))
}
