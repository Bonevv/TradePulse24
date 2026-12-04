package bg.tradepulse24.engine

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/** Текстове за известия и за четене на глас. Числата са с десетична запетая, за да ги чете правилно българският глас. */
object Speech {
    fun price(v: Double?, pair: String): String {
        if (v == null) return "—"
        val digits = Instruments.get(pair)?.digits ?: 5
        return BigDecimal(v).setScale(digits, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')
    }

    fun r(v: Double?): String = if (v == null) "—" else BigDecimal(v).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

    /** "215K" → "215 хиляди", "-0.3%" → "минус 0,3 процента". */
    fun spokenValue(text: String): String {
        val m = Regex("""^\s*([<>])?\s*(-?)(\d+(?:\.\d+)?)\s*([KMBT%])?\s*$""", RegexOption.IGNORE_CASE).find(text.replace(",", "")) ?: return text
        val (cmp, minus, num, unit) = m.destructured
        val word = when (unit.uppercase()) { "K" -> " хиляди"; "M" -> " милиона"; "B" -> " милиарда"; "T" -> " трилиона"; "%" -> " процента"; else -> "" }
        val prefix = when (cmp) { "<" -> "под "; ">" -> "над "; else -> "" }
        return prefix + (if (minus == "-") "минус " else "") + num.replace('.', ',') + word
    }

    fun dirWord(dir: Int) = if (dir > 0) "покупка" else "продажба"

    private fun orderWord(type: String?, dir: Int) = when (type) {
        "limit" -> if (dir > 0) "лимит за покупка" else "лимит за продажба"
        "market" -> if (dir > 0) "покупка по пазара" else "продажба по пазара"
        else -> if (dir > 0) "покупка над" else "продажба под"
    }

    private val REASONS = mapOf("tp" to "цел", "tp1" to "първа цел", "tp2" to "втора цел", "stop" to "стоп", "be" to "стоп на входа", "trail" to "плъзгащ стоп",
        "time" to "изтекло време", "session" to "край на сесията", "eod" to "край на деня", "exit" to "сигнал за изход", "cancel" to "отмяна", "expired" to "изтекла поръчка")

    fun reason(code: String?): String = REASONS[code ?: ""] ?: (code ?: "")

    data class Text(val title: String, val body: String, val speech: String)

    fun event(e: SignalEvent, now: Long): Text {
        val s = e.signal
        val name = s.pairName.ifEmpty { s.pair }
        val tail = "${s.strategyName}, ${s.tfLabel}"
        return when (e) {
            is SignalEvent.New -> {
                val orders = s.orders.joinToString("; ") { o -> "${orderWord(o.type, o.dir)} ${price(o.entry, s.pair)}, стоп ${price(o.stop, s.pair)}, цел ${price(o.tp1, s.pair)}" }
                val spoken = s.orders.joinToString(". ") { o -> "${orderWord(o.type, o.dir)} ${price(o.entry, s.pair)}, стоп ${price(o.stop, s.pair)}, първа цел ${price(o.tp1, s.pair)}" }
                val valid = s.validUntil?.let { " Валидна до ${MarketTime.label(it, now)}." } ?: ""
                Text("Нов сигнал · $name", "$orders · $tail.$valid", "Нов сигнал за $name. $spoken. Стратегия $tail.$valid")
            }
            is SignalEvent.Filled -> Text("Вход · $name", "${dirWord(s.direction)} на ${price(s.fillPrice, s.pair)}, стоп ${price(s.stop, s.pair)}, цел ${price(s.tp1, s.pair)} · $tail",
                "Поръчката за $name е изпълнена. ${dirWord(s.direction).replaceFirstChar { it.uppercase() }} на ${price(s.fillPrice, s.pair)}. Стоп ${price(s.stop, s.pair)}, първа цел ${price(s.tp1, s.pair)}.")
            is SignalEvent.Closed -> {
                val res = s.r?.let { (if (it >= 0) "+" else "") + r(it) + "R" } ?: ""
                Text("Изход · $name $res", "Затворена: ${reason(s.reason)} · $tail",
                    "Сделката по $name е затворена — ${reason(s.reason)}. Резултат ${s.r?.let { (if (it < 0) "минус " else "плюс ") + r(abs(it)) + " R" } ?: "неизвестен"}.")
            }
            is SignalEvent.Cancelled -> Text("Отменена · $name", "Поръчката не се задейства (${reason(s.reason)}) · $tail", "Поръчката за $name е отменена.")
            is SignalEvent.StopMoved -> Text("Нов стоп · $name", "Стопът е преместен от ${price(e.from, s.pair)} на ${price(e.to, s.pair)} · $tail",
                "Стопът за $name е преместен на ${price(e.to, s.pair)}.")
        }
    }

    private fun eventName(e: CalendarEvent) = e.titleBg.ifEmpty { e.title }

    fun reminder(e: CalendarEvent, now: Long): Text {
        val minutes = ((e.time - now + 30) / 60).coerceAtLeast(0)
        val numbers = listOfNotNull(e.forecast.takeIf { it.isNotBlank() }?.let { "прогноза $it" }, e.previous.takeIf { it.isNotBlank() }?.let { "предишна $it" }).joinToString(", ")
        val spokenNumbers = listOfNotNull(e.forecast.takeIf { it.isNotBlank() }?.let { "Прогноза ${spokenValue(it)}" }, e.previous.takeIf { it.isNotBlank() }?.let { "предишна ${spokenValue(it)}" }).joinToString(", ")
        val pairs = Feeds.pairsFor(listOf(e.currency)).mapNotNull { Instruments.get(it)?.name }.joinToString(", ")
        return Text("След $minutes мин · ${e.currency} ${eventName(e)}", listOf(MarketTime.label(e.time, now), numbers, "засяга $pairs").filter { it.isNotBlank() }.joinToString(" · "),
            "След $minutes минути: ${e.currency}, ${eventName(e)}. ${if (spokenNumbers.isNotEmpty()) "$spokenNumbers." else ""} Внимавай с отворените позиции по $pairs.")
    }

    fun result(e: CalendarEvent, surprise: Surprise?): Text {
        val head = "${e.currency} ${eventName(e)}: ${e.actual}"
        val vs = listOfNotNull(e.forecast.takeIf { it.isNotBlank() }?.let { "прогноза $it" }, e.previous.takeIf { it.isNotBlank() }?.let { "предишна $it" }).joinToString(", ")
        val spokenVs = listOfNotNull(e.forecast.takeIf { it.isNotBlank() }?.let { "при прогноза ${spokenValue(it)}" }, e.previous.takeIf { it.isNotBlank() }?.let { "предишна ${spokenValue(it)}" }).joinToString(", ")
        return Text(head, listOf(vs, surprise?.text ?: "").filter { it.isNotBlank() }.joinToString(" · "),
            "Излезе ${eventName(e)} за ${e.currency}: ${spokenValue(e.actual ?: "")}${if (spokenVs.isNotEmpty()) ", $spokenVs" else ""}. ${surprise?.text?.let { it.replaceFirstChar { c -> c.uppercase() } + "." } ?: ""}")
    }

    fun headline(h: Headline): Text {
        val title = h.titleBg ?: h.title
        val tone = h.tone.entries.joinToString(", ") { (c, v) -> "$c ${if (v > 0) "↑" else "↓"}" }
        return Text("Важна новина · ${h.source}", listOf(title, tone, h.why ?: "").filter { it.isNotBlank() }.joinToString(" · "), "Важна новина от ${h.source}: $title. ${h.why ?: ""}")
    }

    /** Няколко заглавия за „Прочети новините“. */
    fun digest(items: List<Headline>, events: List<CalendarEvent>, now: Long): String {
        val sb = StringBuilder()
        val upcoming = events.filter { it.time > now && it.time < now + 12 * 3600 && it.high }.take(5)
        if (upcoming.isNotEmpty()) sb.append("Предстоящи важни събития: ").append(upcoming.joinToString("; ") { "в ${MarketTime.label(it.time, now)} ${it.currency} ${eventName(it)}" }).append(". ")
        val done = events.filter { it.released && it.time in (now - 8 * 3600)..now && it.impact != "low" }.takeLast(4)
        if (done.isNotEmpty()) sb.append("Обявени днес: ").append(done.joinToString("; ") { "${it.currency} ${eventName(it)} ${spokenValue(it.actual ?: "")}" }).append(". ")
        if (items.isNotEmpty()) sb.append("Заглавия: ").append(items.joinToString(". ") { (it.titleBg ?: it.title).trimEnd('.') }).append('.')
        return sb.toString().ifBlank { "Няма нови заглавия и предстоящи важни събития." }
    }
}
