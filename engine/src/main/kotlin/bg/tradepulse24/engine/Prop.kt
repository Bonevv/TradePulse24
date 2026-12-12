package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Ръчна поправка на баланса (синхронизиране с платформата, комисиони, суапове, депозит/теглене при лична сметка). */
@Serializable
data class PropAdjust(val at: Long, val amount: Double, val note: String = "")

/** Теглене: gross — колко се маха от сметката (печалбата), received — колко получаваш ти (след дела на фирмата). */
@Serializable
data class PropPayout(val at: Long, val gross: Double, val received: Double, val note: String = "")

@Serializable
data class PropEvent(val at: Long, val text: String)

/**
 * Моя сметка: prop (с правила на фирма), лична или на хартия (за упражнение). Брокерът не се пипа — балансът се смята
 * от отбелязаните сделки плюс ръчните поправки. Колкото по-редовно синхронизираш с платформата, толкова по-точно.
 */
@Serializable
data class PropAccount(
    val id: String,
    val name: String,
    /** prop, personal или paper (на хартия: само за упражнение, не е истински пари) */
    val kind: String = "prop",
    /** Копие на правилата към деня на покупката (може да се редактира). null при лична сметка. */
    val rules: PropRules? = null,
    /** Начален размер на сметката (за prop — размерът на програмата; за лична и на хартия — началният баланс). */
    val size: Double,
    val currency: String = "USD",
    /** 1..фазите на изпитанието; 0 = финансирана сметка. */
    val stage: Int = 1,
    val boughtAt: Long,
    /** Начало на текущата фаза или цикъл (след фаза, скалиране или нова сметка балансът започва отначало). */
    val stageStart: Long,
    val fundedAt: Long? = null,
    val scaledAt: Long? = null,
    /** Платена такса (и други такси — нулиране, добавки). */
    val fee: Double = 0.0,
    val extraFees: Double = 0.0,
    val refunded: Double = 0.0,
    val payoutOption: String = "",
    val platform: String = "",
    /** Риск на сделка в % от размера (prop) или от баланса (лична и на хартия). null — по „Моите правила“. */
    val riskPct: Double? = null,
    /** Резерв от лимитите в %, който приложението не позволява да се ползва. */
    val bufferPct: Double = 15.0,
    /** Старо (до версия 5): личният стоп вече е в „Моите правила“ — прехвърля се при първото пускане (Migrate). */
    val stopLosses: Int = 0,
    val stopDayPct: Double = 0.0,
    val adjustments: List<PropAdjust> = emptyList(),
    val payouts: List<PropPayout> = emptyList(),
    /** Equity при нулирането на деня (ден → стойност; −1 = неизвестно) — за правилата „по-голямото от баланс и equity“. */
    val snaps: Map<String, Double> = emptyMap(),
    /** Последната видяна equity и кога — за оценка на equity в полунощ. */
    val lastEquity: Double = 0.0,
    val lastEquityAt: Long = 0,
    /** Днешното дъно, въведено от таблото на фирмата (ден → стойност) — с него сметката е точна. */
    val dayFloors: Map<String, Double> = emptyMap(),
    val history: List<PropEvent> = emptyList(),
    /** active, failed (загубена), closed (приключена) */
    val status: String = "active",
    val rulesCheckedAt: Long = 0,
    val note: String = "",
) {
    val prop: Boolean get() = kind == "prop" && rules != null
    val paper: Boolean get() = kind == "paper"
    val active: Boolean get() = status == "active"
    val funded: Boolean get() = stage == 0
    fun stageName(): String = when {
        paper -> "на хартия"
        !prop -> "лична сметка"
        stage == 0 -> "финансирана"
        (rules?.phases ?: 1) == 1 -> "изпитание"
        else -> "фаза $stage от ${rules?.phases}"
    }
}

/** version — до коя версия са прехвърлени данните (Migrate). */
@Serializable
data class AccountBook(val accounts: List<PropAccount> = emptyList(), val mainId: String? = null, val version: Int = 0) {
    fun get(id: String?): PropAccount? = accounts.firstOrNull { it.id == id }
    val active: List<PropAccount> get() = accounts.filter { it.active }

    /** Основната сметка (★): за нея е лотът в изречението при сигнала, в известията и в гласа. Ако не е избрана — първата лична, prop, на хартия. */
    val main: PropAccount? get() = get(mainId)?.takeIf { it.active } ?: active.firstOrNull { it.kind == "personal" } ?: active.firstOrNull { it.prop } ?: active.firstOrNull()
}

/** Постоянство: най-добрият ден спрямо печалбата. */
data class Consistency(val pct: Double, val kind: String, val best: Double, val total: Double, val ratio: Double?, val required: Double, val ok: Boolean)

data class PayoutInfo(
    val option: PayoutOption,
    /** Кога може да се поиска (null — след първата сделка или при изпълнени условия). */
    val dueAt: Long?,
    val ready: Boolean,
    /** Колко ще се махне от сметката и колко приблизително ще получиш. */
    val gross: Double,
    val amount: Double,
    val split: Double,
    val min: Double,
    val missing: List<String>,
)

data class ScalingInfo(val eligible: Boolean, val text: String, val nextSize: Double?, val split: Double?, val steps: List<Pair<String, Boolean>>)

/** Обобщение на сметка в момента: баланс, дъна, колко остава, цел, дни, теглене, скалиране. */
data class PropStatus(
    val account: PropAccount,
    val size: Double,
    val balance: Double,
    /** null — няма цена за някоя отворена сделка. */
    val equity: Double?,
    val floating: Double,
    val dayStartBalance: Double,
    val dailyLimit: Double?,
    val dailyFloor: Double?,
    /** Дъното е въведено от таблото на фирмата (точно), а не сметнато. */
    val dailyFloorManual: Boolean,
    /** Дневното дъно е приблизително (equity в полунощ не е известно). */
    val dailyApprox: Boolean,
    val maxLimit: Double?,
    val maxFloor: Double?,
    val dailyRoom: Double?,
    val maxRoom: Double?,
    /** Колко още може да се загуби днес и общо, след резерва и ако всички отворени сделки ударят стоп. */
    val dailySafe: Double?,
    val maxSafe: Double?,
    /** Сума на загубите до стоповете на отворените сделки (положително число). */
    val openRisk: Double,
    /** Equity, ако всички отворени сделки ударят стоп. */
    val afterStops: Double,
    val noStop: Int,
    val open: Int,
    val target: Double?,
    val profit: Double,
    val days: Int,
    val minDays: Int,
    val consistency: Consistency?,
    val today: Double,
    /** Губещите сделки днес във всички сметки от същия вид (истински или на хартия); един сигнал в няколко сметки е една загуба. */
    val lossesToday: Int,
    /** Резултатът от понеделник (с отворените сделки) и колко още може да се загуби тази седмица по „Моите правила“. */
    val week: Double,
    val weekSafe: Double?,
    /** Дневното „колко още“ идва от личния стоп, а не от лимита на фирмата. */
    val dailyMine: Boolean,
    /** Върхът на баланса, спадът от него в % и дали рискът е наполовина заради спада. */
    val peak: Double,
    val drawdownPct: Double,
    val halved: Boolean,
    /** Рискът на сделка сега (%): на сметката или по правилата, наполовина при спад. */
    val riskPct: Double,
    /** Дневният или седмичният стоп по „Моите правила“ е достигнат. */
    val personalStop: MyStop?,
    val rules: MyRules,
    val payout: PayoutInfo?,
    val inactiveAt: Long?,
    val scaling: ScalingInfo?,
    val resetAt: Long,
    /** ok, warn, danger, breach, paused, passed, closed */
    val state: String,
    val notes: List<String>,
) {
    val currency: String get() = account.currency
    val reachedTarget: Boolean get() = target != null && profit >= target
    /** От какво е рискът на сделка: prop — от размера на сметката, лична и на хартия — от баланса. */
    val base: Double get() = if (account.prop) account.size else balance
}

