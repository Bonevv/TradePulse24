package bg.tradepulse24.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Order(
    val dir: Int = 1,
    val type: String = "stop",
    val entry: Double? = null,
    val stop: Double? = null,
    val tp1: Double? = null,
    val tp2: Double? = null,
    val cancel: Double? = null,
    @SerialName("activate_after") val activateAfter: Long? = null,
)

/** Част от позицията на стратегията: тежест, цел, цена на затваряне (null — още е отворена) и кога е затворена. */
@Serializable
data class Part(val w: Double = 1.0, val tp: Double? = null, val px: Double? = null, val at: Long? = null)

/**
 * Версия 10 — как стратегията управлява сделката (от двигателя, по същите правила като теста; нищо ново не се добавя).
 * stop: fixed — не се мести; tp1 — на входа след Цел 1; be — на входа, когато цената стигне ниво (beR × риска, beAtr в цена или beMid от пътя до Цел 1;
 * beClose — при затваряне на свещ); trail — плъзгащ на trailR × риска от най-добрата цена; line — следва линия (lineBuy/lineSell); rule — мести се по правило (rule).
 * parts — [тежест, цел в R или null]; tpRule — целите се местят; exitsBuy/exitsSell — изход при затваряне на свещ (за покупка/продажба);
 * closeAt — затваря до този час (минути след полунощ по София); maxBars — най-много толкова свещи; deadline — най-късният изход на отворената сделка;
 * reverse — обратният сигнал затваря сделката и отваря обратната; bar — графиката („1 час“).
 */
@Serializable
data class Manage(
    val stop: String = "fixed",
    @SerialName("after_first") val afterFirst: Boolean = false,
    @SerialName("be_r") val beR: Double? = null,
    @SerialName("be_atr") val beAtr: Double? = null,
    @SerialName("be_mid") val beMid: Double? = null,
    @SerialName("be_offset") val beOffset: Double? = null,
    @SerialName("be_close") val beClose: Boolean = false,
    @SerialName("trail_r") val trailR: Double? = null,
    @SerialName("line_buy") val lineBuy: String? = null,
    @SerialName("line_sell") val lineSell: String? = null,
    val rule: String? = null,
    val parts: List<List<Double?>> = emptyList(),
    @SerialName("tp_rule") val tpRule: String? = null,
    @SerialName("exits_buy") val exitsBuy: List<String> = emptyList(),
    @SerialName("exits_sell") val exitsSell: List<String> = emptyList(),
    @SerialName("close_at") val closeAt: Int? = null,
    @SerialName("max_bars") val maxBars: Int? = null,
    val deadline: Long? = null,
    val reverse: Boolean = false,
    val bar: String = "",
) {
    /** Стопът не се мести никога (без стоп на входа, плъзгане, линия или правило). */
    val fixedStop: Boolean get() = stop == "fixed"
    /** Целите в R по частите (null — без фиксирана цел за тази част). */
    val targetsR: List<Double?> get() = parts.map { it.getOrNull(1) }
    fun exits(dir: Int): List<String> = if (dir < 0) exitsSell else exitsBuy
    fun line(dir: Int): String? = if (dir < 0) lineSell else lineBuy
}

@Serializable
data class Signal(
    val id: String,
    val strategy: String,
    @SerialName("strategy_name") val strategyName: String = "",
    val pair: String,
    @SerialName("pair_name") val pairName: String = "",
    val tf: String,
    @SerialName("tf_label") val tfLabel: String = "",
    val style: String = "day",
    val status: String,
    val reason: String? = null,
    @SerialName("signal_time") val signalTime: Long,
    @SerialName("valid_until") val validUntil: Long? = null,
    @SerialName("exit_time") val exitTime: Long? = null,
    val orders: List<Order> = emptyList(),
    val why: String = "",
    val dir: Int? = null,
    @SerialName("fill_price") val fillPrice: Double? = null,
    @SerialName("fill_time") val fillTime: Long? = null,
    val stop: Double? = null,
    val stop0: Double? = null,
    val tp1: Double? = null,
    val tp2: Double? = null,
    @SerialName("order_type") val orderType: String? = null,
    val parts: List<Part> = emptyList(),
    val r: Double? = null,
    val short: String = "",
    @SerialName("exit_rules") val exitRules: List<String> = emptyList(),
    val manage: Manage? = null,
) {
    val current: Boolean get() = status == "pending" || status == "open"
    /** Посоката на сделката или на първата поръчка. При две противоположни поръчки — 0. */
    val direction: Int get() = dir ?: orders.map { it.dir }.distinct().singleOrNull() ?: 0
    val key: String get() = "$strategy|$pair"
}

@Serializable
data class MarketStatus(val open: Boolean = true, @SerialName("gold_break") val goldBreak: Boolean = false, val label: String = "")

/**
 * Колко дълго стратегията държи сделката на инструмента — по всички приключили сделки върху свещите в телефона:
 * n — колко са, median и p75 — в секунди (половината / три четвърти от сделките са по-кратки), weekend — делът, останал през уикенда.
 */
@Serializable
data class Hold(val key: String, val n: Int = 0, val median: Long = 0, val p75: Long = 0, val weekend: Double = 0.0)

@Serializable
data class SignalRun(val now: Long, val market: MarketStatus = MarketStatus(), val signals: List<Signal> = emptyList(), val errors: List<String> = emptyList(),
                     val holds: List<Hold> = emptyList()) {
    fun hold(key: String): Hold? = holds.firstOrNull { it.key == key }
}

/** Какво се е променило между две изчисления — за известия и гласови съобщения. */
sealed class SignalEvent(val signal: Signal) {
    class New(signal: Signal) : SignalEvent(signal)
    class Filled(signal: Signal) : SignalEvent(signal)
    class Closed(signal: Signal) : SignalEvent(signal)
    class Cancelled(signal: Signal) : SignalEvent(signal)
    class StopMoved(signal: Signal, val from: Double, val to: Double) : SignalEvent(signal)
}

object SignalDiff {
    /**
     * Новите сигнали се обявяват само ако са от последните 3 часа, а входове, изходи и отмени — ако са станали в последните 2 часа.
     * Така след пауза (телефон без мрежа, първо пускане) не се изреждат стари сделки.
     */
    fun events(previous: List<Signal>, current: List<Signal>, now: Long, freshSeconds: Long = 3 * 3600, recentSeconds: Long = 2 * 3600): List<SignalEvent> {
        val before = previous.associateBy { it.id }
        fun recent(t: Long?) = t != null && now - t <= recentSeconds
        val out = ArrayList<SignalEvent>()
        for (s in current) {
            val old = before[s.id]
            if (old == null) {
                if (s.status == "pending" && now - s.signalTime <= freshSeconds) out.add(SignalEvent.New(s))
                else if (s.status == "open" && recent(s.fillTime)) out.add(SignalEvent.Filled(s))
                continue
            }
            if (old.status == s.status) {
                val a = old.stop; val b = s.stop
                if (s.status == "open" && a != null && b != null && kotlin.math.abs(a - b) > 1e-9) out.add(SignalEvent.StopMoved(s, a, b))
                continue
            }
            when (s.status) {
                "open" -> if (recent(s.fillTime)) out.add(SignalEvent.Filled(s))
                "closed" -> if (old.status == "open" && recent(s.exitTime)) out.add(SignalEvent.Closed(s))
                "cancelled" -> if (old.status == "pending" && recent(s.exitTime ?: now)) out.add(SignalEvent.Cancelled(s))
            }
        }
        return out
    }
}
