package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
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
 * Моя сметка: prop (с правила на фирма) или лична. Брокерът не се пипа — балансът се смята от отбелязаните сделки
 * плюс ръчните поправки. Колкото по-редовно синхронизираш с платформата, толкова по-точно.
 */
@Serializable
data class PropAccount(
    val id: String,
    val name: String,
    /** prop или personal */
    val kind: String = "prop",
    /** Копие на правилата към деня на покупката (може да се редактира). null при лична сметка. */
    val rules: PropRules? = null,
    /** Начален размер на сметката (за prop — размерът на програмата; за лична — началният баланс). */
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
    /** Риск на сделка в % от размера (prop) или от баланса (лична). */
    val riskPct: Double = 0.5,
    /** Резерв от лимитите в %, който приложението не позволява да се ползва. */
    val bufferPct: Double = 15.0,
    /** Личен дневен стоп: след толкова губещи сделки за деня (0 = без). */
    val stopLosses: Int = 0,
    /** Личен дневен стоп в % от размера (0 = без). */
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
    val active: Boolean get() = status == "active"
    val funded: Boolean get() = stage == 0
    fun stageName(): String = when {
        !prop -> "лична сметка"
        stage == 0 -> "финансирана"
        (rules?.phases ?: 1) == 1 -> "изпитание"
        else -> "фаза $stage от ${rules?.phases}"
    }
}

@Serializable
data class AccountBook(val accounts: List<PropAccount> = emptyList()) {
    fun get(id: String?): PropAccount? = accounts.firstOrNull { it.id == id }
    val active: List<PropAccount> get() = accounts.filter { it.active }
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
    val lossesToday: Int,
    val personalStop: String?,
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
}

data class GuardIssue(
    /** stop — не влизай; warn — внимание; info — за сведение. */
    val level: String,
    val text: String,
)

data class GuardResult(val account: PropAccount, val sizing: Sizing?, val allowed: Double, val issues: List<GuardIssue>) {
    val blocked: Boolean get() = issues.any { it.level == "stop" }
    val lots: Double get() = if (blocked || sizing == null || sizing.tooSmall) 0.0 else sizing.lots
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

    fun money(v: Double?, cur: String): String {
        if (v == null) return "—"
        val sign = if (v < 0) "−" else ""
        val a = abs(v)
        val text = if (a >= 100) String.format(java.util.Locale.US, "%,d", Math.round(a)).replace(',', ' ') else Speech.r(a)
        return sign + text + " " + when (cur) { "USD" -> "$"; "EUR" -> "€"; else -> cur }
    }

    fun pct(v: Double?): String = if (v == null) "—" else Speech.r(Math.round(v * 10) / 10.0) + "%"

    // ——— Действия със сметката ———

    fun create(id: String, name: String, rules: PropRules?, size: Double, currency: String, stage: Int, boughtAt: Long, fee: Double, payoutOption: String, now: Long,
               riskPct: Double = if (rules != null) 0.5 else 1.0): PropAccount =
        PropAccount(id, name.ifBlank { rules?.let { "${it.firmName} ${it.name}" } ?: "Лична сметка" }, if (rules != null) "prop" else "personal", rules, size, currency,
            if (rules == null) 0 else stage, boughtAt, now, fundedAt = if (rules != null && stage == 0) now else null, fee = fee,
            payoutOption = payoutOption.ifEmpty { rules?.payoutOptions?.firstOrNull()?.id.orEmpty() }, riskPct = riskPct, rulesCheckedAt = now,
            history = listOf(PropEvent(now, "Добавена: ${rules?.let { "${it.firmName} · ${it.name}" } ?: "лична"} · ${money(size, currency)}")))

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

    private fun trades(a: PropAccount, book: TradeBook) =
        book.open.filter { it.account == a.id && !it.paper } to book.closed.filter { it.account == a.id && !it.paper }

    /** Промените по баланса от началото на фазата: затворени сделки, поправки, тегления. */
    private fun ledger(a: PropAccount, closed: List<MyTrade>): List<Pair<Long, Double>> =
        (closed.filter { (it.closedAt ?: 0) >= a.stageStart }.map { (it.closedAt ?: 0) to (it.money ?: 0.0) } +
            a.adjustments.filter { it.at >= a.stageStart }.map { it.at to it.amount } +
            a.payouts.filter { it.at >= a.stageStart }.map { it.at to -it.gross }).sortedBy { it.first }

