package bg.tradepulse24.engine

import kotlin.math.abs
import kotlin.math.floor

/** Колко да взема: лот според сметката, риска в % и разстоянието до стопа. */
data class Sizing(
    val lots: Double,
    val units: Double,
    val riskMoney: Double,
    /** Рискът при закръгления лот (може да е по-малък; при минималния лот — и по-голям). */
    val actualRisk: Double,
    val stopPips: Double,
    /** Стойност на 1 пипс при 1 лот във валутата на сметката. */
    val pipValue: Double,
    val currency: String,
    val tooSmall: Boolean,
) {
    /** Печалба/загуба при цена target (със същия лот), във валутата на сметката. */
    fun money(entry: Double, target: Double, dir: Int, inst: Instrument): Double = (target - entry) * dir / inst.pip * pipValue * lots
}

data class Target(val r: Double, val price: Double, val label: String)

object Risk {
    val CURRENCIES = listOf("USD", "EUR")

    /** Курс за превръщане на 1 единица от валутата cur във валутата на сметката. null, ако липсва цена. */
    fun rate(cur: String, account: String, price: (String) -> Double?): Double? {
        if (cur == account) return 1.0
        fun toUsd(c: String): Double? = when (c) {
            "USD" -> 1.0
            "EUR", "GBP", "AUD", "NZD" -> price(c + "USD")
            "JPY", "CHF", "CAD" -> price("USD$c")?.let { 1 / it }
            else -> null
        }
        val usd = toUsd(cur) ?: return null
        val accountInUsd = toUsd(account) ?: return null
        return usd / accountInUsd
    }

    /**
     * Лот при сметка balance, риск riskPct %, вход entry и стоп stop. Минималната стъпка е 0,01 лота.
     * Без спред и комисиона — реалният риск е малко по-голям.
     */
    fun size(pair: String, entry: Double, stop: Double, balance: Double, riskPct: Double, account: String, price: (String) -> Double?): Sizing? {
        val inst = Instruments.get(pair) ?: return null
        val distance = abs(entry - stop)
        if (balance <= 0 || riskPct <= 0 || distance <= 0) return null
        val conv = rate(inst.quote, account, { p -> if (p == pair) entry else price(p) }) ?: return null
        val pipValue = inst.pip * inst.contract * conv
        val stopPips = distance / inst.pip
        val riskMoney = balance * riskPct / 100
        val raw = riskMoney / (stopPips * pipValue)
        val lots = floor(raw * 100 + 1e-9) / 100
        val tooSmall = lots < 0.01
        val used = if (tooSmall) 0.01 else lots
        return Sizing(used, used * inst.contract, riskMoney, stopPips * pipValue * used, stopPips, pipValue, account, tooSmall)
    }

    /** Примерни цели в R (1R = разстоянието до стопа) + целите на самата стратегия. */
    fun targets(entry: Double, stop: Double, dir: Int, own: List<Pair<String, Double?>> = emptyList()): List<Target> {
        val risk = abs(entry - stop)
        if (risk <= 0 || dir == 0) return emptyList()
        val fixed = listOf(1.0, 1.5, 2.0, 3.0).map { r -> Target(r, entry + dir * r * risk, "${Speech.r(r)}R") }
        val strategy = own.mapNotNull { (label, tp) -> tp?.let { Target((it - entry) * dir / risk, it, label) } }
        return (strategy + fixed).sortedBy { it.r }
    }
}
