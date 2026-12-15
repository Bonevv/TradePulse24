package bg.tradepulse24.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Обобщението на сделките на една комбинация от проверката назад (не самите сделки — за години са хиляди).
 * sumR — сбор R с моделния спред; sumS — с по-високите разходи от теста (стрес); years — [година, сделки, сбор R при стрес].
 */
@Serializable
data class BackStats(
    val n: Int = 0,
    val sumR: Double = 0.0,
    val sumS: Double = 0.0,
    val wins: Int = 0,
    val first: Long = 0,
    val last: Long = 0,
    val years: List<List<Double>> = emptyList(),
    val version: Int = 1,
) {
    val avgStress: Double? get() = if (n > 0) sumS / n else null
}

/** Старата часова история на един инструмент. */
@Serializable
data class PastPair(
    /** Краят: началото на часовата история в теста. Сигнали от него нататък са в теста и не се броят. */
    val until: Long = 0,
    /** Най-старата изтеглена свещ (0 — още нищо). */
    val earliest: Long = 0,
    /** Готово: стигна Backward.FROM или източниците нямат по-стари свещи. */
    val done: Boolean = false,
    /** Откъде са свещите (Twelve Data, OANDA…). */
    val sources: List<String> = emptyList(),
    /** Източниците, които нямат по-стари свещи за инструмента (тогава се пробва следващият). */
    val exhausted: List<String> = emptyList(),
    val error: String = "",
)

@Serializable
data class BackBook(
    /** data_end на каталога: при нов каталог сделките се смятат отначало (свещите остават, ако началото на теста е същото). */
    val since: Long = 0,
    val pairs: Map<String, PastPair> = emptyMap(),
    /** "id|двойка" → обобщението назад. */
    val combos: Map<String, BackStats> = emptyMap(),
    /** Кога за последно всичко от списъка е било проверено. */
    val doneAt: Long = 0,
    val errors: List<String> = emptyList(),
)

/** От JS (TP.backward). */
@Serializable
data class BackResult(
    val key: String,
    val from: Long = 0,
    val n: Int = 0,
    @SerialName("sum_r") val sumR: Double = 0.0,
    @SerialName("sum_s") val sumS: Double = 0.0,
    val wins: Int = 0,
    val first: Long = 0,
    val last: Long = 0,
    val years: List<List<Double>> = emptyList(),
)

@Serializable
data class BackRun(val now: Long = 0, val until: Long = 0, val results: List<BackResult> = emptyList(), val errors: List<String> = emptyList())

/**
 * Проверка назад. Телефонът тегли по-стара часова история (преди началото на теста — тези свещи не са виждани при избора на правилата)
 * и пуска върху нея одобрените (и избраните) стратегии на 1 час и 4 часа. Сделките са чиста проверка като тези след теста:
 * влизат в шанса (Odds) и решават кои предварителни могат да са в препоръката.
 *
 * Дневните стратегии не са тук: тестът им вече е с история от 2008 г. 15-минутни свещи назад не се теглят (твърде много заявки):
 * в часовата свещ стопът се проверява преди целта, затова часовите стратегии излизат малко по-слаби, отколкото с 15-минутните
 * (средно с ~0,02R на сделка при проверка върху периода на теста); стратегиите на 4 часа — практически същите.
 * Колко назад стига историята зависи от източника и плана — показва се реалното начало.
 */
object Backward {
    /** Откъдето се тегли: 1 октомври 2014 (UTC). Първите ~300 свещи само „загряват“ индикаторите — броенето е от около 2015 г. */
    const val FROM = 1_412_121_600L
    /** Заявки за стари цени на цикъл (на 15 мин.) — за да не пречат на текущите цени и лимитите на източника; с бутона — повече. */
    const val REQUESTS = 2
    const val REQUESTS_NOW = 12
    /** Стратегии на цикъл (тежко: години часови свещи); с бутона — повече. */
    const val CHUNK = 3
    const val CHUNK_NOW = 12
    /** Сигнал близо до началото на теста може да се затвори в първите дни от него — теглят се и толкова след началото. */
    const val AFTER = 10 * 86400L
    val TFS = setOf("H1", "H4")

    /** Началото на часовата история в теста за инструмента (null — няма или е преди FROM). */
    fun until(catalog: Catalog, pair: String): Long? = catalog.history[pair]?.get("H1")?.firstOrNull()?.takeIf { it > FROM }

