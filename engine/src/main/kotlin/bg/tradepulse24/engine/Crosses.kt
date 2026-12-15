package bg.tradepulse24.engine

/**
 * Кръстосаните двойки със сигнали (EUR/JPY, GBP/JPY…). Цените им не се теглят: смятат се от двете основни на същото време,
 * както в честния тест (FX.synthBars в fx-core.js): EUR/JPY = EUR/USD × USD/JPY, EUR/GBP = EUR/USD ÷ GBP/USD.
 * Откриването и затварянето са точни. Върхът и дъното — не (двете основни рядко стигат върха си в един и същи миг): тук са
 * средата между най-широката възможна свещ и най-тясната (само откриване и затваряне). Тестът ги проверява и с двете крайности.
 * Затова нивата може да се различават с няколко пипса от графиката при брокера.
 */
object Crosses {
    /** [основна двойка, +1 умножава / −1 дели] — същото като legs във FX.PAIRS (проверява се в тестовете). */
    val LEGS: Map<String, List<Pair<String, Int>>> = linkedMapOf(
        "EURJPY" to listOf("EURUSD" to 1, "USDJPY" to 1),
        "GBPJPY" to listOf("GBPUSD" to 1, "USDJPY" to 1),
        "AUDJPY" to listOf("AUDUSD" to 1, "USDJPY" to 1),
        "EURGBP" to listOf("EURUSD" to 1, "GBPUSD" to -1),
        "EURAUD" to listOf("EURUSD" to 1, "AUDUSD" to -1),
        "EURCHF" to listOf("EURUSD" to 1, "USDCHF" to 1),
    )

    /** Откъде е цената сега на кръстосаната (Quote.source). */
    const val SOURCE = "сметната от основните"

    fun isCross(pair: String): Boolean = pair in LEGS

    /** Инструментите, чиито цени трябват: за кръстосаната — двете ѝ основни, за другите — те самите. */
    fun sources(pairs: Collection<String>): Set<String> =
        pairs.flatMapTo(LinkedHashSet()) { p -> LEGS[p]?.map { it.first } ?: listOf(p) }

    /** „EUR/USD × USD/JPY“, „EUR/USD ÷ GBP/USD“ — за подсказките. */
    fun recipe(pair: String): String? = LEGS[pair]?.let { (a, b) ->
        (Instruments.get(a.first)?.name ?: a.first) + (if (b.second > 0) " × " else " ÷ ") + (Instruments.get(b.first)?.name ?: b.first)
    }

    private fun leg(x: Double, e: Int) = if (e > 0) x else 1 / x

    /** Средната свещ от свещите на двете основни (само общите времена) — като FX.synthBars(pair, …, "mid"). */
    fun bars(pair: String, a: List<Bar>, b: List<Bar>): List<Bar> {
        val legs = LEGS[pair] ?: return emptyList()
        val ea = legs[0].second
        val eb = legs[1].second
        val d = Instruments.get(pair)?.digits ?: 5
        fun f(x: Double, y: Double) = leg(x, ea) * leg(y, eb)
        val out = ArrayList<Bar>(minOf(a.size, b.size))
        var j = 0
        for (x in a) {
            val t = x.time
            while (j < b.size && b[j].time < t) j++
            if (j >= b.size) break
            val y = b[j]
            if (y.time != t) continue
            val o = Bars.round(f(x[1], y[1]), d)
            val c = Bars.round(f(x[4], y[4]), d)
            // Най-високото възможно: при умножение — върхът; при деление — дъното на делителя.
            val hi = f(if (ea > 0) x[2] else x[3], if (eb > 0) y[2] else y[3])
            val lo = f(if (ea > 0) x[3] else x[2], if (eb > 0) y[3] else y[2])
            val top = maxOf(o, c)
            val bottom = minOf(o, c)
            out.add(bar(t, o, maxOf(Bars.round((hi + top) / 2, d), top), minOf(Bars.round((lo + bottom) / 2, d), bottom), c))
        }
        return out
    }

    /** Цената сега от цените на основните; времето е по-старото от двете (null — липсва някоя). */
    fun quote(pair: String, quotes: Map<String, Quote>): Quote? {
        val legs = LEGS[pair] ?: return null
        val qa = quotes[legs[0].first] ?: return null
        val qb = quotes[legs[1].first] ?: return null
        if (qa.price <= 0 || qb.price <= 0) return null
        val price = Bars.round(leg(qa.price, legs[0].second) * leg(qb.price, legs[1].second), Instruments.get(pair)?.digits ?: 5)
        return Quote(price, minOf(qa.time, qb.time), SOURCE)
    }

    /**
     * Цените сега с кръстосаните, сметнати от основните. Истинската цена на кръстосаната (тегли се, докато имаш своя сделка с нея)
     * остава, ако е поне толкова нова.
     */
    fun withQuotes(quotes: Map<String, Quote>): Map<String, Quote> {
        val out = quotes.toMutableMap()
        for (pair in LEGS.keys) {
            val q = quote(pair, quotes) ?: continue
            val own = quotes[pair]
            if (own == null || own.source == SOURCE || own.time < q.time) out[pair] = q
        }
        return out
    }
}
