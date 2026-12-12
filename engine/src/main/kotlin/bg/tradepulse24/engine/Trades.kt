package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Частично затваряне на моя сделка: колко лота, на каква цена, кога и защо (tp1, tp2, manual…) и резултатът на частта.
 * auto — затворена от приложението (стигната цел или част на стратегията).
 */
@Serializable
data class Fill(val lots: Double, val price: Double, val time: Long, val reason: String, val money: Double? = null, val r: Double? = null, val auto: Boolean = false)

/**
 * Моя сделка: записва се с бутона „Влязох“ при сигнал. Пази по кой сигнал е влязъл потребителят, на каква цена и с колко лота,
 * за да следи печалбата/загубата, да я затвори в дневника при стоп, цел или изход на стратегията и да напомни.
 * Брокерът не се пипа — всичко е само в телефона.
 */
@Serializable
data class MyTrade(
    val id: String,
    val signalId: String,
    val strategy: String,
    val strategyName: String,
    val pair: String,
    val pairName: String,
    val tf: String = "",
    val tfLabel: String = "",
    val dir: Int,
    val entry: Double,
    /** Отворените лотове (след частично затваряне — останалите; при входа са lots0). */
    val lots: Double,
    val stop: Double? = null,
    val tp1: Double? = null,
    val tp2: Double? = null,
    val openedAt: Long,
    /** Първоначалният риск в цена (вход − стоп) — за R. */
    val risk: Double? = null,
    /** Стопът на стратегията при последната проверка — за известие, когато го премести. */
    val modelStop: Double? = null,
    val currency: String = "USD",
    val note: String = "",
    val status: String = "open",
    val exitPrice: Double? = null,
    val closedAt: Long? = null,
    /** Виж MyTrades.REASONS. */
    val exitReason: String? = null,
    /** За цялата позиция — с частите, затворени по-рано. */
    val money: Double? = null,
    val r: Double? = null,
    /** Изпратените напомняния (sl, tp1, tp2, exit, stop:…) и отметки (hold, done:tp1), за да не се повтарят. */
    val alerts: List<String> = emptyList(),
    /** В коя от „Моите сметки“ е сделката (null — без сметка). */
    val account: String? = null,
    val accountName: String = "",
    /** На хартия (в сметка „на хартия“): само за упражнение — не влиза в истинските сметки и в общия резултат. */
    val paper: Boolean = false,
    /** Лотът, предложен от пазача при входа (null — нямаше предложение), и рискът на сделка в % тогава — за „по правилата“ и „Пътят“. */
    val suggestedLots: Double? = null,
    val riskPct: Double? = null,
    /** Записана въпреки „не“ на пазача. */
    val overrode: Boolean = false,
    /** Резултатът на стратегията в R, когато сигналът приключи — за „ти срещу плана“. null — още не е приключил или е отменен. */
    val planR: Double? = null,
    /**
     * „Следвай стратегията“: стопът ѝ се мести и при мен, частите и изходът са като нейните. false — „моите нива“: затваря се
     * при моя стоп или моята цел (при две цели — половината на първата и стопът на входа, останалото на втората).
     */
    val follow: Boolean = false,
    /**
     * Смесено („Стоп по стратегията · мои цели“, само при follow = false): стопът следва стратегията — само към по-малък риск и когато
     * си струва (meaningful), никога назад; целите са мои (при две — половината на първата и стопът на входа, останалото на втората).
     */
    val stopFollow: Boolean = false,
    /** Частичните затваряния, докато сделката е отворена; lots е останалото. */
    val fills: List<Fill> = emptyList(),
    /** Частите на стратегията, които вече са отчетени — затворени и при мен или преди моя вход. */
    val doneParts: List<Int> = emptyList(),
    /** Началото на последната проверена 15-минутна свещ (тя се проверява пак — може още да расте). */
    val checkedTo: Long? = null,
    /** Затворена от приложението — може да се поправи или върне отворена. */
    val auto: Boolean = false,
    /** В една 15-минутна свещ цената стигна и стопа, и целта: броено е стоп, но не е сигурно. */
    val unclear: Boolean = false,
    /** Цената отвори с прескок отвъд стопа: затворена на цената след прескока. */
    val gap: Boolean = false,
    /**
     * Указанията при брокера, които чакат „✅ Направих го“ (Guide.forTrade): MyTrades.TODO_LEVELS — сложи стоп и цел,
     * TODO_STOP — премести стопа на stop, TODO_PART + k — затвори частта на цел k + 1.
     */
    val todo: List<String> = emptyList(),
    /**
     * Договорът при брокера за индекс или петрол (размер и валута на печалбата) — снимка при записа, за парите на сделката.
     * null — двойка или метал (договорът е стандартен) или CFD без въведен договор (тогава — само пунктове, без пари).
     */
    val spec: ContractSpec? = null,
) {
    val open: Boolean get() = status == "open"
    /** Лотовете при входа — заедно с частично затворените. */
    val lots0: Double get() = lots + fills.sumOf { it.lots }
    /** Цел 1 вече е взета: затворена е част или — при неделим лот — само стопът е отишъл на входа. */
    val firstDone: Boolean get() = fills.any { it.reason == "tp1" } || DONE_TP1 in alerts
    /** Автоматичното затваряне е спряно (сделката е върната отворена) до смяна на стопа или целите. */
    val held: Boolean get() = HOLD in alerts
    /** Сделка без сигнал — записана с „＋ Добави сделка“: следи се само по моите нива. */
    val noSignal: Boolean get() = strategy == MyTrades.NO_SIGNAL
    /** Как се следят стопът и целите. */
    val levels: Levels get() = Levels.of(follow, stopFollow)

    /** Реализираните части — за баланса по дни: частичните затваряния и (при затворена) последната част. */
    fun pieces(): List<MyTrade> {
        val parts = fills.mapIndexed { i, f ->
            copy(id = "$id#$i", status = "closed", lots = f.lots, exitPrice = f.price, closedAt = f.time, exitReason = f.reason, money = f.money, r = f.r, fills = emptyList())
        }
        if (open) return parts
        if (fills.isEmpty()) return listOf(this)
        val restMoney = if (fills.any { it.money == null }) null else money?.minus(fills.sumOf { it.money!! })
        return parts + copy(fills = emptyList(), money = restMoney, r = exitPrice?.let { p -> risk?.let { (p - entry) * dir / it } })
    }

    companion object {
        const val HOLD = "hold"
        const val DONE_TP1 = "done:tp1"
    }
}

/**
 * Поръчка, сложена при брокера по сигнал („✅ Сложих поръчката“): чака цената да стигне входа. Стигне ли го (по 15-минутните свещи
 * и цената) — става моя отворена сделка; отмени ли я стратегията, изтече ли или мине ли моментът — казвам да я изтриеш при брокера.
 */
@Serializable
data class MyOrder(
    val id: String,
    val signalId: String,
    val strategy: String,
    val strategyName: String,
    val pair: String,
    val pairName: String,
    val tf: String = "",
    val tfLabel: String = "",
    val dir: Int,
    /** stop или limit. */
    val type: String,
    val entry: Double,
    val lots: Double,
    val stop: Double? = null,
    val tp1: Double? = null,
    val tp2: Double? = null,
    val placedAt: Long,
    /** Докога важи поръчката на стратегията (null — без срок). */
    val validUntil: Long? = null,
    val currency: String = "USD",
    val note: String = "",
    val account: String? = null,
    val accountName: String = "",
    val paper: Boolean = false,
    val suggestedLots: Double? = null,
    val riskPct: Double? = null,
    val overrode: Boolean = false,
    /** Като сделка: „Следвай стратегията“ (нивата са нейните) или моите нива. */
    val follow: Boolean = true,
    /** Като сделка: стопът следва стратегията, целите са мои (при follow = false). */
    val stopFollow: Boolean = false,
    /** Изпратените напомняния (news:…), за да не се повтарят. */
    val alerts: List<String> = emptyList(),
) {
    /** „Buy Stop“, „Sell Limit“. */
    val name: String get() = (if (dir > 0) "Buy " else "Sell ") + if (type == "limit") "Limit" else "Stop"
    val levels: Levels get() = Levels.of(follow, stopFollow)
}

