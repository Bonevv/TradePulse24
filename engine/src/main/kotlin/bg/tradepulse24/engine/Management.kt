package bg.tradepulse24.engine

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Версия 10 — „Как се управлява сделката“: стопът, целите и изходът на стратегията, с цените за брокера.
 * Казва само това, което стратегията прави в теста (описанието идва от двигателя — Signal.manage): дали и кога се мести стопът и къде,
 * дали целта е фиксирана и къде е, кога се излиза. Плюс едно сравнение от теста при фиксиран стоп: „стоп на входа при +1R“ — по-добре или по-лошо.
 * Цените са по нивата на модела (поръчката или входа на стратегията): там стратегията мести стопа си.
 */
object Management {
    /** Един ред: icon — 🛡 стоп, 🎯 цел, 🚪 изход по правило, 🔁 обратен сигнал, ⏰ час, ⏳ срок, 💡 сравнение от теста. */
    data class Line(val icon: String, val text: String) {
        val full: String get() = "$icon $text"
    }

    /** До толкова свещи срокът по брой свещи се казва (по-дългият не е практическо ограничение). */
    const val MAX_BARS_SHOWN = 60
    /** Под толкова R на сделка разликата при „стоп на входа при +1R“ е „без разлика“. */
    const val BE_SAME = 0.01

    /**
     * Нивата, по които се смята планът: посоката, входът и първоначалният стоп на модела, целите и (при отворена сделка) стопът сега.
     * dir = 0 и entry = null — две поръчки в двете посоки: планът е в R, без цени.
     */
    data class Levels(val dir: Int, val entry: Double?, val stop: Double?, val tp1: Double?, val tp2: Double?, val open: Boolean = false, val stopNow: Double? = null)

    /** Нивата на сигнала: отворен — входът на модела; чакащ — поръчката в посоката side (при две поръчки и side = 0 — без цени). */
    fun levels(s: Signal, side: Int = s.direction): Levels {
        if (s.status == "open" && s.fillPrice != null) {
            val d = s.dir ?: s.direction
            return Levels(d, s.fillPrice, s.stop0 ?: s.stop, s.tp1, s.tp2, open = true, stopNow = s.stop)
        }
        val o = s.orders.firstOrNull { it.entry != null && (side == 0 || it.dir == side) && (side != 0 || s.orders.size == 1) }
            ?: return Levels(side, null, null, null, null)
        return Levels(o.dir, o.entry, o.stop, o.tp1, o.tp2)
    }

    private fun hm(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)

    /** Цената, при която стратегията мести стопа на входа (стоп „be“): +R от риска, ATR при сигнала или част от пътя до Цел 1. */
    fun beTrigger(m: Manage, lv: Levels): Double? {
        val e = lv.entry ?: return null
        if (lv.dir == 0) return null
        val risk = lv.stop?.let { abs(e - it) }?.takeIf { it > 0 }
        return when {
            m.beR != null -> risk?.let { e + lv.dir * m.beR * it }
            m.beAtr != null -> e + lv.dir * m.beAtr
            m.beMid != null -> lv.tp1?.let { e + lv.dir * m.beMid * abs(it - e) }
            else -> null
        }
    }

    /** „22:00“ — до кога стратегията държи дневната сделка (по София), ако има такъв час. */
    fun closeLabel(m: Manage?): String? = m?.closeAt?.let(::hm)

    private fun signed(r: Double) = (if (r < 0) "−" else "+") + Speech.r(abs(r))

    private fun share(w: Double?) = when {
        w == null -> "част"
        abs(w - 0.5) < 1e-6 -> "половината"
        else -> "${(w * 100).roundToInt()}%"
    }

    private fun tfSeconds(tf: String) = when (tf) { "M15" -> 900L; "M30" -> 1800L; "H1" -> 3600L; "H4" -> 14_400L; "D1" -> 86_400L; else -> 3600L }

    /** „~14 ч“, „~5 дни“, „20 търговски дни“ — колко време са n свещи. */
    private fun barsSpan(n: Int, tf: String) = if (tf == "D1") "$n търговски ${if (n == 1) "ден" else "дни"}" else "~" + Guide.span(n * tfSeconds(tf))

