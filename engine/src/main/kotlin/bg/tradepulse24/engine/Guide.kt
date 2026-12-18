package bg.tradepulse24.engine

import java.time.DayOfWeek
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Версия 7 — „напътствие за търговия“: сигналите на стратегиите стават планове за сделка.
 *  • Един план на инструмент и посока: еднаквите сделки на различни стратегии (близнаци) и сигналите в същата посока са заедно —
 *    рискът е като за една сделка. При сигнали в двете посоки по-слабият е „пропусни“ — не се влиза и в двете.
 *  • Едно указание „СЕГА“ с точни числа (вход, стоп, цел, лот) — същото на екрана, в известието и в гласа.
 *  • Шансът — вероятността стратегията наистина да печели на инструмента (честният тест, Odds): висок, среден или нисък, с процент.
 *  • Рисковете сега: важна новина по пътя на сделката, късен вход, противоречие, уикенд, стара цена, моя сделка на същия инструмент.
 *  • Дневна или суинг и колко обикновено държи (по сделките върху свещите в телефона); подредба кой план е най-добър сега.
 * Числата са от минали данни — не обещание. Брокерът не се пипа: указанията са за теб.
 */
object Guide {
    enum class Level(val word: String) { LOW("нисък"), MEDIUM("среден"), HIGH("висок") }

    /** Шансът е „висок“ от 80%, „среден“ от Odds.GOOD (65% — като препоръчаните), иначе „нисък“. */
    const val CHANCE_HIGH = 0.80
    /** Колко минути преди новина, която обикновено мести поне половин стоп (или не се знае колко), не се влиза. */
    const val WAIT_BIG = 60
    /** Под толкова приключили сделки времето на държане е „неясно“. */
    const val MIN_HOLD = 8
    /** Колко минути преди новината идва указанието за отворените сделки и поръчките; в картата се показва до NEWS_CARD мин преди нея. */
    const val NEWS_LEAD = 30
    const val NEWS_CARD = 60
    /** Новият стоп на стратегията се казва (премести го при брокера), когато отиде на входа или се мести с поне толкова R. */
    const val STOP_STEP = 0.25
    /** При сигнали в двете посоки по-силната стратегия печели само с поне толкова по-висок шанс; иначе — пропусни и двете. */
    const val CONFLICT_GAP = 0.10

    fun chanceLevel(edge: Double): Level = when { edge >= CHANCE_HIGH -> Level.HIGH; edge >= Odds.GOOD -> Level.MEDIUM; else -> Level.LOW }

    /** Като в „Стратегии“: 1–99%, закръглено надолу. */
    fun pct(p: Double): Int = floor(p * 100).toInt().coerceIn(1, 99)

    /** Число с точно digits знака след десетичната запетая: 4,2 · 6,0. */
    fun num(v: Double, digits: Int): String = java.math.BigDecimal(v).setScale(digits, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',')

    private fun signedR(r: Double) = (if (r < 0) "−" else "+") + Speech.r(abs(r)) + "R"

    // ——— Шанс ———

    /**
     * edge — вероятност стратегията наистина да печели на инструмента (Odds); after — шанс за плюс след 30 сделки; win — дял печеливши
     * в теста; ratio — колко пъти средната печалба е по-голяма от средната загуба; trades — сделки в теста; forward — сделки извън теста
     * (назад и „от теста насам“), включени в шанса, и средният им R при стрес; confirmed — предварителната се потвърди извън теста;
     * cost — колко R на сделка махат разходите при брокера (над тези от теста).
     */
    data class Quality(val edge: Double?, val after: Double?, val win: Double?, val ratio: Double?, val trades: Int, val provisional: Boolean,
                       val forward: Int = 0, val forwardAvg: Double? = null, val confirmed: Boolean = false, val cost: Double = 0.0) {
        val level: Level? get() = edge?.let(::chanceLevel)
        val pct: Int? get() = edge?.let(::pct)
        /** „шанс висок · 91%“ */
        val label: String get() = if (edge == null) "шанс неясен" else "шанс ${level!!.word} · $pct%"
    }

    fun quality(key: String, catalog: Catalog): Quality {
        val c = catalog.chance(key)
        val e = catalog.evalOf(key)
        val st = Payoff.stats(e)
        val o = catalog.outside(key)
        return Quality(c?.edge, c?.after, e?.winRate?.let { it / 100 }, st?.takeIf { it.avgLoss > 0 }?.let { it.avgWin / it.avgLoss }, e?.trades ?: 0,
            catalog.entry(key.substringBefore('|'))?.provisional == true, o?.n ?: 0, o?.avg, catalog.confirmed(key), c?.cost ?: 0.0)
    }

    /** Какво значи процентът — за „Защо?“. */
    fun explain(q: Quality, pairName: String): String {
        if (q.edge == null) return "Шансът е неясен: за $pairName в теста няма достатъчно сделки (поне ${Odds.MIN_TRADES}) или стратегията не е тествана честно."
        val sb = StringBuilder()
        sb.append("${q.pct}% — колко вероятно е стратегията наистина да печели на $pairName. Сметнато от теста (${q.trades} сделки) с по-високи разходи — ")
        sb.append("двоен спред и приплъзване — и с поправка за късмета. Висок — от 80%, среден — от 65% (като препоръчаните), нисък — под 65%. ")
        sb.append("Това не е шансът точно тази сделка да е на печалба")
        q.win?.let { w ->
            sb.append(": печелят ~${(w * 100).roundToInt()} от 100 сделки")
            q.ratio?.let { sb.append(", а печелившите са средно ${Speech.r(Math.round(it * 10) / 10.0)} пъти по-големи от губещите") }
        }
        sb.append(".")
        q.after?.let { sb.append(" Шанс да си на плюс след ${Odds.TRADES} сделки по нея: ${pct(it)}%.") }
        if (q.forward > 0) sb.append(" В шанса са и ${q.forward} ${if (q.forward == 1) "сделка" else "сделки"} извън теста — назад и след него (средно ${signedR(q.forwardAvg ?: 0.0)} при стрес).")
        if (q.cost > 0.0005) sb.append(" Разходите при брокера ти (над тези от теста) махат по ${signedR(-q.cost).removePrefix("−")} на сделка.")
        if (q.provisional) sb.append(if (q.confirmed) " Предварителна — правилата ѝ са добавени или променени след разглеждане на историята, но се потвърди със сделките извън теста и шансът ѝ е по тях."
            else " Внимание: предварителна — правилата ѝ са добавени или променени след разглеждане на историята, процентът може да е завишен.")
        return sb.toString()
    }

