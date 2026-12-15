package bg.tradepulse24.engine

import kotlinx.serialization.Serializable

/** Вид инструмент: валутна двойка, метал, индекс или петрол (последните два са CFD — договорът е различен при всеки брокер). */
enum class AssetKind { FX, METAL, INDEX, OIL }

/**
 * Договорът при брокера за CFD (индекс, петрол) — от спецификацията на символа в платформата:
 * size — „Размер на договора“ (Contract size): колко печелиш с 1 лот при движение 1,00 на цената; currency — валутата на печалбата.
 * Пример: US30 с размер 1 и валута USD → 1 лот = 1 $ на пункт; петрол с размер 100 → 1 лот = 100 $ на 1,00 (1 $ на 0,01).
 */
@Serializable
data class ContractSpec(val size: Double, val currency: String) {
    val valid: Boolean get() = size > 0 && size.isFinite() && currency in Instruments.CURRENCIES
}

/**
 * Инструмент: валутна двойка, метал, индекс или петрол. core — един от осемте на TradePulse24, чиито цени се теглят винаги;
 * шест кръстосани двойки също имат сигнали — цените им се смятат от основните (Crosses, synthetic). Останалите (другите кръстосани,
 * среброто, индексите и петролът) са за сделки, които отваряш сам, и за „🧮 Колко лота?“.
 * Златото и среброто следват новините за USD; индексите — новините за валутата си (US30 — USD, GER40 — EUR), петролът — за USD.
 */
data class Instrument(
    val key: String,
    val name: String,
    val digits: Int,
    /** Валутите, чиито новини засягат инструмента. */
    val currencies: List<String>,
    /** Един пипс в цена (както в двигателя на сигналите); при индексите — 1 пункт. */
    val pip: Double = 0.0001,
    /**
     * Единици в 1 стандартен лот: 100 000 за валутите, 100 унции за златото, 5000 за среброто (при повечето брокери).
     * При индексите и петрола — 0 (неизвестен): въвеждаш го от брокера (ContractSpec, виж with).
     */
    val contract: Double = 100_000.0,
    val core: Boolean = false,
    val kind: AssetKind = AssetKind.FX,
    /** Валутата на печалбата при CFD — обичайната; при брокера може да е друга (ContractSpec.currency). */
    val profit: String? = null,
    /** Пълното име (Dow Jones, DAX) — за подсказката. */
    val title: String = "",
    /** Как се казва при брокерите — US30.cash, DJ30… */
    val aliases: String = "",
    /** Имената при OANDA (първото, което източникът приеме). Празно — като двойка: EUR_USD. */
    val oanda: List<String> = emptyList(),
    /** Група за риска: свързаните CFD (US30, US500, US100 — „US индексите“) се броят заедно. */
    val group: String? = null,
) {
    /** Валутата, в която е печалбата: втората в двойката; при CFD — от договора. */
    val quote: String get() = profit ?: key.takeLast(3)
    /** Първата в двойката (при метал — XAU или XAG). */
    val base: String get() = key.take(3)
    /** Кръстосана двойка със сигнали: цената ѝ се смята от две основни (Crosses). */
    val synthetic: Boolean get() = Crosses.isCross(key)
    /** Има стратегии и сигнали: осемте основни и кръстосаните, сметнати от тях. */
    val signals: Boolean get() = core || synthetic
    val metal: Boolean get() = kind == AssetKind.METAL
    /** Индекс или петрол: договорът и цената са различни при всеки брокер. */
    val cfd: Boolean get() = kind == AssetKind.INDEX || kind == AssetKind.OIL
    /** Договорът е известен (при CFD — въведен от брокера). Без него няма лот и пари — само пунктове. */
    val known: Boolean get() = contract > 0
    /** Мерната единица на движението: пункт при индексите, пипс при другите (при петрола 1 пипс = 0,01). */
    val unit: String get() = if (kind == AssetKind.INDEX) "пункт" else "пипс"
    /** „пункта“ / „пипса“ — след число. */
    val units: String get() = if (kind == AssetKind.INDEX) "пункта" else "пипса"
    val tiingoTicker: String get() = key.lowercase()
    val twelveSymbol: String get() = name

    /**
     * По какво печели или губи позицията — за риска по валута: (валута или група, знак). Знак +1 — купуваш го (покупката губи, ако поевтинее),
     * −1 — продаваш го. EUR/USD: EUR +1, USD −1; злато: XAU +1, USD −1; US30: „US индексите“ +1 (посоката спрямо валутата не е ясна).
     */
    val legs: List<Pair<String, Int>> get() = if (cfd) listOf((group ?: key) to 1) else listOf(base to 1, quote to -1)

    /** С договора от брокера (само за CFD; при другите договорът е стандартен). */
    fun with(spec: ContractSpec?): Instrument = if (cfd && spec != null && spec.valid) copy(contract = spec.size, profit = spec.currency) else this
}

object Instruments {
    val METALS = setOf("XAU", "XAG")
    const val US_INDICES = "IDX-US"
    const val OIL = "OIL"

    /** Валутна двойка: при JPY — 3 знака и пипс 0,01, иначе 5 знака и пипс 0,0001. */
    private fun fx(a: String, b: String, core: Boolean = false) =
        Instrument(a + b, "$a/$b", if (b == "JPY") 3 else 5, listOf(a, b), pip = if (b == "JPY") 0.01 else 0.0001, core = core)

