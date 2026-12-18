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
        /** Две противоположни чакащи поръчки — сложи и двете. */
        val both: Boolean = false,
    ) {
        /** Зелено — може, жълто — изчакай, червено — не. */
        val tone: Int get() = when (kind) { Kind.ENTER, Kind.PLACE -> 1; Kind.WAIT, Kind.AGAINST, Kind.NEWS -> 0; else -> -1 }
    }

    fun orderName(dir: Int, level: Double?, price: Double, tolerance: Double = 0.0): String {
        if (level == null || abs(level - price) <= tolerance) return if (dir == 1) "Buy" else "Sell"
        return if (dir == 1) (if (level > price) "Buy Stop" else "Buy Limit") else (if (level < price) "Sell Stop" else "Sell Limit")
    }

    /** „Buy Stop“, „Sell Limit“, „Buy“ — по посоката и вида на поръчката. */
    internal fun kindName(dir: Int, type: String) = when (type) {
        "market" -> if (dir == 1) "Buy" else "Sell"
        "limit" -> if (dir == 1) "Buy Limit" else "Sell Limit"
        else -> if (dir == 1) "Buy Stop" else "Sell Stop"
    }

    private val CLOSE = Regex("""затваря[^.]*?\b(\d{1,2}):00""", RegexOption.IGNORE_CASE)

    /**
     * До кога (минути след полунощ по София) стратегията държи дневната сделка. От Версия 10 — точно от двигателя (Signal.manage):
     * собственият час на стратегията или краят на свещта, която започва в 22:00; суинг вариантите нямат час, дори ако в правилата пише
     * „при дневна графика: затваряне до 22:00“. Без описание (стари записи) — по правилата.
     */
    fun closeAt(signal: Signal): Int? {
        signal.manage?.let { m -> return m.closeAt?.takeIf { it in 0 until 24 * 60 } }
        return signal.exitRules.firstNotNullOfOrNull { CLOSE.find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it in 0..23 }?.let { it * 60 }
    }

    /** Часът на затваряне (без минутите) или null. */
    fun closeHour(signal: Signal): Int? = closeAt(signal)?.let { it / 60 }

    /** „22:00“, „23:00“ — до кога се държи дневната сделка, или null. */
    fun closeLabel(signal: Signal): String? = closeAt(signal)?.let { "%02d:%02d".format(it / 60, it % 60) }

    /** Минути до часа на затваряне днес (по София) или null. */
    fun minutesLeft(signal: Signal, now: Long): Int? {
        val at = closeAt(signal) ?: return null
        val local = MarketTime.sofia(now)
        val close = local.withHour(at / 60).withMinute(at % 60).withSecond(0).withNano(0)
        if (signal.fillTime != null && MarketTime.sofia(signal.fillTime).toLocalDate() != local.toLocalDate()) return null
        val left = (close.toEpochSecond() - now) / 60
        return left.toInt()
    }

    /**
     * Съвет за сигнала при текуща цена. Null, ако няма цена или сигналът не е текущ.
     * news/guardMinutes: до guardMinutes мин преди и след важна новина за валутите на инструмента съветът „може“ става „изчакай“.
     */
    fun advice(signal: Signal, price: Double?, now: Long, news: List<CalendarEvent> = emptyList(), guardMinutes: Int = 0, beforeMinutes: Int = guardMinutes): Advice? {
        val base = baseAdvice(signal, price, now) ?: return null
        if (base.tone < 1) return base
        val g = Impact.guard(signal.pair, news, now, guardMinutes, beforeMinutes) ?: return base
        val e = g.event
        val name = e.titleBg.ifEmpty { e.title }
        val at = MarketTime.sofia(e.time + guardMinutes * 60L)
        val resume = "%02d:%02d".format(at.hour, at.minute)
        val head = if (g.before) "Изчакай — след ${g.minutes} мин новина за ${e.currency}" else "Изчакай — преди ${g.minutes} мин излезе новина за ${e.currency}"
        val effect = Impact.forSignal(signal, e)?.let { " " + it.replaceFirstChar { c -> c.uppercase() } } ?: ""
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
                " Която се задейства първа, отменя другата.", both = true)
        val best = list.minByOrNull { when (it.kind) { Kind.PLACE -> 1; Kind.VOID -> 2; else -> 0 } } ?: return null
        // Другата поръчка вече не важи (цената мина стопа ѝ) — сложи само тази; казва се защо, за да не се сложи и другата.
        if (best.kind == Kind.PLACE && list.any { it.kind == Kind.VOID }) return best.copy(detail = best.detail.substringBefore(" Сложи и двете") +
            " Само тази: " + voided(signal, price).joinToString(" ") { "$it." })
        return best
    }

    private fun open(s: Signal, price: Double, now: Long): Advice? {
        val d = s.dir ?: return null
        val fill = s.fillPrice ?: return null
        val stop0 = s.stop0 ?: s.stop ?: return null
        val stopNow = s.stop ?: stop0
        return model(s.pair, d, fill, stop0, stopNow, listOfNotNull(s.tp1, s.tp2), s.parts.any { it.px != null }, minutesLeft(s, now), price)
    }

    /**
     * Чакащите поръчки на сигнала, които вече не важат — цената мина стопа им: „Sell Stop 2630 — не: цената мина стопа ѝ (2641)“.
     * При две поръчки в двете посоки другата остава (сложи само нея).
     */
    fun voided(s: Signal, price: Double?): List<String> {
        if (price == null || s.status == "open") return emptyList()
        return s.orders.filter { o -> o.entry != null && o.stop != null && (price - o.stop) * o.dir <= 0 }.map { o ->
            "${kindName(o.dir, o.type)} ${Speech.price(o.entry, s.pair)} — не: цената мина стопа ѝ (${Speech.price(o.stop, s.pair)})"
        }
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

    /**
     * Изречението при сигнала: какво да направиш сега (action) и с колко лота; levels — стопът и целта, а при пауза за новина —
     * лотът след нея (само на екрана).
     * tone: 1 — може, 0 — изчакай, −1 — не. news — „изчакай“ заради новина (тогава отделното предупреждение за нея е излишно);
     * plan — поръчката и лотът (за „колко може да спечели“).
     */
    data class Verdict(val tone: Int, val icon: String, val action: String, val levels: String = "", val news: Boolean = false, val plan: Plan? = null,
                       /** Лотът, който изречението казва (за основната сметка); null — не казва лот. */
                       val lots: Double? = null,
                       /** Какъв е съветът за вход (ENTER, PLACE, WAIT…); null — „не“ на пазача или правилата. */
                       val kind: Kind? = null,
                       /** Двете поръчки (в двете посоки) важат — сложи и двете; false при една посока или когато другата вече не важи. */
                       val both: Boolean = false,
                       /** Защо „не“ (късно, стопът е ударен, до стопа…) — само на екрана, под указанието. */
                       val detail: String = "",
                       /**
                        * Лотът и защо е такъв (Версия 11): „📐 Лична: 0,02 лота = риск 5,5 $ (0,11% от 4 982 $) · стоп 43 пипса · 1 пипс = 0,13 $“ и
                        * какво го е намалило („✂ Лотът е намален: …“). На екрана и в известието.
                        */
                       val lot: List<String> = emptyList(),
                       /** Същото с една дума за гласа: „Лотът е намален заради дневния ти стоп.“ */
                       val lotSpoken: String = "",
                       /** Другите лимити под риска на сделка (не най-строгият) — за „Защо?“: „✂ Още един лимит — …“. */
                       val lotMore: List<String> = emptyList()) {
        val text: String get() = "$icon $action$levels"
        /** За глас: „Купи 0,05 лота сега. Стоп 2640, цел 2671.“ (+ защо лотът е намален) */
        val spoken: String get() = action + (if (levels.isBlank()) "." else ". " + levels.removePrefix(" · ").split(" · ").joinToString(", ").replaceFirstChar { it.uppercase() } + ".") +
            (if (lotSpoken.isBlank()) "" else " $lotSpoken")
    }

    /** Поръчката в изречението: посока, вход, стоп, цели и лотът от основната сметка (null — няма сметка или лотът е под 0,01). */
    data class Plan(val dir: Int, val entry: Double, val stop: Double?, val tp1: Double?, val tp2: Double?, val sizing: Sizing?)

    /**
     * Едно изречение за сигнала — за екрана, известието и гласа. main — основната сметка (null — няма сметка и лотът не се казва);
     * check — пазачът за нея (посока, вход, стоп); many — сметките са няколко (тогава се казва и името на основната).
     */
    fun verdict(s: Signal, a: Advice, main: PropStatus?, check: ((Int, Double, Double?) -> GuardResult)?, many: Boolean = false): Verdict {
        when (a.kind) {
            Kind.LATE, Kind.STOPPED, Kind.VOID, Kind.TOO_CLOSE -> return Verdict(-1, "⛔", a.headline, kind = a.kind, detail = a.detail)
            else -> {}
        }
        fun p(v: Double?) = Speech.price(v, s.pair)
        // Поръчките, които съветът предлага: посока, вход, стоп, вид (Buy, Buy Stop…) и целите.
        data class Leg(val dir: Int, val entry: Double, val stop: Double?, val order: String, val target: Double?, val target2: Double?)
        val legs: List<Leg>? = when {
            s.status == "open" -> (a.level ?: s.fillPrice)?.let { e ->
                val target = listOfNotNull(s.tp1, s.tp2).firstOrNull { (it - (a.level ?: 0.0)) * s.direction > 0 }
                listOf(Leg(s.direction, e, s.stop ?: s.stop0, a.order ?: orderName(s.direction, null, 0.0), target, s.tp2.takeIf { target != null && target == s.tp1 }))
            }
            a.both -> s.orders.filter { it.entry != null }.map { Leg(it.dir, it.entry!!, it.stop, kindName(it.dir, it.type), it.tp1, it.tp2) }
            else -> {
                val d = if (a.order?.startsWith("Sell") == true) -1 else 1
                s.orders.firstOrNull { it.dir == d }?.let { o -> (a.level ?: o.entry)?.let { e -> listOf(Leg(d, e, o.stop, a.order ?: kindName(d, o.type), o.tp1, o.tp2)) } }
            }
        }
        fun plan(l: Leg, g: GuardResult?) = Plan(l.dir, l.entry, l.stop, l.target, l.target2, g?.sizing?.takeIf { !it.tooSmall })
        // Лотът и защо е такъв — за всяка поръчка. При две поръчки бележките, еднакви за двете, са веднъж, другите — „✂ За Buy Stop: лотът е намален…“.
        fun note(line: String, l: Leg) = line.substringBefore(" ") + " За ${l.order}: " + line.substringAfter(" ").replaceFirstChar { it.lowercase() }
        fun merge(per: List<Pair<Leg, List<String>>>): List<String> {
            if (per.size <= 1) return per.firstOrNull()?.second.orEmpty()
            val common = per.map { it.second.toSet() }.reduce { x, y -> x intersect y }
            return per.first().second.filter { it in common } + per.flatMap { (l, lines) -> lines.filter { it !in common }.map { note(it, l) } }
        }
        fun lotOf(pairs: List<Pair<Leg, GuardResult?>>): List<String> {
            if (main == null) return emptyList()
            val per = pairs.mapNotNull { (l, g) -> g?.let { l to Prop.lotLines(it, main) } }.filter { it.second.isNotEmpty() }
            if (per.size <= 1) return per.firstOrNull()?.second.orEmpty()
            // Лотът на всяка поръчка („📐 Buy Stop · Лична: …“), после бележките.
            return per.map { (l, lines) -> lines.first().replaceFirst("📐 ", "📐 ${l.order} · ") } + merge(per.map { (l, lines) -> l to lines.drop(1) })
        }
        fun moreOf(pairs: List<Pair<Leg, GuardResult?>>): List<String> =
            if (main == null) emptyList() else merge(pairs.mapNotNull { (l, g) -> g?.let { l to Prop.lotMore(it) } }.filter { it.second.isNotEmpty() })
        fun spokenOf(g: GuardResult?) = if (main != null && g != null) Prop.lotSpoken(g, main) else ""
        // „Няма място“ и „дори 0,01 лота е много“ — с причината и числата под указанието (и в известието).
        fun why(i: GuardIssue) = if (i.code == "room" || i.code == "small") i.text.substringAfter(". ", "").trim() else ""
        fun name(g: GuardResult?) = if (many && main != null && g != null) " (${main.account.name})" else ""
        // Пауза за новина: лотът по правилата важи след нея — казва се, за да е готов. Ако пречи и друго (дневна пауза…) — не.
        fun afterLots(g: GuardResult?) = g?.takeIf { !it.blocked || it.newsOnly }?.ruleLots?.takeIf { it > 0 }
        fun after(g: GuardResult?) = afterLots(g)?.let { " · после ${Speech.r(it)} лота${name(g)}" } ?: ""
        // „Не днес“ (личният стоп) и всяко друго „не“ на пазача са преди „изчакай новината“: след новината пак не може.
        main?.personalStop?.let { return Verdict(-1, "⛔", it.short) }
        if (a.kind == Kind.NEWS) {
            val l = legs?.firstOrNull()
            val g = l?.let { check?.invoke(it.dir, it.entry, it.stop) }
            g?.issues?.firstOrNull { it.level == "stop" && it.code != "news" }?.let { return Verdict(-1, "⛔", it.text.substringBefore(". ").removeSuffix("."), detail = why(it), lotSpoken = spokenOf(g)) }
            return Verdict(0, "⏳", a.headline, after(g), news = true, plan = l?.let { plan(it, g) }, lots = afterLots(g), kind = a.kind, both = a.both,
                lot = l?.let { lotOf(listOf(it to g)) }.orEmpty(), lotSpoken = spokenOf(g), lotMore = l?.let { moreOf(listOf(it to g)) }.orEmpty())
        }
        if (legs.isNullOrEmpty()) return Verdict(a.tone, "", a.headline, kind = a.kind)
        val checked = legs.map { it to check?.invoke(it.dir, it.entry, it.stop) }
        checked.firstOrNull { it.second?.blocked == true }?.let { (l, g) ->
            val i = g!!.issues.first { it.level == "stop" }
            val text = i.text.substringBefore(". ").removeSuffix(".")
            return if (i.code == "news") Verdict(0, "⏳", "Изчакай — " + text.replaceFirstChar { it.lowercase() }, after(g), news = true, plan = plan(l, g), lots = afterLots(g), kind = Kind.NEWS,
                both = a.both, lot = lotOf(listOf(l to g)), lotSpoken = spokenOf(g), lotMore = moreOf(listOf(l to g)))
                else Verdict(-1, "⛔", text, detail = why(i), lotSpoken = spokenOf(g))
        }
        fun lots(g: GuardResult?) = g?.lots?.takeIf { it > 0 }?.let { " ${Speech.r(it)} лота" } ?: ""
        val who = if (many && main != null && checked.any { (it.second?.lots ?: 0.0) > 0 }) " (${main.account.name})" else ""
        val (l, g) = checked.first()
        val levels = (l.stop?.let { " · стоп ${p(it)}" } ?: "") + (l.target?.let { " · цел ${p(it)}" } ?: "")
        val pl = plan(l, g)
        val n = g?.lots?.takeIf { it > 0 }
        val lot = lotOf(checked)
        val said = spokenOf(g)
        val more = moreOf(checked)
        return when (a.kind) {
            Kind.ENTER -> Verdict(1, "✅", "${if (l.dir > 0) "Купи" else "Продай"}${lots(g)} сега$who", levels, plan = pl, lots = n, kind = a.kind, lot = lot, lotSpoken = said, lotMore = more)
            Kind.PLACE -> if (a.both) Verdict(1, "✅", "Сложи " + checked.joinToString(" и ") { (x, y) -> "${x.order}${lots(y)} на ${p(x.entry)}" } + who,
                " · която се задейства първа, отменя другата", plan = pl, lots = n, kind = a.kind, both = true, lot = lot, lotSpoken = said, lotMore = more)
                else Verdict(1, "✅", "Сложи ${l.order}${lots(g)} на ${p(l.entry)}$who", levels, plan = pl, lots = n, kind = a.kind, lot = lot, lotSpoken = said, lotMore = more)
            Kind.WAIT -> Verdict(0, "⏳", "Изчакай — ${l.order}${lots(g)} на ${p(l.entry)}$who", levels, plan = pl, lots = n, kind = a.kind, lot = lot, lotSpoken = said, lotMore = more)
            Kind.AGAINST -> Verdict(0, "⚠", "Цената тръгна към стопа — по-сигурно ${l.order}${lots(g)} на ${p(l.entry)}$who", levels, plan = pl, lots = n, kind = a.kind,
                lot = lot, lotSpoken = said, lotMore = more)
            else -> Verdict(a.tone, "", a.headline, kind = a.kind)
        }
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
