package bg.tradepulse24.engine

import kotlin.math.abs

/**
 * Как новина за една валута влияе на инструментите — по правила, без AI.
 * По-добри данни (над прогнозата; при безработица и молби за помощи — под нея) обикновено поскъпват валутата.
 * Валутата първа в двойката (EUR в EUR/USD) → двойката расте; втора (CAD в USD/CAD) → пада. Златото върви обратно на USD.
 * Това е обичайната реакция, не гаранция: пазарът понякога вече е заложил резултата или гледа ревизиите.
 */
object Impact {
    /** sign: +1 — двойката расте, когато валутата поскъпва; -1 — пада. */
    data class Move(val pair: String, val name: String, val sign: Int)

    enum class Kind { NUMBER, TALK, HOLIDAY, OTHER }

    data class Outlook(
        val currency: String,
        val kind: Kind,
        val lowerBetter: Boolean,
        /** С какво се сравнява резултатът: прогнозата, а ако я няма — предишната стойност. */
        val reference: String?,
        val moves: List<Move>,
        /** „По-добре (над 0.3%) → USD поскъпва“ и стрелките за двойките. */
        val better: String,
        val worse: String,
    )

    /** Подпис за важни новини, около които съветът за вход е „изчакай“. */
    data class Guard(val event: CalendarEvent, val minutes: Int, val before: Boolean)

    private val TALK = Regex("speaks|speech|testimony|press conference|statement|minutes|policy report|hearing|testifies|remarks|summary of opinions|monetary policy report", RegexOption.IGNORE_CASE)

    /**
     * Новините за валутата засягат инструмента: двойката — двете ѝ валути; златото, среброто и петрола — USD;
     * индексите — валутата им (US30 — USD, GER40 — EUR, UK100 — GBP).
     */
    fun touches(pair: String, currency: String): Boolean = Instruments.get(pair)?.currencies?.contains(currency) == true

    /**
     * +1 — инструментът обикновено расте, когато валутата поскъпва; −1 — пада; 0 — не го засяга или посоката не е ясна.
     * При индексите и петрола посоката не е ясна: силни данни за USD могат да вдигнат US30 (по-силна икономика) или да го свалят
     * (по-високи лихви) — затова 0, а новината се брои само като риск (touches).
     */
    fun sign(pair: String, currency: String): Int {
        val inst = Instruments.get(pair) ?: return 0
        if (inst.cfd) return 0
        if (inst.metal) return if (currency == "USD") -1 else 0
        return when (currency) { inst.base -> 1; inst.quote -> -1; else -> 0 }
    }

    /** Засегнатите инструменти за валутата — от осемте със сигнали (за USD — всички осем, включително златото). Кръстосаните — само при моя сделка (MyNews). */
    fun moves(currency: String): List<Move> = Instruments.CORE.mapNotNull { inst ->
        val s = sign(inst.key, currency)
        if (s == 0) null else Move(inst.key, inst.name, s)
    }

    fun arrow(sign: Int) = if (sign > 0) "↑" else "↓"

    /** "EUR/USD ↓ · USD/JPY ↑ …" при поскъпване (strong = true) или поевтиняване на валутата. only — ограничава до тези двойки. */
    fun arrows(moves: List<Move>, strong: Boolean, only: Set<String>? = null): String =
        moves.filter { only == null || it.pair in only }.joinToString(" · ") { "${it.name} ${arrow(if (strong) it.sign else -it.sign)}" }

    /** Същото за глас: „EUR/USD надолу, USD/JPY нагоре“. */
    fun spokenArrows(moves: List<Move>, strong: Boolean, only: Set<String>? = null): String =
        moves.filter { only == null || it.pair in only }.joinToString(", ") { "${it.name} ${if ((if (strong) it.sign else -it.sign) > 0) "нагоре" else "надолу"}" }

