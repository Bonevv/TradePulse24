package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Шансът „сега“ — честно, без да гадая посоката на цената:
 * 1) Целта преди стопа по разстоянието. Ако посоката не може да се познае (нагоре и надолу еднакво вероятни), шансът цената да
 *    стигне целта преди стопа е до стопа / (до стопа + до целта) — и не зависи от това колко бързо се движи. Мени се с цената.
 * 2) Колко мести инструмента важна новина за валутата: размахът (връх − дъно) за 30 минути от новината по свещите и календара
 *    в телефона, срещу разстоянието до стопа. Новината не казва посоката — само колко голямо може да е движението.
 * Не е предсказание. Стратегия с предимство печели по-често от числото по разстоянието („печелят ~5 от 10“ е от теста).
 */
object Chance {
    /** p — целта преди стопа сега; p0 — при входа (със стопа при входа); разстоянията са в цена. */
    data class Reach(val p: Double, val toTarget: Double, val toStop: Double, val target: String, val p0: Double? = null)

    /** null — няма стоп или цел, или цената вече е отвъд някое от тях. entry и risk — за шанса при входа. */
    fun reach(dir: Int, price: Double, stop: Double?, target: Double?, label: String = "целта", entry: Double? = null, risk: Double? = null): Reach? {
        if (stop == null || target == null || dir == 0) return null
        val ds = (price - stop) * dir
        val dt = (target - price) * dir
        if (ds <= 0 || dt <= 0) return null
        val p0 = if (entry != null && risk != null && risk > 0) ((target - entry) * dir).takeIf { it > 0 }?.let { risk / (risk + it) } else null
        return Reach(ds / (ds + dt), dt, ds, label, p0)
    }

    /** Моята сделка: следващата цел (цел 1, докато не е взета; после цел 2). Шансът при входа — докато нищо не е затворено. */
    fun reach(t: MyTrade, price: Double): Reach? {
        val (target, label) = when {
            t.tp1 != null && t.tp2 != null -> if (t.firstDone) t.tp2 to "цел 2" else t.tp1 to "цел 1"
            t.tp1 != null -> t.tp1 to "целта"
            else -> t.tp2 to "целта"
        }
        val fresh = t.fills.isEmpty() && !t.firstDone
        return reach(t.dir, price, t.stop, target, label, t.entry.takeIf { fresh }, t.risk.takeIf { fresh })
    }

    /** Отворен сигнал: стопът и целта на стратегията сега (цел 2, след като е затворила частта на цел 1). */
    fun reach(s: Signal, price: Double): Reach? {
        if (s.status != "open") return null
        val firstDone = s.parts.firstOrNull()?.px != null && s.tp2 != null
        val (target, label) = if (s.tp1 != null && s.tp2 != null) (if (firstDone) s.tp2 to "цел 2" else s.tp1 to "цел 1") else (s.tp1 ?: s.tp2) to "целта"
        val risk = if (s.fillPrice != null && s.stop0 != null) abs(s.fillPrice - s.stop0) else null
        return reach(s.direction, price, s.stop, target, label, s.fillPrice.takeIf { !firstDone }, risk.takeIf { !firstDone })
    }

    /** „~3 от 10“, „под 1 от 10“, „над 9 от 10“. */
    fun tens(p: Double): String = when {
        p < 0.05 -> "под 1 от 10"
        p > 0.95 -> "над 9 от 10"
        else -> "~${(p * 10).roundToInt()} от 10"
    }

    /** „20 п.“, „3,5 п.“ — разстояние в пипсове (при индексите — в пунктове). */
    fun pips(v: Double, pair: String): String {
        val pip = Instruments.get(pair)?.pip ?: 1e-4
        val n = v / pip
        return (if (n < 10) Speech.r(Math.round(n * 10) / 10.0) else Math.round(n).toString()) + " п."
    }

    /** „Цел 1 преди стопа: ~6 от 10 (при входа ~3 от 10) — по разстоянието: до цел 1 20 п., до стопа 30 п.“ */
    fun text(r: Reach, pair: String): String {
        val was = r.p0?.let { tens(it) }?.takeIf { it != tens(r.p) }?.let { " (при входа $it)" } ?: ""
        return "${r.target.replaceFirstChar { it.uppercase() }} преди стопа: ${tens(r.p)}$was — по разстоянието: до ${r.target} ${pips(r.toTarget, pair)}, до стопа ${pips(r.toStop, pair)}"
    }

    const val WHY = "Никой не може да познае посоката на цената. Ако нагоре и надолу са еднакво вероятни, шансът цената да стигне целта преди стопа е " +
        "до стопа ÷ (до стопа + до целта). Не зависи от това колко бързо се движи цената.\n\n" +
        "Числото се мени с цената: приближи ли се към целта — расте, към стопа — пада. Обновява се на всеки 15 минути.\n\n" +
        "Стратегия с предимство печели по-често от това число: „печелят ~5 от 10“ е от теста и брои и сделките, затворени на плюс преди целта.\n\n" +
        "Новините не променят числото: правят движението по-голямо, но не казват посоката. Затова отделно пише колко обикновено мести новината и стига ли това до стопа ти."
    const val WHY_EXAMPLE = "Покупка на злато: до целта 40 пипса, до стопа 10. Целта преди стопа: 10 ÷ (10 + 40) = 2 от 10. " +
        "Цената се качва с 20 пипса: до целта 20, до стопа 30 — вече 30 ÷ 50 = 6 от 10."

