package bg.tradepulse24.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Една сделка на стратегията върху графиката: вход, изход и резултат в R. */
@Serializable
data class ChartTrade(
    val id: String,
    val status: String,
    val dir: Int? = null,
    @SerialName("signal_time") val signalTime: Long,
    @SerialName("fill_time") val fillTime: Long? = null,
    @SerialName("fill_price") val fillPrice: Double? = null,
    @SerialName("exit_time") val exitTime: Long? = null,
    @SerialName("exit_price") val exitPrice: Double? = null,
    val stop0: Double? = null,
    val stop: Double? = null,
    val tp1: Double? = null,
    val tp2: Double? = null,
    val r: Double? = null,
    val reason: String? = null,
    val orders: List<Order> = emptyList(),
)

/** Линия на индикатор от правилата на стратегията (EMA, Bollinger, Supertrend…), по една стойност за всяка свещ. bars — хистограма (MACD). */
@Serializable
data class ChartLine(val label: String, val values: List<Double?>, val bars: Boolean = false)

/** Поле с осцилатор под свещите (RSI, MACD, ADX…): линиите му и нивата от правилата (напр. 30 и 70 за RSI). */
@Serializable
data class ChartPanel(val label: String, val lines: List<ChartLine>, val levels: List<Double> = emptyList())

@Serializable
data class ChartData(
    val pair: String = "",
    val tf: String = "",
    val strategy: String = "",
    /** [време, open, high, low, close] */
    val bars: List<List<Double>> = emptyList(),
    val trades: List<ChartTrade> = emptyList(),
    val lines: List<ChartLine> = emptyList(),
    val panels: List<ChartPanel> = emptyList(),
    /** Стратегия, написана с код: линиите ѝ не могат да се изведат автоматично. */
    val coded: Boolean = false,
    /** Индикатори от правилата, които не могат да се нарисуват (посока на Параболата, свещи на Хейкин Аши…). */
    val hidden: List<String> = emptyList(),
    val quote: Double? = null,
    val digits: Int? = null,
    val error: String? = null,
) {
    fun time(i: Int): Long = bars[i][0].toLong()

    /** Индексът на свещта, в която попада моментът t (последната с начало ≤ t), или -1. */
    fun index(t: Long): Int {
        var lo = 0; var hi = bars.size - 1; var ans = -1
        while (lo <= hi) { val mid = (lo + hi) ushr 1; if (time(mid) <= t) { ans = mid; lo = mid + 1 } else hi = mid - 1 }
        return ans
    }

    /** Приключилите сделки в прозореца: брой, печеливши и сбор в R. */
    fun summary(): Triple<Int, Int, Double> {
        val closed = trades.filter { it.status == "closed" && it.r != null }
        return Triple(closed.size, closed.count { (it.r ?: 0.0) > 0 }, closed.sumOf { it.r ?: 0.0 })
    }
}