    // ——— Дневна или суинг ———

    /** line — „☀ Дневна · обикновено ~5 ч“; note — „затваря до 22:00“, „държи и през нощта · ~3 от 10 остават през уикенда“ (може да е празно). */
    data class Style(val swing: Boolean, val label: String, val icon: String, val hold: String, val note: String) {
        val line: String get() = "$icon $label · $hold"
        /** line и note заедно. */
        val full: String get() = if (note.isBlank()) line else "$line · $note"
    }

    /** „45 мин“, „5 ч“, „2,5 дни“. */
    fun span(sec: Long): String {
        val m = sec / 60.0
        return when {
            m < 90 -> "${maxOf(5, (m / 5).roundToInt() * 5)} мин"
            m < 36 * 60 -> (m / 60).let { h -> if (h < 10) "${Speech.r(Math.round(h * 2) / 2.0)} ч" else "${h.roundToInt()} ч" }
            else -> (m / 1440).let { d -> if (d < 3) "${Speech.r(Math.round(d * 2) / 2.0)} дни" else "${d.roundToInt()} дни" }
        }
    }

    fun style(s: Signal, hold: Hold?): Style {
        val swing = s.style == "swing"
        val h = hold?.takeIf { it.n >= MIN_HOLD }
        val close = Entry.closeLabel(s)
        val note = when {
            close != null -> "затваря до $close"
            swing -> "държи и през нощта" + (h?.takeIf { it.weekend >= 0.15 }?.let { " · ~${maxOf(1, (it.weekend * 10).roundToInt())} от 10 остават през уикенда" } ?: "")
            h != null && h.p75 <= 12 * 3600 -> "в рамките на деня"
            h != null -> "понякога остава и през нощта"
            else -> ""
        }
        return Style(swing, if (swing) "Суинг" else "Дневна", if (swing) "🌙" else "☀", h?.let { "обикновено ~${span(it.median)}" } ?: if (swing) "дни" else "часове", note)
    }

    /** Колко дълго сделката вероятно ще е отворена, ако влезеш сега (за новините по пътя ѝ): 3/4 от сделките, плюс чакането на поръчката. */
    fun horizon(s: Signal, hold: Hold?, now: Long): Long {
        val h = hold?.takeIf { it.n >= MIN_HOLD }?.p75 ?: when (s.tf) {
            "M15" -> 4 * 3600L; "M30" -> 6 * 3600L; "H1" -> 10 * 3600L; "H4" -> 2 * 86_400L; "D1" -> 5 * 86_400L; else -> 12 * 3600L
        }
        val wait = if (s.status == "pending") (s.validUntil?.let { it - now } ?: 0L).coerceIn(0L, 86_400L) else 0L
        var out = (wait + h).coerceIn(2 * 3600L, 7 * 86_400L)
        Entry.closeAt(s)?.let { at ->
            val close = MarketTime.sofia(now).withHour(at / 60).withMinute(at % 60).withSecond(0).withNano(0).toEpochSecond()
            if (close > now) out = minOf(out, close - now + 1800)
        }
        return out
    }

    // ——— Новини ———

    /** Разстоянието до стопа на сигнала в цена: при отворен — от входа на модела, при чакащ — на първата поръчка. */
    fun riskOf(s: Signal): Double? = if (s.status == "open") s.fillPrice?.let { f -> (s.stop0 ?: s.stop)?.let { abs(f - it) } }
        else s.orders.firstOrNull { it.entry != null && it.stop != null }?.let { abs(it.entry!! - it.stop!!) }

    private fun bigMove(m: Chance.NewsMove?, stop: Double?) = m == null || stop == null || m.typical >= 0.5 * stop

    private fun measured(moves: List<Chance.NewsMove>, pair: String, currency: String) = Chance.find(moves, pair, currency)?.takeIf { it.count >= Chance.MIN_NEWS }

    /**
     * Колко минути преди важна новина съветът е „изчакай“: настройката, а когато новината обикновено мести инструмента
     * поне с половината от стопа (или не се знае колко) — WAIT_BIG. 0 в настройката — без пауза.
     */
    fun waitBefore(s: Signal, news: List<CalendarEvent>, moves: List<Chance.NewsMove>, now: Long, guard: Int): Int {
        if (guard <= 0) return 0
        val stop = riskOf(s)
        val big = Impact.relevant(s.pair, news).any { e -> e.time > now && e.time - now <= WAIT_BIG * 60L && bigMove(measured(moves, s.pair, e.currency), stop) }
        return if (big) maxOf(guard, WAIT_BIG) else guard
    }

    /** Важната новина по пътя на сделката: колко мести инструмента (null — неясно) срещу стопа и колко е опасна. minutes < 0 — излязла. */
    data class NewsAhead(val pair: String, val event: CalendarEvent, val minutes: Int, val move: Chance.NewsMove?, val stop: Double?, val level: Level)

    /** Следващата важна новина за валутите на инструмента до horizon секунди напред. */
    fun newsAhead(pair: String, stop: Double?, horizon: Long, news: List<CalendarEvent>, moves: List<Chance.NewsMove>, now: Long): NewsAhead? {
        val e = Impact.relevant(pair, news).filter { it.time > now && it.time - now <= horizon }.minByOrNull { it.time } ?: return null
        val minutes = ((e.time - now + 59) / 60).toInt()
        val m = measured(moves, pair, e.currency)
        val level = when {
            minutes <= WAIT_BIG -> if (bigMove(m, stop)) Level.HIGH else Level.MEDIUM
            minutes <= 180 -> if (bigMove(m, stop)) Level.MEDIUM else Level.LOW
            else -> if (m != null && stop != null && m.typical >= stop) Level.MEDIUM else Level.LOW
        }
        return NewsAhead(pair, e, minutes, m, stop, level)
    }

    /** Важна новина, излязла преди до 30 мин — цената още скача. */
    fun newsJust(pair: String, news: List<CalendarEvent>, now: Long): CalendarEvent? =
        Impact.relevant(pair, news).filter { it.time <= now && now - it.time <= 30 * 60 }.maxByOrNull { it.time }