    fun kind(e: CalendarEvent): Kind = when {
        e.impact == "holiday" -> Kind.HOLIDAY
        Calendar.number(e.forecast) != null || Calendar.number(e.previous) != null -> Kind.NUMBER
        TALK.containsMatchIn(e.title) -> Kind.TALK
        else -> Kind.OTHER
    }

    fun outlook(e: CalendarEvent): Outlook? {
        if (e.currency !in Instruments.CURRENCIES) return null
        val moves = moves(e.currency)
        val c = e.currency
        val lower = Calendar.lowerIsBetter(e.title)
        val up = "$c поскъпва: ${arrows(moves, true)}"
        val down = "$c поевтинява: ${arrows(moves, false)}"
        return when (kind(e)) {
            Kind.NUMBER -> {
                val ref = e.forecast.ifBlank { e.previous }
                val label = if (e.forecast.isNotBlank()) "" else "предишната "
                val (hi, lo) = "над $label$ref" to "под $label$ref"
                Outlook(c, Kind.NUMBER, lower, ref,  moves,
                    "По-добре (${if (lower) lo else hi}) → $up",
                    "По-зле (${if (lower) hi else lo}) → $down")
            }
            Kind.TALK -> Outlook(c, Kind.TALK, false, null, moves,
                "Тон за по-високи лихви (ястребов) → $up",
                "Тон за по-ниски лихви (гълъбов) → $down")
            Kind.HOLIDAY -> Outlook(c, Kind.HOLIDAY, false, null, moves,
                "Празник: банките за $c почиват — по-тънък пазар, възможни резки движения по ${moves.joinToString(", ") { it.name }}.", "")
            Kind.OTHER -> Outlook(c, Kind.OTHER, false, null, moves,
                "Без прогноза. Добра изненада за $c → $up", "Лоша изненада → $down")
        }
    }

    /** Дали резултатът е по-добър за валутата: true/false, null — точно по прогнозата или без числа. */
    fun good(e: CalendarEvent): Boolean? {
        if (!e.released) return null
        val a = Calendar.number(e.actual) ?: return null
        val f = Calendar.number(e.forecast.ifBlank { e.previous }) ?: return null
        val d = a - f
        if (abs(d) < 1e-12) return null
        return if (Calendar.lowerIsBetter(e.title)) d < 0 else d > 0
    }

    /** След резултата: какво обикновено следва. */
    fun after(e: CalendarEvent): String? {
        if (!e.released || e.currency !in Instruments.CURRENCIES) return null
        val moves = moves(e.currency)
        val g = good(e)
        if (Calendar.number(e.actual) == null || Calendar.number(e.forecast.ifBlank { e.previous }) == null) return null
        if (g == null) return "Точно по ${if (e.forecast.isBlank()) "предишната стойност" else "прогнозата"} — обикновено без голямо движение заради самата новина."
        return if (g) "По-добре от очакваното → ${e.currency} обикновено поскъпва: ${arrows(moves, true)}"
        else "По-зле от очакваното → ${e.currency} обикновено поевтинява: ${arrows(moves, false)}"
    }

    private fun side(d: Int) = if (d > 0) "покупката" else "продажбата"

    /**
     * Какво значи новината за сигнала: „по-добри данни за CAD → USD/CAD ↓ — срещу покупката“.
     * След резултата — дали излезлото е в полза или срещу сделката.
     */
    fun forSignal(signal: Signal, e: CalendarEvent): String? {
        val s = sign(signal.pair, e.currency)
        if (s == 0) return null
        val d = signal.direction
        val name = signal.pairName.ifEmpty { Instruments.get(signal.pair)?.name ?: signal.pair }
        val k = kind(e)
        val (goodWord, badWord) = when (k) {
            Kind.TALK -> "ястребов тон" to "гълъбов тон"
            else -> "по-добри данни" to "по-слаби данни"
        }
        if (k == Kind.HOLIDAY) return "Празник за ${e.currency}: по-тънък пазар за $name."
        if (e.released && k == Kind.NUMBER) {
            val g = good(e) ?: return "Излезе по прогнозата — без ясна посока за $name."
            val move = if (g) s else -s
            val verdict = when { d == 0 -> ""; move * d > 0 -> " — в полза на ${side(d)}"; else -> " — срещу ${side(d)}" }
            return "Излезе ${if (g) "по-добре" else "по-зле"} за ${e.currency} → $name ${arrow(move)}$verdict."
        }
        if (d == 0) return "$goodWord за ${e.currency} → $name ${arrow(s)}; $badWord → ${arrow(-s)}. Може да задейства едната от поръчките."
        val help = s * d > 0
        return "$goodWord за ${e.currency} → $name ${arrow(s)} — ${if (help) "в полза на" else "срещу"} ${side(d)}; $badWord — ${if (help) "срещу нея" else "в нейна полза"}."
    }

