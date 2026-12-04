package bg.tradepulse24.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Bench(val z: Double = 0.0, val pct: Int = 0, @SerialName("mean_r") val meanR: Double = 0.0, @SerialName("long_share") val longShare: Double = 0.0, val runs: Int = 0)

@Serializable
data class Side(val trades: Int = 0, @SerialName("avg_r") val avgR: Double? = null)

@Serializable
data class PairEval(
    val pair: String,
    val trades: Int = 0,
    @SerialName("avg_r") val avgR: Double? = null,
    @SerialName("win_rate") val winRate: Double? = null,
    @SerialName("profit_factor") val profitFactor: Double? = null,
    @SerialName("t_stat") val tStat: Double? = null,
    val holdout: List<Double?>? = null,
    @SerialName("stress_r") val stressR: Double? = null,
    val years: List<List<Double?>> = emptyList(),
    val long: Side? = null,
    val short: Side? = null,
    val bench: Bench? = null,
    val status: String = "few",
    val allowed: Boolean = false,
    val label: String = "",
    val reason: String = "",
)

@Serializable
data class CatalogEntry(
    val id: String,
    val key: String,
    val tf: String,
    val style: String = "day",
    val name: String,
    val short: String = "",
    val rules: List<String> = emptyList(),
    @SerialName("exit_rules") val exitRules: List<String> = emptyList(),
    val note: String? = null,
    val version: Int = 1,
    val provisional: Boolean = false,
    val pairs: List<PairEval> = emptyList(),
)

@Serializable
data class Catalog(
    val schema: Int = 1,
    @SerialName("generated_at") val generatedAt: Long = 0,
    @SerialName("data_end") val dataEnd: Long = 0,
    val approved: List<String> = emptyList(),
    val entries: List<CatalogEntry> = emptyList(),
) {
    private val byId by lazy { entries.associateBy { it.id } }
    fun entry(id: String): CatalogEntry? = byId[id]
    fun eval(id: String, pair: String): PairEval? = byId[id]?.pairs?.firstOrNull { it.pair == pair }

    /** Избраните комбинации "id|pair" → {id: [двойки]} за двигателя. */
    fun items(selected: Collection<String>): Map<String, List<String>> =
        selected.mapNotNull { key -> key.split('|').takeIf { it.size == 2 && byId.containsKey(it[0]) }?.let { it[0] to it[1] } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.distinct().sorted() }

    /** Всички одобрени от честния тест, без двойници (различни имена, еднакви сделки), подредени по сила спрямо случайните входове. */
    fun ranked(style: String = "all"): List<String> {
        val seen = HashSet<String>()
        return approved.filter { key ->
            val (id, pair) = key.split('|')
            val e = eval(id, pair) ?: return@filter false
            styleOk(id, style) && seen.add("$pair|${e.trades}|${e.avgR}|${e.winRate}|${e.profitFactor}")
        }.sortedWith(compareBy({ if (status(it) == "suitable") 0 else 1 }, { -(evalOf(it)?.bench?.z ?: 0.0) }))
    }

    /** По подразбиране — най-силните 15 за избрания стил, за да не залива със сигнали. */
    fun defaults(limit: Int = 15, style: String = "all"): List<String> = ranked(style).take(limit)

    /** "day" — дневна търговия, "swing" — суинг (дни до седмици), "all" — и двете. */
    fun styleOk(id: String, style: String): Boolean = style == "all" || (byId[id.substringBefore('|')]?.style ?: "day") == style

    fun evalOf(key: String): PairEval? = key.split('|').takeIf { it.size == 2 }?.let { eval(it[0], it[1]) }
    private fun status(key: String) = evalOf(key)?.status ?: ""

    companion object {
        fun load(text: String? = Catalog::class.java.getResource("/catalog.json")?.readText()): Catalog =
            if (text == null) Catalog() else JSON.decodeFromString(serializer(), text)
    }
}
