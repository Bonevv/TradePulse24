package bg.tradepulse24.engine

import kotlinx.serialization.Serializable

/** Разходите при моя брокер за инструмент: спред в пипсове и комисиона в долари на 1 лот (отваряне + затваряне). 0 — не е въведено. */
@Serializable
data class BrokerCost(val spread: Double = 0.0, val commission: Double = 0.0) {
    val set: Boolean get() = spread > 0 || commission > 0
}

/**
 * Разходите при моя брокер срещу тези от теста. Тестът смята спред + комисиона от модела (MODEL), а шансът (Odds) — с по-високите
 * разходи от стрес теста: двоен моделен спред, приплъзване и суап. Ако моите спред + комисиона са над двойния моделен спред,
 * разликата се маха от очаквания резултат на всяка сделка (през pip_r — колко R е един пипс в сделките на стратегията).
 * По-ниските разходи не вдигат шанса — тестът остава по-строгият.
 */
object BrokerCosts {
    /** Спред + комисиона в пипсове, с които е тестът (FX.PAIRS в fx-core.js); кръстосаните — по-високи. */
    val MODEL = mapOf("EURUSD" to 1.0, "GBPUSD" to 1.4, "USDJPY" to 1.2, "AUDUSD" to 1.2, "USDCHF" to 1.5, "USDCAD" to 1.5, "NZDUSD" to 1.6, "XAUUSD" to 3.0,
        "EURJPY" to 1.8, "GBPJPY" to 2.8, "AUDJPY" to 2.0, "EURGBP" to 1.5, "EURAUD" to 2.4, "EURCHF" to 2.0)

    /** Колко пипса допуска стрес тестът (двоен моделен спред); приплъзването е отделно и в двата случая. */
    fun allowed(pair: String): Double? = MODEL[pair]?.let { 2 * it }

    /** Комисионата в пипсове: долари на лот ÷ стойност на 1 пипс за 1 лот в долари (при USD/JPY — по цената сега). */
    fun commissionPips(pair: String, usdPerLot: Double, price: (String) -> Double?): Double? {
        if (usdPerLot <= 0) return 0.0
        val inst = Instruments.get(pair)?.takeIf { it.known } ?: return null
        val own = price(pair) ?: return null
        val conv = Risk.conv(inst, "USD", own, price) ?: return null
        val pipValue = inst.pip * inst.contract * conv
        return if (pipValue > 0) usdPerLot / pipValue else null
    }

    /** Моите разходи в пипсове (спред + комисиона); null — не са въведени или няма цена за превръщане на комисионата. */
    fun total(pair: String, cost: BrokerCost?, price: (String) -> Double?): Double? {
        if (cost == null || !cost.set) return null
        val commission = commissionPips(pair, cost.commission, price) ?: return null
        return cost.spread + commission
    }

    /** Пипсовете над това, което стрес тестът вече смята (0 — в рамките на теста). */
    fun extra(pair: String, cost: BrokerCost?, price: (String) -> Double?): Double {
        val mine = total(pair, cost, price) ?: return 0.0
        val allowed = allowed(pair) ?: return 0.0
        return maxOf(0.0, mine - allowed)
    }

    /** За реда в настройките: „твоите 4,2 пипса · тестът смята с 6,0 — шансът не се мени“. */
    fun line(pair: String, cost: BrokerCost?, price: (String) -> Double?): String? {
        val allowed = allowed(pair) ?: return null
        if (cost == null || !cost.set) return "тестът смята с ${Guide.num(allowed, 1)} пипса (двоен спред)"
        val mine = total(pair, cost, price) ?: return "няма цена, за да се превърне комисионата в пипсове"
        val extra = mine - allowed
        return "твоите ${Guide.num(mine, 1)} пипса · тестът смята с ${Guide.num(allowed, 1)}" +
            if (extra > 1e-9) " — шансът се смята с ${Guide.num(extra, 1)} пипса повече" else " — шансът не се мени"
    }
}

/**
 * Часовете, в които мога да търгувам (София): from включително, to — без него; равни = по всяко време. Сигналите на 15 минути и 1 час
 * се пропускат извън тях. Стратегиите на 4 часа и дневните (суинг) не се режат: поръчката им чака поне 12 часа.
 */
@Serializable
data class TradeHours(val from: Int = 0, val to: Int = 0) {
    val all: Boolean get() = from == to
    fun has(hour: Int): Boolean = all || (if (from < to) hour in from until to else hour >= from || hour < to)
    /** „09:00–18:00“ */
    val label: String get() = if (all) "по всяко време" else "%02d:00–%02d:00".format(from, to)

    companion object {
        /** Под този дял от сигналите в моите часове стратегията на 15 мин. / 1 час не се препоръчва. */
        const val MIN_SHARE = 0.2
        val DAY_TFS = setOf("M15", "H1")
    }
}
