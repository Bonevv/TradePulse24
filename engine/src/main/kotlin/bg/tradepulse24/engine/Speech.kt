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
        "time" to "изтекло време", "session" to "край на сесията", "eod" to "край на деня", "exit" to "сигнал за изход", "cancel" to "отмяна", "expired" to "изтекла поръчка",
        "sl" to "стоп", "signal" to "сигнал за изход", "reverse" to "обратен сигнал")

    fun reason(code: String?): String = REASONS[code ?: ""] ?: (code ?: "")

    data class Text(val title: String, val body: String, val speech: String)

    /** extra — например „Лот 0,15 при риск 1%“, добавя се към новите сигнали и входовете. */
    fun event(e: SignalEvent, now: Long, extra: String = ""): Text {
        val s = e.signal
        val name = s.pairName.ifEmpty { s.pair }
        val tail = "${s.strategyName}, ${s.tfLabel}"
        val add = if (extra.isBlank()) "" else " $extra."
        return when (e) {
            is SignalEvent.New -> {
                val orders = s.orders.joinToString("; ") { o -> "${orderWord(o.type, o.dir)} ${price(o.entry, s.pair)}, стоп ${price(o.stop, s.pair)}, цел ${price(o.tp1, s.pair)}" }
                val spoken = s.orders.joinToString(". ") { o -> "${orderWord(o.type, o.dir)} ${price(o.entry, s.pair)}, стоп ${price(o.stop, s.pair)}, първа цел ${price(o.tp1, s.pair)}" }
                val valid = s.validUntil?.let { " Валидна до ${MarketTime.label(it, now)}." } ?: ""
                Text("Нов сигнал · $name", "$orders · $tail.$valid$add", "Нов сигнал за $name. $spoken. Стратегия $tail.$valid$add")
            }
            is SignalEvent.Filled -> Text("Вход · $name", "${dirWord(s.direction)} на ${price(s.fillPrice, s.pair)}, стоп ${price(s.stop, s.pair)}, цел ${price(s.tp1, s.pair)} · $tail$add",
                "Поръчката за $name е изпълнена. ${dirWord(s.direction).replaceFirstChar { it.uppercase() }} на ${price(s.fillPrice, s.pair)}. Стоп ${price(s.stop, s.pair)}, първа цел ${price(s.tp1, s.pair)}.$add")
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

    private fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

    /** Няколко събития за един инструмент в едно съобщение. speak решава кои части да се изговорят. */
    fun group(events: List<SignalEvent>, now: Long, extra: (Signal) -> String, speak: (SignalEvent) -> Boolean): Text {
        val first = events.first().signal
        val name = first.pairName.ifEmpty { first.pair }
        val news = events.filterIsInstance<SignalEvent.New>()
        val buys = news.count { it.signal.direction > 0 }; val sells = news.count { it.signal.direction < 0 }; val both = news.size - buys - sells
        val parts = ArrayList<String>()
        if (news.isNotEmpty()) parts.add(count(news.size, "нов сигнал", "нови сигнала") + listOfNotNull(
            buys.takeIf { it > 0 }?.let { "$it за покупка" }, sells.takeIf { it > 0 }?.let { "$it за продажба" }, both.takeIf { it > 0 }?.let { "$it в двете посоки" }).joinToString(", ", " (", ")"))
        val others = events.size - news.size
        if (others > 0) parts.add(count(others, "промяна", "промени"))
        val title = "$name · " + parts.joinToString(" · ")
        val body = events.joinToString("\n") { e -> "• " + event(e, now, extra(e.signal)).body }
        val conflict = buys > 0 && sells > 0
        val spoken = events.filter(speak).joinToString(" ") { e -> event(e, now, extra(e.signal)).speech.replace("Нов сигнал за $name.", "Нов сигнал.").replace(" за $name", "") }
        val intro = "$name: " + parts.joinToString(" и ") + "." + if (conflict) " Внимание: сигналите са в различни посоки." else ""
        return Text(title, (if (conflict) "⚠ Сигнали в различни посоки\n" else "") + body, if (spoken.isBlank()) "" else "$intro $spoken")
    }

    fun sizing(z: Sizing?, riskPct: Double): String {
        if (z == null) return ""
        val lots = BigDecimal(z.lots).setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',')
        val money = BigDecimal(z.actualRisk).setScale(0, RoundingMode.HALF_UP).toPlainString()
        return if (z.tooSmall) "Внимание: дори 0,01 лота рискува $money ${z.currency}, повече от ${r(riskPct)}%"
        else "Лот $lots при риск ${r(riskPct)}% ($money ${z.currency})"
    }

    private fun eventName(e: CalendarEvent) = e.titleBg.ifEmpty { e.title }

    /** Сигналите, които новината засяга (текущите, по валутите на инструмента). */
    private fun touched(e: CalendarEvent, signals: List<Signal>) = signals.filter { it.current && Impact.sign(it.pair, e.currency) != 0 }

    /** signals — текущите сигнали: към напомнянето се добавя как новината засяга всеки от тях. */
    fun reminder(e: CalendarEvent, now: Long, signals: List<Signal> = emptyList()): Text {
        val minutes = ((e.time - now + 30) / 60).coerceAtLeast(0)
        val numbers = listOfNotNull(e.forecast.takeIf { it.isNotBlank() }?.let { "прогноза $it" }, e.previous.takeIf { it.isNotBlank() }?.let { "предишна $it" }).joinToString(", ")
        val spokenNumbers = listOfNotNull(e.forecast.takeIf { it.isNotBlank() }?.let { "Прогноза ${spokenValue(it)}" }, e.previous.takeIf { it.isNotBlank() }?.let { "предишна ${spokenValue(it)}" }).joinToString(", ")
        val outlook = Impact.outlook(e)
        val mine = touched(e, signals)
        val lines = listOf(listOf(MarketTime.label(e.time, now), numbers).filter { it.isNotBlank() }.joinToString(" · ")) +
            listOfNotNull(outlook?.better?.takeIf { it.isNotBlank() }, outlook?.worse?.takeIf { it.isNotBlank() }) +
            mine.take(3).mapNotNull { sig -> Impact.forSignal(sig, e)?.let { "⚠ ${sig.pairName.ifEmpty { sig.pair }} (${sig.strategyName}): $it" } } +
            listOfNotNull(e.aiBefore?.let { "AI: $it" })
        val spokenMine = mine.mapNotNull { Impact.spokenForSignal(it, e) }.distinct().take(2).joinToString(" ")
        val pairs = Feeds.pairsFor(listOf(e.currency)).mapNotNull { Instruments.get(it)?.name }.joinToString(", ")
        return Text("След $minutes мин · ${e.currency} ${eventName(e)}", lines.joinToString("\n"),
            listOf("След $minutes минути: ${e.currency}, ${eventName(e)}.", if (spokenNumbers.isNotEmpty()) "$spokenNumbers." else "", Impact.spokenRule(e),
                spokenMine.ifBlank { "Внимавай с отворените позиции по $pairs." }).filter { it.isNotBlank() }.joinToString(" "))
    }

    fun result(e: CalendarEvent, surprise: Surprise?, signals: List<Signal> = emptyList()): Text {
        val head = "${e.currency} ${eventName(e)}: ${e.actual}"
        val vs = listOfNotNull(e.forecast.takeIf { it.isNotBlank() }?.let { "прогноза $it" }, e.previous.takeIf { it.isNotBlank() }?.let { "предишна $it" }).joinToString(", ")
        val spokenVs = listOfNotNull(e.forecast.takeIf { it.isNotBlank() }?.let { "при прогноза ${spokenValue(it)}" }, e.previous.takeIf { it.isNotBlank() }?.let { "предишна ${spokenValue(it)}" }).joinToString(", ")
        val mine = touched(e, signals)
        val after = Impact.after(e)
        val g = Impact.good(e)
        val only = mine.map { it.pair }.toSet()
        val spokenAfter = if (g == null) "" else "Обикновено това ${if (g) "поскъпва" else "поевтинява"} ${e.currency}" +
            (if (only.isEmpty()) "." else ": " + Impact.spokenArrows(Impact.moves(e.currency), g, only) + ".")
        val lines = listOf(listOf(vs, surprise?.text ?: "").filter { it.isNotBlank() }.joinToString(" · ")) + listOfNotNull(after) +
            mine.take(3).mapNotNull { sig -> Impact.forSignal(sig, e)?.let { "⚠ ${sig.pairName.ifEmpty { sig.pair }} (${sig.strategyName}): $it" } } +
            listOfNotNull(e.aiAfter?.let { "AI: $it" })
        return Text(head, lines.filter { it.isNotBlank() }.joinToString("\n"),
            listOf("Излезе ${eventName(e)} за ${e.currency}: ${spokenValue(e.actual ?: "")}${if (spokenVs.isNotEmpty()) ", $spokenVs" else ""}.",
                surprise?.text?.let { it.replaceFirstChar { c -> c.uppercase() } + "." } ?: "", spokenAfter,
                mine.mapNotNull { Impact.spokenForSignal(it, e) }.distinct().take(2).joinToString(" ")).filter { it.isNotBlank() }.joinToString(" "))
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