    /** За глас: „По-високо от прогнозата обикновено поскъпва USD, по-ниско — го поевтинява.“ */
    fun spokenRule(e: CalendarEvent): String {
        val c = e.currency
        if (c !in Instruments.CURRENCIES) return ""
        return when (kind(e)) {
            Kind.NUMBER -> if (Calendar.lowerIsBetter(e.title)) "По-ниско от прогнозата е по-добре за $c и обикновено го поскъпва, по-високо — го поевтинява."
                else "По-високо от прогнозата обикновено поскъпва $c, по-ниско — го поевтинява."
            Kind.TALK -> "Ястребов тон обикновено поскъпва $c, гълъбов — го поевтинява."
            Kind.HOLIDAY -> "Празник за $c — пазарът е по-тънък."
            Kind.OTHER -> ""
        }
    }

    /** За глас: какво значи новината за сигнала, без стрелки. */
    fun spokenForSignal(signal: Signal, e: CalendarEvent): String? {
        val s = sign(signal.pair, e.currency)
        val d = signal.direction
        if (s == 0 || d == 0) return null
        val name = signal.pairName.ifEmpty { Instruments.get(signal.pair)?.name ?: signal.pair }
        val what = "твоя сигнал за $name ${if (d > 0) "покупка" else "продажба"}"
        val k = kind(e)
        if (k == Kind.HOLIDAY || k == Kind.OTHER) return null
        if (e.released) {
            val g = good(e) ?: return null
            return if ((if (g) s else -s) * d > 0) "Резултатът е в полза на $what." else "Резултатът е срещу $what."
        }
        val (a, b) = if (k == Kind.TALK) "ястребов тон" to "гълъбов" else "по-добри данни" to "по-слаби"
        return if (s * d > 0) "За $what: $a са в полза на сделката, $b — срещу." else "За $what: $a са срещу сделката, $b — в нейна полза."
    }

    /** Важните (червени) новини за валутите на инструмента, най-близката първа. */
    fun relevant(pair: String, events: List<CalendarEvent>): List<CalendarEvent> =
        events.filter { it.high && touches(pair, it.currency) }

    /**
     * Важна новина за валутите на инструмента до ahead мин напред (по подразбиране — minutes) или до minutes мин назад.
     * ahead е по-голямо, когато новината обикновено мести инструмента повече от половин стоп (Guide.waitBefore).
     */
    fun guard(pair: String, events: List<CalendarEvent>, now: Long, minutes: Int, ahead: Int = minutes): Guard? {
        if (minutes <= 0 && ahead <= 0) return null
        val e = relevant(pair, events).filter { it.time - now in -minutes * 60L..ahead * 60L }.minByOrNull { abs(it.time - now) } ?: return null
        val before = e.time > now
        return Guard(e, (abs(e.time - now) / 60).toInt(), before)
    }

    fun span(seconds: Long): String {
        val m = (seconds + 30) / 60
        return if (m < 60) "$m мин" else if (m % 60 == 0L) "${m / 60} ч" else "${m / 60} ч ${m % 60} мин"
    }
}