    /**
     * Планът ред по ред. lv — нивата (виж levels); be1 — колко R на сделка би дал „стоп на входа при +1R“ в теста (само при фиксиран стоп;
     * от каталога). now — за срока на отворената сделка.
     */
    fun lines(s: Signal, lv: Levels, now: Long, be1: Double? = null): List<Line> {
        val m = s.manage ?: return emptyList()
        val d = lv.dir
        val pair = s.pair
        fun p(v: Double?) = Speech.price(v, pair)
        val risk = if (lv.entry != null && lv.stop != null) abs(lv.entry - lv.stop).takeIf { it > 0 } else null
        fun at(r: Double): Double? = if (lv.entry != null && risk != null && d != 0) lv.entry + d * r * risk else null
        fun rr(r: Double) = signed(r) + "R"
        val bar = m.bar.ifBlank { s.tfLabel }
        val above = if (d > 0) "над" else "под"
        val out = ArrayList<Line>()
        val stopAt = lv.stop?.let { "Стоп ${p(it)}" } ?: "Стопът"
        val entryAt = lv.entry?.let { " (${p(it)})" } ?: ""
        when (m.stop) {
            "fixed" -> out += Line("🛡", "$stopAt — фиксиран: стратегията не го мести, не го мести и ти.")
            "tp1" -> out += Line("🛡", "$stopAt. След Цел 1 — на входа$entryAt.")
            "be" -> {
                val trigger = beTrigger(m, lv)
                val to = if (lv.entry != null && d != 0) lv.entry + d * (m.beOffset ?: 0.0) else null
                val how = when {
                    trigger == null -> m.beR?.let { "когато печалбата стигне ${rr(it)}" } ?: "когато цената тръгне в твоя полза"
                    m.beClose -> "когато свещ затвори $above ${p(trigger)}" + (m.beR?.let { " (${rr(it)})" } ?: "")
                    else -> "когато цената стигне ${p(trigger)}" + (m.beR?.let { " (${rr(it)})" } ?: "")
                }
                out += Line("🛡", "$stopAt → на входа${to?.let { " (${p(it)})" } ?: ""}, $how." + if (m.afterFirst) " Най-късно след Цел 1." else "")
            }
            "trail" -> {
                val k = m.trailR ?: 1.0
                val dist = risk?.let { Chance.pips(it * k, pair) } ?: "разстоянието на стопа"
                val even = at(k)?.let { "На входа е, когато цената стигне ${p(it)} (${rr(k)}); след това е на печалба." } ?: "На входа е при ${rr(k)}; след това е на печалба."
                out += Line("🛡", "$stopAt, после плъзгащ: в края на всяка свещ ($bar) — на $dist от най-добрата цена досега. $even")
            }
            "line" -> out += Line("🛡", "$stopAt = ${m.line(d) ?: "линията на стратегията"}. В края на всяка свещ ($bar) се мести с линията — само към печалбата.")
            else -> {
                val even = if (m.beR != null && m.beClose) at(m.beR)?.let { " Когато свещ затвори $above ${p(it)} (${rr(m.beR)}), стопът отива на входа." }
                    ?: " Когато свещ затвори на ${rr(m.beR)}, стопът отива на входа." else ""
                out += Line("🛡", "$stopAt.$even ${m.rule ?: "Стратегията го мести по правило."}".trim())
            }
        }
        // Отворената сделка: къде е стопът сега, ако стратегията вече го е преместила.
        if (lv.open && lv.stopNow != null && lv.stop != null && lv.entry != null && abs(lv.stopNow - lv.stop) > 1e-9) {
            val eps = (Instruments.get(pair)?.pip ?: 1e-4) * 0.5
            val locked = risk?.let { (lv.stopNow - lv.entry) * d / it }
            val where = when {
                abs(lv.stopNow - lv.entry) <= eps -> "на входа — сделката вече не може да е на загуба"
                locked != null && locked > 0 -> "заключва ${rr(locked)}"
                locked != null -> "при стопа загубата е ${rr(locked)} вместо −1R"
                else -> "преместен"
            }
            out += Line("🛡", "Сега стопът е ${p(lv.stopNow)} ($where).")
        }
        // Целите.
        val parts = m.parts
        val rs = m.targetsR
        val exits = when {
            d != 0 -> m.exits(d)
            m.exitsBuy == m.exitsSell -> m.exitsBuy
            else -> m.exitsBuy.zip(m.exitsSell) { b, x -> "при покупка $b, при продажба $x" }
        }
        when {
            m.tpRule != null -> {
                val now2 = if (lv.open) s.parts.lastOrNull { it.px == null }?.tp else lv.tp2
                out += Line("🎯", m.tpRule + (now2?.let { " Сега тя е ~${p(it)}." } ?: ""))
            }
            parts.size >= 2 && lv.tp1 != null && lv.tp2 != null -> {
                out += Line("🎯", "Цел 1 ${p(lv.tp1)}" + (rs[0]?.let { " (${rr(it)})" } ?: "") + " — затвори ${share(parts[0].getOrNull(0))}" +
                    (if (m.afterFirst) " и премести стопа на входа." else "."))
                out += Line("🎯", "Цел 2 ${p(lv.tp2)}" + (rs.getOrNull(1)?.let { " (${rr(it)})" } ?: "") +
                    " — останалото. Целите са фиксирани: при брокера сложи Цел 2, а при Цел 1 ще ти кажа.")
            }
            parts.size >= 2 && lv.entry == null && rs.all { it != null } ->
                out += Line("🎯", "Цел 1 при ${rr(rs[0]!!)} — затвори ${share(parts[0].getOrNull(0))}" + (if (m.afterFirst) " и премести стопа на входа" else "") +
                    "; Цел 2 при ${rr(rs[1]!!)} — останалото. Фиксирани.")
            lv.tp1 != null -> out += Line("🎯", "Цел ${p(lv.tp1)}" + (rs.firstOrNull()?.let { " (${rr(it)})" } ?: "") + " — фиксирана: сложи я при брокера и не я мести.")
            rs.firstOrNull() != null -> out += Line("🎯", "Цел при ${rr(rs[0]!!)} — фиксирана: сложи я при брокера и не я мести.")
            else -> {
                val how = when {
                    exits.isNotEmpty() -> "изходът е по правилото долу"
                    m.stop == "trail" || m.stop == "line" -> "изходът е от плъзгащия стоп"
                    m.closeAt != null || m.deadline != null || (m.maxBars ?: Int.MAX_VALUE) <= MAX_BARS_SHOWN -> "изходът е по време"
                    else -> "изходът е от стопа"
                }
                out += Line("🎯", "Без фиксирана цел — не слагай цел при брокера: $how.")
            }
        }
        if (exits.isNotEmpty()) out += Line("🚪", "Изход, когато ${exits.joinToString("; или когато ")} — гледа се при затваряне на свещ ($bar). Ще ти кажа.")
        if (m.reverse) out += Line("🔁", "Обратен сигнал затваря сделката (и отваря обратната) — ще ти кажа.")
        // Часът и срокът.
        val close = closeLabel(m)
        when {
            close != null -> out += Line("⏰", "Ако още е отворена — затвори до $close (по София).")
            m.deadline != null -> out += Line("⏳", "Най-късно до ${MarketTime.label(m.deadline, now)} (${m.maxBars} свещи от входа) — тогава затвори.")
            !lv.open && m.maxBars != null && m.maxBars <= MAX_BARS_SHOWN -> out += Line("⏳", "Най-късно ${m.maxBars} свещи след входа (${barsSpan(m.maxBars, s.tf)}) — тогава затвори.")
        }
        // Сравнение от теста: „стоп на входа при +1R“ — само при фиксиран стоп.
        if (m.fixedStop && be1 != null) {
            val lvl = at(1.0)?.let { " (${p(it)})" } ?: ""
            out += Line("💡", when {
                be1 < -BE_SAME -> "Стоп на входа при +1R$lvl? В теста — по-лошо: ${rr(be1)} на сделка. Стратегията печели, като държи стопа на място."
                be1 > BE_SAME -> "Стоп на входа при +1R$lvl в теста дава ${rr(be1)} на сделка — по желание. Не е част от проверената стратегия и е по същата история."
                else -> "Стоп на входа при +1R$lvl не променя резултата в теста — по желание, ако така ти е по-спокойно."
            })
        }
        return out
    }