data class GuardIssue(
    /** stop — не влизай; warn — внимание; info — за сведение. */
    val level: String,
    val text: String,
    /** news — заради важна новина (изчакай, а не „не“); contract — липсва договорът на индекс или петрол. */
    val code: String = "",
)

data class GuardResult(val account: PropAccount, val sizing: Sizing?, val allowed: Double, val issues: List<GuardIssue>) {
    val blocked: Boolean get() = issues.any { it.level == "stop" }
    val lots: Double get() = if (blocked || sizing == null || sizing.tooSmall) 0.0 else sizing.lots
    /** Пречи само пауза за новина — лотът по правилата важи след нея. */
    val newsOnly: Boolean get() = blocked && issues.filter { it.level == "stop" }.all { it.code == "news" }
    /** Лотът по правилата; при пауза за новина — този след нея (0 — не може). */
    val ruleLots: Double get() = if (newsOnly && sizing != null && !sizing.tooSmall) sizing.lots else lots
}

/** Риск по валута: колко се губи, ако валутата поскъпне или поевтинее и всички стопове ударят. */
data class Exposure(val currency: String, val ifRises: Double, val ifFalls: Double, val risesPct: Double?, val fallsPct: Double?, val trades: Int)

object Prop {
    fun load(file: File): AccountBook = runCatching { JSON.decodeFromString(AccountBook.serializer(), file.readText()) }.getOrDefault(AccountBook())
    fun save(file: File, book: AccountBook) = writeAtomic(file, JSON.encodeToString(AccountBook.serializer(), book))

    fun zone(a: PropAccount): ZoneId = runCatching { ZoneId.of(a.rules?.zone ?: "Europe/Sofia") }.getOrDefault(MarketTime.SOFIA)
    private fun date(t: Long, z: ZoneId): LocalDate = Instant.ofEpochSecond(t).atZone(z).toLocalDate()
    fun dayStart(t: Long, z: ZoneId): Long = date(t, z).atStartOfDay(z).toEpochSecond()
    fun dayKey(t: Long, z: ZoneId): String = date(t, z).toString()
    /** Понеделникът на седмицата (за седмичния стоп и прегледа). */
    fun weekKey(t: Long, z: ZoneId): String = date(t, z).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    fun weekStart(t: Long, z: ZoneId): Long = date(t, z).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(z).toEpochSecond()

    /** „1 500 $“ — с неделими интервали (U+00A0): сумата не се разделя на два реда. */
    fun money(v: Double?, cur: String): String {
        if (v == null) return "—"
        val sign = if (v < 0) "−" else ""
        val a = abs(v)
        val text = if (a >= 100) String.format(java.util.Locale.US, "%,d", Math.round(a)).replace(',', '\u00A0') else Speech.r(a)
        return sign + text + "\u00A0" + when (cur) { "USD" -> "$"; "EUR" -> "€"; else -> cur }
    }

    /** „0,25%“, „1,5%“, „4%“: под 1% — до два знака (иначе рискът 0,25% би излязъл „0,3%“), от 1% нагоре — до един. */
    fun pct(v: Double?): String = if (v == null) "—" else Speech.r(if (abs(v) < 1) Math.round(v * 100) / 100.0 else Math.round(v * 10) / 10.0) + "%"

    // ——— Действия със сметката ———

    /** Нова сметка: с правила — prop; без — лична или на хартия (paper). Рискът е по „Моите правила“, докато не се смени в „Още“. */
    fun create(id: String, name: String, rules: PropRules?, size: Double, currency: String, stage: Int, boughtAt: Long, fee: Double, payoutOption: String, now: Long,
               paper: Boolean = false): PropAccount {
        val what = rules?.let { "${it.firmName} · ${it.name}" } ?: if (paper) "на хартия" else "лична"
        return PropAccount(id, name.ifBlank { rules?.let { "${it.firmName} ${it.name}" } ?: if (paper) "На хартия" else "Лична сметка" },
            if (rules != null) "prop" else if (paper) "paper" else "personal", rules, size, currency,
            if (rules == null) 0 else stage, boughtAt, now, fundedAt = if (rules != null && stage == 0) now else null, fee = fee,
            payoutOption = payoutOption.ifEmpty { rules?.payoutOptions?.firstOrNull()?.id.orEmpty() }, rulesCheckedAt = now,
            history = listOf(PropEvent(now, "Добавена: $what · ${money(size, currency)}")))
    }

    /** Минах фаза: следващата фаза или финансирана сметка — балансът започва отначало. */
    fun passPhase(a: PropAccount, now: Long): PropAccount {
        val phases = a.rules?.phases ?: return a
        val next = if (a.stage in 1 until phases) a.stage + 1 else 0
        return a.copy(stage = next, stageStart = now, fundedAt = if (next == 0) now else a.fundedAt, snaps = emptyMap(), dayFloors = emptyMap(), lastEquity = 0.0, lastEquityAt = 0,
            history = a.history + PropEvent(now, if (next == 0) "Мина изпитанието — финансирана сметка" else "Мина към фаза $next"))
    }

    /** Скалиране: нов размер; сметката започва нов цикъл (така правят фирмите). */
    fun scale(a: PropAccount, newSize: Double, now: Long): PropAccount =
        a.copy(size = newSize, stageStart = now, scaledAt = now, snaps = emptyMap(), dayFloors = emptyMap(), lastEquity = 0.0, lastEquityAt = 0,
            history = a.history + PropEvent(now, "Скалирана: ${money(a.size, a.currency)} → ${money(newSize, a.currency)}"))

    fun payout(a: PropAccount, gross: Double, received: Double, now: Long, note: String = ""): PropAccount =
        a.copy(payouts = a.payouts + PropPayout(now, gross, received, note), history = a.history + PropEvent(now, "Теглене: ${money(gross, a.currency)} от сметката, получени ${money(received, a.currency)}"))

    /** Синхронизиране: въвеждаш баланса от платформата (без отворените сделки) — разликата се записва като поправка. */
    fun sync(a: PropAccount, book: TradeBook, actual: Double, now: Long): PropAccount {
        val diff = actual - balance(a, book, now)
        if (abs(diff) < 0.005) return a.copy(history = a.history + PropEvent(now, "Синхронизирана: балансът съвпада"))
        return a.copy(adjustments = a.adjustments + PropAdjust(now, diff, "Синхронизиране с платформата"),
            history = a.history + PropEvent(now, "Синхронизирана: поправка ${money(diff, a.currency)}"))
    }

    fun setDayFloor(a: PropAccount, floor: Double?, now: Long): PropAccount {
        val key = dayKey(now, zone(a))
        return a.copy(dayFloors = (if (floor == null) a.dayFloors - key else a.dayFloors + (key to floor)).toSortedMap().entries.toList().takeLast(10).associate { it.key to it.value })
    }

    fun fail(a: PropAccount, now: Long) = a.copy(status = "failed", history = a.history + PropEvent(now, "Сметката е загубена"))
    fun close(a: PropAccount, now: Long) = a.copy(status = "closed", history = a.history + PropEvent(now, "Сметката е приключена"))
    fun reopen(a: PropAccount, now: Long) = a.copy(status = "active", history = a.history + PropEvent(now, "Сметката е активна отново"))