    /** Индекс: цената в пунктове (до 2 знака), новините — по валутата му. Договорът се въвежда от брокера. */
    private fun index(key: String, title: String, currency: String, aliases: String, oanda: List<String>, group: String? = null) =
        Instrument(key, key, 2, listOf(currency), pip = 1.0, contract = 0.0, kind = AssetKind.INDEX, profit = currency, title = title, aliases = aliases, oanda = oanda, group = group)

    /** Петрол: в долари за барел, 1 пипс = 0,01. Договорът (барели в 1 лот) се въвежда от брокера. */
    private fun oil(key: String, name: String, title: String, aliases: String, oanda: List<String>) =
        Instrument(key, name, 3, listOf("USD"), pip = 0.01, contract = 0.0, kind = AssetKind.OIL, profit = "USD", title = title, aliases = aliases, oanda = oanda, group = OIL)

    /** Първо осемте със сигнали (EUR/USD е първа — с нея се проверяват ключовете), после останалите. */
    val ALL: List<Instrument> = listOf(
        fx("EUR", "USD", true), fx("GBP", "USD", true), fx("USD", "JPY", true), fx("AUD", "USD", true),
        fx("USD", "CHF", true), fx("USD", "CAD", true), fx("NZD", "USD", true),
        Instrument("XAUUSD", "XAU/USD", 2, listOf("USD"), pip = 0.1, contract = 100.0, core = true, kind = AssetKind.METAL),
        // Кръстосаните двойки — всички от осемте основни валути.
        fx("EUR", "GBP"), fx("EUR", "JPY"), fx("EUR", "CHF"), fx("EUR", "AUD"), fx("EUR", "CAD"), fx("EUR", "NZD"),
        fx("GBP", "JPY"), fx("GBP", "CHF"), fx("GBP", "AUD"), fx("GBP", "CAD"), fx("GBP", "NZD"),
        fx("AUD", "JPY"), fx("AUD", "CHF"), fx("AUD", "CAD"), fx("AUD", "NZD"),
        fx("NZD", "JPY"), fx("NZD", "CHF"), fx("NZD", "CAD"),
        fx("CAD", "JPY"), fx("CAD", "CHF"), fx("CHF", "JPY"),
        Instrument("XAGUSD", "XAG/USD", 3, listOf("USD"), pip = 0.01, contract = 5000.0, kind = AssetKind.METAL),
        // Индексите и петролът (CFD): без сигнали — за твои сделки и лота, с договора от брокера.
        index("US30", "Dow Jones", "USD", "US30.cash, DJ30, WS30, USA30", listOf("US30_USD"), US_INDICES),
        index("US500", "S&P 500", "USD", "US500.cash, SPX500, USA500", listOf("SPX500_USD"), US_INDICES),
        index("US100", "Nasdaq 100", "USD", "US100.cash, NAS100, USTEC", listOf("NAS100_USD"), US_INDICES),
        index("GER40", "DAX", "EUR", "GER40.cash, DE40, DAX40, GER30", listOf("DE30_EUR", "DE40_EUR")),
        index("UK100", "FTSE 100", "GBP", "UK100.cash, FTSE100", listOf("UK100_GBP")),
        oil("USOIL", "WTI", "Петрол WTI", "USOIL.cash, XTIUSD, WTI", listOf("WTICO_USD")),
        oil("UKOIL", "Brent", "Петрол Brent", "UKOIL.cash, XBRUSD, BRENT", listOf("BCO_USD")),
    )
    private val byKey = ALL.associateBy { it.key }
    fun get(key: String): Instrument? = byKey[key]
    val KEYS: List<String> = ALL.map { it.key }
    /** Осемте основни: цените им се теглят винаги — за новините и данните по подразбиране. */
    val CORE: List<Instrument> = ALL.filter { it.core }
    /** Всички със стратегии и сигнали: осемте основни и кръстосаните, сметнати от тях — за „Стратегии“ и разходите при брокера. */
    val SIGNALS: List<Instrument> = CORE + ALL.filter { it.synthetic }
    val CURRENCIES = listOf("USD", "EUR", "GBP", "JPY", "AUD", "CAD", "CHF", "NZD")

    /** „златото“, „среброто“, „US индексите“, „петрола“ или самата валута — за „риска в …“. */
    fun asset(code: String): String = when (code) {
        "XAU" -> "златото"; "XAG" -> "среброто"; US_INDICES -> "US индексите"; OIL -> "петрола"
        else -> code
    }

    /** „USD поскъпне“, „златото поевтинее“, „US индексите се качат“, „GER40 падне“, „петролът поскъпне“ — за „Ако …“. */
    fun assetMove(code: String, up: Boolean): String = when {
        code == US_INDICES -> "US индексите " + if (up) "се качат" else "паднат"
        code == OIL -> "петролът " + if (up) "поскъпне" else "поевтинее"
        get(code)?.kind == AssetKind.INDEX -> "$code " + if (up) "се качи" else "падне"
        else -> asset(code) + if (up) " поскъпне" else " поевтинее"
    }
}