    /** Какво се проверява назад: одобрените и избраните на 1 и 4 часа, по инструмент (двойка → стратегии). */
    fun pool(catalog: Catalog, selection: Collection<String>): Map<String, List<String>> =
        (catalog.ranked() + selection).distinct().mapNotNull { key ->
            val parts = key.split('|').takeIf { it.size == 2 } ?: return@mapNotNull null
            val entry = catalog.entry(parts[0]) ?: return@mapNotNull null
            if (entry.tf !in TFS || until(catalog, parts[1]) == null) null else parts[1] to parts[0]
        }.groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.distinct().sorted() }.toSortedMap()

    /**
     * Старата история на инструмента. Кръстосаната се смята от основните (Crosses): готова е, когато са готови и двете,
     * и започва от по-късното им начало.
     */
    fun past(book: BackBook, pair: String): PastPair? {
        val legs = Crosses.LEGS[pair] ?: return book.pairs[pair]
        val ps = legs.map { book.pairs[it.first] ?: return null }
        return PastPair(until = ps.minOf { it.until }, earliest = if (ps.any { it.earliest == 0L }) 0 else ps.maxOf { it.earliest }, done = ps.all { it.done },
            sources = ps.flatMap { it.sources }.distinct(), error = ps.map { it.error }.firstOrNull { it.isNotBlank() } ?: "")
    }

    /** Инструментите, чиято стара история се тегли за списъка (за кръстосаните — основните им), с броя стратегии, които я чакат. */
    fun downloads(pool: Map<String, List<String>>): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for ((pair, ids) in pool) for (p in Crosses.sources(listOf(pair))) out[p] = (out[p] ?: 0) + ids.size
        return out
    }

    /** За този каталог: друго начало на теста за инструмента — свещите му отначало; друг каталог — сделките отначало; друга версия — само нейните. */
    fun forCatalog(book: BackBook, catalog: Catalog): BackBook {
        val pairs = book.pairs.filter { (pair, p) -> p.until == until(catalog, pair) }
        if (book.since != catalog.dataEnd) return BackBook(since = catalog.dataEnd, pairs = pairs)
        val combos = book.combos.filter { (key, b) -> catalog.entry(key.substringBefore('|'))?.version == b.version &&
            Crosses.sources(listOf(key.substringAfter('|'))).all { it in pairs } }
        return if (combos.size == book.combos.size && pairs.size == book.pairs.size) book else book.copy(combos = combos, pairs = pairs)
    }

    /** Комбинациите от списъка, чиято история е изтеглена, а сделките още не са сметнати. */
    fun todo(book: BackBook, pool: Map<String, List<String>>): List<String> =
        pool.flatMap { (pair, ids) -> past(book, pair)?.takeIf { it.done && it.earliest > 0 }?.let { ids.map { id -> "$id|$pair" } } ?: emptyList() }
            .filter { it !in book.combos }

    /** Всичко от списъка е готово (изтеглено и сметнато). */
    fun complete(book: BackBook, pool: Map<String, List<String>>): Boolean =
        pool.isNotEmpty() && pool.keys.all { past(book, it)?.done == true } && todo(book, pool).isEmpty()

    fun merge(book: BackBook, run: BackRun, catalog: Catalog): BackBook {
        val combos = book.combos.toMutableMap()
        for (r in run.results) {
            combos[r.key] = BackStats(r.n, r.sumR, r.sumS, r.wins, r.first, r.last, r.years, catalog.entry(r.key.substringBefore('|'))?.version ?: 1)
        }
        return book.copy(combos = combos, errors = (book.errors + run.errors).distinct().take(5))
    }

    /** Колко години назад има в обобщението: „2015–2023“. */
    fun span(b: BackStats): String {
        if (b.n == 0) return ""
        val a = Instant.ofEpochSecond(b.first).atZone(ZoneOffset.UTC).year
        val z = Instant.ofEpochSecond(b.last).atZone(ZoneOffset.UTC).year
        return if (a == z) "$a" else "$a–$z"
    }

    /** „назад (2015–2023): 420 сделки, средно +0,05R“ (при стрес). */
    fun line(b: BackStats?): String {
        val avg = b?.avgStress
        if (b == null || b.n == 0 || avg == null) return "назад: няма сделки"
        return "назад (${span(b)}): ${b.n} ${if (b.n == 1) "сделка" else "сделки"}, средно ${Coach.signedR(avg)}"
    }

    /**
     * Състоянието за реда в „Стратегии“: инструменти в списъка, с изтеглена история, без стари свещи при източниците (empty);
     * комбинации за смятане (без тези на инструменти без история) и сметнати; от кога (най-късното начало сред готовите — от тогава
     * има история за всички) и до кога (началото на теста).
     */
    data class Status(val pairs: Int, val ready: Int, val empty: Int, val combos: Int, val done: Int, val from: Long, val until: Long, val errors: List<String>) {
        val complete: Boolean get() = pairs > 0 && ready == pairs && done >= combos
    }

    fun status(book: BackBook, pool: Map<String, List<String>>): Status {
        val ready = pool.keys.filter { past(book, it)?.done == true }
        val empty = ready.count { (past(book, it)?.earliest ?: 0) == 0L }
        val live = pool.filterKeys { past(book, it)?.let { p -> p.done && p.earliest == 0L } != true }
        val total = live.values.sumOf { it.size }
        val done = live.entries.sumOf { (pair, ids) -> ids.count { "$it|$pair" in book.combos } }
        val starts = pool.keys.mapNotNull { past(book, it)?.earliest?.takeIf { e -> e > 0 } }
        val until = pool.keys.mapNotNull { past(book, it)?.until }.minOrNull() ?: 0
        val errors = (book.errors + pool.keys.mapNotNull { past(book, it)?.error }).filter { it.isNotBlank() }.distinct().take(3)
        return Status(pool.size, ready.size, empty, total, done, starts.maxOrNull() ?: 0, until, errors)
    }

    fun load(file: File): BackBook = runCatching { JSON.decodeFromString(BackBook.serializer(), file.readText()) }.getOrDefault(BackBook())
    fun save(file: File, book: BackBook) = writeAtomic(file, JSON.encodeToString(BackBook.serializer(), book))

    private val TWELVE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC)

    /** Източникът казва, че за тези дати няма данни (по-стари няма). */
    fun noData(message: String): Boolean = Regex("no data|not available|outside|too old|earliest", RegexOption.IGNORE_CASE).containsMatchIn(message)

    /**
     * Тегли най-много budget заявки назад за инструмента: всяка — прозорец, завършващ при най-старата свещ досега.
     * Източниците — по реда от Настройки (keys); при лимит или отказ — следващият. blocked се споделя с текущите цени.
     * Връща новото състояние и колко заявки са ползвани.
     */
    fun download(
        pair: String, start: PastPair, store: PriceStore, http: Http, keys: Map<String, String>, blocked: MutableMap<String, Block>,
        now: Long, budget: Int, oandaLive: Boolean = false, sleep: (Long) -> Unit = { Thread.sleep(it) },
    ): Pair<PastPair, Int> {
        val inst = Instruments.get(pair) ?: return start.copy(done = true, error = "непознат инструмент") to 0
        val able = keys.filter { (source, key) -> key.isNotBlank() && !inst.cfd && PriceSources.supports(source, inst) }
        var p = start
        var used = 0
        val refused = HashSet<String>()
        // Готово, когато стигне FROM или всички източници с ключ нямат по-стари свещи.
        fun finish(q: PastPair) = q.copy(done = q.done || (q.earliest in 1..FROM) || (able.isNotEmpty() && able.keys.all { it in q.exhausted }))
        p = finish(p)
        while (used < budget && !p.done) {
            val end = if (p.earliest == 0L) p.until + AFTER else p.earliest
            var progressed = false
            for ((source, key) in able) {
                if (source in refused || source in p.exhausted || (blocked[source]?.until ?: 0) > now) continue
                val name = PriceSources.NAMES[source] ?: source
                try {
                    val fetched = when (source) {
                        PriceSources.TWELVE -> { sleep(10_000); TwelveData(http, key).series(inst, "1h", 5000, now, TWELVE_TIME.format(Instant.ofEpochSecond(end - 3600))) }
                        PriceSources.OANDA -> Oanda(http, key, oandaLive).hours(inst, end, now)
                        PriceSources.TIINGO -> Tiingo(http, key).hours(inst, end - 150 * 86400L, end, now)
                        else -> Polygon(http, key).hours(inst, end - 365 * 86400L, end, now)
                    }
                    used += 1
                    val older = fetched.bars.filter { it.time < end && it.time + 3600 <= now }
                    p = if (older.isEmpty()) p.copy(exhausted = (p.exhausted + source).distinct(), error = "")
                    else {
                        store.save(pair, Bars.H1, Bars.merge(store.raw(pair, Bars.H1), older, Bars.H1, inst.digits, Int.MAX_VALUE))
                        p.copy(earliest = older.minOf { it.time }, sources = (p.sources + name).distinct(), error = "")
                    }
                    progressed = true
                    break
                } catch (e: RateLimited) {
                    blocked[source] = Block(limitUntil(source, e.message ?: "", now), e.message ?: "")
                } catch (e: KeyRejected) {
                    refused.add(source)
                    p = p.copy(error = e.message ?: "Ключът е отказан.")
                } catch (e: Exception) {
                    val message = e.message ?: e.javaClass.simpleName
                    if (noData(message)) { used += 1; p = p.copy(exhausted = (p.exhausted + source).distinct(), error = ""); progressed = true; break }
                    p = p.copy(error = "${inst.name}: $message")
                }
            }
            p = finish(p)
            if (!progressed) break
        }
        if (p.done && p.earliest > 0) {
            // Дневните — от часовите (за стратегиите, които гледат и дневната графика).
            val hours = store.raw(pair, Bars.H1)
            store.save(pair, Bars.D1, Bars.merge(emptyList(), Bars.daysFromH1(hours, now, 0), Bars.D1, inst.digits, Int.MAX_VALUE))
        }
        return p to used
    }
}
