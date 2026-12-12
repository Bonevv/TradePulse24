package bg.tradepulse24.engine

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * „Колко може да спечели“: колко губиш при стопа и печелиш при целта (с лота от сметката), колко често печели стратегията,
 * средно колко са печелившите и губещите и колко е средно на сделка след поправката за късмета (Odds).
 * Статистика от теста — за много сделки, не обещание за тази.
 */
object Payoff {
    /** Делът на печелившите и средната печеливша и губеща сделка в R (губещата — положително число). */
    data class Stats(val win: Double, val avgWin: Double, val avgLoss: Double)

    /**
     * От % печеливши w, средното R a и фактора на печалбата pf: средната загуба на сделка (върху всички) е L = a / (pf − 1),
     * печалбата — pf·L; средно печеливша = pf·L / w, губеща = L / (1 − w). null — липсват данни или pf е почти 1 (не се разделя надеждно).
     */
    fun stats(e: PairEval?): Stats? {
        val w = (e?.winRate ?: return null) / 100
        val a = e.avgR ?: return null
        val pf = e.profitFactor ?: return null
        if (w <= 0.0 || w >= 1.0 || abs(pf - 1) < 0.02) return null
        val loss = a / (pf - 1)
        if (loss <= 0) return null
        return Stats(w, pf * loss / w, loss / (1 - w))
    }

    /** Редът при сигнала (text), обяснението (detail) и тон: 1 — средно на плюс, −1 — на минус, 0 — без оценка. */
    data class Line(val text: String, val detail: String, val tone: Int)

    /** „+80 $“, „−4,5 $“: от 10 нагоре — цели, под 10 — до един знак. */
    fun cash(v: Double, cur: String): String {
        val a = abs(v)
        val shown = if (a >= 10) Math.round(a).toDouble() else Math.round(a * 10) / 10.0
        return (if (v < 0) "−" else "+") + Prop.money(shown, cur)
    }

    private fun signedR(v: Double) = (if (v < 0) "−" else "+") + Speech.r(abs(v)) + "R"

    /**
     * Поръчката (посока, вход, стоп, цели), half — частта до цел 1 при две цели; sizing — лотът от сметката (null — всичко в R);
     * eval — тестът на стратегията за инструмента; chance — вероятността след поправката за късмета. null — няма стоп.
     */
    fun line(pair: String, dir: Int, entry: Double, stop: Double?, tp1: Double?, tp2: Double?, half: Double, sizing: Sizing?, eval: PairEval?, chance: Odds.Chance?): Line? {
        val inst = Instruments.get(pair) ?: return null
        val perR = if (sizing != null && stop != null) abs(sizing.money(entry, stop, dir, inst)) else null
        return line(pair, dir, entry, stop, tp1, tp2, half, perR, sizing?.currency ?: "USD", eval, chance)
    }