    /** „USD · Заетост в САЩ — в 15:30 (след 1 ч 40 мин). Обикновено мести XAU/USD ~90 п. за 30 мин; стопът е на 60 п.“ */
    fun newsLine(n: NewsAhead, pair: String, now: Long): String {
        val e = n.event
        val name = Instruments.get(pair)?.name ?: pair
        val whenText = "в ${MarketTime.label(e.time, now)}" + (if (e.tentative) " (часът е приблизителен)" else "") + " (след ${Impact.span(e.time - now)})"
        val move = n.move?.let { m -> ("Обикновено мести $name ~${Chance.pips(m.typical, pair)} за 30 мин" + (n.stop?.let { "; стопът е на ${Chance.pips(it, pair)}" } ?: ""))
            .let { if (it.endsWith(".")) it else "$it." } }
            ?: "Колко мести $name — неясно (малко измервания в телефона)."
        return "${e.currency} · ${e.titleBg.ifEmpty { e.title }} — $whenText. $move"
    }

    private fun newsHazard(n: NewsAhead, now: Long): String {
        val e = n.event
        val head = "Новина за ${e.currency} ${if (n.minutes <= 90) "след ${Impact.span(e.time - now)}" else "в ${MarketTime.label(e.time, now)} (след ${Impact.span(e.time - now)})"}"
        val m = n.move
        return head + when {
            m == null -> " — колко мести цената е неясно"
            n.stop != null && m.typical >= n.stop -> " — обичайният ход (~${Chance.pips(m.typical, n.pair)}) стига стопа"
            n.stop != null && m.typical >= 0.5 * n.stop -> " — обичайният ход е над половин стоп"
            else -> " — обикновено мести по-малко от стопа"
        }
    }

    // ——— Планът ———

    /** Рискът сега: ниво, код (news, just, late, against, conflict, weekend, stale, provisional, same, opposite) и обяснение. */
    data class Hazard(val level: Level, val code: String, val text: String)

    /** NOW — може сега (влез, сложи поръчка); WAIT — изчакай (новина, няма цена, пазарът е затворен); SKIP — пропусни. */
    enum class Group { NOW, WAIT, SKIP }

    /**
     * Планът за един инструмент и посока (dir = 0 — две поръчки в двете посоки). lead — сигналът, чиито нива се ползват;
     * others — другите в същата посока (twins — със същите нива); against — в обратната посока.
     * skip — защо е „пропусни“, когато не е от изречението (противоречие). rank/of — място сред NOW (1 — най-добрият).
     */
    data class Setup(
        val pair: String,
        val dir: Int,
        val lead: Signal,
        val others: List<Signal>,
        val twins: Set<String>,
        val against: List<Signal>,
        val quality: Quality,
        val style: Style,
        val verdict: Entry.Verdict?,
        val news: NewsAhead?,
        val hazards: List<Hazard>,
        val group: Group,
        val skip: String?,
        val closed: Boolean,
        val score: Double,
        val rank: Int = 0,
        val of: Int = 0,
        /** Моите отворени сделки на инструмента (за 💼 в известието). */
        val mine: List<String> = emptyList(),
        /** Цената, по която е смятан планът (null — няма цена). */
        val price: Double? = null,
    ) {
        val id: String get() = lead.id
        val risk: Level get() = hazards.maxOfOrNull { it.level } ?: Level.LOW
        val signals: List<Signal> get() = listOf(lead) + others
        val name: String get() = lead.pairName.ifEmpty { Instruments.get(pair)?.name ?: pair }
        val best: Boolean get() = rank == 1 && of >= 2
        /**
         * Посоката, в която може сега: при двете поръчки (dir = 0), от които важи само едната (другата е отвъд стопа си или едната вече е
         * задействана) — нейната посока; двете важат или няма цена — 0 („две поръчки“).
         */
        val side: Int get() = if (dir != 0) dir else verdict?.takeIf { !it.both }?.plan?.dir ?: 0
        /** Поръчките на сигнала, които вече не важат (при две поръчки, от които важи едната): „Sell Stop 2630 — не: цената мина стопа ѝ (2641)“. */
        val voided: List<String> get() = if (dir == 0 && side != 0) Entry.voided(lead, price) else emptyList()
    }

    /** „КУПИ“, „ПРОДАЙ“, „ДВЕ ПОРЪЧКИ“. */
    fun side(dir: Int): String = when { dir > 0 -> "КУПИ"; dir < 0 -> "ПРОДАЙ"; else -> "ДВЕ ПОРЪЧКИ" }

    private fun verb(dir: Int) = if (dir > 0) "купува" else "продава"

    /** Сигналите са със същите нива (до 0,1 от риска): еднаква сделка на различни стратегии. */
    fun same(a: Signal, b: Signal): Boolean {
        if (a.pair != b.pair || a.direction != b.direction) return false
        fun lv(s: Signal): Pair<Double, Double>? = if (s.status == "open") s.fillPrice?.let { f -> s.stop?.let { f to it } }
            else s.orders.firstOrNull { it.entry != null && it.stop != null }?.let { it.entry!! to it.stop!! }
        val x = lv(a) ?: return false
        val y = lv(b) ?: return false
        val tol = abs(x.first - x.second) * 0.1
        return abs(x.first - y.first) <= tol && abs(x.second - y.second) <= tol
    }

    private fun fridayLate(now: Long, long: Boolean): Boolean {
        val ny = java.time.Instant.ofEpochSecond(now).atZone(MarketTime.NEW_YORK)
        return (ny.dayOfWeek == DayOfWeek.FRIDAY && ny.hour < 17 && (ny.hour >= 10 || long)) || (long && ny.dayOfWeek == DayOfWeek.THURSDAY && ny.hour >= 12)
    }