    private fun balanceAt(a: PropAccount, ledger: List<Pair<Long, Double>>, t: Long): Double = a.size + ledger.filter { it.first < t }.sumOf { it.second }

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

    fun status(a: PropAccount, book: TradeBook, quotes: Map<String, Quote>, now: Long): PropStatus {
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
        if (unknown > 0) notes.add("Няма цена за $unknown отворени сделки — equity не е известно.")
        if (noStop > 0) notes.add("$noStop отворени сделки без стоп — най-лошият случай не е известен.")
        val missingMoney = closed.count { (it.closedAt ?: 0) >= a.stageStart && it.money == null }
        if (missingMoney > 0) notes.add("$missingMoney затворени сделки без сума (липсваше курс) — синхронизирай баланса.")

        val ds = dayStart(now, z)
        val key = dayKey(now, z)
        val resetAt = date(now, z).plusDays(1).atStartOfDay(z).toEpochSecond()
        val dayStartBal = balanceAt(a, ledger, ds)
        val today = (equity ?: balance) - dayStartBal
        val lossesToday = closed.count { (it.closedAt ?: 0) >= ds && (it.money ?: 0.0) < 0 }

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
        } else if (a.stopDayPct > 0) {
            dailyLimit = dayStartBal * a.stopDayPct / 100
            dailyFloor = dayStartBal - dailyLimit
        }
        val eq = equity ?: (balance + floating)
        val dailyRoom = dailyFloor?.let { eq - it }
        val maxRoom = maxFloor?.let { eq - it }
        val buffer = a.bufferPct / 100
        val dailySafe = dailyFloor?.let { afterStops - it - (dailyLimit ?: 0.0) * buffer }
        val maxSafe = maxFloor?.let { afterStops - it - (maxLimit ?: 0.0) * buffer }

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

        // Личен дневен стоп
        val personal = when {
            a.stopLosses > 0 && lossesToday >= a.stopLosses -> "Днес имаш $lossesToday губещи сделки — личният ти стоп е ${a.stopLosses}. Спри за днес."
            a.stopDayPct > 0 && today <= -(if (a.prop) a.size else dayStartBal) * a.stopDayPct / 100 -> "Днес си на ${money(today, a.currency)} — личният ти стоп е −${pct(a.stopDayPct)}. Спри за днес."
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
            (dailySafe != null && dailySafe <= 0) || (maxSafe != null && maxSafe <= 0) -> "danger"
            personal != null || noStop > 0 || unknown > 0 || (dailyRoom != null && dailyLimit != null && dailyRoom < dailyLimit * 0.5) -> "warn"
            target != null && profit >= target && tradeDays >= minDays && (consistency?.ok ?: true) -> "passed"
            else -> "ok"
        }
        if (state == "breach") notes.add(0, "Equity е под дъното — вероятно нарушение. Провери веднага в платформата.")
        if (state == "paused") notes.add(0, "Дневната пауза е ударена: сметката е спряна до ${MarketTime.label(resetAt, now)} (не е нарушение).")
        return PropStatus(a, a.size, balance, equity, floating, dayStartBal, dailyLimit, dailyFloor, manual != null, approx, maxLimit, maxFloor, dailyRoom, maxRoom,
            dailySafe, maxSafe, openRisk, afterStops, noStop, open.size, target, profit, tradeDays, minDays, consistency, today, lossesToday, personal,
            payout, inactiveAt, scaling, resetAt, state, notes)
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

    private fun touches(pair: String, currency: String): Boolean = Instruments.get(pair)?.currencies?.contains(currency) ?: false

    /** Маржин в валутата на сметката (за проверка на ливъриджа), null ако не е известен. */
    fun margin(pair: String, lots: Double, price: Double, leverage: Double, account: String, quote: (String) -> Double?): Double? {
        val inst = Instruments.get(pair) ?: return null
        if (leverage <= 0) return null
        val conv = Risk.rate(inst.quote, account) { p -> if (p == pair) price else quote(p) } ?: return null
        return lots * inst.contract * price * conv / leverage
    }

