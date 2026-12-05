package bg.tradepulse24.engine

import kotlin.math.abs

/**
 * „Мога ли да вляза сега?“ — съветът от стария сайт (fx-entry.js), пренесен в приложението.
 * Цената се мери в R (рискове) от входа на модела: 0 = на входа, +0,5 = избягала с половин риск в посоката на сделката.
 */
object Entry {
    /** Прагове в R: до „ok“ може, до „late“ — изчакай връщане, от „late“ нагоре — късно. */
    const val OK = 0.15
    const val LATE = 0.5
    const val AGAINST = 0.25
    const val TOO_CLOSE = 0.75
    const val LAST_MINUTES = 60

    enum class Kind { ENTER, WAIT, LATE, AGAINST, TOO_CLOSE, STOPPED, PLACE, VOID, NEWS }

    data class Advice(
        val kind: Kind,
        /** Къде е цената в R спрямо входа на модела. */
        val e: Double,
        /** Цена, на която да влезеш / да сложиш поръчката. */
        val level: Double? = null,
        /** Buy, Sell, Buy Stop, Buy Limit, Sell Stop, Sell Limit. */
        val order: String? = null,
        val headline: String,
        val detail: String,
    ) {
        /** Зелено — може, жълто — изчакай, червено — не. */
        val tone: Int get() = when (kind) { Kind.ENTER, Kind.PLACE -> 1; Kind.WAIT, Kind.AGAINST, Kind.NEWS -> 0; else -> -1 }
    }

    fun orderName(dir: Int, level: Double?, price: Double, tolerance: Double = 0.0): String {
        if (level == null || abs(level - price) <= tolerance) return if (dir == 1) "Buy" else "Sell"
        return if (dir == 1) (if (level > price) "Buy Stop" else "Buy Limit") else (if (level < price) "Sell Stop" else "Sell Limit")
    }

    private fun kindName(dir: Int, type: String) = when (type) {
        "market" -> if (dir == 1) "Buy" else "Sell"
        "limit" -> if (dir == 1) "Buy Limit" else "Sell Limit"
        else -> if (dir == 1) "Buy Stop" else "Sell Stop"
    }

    private val CLOSE = Regex("""затваря[^.]*?\b(\d{1,2}):00""", RegexOption.IGNORE_CASE)

    /** Часът (по София), до който стратегията затваря сделката, ако го има в правилата. */
    fun closeHour(signal: Signal): Int? = signal.exitRules.firstNotNullOfOrNull { CLOSE.find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it in 0..23 }

    /** Минути до часа на затваряне днес (по София) или null. */
    fun minutesLeft(signal: Signal, now: Long): Int? {
        val hour = closeHour(signal) ?: return null
        val local = MarketTime.sofia(now)
        val close = local.withHour(hour).withMinute(0).withSecond(0).withNano(0)
        if (signal.fillTime != null && MarketTime.sofia(signal.fillTime).toLocalDate() != local.toLocalDate()) return null
        val left = (close.toEpochSecond() - now) / 60
        return left.toInt()
    }

    /**
     * Съвет за сигнала при текуща цена. Null, ако няма цена или сигналът не е текущ.
     * news/guardMinutes: до guardMinutes мин преди и след важна новина за валутите на инструмента съветът „може“ става „изчакай“.
     */
    fun advice(signal: Signal, price: Double?, now: Long, news: List<CalendarEvent> = emptyList(), guardMinutes: Int = 0): Advice? {
        val base = baseAdvice(signal, price, now) ?: return null
        if (base.tone < 1) return base
        val g = Impact.guard(signal.pair, news, now, guardMinutes) ?: return base
        val e = g.event
        val name = e.titleBg.ifEmpty { e.title }
        val at = MarketTime.sofia(e.time + guardMinutes * 60L)
        val resume = "%02d:%02d".format(at.hour, at.minute)
        val head = if (g.before) "Изчакай — след ${g.minutes} мин новина за ${e.currency}" else "Изчакай — преди ${g.minutes} мин излезе новина за ${e.currency}"
        val effect = Impact.forSignal(signal, e)?.let { " $it" } ?: ""
        return base.copy(kind = Kind.NEWS, headline = head,
            detail = "${e.currency} $name.$effect Около важна новина цената скача и стоповете се удрят случайно. Провери пак след $resume — тогава съветът е: „${base.headline}“.")
    }

    private fun baseAdvice(signal: Signal, price: Double?, now: Long): Advice? {
        if (price == null || !signal.current) return null
        if (signal.status == "open") return open(signal, price, now)
        // Две поръчки (в двете посоки): за редa се показва задействаната, иначе „сложи“, а „отменена“ — последно.
        val list = signal.orders.mapNotNull { forOrder(signal, it, price, now) }
        if (list.size > 1 && list.all { it.kind == Kind.PLACE })
            return list[0].copy(headline = "Може — сложи двете поръчки", detail = list.joinToString(" ") { "${it.order} на ${Speech.price(it.level, signal.pair)}." } +
                " Която се задейства първа, отменя другата.")
        return list.minByOrNull { when (it.kind) { Kind.PLACE -> 1; Kind.VOID -> 2; else -> 0 } }
    }

