package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.abs

/**
 * Моя сделка: записва се с бутона „Влязох“ при сигнал. Пази по кой сигнал е влязъл потребителят, на каква цена и с колко лота,
 * за да следи печалбата/загубата и да напомни при стоп, цел или изход на стратегията. Брокерът не се пипа — всичко е само в телефона.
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
    /** tp1, tp2, sl, signal, manual */
    val exitReason: String? = null,
    val money: Double? = null,
    val r: Double? = null,
    /** Изпратените напомняния (sl, tp1, tp2, exit, stop:…), за да не се повтарят. */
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
) {
    val open: Boolean get() = status == "open"
}

@Serializable
data class TradeBook(val open: List<MyTrade> = emptyList(), val closed: List<MyTrade> = emptyList()) {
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
    val REASONS = mapOf("tp1" to "цел 1", "tp2" to "цел 2", "sl" to "стоп", "signal" to "изход на стратегията", "manual" to "ръчно")

    fun load(file: File): TradeBook = runCatching { JSON.decodeFromString(TradeBook.serializer(), file.readText()) }.getOrDefault(TradeBook())
    fun save(file: File, book: TradeBook) = writeAtomic(file, JSON.encodeToString(TradeBook.serializer(), book))

    /**
     * Нова сделка по сигнал. Стопът и целите са предложени от сигнала, но потребителят може да ги промени.
     * В сметка „на хартия“ сделката е хартиена. suggested/riskPct/overrode — какво каза пазачът (за „по правилата“).
     */
    fun open(signal: Signal, dir: Int, entry: Double, lots: Double, stop: Double?, tp1: Double?, tp2: Double?, now: Long, currency: String, note: String = "",
             account: PropAccount? = null, suggested: Double? = null, riskPct: Double? = null, overrode: Boolean = false): MyTrade =
        MyTrade(Calendar.id(signal.id, "trade" + (account?.id ?: ""), now), signal.id, signal.strategy, signal.strategyName, signal.pair, signal.pairName.ifEmpty { Instruments.get(signal.pair)?.name ?: signal.pair },
            signal.tf, signal.tfLabel, dir, entry, lots, stop, tp1, tp2, now, stop?.let { abs(entry - it) }?.takeIf { it > 0 }, signal.stop, account?.currency ?: currency, note,
            account = account?.id, accountName = account?.name.orEmpty(), paper = account?.paper == true, suggestedLots = suggested, riskPct = riskPct, overrode = overrode)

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

    fun pnl(t: MyTrade, price: Double, quote: (String) -> Double?): Pnl {
        val inst = Instruments.get(t.pair) ?: return Pnl(0.0, null, null, t.currency)
        val move = (price - t.entry) * t.dir
        val conv = Risk.rate(inst.quote, t.currency) { p -> if (p == t.pair) price else quote(p) }
        return Pnl(move / inst.pip, conv?.let { move * inst.contract * t.lots * it }, t.risk?.let { move / it }, t.currency)
    }

    fun add(book: TradeBook, t: MyTrade) = book.copy(open = listOf(t) + book.open)

    fun update(book: TradeBook, t: MyTrade) = book.copy(open = book.open.map { if (it.id == t.id) t else it }, closed = book.closed.map { if (it.id == t.id) t else it })

    fun delete(book: TradeBook, id: String) = book.copy(open = book.open.filter { it.id != id }, closed = book.closed.filter { it.id != id })