/** Как се следят стопът и целите на моя сделка или поръчка. */
enum class Levels(val label: String) {
    /** „Следвай стратегията“: стопът, частите, целите и изходът са нейните. */
    STRATEGY("Следвай стратегията"),
    /** Стопът следва стратегията само към по-малък риск; целите са мои. */
    MIXED("Стоп по стратегията · мои цели"),
    /** Стопът и целите са мои. */
    MINE("Моите нива");

    val follow: Boolean get() = this == STRATEGY
    val stopFollow: Boolean get() = this == MIXED

    companion object {
        fun of(follow: Boolean, stopFollow: Boolean): Levels = when { follow -> STRATEGY; stopFollow -> MIXED; else -> MINE }
    }
}

@Serializable
data class TradeBook(val open: List<MyTrade> = emptyList(), val closed: List<MyTrade> = emptyList(), val orders: List<MyOrder> = emptyList()) {
    /** Обобщение на приключилите истински сделки: брой, печеливши, сума в пари, сума в R. */
    fun totals(): Totals = totals(closed.filter { !it.paper })
    /** Отделно — сделките на хартия. */
    fun paperTotals(): Totals = totals(closed.filter { it.paper })
    private fun totals(l: List<MyTrade>) = Totals(l.size, l.count { (it.money ?: it.r ?: 0.0) > 0 }, l.sumOf { it.money ?: 0.0 }, l.sumOf { it.r ?: 0.0 })
}

data class Totals(val count: Int, val wins: Int, val money: Double, val r: Double)

/** Печалба/загуба при цена: пипсове, пари във валутата на сметката (ако може да се превърне) и R. */
data class Pnl(val pips: Double, val money: Double?, val r: Double?, val currency: String)

/** Предложените стойности във формата „Влязох“: посока, вход, стоп и цели от сигнала. */
data class TradeDraft(val dir: Int, val entry: Double?, val stop: Double?, val tp1: Double?, val tp2: Double?)

object MyTrades {
    /** Причините за изход — за историята и известията. */
    val REASONS = mapOf("tp1" to "цел 1", "tp2" to "цел 2", "sl" to "стоп", "be" to "стоп на входа", "trail" to "плъзгащ стоп",
        "signal" to "изход на стратегията", "time" to "часа на стратегията", "manual" to "ръчно")
    /** Причините, от които се избира при ръчно затваряне и поправка. */
    val MANUAL = listOf("tp1", "tp2", "sl", "signal", "manual")
    /** Указанията, които чакат „✅ Направих го“ (MyTrade.todo). */
    const val TODO_LEVELS = "levels"
    const val TODO_STOP = "stop"
    const val TODO_PART = "part:"
    /** Сделка без сигнал („＋ Добави сделка“): стратегията ѝ и името в историята и прегледите. */
    const val NO_SIGNAL = "own"
    const val NO_SIGNAL_NAME = "Без сигнал"

    fun load(file: File): TradeBook = runCatching { JSON.decodeFromString(TradeBook.serializer(), file.readText()) }.getOrDefault(TradeBook())
    fun save(file: File, book: TradeBook) = writeAtomic(file, JSON.encodeToString(TradeBook.serializer(), book))

    /**
     * Нова сделка по сигнал. Стопът и целите са предложени от сигнала, но потребителят може да ги промени.
     * В сметка „на хартия“ сделката е хартиена. suggested/riskPct/overrode — какво каза пазачът (за „по правилата“).
     * follow — „Следвай стратегията“; частите на стратегията, затворени преди входа, не се броят.
     */
    fun open(signal: Signal, dir: Int, entry: Double, lots: Double, stop: Double?, tp1: Double?, tp2: Double?, now: Long, currency: String, note: String = "",
             account: PropAccount? = null, suggested: Double? = null, riskPct: Double? = null, overrode: Boolean = false, follow: Boolean = false,
             stopFollow: Boolean = false): MyTrade =
        MyTrade(Calendar.id(signal.id, "trade" + (account?.id ?: ""), now), signal.id, signal.strategy, signal.strategyName, signal.pair, signal.pairName.ifEmpty { Instruments.get(signal.pair)?.name ?: signal.pair },
            signal.tf, signal.tfLabel, dir, entry, lots, stop, tp1, tp2, now, stop?.let { abs(entry - it) }?.takeIf { it > 0 }, signal.stop, account?.currency ?: currency, note,
            account = account?.id, accountName = account?.name.orEmpty(), paper = account?.paper == true, suggestedLots = suggested, riskPct = riskPct, overrode = overrode,
            follow = follow, stopFollow = stopFollow && !follow, doneParts = signal.parts.indices.filter { signal.parts[it].px != null })

    /**
     * „＋ Добави сделка“ — сделка, която си отворил сам, без сигнал. Следи се като останалите: в сметката и лимитите, със стоп и цели
     * (винаги моите нива — няма стратегия за следване), с известия и в историята.
     * group — общ за една сделка в няколко сметки (едно решение, едно известие): manualGroup(pair, now).
     * openedAt — кога си влязъл при брокера (може да е по-рано от записа). Стопът и целите се проверяват от следващата 15-минутна свещ
     * след записа (now): сделката е отворена сега, а по-старите свещи може да са били с други нива.
     */
    fun manual(group: String, pair: String, dir: Int, entry: Double, lots: Double, stop: Double?, tp1: Double?, tp2: Double?, openedAt: Long, now: Long,
               currency: String, note: String = "", account: PropAccount? = null, suggested: Double? = null, riskPct: Double? = null, overrode: Boolean = false,
               spec: ContractSpec? = null): MyTrade =
        MyTrade(Calendar.id(group, "trade" + (account?.id ?: ""), now), group, NO_SIGNAL, NO_SIGNAL_NAME, pair, Instruments.get(pair)?.name ?: pair,
            dir = dir, entry = entry, lots = lots, stop = stop, tp1 = tp1, tp2 = tp2, openedAt = min(openedAt, now), risk = stop?.let { abs(entry - it) }?.takeIf { it > 0 },
            currency = account?.currency ?: currency, note = note, account = account?.id, accountName = account?.name.orEmpty(), paper = account?.paper == true,
            suggestedLots = suggested, riskPct = riskPct, overrode = overrode, checkedTo = Math.floorDiv(now, 900L) * 900 + 899,
            spec = spec?.takeIf { it.valid && Instruments.get(pair)?.cfd == true })

    /** Общият ключ на една сделка без сигнал (в една или няколко сметки). */
    fun manualGroup(pair: String, now: Long): String = "$NO_SIGNAL:$now:$pair"

    /**
     * Активна сделка: входът е цената на изпълнение. Чакаща поръчка (влизаш сам, преди да се изпълни): входът е текущата цена,
     * стопът и целите — от поръчката в избраната посока. При две противоположни поръчки посоката се избира (dir).
     */
    fun draft(signal: Signal, dir: Int?, price: Double?): TradeDraft? {
        if (signal.status == "open" && signal.direction != 0)
            return TradeDraft(signal.direction, signal.fillPrice ?: price, signal.stop, signal.tp1, signal.tp2)
        val orders = signal.orders
        val order = (if (dir != null && dir != 0) orders.firstOrNull { it.dir == dir } else orders.singleOrNull()) ?: orders.firstOrNull()
        if (order == null) return signal.direction.takeIf { it != 0 }?.let { TradeDraft(it, price, signal.stop, signal.tp1, signal.tp2) }
        return TradeDraft(order.dir, price ?: order.entry, order.stop, order.tp1, order.tp2)
    }

    /** Стопът и целите са като на сигнала (до половин пипс) — тогава „Следвай стратегията“ е по подразбиране. */
    fun sameAsSignal(signal: Signal, dir: Int, stop: Double?, tp1: Double?, tp2: Double?): Boolean {
        val d = draft(signal, dir, null) ?: return false
        val eps = (Instruments.get(signal.pair)?.pip ?: 1e-4) * 0.5
        fun eq(a: Double?, b: Double?) = if (a == null || b == null) a == b else abs(a - b) <= eps
        return d.dir == dir && eq(stop, d.stop) && eq(tp1, d.tp1) && eq(tp2, d.tp2)
    }

    /** Инструментът на сделката — при индекс и петрол с договора от брокера, записан със сделката. */
    fun inst(t: MyTrade): Instrument? = Instruments.get(t.pair)?.with(t.spec)