    /**
     * Плановете от текущите сигнали, без тези, по които вече имам сделка или поръчка (те са в „Моите сделки“).
     * Подредени: първо NOW (по място), после WAIT и SKIP (по оценка).
     */
    fun setups(signals: List<Signal>, holds: List<Hold>, now: Long, settings: Settings, quotes: Map<String, Quote>, news: List<CalendarEvent>,
               main: PropStatus?, many: Boolean, trades: TradeBook, catalog: Catalog, moves: List<Chance.NewsMove>): List<Setup> {
        val taken = (trades.open.map { it.signalId } + trades.orders.map { it.signalId }).toSet()
        val current = signals.filter { it.current && it.id !in taken }
        if (current.isEmpty()) return emptyList()
        val marketOpen = MarketTime.marketOpenAt(now)
        class Cand(val s: Signal, val v: Entry.Verdict?, val q: Quality)
        val cands = current.map { s -> Cand(s, SignalNews.verdict(s, now, settings, quotes, news, main, many, trades, moves), quality(s.key, catalog)) }
        fun action(v: Entry.Verdict?) = when { v == null -> 1; v.tone > 0 -> 3; v.tone == 0 -> 2; else -> 0 }
        val groups = cands.groupBy { it.s.pair to (if (it.s.direction == 0) "0:" + it.s.id else it.s.direction.toString()) }
        class Raw(val pair: String, val dir: Int, val lead: Cand, val others: List<Cand>)
        val raws = groups.map { (_, list) ->
            val sorted = list.sortedWith(compareByDescending<Cand> { action(it.v) }.thenByDescending { it.q.edge ?: -1.0 }.thenByDescending { it.s.signalTime })
            Raw(sorted[0].s.pair, sorted[0].s.direction, sorted[0], sorted.drop(1))
        }
        // Противоречие: планове в двете посоки на един инструмент. Ясно по-силният (шанс с поне CONFLICT_GAP повече) остава с риск,
        // другият е „пропусни“; равни или с неясен шанс — пропусни и двете: без ясна посока професионалистът стои настрана.
        val disputed = HashMap<String, Raw?>()
        for ((pair, list) in raws.filter { it.dir != 0 }.groupBy { it.pair }) {
            if (list.map { it.dir }.distinct().size < 2) continue
            val top = list.maxBy { it.lead.q.edge ?: -1.0 }
            val rival = list.filter { it.dir != top.dir }.maxBy { it.lead.q.edge ?: -1.0 }
            val a = top.lead.q.edge
            val b = rival.lead.q.edge
            disputed[pair] = if (a != null && b != null && a - b >= CONFLICT_GAP) top else null
        }
        val mineByPair = trades.open.groupBy { it.pair }
        val ordersByPair = trades.orders.groupBy { it.pair }
        val out = raws.map { r ->
            val s = r.lead.s
            val v = r.lead.v
            val q = r.lead.q
            val name = s.pairName.ifEmpty { Instruments.get(s.pair)?.name ?: s.pair }
            val hold = holds.firstOrNull { it.key == s.key }
            val style = style(s, hold)
            val stop = v?.plan?.let { p -> p.stop?.let { abs(p.entry - it) } } ?: riskOf(s)
            val ahead = newsAhead(s.pair, stop, horizon(s, hold, now), news, moves, now)
            val hz = ArrayList<Hazard>()
            val opposite = raws.filter { it.pair == r.pair && it.dir != 0 && r.dir != 0 && it.dir == -r.dir }
            var skip: String? = null
            if (r.dir != 0 && disputed.containsKey(r.pair)) {
                val winner = disputed[r.pair]
                val other = opposite.maxBy { it.lead.q.edge ?: -1.0 }
                skip = when {
                    winner == null -> {
                        val (buy, sell) = if (r.dir > 0) r to other else other to r
                        "стратегиите спорят: ${buy.lead.s.strategyName} купува, ${sell.lead.s.strategyName} продава. Без ясна посока е по-сигурно да пропуснеш и двете."
                    }
                    winner !== r -> "по-силна стратегия ${verb(winner.dir)}: ${winner.lead.s.strategyName} (${winner.lead.q.label}). Не влизай и в двете посоки."
                    else -> {
                        hz.add(Hazard(Level.MEDIUM, "conflict", "По-слаба стратегия ${verb(other.dir)} (${other.lead.s.strategyName}, ${other.lead.q.label}) — пазарът не е еднопосочен"))
                        null
                    }
                }
            }
            ahead?.takeIf { it.level >= Level.MEDIUM }?.let { hz.add(Hazard(it.level, "news", newsHazard(it, now))) }
            newsJust(s.pair, news, now)?.let { e ->
                hz.add(Hazard(Level.MEDIUM, "just", "Преди ${Impact.span(now - e.time)} излезе новина за ${e.currency} (${e.titleBg.ifEmpty { e.title }}) — цената още скача"))
            }
            when (v?.kind) {
                Entry.Kind.WAIT -> hz.add(Hazard(Level.MEDIUM, "late", "Цената избяга от входа — по-добре с лимит поръчка, отколкото по пазара"))
                Entry.Kind.AGAINST -> hz.add(Hazard(Level.MEDIUM, "against", "Цената тръгна към стопа — по-сигурно на входа на модела"))
                else -> {}
            }
            val long = style.swing || horizon(s, hold, now) >= 86_400
            if (marketOpen && long && fridayLate(now, true)) hz.add(Hazard(Level.MEDIUM, "weekend",
                "Вероятно ще остане през уикенда — в понеделник цената може да отвори с прескок покрай стопа"))
            val quote = quotes[s.pair]
            if (marketOpen && quote != null && now - quote.time > 45 * 60) hz.add(Hazard(Level.MEDIUM, "stale", "Цената е отпреди ${Impact.span(now - quote.time)} — провери я при брокера"))
            if (q.provisional) hz.add(Hazard(Level.MEDIUM, "provisional", "Предварителна стратегия — тестът ѝ не е чист, шансът може да е завишен"))
            // Нисък шанс: стратегията може изобщо да не печели на инструмента — казва се направо, не само с цвета на шанса.
            if (q.level == Level.LOW) hz.add(Hazard(Level.MEDIUM, "chance", "Шансът е нисък — стратегията може изобщо да не печели на $name. По-сигурно: по-силен сигнал или пропусни"))
            val mine = mineByPair[s.pair].orEmpty()
            for (g in MyNews.groups(mine)) {
                val what = "${g.label.removePrefix("твоята ")} (${g.trades.map { if (it.noSignal) "без сигнал" else it.strategyName }.distinct().joinToString()})"
                if (r.dir == 0) hz.add(Hazard(Level.MEDIUM, "same", "Имаш $what — внимавай да не удвоиш риска"))
                else if (g.dir == r.dir) hz.add(Hazard(Level.MEDIUM, "same", "Вече имаш $what — втора сделка удвоява риска"))
                else hz.add(Hazard(Level.HIGH, "opposite", "Имаш $what — този сигнал е срещу нея"))
            }
            for (o in ordersByPair[s.pair].orEmpty().distinctBy { it.dir to it.entry }) {
                val what = "поръчка ${o.name} на ${Speech.price(o.entry, o.pair)}"
                hz.add(if (r.dir == 0 || o.dir == r.dir) Hazard(Level.MEDIUM, "same", "Имаш $what — втора удвоява риска")
                    else Hazard(Level.MEDIUM, "opposite", "Имаш $what в обратната посока — не дръж и двете"))
            }
            val group = when {
                skip != null -> Group.SKIP
                !marketOpen -> Group.WAIT
                v == null -> Group.WAIT
                v.tone > 0 -> Group.NOW
                v.tone == 0 && v.news -> Group.WAIT
                v.tone == 0 -> Group.NOW
                else -> Group.SKIP
            }
            val top = hz.maxOfOrNull { it.level } ?: Level.LOW
            val penalty = (when (top) { Level.HIGH -> 15.0; Level.MEDIUM -> 6.0; Level.LOW -> 0.0 }) + 2.0 * (hz.count { it.level >= Level.MEDIUM } - 1).coerceAtLeast(0) +
                (if (v?.tone == 0) 4.0 else 0.0)
            val twins = r.others.filter { same(s, it.s) }.map { it.s.id }.toSet()
            Setup(r.pair, r.dir, s, r.others.map { it.s }, twins, opposite.flatMap { o -> listOf(o.lead.s) + o.others.map { it.s } }, q, style, v, ahead,
                hz.sortedByDescending { it.level }, group, skip, !marketOpen, (q.edge ?: 0.5) * 100 - penalty, mine = mine.map { it.id }, price = quote?.price)
        }
        val now0 = out.filter { it.group == Group.NOW }.sortedByDescending { it.score }
        val ranked = now0.mapIndexed { i, su -> su.copy(rank = i + 1, of = now0.size) }
        return ranked + out.filter { it.group == Group.WAIT }.sortedByDescending { it.score } + out.filter { it.group == Group.SKIP }.sortedByDescending { it.score }
    }