    // ——— Сметки ———

    /**
     * Сделките на сметката: на хартия — само хартиените, на истинска — само истинските. Вторите са реализираните части по реда на затварянето:
     * частично затворените (и на още отворени сделки) влизат в баланса в деня, в който са затворени.
     */
    private fun trades(a: PropAccount, book: TradeBook): Pair<List<MyTrade>, List<MyTrade>> {
        val mine = { t: MyTrade -> t.account == a.id && t.paper == a.paper }
        return book.open.filter(mine) to (book.open.filter(mine) + book.closed.filter(mine)).flatMap { it.pieces() }
    }

    /** Промяна по баланса: затворена сделка (trade) или поправка / теглене. */
    private data class Move(val at: Long, val amount: Double, val trade: Boolean)

    /** Промените по баланса от началото на фазата: затворени сделки, поправки, тегления. */
    private fun ledger(a: PropAccount, closed: List<MyTrade>): List<Move> =
        (closed.filter { (it.closedAt ?: 0) >= a.stageStart }.map { Move(it.closedAt ?: 0, it.money ?: 0.0, true) } +
            a.adjustments.filter { it.at >= a.stageStart }.map { Move(it.at, it.amount, false) } +
            a.payouts.filter { it.at >= a.stageStart }.map { Move(it.at, -it.gross, false) }).sortedBy { it.at }

    private fun balanceAt(a: PropAccount, ledger: List<Move>, t: Long): Double = a.size + ledger.filter { it.at < t }.sumOf { it.amount }

    /**
     * Спадът от върха на баланса (връх, спад в %, рискът наполовина ли е). Поправките и тегленията местят и върха — не са спад.
     * Рискът става наполовина при спад ≥ limit % и се връща чак когато спадът падне до половината — така не скача около прага.
     */
    private fun drawdown(a: PropAccount, ledger: List<Move>, limit: Double): Triple<Double, Double, Boolean> {
        var bal = a.size
        var peak = a.size
        var pct = 0.0
        var halved = false
        for (m in ledger) {
            bal += m.amount
            if (m.trade) peak = max(peak, bal) else peak += m.amount
            pct = if (peak > 0) max(0.0, (peak - bal) / peak * 100) else 0.0
            if (limit > 0) { if (pct >= limit - 1e-9) halved = true else if (pct <= limit / 2 + 1e-9) halved = false }
        }
        return Triple(peak, pct, halved)
    }

    fun balance(a: PropAccount, book: TradeBook, now: Long): Double = balanceAt(a, ledger(a, trades(a, book).second), now + 1)

    /** Нетният резултат по дни (по затворените сделки), в часовата зона на фирмата. */
    private fun days(closed: List<MyTrade>, from: Long, z: ZoneId): Map<String, Double> =
        closed.filter { (it.closedAt ?: 0) >= from }.groupBy { dayKey(it.closedAt ?: 0, z) }.mapValues { (_, l) -> l.sumOf { it.money ?: 0.0 } }

    fun consistency(pct: Double, kind: String, closed: List<MyTrade>, from: Long, z: ZoneId): Consistency {
        val byDay = days(closed, from, z)
        val best = byDay.values.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val total = when (kind) {
            "positive_days" -> byDay.values.filter { it > 0 }.sum()
            "winning_trades" -> closed.filter { (it.closedAt ?: 0) >= from }.mapNotNull { it.money }.filter { it > 0 }.sum()
            else -> byDay.values.sum()
        }
        val ratio = if (total > 0) best / total else null
        return Consistency(pct, kind, best, total, ratio, best / (pct / 100), total > 0 && ratio != null && ratio <= pct / 100 + 1e-9)
    }

