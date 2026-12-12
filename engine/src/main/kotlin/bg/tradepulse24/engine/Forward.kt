package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.sqrt

/** Сделка от проверката „от теста насам“: сигнал, изход, посока, R след моделния спред и R при по-високите разходи от теста (стрес). */
@Serializable
data class FwdTrade(val t: Long, val x: Long, val d: Int, val r: Double, val s: Double)

/** Сделките на една комбинация след теста, докъде са проверени свещите и с коя версия на правилата. */
@Serializable
data class FwdCombo(val trades: List<FwdTrade> = emptyList(), val checked: Long = 0, val version: Int = 1)

@Serializable
data class ForwardBook(
    /** Краят на историята от теста (data_end на каталога): броят се само сделки със сигнал след него (виж start). */
    val since: Long = 0,
    /** "id|двойка" → сделките след теста. */
    val combos: Map<String, FwdCombo> = emptyMap(),
    /** Текущата обиколка: стратегиите (id), които още чакат проверка, и кога е започнала. */
    val queue: List<String> = emptyList(),
    val passAt: Long = 0,
    /** Кога е завършила последната пълна обиколка. */
    val doneAt: Long = 0,
    /** Последно обявената препоръка по стил — за известие, когато се промени. */
    val announced: Map<String, List<String>> = emptyMap(),
    val errors: List<String> = emptyList(),
)

/** От JS (TP.forward): сделки [сигнал, изход, посока, R, R при стрес]; from — до него индикаторите още „загряват“; last — краят на свещите. */
@Serializable
data class ForwardResult(val key: String, val from: Long = 0, val last: Long = 0, val trades: List<List<Double>> = emptyList())

@Serializable
data class ForwardRun(val now: Long = 0, val since: Long = 0, val results: List<ForwardResult> = emptyList(), val errors: List<String> = emptyList())

/**
 * Проверка „от теста насам“. Телефонът пуска одобрените (и избраните) комбинации върху свещите след края на историята от теста.
 * Тези сделки не са виждани при избора на правилата — чиста проверка. Те обновяват шанса (Odds) и решават кои предварителни
 * влизат в препоръката. Комбинация, която след теста печели ясно по-малко от очакваното, излиза от препоръката.
 */
object Forward {
    /** Нова обиколка — веднъж на ден. */
    const val EVERY = 20 * 3600L
    /** Стратегии на цикъл — за да не бавят другите задачи (цените, сигналите, новините). */
    const val CHUNK = 12
    /** Предварителните влизат в препоръката след толкова сделки занапред, ако са на плюс. */
    const val CONFIRM = 30
    /** „По-слаба след теста“: при поне ALARM_MIN сделки средният резултат е с поне 2,33 стандартни грешки под очаквания (≈ 1% случайно). */
    const val ALARM_Z = -2.33
    const val ALARM_MIN = 20

    enum class State { NONE, PENDING, CONFIRMED, UNCONFIRMED, WEAKER }

    /** За реда в „Стратегии“: последната пълна проверка, текущата обиколка (колко остават) и колко сделки има след теста. */
    data class Status(val doneAt: Long = 0, val passAt: Long = 0, val pending: Int = 0, val combos: Int = 0, val trades: Int = 0, val errors: List<String> = emptyList())

    fun status(book: ForwardBook) = Status(book.doneAt, book.passAt, book.queue.size, book.combos.count { it.value.trades.isNotEmpty() },
        book.combos.values.sumOf { it.trades.size }, book.errors)

    /** n сделки, средно R, средно R при стрес, сбор R, печеливши; checked — докъде са проверени свещите. */
    data class Stats(val n: Int, val avgR: Double?, val avgStress: Double?, val totalR: Double, val wins: Int, val checked: Long)

    fun stats(c: FwdCombo): Stats {
        val n = c.trades.size
        return Stats(n, if (n > 0) c.trades.sumOf { it.r } / n else null, if (n > 0) c.trades.sumOf { it.s } / n else null,
            c.trades.sumOf { it.r }, c.trades.count { it.r > 0 }, c.checked)
    }

    /** z — колко стандартни грешки средният резултат след теста е под (минус) или над очаквания от теста. */
    fun z(f: Stats, expected: Double, sd: Double): Double? {
        val avg = f.avgStress ?: return null
        if (f.n == 0 || sd <= 0) return null
        return (avg - expected) / (sd / sqrt(f.n.toDouble()))
    }