    /** Индекс или петрол: цената при брокера е различна — приложението не затваря такава сделка само, а само напомня. */
    fun cfd(t: MyTrade): Boolean = Instruments.get(t.pair)?.cfd == true

    /** Пипсове (при индексите — пунктове), пари (null — няма курс или договорът на CFD не е въведен) и R. */
    fun pnl(t: MyTrade, price: Double, quote: (String) -> Double?): Pnl {
        val inst = inst(t) ?: return Pnl(0.0, null, null, t.currency)
        val move = (price - t.entry) * t.dir
        val conv = if (inst.known) Risk.conv(inst, t.currency, price, quote) else null
        return Pnl(move / inst.pip, conv?.let { move * inst.contract * t.lots * it }, t.risk?.let { move / it }, t.currency)
    }

    fun add(book: TradeBook, t: MyTrade) = book.copy(open = listOf(t) + book.open)

    fun update(book: TradeBook, t: MyTrade) = book.copy(open = book.open.map { if (it.id == t.id) t else it }, closed = book.closed.map { if (it.id == t.id) t else it })

    fun delete(book: TradeBook, id: String) = book.copy(open = book.open.filter { it.id != id }, closed = book.closed.filter { it.id != id })

    /**
     * „✅ Направих го“: указанието key е изпълнено при брокера (от todo — маха се; новина, уикенд — помни се в alerts като ack:key).
     * Същото за поръчка („Оставям я“ преди новина).
     */
    fun ack(book: TradeBook, id: String, key: String): TradeBook {
        if (book.orders.any { it.id == id }) return book.copy(orders = book.orders.map { if (it.id == id) it.copy(alerts = it.alerts - "ack:$key" + "ack:$key") else it })
        val t = book.open.firstOrNull { it.id == id } ?: return book
        return update(book, if (key in t.todo) t.copy(todo = t.todo - key) else t.copy(alerts = t.alerts - "ack:$key" + "ack:$key"))
    }

    /**
     * „✅ Преместих го“ (преди новина): стопът е на входа и при брокера, и в дневника. При „Следвай стратегията“ остава следването,
     * но стоп на входа или на печалба не се връща назад към стопа на стратегията (виж track).
     */
    fun breakeven(book: TradeBook, id: String, key: String): TradeBook {
        val t = book.open.firstOrNull { it.id == id } ?: return book
        return ack(update(book, t.copy(stop = t.entry, alerts = t.alerts - "sl")), id, key)
    }

    // ——— Поръчки, сложени при брокера ———

    /**
     * „✅ Сложих поръчката“ по сигнал: посока, вид (stop/limit), вход, лот и нивата. validUntil — докога важи поръчката на стратегията
     * (за поръчка на стратегията — нейният срок; за „изчакай връщане“ при отворена сделка — без срок).
     */
    fun place(signal: Signal, dir: Int, type: String, entry: Double, lots: Double, stop: Double?, tp1: Double?, tp2: Double?, now: Long, currency: String,
              note: String = "", account: PropAccount? = null, suggested: Double? = null, riskPct: Double? = null, overrode: Boolean = false, follow: Boolean = true,
              stopFollow: Boolean = false): MyOrder =
        MyOrder(Calendar.id(signal.id, "order$dir" + (account?.id ?: ""), now), signal.id, signal.strategy, signal.strategyName, signal.pair,
            signal.pairName.ifEmpty { Instruments.get(signal.pair)?.name ?: signal.pair }, signal.tf, signal.tfLabel, dir, if (type == "limit") "limit" else "stop",
            entry, lots, stop, tp1, tp2, now, signal.validUntil.takeIf { signal.status == "pending" }, account?.currency ?: currency, note, account?.id,
            account?.name.orEmpty(), account?.paper == true, suggested, riskPct, overrode, follow, stopFollow && !follow)

    /** Видът на поръчката по нивото спрямо цената: над цената покупката е Stop, под нея — Limit (за продажба — обратно). */
    fun orderType(dir: Int, entry: Double, price: Double?, fallback: String = "stop"): String =
        if (price == null) fallback else if ((entry - price) * dir > 0) "stop" else "limit"

    fun addOrder(book: TradeBook, o: MyOrder) = book.copy(orders = listOf(o) + book.orders)

    fun deleteOrder(book: TradeBook, id: String) = book.copy(orders = book.orders.filter { it.id != id })

    /**
     * Поръчката като отворена сделка: вход price в at. „Следвай стратегията“ остава: докато сигналът е чакащ, се следят нивата на поръчката
     * (те са нейните), а щом стратегията влезе — нейните стоп, части и изход. Частите ѝ, затворени преди входа, не се броят.
     */
    fun fromOrder(o: MyOrder, price: Double, at: Long, signal: Signal? = null): MyTrade =
        MyTrade(Calendar.id(o.id, "trade", at), o.signalId, o.strategy, o.strategyName, o.pair, o.pairName, o.tf, o.tfLabel, o.dir, price, o.lots, o.stop, o.tp1, o.tp2, at,
            o.stop?.let { abs(price - it) }?.takeIf { it > 0 }, signal?.stop?.takeIf { signal.status == "open" }, o.currency, o.note, account = o.account,
            accountName = o.accountName, paper = o.paper, suggestedLots = o.suggestedLots, riskPct = o.riskPct, overrode = o.overrode, follow = o.follow,
            stopFollow = o.stopFollow && !o.follow, doneParts = signal?.parts?.indices?.filter { signal.parts[it].px != null }.orEmpty())

    /** Другата поръчка по същия сигнал в същата сметка (двете посоки): щом едната се изпълни, другата се трие. */
    fun siblings(book: TradeBook, o: MyOrder): List<MyOrder> = book.orders.filter { it.id != o.id && it.signalId == o.signalId && it.account == o.account && it.dir != o.dir }

    /** „✅ Изпълни се“ — поръчката стана сделка при брокера на price. Другата поръчка по сигнала (в обратната посока) се маха — изтрий я и ти. */
    fun fill(book: TradeBook, id: String, price: Double, at: Long, signal: Signal? = null): TradeBook {
        val o = book.orders.firstOrNull { it.id == id } ?: return book
        val gone = siblings(book, o).map { it.id }.toSet() + id
        return add(book.copy(orders = book.orders.filter { it.id !in gone }), fromOrder(o, price, at, signal))
    }

    /** Цената стига входа на поръчката в свещта (o, h, l): цената на изпълнение (при прескок — отварянето) или null. */
    fun touch(o: MyOrder, open: Double, high: Double, low: Double): Double? {
        val up = (o.dir > 0) == (o.type == "stop")
        return if (up) { if (high >= o.entry) maxOf(o.entry, open) else null } else { if (low <= o.entry) minOf(o.entry, open) else null }
    }