    private fun addDays(t: Long, n: Int, business: Boolean, z: ZoneId): Long {
        if (!business) return t + n * 86_400L
        var d = Instant.ofEpochSecond(t).atZone(z)
        var left = n
        while (left > 0) {
            d = d.plusDays(1)
            if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) left--
        }
        return d.toEpochSecond()
    }

    private fun months(from: Long, now: Long, z: ZoneId): Long = ChronoUnit.MONTHS.between(date(from, z), date(now, z))

    /** rules — „Моите правила“ (Настройки): личният дневен и седмичен стоп, рискът на сделка и намаляването му при спад. */
    fun status(a: PropAccount, book: TradeBook, quotes: Map<String, Quote>, now: Long, rules: MyRules): PropStatus {
        val r = a.rules
        val z = zone(a)
        val (open, closed) = trades(a, book)
        val price = { p: String -> quotes[p]?.price }
        val ledger = ledger(a, closed)
        val balance = balanceAt(a, ledger, now + 1)
        val notes = ArrayList<String>()

        // Плаваща печалба/загуба и загубата до стоповете
        var floating = 0.0
        var unknown = 0
        var afterStops = balance
        var openRisk = 0.0
        var noStop = 0
        for (t in open) {
            val q = price(t.pair)
            val f = q?.let { MyTrades.pnl(t, it, price).money }
            if (f == null) unknown++ else floating += f
            val s = t.stop?.let { MyTrades.pnl(t, it, price).money }
            if (t.stop == null || s == null) { noStop++; afterStops += f ?: 0.0 } else { afterStops += s; openRisk += max(0.0, -s) }
        }
        val equity = if (unknown == 0) balance + floating else null
        // Без пари: няма цена, курс или (при индекс и петрол) договор от брокера.
        if (unknown > 0) notes.add("Без сума за $unknown отворени сделки (няма цена, курс или договор от брокера) — equity не е известно.")
        val stopless = open.count { it.stop == null }
        if (stopless > 0) notes.add("$stopless отворени сделки без стоп — най-лошият случай не е известен.")
        if (noStop > stopless) notes.add("${noStop - stopless} отворени сделки без сума до стопа (няма курс или договор от брокера) — най-лошият случай не е известен.")
        val missingMoney = closed.count { (it.closedAt ?: 0) >= a.stageStart && it.money == null }
        if (missingMoney > 0) notes.add("$missingMoney затворени сделки без сума (липсваше курс) — синхронизирай баланса.")

        val ds = dayStart(now, z)
        val key = dayKey(now, z)
        val resetAt = date(now, z).plusDays(1).atStartOfDay(z).toEpochSecond()
        val dayStartBal = balanceAt(a, ledger, ds)
        val today = (equity ?: balance) - dayStartBal
        val lossesToday = book.closed.filter { (it.closedAt ?: 0) >= ds && it.paper == a.paper && (it.money ?: it.r ?: 0.0) < 0 }.map { it.signalId }.distinct().size
        val weekStartBal = balanceAt(a, ledger, weekStart(now, z))
        val week = (equity ?: balance) - weekStartBal
        // Личните стопове: % от размера при prop, от баланса в началото на деня / седмицата при другите.
        val myDay = if (rules.dayPct > 0) (if (a.prop) a.size else dayStartBal) * rules.dayPct / 100 else null
        val myWeek = if (rules.weekPct > 0) (if (a.prop) a.size else weekStartBal) * rules.weekPct / 100 else null

        var dailyLimit: Double? = null
        var dailyFloor: Double? = null
        var maxLimit: Double? = null
        var maxFloor: Double? = null
        var approx = false
        val manual = a.dayFloors[key]
        if (r != null) {
            val dPct = r.daily(a.size)
            if (r.dailyBase == "day_high") {
                val snap = a.snaps[key]
                approx = snap == null || snap < 0
                val base = max(dayStartBal, snap?.takeIf { it > 0 } ?: dayStartBal)
                dailyLimit = base * dPct / 100
                dailyFloor = base - dailyLimit
            } else {
                dailyLimit = a.size * dPct / 100
                dailyFloor = dayStartBal - dailyLimit
            }
            if (manual != null) { dailyFloor = manual; approx = false }
            else if (approx && hadOpenAt(open, closed, ds)) notes.add("Equity в полунощ не е известно — дневното дъно е по баланса. Въведи го от таблото на фирмата за точност.")
            else approx = false
            maxLimit = a.size * r.max(a.size) / 100
            maxFloor = when (r.maxType) {
                "eod_trailing", "trail_lock" -> {
                    val from = if (r.resetsAfterPayout) max(a.stageStart, a.payouts.filter { it.at >= a.stageStart }.maxOfOrNull { it.at } ?: 0) else a.stageStart
                    var high = a.size
                    var d = date(from, z).plusDays(1)
                    val end = date(now, z)
                    while (!d.isAfter(end)) { high = max(high, balanceAt(a, ledger, d.atStartOfDay(z).toEpochSecond())); d = d.plusDays(1) }
                    if (r.maxType == "trail_lock") min(high - maxLimit, a.size) else high - maxLimit
                }
                else -> a.size - maxLimit
            }
        } else if (myDay != null) {
            dailyLimit = myDay
            dailyFloor = dayStartBal - myDay
        }
        val eq = equity ?: (balance + floating)
        val dailyRoom = dailyFloor?.let { eq - it }
        val maxRoom = maxFloor?.let { eq - it }
        val buffer = a.bufferPct / 100
        // Колко още днес: по-малкото от лимита на фирмата (с резерв) и личния дневен стоп.
        val firmSafe = if (r != null) dailyFloor?.let { afterStops - it - (dailyLimit ?: 0.0) * buffer } else null
        val mySafe = myDay?.let { afterStops - (dayStartBal - it) }
        val dailySafe = listOfNotNull(firmSafe, mySafe).minOrNull()
        val dailyMine = mySafe != null && (firmSafe == null || mySafe < firmSafe)
        val weekSafe = myWeek?.let { afterStops - (weekStartBal - it) }
        val maxSafe = maxFloor?.let { afterStops - it - (maxLimit ?: 0.0) * buffer }
        val (peak, drawdownPct, halved) = drawdown(a, ledger.filter { it.at <= now }, rules.drawdownPct)
        val fullRisk = a.riskPct ?: rules.riskPct
        val riskPct = if (halved) fullRisk / 2 else fullRisk

        // Цел, дни, постоянство
        val target = r?.target(a.stage)?.let { a.size * it / 100 }
        val profit = balance - a.size
        val minDays = if (r != null && a.stage >= 1) r.minDays else 0
        val tradeDays = if (r?.minDaysKind == "profit") days(closed, a.stageStart, z).values.count { it >= a.size * r.profitDayPct / 100 - 1e-9 }
            else (open + closed).filter { it.openedAt >= a.stageStart }.map { dayKey(it.openedAt, z) }.distinct().size
        val lastPay = a.payouts.filter { it.at >= a.stageStart }.maxOfOrNull { it.at }
        val periodFrom = if (a.funded) max(a.stageStart, lastPay ?: 0) else a.stageStart
        val consistency = r?.consistencyPct?.takeIf { r.consistencyIn == "all" || a.funded }?.let { pct ->
            val legacy = r.legacyConsistencyBefore?.let { runCatching { date(a.boughtAt, z).isBefore(LocalDate.parse(it)) }.getOrDefault(false) } ?: false
            consistency(pct, if (legacy) r.legacyConsistencyKind ?: r.consistencyKind else r.consistencyKind, closed, periodFrom, z)
        }

        // Личен дневен и седмичен стоп
        val personal = when {
            rules.dayLosses > 0 && lossesToday >= rules.dayLosses ->
                MyStop("losses", "Днес имаш $lossesToday губещи сделки${if (a.paper) " на хартия" else ""} — правилото ти е да спреш след ${rules.dayLosses}. Спри за днес.")
            myDay != null && today <= -myDay + 0.005 -> MyStop("day", "Днес си на ${money(today, a.currency)} — дневният ти стоп е −${pct(rules.dayPct)}. Спри за днес.")
            myWeek != null && week <= -myWeek + 0.005 -> MyStop("week", "Тази седмица си на ${money(week, a.currency)} — седмичният ти стоп е −${pct(rules.weekPct)}. Спри до понеделник.")
            else -> null
        }

        val payout = if (r != null && a.funded) payoutInfo(a, r, open, closed, balance, consistency, now, z) else null
        val inactivityDays = if (r == null) 0 else if (a.funded && r.fundedInactivityDays > 0) r.fundedInactivityDays else r.inactivityDays
        val lastOpen = (open + closed).filter { it.openedAt >= a.stageStart }.maxOfOrNull { it.openedAt }
        val inactiveAt = if (inactivityDays > 0) max(lastOpen ?: a.stageStart, a.stageStart) + inactivityDays * 86_400L else null
        val scaling = if (r != null && a.funded) scalingInfo(a, r, closed, balance, now, z) else null

        val state = when {
            !a.active -> "closed"
            equity != null && dailyFloor != null && equity < dailyFloor && r?.dailyPause == true && (maxFloor == null || equity >= maxFloor) -> "paused"
            equity != null && ((dailyFloor != null && equity < dailyFloor && r != null) || (maxFloor != null && equity < maxFloor)) -> "breach"
            (firmSafe != null && firmSafe <= 0) || (maxSafe != null && maxSafe <= 0) -> "danger"
            personal != null || noStop > 0 || unknown > 0 || (mySafe != null && mySafe <= 0) || (weekSafe != null && weekSafe <= 0) ||
                (dailyRoom != null && dailyLimit != null && dailyRoom < dailyLimit * 0.5) -> "warn"
            target != null && profit >= target && tradeDays >= minDays && (consistency?.ok ?: true) -> "passed"
            else -> "ok"
        }
        if (state == "breach") notes.add(0, "Equity е под дъното — вероятно нарушение. Провери веднага в платформата.")
        if (state == "paused") notes.add(0, "Дневната пауза е ударена: сметката е спряна до ${MarketTime.label(resetAt, now)} (не е нарушение).")
        return PropStatus(a, a.size, balance, equity, floating, dayStartBal, dailyLimit, dailyFloor, manual != null, approx, maxLimit, maxFloor, dailyRoom, maxRoom,
            dailySafe, maxSafe, openRisk, afterStops, noStop, open.size, target, profit, tradeDays, minDays, consistency, today, lossesToday,
            week, weekSafe, dailyMine, peak, drawdownPct, halved, riskPct, personal, rules, payout, inactiveAt, scaling, resetAt, state, notes)
    }

    private fun hadOpenAt(open: List<MyTrade>, closed: List<MyTrade>, t: Long) =
        open.any { it.openedAt < t } || closed.any { it.openedAt < t && (it.closedAt ?: 0) >= t }

    private fun split(a: PropAccount, r: PropRules, option: PayoutOption): Double {
        val s = r.scaling
        if (s.kind == "milestone") s.levels.indexOfFirst { abs(it - a.size) < 1 }.takeIf { it >= 0 }?.let { s.levelSplits.getOrNull(it) }?.let { return it }
        if (a.scaledAt != null && s.splitAfter != null) return max(option.split, s.splitAfter)
        return option.split
    }

    private fun payoutInfo(a: PropAccount, r: PropRules, open: List<MyTrade>, closed: List<MyTrade>, balance: Double, cons: Consistency?, now: Long, z: ZoneId): PayoutInfo? {
        val o = r.option(a.payoutOption) ?: return null
        val lastPay = a.payouts.filter { it.at >= a.stageStart }.maxOfOrNull { it.at }
        val from = lastPay ?: a.stageStart
        val firstTrade = (open + closed).filter { it.openedAt >= a.stageStart }.minOfOrNull { it.openedAt }
        val missing = ArrayList<String>()
        val due = when {
            o.firstDays == 0 && o.everyDays == 0 -> null
            lastPay != null -> addDays(lastPay, o.everyDays, o.businessDays, z)
            o.from == "funded" -> addDays(a.stageStart, o.firstDays, o.businessDays, z)
            firstTrade != null -> addDays(firstTrade, o.firstDays, o.businessDays, z)
            else -> { missing.add("Броенето започва от първата сделка."); null }
        }
        if (due != null && due > now) missing.add("От ${MarketTime.label(due, now)}.")
        val gross = max(0.0, balance - a.size)
        if (gross <= 0) missing.add("Няма печалба за теглене.")
        val byDay = days(closed, from, z)
        if (o.profitableDays > 0) {
            val n = byDay.values.count { it >= a.size * o.profitableDayPct / 100 - 1e-9 }
            if (n < o.profitableDays) missing.add("Печеливши дни (≥ ${pct(o.profitableDayPct)}): $n от ${o.profitableDays}.")
        }
        if (r.minDaysKind == "profit" && r.minDays > 0) {
            val n = byDay.values.count { it >= a.size * r.profitDayPct / 100 - 1e-9 }
            if (n < r.minDays) missing.add("Печеливши дни (≥ ${pct(r.profitDayPct)}) в цикъла: $n от ${r.minDays}.")
        }
        o.minGrowthPct?.let { if (gross < a.size * it / 100) missing.add("Ръст ${pct(gross / a.size * 100)} от нужните ${pct(it)}.") }
        o.consistencyPct?.let { p ->
            val c = consistency(p, "total", closed, from, z)
            if (!c.ok) missing.add("Най-добрият ден е ${pct((c.ratio ?: 1.0) * 100)} от печалбата (до ${pct(p)}) — нужни ${money(c.required, a.currency)} общо.")
        }
        if (cons != null && !cons.ok && cons.total > 0) missing.add("Постоянство: най-добрият ден е ${pct((cons.ratio ?: 1.0) * 100)} (до ${pct(cons.pct)}) — нужни ${money(cons.required, a.currency)}.")
        if (open.isNotEmpty()) missing.add("Затвори отворените сделки преди искането.")
        val split = split(a, r, o)
        val sizeRule = r.forSize(a.size)
        var amount = gross * split / 100
        sizeRule?.payoutCap?.let { amount = min(amount, it) }
        val minimum = sizeRule?.minPayout ?: r.minPayout
        if (gross > 0 && amount < minimum) missing.add("Минимумът е ${money(minimum, a.currency)}.")
        return PayoutInfo(o, due, missing.isEmpty(), gross, amount, split, minimum, missing)
    }

    private fun scalingInfo(a: PropAccount, r: PropRules, closed: List<MyTrade>, balance: Double, now: Long, z: ZoneId): ScalingInfo? {
        val s = r.scaling
        val from = a.scaledAt ?: a.fundedAt ?: a.stageStart
        val cur = a.currency
        fun capped(v: Double) = if (s.cap > 0) min(v, s.cap) else v
        return when (s.kind) {
            "periodic" -> {
                val m = months(from, now, z)
                val profit = closed.filter { (it.closedAt ?: 0) >= from }.sumOf { it.money ?: 0.0 } + a.adjustments.filter { it.at >= from }.sumOf { it.amount }
                val pays = a.payouts.count { it.at >= from }
                val steps = listOf("Месеци: $m от ${s.months}" to (m >= s.months), "Печалба: ${pct(profit / a.size * 100)} от ${pct(s.profitPct)}" to (profit >= a.size * s.profitPct / 100),
                    "Тегления: $pays от ${s.payouts}" to (pays >= s.payouts), "Сметката на печалба" to (balance > a.size))
                val next = capped(a.size * (1 + s.boostPct / 100))
                ScalingInfo(steps.all { it.second } && next > a.size, steps.joinToString(" · ") { it.first }, next, s.splitAfter, steps)
            }
            "rewards" -> {
                val m = months(from, now, z)
                val good = a.payouts.count { it.at >= from && it.gross >= a.size * s.perPayoutPct / 100 - 1e-9 }
                val steps = listOf("Тегления с ≥ ${pct(s.perPayoutPct)}: $good от ${s.payouts}" to (good >= s.payouts), "Месеци: $m от ${s.months}" to (m >= s.months))
                val next = capped(a.size * (1 + s.boostPct / 100))
                ScalingInfo(steps.all { it.second } && next > a.size, steps.joinToString(" · ") { it.first }, next, s.splitAfter, steps)
            }
            "milestone" -> {
                val i = s.levels.indexOfFirst { abs(it - a.size) < 1 }
                val next = s.levels.firstOrNull { it > a.size + 1 }
                val profit = balance - a.size
                val pd = days(closed, a.stageStart, z).values.count { it >= a.size * r.profitDayPct / 100 - 1e-9 }
                val steps = listOf("Печалба: ${pct(profit / a.size * 100)} от ${pct(s.profitPct)}" to (profit >= a.size * s.profitPct / 100 - 1e-9)) +
                    (if (s.profitDays > 0) listOf("Печеливши дни: $pd от ${s.profitDays}" to (pd >= s.profitDays)) else emptyList())
                val nextSplit = next?.let { n -> s.levels.indexOfFirst { abs(it - n) < 1 }.let { s.levelSplits.getOrNull(it) } }
                val text = if (next == null) "Най-горното ниво (${money(a.size, cur)})" else steps.joinToString(" · ") { it.first } + " → ${money(next, cur)}" + (if (i < 0) " (размерът не е в таблицата)" else "")
                ScalingInfo(next != null && steps.all { it.second }, text, next, nextSplit, steps)
            }
            "double" -> {
                val profit = balance - a.size
                val next = capped(a.size * 2)
                val steps = listOf("Печалба: ${pct(profit / a.size * 100)} от ${pct(s.profitPct)}" to (profit >= a.size * s.profitPct / 100 - 1e-9))
                ScalingInfo(steps.all { it.second } && next > a.size, steps.first().first + " → ${money(next, cur)}", next, null, steps)
            }
            else -> null
        }
    }

    /**
     * При всяко обновяване: equity при нулирането на деня (за „по-голямото от баланс и equity“) и последната видяна equity.
     * В полунощ телефонът може да спи — приема се стойност до 1 час преди или след нулирането, иначе денят се отбелязва като неизвестен.
     */
    fun snapshot(a: PropAccount, st: PropStatus, book: TradeBook, now: Long): PropAccount {
        val r = a.rules ?: return a
        if (r.dailyBase != "day_high" || !a.active) return a
        val z = zone(a)
        val key = dayKey(now, z)
        var out = a
        if (key !in a.snaps) {
            val ds = dayStart(now, z)
            val (open, closed) = trades(a, book)
            val value = if (!hadOpenAt(open, closed, ds)) st.dayStartBalance else listOfNotNull(
                a.lastEquity.takeIf { a.lastEquityAt in (ds - 3600) until ds && it > 0 },
                st.equity?.takeIf { now - ds <= 3600 },
            ).maxOrNull() ?: -1.0
            out = out.copy(snaps = (a.snaps + (key to value)).toSortedMap().entries.toList().takeLast(10).associate { it.key to it.value })
        }
        if (st.equity != null) out = out.copy(lastEquity = st.equity, lastEquityAt = now)
        return out
    }

    // ——— Пазач пред „Влязох“ и лот за сметката ———

    private fun newsOn(a: PropAccount): Boolean = a.rules?.let { it.newsMinutes > 0 && (it.newsIn == "all" || (it.newsIn == "funded" && a.funded)) } ?: false

    /** Напомнянето за новина при отворена сделка идва от правилата на фирмата (reminders) — MyTrades.reminders не го повтаря. */
    fun newsCovered(a: PropAccount): Boolean = a.active && a.rules != null && newsOn(a)

    /** Напомнянето за уикенда идва от правилата на фирмата (затваряне преди уикенда). */
    fun weekendCovered(a: PropAccount): Boolean = a.active && a.funded && a.rules?.weekend.let { it == "funded_close" || it == "auto_close" }

    /** Маржин в валутата на сметката (за проверка на ливъриджа), null ако не е известен. spec — договорът на индекс или петрол. */
    fun margin(pair: String, lots: Double, price: Double, leverage: Double, account: String, spec: ContractSpec? = null, quote: (String) -> Double?): Double? {
        val inst = Instruments.get(pair)?.with(spec) ?: return null
        if (leverage <= 0 || !inst.known) return null
        val conv = Risk.conv(inst, account, price, quote) ?: return null
        return lots * inst.contract * price * conv / leverage
    }

    /**
     * Проверка преди вход в една сметка: колко лота (по най-лошия случай — всички стопове ударени) и какво пречи —
     * правилата на фирмата и „Моите правила“ (от st.rules). newsMinutes — личната пауза около важни новини (Настройки).
     * together — всички сметки, в които влизаш със същия сигнал (за правилата за еднакви сделки). book — за риска по валута и маржина.
     * spec — договорът при брокера за индекс или петрол (без него лотът им не се смята).
     */
    fun guard(st: PropStatus, pair: String, dir: Int, entry: Double, stop: Double?, now: Long, events: List<CalendarEvent>, quotes: Map<String, Quote>,
              newsMinutes: Int = 0, together: List<PropAccount> = listOf(st.account), book: TradeBook? = null, spec: ContractSpec? = null): GuardResult {
        val a = st.account
        val r = a.rules
        val my = st.rules
        val cur = a.currency
        val price = { p: String -> quotes[p]?.price }
        val issues = ArrayList<GuardIssue>()
        fun stop(t: String) = issues.add(GuardIssue("stop", t))
        fun warn(t: String) = issues.add(GuardIssue("warn", t))
        fun info(t: String) = issues.add(GuardIssue("info", t))

        if (!a.active) stop("Сметката не е активна.")
        when (st.state) {
            "breach" -> stop("Equity е под дъното — провери сметката в платформата, преди да търгуваш.")
            "paused" -> stop("Дневната пауза е ударена — сметката е спряна до ${MarketTime.label(st.resetAt, now)}.")
        }
        st.personalStop?.let { stop(it.text) }

        // Колко може да се рискува: рискът на сделка, намален от всеки лимит, който е по-близо.
        val base = st.base
        var allowed = base * st.riskPct / 100
        var limitBy: String? = null
        fun cap(left: Double?, why: String) { if (left != null && left < allowed) { allowed = left; limitBy = why } }
        cap(st.dailySafe, if (st.dailyMine) "дневния ти стоп (−${pct(my.dayPct)})" else "дневния лимит на фирмата (с резерв ${pct(a.bufferPct)})")
        cap(st.weekSafe, "седмичния ти стоп (−${pct(my.weekPct)})")
        cap(st.maxSafe, "максималната загуба (с резерв ${pct(a.bufferPct)})")
        if (r?.riskCapPct != null && a.funded) cap(a.size * r.riskCapPct / 100 * (1 - a.bufferPct / 100) - st.openRisk - max(0.0, -st.floating), "лимита за отворен риск ${pct(r.riskCapPct)} на фирмата")
        if (my.openPct > 0) cap(base * my.openPct / 100 - st.openRisk, "общия риск в отворени сделки (до ${pct(my.openPct)})")
        if (my.currencyPct > 0 && book != null && dir != 0) {
            val ex = exposure(book.open.filter { it.account == a.id && it.paper == a.paper }, quotes, null).associateBy { it.currency }
            // Покупка губи, ако базовата валута поевтинее или котираната поскъпне; продажба — обратното. Индекс и петрол — по групата си.
            val worst = Instruments.get(pair)?.legs.orEmpty()
                .map { (c, sign) -> c to ((if (dir * sign > 0) ex[c]?.ifFalls else ex[c]?.ifRises) ?: 0.0) }.maxByOrNull { it.second }
            if (worst != null) cap(base * my.currencyPct / 100 - worst.second, "риска в ${Instruments.asset(worst.first)} (до ${pct(my.currencyPct)})")
        }
        if (st.noStop > 0) warn("Има отворени сделки с неизвестен риск (без стоп, курс или договор) — лотът е сметнат без тях.")
        if (stop == null) {
            if (my.needStop) stop("Без стоп — правилото ти е всяка сделка да има стоп. Без него рискът е неограничен.")
            else warn("Без стоп рискът е неограничен и лотът не може да се сметне — въведи го сам.")
        }
        val sizing = if (stop != null && allowed > 0) Risk.size(pair, entry, stop, allowed, 100.0, cur, spec, price) else null
        val inst = Instruments.get(pair)
        if (inst?.cfd == true && !inst.with(spec).known)
            issues.add(GuardIssue("info", "Въведи „Размер на договора“ на ${inst.name} от брокера — без него не мога да сметна лота и парите.", "contract"))
        if (allowed <= 0) stop("Няма място: ако всички отворени сделки ударят стоп, ще стигнеш ${limitBy ?: "лимита"}.")
        else if (sizing?.tooSmall == true) stop("Дори 0,01 лота рискува ${money(sizing.actualRisk, cur)} — повече от позволените ${money(allowed, cur)} (${limitBy ?: "риск ${pct(st.riskPct)}"}).")
        else if (sizing != null && limitBy != null) info("Лотът е намален заради $limitBy: до ${money(allowed, cur)} риск.")
        if (st.halved) info("Сметката е ${pct(st.drawdownPct)} под върха — рискът е наполовина (${pct(st.riskPct)}), докато спадът не стане до ${pct(my.drawdownPct / 2)}.")

        // Новини
        val high = events.filter { it.high && Impact.touches(pair, it.currency) }
        if (r != null && newsOn(a)) {
            val w = r.newsMinutes * 60L
            val near = high.firstOrNull { abs(it.time - now) <= w }
            if (near != null) issues.add(GuardIssue("stop", "Важна новина ${near.currency} в ${MarketTime.label(near.time, now)} — ${r.firmName} не позволява сделки ±${r.newsMinutes} мин около нея. ${firstSentence(r.newsEffect)}", "news"))
            else high.firstOrNull { it.time in now..(now + max(3600L, r.newsSafeOpenMinutes * 60L)) }?.let { e ->
                if (r.newsSafeOpenMinutes > 0) warn("Важна новина ${e.currency} в ${MarketTime.label(e.time, now)}: сделка, отворена по-малко от ${r.newsSafeOpenMinutes / 60} ч преди нея и затворена в забранения прозорец, губи печалбата си.")
                else warn("Важна новина ${e.currency} в ${MarketTime.label(e.time, now)}: стопът или целта не бива да се изпълнят ±${r.newsMinutes} мин около нея.")
            }
        } else if (r != null && r.newsIn == "funded" && !a.funded && high.any { abs(it.time - now) <= 3600 })
            info("В изпитанието новините са позволени; във финансираната сметка на ${r.firmName} — с ограничения.")
        // Личната пауза около важни новини (ако фирмата вече не е спряла сделката заради същата новина).
        if (issues.none { it.code == "news" }) Impact.guard(pair, events, now, newsMinutes)?.let { g ->
            issues.add(GuardIssue("stop", "Новина ${g.event.currency} ${if (g.before) "след" else "преди"} ${g.minutes} мин (${g.event.titleBg.ifEmpty { g.event.title }}). Твоето правило: без нови сделки ±$newsMinutes мин около важна новина.", "news"))
        }

        // Уикенд
        val ny = Instant.ofEpochSecond(now).atZone(MarketTime.NEW_YORK)
        val friday = ny.dayOfWeek == DayOfWeek.FRIDAY && ny.hour >= 11
        if (r != null && a.funded && friday) when (r.weekend) {
            "funded_close" -> warn("Петък е: ${r.firmName} иска позициите във финансираната сметка затворени преди уикенда (пазарът затваря в 00:00 българско време).")
            "auto_close" -> warn("Петък е: ${r.firmName} затваря позициите автоматично преди уикенда.")
        }

        // Постоянство
        st.consistency?.let { c -> if (c.total > 0 && c.ratio != null && c.ratio > c.pct / 100) info("Постоянство: най-добрият ден е ${pct(c.ratio * 100)} от печалбата (до ${pct(c.pct)}). Не е нарушение, но трябва още печалба: общо ${money(c.required, cur)}.") }

        // Цел вече постигната
        if (st.reachedTarget && st.days >= st.minDays && !a.funded) info("Целта е постигната — не е нужно да рискуваш повече в тази фаза.")
        else if (st.reachedTarget && st.days < st.minDays) info("Целта е постигната; остават ${st.minDays - st.days} търговски дни — малка сделка стига за ден.")

        // Ливъридж / маржин (златото и среброто — по ливъриджа за метали; индексите и петролът — по своя, ако фирмата го казва)
        // Сметка, създадена преди версия 7.1, пази копие на правилата без ливъриджа за индексите — тогава от шаблона на програмата.
        val template = r?.let { PropFirms.get(it.program) }
        fun lev(p: String): Double = when (Instruments.get(p)?.kind) {
            AssetKind.METAL -> r?.metalLeverage ?: 0.0
            AssetKind.INDEX -> r?.indexLeverage?.takeIf { it > 0 } ?: template?.indexLeverage ?: 0.0
            AssetKind.OIL -> r?.oilLeverage?.takeIf { it > 0 } ?: template?.oilLeverage ?: 0.0
            else -> r?.fxLeverage ?: 0.0
        }
        val levName = when (inst?.kind) {
            AssetKind.METAL -> Instruments.asset(inst.base)
            AssetKind.INDEX -> "индексите"
            AssetKind.OIL -> "петрола"
            else -> null
        }
        val lev = lev(pair)
        if (sizing != null && !sizing.tooSmall && lev > 0 && st.equity != null && book != null) {
            val need = margin(pair, sizing.lots, entry, lev, cur, spec, price)
            val used = book.open.filter { it.account == a.id && it.paper == a.paper }.sumOf { t ->
                margin(t.pair, t.lots, price(t.pair) ?: t.entry, lev(t.pair), cur, t.spec, price) ?: 0.0
            }
            if (need != null && need + used > st.equity * 0.9)
                warn("Маржин: ${money(need, cur)} за тази сделка + ${money(used, cur)} заети при ливъридж 1:${Speech.r(lev)}${levName?.let { " за $it" } ?: ""} — близо до equity ${money(st.equity, cur)}. Платформата може да откаже лота.")
        } else if (levName != null && r != null && lev <= 0.0 && a.prop) info("Ливъриджът за $levName при ${r.firmName} не е известен — провери маржина в платформата.")

        // Еднакви сделки в няколко сметки
        val ftmo = together.filter { it.rules?.firm == PropFirms.FTMO }
        if (ftmo.size > 1 && ftmo.sumOf { it.size } > 400_000) warn("FTMO: еднакви сделки в сметки над общо 400 000 $ може да доведат до спиране — общо ${money(ftmo.sumOf { it.size }, "USD")}.")
        val fn = together.filter { it.rules?.firm == PropFirms.FUNDEDNEXT }
        if (fn.size > 1 && fn.any { it.funded }) warn("FundedNext забранява копиране, в което участва финансирана сметка. Еднакви ръчни сделки в няколко сметки — неясно, питай поддръжката.")

        if (inst == null) stop("Непознат инструмент.")
        return GuardResult(a, sizing, allowed, issues)
    }

    internal fun firstSentence(text: String): String = text.substringBefore(". ").let { if (it.endsWith(".")) it else "$it." }.takeIf { text.isNotBlank() } ?: ""

    // ——— Напомняния ———

    /** Напомняния за сметката (ключовете съдържат деня — всяко се казва веднъж). */
    fun reminders(st: PropStatus, events: List<CalendarEvent>, book: TradeBook, now: Long, speak: Boolean,
                  covered: (CalendarEvent) -> Boolean = { false }): List<Announcement> {
        val a = st.account
        if (!a.active) return emptyList()
        val r = a.rules
        val z = zone(a)
        val day = dayKey(now, z)
        val cur = a.currency
        val out = ArrayList<Announcement>()
        val paper = if (a.paper) " на хартия" else ""
        fun add(what: String, title: String, body: String, speech: String, voice: Boolean = speak, pair: String? = null, about: List<String> = emptyList()) =
            out.add(Announcement("prop:${a.id}:$what", "prop", now, (if (about.isEmpty()) "" else "${MyNews.MINE} ") + "${a.name} · $title", body, speech, voice, true, pair, about = about))

        when (st.state) {
            "breach" -> add("breach:$day", "под дъното", "Equity ${money(st.equity, cur)} е под дъното. Провери веднага в платформата.", "Внимание. Сметката ${a.name} е под дъното. Провери веднага.")
            "paused" -> add("paused:$day", "дневна пауза", "Сметката е спряна до ${MarketTime.label(st.resetAt, now)}. Не е нарушение.", "Сметката ${a.name} удари дневната пауза. Спри до утре.")
            "danger" -> {
                val firm = if (r != null) st.dailyFloor?.let { st.afterStops - it - (st.dailyLimit ?: 0.0) * a.bufferPct / 100 } else null
                val daily = firm != null && firm <= 0
                add("danger:$day", if (daily) "дневният лимит е близо" else "максималната загуба е близо",
                    "Ако всички отворени сделки ударят стоп, остават ${money(min(firm ?: Double.MAX_VALUE, st.maxSafe ?: Double.MAX_VALUE), cur)} до ${if (daily) "дневното" else "максималното"} дъно (с резерв). Не отваряй нови сделки.",
                    "Сметката ${a.name} е близо до ${if (daily) "дневния лимит" else "максималната загуба"}. Не отваряй нови сделки.")
            }
        }
        // Губещите сделки са общи за всички сметки — едно напомняне, а не по едно за всяка сметка.
        st.personalStop?.let { s ->
            when (s.kind) {
                "losses" -> out.add(Announcement("prop:losses:${if (a.paper) "paper:" else ""}$day", "prop", now, "Дневен стоп$paper", s.text,
                    "Достигна дневния си стоп$paper. Спри за днес.", speak, true))
                "week" -> add("week:${weekKey(now, z)}", "седмичен стоп", s.text, "Седмичният ти стоп за ${a.name} е достигнат. Спри до понеделник.")
                else -> add("day:$day", "дневен стоп", s.text, "Дневният ти стоп за ${a.name} е достигнат. Спри за днес.")
            }
        }
        if (st.halved) add("halved:${Math.round(st.peak)}", "рискът е наполовина",
            "Сметката е ${pct(st.drawdownPct)} под върха си. Рискът на сделка е ${pct(st.riskPct)} вместо ${pct(st.riskPct * 2)}, докато спадът не стане до ${pct(st.rules.drawdownPct / 2)}. Така серия загуби не изяжда сметката.",
            "Сметката ${a.name} е под върха си. Рискът на сделка е намален наполовина.")

        if (r != null && !a.funded && st.target != null && st.reachedTarget) {
            if (st.days >= st.minDays && (st.consistency?.ok ?: true))
                add("target:${a.stage}:${a.stageStart}", "целта е постигната", "Печалба ${money(st.profit, cur)} от ${money(st.target, cur)}. Провери в таблото на фирмата и натисни „Минах фаза“.", "Сметката ${a.name} стигна целта.")
            else if (st.days < st.minDays)
                add("target-days:$day", "целта е постигната, но липсват дни", "Нужни са още ${st.minDays - st.days} ${if (r.minDaysKind == "profit") "печеливши" else "търговски"} дни.", "Сметката ${a.name} стигна целта, но трябват още ${st.minDays - st.days} дни.")
        }

        st.payout?.let { p ->
            if (p.ready) add("payout:${p.dueAt ?: 0}:${a.payouts.size}", "може да теглиш", "Около ${money(p.amount, cur)} (${pct(p.split)} от ${money(p.gross, cur)}). Тегли редовно — печалбата в сметката още не е твоя.",
                "Можеш да поискаш теглене от ${a.name}.")
        }
        st.inactiveAt?.let { at ->
            val left = (at - now) / 86_400.0
            if (left in 0.0..5.0) add("inactive:${at / 86_400}", "неактивност", "Без нова сделка до ${MarketTime.label(at, now)} сметката изтича. Отвори поне една малка сделка.",
                "Сметката ${a.name} изтича след ${Math.ceil(left).toInt()} дни без сделка.")
        }
        st.scaling?.let { s -> if (s.eligible && s.nextSize != null) add("scale:${a.size.toLong()}", "може да се скалира", "${s.text}. Следващ размер ${money(s.nextSize, cur)}. Провери в таблото на фирмата и натисни „Скалирах“.", "Сметката ${a.name} изпълни условията за скалиране.") }

        if (r != null && a.rulesCheckedAt > 0 && now - a.rulesCheckedAt > 30 * 86_400L)
            add("rules:${(now - a.rulesCheckedAt) / (30 * 86_400L)}", "провери правилата", "Минаха над 30 дни от последната проверка на правилата на ${r.firmName}. Отвори „Правила“ и натисни „Проверих“.", "", voice = false)

        val open = book.open.filter { it.account == a.id && it.paper == a.paper }
        // Уикенд
        val ny = Instant.ofEpochSecond(now).atZone(MarketTime.NEW_YORK)
        if (r != null && a.funded && open.isNotEmpty() && ny.dayOfWeek == DayOfWeek.FRIDAY && ny.hour in 13..16) when (r.weekend) {
            "funded_close" -> add("weekend:$day", "затвори преди уикенда", "${r.firmName}: позициите във финансираната сметка се затварят преди уикенда. Отворени: ${open.size}.", "Петък е. Затвори сделките в ${a.name} преди уикенда.", about = open.map { it.id })
            "auto_close" -> add("weekend:$day", "уикенд", "${r.firmName} ще затвори отворените позиции автоматично преди уикенда (${open.size}).", "Петък е. ${r.firmName} ще затвори сделките в ${a.name} преди уикенда.", about = open.map { it.id })
        }
        // Новини с ограничение и отворени сделки (когато идва общото напомняне за новината — правилото е в него, covered).
        if (r != null && newsOn(a)) {
            for (e in events.filter { it.high && it.time in now..(now + 20 * 60) && !covered(it) }) {
                val hit = open.filter { Impact.touches(it.pair, e.currency) }
                if (hit.isEmpty()) continue
                add("news:${e.id}", "новина след ${(e.time - now) / 60} мин", "${e.currency} ${e.titleBg.ifEmpty { e.title }} в ${MarketTime.label(e.time, now)}: ${hit.joinToString { it.pairName }}. ${firstSentence(r.newsEffect)}",
                    "След ${(e.time - now) / 60} минути важна новина за ${e.currency}. Имаш отворена сделка в ${a.name}.", pair = hit.first().pair, about = hit.map { it.id })
            }
        }
        return out
    }

    // ——— Риск по валута ———

    /**
     * Колко се губи по валута, ако всички стопове ударят (само отворени сделки със стоп — подай сделките на една сметка). base — за процентите.
     * Индексите и петролът се броят по групата си (US30, US500 и US100 — заедно като „US индексите“), не по валута.
     */
    fun exposure(trades: List<MyTrade>, quotes: Map<String, Quote>, base: Double?): List<Exposure> {
        val price = { p: String -> quotes[p]?.price }
        val rises = HashMap<String, Double>()
        val falls = HashMap<String, Double>()
        val count = HashMap<String, Int>()
        for (t in trades.filter { it.open && it.stop != null }) {
            val loss = MyTrades.pnl(t, t.stop!!, price).money?.let { max(0.0, -it) } ?: continue
            if (loss <= 0) continue
            // Покупка: губи, ако базовата поевтинее или котираната поскъпне. Продажба — обратното.
            for ((c, sign) in MyTrades.inst(t)?.legs.orEmpty()) {
                (if (t.dir * sign > 0) falls else rises).merge(c, loss, Double::plus)
                count.merge(c, 1, Int::plus)
            }
        }
        return count.keys.map { c ->
            val up = rises[c] ?: 0.0
            val down = falls[c] ?: 0.0
            Exposure(c, up, down, base?.takeIf { it > 0 }?.let { up / it * 100 }, base?.takeIf { it > 0 }?.let { down / it * 100 }, count[c] ?: 0)
        }.sortedByDescending { max(it.ifRises, it.ifFalls) }
    }

    /** „Ако USD поскъпне: −2,4% (3 сделки)“, „Ако US индексите паднат: −1%“ — само най-рисковата посока за всяка валута или група. */
    fun exposureText(e: Exposure, cur: String): String {
        val upWorse = e.ifRises >= e.ifFalls
        val loss = if (upWorse) e.ifRises else e.ifFalls
        val p = if (upWorse) e.risesPct else e.fallsPct
        return "Ако ${Instruments.assetMove(e.currency, upWorse)}: −${p?.let { pct(it) } ?: money(loss, cur)}" + (if (p != null) " (${money(-loss, cur)})" else "") + " · ${e.trades} сд."
    }

    /** Честен баланс: платени такси срещу получени тегления (+ върнати такси). */
    data class Honest(val fees: Double, val received: Double, val refunded: Double) { val net: Double get() = received + refunded - fees }

    fun honest(accounts: List<PropAccount>): Map<String, Honest> = accounts.filter { it.prop }.groupBy { it.currency }.mapValues { (_, l) ->
        Honest(l.sumOf { it.fee + it.extraFees }, l.sumOf { a -> a.payouts.sumOf { it.received } }, l.sumOf { it.refunded })
    }
}
