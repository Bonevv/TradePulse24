package bg.tradepulse24.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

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
    /** Инструмент → графика → [начало, край] на историята в теста — за това колко често дава сигнал. */
    val history: Map<String, Map<String, List<Long>>> = emptyMap(),
    val approved: List<String> = emptyList(),
    val entries: List<CatalogEntry> = emptyList(),
    /** Проверката „от теста насам“ ("id|двойка" → сделките след теста). Не е във файла на каталога — смята се в телефона (Forward). */
    @Transient val forward: Map<String, Forward.Stats> = emptyMap(),
    /** Кога е завършила последната пълна проверка занапред (0 — още няма). */
    @Transient val forwardDone: Long = 0,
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
        entries.flatMap { e -> e.pairs.mapNotNull { p -> "${e.id}|${p.pair}".let { key -> Odds.chance(p, prior, forward[key])?.let { key to it } } } }.toMap()
    }
    fun chance(key: String): Odds.Chance? = chances[key]

    /** Същият каталог с проверката занапред от телефона (само ако е за същия край на теста). */
    fun withForward(book: ForwardBook): Catalog =
        if (book.since != dataEnd) copy(forward = emptyMap(), forwardDone = 0)
        else copy(forward = book.combos.mapValues { Forward.stats(it.value) }, forwardDone = book.doneAt)

    fun forwardOf(key: String): Forward.Stats? = forward[key]
    fun forwardState(key: String): Forward.State = Forward.state(forward[key], chance(key))

    /** Сделки на месец в теста — колко често дава сигнал (по продължителността на историята за графиката; H4 се сглобява от H1). */
    fun perMonth(key: String): Double? {
        val parts = key.split('|').takeIf { it.size == 2 } ?: return null
        val e = eval(parts[0], parts[1]) ?: return null
        val tf = byId[parts[0]]?.tf ?: return null
        val span = history[parts[1]]?.get(if (tf == "H4") "H1" else tf)?.takeIf { it.size == 2 } ?: return null
        val months = (span[1] - span[0]) / (30.44 * 86400)
        return if (months >= 1) e.trades / months else null
    }

    /** Очакван резултат на месец (в R, след поправката за късмета): очакван R на сделка × сделки на месец. */
    fun monthlyR(key: String): Double? {
        val c = chance(key) ?: return null
        val m = perMonth(key) ?: return null
        return c.r * m
    }

    /** Може ли да е в препоръката: поне Odds.GOOD; предварителната — потвърдена от проверката занапред; никоя — ясно по-слаба след теста. */
    fun eligible(key: String): Boolean {
        val c = chance(key) ?: return false
        if (c.edge < Odds.GOOD) return false
        val state = forwardState(key)
        if (state == Forward.State.WEAKER) return false
        return byId[key.substringBefore('|')]?.provisional != true || state == Forward.State.CONFIRMED
    }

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
     * Препоръчаните за стила. Влизат само комбинации, които могат да са в препоръката (eligible: вероятност поне Odds.GOOD;
     * предварителните — правилата им са добавени или преработени след разглеждане на историята — само след потвърждение
     * от сделките след теста). Подредени са по очаквания резултат на месец: вероятният резултат на сделка × колко често дава сигнал.
     * Така идват повече сигнали от по-доходните. Най-много Odds.PER_PAIR на инструмент в дневната и толкова в суинг търговията
     * (за да не зависи всичко от един пазар, напр. само от златото) и Odds.MAX общо.
     */
    fun recommended(style: String = "all"): List<String> {
        val slots = HashMap<String, Int>()
        val out = ArrayList<String>()
        for (key in ranked(style).filter(::eligible).sortedByDescending { monthlyR(it) ?: 0.0 }) {
            if (out.size >= Odds.MAX) break
            val slot = key.substringAfter('|') + ":" + (byId[key.substringBefore('|')]?.style ?: "day")
            if ((slots[slot] ?: 0) >= Odds.PER_PAIR) continue
            slots[slot] = (slots[slot] ?: 0) + 1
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
