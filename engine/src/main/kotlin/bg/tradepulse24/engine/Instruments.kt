package bg.tradepulse24.engine

/** Осемте инструмента от TradePulse24. Златото следва новините за USD. */
data class Instrument(
    val key: String,
    val name: String,
    val digits: Int,
    val currencies: List<String>,
) {
    val tiingoTicker: String get() = key.lowercase()
    val twelveSymbol: String get() = name
}

object Instruments {
    val ALL: List<Instrument> = listOf(
        Instrument("EURUSD", "EUR/USD", 5, listOf("EUR", "USD")),
        Instrument("GBPUSD", "GBP/USD", 5, listOf("GBP", "USD")),
        Instrument("USDJPY", "USD/JPY", 3, listOf("USD", "JPY")),
        Instrument("AUDUSD", "AUD/USD", 5, listOf("AUD", "USD")),
        Instrument("USDCHF", "USD/CHF", 5, listOf("USD", "CHF")),
        Instrument("USDCAD", "USD/CAD", 5, listOf("USD", "CAD")),
        Instrument("NZDUSD", "NZD/USD", 5, listOf("NZD", "USD")),
        Instrument("XAUUSD", "XAU/USD", 2, listOf("USD")),
    )
    private val byKey = ALL.associateBy { it.key }
    fun get(key: String): Instrument? = byKey[key]
    val KEYS: List<String> = ALL.map { it.key }
    val CURRENCIES = listOf("USD", "EUR", "GBP", "JPY", "AUD", "CAD", "CHF", "NZD")
}