    /**
     * Проверка на поръчките при всяко обновяване: изпълнена (по 15-минутните свещи след слагането и по цената) → моя сделка;
     * стратегията я отмени, излезе или изтече → „изтрий я при брокера“; важна новина до NEWS_LEAD мин и поръчката е близо до цената → съвет.
     * bars — 15-минутните свещи на инструмента; move — колко мести новината (Chance), за съвета.
     */
    fun orders(book: TradeBook, quotes: Map<String, Quote>, signals: List<Signal>, now: Long, speak: Boolean, events: List<CalendarEvent> = emptyList(),
               moves: List<Chance.NewsMove> = emptyList(), bars: (String) -> List<Bar> = { emptyList() }): Pair<TradeBook, List<Announcement>> {
        if (book.orders.isEmpty()) return book to emptyList()
        val byId = signals.associateBy { it.id }
        val out = ArrayList<Announcement>()
        var next = book
        val cache = HashMap<String, List<Bar>>()
        // Изпълнена: първата свещ, започнала след слагането, която стига входа; после цената сега.
        fun fillOf(o: MyOrder): Pair<Double, Long>? {
            for (b in cache.getOrPut(o.pair) { bars(o.pair) }) {
                if (b.time < o.placedAt) continue
                touch(o, b[1], b[2], b[3])?.let { return it to min(now, b.time + 900) }
            }
            val q = quotes[o.pair] ?: return null
            if (q.time < o.placedAt || now - q.time > 3 * 3600) return null
            return touch(o, q.price, q.price, q.price)?.let { it to q.time }
        }
        val fills = book.orders.associate { it.id to fillOf(it) }
        // По реда на изпълнение: от двете поръчки по един сигнал печели тази, която цената стига първа.
        for (o in book.orders.sortedBy { fills[it.id]?.second ?: Long.MAX_VALUE }) {
            val s = byId[o.signalId]
            fun px(v: Double?) = Speech.price(v, o.pair)
            val head = "${o.name} ${Speech.r(o.lots)} лота на ${px(o.entry)}"
            val levels = listOfNotNull(o.stop?.let { "стоп ${px(it)}" }, (o.tp2.takeIf { o.tp1 != null && o.follow } ?: o.tp1 ?: o.tp2)?.let { "цел ${px(it)}" }).joinToString(", ")
            val who = if (o.paper) " Поръчка на хартия" else " Твоята поръчка"
            val fill = fills[o.id]
            val q = quotes[o.pair]
            val ended = when {
                s == null -> "сигналът вече не е в списъка (стратегията е махната или сигналът е сменен)"
                s.status == "cancelled" -> if (s.reason == "expired") "изтече в ${MarketTime.label(s.exitTime ?: now, now)}" else "стратегията я отмени"
                s.status == "closed" && fill == null -> "стратегията вече излезе от тази сделка"
                o.validUntil != null && now > o.validUntil && fill == null -> "изтече в ${MarketTime.label(o.validUntil, now)}"
                else -> null
            }
            // Отмяната преди изпълнението печели: ако е изпълнена по-рано — сделка.
            val endedAt = s?.exitTime ?: o.validUntil ?: now
            val f = fill
            if (f != null && (ended == null || f.second <= endedAt)) {
                val (price, at) = f
                if (next.orders.none { it.id == o.id }) continue   // вече махната като другата поръчка на изпълнена
                val t = fromOrder(o, price, at, s)
                val others = siblings(next, o)
                next = add(next.copy(orders = next.orders.filter { it.id != o.id && it !in others }), t)
                val rest = if (others.isEmpty()) "" else " Изтрий другата поръчка (" + others.joinToString { "${it.name} на ${px(it.entry)}" } + ") при брокера — тук я махнах."
                out.add(Announcement("order:${o.id}:fill", "trade", now, "${MyNews.MINE}$who · ${o.pairName} се изпълни",
                    "$head се изпълни (по цените, които виждам — ${MarketTime.label(at, now)}). Следя сделката: $levels.$rest Ако при брокера не се е изпълнила — изтрий я в „Моите сделки“.",
                    "Твоята поръчка за ${if (o.dir > 0) "покупка" else "продажба"} на ${o.pairName} се изпълни. Следя сделката.$rest", speak, true, o.pair, about = listOf(t.id)))
                continue
            }
            if (ended != null) {
                if (next.orders.none { it.id == o.id }) continue
                next = deleteOrder(next, o.id)
                out.add(Announcement("order:${o.id}:end", "trade", now, "${MyNews.MINE}$who · изтрий я · ${o.pairName}",
                    "Изтрий $head при брокера — $ended. Тук я махнах.", "Изтрий поръчката за ${o.pairName} при брокера — $ended.", speak, true, o.pair))
                continue
            }
            // Важна новина скоро, а поръчката е близо до цената: скокът може да я задейства с приплъзване.
            val price = q?.price
            val e = Impact.relevant(o.pair, events).filter { !it.tentative && it.time > now && it.time - now <= Guide.NEWS_LEAD * 60L + 450 }.minByOrNull { it.time }
            if (e != null && price != null && "news:${e.id}" !in o.alerts && "ack:news:${e.id}" !in o.alerts && next.orders.any { it.id == o.id }) {
                val dist = abs(o.entry - price)
                val m = Chance.find(moves, o.pair, e.currency)?.takeIf { it.count >= Chance.MIN_NEWS }
                if (m == null || m.typical >= dist) {
                    next = next.copy(orders = next.orders.map { if (it.id == o.id) it.copy(alerts = it.alerts + "news:${e.id}") else it })
                    val move = m?.let { "новината обикновено мести ${o.pairName} ~${Chance.pips(it.typical, o.pair)}" } ?: "колко мести новината — неясно"
                    val after = MarketTime.label(e.time + 15 * 60, now)
                    out.add(Announcement("order:${o.id}:news:${e.id}", "trade", now, "${MyNews.MINE}$who · новина след ${(e.time - now + 30) / 60} мин · ${o.pairName}",
                        "${e.currency} ${e.titleBg.ifEmpty { e.title }} в ${MarketTime.label(e.time, now)}. $head е на ${Chance.pips(dist, o.pair)} от цената, а $move — " +
                            "скокът може да я задейства с приплъзване. По-сигурно: изтрий я сега и я сложи пак след $after, ако сигналът още важи.",
                        "След малко новина за ${e.currency}. Поръчката ти по ${o.pairName} е близо до цената — по-сигурно я изтрий и я сложи пак след новината.",
                        speak, true, o.pair))
                }
            }
        }
        return next to out
    }

    /** Затваря цялата (останалата) позиция. auto — от приложението; unclear/gap — виж MyTrade. */
    fun close(book: TradeBook, id: String, price: Double, now: Long, reason: String,
              auto: Boolean = false, unclear: Boolean = false, gap: Boolean = false, quote: (String) -> Double?): TradeBook {
        val t = book.open.firstOrNull { it.id == id } ?: return book
        val done = finish(t, price, now, reason, quote).copy(auto = auto, unclear = unclear, gap = gap)
        return book.copy(open = book.open.filter { it.id != id }, closed = (listOf(done) + book.closed).take(3000))
    }

    /** Ръчно затваряне: всички лотове или част (тогава сделката остава отворена с останалите). */
    fun closeLots(book: TradeBook, id: String, lots: Double, price: Double, now: Long, reason: String, quote: (String) -> Double?): TradeBook {
        val t = book.open.firstOrNull { it.id == id } ?: return book
        if (lots >= t.lots - 0.005) return close(book, id, price, now, reason, quote = quote)
        return update(book, partial(t, lots, price, now, reason, quote))
    }

    /** Затворена сделка: пари и R за цялата позиция — с частите, затворени по-рано. */
    private fun finish(t: MyTrade, price: Double, now: Long, reason: String, quote: (String) -> Double?): MyTrade {
        val p = pnl(t, price, quote)
        val money = if (t.fills.any { it.money == null }) null else p.money?.plus(t.fills.sumOf { it.money ?: 0.0 })
        return t.copy(status = "closed", exitPrice = price, closedAt = now, exitReason = reason, money = money, r = totalR(t, price))
    }

    /** R за цялата позиция, ако остатъкът се затвори на price: взетите части и остатъкът — по лотовете им. null — няма риск. */
    fun totalR(t: MyTrade, price: Double): Double? =
        t.risk?.takeIf { it > 0 }?.let { risk -> (t.fills.sumOf { it.lots * (it.price - t.entry) } + t.lots * (price - t.entry)) * t.dir / risk / t.lots0 }

    /** Затваря част (lots по-малко от отворените): записва я и намалява лота. */
    fun partial(t: MyTrade, lots: Double, price: Double, now: Long, reason: String, quote: (String) -> Double?, auto: Boolean = false): MyTrade {
        val p = pnl(t.copy(lots = lots), price, quote)
        return t.copy(lots = lots2(t.lots - lots), fills = t.fills + Fill(lots, price, now, reason, p.money, p.r, auto))
    }

    /** Частта frac от lots на стъпка 0,01 лота. null — не може да се раздели (частта или остатъкът са под 0,01). */
    fun split(lots: Double, frac: Double): Double? {
        val part = lots2(lots * frac)
        return if (part < 0.01 - 1e-9 || lots - part < 0.01 - 1e-9) null else part
    }

    /** На стъпка 0,01; половината се закръгля нагоре (0,015 → 0,02, а не 0,01 заради двоичното представяне). */
    private fun lots2(v: Double) = Math.round(v * 100 + 1e-6) / 100.0

    /**
     * Връща затворена сделка като отворена (брокерът не я е затворил). Автоматичното затваряне за нея спира, докато не смениш
     * стопа или целите, и стратегията вече не се следва (нейната сделка е приключила). signal — за частите ѝ (да не се броят пак).
     */
    fun reopen(book: TradeBook, id: String, signal: Signal? = null): TradeBook {
        val t = book.closed.firstOrNull { it.id == id } ?: return book
        val back = t.copy(status = "open", exitPrice = null, closedAt = null, exitReason = null, money = null, r = null, auto = false, unclear = false, gap = false,
            follow = false, stopFollow = false, doneParts = signal?.parts?.indices?.toList() ?: t.doneParts, alerts = t.alerts.filterNot { it.startsWith("auto:") } + MyTrade.HOLD)
        return book.copy(open = listOf(back) + book.open, closed = book.closed.filter { it.id != id })
    }

