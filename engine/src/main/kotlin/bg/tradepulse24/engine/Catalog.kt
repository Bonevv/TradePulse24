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

    /** Общото разпределение от всички тествани комбинации и шансът на всяка (виж Odds) — смятат се веднъж. */
    val prior: Odds.Prior by lazy { Odds.prior(this) }
    private val chances: Map<String, Odds.Chance> by lazy {
        entries.flatMap { e -> e.pairs.mapNotNull { p -> Odds.chance(p, prior)?.let { "${e.id}|${p.pair}" to it } } }.toMap()
    }
    fun chance(key: String): Odds.Chance? = chances[key]

    /** Средната вероятност на група комбинации — какъв дял от тях вероятно наистина печели (null — няма оценка). */
    fun meanEdge(keys: Collection<String>): Double? = keys.mapNotNull { chances[it]?.edge }.takeIf { it.isNotEmpty() }?.average()

    /** Всички одобрени от честния тест, без двойници (различни имена, еднакви сделки), от най-вероятно печелившата. */
    fun ranked(style: String = "all"): List<String> {
        val seen = HashSet<String>()
        return approved.filter { key ->
            val (id, pair) = key.split('|')
            val e = eval(id, pair) ?: return@filter false
            styleOk(id, style) && seen.add(twin(e))
        }.sortedWith(compareBy({ -(chance(it)?.edge ?: -1.0) }, { -(evalOf(it)?.bench?.z ?: 0.0) }))
    }

    /**
     * Препоръчаните за стила, от най-вероятната: вероятност поне Odds.GOOD, без „предварителните“ (правилата им са добавени
     * или преработени, след като историята вече е разгледана — тестът им не е чист и процентът може да е завишен),
     * най-много Odds.PER_PAIR на инструмент и Odds.MAX общо — за да не зависи всичко от един пазар (напр. само от златото).
     */
    fun recommended(style: String = "all"): List<String> {
        val perPair = HashMap<String, Int>()
        val out = ArrayList<String>()
        for (key in ranked(style)) {
            if (out.size >= Odds.MAX || (chance(key)?.edge ?: 0.0) < Odds.GOOD) break
            if (byId[key.substringBefore('|')]?.provisional == true) continue
            val pair = key.substringAfter('|')
            if ((perPair[pair] ?: 0) >= Odds.PER_PAIR) continue
            perPair[pair] = (perPair[pair] ?: 0) + 1
            out.add(key)
        }
        return out
    }

    /** По подразбиране — препоръчаните (ако за стила няма — най-вероятните 5), за да не залива със сигнали. */
    fun defaults(style: String = "all"): List<String> = recommended(style).ifEmpty { ranked(style).take(5) }

    /** Най-вероятните N за стила — бутонът „Топ 15“. */
    fun top(limit: Int = 15, style: String = "all"): List<String> = ranked(style).take(limit)

    /** "day" — дневна търговия, "swing" — суинг (дни до седмици), "all" — и двете. */
    fun styleOk(id: String, style: String): Boolean = style == "all" || (byId[id.substringBefore('|')]?.style ?: "day") == style

    fun evalOf(key: String): PairEval? = key.split('|').takeIf { it.size == 2 }?.let { eval(it[0], it[1]) }

    companion object {
        /** Двойници: различни имена с еднакви сделки на същия инструмент. */
        fun twin(e: PairEval) = "${e.pair}|${e.trades}|${e.avgR}|${e.winRate}|${e.profitFactor}"

        fun load(text: String? = Catalog::class.java.getResource("/catalog.json")?.readText()): Catalog =
            if (text == null) Catalog() else JSON.decodeFromString(serializer(), text)
    }
}
