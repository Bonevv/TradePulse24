package bg.tradepulse24.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Версия 11: рискът на следените заедно — по сделките им в теста. За всяка одобрена комбинация каталогът пази сделките ѝ (trades_r): кога е
 * сигналът, входът и изходът и колко R при стрес (с по-високите разходи). Тук те се нареждат по времето на изхода, както би вървяла сметката,
 * ако влизаш във всеки сигнал на всички следени със същия риск на сделка.
 *
 * Не е прогноза: бъдещият спад може да е по-голям. Не включва моите дневни стопове и намаляването на риска при спад (с тях най-лошите дни
 * биха били по-малки, но някои печеливши сделки — пропуснати).
 */
object Portfolio {
    /** Колко пъти се разбъркват седмиците на теста, за да се види какъв спад е възможен при друг ред на същите седмици. */
    const val PATHS = 1000
    /** Постоянно начало на разбъркването — същите данни дават същия отговор при всяко отваряне. */
    private const val SEED = 20261216L
    /** Спадът при 95 от 100 разбърквания. */
    const val LEVEL = 0.95
    /** При лична сметка или сметка на хартия (няма лимит на фирма) — най-големият спад, който приемам за поносим, в %. */
    const val PERSONAL_MAX = 10.0
    /** Разумният риск на сделка не е над толкова % — общото правило „1–2% на сделка“, дори когато спадът в теста е малък. */
    const val MAX_RISK = 2.0
    /** Инструментът, който е поне толкова от сделките на набора, се разглежда отделно: как е вървял наборът, когато той е падал. */
    const val DOMINANT = 0.4

    /** Сделка от теста: комбинацията, инструментът, сигналът, входът, изходът (секунди) и резултатът в R при стрес. */
    data class Deal(val key: String, val pair: String, val signal: Long, val fill: Long, val exit: Long, val r: Double)

    /** Най-големият спад от връх: колко R, кога е върхът и дъното и кога сметката се върна над върха (null — до края на теста не се върна). */
    data class Drawdown(val r: Double, val peak: Long, val trough: Long, val recovered: Long?)

    /**
     * Как е вървял наборът в месеците, когато инструментът pair (share от сделките на набора) е падал и когато е растял: брой месеци и
     * средно R на месец. worst — най-лошият месец на инструмента: кой, с колко % е паднал и колко R е донесъл наборът тогава.
     */
    data class Moves(val pair: String, val share: Double, val down: Int, val downR: Double, val up: Int, val upR: Double,
                     val worst: YearMonth?, val worstChange: Double, val worstR: Double)

    /**
     * Рискът на набора в теста. keys — комбинациите със сделки в общия период from..to (началото — най-късното начало на историята сред тях,
     * за да се сравняват едни и същи месеци); missing — следените, за които каталогът няма сделки (не са одобрени).
     * dd — най-големият спад; dd95 — при 95 от 100 разбърквания на седмиците спадът е до толкова R; streak — най-дългата серия губещи сделки
     * поред; maxOpen — най-много отворени сделки наведнъж; months/losingMonths — пълните месеци в периода и колко от тях са на минус.
     */
    data class Risk(
        val keys: List<String>,
        val missing: List<String>,
        val from: Long,
        val to: Long,
        val deals: Int,
        val totalR: Double,
        val dd: Drawdown,
        val dd95: Double,
        val worstDay: Pair<LocalDate, Double>,
        val worstWeek: Pair<LocalDate, Double>,
        val worstMonth: Pair<YearMonth, Double>,
        val streak: Int,
        val maxOpen: Int,
        val months: Int,
        val losingMonths: Int,
        /** По всеки инструмент с поне DOMINANT от сделките (най-много два) — от най-честия. */
        val moves: List<Moves>,
        /** Колко са най-добрите 1% от сделките (поне една) и какъв е общият резултат без тях — зависи ли всичко от няколко големи печалби. */
        val top: Int = 0,
        val withoutTop: Double = 0.0,
    ) {
        /** Колко месеца е периодът. */
        val span: Double get() = (to - from) / (30.44 * 86400)
    }