    // ——— Указанието „СЕГА“ ———

    /**
     * Какво правят бутоните под указанието за моя сделка: DONE — „✅ Направих го“ (само отбелязва); BREAKEVEN — „✅ Преместих го“
     * (и в дневника стопът отива на входа); CLOSE — „Затвори“ (формата) или „Държа я“ (отбелязва); STOP — „Въведи стопа“ (формата за стоп и цели).
     */
    enum class Act { NONE, DONE, BREAKEVEN, CLOSE, STOP }

    /** tone: 1 — може (зелено), 0 — изчакай/внимание (жълто), −1 — не (червено). ack — ключът, с който указанието се отбелязва като изпълнено. */
    data class Step(val tone: Int, val icon: String, val text: String, val detail: String = "", val ack: String? = null,
                    val act: Act = if (ack != null) Act.DONE else Act.NONE)

    /** Какво да направиш сега по плана (за екрана, известието и гласа). */
    fun step(su: Setup, now: Long): Step {
        val v = su.verdict
        return when {
            su.skip != null -> Step(-1, "⛔", "Пропусни — " + su.skip)
            su.closed -> Step(0, "🌙", "Пазарът е затворен — отваря ${MarketTime.label(MarketTime.nextOpen(now), now)}",
                "Тогава провери пак: ако сигналът още важи, указанието ще е тук.")
            v == null -> Step(0, "⏳", "Няма текуща цена — провери при брокера", "Без цена не мога да кажа дали още може да се влезе.")
            v.tone >= 0 && su.hazards.any { it.code == "opposite" } -> {
                val trade = su.hazards.any { it.code == "opposite" && it.level == Level.HIGH }
                Step(0, "⚠", if (trade) "Имаш сделка в обратната посока — не отваряй и двете" else "Имаш поръчка в обратната посока — не дръж и двете",
                    "Двете посоки наведнъж само плащат спреда. Ако вярваш повече на този сигнал — първо ${if (trade) "затвори своята" else "изтрий поръчката"}, после: ${v.action}${v.levels}.")
            }
            else -> Step(v.tone, v.icon.ifEmpty { if (v.tone > 0) "✅" else if (v.tone == 0) "⏳" else "⛔" }, v.action, v.levels.removePrefix(" · ").ifBlank { v.detail })
        }
    }

    /**
     * Нивата на сигнала: „Buy Stop 1,1 · стоп 1,098 · цел 1,104“ (при две поръчки — двете), при отворен — входът на модела.
     * price — цената сега: поръчка, чийто стоп цената вече е минала, не се дава (не важи).
     */
    fun levels(s: Signal, price: Double? = null): List<String> {
        fun p(v: Double?) = Speech.price(v, s.pair)
        fun tail(stop: Double?, tp: Double?) = (stop?.let { " · стоп ${p(it)}" } ?: "") + (tp?.let { " · цел ${p(it)}" } ?: "")
        if (s.status == "open") return listOf("${if (s.direction > 0) "Покупка" else "Продажба"} от ${p(s.fillPrice)}" + tail(s.stop, s.tp1))
        return live(s, price).map { o -> "${Entry.kindName(o.dir, o.type)} ${p(o.entry)}" + tail(o.stop, o.tp1) }
    }

    /** Поръчките, които още важат: с вход и цената не е минала стопа им (без цена — всички с вход). */
    private fun live(s: Signal, price: Double?): List<Order> =
        s.orders.filter { it.entry != null && (price == null || it.stop == null || (price - it.stop) * it.dir > 0) }

    /** Една поръчка за „Лот по сметки“: name — „Buy Stop 1,1“ при две поръчки, иначе празно. */
    data class SizeLeg(val name: String, val dir: Int, val entry: Double, val stop: Double?)

    /**
     * Нивата за „Лот по сметки“ в „Защо?“ — същите като в „СЕГА“: при поръчка — входът ѝ (не текущата цена), при две важащи поръчки — всяка.
     * Закъснял, ударен или невалиден вход или спор между стратегиите — нищо (не се влиза). Когато „не“ е само от пазача на основната сметка,
     * другите сметки може да са свободни — тогава по нивата на сигнала, а пазачът на всяка сметка казва своето.
     */
    fun sizeLegs(su: Setup): List<SizeLeg> {
        val s = su.lead
        val v = su.verdict
        if (su.skip != null || v?.kind in NO_ENTRY) return emptyList()
        v?.plan?.takeIf { !v.both }?.let { return listOf(SizeLeg("", it.dir, it.entry, it.stop)) }
        if (s.status == "open") return s.fillPrice?.takeIf { s.direction != 0 }?.let { listOf(SizeLeg("", s.direction, it, s.stop ?: s.stop0)) }.orEmpty()
        val legs = live(s, su.price).filter { su.side == 0 || it.dir == su.side }
        return legs.map { o -> SizeLeg(if (legs.size > 1) "${Entry.kindName(o.dir, o.type)} ${Speech.price(o.entry, s.pair)}" else "", o.dir, o.entry!!, o.stop) }
    }

    private val NO_ENTRY = setOf(Entry.Kind.LATE, Entry.Kind.STOPPED, Entry.Kind.VOID, Entry.Kind.TOO_CLOSE)

    // ——— Известието ———