    /** Поправка на изхода на затворена сделка (при брокера цената или причината са други). */
    fun fix(book: TradeBook, id: String, price: Double, reason: String, quote: (String) -> Double?): TradeBook {
        val t = book.closed.firstOrNull { it.id == id } ?: return book
        val fixed = finish(t, price, t.closedAt ?: 0, reason, quote).copy(auto = false, unclear = false, gap = false)
        return book.copy(closed = book.closed.map { if (it.id == id) fixed else it })
    }

    /**
     * „Стоп и цели“. follow — „Следвай стратегията“ (нивата ѝ идват при следващата проверка; лотът се сменя).
     * stopFollow — смесено: целите са тези тук, а стопът следва стратегията (само към по-малък риск); изборът му пуска следенето и за върната сделка.
     * Иначе — моите нива: смененото ниво може да напомни пак, а върната сделка (hold) пак се затваря автоматично.
     * Сделка без стоп получава риск (за R) от първия стоп, сложен тук.
     * Новите нива важат от следващата 15-минутна свещ: върхът и дъното на текущата може да са отпреди промяната
     * (checkedTo — секунда преди следващата свещ, за да се провери и прескокът при отварянето ѝ).
     */
    fun edit(t: MyTrade, stop: Double?, tp1: Double?, tp2: Double?, lots: Double, follow: Boolean, now: Long, stopFollow: Boolean = false): MyTrade {
        if (follow) return t.copy(follow = true, stopFollow = false, lots = lots, alerts = t.alerts - MyTrade.HOLD)
        // Смесеното, избрано сега (от друг режим), пуска следенето и за върната сделка — изборът е изричен.
        val freed = if (stopFollow && !t.stopFollow) t.alerts - MyTrade.HOLD else t.alerts
        val changed = buildSet { if (stop != t.stop) add("sl"); if (tp1 != t.tp1) add("tp1"); if (tp2 != t.tp2) add("tp2") }
        if (changed.isEmpty()) return t.copy(lots = lots, follow = false, stopFollow = stopFollow, alerts = freed)
        // Първият стоп на сделка, записана без стоп, дава риска (за R); по-късните промени не го пипат.
        val risk = t.risk ?: stop?.takeIf { (t.entry - it) * t.dir > 0 }?.let { t.entry - it }?.let { abs(it) }
        return t.copy(stop = stop, tp1 = tp1, tp2 = tp2, lots = lots, follow = false, stopFollow = stopFollow, alerts = freed - changed - MyTrade.HOLD, risk = risk,
            checkedTo = max(t.checkedTo ?: 0, Math.floorDiv(now, 900L) * 900 + 899))
    }

    /** Резултатът на стратегията (в R) за сделките, чийто сигнал приключи — и за вече затворените от теб. */
    fun plan(book: TradeBook, signals: List<Signal>): TradeBook {
        val done = signals.filter { it.status == "closed" && it.r != null }.associate { it.id to it.r!! }
        if (done.isEmpty()) return book
        fun fix(t: MyTrade) = if (t.planR == null) done[t.signalId]?.let { t.copy(planR = it) } ?: t else t
        val next = book.copy(open = book.open.map(::fix), closed = book.closed.map(::fix))
        return if (next == book) book else next
    }

    private fun touched(t: MyTrade, level: Double?, price: Double, profit: Boolean): Boolean {
        if (level == null) return false
        return if (profit) (price - level) * t.dir >= 0 else (level - price) * t.dir >= 0
    }

    /** Съобщение от проверката на една сделка (ключът е за да не се повтаря). */
    data class Note(val key: String, val title: String, val body: String, val speech: String)

    /** Сделката след една проверка; mirrored — следва стратегията (нейните стоп, части и изход). */
    data class Tracked(val trade: MyTrade, val mirrored: Boolean, val notes: List<Note>)

    /** Причината за изход на стратегията → причина за моята сделка. */
    fun reasonOf(code: String?): String = when (code) {
        "tp" -> "tp1"
        "tp1", "tp2", "be", "trail" -> code
        "sl", "stop" -> "sl"
        "time", "session", "eod" -> "time"
        else -> "signal"
    }

    private fun cash(v: Double?, cur: String): String = v?.let { (if (it >= 0) "+" else "−") + Prop.money(abs(it), cur) } ?: ""

    /**
     * Новият стоп на стратегията си струва да се каже (и да се премести при брокера): отдалечава се, стига входа
     * или се мести с поне Guide.STOP_STEP от риска. Иначе — малко плъзгане на всяка свещ, което само обърква.
     */
    fun meaningful(t: MyTrade, ns: Double): Boolean {
        val cur = t.stop ?: return true
        val pip = Instruments.get(t.pair)?.pip ?: 1e-4
        if ((ns - cur) * t.dir < -pip * 0.01) return true
        val be = (cur - t.entry) * t.dir < -pip * 0.5 && (ns - t.entry) * t.dir >= -pip * 0.5
        val risk = t.risk?.takeIf { it > 0 } ?: abs(t.entry - cur).takeIf { it > 0 } ?: return true
        return be || abs(ns - cur) >= Guide.STOP_STEP * risk
    }

    /** „ — на входа: сделката вече не може да е на загуба“, „ — заключва +0,5R“. */
    private fun stopWhy(t: MyTrade, ns: Double): String {
        val pip = Instruments.get(t.pair)?.pip ?: 1e-4
        val r = t.risk?.takeIf { it > 0 }?.let { (ns - t.entry) * t.dir / it }
        return when {
            abs(ns - t.entry) <= pip * 0.5 -> " — на входа: сделката вече не може да е на загуба (освен при прескок)"
            r != null && r > 0 -> " — заключва +${Speech.r(Math.round(r * 100) / 100.0)}R печалба"
            else -> " — по-малка загуба, ако цената се обърне"
        }
    }