    /**
     * Лимитите, с които се сравнява: maxPct — общият (най-голям спад), dayPct — дневният (null — няма), buffer — резервът на сметката в %,
     * name — чии са („FTMO“ или „лична сметка — приемам до 10%“).
     */
    data class Limits(val maxPct: Double, val dayPct: Double?, val buffer: Double, val name: String, val prop: Boolean) {
        val maxUsable: Double get() = maxPct * (1 - buffer / 100)
        val dayUsable: Double? get() = dayPct?.let { it * (1 - buffer / 100) }
    }

    /**
     * Какво значи рискът в % при моя риск на сделка riskPct (от основната сметка или „Моите правила“): спадът, спадът при 95 от 100
     * разбърквания, най-лошият ден и отвореният риск наведнъж; suggested — разумният риск на сделка за този набор: спадът при 95 от 100
     * разбърквания да остане под общия лимит, а най-лошият ден от теста — под дневния (с резерва), не повече от MAX_RISK. by — кое го
     * ограничава: "max", "day" или "cap".
     */
    data class Advice(val riskPct: Double, val limits: Limits, val ddPct: Double, val dd95Pct: Double, val dayPct: Double, val openPct: Double,
                      val suggested: Double, val by: String) {
        /** Рискът ми не е над разумния. */
        val ok: Boolean get() = riskPct <= suggested + 1e-9
    }

    /** Сделките на комбинацията от каталога (празно — каталогът няма сделките ѝ). */
    fun deals(catalog: Catalog, key: String): List<Deal> {
        val (id, pair) = key.split('|').takeIf { it.size == 2 } ?: return emptyList()
        val rows = catalog.eval(id, pair)?.tradesR ?: return emptyList()
        return rows.mapNotNull { row ->
            if (row.size < 4) return@mapNotNull null
            val signal = row[0].toLong() * 60
            val fill = signal + row[1].toLong() * 60
            Deal(key, pair, signal, fill, fill + row[2].toLong() * 60, row[3] / 100.0)
        }
    }

    /** Началото и краят на историята, на която е тествана комбинацията (H4 се сглобява от H1). */
    private fun window(catalog: Catalog, key: String): List<Long>? {
        val (id, pair) = key.split('|').takeIf { it.size == 2 } ?: return null
        val tf = catalog.entry(id)?.tf ?: return null
        return catalog.history[pair]?.get(if (tf == "H4") "H1" else tf)?.takeIf { it.size == 2 }
    }

    /** Рискът на следените заедно по теста (null — нито една от тях няма сделки в каталога). */
    fun of(catalog: Catalog, keys: Collection<String>): Risk? {
        val withDeals = keys.distinct().sorted().filter { catalog.evalOf(it)?.tradesR?.isNotEmpty() == true && window(catalog, it) != null }
        if (withDeals.isEmpty()) return null
        val missing = keys.distinct().sorted().filter { it !in withDeals }
        val from = withDeals.maxOf { window(catalog, it)!![0] }
        val to = withDeals.minOf { window(catalog, it)!![1] }
        if (to <= from) return null
        val hours = catalog.tradeHours
        val deals = withDeals.flatMap { key ->
            val tf = catalog.entry(key.substringBefore('|'))?.tf
            val byHours = !hours.all && tf in TradeHours.DAY_TFS
            deals(catalog, key).filter { d -> d.signal >= from && d.exit <= to && (!byHours || hours.has(MarketTime.sofia(d.signal).hour)) }
        }.sortedWith(compareBy({ it.exit }, { it.key }))
        if (deals.isEmpty()) return null
        val used = deals.map { it.key }.toSet()
        val dd = drawdown(deals, from)
        val byDay = deals.groupBy { day(it.exit) }.mapValues { (_, v) -> v.sumOf { it.r } }
        val byWeek = deals.groupBy { monday(it.exit) }.mapValues { (_, v) -> v.sumOf { it.r } }
        val byMonth = deals.groupBy { YearMonth.from(day(it.exit)) }.mapValues { (_, v) -> v.sumOf { it.r } }
        // Пълните месеци в периода (без първия и последния, ако са започнали или свършили по средата).
        val full = fullMonths(from, to)
        val top = maxOf(1, deals.size / 100)
        val best = deals.map { it.r }.sortedDescending().take(top).sum()
        return Risk(
            keys = withDeals.filter { it in used },
            missing = missing + withDeals.filter { it !in used },
            from = from,
            to = to,
            deals = deals.size,
            totalR = deals.sumOf { it.r },
            dd = dd,
            dd95 = shuffled(deals, from, to),
            worstDay = byDay.minBy { it.value }.toPair(),
            worstWeek = byWeek.minBy { it.value }.toPair(),
            worstMonth = byMonth.minBy { it.value }.toPair(),
            streak = streak(deals),
            maxOpen = maxOpen(deals),
            months = full.size,
            losingMonths = full.count { (byMonth[it] ?: 0.0) < 0 },
            moves = moves(catalog, deals, byMonth, full),
            top = top,
            withoutTop = deals.sumOf { it.r } - best,
        )
    }