    fun state(f: Stats?, c: Odds.Chance?): State {
        if (f == null || f.n == 0) return State.NONE
        val avg = f.avgStress ?: return State.NONE
        val z = c?.let { z(f, it.testR, it.sd) }
        if (f.n >= ALARM_MIN && z != null && z <= ALARM_Z) return State.WEAKER
        if (f.n < CONFIRM) return State.PENDING
        return if (avg > 0) State.CONFIRMED else State.UNCONFIRMED
    }

    fun load(file: File): ForwardBook = runCatching { JSON.decodeFromString(ForwardBook.serializer(), file.readText()) }.getOrDefault(ForwardBook())
    fun save(file: File, book: ForwardBook) = writeAtomic(file, JSON.encodeToString(ForwardBook.serializer(), book))

    /** За този каталог: друг край на теста — проверката започва отначало; друга версия на правилата — отначало само за нея. */
    fun forCatalog(book: ForwardBook, catalog: Catalog): ForwardBook {
        if (book.since != catalog.dataEnd) return ForwardBook(since = catalog.dataEnd)
        val combos = book.combos.filter { (key, c) -> catalog.entry(key.substringBefore('|'))?.version == c.version }
        return if (combos.size == book.combos.size) book else book.copy(combos = combos)
    }

    /** Какво се проверява: всички одобрени (без двойниците — сделките им са еднакви) и избраните от мен. */
    fun pool(catalog: Catalog, selection: Collection<String>): Map<String, List<String>> = catalog.items(catalog.ranked() + selection)

    /**
     * Новите резултати. По-старите сделки (сигнал преди from: свещите за тях вече ги няма в телефона или индикаторите още „загряват“)
     * се пазят от предишните проверки; от from нататък се сменят с новите — така поправена свещ поправя и сделката.
     */
    fun merge(book: ForwardBook, run: ForwardRun, catalog: Catalog): ForwardBook {
        val combos = book.combos.toMutableMap()
        for (res in run.results) {
            val version = catalog.entry(res.key.substringBefore('|'))?.version ?: 1
            val old = combos[res.key]?.takeIf { it.version == version }
            val fresh = res.trades.mapNotNull { a -> if (a.size < 5) null else FwdTrade(a[0].toLong(), a[1].toLong(), a[2].toInt(), a[3], a[4]) }
                .filter { it.t > start(book.since) }
            val kept = old?.trades?.filter { it.t < res.from }.orEmpty()
            val merged = (kept + fresh.filter { old == null || it.t >= res.from }).distinctBy { Triple(it.t, it.d, it.x) }.sortedBy { it.t }
            combos[res.key] = FwdCombo(merged, maxOf(res.last, old?.checked ?: 0), version)
        }
        return book.copy(combos = combos, errors = (book.errors + run.errors).distinct().take(5))
    }

    /**
     * Откога се броят сделките: data_end е началото на последната 15-минутна свещ в теста — тя се затваря 15 мин. по-късно и сигнал
     * до този миг е бил в теста. Броят се само сигнали след него.
     */
    fun start(since: Long): Long = since + 900

    /** Започва ли нова обиколка: няма текуща и последната е започнала преди поне EVERY. */
    fun due(book: ForwardBook, now: Long): Boolean = book.queue.isEmpty() && now - book.passAt >= EVERY

    /**
     * Общата проверка на следените след теста: n сделки, сбор R (при по-високите разходи от теста) срещу очаквания по теста
     * (Σ сделки × очакван R на сделка) и разсейването на сбора. z ≤ ALARM_Z при поне ALARM_MIN сделки — ясно под очакваното.
     */
    data class SetCheck(val n: Int, val combos: Int, val actual: Double, val expected: Double, val sd: Double) {
        val z: Double? get() = if (sd > 0) (actual - expected) / sd else null
        val alarm: Boolean get() = n >= ALARM_MIN && (z ?: 0.0) <= ALARM_Z
        /** „Следените след теста: 34 сделки · общо +3,2R при очаквани +2,1R“. */
        val line: String get() = "Следените след теста: $n ${if (n == 1) "сделка" else "сделки"} · общо ${r1(actual)} при очаквани ${r1(expected)}"
        /** Сборът — с един знак след запетаята, за да се сравняват лесно. */
        private fun r1(v: Double) = (if (v < 0) "−" else "+") + Guide.num(kotlin.math.abs(v), 1) + "R"
    }