    /**
     * Автоматичното следене на една отворена сделка.
     * „Следвай стратегията“ (докато нейната сделка е отворена или току-що е приключила след моя вход): стопът ѝ се мести и при мен,
     * нейните части се затварят и при мен в същата пропорция, а когато излезе — затварям останалото на нейната цена.
     * Иначе — моите нива по 15-минутните свещи след входа: прескок отвъд стопа → цената след прескока; стоп и цел в една свещ → стоп и „неясно“;
     * при две цели — половината на цел 1 и стопът на входа, останалото на цел 2. bars — 15-минутните свещи на инструмента.
     */
    fun track(t0: MyTrade, s: Signal?, bars: List<Bar>, quote: Quote?, now: Long, price: (String) -> Double?): Tracked {
        var t = t0
        val notes = ArrayList<Note>()
        val eps = (Instruments.get(t.pair)?.pip ?: 1e-4) * 0.01
        val name = t.pairName
        val side = if (t.dir > 0) "покупка" else "продажба"
        fun px(v: Double?) = Speech.price(v, t.pair)
        fun note(key: String, title: String, body: String, speech: String) = notes.add(Note(key, "Моята сделка · $name $title", body, speech))
        val lastBar = bars.lastOrNull()?.time

        fun closed(exit: Double, at: Long, reason: String, unclear: Boolean = false, gap: Boolean = false, strategy: String? = null) {
            // Стопът при брокера — последният казан (малките премествания на стратегията не се казват, виж meaningful).
            val mine = t.stop
            t = finish(t, exit, at, reason, price).copy(auto = true, unclear = unclear, gap = gap, todo = emptyList())
            val why = REASONS[reason] ?: reason
            val result = cash(t.money, t.currency).let { if (it.isEmpty()) "" else " · $it" } + (t.r?.let { " (${if (it >= 0) "+" else "−"}${Speech.r(abs(it))}R)" } ?: "")
            val head = if (strategy != null) "Стратегията излезе ($strategy) на ${px(exit)}$result." else "Затворих я на ${px(exit)}$result."
            // Стратегията излезе на стопа си, а твоят при брокера е по-далеч — там сделката вероятно още е отворена.
            val behind = strategy != null && reason in setOf("sl", "be", "trail") && mine != null && (exit - mine) * t.dir > eps
            val close = reason == "signal" || reason == "time" || behind
            val extra = buildString {
                if (gap) append(" Цената отвори с прескок отвъд стопа ${px(t0.stop)} — броя цената след прескока.")
                if (unclear) append(" Неясно: в една 15-минутна свещ цената стигна и стопа, и целта — броя стоп. Провери при брокера.")
                append(when {
                    behind -> " Затвори я и при брокера — там стопът ти е ${px(mine)} и вероятно още е отворена."
                    close -> " Затвори я и при брокера, ако още е отворена."
                    else -> " Ако при брокера е на друга цена — поправи я в историята."
                })
            }
            note("auto:close", "затворена · $why", head + extra,
                "Твоята $side по $name е затворена — $why." + if (close) " Затвори я и при брокера." else if (unclear) " Провери при брокера." else "")
        }

        // ——— Следвай стратегията ———
        val left = s?.parts?.indices?.filter { it !in t.doneParts }.orEmpty()
        val mirror = t.follow && s != null && s.fillTime != null && when (s.status) {
            "open" -> true
            "closed" -> (s.exitTime ?: 0) >= t.openedAt && left.any { s.parts[it].px != null }
            else -> false
        }
        if (mirror) {
            s!!
            val parts = s.parts
            fun take(k: Int) {
                val p = parts[k]
                val reason = if (k == 0) "tp1" else "tp2"
                // Цел 1 вече е взета по моите нива (преди стратегията да влезе) — не се взема втори път.
                if (k == 0 && t.firstDone) { t = t.copy(doneParts = t.doneParts + k); return }
                val weight = parts.indices.filter { it !in t.doneParts }.sumOf { parts[it].w }
                val lots = if (weight > 0) split(t.lots, p.w / weight) else null
                if (lots == null) {
                    t = t.copy(doneParts = t.doneParts + k)
                    note("auto:part:$k", "· ${REASONS[reason]}", "Стратегията затвори част на ${px(p.px)}, но ${Speech.r(t.lots)} лота не се делят — следя цялата позиция.",
                        "Твоята $side по $name стигна ${REASONS[reason]}.")
                } else {
                    t = partial(t, lots, p.px!!, p.at ?: now, reason, price, auto = true).copy(doneParts = t.doneParts + k, todo = t.todo - "$TODO_PART$k" + "$TODO_PART$k")
                    note("auto:part:$k", "· ${REASONS[reason]}", "Стратегията затвори част на ${px(p.px)} — затворих ${Speech.r(lots)} лота${cash(t.fills.last().money, t.currency).let { if (it.isEmpty()) "" else " ($it)" }}. " +
                        "Затвори ${Speech.r(lots)} лота и при брокера. Остават ${Speech.r(t.lots)} лота.", "Твоята $side по $name стигна ${REASONS[reason]}. Затвори ${Speech.r(lots)} лота при брокера.")
                }
            }
            val newly = left.filter { parts[it].px != null }.sortedBy { parts[it].at ?: Long.MAX_VALUE }
            if (s.status == "closed") {
                // Последните части са изходът; по-ранните (по-стар час на затваряне) са частични.
                val lastAt = newly.maxOf { parts[it].at ?: Long.MAX_VALUE }
                newly.filter { (parts[it].at ?: Long.MAX_VALUE) < lastAt }.forEach(::take)
                val rest = newly.filter { it !in t.doneParts }
                val w = rest.sumOf { parts[it].w }
                val exit = if (w > 0) rest.sumOf { parts[it].w * parts[it].px!! } / w else parts[rest.last()].px!!
                closed(exit, s.exitTime ?: now, reasonOf(s.reason), strategy = Speech.reason(s.reason))
                return Tracked(t.copy(doneParts = t.doneParts + rest, checkedTo = lastBar ?: t.checkedTo), true, notes)
            }
            newly.forEach(::take)
            val ns = s.stop
            if (ns != null && (t.stop == null || abs(ns - t.stop!!) > eps)) {
                // Стоп на входа или на печалба (напр. преместен преди новина) не се връща назад към по-далечния стоп на стратегията.
                val back = t.stop?.let { cur -> (cur - t.entry) * t.dir >= -eps && (ns - cur) * t.dir < 0 } == true
                // Малките премествания (плъзгащ стоп на всяка свещ) не се казват: стопът при брокера и в дневника остава последният казан.
                if (!back && meaningful(t, ns)) {
                    val was = t.stop
                    t = t.copy(stop = ns, modelStop = ns, alerts = t.alerts - "sl", todo = t.todo - TODO_STOP + TODO_STOP)
                    val why = stopWhy(t, ns)
                    val text = "Премести стопа на ${px(ns)} при брокера$why."
                    val last = notes.lastOrNull()
                    // Частично затваряне и нов стоп наведнъж — едно съобщение.
                    if (last != null && last.key.startsWith("auto:part:")) notes[notes.size - 1] = last.copy(body = last.body + " " + text, speech = last.speech + " Премести стопа на " + px(ns) + ".")
                    else note("stop:" + px(ns), "· премести стопа", "Стратегията премести стопа на ${px(ns)} (беше ${px(was)})$why. Премести го и при брокера — в дневника вече е преместен.",
                        "Твоята $side по $name: премести стопа на ${px(ns)}.")
                } else t = t.copy(modelStop = ns)
            }
            if (s.tp1 != t.tp1 || s.tp2 != t.tp2) t = t.copy(tp1 = s.tp1, tp2 = s.tp2)
            Entry.minutesLeft(s, now)?.takeIf { it in 1..15 }?.let { m ->
                val hour = Entry.closeHour(s) ?: 0
                note("time:" + MarketTime.sofia(now).toLocalDate(), "· излиза след $m мин", "Стратегията затваря сделката до %02d:00 — ще я затворя в дневника на нейната цена. Затвори я и при брокера.".format(hour),
                    "След $m минути стратегията затваря сделката по $name. Затвори я и при брокера.")
            }
            return Tracked(t.copy(checkedTo = lastBar ?: t.checkedTo), true, notes)
        }

        // ——— Моите нива ———
        fun past(level: Double, x: Double) = (x - level) * t.dir <= 0
        fun reach(level: Double, x: Double) = (x - level) * t.dir >= 0
        fun stopReason(level: Double) = if (abs(level - t.entry) <= eps) "be" else "sl"
        data class Goal(val level: Double, val reason: String, val final: Boolean)
        fun target(): Goal? {
            val a = t.tp1
            val b = t.tp2
            return when {
                a != null && b != null -> if (!t.firstDone) Goal(a, "tp1", false) else Goal(b, "tp2", true)
                a != null -> Goal(a, "tp1", true)
                b != null -> Goal(b, "tp2", true)
                else -> null
            }
        }
        // Цел 1 при две цели: половината и стопът на входа (ако така е по-добре от сегашния).
        fun first(level: Double, at: Long) {
            val lots = split(t.lots, 0.5)
            val be = t.entry.takeIf { e -> t.stop.let { it == null || (e - it) * t.dir > eps } }
            val move = be?.let { " Стопът отива на входа ${px(it)} — премести го и при брокера." } ?: ""
            val stopTodo = if (be != null) listOf(TODO_STOP) else emptyList()
            if (lots == null) {
                t = t.copy(stop = be ?: t.stop, alerts = t.alerts + MyTrade.DONE_TP1, todo = t.todo - stopTodo.toSet() + stopTodo)
                note("auto:part:0", "· цел 1", "Цената стигна цел 1 ${px(level)}, но ${Speech.r(t.lots)} лота не се делят — цялата позиция остава до цел 2.$move",
                    "Твоята $side по $name стигна първата цел.")
            } else {
                t = partial(t, lots, level, at, "tp1", price, auto = true).copy(stop = be ?: t.stop, todo = t.todo - stopTodo.toSet() - "${TODO_PART}0" + "${TODO_PART}0" + stopTodo)
                note("auto:part:0", "· цел 1", "Затворих половината (${Speech.r(lots)} лота) на ${px(level)}${cash(t.fills.last().money, t.currency).let { if (it.isEmpty()) "" else " · $it" }}. " +
                    "Остават ${Speech.r(t.lots)} лота до цел 2 ${px(t.tp2)}.$move Затвори половината и при брокера.",
                    "Твоята $side по $name стигна първата цел. Затвори половината и при брокера.")
            }
        }
        /** Една свещ (или текущата цена: o = h = l, без прескок). true — сделката е затворена. */
        fun bar(o: Double, h: Double, l: Double, at: Long, gaps: Boolean): Boolean {
            val adverse = if (t.dir > 0) l else h
            val favorable = if (t.dir > 0) h else l
            t.stop?.let { st -> if (gaps && past(st, o)) { closed(o, at, stopReason(st), gap = abs(o - st) > eps); return true } }
            var tg = target()
            if (gaps && tg != null && reach(tg.level, o)) {
                if (tg.final) { closed(o, at, tg.reason); return true }
                first(o, at)
                tg = target()
            }
            val stopHit = t.stop?.let { past(it, adverse) } ?: false
            val targetHit = tg != null && reach(tg.level, favorable)
            if (stopHit) { closed(t.stop!!, at, stopReason(t.stop!!), unclear = targetHit); return true }
            if (!targetHit) return false
            if (tg!!.final) { closed(tg.level, at, tg.reason); return true }
            first(tg.level, at)
            // След цел 1 в същата свещ: стопът на входа и/или цел 2. Редът вътре в свещта не е известен — при стопа е „неясно“.
            val beHit = t.stop?.let { past(it, adverse) } ?: false
            val second = target()
            if (beHit) { closed(t.stop!!, at, stopReason(t.stop!!), unclear = true); return true }
            if (second != null && reach(second.level, favorable)) { closed(second.level, at, second.reason); return true }
            return false
        }
        // Свещта, в която е входът, се пропуска: върхът и дъното ѝ може да са преди входа. Последната проверена свещ се проверява пак
        // (може още да расте), но без прескок: отварянето ѝ вече е сравнено с нивата отпреди (стопът може да е преместен в нея).
        val seen = t.checkedTo
        val from = max(t.openedAt, seen ?: 0)
        for (b in bars) {
            if (b.time < from) continue
            if (bar(b[1], b[2], b[3], min(now, b.time + 900), gaps = seen == null || b.time > seen)) return Tracked(t.copy(checkedTo = b.time), false, notes)
        }
        t = t.copy(checkedTo = lastBar?.takeIf { it >= from } ?: t.checkedTo)
        if (quote != null && quote.time >= t.openedAt && now - quote.time <= 3 * 3600 && bar(quote.price, quote.price, quote.price, quote.time, gaps = false))
            return Tracked(t, false, notes)

        // ——— Смесено: стопът следва стратегията — само към по-малък риск и когато си струва; целите остават мои ———
        // След свещите: новият стоп важи за следващите (по-старите може да са били преди стратегията да го премести).
        if (t.stopFollow && s != null && s.status == "open" && s.fillTime != null) {
            s.stop?.let { ns ->
                val was = t.stop
                val tighter = was == null || (ns - was) * t.dir > eps
                if (tighter && meaningful(t, ns)) {
                    val risk = t.risk ?: abs(t.entry - ns).takeIf { (t.entry - ns) * t.dir > 0 }
                    t = t.copy(stop = ns, modelStop = ns, risk = risk, alerts = t.alerts - "sl", todo = t.todo - TODO_STOP + TODO_STOP)
                    note("stop:" + px(ns), "· премести стопа",
                        (if (was == null) "Стопът на стратегията е ${px(ns)} — сложи го и при брокера."
                            else "Стратегията премести стопа на ${px(ns)} (твоят беше ${px(was)})${stopWhy(t, ns)}. Премести го и при брокера — в дневника вече е преместен.") +
                            " Целите ти остават.",
                        "Твоята $side по $name: премести стопа на ${px(ns)}.")
                } else t = t.copy(modelStop = ns)
            }
            Entry.minutesLeft(s, now)?.takeIf { it in 1..15 }?.let { m ->
                val hour = Entry.closeHour(s) ?: 0
                note("time:" + MarketTime.sofia(now).toLocalDate(), "· стратегията излиза след $m мин",
                    "Стратегията затваря до %02d:00. Целите са твои, затова не я затварям сам — по-сигурно е да я затвориш и ти (и тук с „Затвори“).".format(hour),
                    "След $m минути стратегията затваря сделката по $name. По-сигурно е да я затвориш и ти.")
            }
        }
        return Tracked(t, false, notes)
    }

