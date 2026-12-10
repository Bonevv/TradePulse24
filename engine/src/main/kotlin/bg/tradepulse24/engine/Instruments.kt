package bg.tradepulse24.engine

/**
 * Инструмент: валутна двойка или метал. core — един от осемте на TradePulse24 със стратегии и сигнали;
 * останалите (кръстосаните двойки и среброто) са за сделки, които отваряш сам, и за „🧮 Колко лота?“.
 * Златото и среброто следват новините за USD.
 */
data class Instrument(
    val key: String,
    val name: String,
    val digits: Int,
    val currencies: List<String>,
    /** Един пипс в цена (както в двигателя на сигналите). */
    val pip: Double = 0.0001,
    /** Единици в 1 стандартен лот: 100 000 за валутите, 100 унции за златото, 5000 за среброто (при повечето брокери). */
    val contract: Double = 100_000.0,
    val core: Boolean = false,
) {
    /** Валутата, в която е печалбата: втората в двойката. */
    val quote: String get() = key.takeLast(3)
    /** Първата в двойката (при метал — XAU или XAG). */
    val base: String get() = key.take(3)
    val metal: Boolean get() = base in Instruments.METALS
    val tiingoTicker: String get() = key.lowercase()
    val twelveSymbol: String get() = name
}

object Instruments {
    val METALS = setOf("XAU", "XAG")

    /** Валутна двойка: при JPY — 3 знака и пипс 0,01, иначе 5 знака и пипс 0,0001. */
    private fun fx(a: String, b: String, core: Boolean = false) =
        Instrument(a + b, "$a/$b", if (b == "JPY") 3 else 5, listOf(a, b), pip = if (b == "JPY") 0.01 else 0.0001, core = core)

    /** Първо осемте със сигнали (EUR/USD е първа — с нея се проверяват ключовете), после останалите. */
    val ALL: List<Instrument> = listOf(
        fx("EUR", "USD", true), fx("GBP", "USD", true), fx("USD", "JPY", true), fx("AUD", "USD", true),
        fx("USD", "CHF", true), fx("USD", "CAD", true), fx("NZD", "USD", true),
        Instrument("XAUUSD", "XAU/USD", 2, listOf("USD"), pip = 0.1, contract = 100.0, core = true),
        // Кръстосаните двойки — всички от осемте основни валути.
        fx("EUR", "GBP"), fx("EUR", "JPY"), fx("EUR", "CHF"), fx("EUR", "AUD"), fx("EUR", "CAD"), fx("EUR", "NZD"),
        fx("GBP", "JPY"), fx("GBP", "CHF"), fx("GBP", "AUD"), fx("GBP", "CAD"), fx("GBP", "NZD"),
        fx("AUD", "JPY"), fx("AUD", "CHF"), fx("AUD", "CAD"), fx("AUD", "NZD"),
        fx("NZD", "JPY"), fx("NZD", "CHF"), fx("NZD", "CAD"),
        fx("CAD", "JPY"), fx("CAD", "CHF"), fx("CHF", "JPY"),
        Instrument("XAGUSD", "XAG/USD", 3, listOf("USD"), pip = 0.01, contract = 5000.0),
    )
    private val byKey = ALL.associateBy { it.key }
    fun get(key: String): Instrument? = byKey[key]
    val KEYS: List<String> = ALL.map { it.key }
    /** Осемте със стратегии и сигнали — за „Стратегии“, новините и данните по подразбиране. */
    val CORE: List<Instrument> = ALL.filter { it.core }
    val CURRENCIES = listOf("USD", "EUR", "GBP", "JPY", "AUD", "CAD", "CHF", "NZD")

    /** „златото“, „среброто“ или самата валута — за „Ако … поскъпне“. */
    fun asset(code: String): String = when (code) { "XAU" -> "златото"; "XAG" -> "среброто"; else -> code }
}