    /**
     * Проверка преди вход в една сметка: колко лота (по най-лошия случай — всички стопове ударени) и какво пречи.
     * together — всички сметки, в които влизаш със същия сигнал (за правилата за еднакви сделки).
     */
    fun guard(st: PropStatus, pair: String, dir: Int, entry: Double, stop: Double?, now: Long, events: List<CalendarEvent>, quotes: Map<String, Quote>,
              together: List<PropAccount> = listOf(st.account), book: TradeBook? = null): GuardResult {
        val a = st.account
        val r = a.rules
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
        st.personalStop?.let { warn(it) }

        val base = if (a.prop) a.size else st.balance
        var allowed = base * a.riskPct / 100
        var limitBy = "риска на сделка (${pct(a.riskPct)})"
        st.dailySafe?.let { if (it < allowed) { allowed = it; limitBy = if (a.prop) "дневния лимит (с резерв ${pct(a.bufferPct)})" else "личния дневен стоп" } }
        st.maxSafe?.let { if (it < allowed) { allowed = it; limitBy = "максималната загуба (с резерв ${pct(a.bufferPct)})" } }
        if (r?.riskCapPct != null && a.funded) {
            val left = a.size * r.riskCapPct / 100 * (1 - a.bufferPct / 100) - st.openRisk - max(0.0, -st.floating)
            if (left < allowed) { allowed = left; limitBy = "лимита за отворен риск ${pct(r.riskCapPct)} на фирмата" }
        }
        if (st.noStop > 0) warn("Има отворени сделки без стоп — лотът е сметнат без тях, а рискът им е неизвестен.")
        if (stop == null) stop("Без стоп лотът не може да се сметне, а рискът е неограничен.")
        val sizing = if (stop != null && allowed > 0) Risk.size(pair, entry, stop, allowed, 100.0, cur, price) else null
        if (allowed <= 0) stop("Няма място: ако всички отворени сделки ударят стоп, ще стигнеш $limitBy.")
        else if (sizing?.tooSmall == true) stop("Дори 0,01 лота рискува ${money(sizing.actualRisk, cur)} — повече от позволените ${money(allowed, cur)} (${limitBy}).")
        else if (sizing != null && limitBy != "риска на сделка (${pct(a.riskPct)})") info("Лотът е намален заради $limitBy: до ${money(allowed, cur)} риск.")

        // Новини
        val inst = Instruments.get(pair)
        val high = events.filter { it.high && touches(pair, it.currency) }
        if (r != null && newsOn(a)) {
            val w = r.newsMinutes * 60L
            val near = high.firstOrNull { abs(it.time - now) <= w }
            if (near != null) stop("Важна новина ${near.currency} в ${MarketTime.label(near.time, now)} — ${r.firmName} не позволява сделки ±${r.newsMinutes} мин около нея. ${firstSentence(r.newsEffect)}")
            else high.firstOrNull { it.time in now..(now + max(3600L, r.newsSafeOpenMinutes * 60L)) }?.let { e ->
                if (r.newsSafeOpenMinutes > 0) warn("Важна новина ${e.currency} в ${MarketTime.label(e.time, now)}: сделка, отворена по-малко от ${r.newsSafeOpenMinutes / 60} ч преди нея и затворена в забранения прозорец, губи печалбата си.")
                else warn("Важна новина ${e.currency} в ${MarketTime.label(e.time, now)}: стопът или целта не бива да се изпълнят ±${r.newsMinutes} мин около нея.")
            }
        } else if (r != null && r.newsIn == "funded" && !a.funded && high.any { abs(it.time - now) <= 3600 })
            info("В изпитанието новините са позволени; във финансираната сметка на ${r.firmName} — с ограничения.")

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

        // Ливъридж / маржин
        val lev = if (pair == "XAUUSD") r?.metalLeverage ?: 0.0 else r?.fxLeverage ?: 0.0
        if (sizing != null && !sizing.tooSmall && lev > 0 && st.equity != null && book != null) {
            val need = margin(pair, sizing.lots, entry, lev, cur, price)
            val used = book.open.filter { it.account == a.id && !it.paper }.sumOf { t ->
                val l = if (t.pair == "XAUUSD") r?.metalLeverage ?: 0.0 else r?.fxLeverage ?: 0.0
                margin(t.pair, t.lots, price(t.pair) ?: t.entry, l, cur, price) ?: 0.0
            }
            if (need != null && need + used > st.equity * 0.9)
                warn("Маржин: ${money(need, cur)} за тази сделка + ${money(used, cur)} заети при ливъридж 1:${Speech.r(lev)}${if (pair == "XAUUSD") " за златото" else ""} — близо до equity ${money(st.equity, cur)}. Платформата може да откаже лота.")
        } else if (pair == "XAUUSD" && r != null && r.metalLeverage <= 0.0 && a.prop) info("Ливъриджът за златото при ${r.firmName} не е известен — провери маржина в платформата.")

        // Еднакви сделки в няколко сметки
        val ftmo = together.filter { it.rules?.firm == PropFirms.FTMO }
        if (ftmo.size > 1 && ftmo.sumOf { it.size } > 400_000) warn("FTMO: еднакви сделки в сметки над общо 400 000 $ може да доведат до спиране — общо ${money(ftmo.sumOf { it.size }, "USD")}.")
        val fn = together.filter { it.rules?.firm == PropFirms.FUNDEDNEXT }
        if (fn.size > 1 && fn.any { it.funded }) warn("FundedNext забранява копиране, в което участва финансирана сметка. Еднакви ръчни сделки в няколко сметки — неясно, питай поддръжката.")

        if (inst == null) stop("Непознат инструмент.")
        return GuardResult(a, sizing, allowed, issues)
    }