    /**
     * Заглавие, текст и глас за плана. mark — 📡/💼 отпред; intro — „Новината мина“ / „Пазарът отвори“ за известието след „изчакай“.
     * Заглавие: „📡 XAU/USD · КУПИ · ☀ Дневна · шанс висок · 91%“.
     */
    fun announce(su: Setup, now: Long, mark: String, intro: String? = null): Speech.Text {
        val st = step(su, now)
        val tail = when (su.group) {
            Group.NOW -> if (intro != null) "сега може" else su.quality.label
            Group.WAIT -> if (su.verdict?.news == true) "изчакай новината" else "изчакай"
            Group.SKIP -> "пропусни"
        }
        val title = "$mark ${su.name} · ${side(su.side)} · ${su.style.icon} ${su.style.label} · $tail"
        val body = (listOfNotNull(intro?.let { "$it." }) + lines(su, now, st)).joinToString("\n")
        return Speech.Text(title, body, speech(su, now, st, intro))
    }

    /** Указанието, нивата (когато ги няма в него), дневна/суинг и стратегията, рискът, мястото и какво да натиснеш после. */
    fun lines(su: Setup, now: Long, st: Step = step(su, now)): List<String> {
        val out = ArrayList<String>()
        val v = su.verdict
        val full = st.detail.isNotBlank() && v != null && su.skip == null && !su.closed
        out.add("${st.icon} ${st.text}" + if (full) " · ${st.detail}" else "")
        // Нивата, когато указанието е без тях: изчакай новината, няма цена, затворен пазар, две поръчки.
        if (su.group != Group.SKIP && (v == null || v.news || su.closed || su.side == 0)) {
            val l = levels(su.lead, su.price)
            if (l.isNotEmpty()) out.add((if (v?.news == true) "След новината: " else "Нивата: ") + l.joinToString("; "))
        }
        if (su.group != Group.SKIP) su.voided.forEach { out.add("✖ $it") }
        // Лотът и защо е такъв (Версия 11): колко, от какъв риск — и какво го е намалило, с числата.
        if (su.group != Group.SKIP && v != null && su.skip == null && !su.closed) out.addAll(v.lot)
        out.add("${su.style.full} · ${su.lead.strategyName} (${su.lead.tfLabel})" +
            (if (su.others.isNotEmpty()) " · + още ${su.others.size} в същата посока" else ""))
        // Как се управлява (Версия 10): стоп и цел с една дума — подробно е в картата.
        if (su.group != Group.SKIP) Management.short(su.lead, su.side)?.let { out.add(it) }
        if (su.group != Group.SKIP) {
            val hz = su.hazards.filter { it.level >= Level.MEDIUM }
            out.add(if (hz.isEmpty()) "Риск сега: нисък" else "⚠ Риск сега: ${su.risk.word} — " + hz.take(2).joinToString("; ") { it.text })
            if (su.best) out.add("🏆 Най-добрият от ${su.of} сигнала сега")
            if (su.group == Group.NOW && st.tone >= 0) out.add(when (v?.kind) {
                Entry.Kind.PLACE, Entry.Kind.WAIT, Entry.Kind.AGAINST ->
                    "👉 Сложиш ли поръчката — натисни „✅ Сложих поръчката“: ще ти кажа, когато се изпълни, или ако трябва да я изтриеш."
                else -> "👉 Влезеш ли — натисни „✅ Влязох“: ще ти казвам кога да местиш стопа" + (if (su.news != null) " и какво да направиш преди новината." else ".")
            })
        }
        return out
    }

    private fun speech(su: Setup, now: Long, st: Step, intro: String? = null): String {
        val sb = StringBuilder()
        sb.append("${su.name}: ")
        val side = "${if (su.side > 0) "покупка" else if (su.side < 0) "продажба" else "две поръчки"}, ${su.style.label.lowercase()}. "
        if (intro == null) sb.append(side) else sb.append(intro.replaceFirstChar { c -> c.lowercase() }).append(". ").append(side.replaceFirstChar { it.uppercase() })
        if (su.skip != null) return sb.append("Пропусни я — ").append(su.skip).toString()
        su.quality.edge?.let { sb.append("Шанс ${su.quality.level!!.word}, ${su.quality.pct} процента. ") }
        val v = su.verdict
        sb.append(if (v != null && !su.closed && st.text == v.action) v.spoken else st.text + ".")
        su.hazards.firstOrNull { it.level >= Level.MEDIUM }?.let { sb.append(" Внимание: ").append(it.text.replaceFirstChar { c -> c.lowercase() }).append(".") }
        return sb.toString()
    }

    // ——— Моите сделки: указанието сега ———