    /** Същото с пари за 1R (perR, null — всичко в R) във валутата cur — за лот, въведен на ръка. */
    fun line(pair: String, dir: Int, entry: Double, stop: Double?, tp1: Double?, tp2: Double?, half: Double, perR0: Double?, cur: String, eval: PairEval?, chance: Odds.Chance?): Line? {
        val risk = stop?.let { abs(entry - it) }?.takeIf { it > 0 } ?: return null
        val perR = perR0?.takeIf { it > 0 }
        fun r(level: Double) = (level - entry) * dir / risk
        fun amount(rv: Double) = if (perR != null) cash(rv * perR, cur) else signedR(rv)
        fun withR(rv: Double) = if (perR != null) "${amount(rv)} (${if (rv < 0) "−" else ""}${Speech.r(abs(rv))}R)" else amount(rv)
        val st = stats(eval)
        val parts = ArrayList<String>()
        parts.add("При стоп " + amount(-1.0))
        val first = tp1?.takeIf { r(it) > 0 }
        val second = tp2?.takeIf { r(it) > 0 }
        parts.add(when {
            first != null && second != null -> "при двете цели " + withR(half * r(first) + (1 - half) * r(second))
            first != null || second != null -> "при цел " + withR(r(first ?: second!!))
            st != null -> "без фиксирана цел, печелившите средно " + amount(st.avgWin)
            else -> "без фиксирана цел"
        })
        if (st != null) parts.add("печелят ~${(st.win * 10).roundToInt()} от 10")
        val exp = chance?.r
        // Под 0,02R на сделка парите се закръглят до нула — „около 0“ е по-честно от „+0 $“.
        val flat = exp != null && abs(exp) < FLAT
        if (exp != null) parts.add(if (flat) "средно около 0 на сделка" else "средно ${amount(exp)} на сделка")
        val detail = buildString {
            if (st != null) {
                append("В теста печелят ${(st.win * 100).roundToInt()}% от сделките. Печелившите средно ${withR(st.avgWin)}, губещите ${withR(-st.avgLoss)}")
                append(if (st.avgLoss < 0.8) " — често излизат преди стопа. " else ". ")
            }
            if (exp != null) append("„Средно на сделка“ е след поправката за късмета и разходите — важи за много сделки, не за тази. ")
            append("Една сделка може да е на загуба и при добра стратегия; рискът на сделка е малък, за да издържиш поредица от загуби.")
        }
        return Line(parts.joinToString(" · "), detail, when { exp == null || flat -> 0; exp > 0 -> 1; else -> -1 })
    }

    /**
     * Пари за 1R (от входа до стопа) при lots, във валутата на сметката. null — липсва курс за превръщане
     * или (при индекс и петрол) договорът от брокера — spec.
     */
    fun perR(pair: String, entry: Double, stop: Double, lots: Double, currency: String, spec: ContractSpec? = null, quote: (String) -> Double?): Double? {
        val inst = Instruments.get(pair)?.with(spec)?.takeIf { it.known } ?: return null
        val conv = Risk.conv(inst, currency, entry, quote) ?: return null
        return abs(entry - stop) * inst.contract * lots * conv
    }

    /**
     * На картата на моята сделка — целият резултат заедно с вече затворените части: при стопа и при целта (при две цели — частта half
     * на първата и останалото на втората; неделим лот — целият на втората); без цел — средната печеливша на стратегията за лота при входа.
     */
    fun trade(t: MyTrade, half: Double, stats: Stats?, quote: (String) -> Double?): String? {
        if (t.fills.any { it.money == null }) return null
        val done = t.fills.sumOf { it.money ?: 0.0 }
        fun at(level: Double, lots: Double) = MyTrades.pnl(t.copy(lots = lots), level, quote).money
        val out = ArrayList<String>()
        t.stop?.let { st -> at(st, t.lots)?.let { out.add("При стоп " + cash(done + it, t.currency)) } }
        val a = t.tp1
        val b = t.tp2
        val win: Pair<String, Double?>? = when {
            a != null && b != null && !t.firstDone -> "при двете цели" to MyTrades.split(t.lots, half).let { h -> if (h == null) at(b, t.lots) else at(a, h)?.let { x -> at(b, t.lots - h)?.plus(x) } }
            a != null && b != null -> "при цел 2" to at(b, t.lots)
            a != null || b != null -> "при цел" to at(a ?: b!!, t.lots)
            else -> null
        }
        if (win != null) win.second?.let { out.add("${win.first} " + cash(done + it, t.currency)) }
        else if (stats != null && t.risk != null) at(t.entry + t.dir * t.risk, t.lots0)?.let { out.add("без фиксирана цел · печелившите при стратегията средно " + cash(stats.avgWin * it, t.currency)) }
        return out.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** Средно на сделка под това (в R) — „около 0“. */
    const val FLAT = 0.02

    /** Частта до цел 1 при две цели — от частите на стратегията, иначе половината. */
    fun half(s: Signal): Double = s.parts.takeIf { it.size > 1 }?.let { p -> p[0].w / p.sumOf { it.w } } ?: 0.5
}