    private fun firstSentence(text: String): String = text.substringBefore(". ").let { if (it.endsWith(".")) it else "$it." }.takeIf { text.isNotBlank() } ?: ""

    // ——— Напомняния ———

    /** Напомняния за сметката (ключовете съдържат деня — всяко се казва веднъж). */
    fun reminders(st: PropStatus, events: List<CalendarEvent>, book: TradeBook, now: Long, speak: Boolean): List<Announcement> {
        val a = st.account
        if (!a.active) return emptyList()
        val r = a.rules
        val z = zone(a)
        val day = dayKey(now, z)
        val cur = a.currency
        val out = ArrayList<Announcement>()
        fun add(what: String, title: String, body: String, speech: String, voice: Boolean = speak, pair: String? = null) =
            out.add(Announcement("prop:${a.id}:$what", "prop", now, "${a.name} · $title", body, speech, voice, true, pair))

        when (st.state) {
            "breach" -> add("breach:$day", "под дъното", "Equity ${money(st.equity, cur)} е под дъното. Провери веднага в платформата.", "Внимание. Сметката ${a.name} е под дъното. Провери веднага.")
            "paused" -> add("paused:$day", "дневна пауза", "Сметката е спряна до ${MarketTime.label(st.resetAt, now)}. Не е нарушение.", "Сметката ${a.name} удари дневната пауза. Спри до утре.")
            "danger" -> {
                val daily = st.dailySafe != null && st.dailySafe <= 0
                add("danger:$day", if (daily) "дневният лимит е близо" else "максималната загуба е близо",
                    "Ако всички отворени сделки ударят стоп, остават ${money(min(st.dailySafe ?: Double.MAX_VALUE, st.maxSafe ?: Double.MAX_VALUE), cur)} до ${if (daily) "дневното" else "максималното"} дъно (с резерв). Не отваряй нови сделки.",
                    "Сметката ${a.name} е близо до ${if (daily) "дневния лимит" else "максималната загуба"}. Не отваряй нови сделки.")
            }
        }
        st.personalStop?.let { add("personal:$day", "личен дневен стоп", it, "Личният ти дневен стоп за ${a.name} е достигнат. Спри за днес.") }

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

        val open = book.open.filter { it.account == a.id && !it.paper }
        // Уикенд
        val ny = Instant.ofEpochSecond(now).atZone(MarketTime.NEW_YORK)
        if (r != null && a.funded && open.isNotEmpty() && ny.dayOfWeek == DayOfWeek.FRIDAY && ny.hour in 13..16) when (r.weekend) {
            "funded_close" -> add("weekend:$day", "затвори преди уикенда", "${r.firmName}: позициите във финансираната сметка се затварят преди уикенда. Отворени: ${open.size}.", "Петък е. Затвори сделките в ${a.name} преди уикенда.")
            "auto_close" -> add("weekend:$day", "уикенд", "${r.firmName} ще затвори отворените позиции автоматично преди уикенда (${open.size}).", "Петък е. ${r.firmName} ще затвори сделките в ${a.name} преди уикенда.")
        }
        // Новини с ограничение и отворени сделки
        if (r != null && newsOn(a)) {
            for (e in events.filter { it.high && it.time in now..(now + 20 * 60) }) {
                val hit = open.filter { touches(it.pair, e.currency) }
                if (hit.isEmpty()) continue
                add("news:${e.id}", "новина след ${(e.time - now) / 60} мин", "${e.currency} ${e.titleBg.ifEmpty { e.title }} в ${MarketTime.label(e.time, now)}: ${hit.joinToString { it.pairName }}. ${firstSentence(r.newsEffect)}",
                    "След ${(e.time - now) / 60} минути важна новина за ${e.currency}. Имаш отворена сделка в ${a.name}.", pair = hit.first().pair)
            }
        }
        return out
    }