    /** Какво значи рискът при моя риск на сделка и разумният риск за набора (виж Advice). account — основната сметка (null — няма). */
    fun advice(risk: Risk, account: PropAccount?, rules: MyRules): Advice {
        val riskPct = account?.riskPct ?: rules.riskPct
        val r = account?.rules?.takeIf { account.prop }
        val limits = if (r != null && account != null) Limits(r.max(account.size), r.daily(account.size).takeIf { it > 0 }, account.bufferPct, r.firmName, true)
            else Limits(PERSONAL_MAX, null, 0.0, "", false)
        val byMax = if (risk.dd95 > 0) limits.maxUsable / risk.dd95 else Double.MAX_VALUE
        val worstDay = -risk.worstDay.second
        val byDay = limits.dayUsable?.let { if (worstDay > 0) it / worstDay else null } ?: Double.MAX_VALUE
        val raw = minOf(byMax, byDay, MAX_RISK)
        val by = when (raw) { MAX_RISK -> "cap"; byMax -> "max"; else -> "day" }
        // Надолу до 0,05% (под 0,05% — до 0,01%), за да не обещава повече, отколкото издържа.
        val step = if (raw >= 0.05) 0.05 else 0.01
        val suggested = max(0.01, floor(raw / step + 1e-9) * step).let { Math.round(it * 100) / 100.0 }
        return Advice(riskPct, limits, risk.dd.r * riskPct, risk.dd95 * riskPct, worstDay * riskPct, risk.maxOpen * riskPct, suggested, by)
    }

    private fun day(t: Long): LocalDate = MarketTime.sofia(t).toLocalDate()
    private fun monday(t: Long): LocalDate = day(t).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /**
     * Най-големият спад от връх по реда на изходите. start — началото на периода (върхът преди първата сделка е 0R тогава). Спадът свършва,
     * когато сметката се върне до върха; ако до края не се е върнала — recovered е null.
     */
    internal fun drawdown(deals: List<Deal>, start: Long): Drawdown {
        var equity = 0.0
        var peak = 0.0
        var peakAt = start
        var episode: Drawdown? = null
        var best: Drawdown? = null
        for (d in deals) {
            equity += d.r
            if (equity >= peak - 1e-9) {
                episode?.let { e -> if (best == null || e.r > best!!.r) best = e.copy(recovered = d.exit) }
                episode = null
                if (equity > peak) { peak = equity; peakAt = d.exit }
            } else if (episode == null || peak - equity > episode!!.r) {
                episode = Drawdown(peak - equity, peakAt, d.exit, null)
            }
        }
        episode?.let { e -> if (best == null || e.r > best!!.r) best = e }
        return best ?: Drawdown(0.0, start, start, start)
    }

    /** Най-дългата серия губещи сделки поред (по изхода). */
    internal fun streak(deals: List<Deal>): Int {
        var run = 0
        var best = 0
        for (d in deals) {
            run = if (d.r < 0) run + 1 else 0
            best = max(best, run)
        }
        return best
    }

    /** Най-много отворени сделки наведнъж (изходът в същата секунда се брои преди входа). */
    internal fun maxOpen(deals: List<Deal>): Int {
        val events = deals.flatMap { listOf(it.fill to 1, it.exit to -1) }.sortedWith(compareBy({ it.first }, { it.second }))
        var open = 0
        var best = 0
        for ((_, step) in events) {
            open += step
            best = max(best, open)
        }
        return best
    }