    /** Под толкова пипса (или под толкова от риска на стратегията — по-голямото) входовете се броят за еднакви. */
    const val SAME_PIPS = 1.0
    const val SAME_RISK = 0.03

    /**
     * Версия 11 — моят вход се различава от входа на стратегията (lv — нивата ѝ, виж levels): нивата от плана са спрямо нейния вход, а тук —
     * спрямо моя. С колко е по-добър или по-лош, колко е до стопа от моя вход, къде е +1R за мен и какво е за мен „стопът на входа“ на
     * стратегията. myRisk — първоначалният ми риск в цена (MyTrade.risk; null — от моя вход до първоначалния стоп на стратегията).
     * Празно — входовете са почти еднакви или нивата на стратегията не са известни.
     */
    fun mine(s: Signal, lv: Levels, entry: Double, myRisk: Double? = null): List<Line> {
        val m = s.manage
        val e = lv.entry ?: return emptyList()
        val d = lv.dir
        if (d == 0) return emptyList()
        val pair = s.pair
        val pip = Instruments.get(pair)?.pip ?: 1e-4
        val modelRisk = lv.stop?.let { abs(e - it) }?.takeIf { it > 0 }
        val gap = (e - entry) * d
        if (abs(gap) < maxOf(SAME_PIPS * pip, (modelRisk ?: 0.0) * SAME_RISK)) return emptyList()
        fun p(v: Double?) = Speech.price(v, pair)
        fun pips(v: Double) = Chance.pips(abs(v), pair)
        val risk = (myRisk ?: lv.stop?.let { (entry - it) * d })?.takeIf { it > 0 }
        /** Колко R е цената x за мен (от моя вход и моя риск). */
        fun myR(x: Double): String? = risk?.let { signed((x - entry) * d / it) + "R" }
        val out = ArrayList<Line>()
        out += Line("📍", "Твоят вход ${p(entry)} е с ${pips(gap)} ${if (gap > 0) "по-добър" else "по-лош"} от входа на стратегията (${p(e)}) — " +
            "нивата ѝ горе са от нейния вход. От твоя:")
        if (lv.stop != null) {
            val mineTo = (entry - lv.stop) * d
            // Когато стратегията мести стопа, горе може вече да пише „Сега стопът е …“ — тук е първоначалният (от него е 1R).
            val stopWord = if (m != null && m.stop != "fixed") "Началният стоп" else "Стопът"
            out += Line("📍", if (mineTo > 0) "$stopWord ${p(lv.stop)} е на ${pips(mineTo)} от твоя вход" + (modelRisk?.let { " (от нейния — ${pips(it)})" } ?: "") + "."
                else "$stopWord ${p(lv.stop)} вече е от другата страна на твоя вход — при него излизаш на ${pips(mineTo)} печалба.")
        }
        if (risk != null) {
            val one = entry + d * risk
            out += Line("📍", "+1R за теб е при ${p(one)}" + (modelRisk?.let { " (за стратегията — при ${p(e + d * it)})" } ?: "") + ".")
        }
        val trigger = m?.let { beTrigger(it, lv) }
        if (m != null && trigger != null && m.stop == "be") myR(trigger)?.let { out += Line("📍", "Стратегията мести стопа, когато цената стигне ${p(trigger)} — при теб това е $it.") }
        // Стопът „на входа“ на стратегията е на нейния вход — при мен е печалба или загуба.
        if (m != null && (m.stop in setOf("be", "tp1", "trail") || m.afterFirst)) {
            val at = e + d * (if (m.stop == "be") m.beOffset ?: 0.0 else 0.0)
            val r = myR(at)?.let { " ($it)" } ?: ""
            out += Line("📍", if (gap > 0) "Когато стратегията премести стопа на своя вход (${p(at)}), при теб той заключва ${pips((at - entry) * d)}$r."
                else "Когато стратегията премести стопа на своя вход (${p(at)}), при теб това още е загуба от ${pips((at - entry) * d)}$r. " +
                    "Ако искаш без загуба — твоят вход е ${p(entry)}, но това вече не е точно стратегията.")
        }
        return out
    }