    /**
     * Указанието за моя отворена сделка: преди важна новина (до NEWS_CARD мин) — какво да направиш; после чакащите стъпки
     * (стоп и цел при брокера, нов стоп, затвори част); часът на стратегията; петък следобед; иначе „държи“.
     */
    fun forTrade(t: MyTrade, s: Signal?, quote: Quote?, news: List<CalendarEvent>, moves: List<Chance.NewsMove>, now: Long, swing: Boolean = s?.style == "swing"): Step {
        fun p(v: Double?) = Speech.price(v, t.pair)
        Impact.relevant(t.pair, news).filter { !it.tentative && it.time > now && it.time - now <= NEWS_CARD * 60L }.minByOrNull { it.time }?.let { e ->
            if ("ack:news:${e.id}" !in t.alerts) return beforeNews(t, e, quote?.price, Chance.find(moves, t.pair, e.currency), now)
        }
        for (k in t.todo) todo(t, k, s)?.let { return it }
        // Без стоп (записана без него, поръчка без стоп, сделка отпреди версия 7) — първо стопът.
        if (t.stop == null) return Step(-1, "🛡", "Сложи стоп при брокера", "Без стоп една новина може да изтрие седмица печалба. Въведи го и тук.", act = Act.STOP)
        if ((t.follow || t.stopFollow) && s != null && s.status == "open") Entry.minutesLeft(s, now)?.takeIf { it in 1..60 }?.let { m ->
            val hour = Entry.closeLabel(s) ?: "края на деня"
            if (t.follow) return Step(0, "⏰", "Стратегията затваря до $hour — затвори тогава", "Остават $m мин. Ще я затворя в дневника на цената ѝ — затвори я и при брокера.")
            // Смесено: целите са мои — не се затваря сама, но по-сигурното се казва (с „Държа я“, ако решиш да остане).
            val key = "time:" + MarketTime.sofia(now).toLocalDate()
            if ("ack:$key" !in t.alerts) return Step(0, "⏰", "Стратегията затваря до $hour — по-сигурно затвори тогава",
                "Остават $m мин. Стопът ти следва стратегията, а тя не държи тази сделка след $hour. Целите са твои — реши: затвори или я дръж.", key, Act.CLOSE)
        }
        val ny = java.time.Instant.ofEpochSecond(now).atZone(MarketTime.NEW_YORK)
        val weekend = "weekend:${ny.toLocalDate()}"
        if (ny.dayOfWeek == DayOfWeek.FRIDAY && ny.hour in 11..16 && "ack:$weekend" !in t.alerts) return Step(0, "📅", "Петък: реши дали да я държиш през уикенда",
            if (swing) "Суинг — нормално е да остане, но в понеделник цената може да отвори с прескок покрай стопа и загубата да е по-голяма от плана."
            else "Дневна — по-сигурно е да я затвориш преди края на седмицата (23:00 по София).", weekend, Act.CLOSE)
        if (!t.follow && s != null && (s.status == "closed" || s.status == "cancelled") && s.exitTime != null && s.exitTime >= t.openedAt && "ack:exit" !in t.alerts)
            return Step(0, "🚪", "Стратегията излезе — помисли дали да затвориш и ти", "${t.strategyName}: ${Speech.reason(s.reason)}. " +
                (if (t.stopFollow) "Стопът ти е последният ѝ, а целите са твои — те остават." else "Ти следиш твоите стоп и цел — те остават."), "exit", Act.CLOSE)
        val target = t.tp1?.takeIf { !t.firstDone } ?: t.tp2 ?: t.tp1
        return Step(1, "✅", "Държи · стоп ${p(t.stop)}" + (target?.let { " · цел ${p(it)}" } ?: ""),
            when {
                t.follow -> "Следвам стратегията: ако премести стопа или вземе част, ще ти кажа точно какво да направиш."
                t.stopFollow -> "Стопът следва стратегията — само когато намалява риска, и ти казвам кога да го преместиш при брокера. Целите са твои."
                // Индекс или петрол: цената при брокера е различна — не я затварям сам.
                MyTrades.cfd(t) -> if (quote == null) "Няма цена за ${t.pairName} (идва само от OANDA) — следи стопа и целта при брокера и натисни „Затвори“, когато я затвори."
                    else "Казвам ти, когато цената стигне стопа или целта. Не я затварям сам — при брокера цената е малко различна; когато я затвори, натисни „Затвори“."
                else -> "Следя твоите стоп и цел."
            })
    }

    /** Какво ще прави стратегията със стопа — за първото указание след „Влязох“ (само когато стопът следва стратегията). */
    private fun stopNote(m: Manage?, s: Signal?): String {
        m ?: return ""
        return when (m.stop) {
            "fixed" -> " Стопът е фиксиран — не го мести."
            "tp1" -> ""
            "be" -> s?.let { sig -> Management.beTrigger(m, Management.levels(sig))?.let { " Когато цената стигне ${Speech.price(it, sig.pair)}, стратегията мести стопа на входа — ще ти кажа." } }
                ?: " Стратегията ще премести стопа на входа — ще ти кажа кога."
            else -> " Стратегията мести стопа — ще ти казвам новото ниво."
        }
    }

    private fun todo(t: MyTrade, key: String, s: Signal? = null): Step? {
        fun p(v: Double?) = Speech.price(v, t.pair)
        return when {
            key == MyTrades.TODO_LEVELS -> {
                val stop = t.stop ?: return Step(-1, "🛡", "Сложи стоп при брокера", "Без стоп една новина може да изтрие седмица печалба. Въведи го и тук.", key, Act.STOP)
                val two = t.tp1 != null && t.tp2 != null && !t.firstDone
                val target = if (two) t.tp2 else t.tp1 ?: t.tp2
                // Указанията на стратегията важат, когато я следваш (целите — само при „Следвай стратегията“).
                val m = s?.manage?.takeIf { t.follow || t.stopFollow }
                val exits = m?.exits(t.dir).orEmpty()
                val detail = when {
                    two -> "При цел 1 (${p(t.tp1)}) ще ти кажа да затвориш половината и да преместиш стопа на входа."
                    target == null && t.follow && m != null -> "Без цел: " + (if (exits.isNotEmpty()) "стратегията излиза, когато ${exits.joinToString("; или когато ")}"
                        else "стратегията излиза по стопа или по време") + " — ще ти кажа кога да затвориш."
                    else -> "Така брокерът я затваря сам при стопа или целта."
                } + (if (two) "" else stopNote(m, s))
                Step(0, "🎯", "Сложи при брокера стоп ${p(stop)}" + (target?.let { " и цел ${p(it)}" } ?: ""), detail, key)
            }
            key == MyTrades.TODO_STOP -> {
                val stop = t.stop ?: return null
                val eps = (Instruments.get(t.pair)?.pip ?: 1e-4) * 0.5
                val r = t.risk?.takeIf { it > 0 }?.let { (stop - t.entry) * t.dir / it }
                val at = abs(stop - t.entry) <= eps
                val where = when {
                    at -> " (на входа)"
                    r != null && r > 0 -> " (заключва ${signedR(r)})"
                    else -> ""
                }
                // Защо: на входа — без загуба; над него — пази печалба; още под входа — само по-малка загуба (не „печалба“).
                val why = when {
                    at -> "сделката вече не може да е на загуба"
                    r != null && r > 0 -> "така пазиш част от печалбата"
                    r != null -> "при стопа загубата е по-малка: ${signedR(r)} вместо −1R"
                    else -> "така рискът е по-малък"
                }
                Step(0, "🛡", "Премести стопа на ${p(stop)}$where", "Стратегията го премести — $why. Тук вече е преместен." + (if (t.stopFollow) " Целите ти остават." else ""), key)
            }
            key.startsWith(MyTrades.TODO_PART) -> {
                val k = key.removePrefix(MyTrades.TODO_PART).toIntOrNull() ?: return null
                val f = t.fills.lastOrNull { it.reason == (if (k == 0) "tp1" else "tp2") } ?: return null
                Step(0, "✂", "Затвори ${Speech.r(f.lots)} лота при брокера (~${p(f.price)})", "Цел ${k + 1} е стигната — взима се част от печалбата. Остават ${Speech.r(t.lots)} лота.", key)
            }
            else -> null
        }
    }