    /**
     * Проверка при всяко обновяване на цените. auto — автоматично следене (виж track): затваря в дневника и казва какво да направиш при брокера.
     * Без него, както и за върната сделка (hold) — само напомняния: брокерът може да е затворил на друга цена и сделката се отбелязва ръчно.
     * bars — 15-минутните свещи на инструмента. many — сметките са няколко: в известието пише за коя е.
     * Всяко известие е „💼 Твоята сделка“ и гласът започва с „Твоята …“ — да е ясно, че е за сделка от „Влязох“, а не само сигнал.
     */
    fun check(book: TradeBook, quotes: Map<String, Quote>, signals: List<Signal>, now: Long, speak: Boolean,
              auto: Boolean = false, many: Boolean = false, bars: (String) -> List<Bar> = { emptyList() }): Pair<TradeBook, List<Announcement>> {
        val out = ArrayList<Announcement>()
        // Един сигнал в няколко сметки: едно напомняне с броя сметки, а не по едно за всяка.
        val groups = LinkedHashMap<String, Int>()
        val ids = ArrayList<MutableList<String>>()
        val accountOf = ArrayList<String>()
        val byId = signals.associateBy { it.id }
        val price = { p: String -> quotes[p]?.price }
        val cache = HashMap<String, List<Bar>>()
        val done = ArrayList<MyTrade>()
        val open = book.open.mapNotNull { t0 ->
            var t = t0
            fun alert(key: String, title: String, body: String, speech: String) {
                if (key in t.alerts) return
                t = t.copy(alerts = t.alerts + key)
                val group = "${t.signalId}|${t.paper}|$key"
                val seen = groups[group]
                if (seen != null) { ids[seen].add(t.id); return }
                groups[group] = out.size
                ids.add(mutableListOf(t.id))
                accountOf.add(t.accountName)
                val who = MyNews.MINE + if (t.paper) " Сделка на хартия" else " Твоята сделка"
                val voice = if (t.paper) speech.replaceFirst("Твоята", "Твоята хартиена") else speech
                val said = if (voice.isBlank() || voice.startsWith("Твоята")) voice
                    else (if (t.paper) "Твоята сделка на хартия: " else "Твоята сделка: ") + voice.replaceFirstChar { it.lowercase() }
                out.add(Announcement("trade:${t.id}:$key", "trade", now, title.replaceFirst("Моята сделка", who), body, said, speak, true, t.pair, about = listOf(t.id)))
            }
            val q = quotes[t.pair]
            val name = t.pairName
            val side = if (t.dir > 0) "покупка" else "продажба"
            val s = byId[t.signalId]
            var mirrored = false
            // Индекс или петрол: цената при брокера е различна (CFD) — не го затварям сам, само напомням (по-долу).
            if (auto && !t.held && !cfd(t)) {
                val res = track(t, s, cache.getOrPut(t.pair) { bars(t.pair) }, q, now, price)
                t = res.trade
                mirrored = res.mirrored
                for (n in res.notes) alert(n.key, n.title, n.body, n.speech)
                if (!t.open) { done.add(t); return@mapNotNull null }
            } else if (q != null && now - q.time <= 3 * 3600) {
                val p = pnl(t, q.price, price)
                val money = p.money?.let { " (" + (if (it >= 0) "+" else "−") + Speech.r(abs(it)) + " ${t.currency})" } ?: ""
                val px = Speech.price(q.price, t.pair)
                // При CFD цената тук (OANDA) и при брокера се различават — казвам го, за да провериш там.
                val where = if (cfd(t)) " (по цената от OANDA — при брокера може да е малко различна)" else ""
                val closeIt = " Ако брокерът я е затворил — отбележи „Затвори“ в Моите сделки."
                if (touched(t, t.stop, q.price, false))
                    alert("sl", "Моята сделка · $name стигна стопа", "Цена $px$where · стоп ${Speech.price(t.stop, t.pair)}$money.$closeIt",
                        "Твоята $side по $name стигна стопа. Провери при брокера и я отбележи като затворена.")
                else if (touched(t, t.tp2, q.price, true))
                    alert("tp2", "Моята сделка · $name стигна цел 2", "Цена $px$where · цел 2 ${Speech.price(t.tp2, t.pair)}$money.$closeIt", "Твоята $side по $name стигна втората цел.")
                else if (touched(t, t.tp1, q.price, true))
                    alert("tp1", "Моята сделка · $name стигна цел 1", "Цена $px$where · цел 1 ${Speech.price(t.tp1, t.pair)}$money. " +
                        when {
                            t.follow -> "Стратегията обикновено мести стопа на входа."
                            t.tp2 != null && !t.firstDone -> "При две цели: затвори половината и премести стопа на входа — при брокера и тук."
                            else -> closeIt.trim()
                        }, "Твоята $side по $name стигна първата цел.")
            }
            // Стратегията, когато не я следвам: само напомняния за изхода и стопа ѝ.
            if (s != null && !mirrored) {
                if (s.status == "closed" || s.status == "cancelled") {
                    val mine = if (auto && !t.held) " Твоите стоп и цели остават — следя ги." else ""
                    alert("exit", "Моята сделка · стратегията излезе от $name", "${t.strategyName}: ${Speech.reason(s.reason)}" + (s.r?.let { " · моделът ${Speech.r(it)}R" } ?: "") + ". Помисли дали да затвориш и ти.$mine",
                        "Стратегията ${t.strategyName} излезе от сделката по $name. Помисли дали да затвориш и ти.")
                } else if (s.status == "open" && s.stop != null && t.modelStop.let { it != null && abs(s.stop - it) > 1e-9 }) {
                    val to = Speech.price(s.stop, t.pair)
                    val mineStop = Speech.price(t.stop, t.pair)
                    val half = (Instruments.get(t.pair)?.pip ?: 1e-4) * 0.5
                    val mixed = t.stopFollow && !t.held
                    val following = (t.follow || mixed) && !t.held
                    // „Следвай стратегията“ без автоматичното следене — местиш го ти, но само когато си струва (meaningful).
                    // Смесено — също, но само към по-малък риск (по-далечен стоп не се казва).
                    // „Моите нива“ (или върната) — твоят остава; казва се само първият път, когато стопът на стратегията стигне входа.
                    // Моят стоп е на входа или на печалба (напр. преместен преди новина), а нейният е по-назад — не се казва да го върнеш.
                    val behind = t.stop?.let { cur -> (cur - t.entry) * t.dir >= -half && (s.stop - cur) * t.dir < 0 } == true
                    val tighter = t.stop.let { it == null || (s.stop - it) * t.dir > half }
                    val tell = if (following) !behind && meaningful(t, s.stop) && (!mixed || tighter)
                        else (s.stop - t.entry) * t.dir >= -half && (t.modelStop!! - t.entry) * t.dir < -half
                    if (tell && following) {
                        // Следваш стопа ѝ (без автоматичното следене): в дневника се мести и тук — както ти казвам да го направиш при брокера.
                        alert("stop:$to", "Моята сделка · нов стоп за $name", "Стратегията премести стопа на $to${stopWhy(t, s.stop)}. " +
                            (if (t.stop == null) "Сложи го при брокера — тук вече е сложен." else "Премести го при брокера (твоят беше $mineStop) — тук вече е преместен.") +
                            (if (mixed) " Целите ти остават." else ""), "Стратегията премести стопа по $name на $to. Премести го при брокера.")
                        val risk = t.risk ?: abs(t.entry - s.stop).takeIf { (t.entry - s.stop) * t.dir > 0 }
                        t = t.copy(stop = s.stop, risk = risk, alerts = t.alerts - "sl", todo = t.todo - TODO_STOP + TODO_STOP)
                    } else if (tell) alert("stop:be", "Моята сделка · нов стоп за $name", "Стратегията премести стопа на $to. Ти следиш твоите нива — твоят стоп остава $mineStop. " +
                        "Ако искаш като нея — премести и ти стопа на входа („Стоп и цели“).", "Стратегията премести стопа по $name на $to. Твоят стоп остава $mineStop.")
                    t = t.copy(modelStop = s.stop)
                } else if (s.status == "open" && t.modelStop == null && s.stop != null) t = t.copy(modelStop = s.stop)
            }
            t
        }
        // Заглавията на групираните: „· 3 сметки“; при една сметка (от няколко) — коя е.
        val grouped = out.mapIndexed { i, a ->
            val n = ids[i].size
            when {
                n > 1 -> a.copy(title = a.title + " · $n сметки", about = ids[i])
                many && accountOf[i].isNotBlank() -> a.copy(body = "${accountOf[i]}: " + a.body)
                else -> a
            }
        }
        return book.copy(open = open, closed = (done + book.closed).take(3000)) to grouped
    }