    /** Едно изречение за известието: „🧭 Стоп фиксиран · без цел — изход по правило · затваря до 22:00“. */
    fun short(s: Signal, dir: Int = s.direction): String? {
        val m = s.manage ?: return null
        val stop = when (m.stop) {
            "fixed" -> "стоп фиксиран"
            "tp1" -> "стоп на входа след Цел 1"
            "be" -> "стоп на входа при печалба"
            "trail" -> "плъзгащ стоп"
            "line" -> "стопът следва линия"
            else -> "стопът се мести по правило"
        }
        val rs = m.targetsR
        val fixedLevel = (if (s.status == "open") s.tp1 else s.orders.firstOrNull { it.entry != null }?.tp1) != null
        val target = when {
            m.tpRule != null -> "целите се местят"
            rs.size >= 2 && rs.all { it != null } -> "цели ${rs.joinToString(" и ") { Speech.r(it) + "R" }}"
            rs.firstOrNull() != null -> "цел ${Speech.r(rs[0])}R"
            fixedLevel -> "фиксирана цел"
            m.exits(if (dir == 0) 1 else dir).isNotEmpty() -> "без цел — изход по правило"
            else -> "без цел"
        }
        return "🧭 ${stop.replaceFirstChar { it.uppercase() }} · $target" + (closeLabel(m)?.let { " · затваря до $it" } ?: "")
    }
}