    // ——— Риск по валута ———

    /** Колко се губи по валута, ако всички стопове ударят (само сделки със стоп; хартиените не се броят). base — за процентите. */
    fun exposure(trades: List<MyTrade>, quotes: Map<String, Quote>, base: Double?): List<Exposure> {
        val price = { p: String -> quotes[p]?.price }
        val rises = HashMap<String, Double>()
        val falls = HashMap<String, Double>()
        val count = HashMap<String, Int>()
        for (t in trades.filter { it.open && !it.paper && it.stop != null }) {
            val loss = MyTrades.pnl(t, t.stop!!, price).money?.let { max(0.0, -it) } ?: continue
            if (loss <= 0) continue
            val b = t.pair.take(3)
            val q = t.pair.takeLast(3)
            // Покупка: губи, ако базовата поевтинее или котираната поскъпне. Продажба — обратното.
            if (t.dir > 0) { falls.merge(b, loss, Double::plus); rises.merge(q, loss, Double::plus) } else { rises.merge(b, loss, Double::plus); falls.merge(q, loss, Double::plus) }
            count.merge(b, 1, Int::plus); count.merge(q, 1, Int::plus)
        }
        return count.keys.map { c ->
            val up = rises[c] ?: 0.0
            val down = falls[c] ?: 0.0
            Exposure(c, up, down, base?.takeIf { it > 0 }?.let { up / it * 100 }, base?.takeIf { it > 0 }?.let { down / it * 100 }, count[c] ?: 0)
        }.sortedByDescending { max(it.ifRises, it.ifFalls) }
    }

    /** „Ако USD поскъпне: −2,4% (3 сделки)“ — само най-рисковата посока за всяка валута. */
    fun exposureText(e: Exposure, cur: String): String {
        val upWorse = e.ifRises >= e.ifFalls
        val loss = if (upWorse) e.ifRises else e.ifFalls
        val p = if (upWorse) e.risesPct else e.fallsPct
        val name = if (e.currency == "XAU") "златото" else e.currency
        return "Ако $name ${if (upWorse) "поскъпне" else "поевтинее"}: −${p?.let { pct(it) } ?: money(loss, cur)}" + (if (p != null) " (${money(-loss, cur)})" else "") + " · ${e.trades} сд."
    }

    /** Честен баланс: платени такси срещу получени тегления (+ върнати такси). */
    data class Honest(val fees: Double, val received: Double, val refunded: Double) { val net: Double get() = received + refunded - fees }

    fun honest(accounts: List<PropAccount>): Map<String, Honest> = accounts.filter { it.prop }.groupBy { it.currency }.mapValues { (_, l) ->
        Honest(l.sumOf { it.fee + it.extraFees }, l.sumOf { a -> a.payouts.sumOf { it.received } }, l.sumOf { it.refunded })
    }
}