    /**
     * Спадът при 95 от 100 разбърквания: седмиците на периода (и празните) се теглят наслуки, с връщане, до същия брой седмици, PATHS пъти;
     * вътре в седмицата сделките остават в реда си (така се пазят лошите дни и седмици заедно). Връща спада в R, под който са 95% от пътищата.
     */
    internal fun shuffled(deals: List<Deal>, from: Long, to: Long): Double {
        val first = monday(from)
        val weeks = (ChronoUnit.WEEKS.between(first, monday(to)) + 1).toInt().coerceAtLeast(1)
        val byWeek = deals.groupBy { ChronoUnit.WEEKS.between(first, monday(it.exit)).toInt().coerceIn(0, weeks - 1) }
        // За всяка седмица: сбор, най-високата и най-ниската точка от началото ѝ и най-големият спад вътре в нея.
        val sum = DoubleArray(weeks)
        val high = DoubleArray(weeks)
        val low = DoubleArray(weeks)
        val inner = DoubleArray(weeks)
        for ((w, list) in byWeek) {
            var eq = 0.0
            var pk = 0.0
            for (d in list) {
                eq += d.r
                pk = max(pk, eq)
                high[w] = max(high[w], eq)
                low[w] = min(low[w], eq)
                inner[w] = max(inner[w], pk - eq)
            }
            sum[w] = eq
        }
        val rnd = java.util.Random(SEED)
        val worst = DoubleArray(PATHS)
        for (p in 0 until PATHS) {
            var eq = 0.0
            var pk = 0.0
            var dd = 0.0
            repeat(weeks) {
                val w = rnd.nextInt(weeks)
                dd = max(dd, max(inner[w], pk - (eq + low[w])))
                pk = max(pk, eq + high[w])
                eq += sum[w]
            }
            worst[p] = dd
        }
        worst.sort()
        return worst[min(PATHS - 1, (LEVEL * PATHS).toInt())]
    }

    /** Пълните месеци между from и to (по София). */
    private fun fullMonths(from: Long, to: Long): List<YearMonth> {
        val start = day(from).let { d -> YearMonth.from(d).let { if (d.dayOfMonth == 1) it else it.plusMonths(1) } }
        val end = day(to).let { d -> YearMonth.from(d).let { if (d.plusDays(1).monthValue != d.monthValue) it else it.minusMonths(1) } }
        val out = ArrayList<YearMonth>()
        var m = start
        while (!m.isAfter(end)) { out += m; m = m.plusMonths(1) }
        return out
    }

    /** Наборът в месеците, когато всеки от честите му инструменти е падал и растял (по затварянето в края на месеца от каталога). */
    private fun moves(catalog: Catalog, deals: List<Deal>, byMonth: Map<YearMonth, Double>, full: List<YearMonth>): List<Moves> =
        deals.groupingBy { it.pair }.eachCount().entries.sortedByDescending { it.value }
            .filter { it.value.toDouble() / deals.size >= DOMINANT }
            .mapNotNull { moves(catalog, it.key, it.value.toDouble() / deals.size, byMonth, full) }

    private fun moves(catalog: Catalog, pair: String, share: Double, byMonth: Map<YearMonth, Double>, full: List<YearMonth>): Moves? {
        val closes = catalog.months[pair]?.mapNotNull { row ->
            val ym = row.getOrNull(0)?.toInt() ?: return@mapNotNull null
            val close = row.getOrNull(1) ?: return@mapNotNull null
            YearMonth.of(ym / 100, ym % 100) to close
        }?.toMap() ?: return null
        val change = full.mapNotNull { m ->
            val now = closes[m] ?: return@mapNotNull null
            val before = closes[m.minusMonths(1)]?.takeIf { it > 0 } ?: return@mapNotNull null
            m to (now / before - 1)
        }
        if (change.isEmpty()) return null
        val down = change.filter { it.second < 0 }.map { it.first }
        val up = change.filter { it.second >= 0 }.map { it.first }
        fun avg(ms: List<YearMonth>) = if (ms.isEmpty()) 0.0 else ms.sumOf { byMonth[it] ?: 0.0 } / ms.size
        val worst = change.minBy { it.second }
        return Moves(pair, share, down.size, avg(down), up.size, avg(up), worst.first.takeIf { worst.second < 0 }, worst.second, byMonth[worst.first] ?: 0.0)
    }

    /** „1,5“ R без знак, с до два знака. */
    fun r(v: Double): String = Speech.r(Math.round(abs(v) * 10) / 10.0)
}