    private fun open(s: Signal, price: Double, now: Long): Advice? {
        val d = s.dir ?: return null
        val fill = s.fillPrice ?: return null
        val stop0 = s.stop0 ?: s.stop ?: return null
        val stopNow = s.stop ?: stop0
        return model(s.pair, d, fill, stop0, stopNow, listOfNotNull(s.tp1, s.tp2), s.parts.any { it.px != null }, minutesLeft(s, now), price)
    }

    /** Съвет за една от чакащите поръчки на сигнала. */
    fun forOrder(s: Signal, o: Order, price: Double?, now: Long): Advice? {
        if (price == null) return null
        val entry = o.entry ?: return null
        val stop = o.stop ?: return null
        val d = o.dir
        val risk = abs(entry - stop)
        if (risk <= 0) return null
        val x = (price - entry) * d / risk
        val name = kindName(d, o.type)
        val many = s.orders.count { it.entry != null } > 1
        if ((price - stop) * d <= 0) return Advice(Kind.VOID, x, null, null, "Не влизай — цената мина стопа",
            "Цената вече е отвъд стопа на поръчката (${Speech.price(stop, s.pair)}). Моделът се отменя.")
        val reached = o.type == "market" || (if (o.type == "limit") x <= 0 else x >= 0)
        if (!reached) {
            val near = abs(x) <= 0.1
            val both = if (many) " Сложи и двете поръчки — която се задейства първа, отменя другата." else ""
            return Advice(Kind.PLACE, x, entry, name, "Може — сложи $name на ${Speech.price(entry, s.pair)}",
                "Входът още не е достигнат" + (if (near) ", цената е съвсем близо" else "") + ". Поръчката влиза сама, ако цената стигне нивото.$both")
        }
        return model(s.pair, d, entry, stop, stop, listOfNotNull(o.tp1, o.tp2), false, minutesLeft(s, now), price)
    }

    /** Ядрото на FX.entryAdvice: dir, входа на модела, първоначалния и текущия стоп, целите. */
    fun model(pair: String, d: Int, fill: Double, stop0: Double, stopNow: Double, targets: List<Double>, half: Boolean, minutesLeft: Int?, price: Double): Advice? {
        val risk = abs(fill - stop0)
        if (d !in listOf(1, -1) || risk <= 0) return null
        val e = (price - fill) * d / risk
        fun at(k: Double) = fill + d * k * risk
        fun p(v: Double) = Speech.price(v, pair)
        val market = if (d == 1) "Buy" else "Sell"
        val side = if (price > fill) "над" else "под"
        val where = if (abs(e) <= 0.02) "Цената е на входа на модела ${p(fill)}"
            else "Цената е ${Speech.r(abs(e))}R $side входа на модела ${p(fill)}" + (if (e > 0) " (в посоката на сделката)" else " (към стопа)")
        if ((price - stopNow) * d <= 0) return Advice(Kind.STOPPED, e, null, null, "Не влизай — стопът е ударен", "Цената е отвъд стопа ${p(stopNow)}. Сделката е приключила.")
        val target = targets.filter { (it - fill) * d > 0 }.minByOrNull { abs(it - fill) }
        val late = { why: String -> Advice(Kind.LATE, e, null, null, "Късно — не влизай", "$why $where.") }
        if (half) return late("Частта до първата цел вече е затворена.")
        if (target != null && (price - target) * d >= 0) return late("Цената вече стигна целта ${p(target)}.")
        if (abs(stopNow - stop0) > risk * 1e-6 && (stopNow - fill) * d >= -risk * 1e-6) return late("Стопът вече е преместен на входа или на печалба — моделът е напред.")
        if (minutesLeft != null && minutesLeft < LAST_MINUTES) return late(if (minutesLeft <= 0) "Часът за затваряне на стратегията мина." else "Остават $minutesLeft мин до затварянето на сделката.")
        if (e >= LATE) return late("Цената избяга с повече от половин риск — печалбата спрямо риска вече е лоша.")
        if (e > OK) {
            val level = at(OK)
            val order = orderName(d, level, price)
            return Advice(Kind.WAIT, e, level, order, "Изчакай — влез при ${p(level)}",
                "$where. Влизане сега намалява печалбата спрямо риска. Сложи $order на ${p(level)} със същия стоп ${p(stopNow)}.")
        }
        if (e >= -AGAINST) return Advice(Kind.ENTER, e, price, market, "Може — влез сега ($market)",
            "$where. Стоп ${p(stopNow)}" + (target?.let { ", цел ${p(it)}" } ?: "") + ".")
        val order = orderName(d, fill, price)
        if (-e >= TOO_CLOSE) return Advice(Kind.TOO_CLOSE, e, fill, order, "Не влизай сега — цената е до стопа",
            "$where. Твърде близо до стопа: малко движение и сделката е на загуба. Ако искаш, сложи $order на входа ${p(fill)}.")
        return Advice(Kind.AGAINST, e, fill, order, "Внимание — цената тръгна към стопа",
            "$where. По-добра цена, но движението е срещу сделката. По-сигурно: $order на входа ${p(fill)}.")
    }
}