    /**
     * Преди важна новина — едно указание по цената сега: стопът вече е на входа → държи; на печалба от 0,5R → стоп на входа;
     * обичайният ход стига стопа → затвори; не го стига → можеш да държиш; без данни — стоп на входа (от 0,2R) или затвори.
     * detail — на първия ред коя е новината („След 25 мин: USD Заетост в САЩ.“), на втория — защо.
     */
    fun beforeNews(t: MyTrade, e: CalendarEvent, price: Double?, move: Chance.NewsMove?, now: Long): Step {
        fun p(v: Double?) = Speech.price(v, t.pair)
        val name = e.titleBg.ifEmpty { e.title }
        val at = "${e.currency} в ${MarketTime.label(e.time, now)}"
        val head = "След ${Impact.span(e.time - now)}: ${e.currency} $name."
        val ack = "news:${e.id}"
        val stop = t.stop ?: return Step(-1, "📰", "Сложи стоп преди новината ($at)", "$head\nБез стоп резкият ход може да ти струва много повече от плана.", ack, Act.STOP)
        val eps = (Instruments.get(t.pair)?.pip ?: 1e-4) * 0.5
        if ((stop - t.entry) * t.dir >= -eps) return Step(1, "📰", "Можеш да държиш през новината ($at)",
            "$head\nСтопът ти (${p(stop)}) е на входа или на печалба — новината не може да я обърне на загуба, освен при прескок.", ack)
        if (price == null) return Step(0, "📰", "Новина $at — провери сделката при брокера", "$head\nНяма текуща цена: ако си на печалба — премести стопа на входа.", ack)
        val risk = t.risk?.takeIf { it > 0 } ?: abs(t.entry - stop)
        val r = if (risk > 0) (price - t.entry) * t.dir / risk else 0.0
        val dist = (price - stop) * t.dir
        val m = move?.takeIf { it.count >= Chance.MIN_NEWS }
        val pairName = t.pairName.ifEmpty { t.pair }
        val moves = m?.let { "обикновено мести $pairName ~${Chance.pips(it.typical, t.pair)} за 30 мин" }
        return when {
            r >= 0.5 -> Step(0, "🛡", "Премести стопа на входа ${p(t.entry)} преди новината ($at)",
                "$head\nСделката е на ${signedR(r)} — със стопа на входа най-лошото след новината е 0, а печалбата остава отворена.", ack, Act.BREAKEVEN)
            dist <= 0 -> Step(-1, "🚪", "Цената е отвъд стопа — провери сделката при брокера", "$head\nСтопът ти е ${p(stop)}.", ack, Act.CLOSE)
            m != null && m.typical >= dist -> Step(0, "🚪", "Затвори преди новината ($at) — сега си на ${signedR(r)}",
                "$head\nНовината $moves, а до стопа ти има ${Chance.pips(dist, t.pair)} — обичаен ход срещу теб го стига. Ако все пак държиш, стопът може да се изпълни и по-лошо.", ack, Act.CLOSE)
            m != null -> Step(1, "📰", "Можеш да държиш през новината ($at)",
                "$head\nДо стопа ти има ${Chance.pips(dist, t.pair)}, а новината $moves" +
                    (if (m.most >= dist) " (най-големият ход досега — ${Chance.pips(m.most, t.pair)} — би го стигнал)" else "") + ". Не мести стопа по-близо.", ack)
            r >= 0.2 -> Step(0, "🛡", "Премести стопа на входа ${p(t.entry)} преди новината ($at)",
                "$head\nКолко мести тази новина — неясно (малко измервания). Със стопа на входа рискуваш само прескок.", ack, Act.BREAKEVEN)
            else -> Step(0, "🚪", "По-сигурно: затвори преди новината ($at) — сега си на ${signedR(r)}",
                "$head\nКолко мести тази новина — неясно, а сделката още не е на печалба. Не рискувай повече от плана.", ack, Act.CLOSE)
        }
    }

    // ——— Моите поръчки при брокера ———

    /**
     * Указанието за моя поръчка, която още чака цената: стратегията я отмени, излезе или срокът мина → изтрий я; важна новина до NEWS_CARD мин,
     * а поръчката е по-близо до цената от обичайния ход (или не се знае колко мести) → по-сигурно изтрий я и я сложи пак след новината
     * (ack — „Оставям я“); иначе — чака цената.
     */
    fun forOrder(o: MyOrder, s: Signal?, quote: Quote?, news: List<CalendarEvent>, moves: List<Chance.NewsMove>, now: Long): Step {
        fun p(v: Double?) = Speech.price(v, o.pair)
        val head = "${o.name} ${Speech.r(o.lots)} лота на ${p(o.entry)}"
        val ended = when {
            s == null -> "сигналът вече не е в списъка"
            s.status == "cancelled" -> if (s.reason == "expired") "срокът ѝ мина" else "стратегията я отмени"
            s.status == "closed" -> "стратегията вече излезе от тази сделка"
            o.validUntil != null && now > o.validUntil -> "срокът ѝ мина в ${MarketTime.label(o.validUntil, now)}"
            else -> null
        }
        if (ended != null) return Step(-1, "🗑", "Изтрий я при брокера — $ended", "$head. Изтрий я и натисни „🗑 Изтрих я“.")
        val price = quote?.takeIf { now - it.time <= 3 * 3600 }?.price
        val e = Impact.relevant(o.pair, news).filter { !it.tentative && it.time > now && it.time - now <= NEWS_CARD * 60L }.minByOrNull { it.time }
        if (e != null && price != null && "ack:news:${e.id}" !in o.alerts) {
            val dist = abs(o.entry - price)
            val m = Chance.find(moves, o.pair, e.currency)?.takeIf { it.count >= Chance.MIN_NEWS }
            if (m == null || m.typical >= dist) {
                val move = m?.let { "новината обикновено мести ${o.pairName} ~${Chance.pips(it.typical, o.pair)}" } ?: "колко мести новината — неясно"
                return Step(0, "📰", "Новина за ${e.currency} в ${MarketTime.label(e.time, now)} — по-сигурно изтрий поръчката и я сложи пак след ${MarketTime.label(e.time + 15 * 60, now)}",
                    "След ${Impact.span(e.time - now)}: ${e.currency} ${e.titleBg.ifEmpty { e.title }}.\n$head е на ${Chance.pips(dist, o.pair)} от цената, а $move — " +
                        "скокът може да я задейства с приплъзване. Изтриеш ли я — след новината сигналът пак е в „Сега“, ако още важи.", "news:${e.id}")
            }
        }
        return Step(1, "⏳", "Чака цената: ${o.name} на ${p(o.entry)}",
            (price?.let { "Сега ${p(it)} — на ${Chance.pips(abs(o.entry - it), o.pair)} от входа. " } ?: "") +
                "Ще ти кажа, когато се изпълни" + (o.validUntil?.let { " · важи до ${MarketTime.label(it, now)}" } ?: "") + ".")
    }
}