    fun close(book: TradeBook, id: String, price: Double, now: Long, reason: String, quote: (String) -> Double?): TradeBook {
        val t = book.open.firstOrNull { it.id == id } ?: return book
        val p = pnl(t, price, quote)
        val done = t.copy(status = "closed", exitPrice = price, closedAt = now, exitReason = reason, money = p.money, r = p.r)
        return book.copy(open = book.open.filter { it.id != id }, closed = (listOf(done) + book.closed).take(3000))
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

    /**
     * Проверка при всяко обновяване на цените: стоп, цел 1 и 2, изход или преместен стоп на стратегията.
     * Сделката не се затваря сама — брокерът може да е затворил на друга цена; напомнянето казва да я отбележиш.
     */
    fun check(book: TradeBook, quotes: Map<String, Quote>, signals: List<Signal>, now: Long, speak: Boolean): Pair<TradeBook, List<Announcement>> {
        val out = ArrayList<Announcement>()
        // Един сигнал в няколко сметки: едно напомняне с броя сметки, а не по едно за всяка.
        val groups = LinkedHashMap<String, Int>()
        val byId = signals.associateBy { it.id }
        val price = { p: String -> quotes[p]?.price }
        val open = book.open.map { t0 ->
            var t = t0
            fun alert(key: String, title: String, body: String, speech: String) {
                if (key in t.alerts) return
                t = t.copy(alerts = t.alerts + key)
                val group = "${t.signalId}|${t.paper}|$key"
                val seen = groups[group]
                if (seen != null) { groups[group] = seen + 1; return }
                groups[group] = 1
                val who = if (t.paper) "Сделка на хартия" else "Моята сделка"
                out.add(Announcement("trade:${t.id}:$key", "trade", now, title.replaceFirst("Моята сделка", who), body, if (t.paper) speech.replaceFirst("Твоята", "Твоята хартиена") else speech, speak, true, t.pair))
            }
            val q = quotes[t.pair]
            val name = t.pairName
            val side = if (t.dir > 0) "покупка" else "продажба"
            if (q != null && now - q.time <= 3 * 3600) {
                val p = pnl(t, q.price, price)
                val money = p.money?.let { " (" + (if (it >= 0) "+" else "−") + Speech.r(abs(it)) + " ${t.currency})" } ?: ""
                val px = Speech.price(q.price, t.pair)
                if (touched(t, t.stop, q.price, false))
                    alert("sl", "Моята сделка · $name стигна стопа", "Цена $px · стоп ${Speech.price(t.stop, t.pair)}$money. Ако брокерът я е затворил — отбележи „Затвори“ в Моите сделки.",
                        "Твоята $side по $name стигна стопа. Провери при брокера и я отбележи като затворена.")
                else if (touched(t, t.tp2, q.price, true))
                    alert("tp2", "Моята сделка · $name стигна цел 2", "Цена $px · цел 2 ${Speech.price(t.tp2, t.pair)}$money.", "Твоята $side по $name стигна втората цел.")
                else if (touched(t, t.tp1, q.price, true))
                    alert("tp1", "Моята сделка · $name стигна цел 1", "Цена $px · цел 1 ${Speech.price(t.tp1, t.pair)}$money. Стратегията обикновено мести стопа на входа.",
                        "Твоята $side по $name стигна първата цел.")
            }
            val s = byId[t.signalId]
            if (s != null) {
                if (s.status == "closed" || s.status == "cancelled") {
                    alert("exit", "Моята сделка · стратегията излезе от $name", "${t.strategyName}: ${Speech.reason(s.reason)}" + (s.r?.let { " · моделът ${Speech.r(it)}R" } ?: "") + ". Помисли дали да затвориш и ти.",
                        "Стратегията ${t.strategyName} излезе от сделката по $name. Помисли дали да затвориш и ти.")
                } else if (s.status == "open" && s.stop != null && t.modelStop.let { it != null && abs(s.stop - it) > 1e-9 }) {
                    val key = "stop:" + Speech.price(s.stop, t.pair)
                    alert(key, "Моята сделка · нов стоп за $name", "Стратегията премести стопа на ${Speech.price(s.stop, t.pair)} (твоят е ${Speech.price(t.stop, t.pair)}).",
                        "Стратегията премести стопа по $name на ${Speech.price(s.stop, t.pair)}.")
                    t = t.copy(modelStop = s.stop)
                } else if (s.status == "open" && t.modelStop == null && s.stop != null) t = t.copy(modelStop = s.stop)
            }
            t
        }
        // Заглавията на групираните: „· 3 сметки“
        val counts = groups.values.toList()
        val grouped = out.mapIndexed { i, a -> counts.getOrNull(i)?.takeIf { it > 1 }?.let { a.copy(title = a.title + " · $it сметки") } ?: a }
        return book.copy(open = open) to grouped
    }
}