    // ——— Колко мести новината ———

    /**
     * Размахът (връх − дъно) за 30 минути от важна новина за валутата: обичаен (медианата), най-голям и без новина (медианата на всички
     * 30-минутни отрязъци за последните ~3 седмици). count — колко новини са измерени; since — най-старата от тях.
     */
    @Serializable
    data class NewsMove(val pair: String, val currency: String, val count: Int, val typical: Double = 0.0, val most: Double = 0.0, val normal: Double = 0.0, val since: Long = 0)

    /** Под толкова измерени новини числото е „неясно“. */
    const val MIN_NEWS = 5

    private fun median(l: List<Double>): Double? = if (l.isEmpty()) null else l.sorted().let { s -> if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }

    /** За един инструмент и валута; bars — свещите M15 (от най-старата). null — валутата не засяга инструмента или няма свещи. */
    fun newsMove(pair: String, currency: String, events: List<CalendarEvent>, bars: List<Bar>, now: Long): NewsMove? {
        if (!Impact.touches(pair, currency) || bars.size < 2) return null
        val byTime = bars.associateBy { it.time }
        fun span(a: Bar, b: Bar) = maxOf(a[2], b[2]) - minOf(a[3], b[3])
        fun window(start: Long): Double? {
            val a = byTime[start] ?: return null
            val b = byTime[start + 900] ?: return null
            return span(a, b)
        }
        val first = bars.first().time
        // Новините в един и същи час — едно измерване.
        val times = events.filter { it.high && !it.tentative && it.currency == currency && it.time >= first && it.time <= now - 1800 }
            .map { Math.floorDiv(it.time, 900L) * 900 }.distinct()
        val measured = times.mapNotNull { t -> window(t)?.let { t to it } }
        val recent = bars.takeLast(2000)
        val normal = median((1 until recent.size).mapNotNull { i -> if (recent[i].time - recent[i - 1].time == 900L) span(recent[i - 1], recent[i]) else null }) ?: 0.0
        if (measured.isEmpty()) return NewsMove(pair, currency, 0, normal = normal)
        val moves = measured.map { it.second }
        return NewsMove(pair, currency, moves.size, median(moves)!!, moves.max(), normal, measured.minOf { it.first })
    }

    /** За всички инструменти и валутите им. */
    fun newsMoves(events: List<CalendarEvent>, now: Long, bars: (String) -> List<Bar>): List<NewsMove> =
        Instruments.ALL.flatMap { inst -> val b = bars(inst.key); inst.currencies.mapNotNull { c -> newsMove(inst.key, c, events, b, now) } }

    fun find(moves: List<NewsMove>, pair: String, currency: String): NewsMove? = moves.firstOrNull { it.pair == pair && it.currency == currency }

    /**
     * „📏 Около важна новина за USD XAU/USD прави обикновено размах 90 п. за 30 мин (най-много 210 п.; без новина ~30 п.) — от 14 новини.
     * Посоката не се знае предварително. До стопа ти има 80 п. — обичаен размах срещу теб би го стигнал.“
     * stop — разстоянието до стопа в цена (null — без стоп). null — няма данни за инструмента.
     */
    fun moveLine(m: NewsMove?, stop: Double?, what: String = "стопа ти"): String? {
        if (m == null) return null
        val name = Instruments.get(m.pair)?.name ?: m.pair
        fun p(v: Double) = pips(v, m.pair)
        if (m.count < MIN_NEWS) return "📏 Колко мести $name важна новина за ${m.currency}: неясно — в телефона има цени само за ${m.count} такива новини (трябват поне $MIN_NEWS)."
        val base = "📏 Около важна новина за ${m.currency} $name прави обикновено размах ${p(m.typical)} за 30 мин (най-много ${p(m.most)}; без новина ~${p(m.normal)}) — " +
            "от ${m.count} новини. Посоката не се знае предварително."
        if (stop == null || stop <= 0) return base
        return base + when {
            m.typical >= stop -> " До $what има ${p(stop)} — обичаен размах срещу теб би го стигнал."
            m.most >= stop -> " До $what има ${p(stop)} — обичаен размах не го стига, най-големият би го стигнал."
            else -> " До $what има ${p(stop)} — повече от най-големия размах досега."
        }
    }

    /** Разстоянието до най-близкия стоп на сделките при цена price; null — някоя е без стоп или няма цена. */
    fun stopDistance(trades: List<MyTrade>, price: Double?): Double? {
        if (price == null || trades.isEmpty() || trades.any { it.stop == null }) return null
        return trades.minOf { (price - it.stop!!) * it.dir }.takeIf { it > 0 }
    }
}