    /**
     * Напомняния за отворените истински сделки извън правилата на prop фирмите (тях ги напомня Prop.reminders):
     * важна новина до Guide.NEWS_LEAD мин за валута на сделката (с указание какво да направиш) и петък следобед (по Ню Йорк) —
     * уикендът с прескок покрай стопа. move — редът „колко мести новината“ (Chance.moveLine); advise — указанието (Guide.beforeNews).
     */
    fun reminders(book: TradeBook, accounts: List<PropAccount>, events: List<CalendarEvent>, now: Long, speak: Boolean,
                  move: (CalendarEvent, MyNews.Group) -> String? = { _, _ -> null }, advise: (CalendarEvent, MyNews.Group) -> List<String> = { _, _ -> emptyList() },
                  covered: (CalendarEvent) -> Boolean = { false }): List<Announcement> {
        val byId = accounts.associateBy { it.id }
        val open = book.open.filter { !it.paper }
        if (open.isEmpty()) return emptyList()
        val out = ArrayList<Announcement>()
        fun names(l: List<MyTrade>) = l.map { it.pairName }.distinct().joinToString()
        val news = open.filter { t -> t.account?.let { byId[it] }?.let { !Prop.newsCovered(it) } ?: true }
        // Когато идва общото напомняне за новината (covered), то казва и как засяга сделките — отделно не трябва.
        for (e in events.filter { it.high && it.time in now..(now + Guide.NEWS_LEAD * 60 + 450) && !covered(it) }) {
            val hit = news.filter { Impact.touches(it.pair, e.currency) }
            if (hit.isEmpty()) continue
            val m = (e.time - now + 30) / 60
            val how = MyNews.before(e, hit, advise = { g -> advise(e, g) }) { g -> move(e, g) }
            out.add(Announcement("trades:news:${e.id}", "trade", now, "${MyNews.MINE} Новина след $m мин · ${e.currency}",
                "${e.titleBg.ifEmpty { e.title }} в ${MarketTime.label(e.time, now)}.\n" + how?.lines.orEmpty().joinToString("\n"),
                "След $m минути важна новина за ${e.currency}. " + (how?.speech ?: "Имаш отворена сделка по ${names(hit)}."), speak, true, hit.first().pair, about = hit.map { it.id }))
        }
        val ny = java.time.Instant.ofEpochSecond(now).atZone(MarketTime.NEW_YORK)
        if (ny.dayOfWeek == java.time.DayOfWeek.FRIDAY && ny.hour in 13..16) {
            val weekend = open.filter { t -> t.account?.let { byId[it] }?.let { !Prop.weekendCovered(it) } ?: true }
            if (weekend.isNotEmpty()) out.add(Announcement("trades:weekend:${ny.toLocalDate()}", "trade", now, "${MyNews.MINE} Петък · " + (if (weekend.size == 1) "1 отворена сделка" else "${weekend.size} отворени сделки"),
                "${names(weekend)} " + (if (weekend.size == 1) "остава през уикенда, ако не я затвориш." else "остават през уикенда, ако не ги затвориш.") + " В понеделник цената може да отвори с прескок покрай стопа — загубата тогава е по-голяма от плана. За суинг стратегиите това е нормално; реши сега, не в последната минута.",
                "Петък е. " + (if (weekend.size == 1) "Имаш отворена сделка. Реши дали да я държиш през уикенда." else "Имаш ${weekend.size} отворени сделки. Реши дали да ги държиш през уикенда."),
                speak, true, weekend.first().pair, about = weekend.map { it.id }))
        }
        return out
    }
}