    /**
     * Сделките след теста на всички следени заедно. Поотделно всяка комбинация има малко сделки и тревогата („по-слаба след теста“) идва
     * късно; заедно — по-рано личи, ако целият избор работи по-зле от очакваното (напр. пазарът се е сменил).
     */
    fun setCheck(catalog: Catalog, keys: Collection<String>): SetCheck? {
        var n = 0; var actual = 0.0; var expected = 0.0; var variance = 0.0; var combos = 0
        for (key in keys.distinct()) {
            val f = catalog.forwardOf(key)?.takeIf { it.n > 0 } ?: continue
            val avg = f.avgStress ?: continue
            val c = catalog.chance(key) ?: continue
            n += f.n; combos += 1
            actual += avg * f.n
            expected += c.testR * f.n
            variance += f.n * c.sd * c.sd
        }
        return if (n == 0) null else SetCheck(n, combos, actual, expected, sqrt(variance))
    }

    /** Известие веднъж (за този край на теста), когато следените заедно са ясно под очакваното. */
    fun setAlarm(check: SetCheck, since: Long, now: Long): Announcement =
        Announcement("set-weaker:$since", "strategies", now, "Следените стратегии вървят под очакваното",
            check.line + ".\nЗаедно са ясно под очакваното по теста (така се случва случайно около веднъж на 100). Може пазарът да се е сменил. " +
                "Намали риска или следи по-малко, докато не се оправят — виж Стратегии.",
            "Следените стратегии след теста вървят ясно под очакваното. Виж Стратегии.", false, true)

    /** „12 сделки след теста, средно +0,15R“ (при стрес — по-високите разходи от теста). */
    fun line(f: Stats?): String {
        val avg = f?.avgStress
        if (f == null || f.n == 0 || avg == null) return "още няма сделки след теста"
        return "${f.n} ${if (f.n == 1) "сделка" else "сделки"} след теста, средно ${Coach.signedR(avg)}"
    }

    /**
     * Известие, когато препоръката се смени след проверката: кои влизат, кои излизат и защо.
     * following — следя препоръчаните (без свой избор): тогава сигналите вече идват по новия списък.
     */
    fun change(before: List<String>, after: List<String>, catalog: Catalog, following: Boolean, now: Long): Announcement? {
        val added = after.filter { it !in before }
        val removed = before.filter { it !in after }
        if (added.isEmpty() && removed.isEmpty()) return null
        fun name(key: String): String {
            val e = catalog.entry(key.substringBefore('|'))
            val pair = key.substringAfter('|')
            return "${e?.name ?: key.substringBefore('|')} (" + listOfNotNull(Instruments.get(pair)?.name ?: pair, e?.tf).joinToString(" · ") + ")"
        }
        fun provisional(key: String) = catalog.entry(key.substringBefore('|'))?.provisional == true
        val lines = ArrayList<String>()
        for (k in added) {
            val why = if (provisional(k) && catalog.confirmed(k)) "потвърди се: " + catalog.outsideLine(k)
                else "по-доходна сега · шанс ${catalog.chance(k)?.let { Guide.pct(it.edge) } ?: "?"}%"
            lines.add("➕ ${name(k)} — $why")
        }
        for (k in removed) {
            val share = catalog.share(k)
            val why = when {
                catalog.entry(k.substringBefore('|')) == null -> "вече я няма в каталога"
                catalog.forwardState(k) == State.WEAKER -> "по-слаба след теста: " + line(catalog.forwardOf(k))
                provisional(k) && !catalog.confirmed(k) -> "предварителна, вече не е потвърдена: " + catalog.outsideLine(k)
                (catalog.chance(k)?.edge ?: 0.0) < Odds.GOOD -> "шансът падна под ${Guide.pct(Odds.GOOD)}%" +
                    ((catalog.backOf(k)?.takeIf { it.n > 0 })?.let { " (" + Backward.line(it) + ")" } ?: "")
                share != null && share < TradeHours.MIN_SHARE -> "в часовете ти идват само ${(share * 100).toInt()}% от сигналите ѝ"
                else -> "изместена от по-доходна"
            }
            lines.add("➖ ${name(k)} — $why")
        }
        lines.add(if (following) "Следиш препоръчаните — сигналите идват по новия списък." else "Следиш свой избор — смени го в Настройки → Стратегии, ако искаш.")
        val counts = listOfNotNull(added.size.takeIf { it > 0 }?.let { if (it == 1) "1 нова" else "$it нови" },
            removed.size.takeIf { it > 0 }?.let { if (it == 1) "1 махната" else "$it махнати" })
        return Announcement("strategies:${after.hashCode()}:$now", "strategies", now, "Препоръчаните стратегии се промениха", lines.joinToString("\n"),
            "Препоръчаните стратегии се промениха: ${counts.joinToString(" и ")}.", false, true)
    }
}
