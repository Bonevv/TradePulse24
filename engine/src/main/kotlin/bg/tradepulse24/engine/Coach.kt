package bg.tradepulse24.engine

import kotlin.math.abs
import kotlin.math.max

/**
 * Треньорът: по правилата ли е сделката, ти срещу плана на стратегията, „Пътят“ (хартия → малко → нормално → професионално),
 * вечерният и седмичният преглед и уроците. Само насочва — нищо не заключва.
 * Един сигнал в няколко сметки е едно решение и се брои веднъж.
 */
object Coach {
    /** Едно решение на сигнал (най-новата сделка): същият сигнал в няколко сметки не се брои няколко пъти. */
    fun decisions(l: List<MyTrade>): List<MyTrade> = l.distinctBy { it.signalId to it.paper }

    /** Стопът е отдалечен от входа (или махнат) спрямо стопа при входа. */
    fun widened(t: MyTrade): Boolean {
        val risk = t.risk ?: return false
        val stop = t.stop ?: return true
        return (t.entry - stop) * t.dir > risk * 1.001
    }

    /** Какво не е по правилата (null — по правилата): без стоп, въпреки пазача, отдалечен стоп, лот над предложения с повече от 10%. */
    fun broken(t: MyTrade): String? = when {
        t.risk == null -> "без стоп"
        t.overrode -> "въпреки „не“ на пазача"
        widened(t) -> "отдалечен стоп"
        t.suggestedLots != null && t.lots0 > t.suggestedLots * 1.1 + 0.005 -> "лот ${Speech.r(t.lots0)} при предложени ${Speech.r(t.suggestedLots)}"
        else -> null
    }

    fun win(t: MyTrade) = (t.money ?: t.r ?: 0.0) > 0
    fun loss(t: MyTrade) = (t.money ?: t.r ?: 0.0) < 0

    /** Обобщение. withR — сделките с известен R (със стоп); you/plan — ти срещу стратегията, само където резултатът ѝ е известен (compared). */
    data class Stats(val count: Int, val wins: Int, val r: Double, val byRules: Int, val compared: Int, val you: Double, val plan: Double, val withR: Int = count) {
        val winPct: Int get() = if (count > 0) wins * 100 / count else 0
        val rulesPct: Int get() = if (count > 0) byRules * 100 / count else 0
    }

    fun stats(l: List<MyTrade>): Stats {
        val both = l.filter { it.r != null && it.planR != null }
        return Stats(l.size, l.count(::win), l.sumOf { it.r ?: 0.0 }, l.count { broken(it) == null }, both.size, both.sumOf { it.r!! }, both.sumOf { it.planR!! },
            l.count { it.r != null })
    }

    /** По стратегия или по инструмент, от най-честите. */
    fun by(l: List<MyTrade>, key: (MyTrade) -> String): List<Pair<String, Stats>> = l.groupBy(key).map { (k, v) -> k to stats(v) }.sortedByDescending { it.second.count }

    /** Най-големият спад в % за поредица сделки (R × риска в %; без записан риск — 1%). l — от най-новата към най-старата. */
    fun maxDrawdown(l: List<MyTrade>): Double {
        var sum = 0.0
        var peak = 0.0
        var worst = 0.0
        for (t in l.asReversed()) {
            sum += (t.r ?: 0.0) * (t.riskPct ?: 1.0)
            peak = max(peak, sum)
            worst = max(worst, peak - sum)
        }
        return worst
    }

    fun signedR(v: Double): String = (if (v < 0) "−" else "+") + Speech.r(abs(v)) + "R"
    private fun spokenR(v: Double): String = (if (v < 0) "минус " else "плюс ") + Speech.r(abs(v)) + " R"
    private fun trades(n: Int) = if (n == 1) "1 сделка" else "$n сделки"

    // ——— Пътят ———

    /** count/need — за лентата на напредъка (need = 0 — без брой); optional — стъпка за начинаещи, по избор при „Опитен“. */
    data class Step(val n: Int, val name: String, val goal: String, val progress: String, val done: Boolean, val count: Int = 0, val need: Int = 0,
                    val optional: Boolean = false)

    /**
     * Пътят. Стъпка е изпълнена, ако е изпълнена тя или някоя след нея — опитният не започва отначало.
     * С риск на сделка от 1% нагоре („Опитен“) хартията и малкият риск са по избор: текущата стъпка е „Нормално“.
     */
    fun path(book: TradeBook, rules: MyRules = MyRules.BEGINNER): List<Step> {
        val closed = decisions(book.closed)
        val paper = closed.filter { it.paper }.take(20)
        val small = closed.filter { !it.paper && (it.riskPct ?: 99.0) <= 0.5 + 1e-9 }.take(30)
        val last = closed.filter { !it.paper }.take(50)
        fun rules(l: List<MyTrade>) = if (l.isEmpty()) 0 else l.count { broken(it) == null } * 100 / l.size
        // Без сделки — само броят (няма какво да се мери).
        fun more(l: List<MyTrade>, text: () -> String) = if (l.isEmpty()) "" else text()
        val ok1 = paper.size >= 20 && rules(paper) >= 90
        val ok2 = small.size >= 30 && rules(small) >= 90 && maxDrawdown(small) < 6
        val ok3 = last.size >= 50 && rules(last) >= 90 && last.sumOf { it.r ?: 0.0 } > 0 && maxDrawdown(last) < 10
        val pro = rules.riskPct >= 1.0 - 1e-9
        return listOf(
            Step(1, "Хартия", "20 сделки на хартия, поне 90% по правилата: без истински пари научаваш сигнала, стопа и правилата.",
                "${paper.size} от 20" + more(paper) { " · по правилата ${rules(paper)}%" }, ok1 || ok2 || ok3, paper.size, 20, pro),
            Step(2, "Малко", "30 истински сделки с риск до 0,5% (правила „Начинаещ“), поне 90% по правилата, спад под 6%.",
                "${small.size} от 30" + more(small) { " · по правилата ${rules(small)}% · спад ${Prop.pct(maxDrawdown(small))}" }, ok2 || ok3, small.size, 30, pro),
            Step(3, "Нормално", "50 сделки на печалба в R, поне 90% по правилата, спад под 10%." + if (pro) "" else " Риск до 1% („Опитен“) — след стъпка 2.",
                "${last.size} от 50" + more(last) { " · ${signedR(last.sumOf { it.r ?: 0.0 })} · по правилата ${rules(last)}% · спад ${Prop.pct(maxDrawdown(last))}" }, ok3, last.size, 50),
            Step(4, "Професионално", "Търгувай по правилата и преглеждай резултатите всяка седмица. Повече риск — само ако резултатите го оправдават.", "", false),
        )
    }

    /** Текущата стъпка: първата неизпълнена, която не е по избор (последната, ако всичко е изпълнено). */
    fun current(path: List<Step>): Step = path.firstOrNull { !it.done && !it.optional } ?: path.last()

    // ——— Прегледи и уроци ———

    data class Review(val key: String, val title: String, val body: String, val speech: String, val lesson: String? = null)

    /** Затворените сделки: брой, печеливши, R и — ако е известно — какво щеше да е по плана на стратегията. */
    private fun summary(l: List<MyTrade>, spoken: Boolean): String {
        val s = stats(l)
        fun r(v: Double) = if (spoken) spokenR(v) else signedR(v)
        return "${trades(s.count)}, печеливши ${s.wins}, ${r(s.r)}" +
            if (s.compared > 0) ". По плана на стратегията: ${r(s.plan)} срещу твоите ${r(s.you)}" + (if (s.compared < s.count) " (за ${s.compared} от тях)" else "") else ""
    }

    /** Вечерен преглед — само в ден със сделки (по София). stopped — днес е достигнат дневният стоп; seen — вече казаните уроци. */
    fun evening(book: TradeBook, now: Long, stopped: Boolean, seen: Set<String>): Review? {
        val ds = Prop.dayStart(now, MarketTime.SOFIA)
        val opened = decisions(book.open + book.closed).filter { it.openedAt >= ds }
        val closed = decisions(book.closed).filter { (it.closedAt ?: 0) >= ds }
        if (opened.isEmpty() && closed.isEmpty()) return null
        val open = decisions(book.open).size
        fun parts(spoken: Boolean) = listOfNotNull(
            closed.filter { !it.paper }.takeIf { it.isNotEmpty() }?.let { "Затворени: " + summary(it, spoken) },
            closed.filter { it.paper }.takeIf { it.isNotEmpty() }?.let { "На хартия: " + summary(it, spoken) },
            opened.takeIf { it.isNotEmpty() }?.let { l -> "Нови: ${l.size}, по правилата ${l.count { broken(it) == null }}" },
            open.takeIf { it > 0 }?.let { "Отворени: $it" },
        )
        val lesson = lesson(book, now, stopped, seen)
        return Review("review:day:${MarketTime.dayKey(now)}", "Вечерен преглед", parts(false).joinToString(".\n") + "." + (lesson?.let { "\n\n💡 ${it.second}" } ?: ""),
            "Вечерен преглед. " + parts(true).joinToString(". ") + "." + (lesson?.let { " ${it.second}" } ?: ""), lesson?.first)
    }

    /** Седмичен преглед (неделя вечер): сделките от понеделник, най-добрата и най-слабата стратегия и докъде си по Пътя. */
    fun weekly(book: TradeBook, now: Long, rules: MyRules = MyRules.BEGINNER): Review? {
        val from = Prop.weekStart(now, MarketTime.SOFIA)
        val week = decisions(book.closed).filter { (it.closedAt ?: 0) >= from }
        if (week.isEmpty()) return null
        val l = week.filter { !it.paper }.ifEmpty { week }
        val s = stats(l)
        val by = by(l) { it.strategyName }
        val best = by.maxBy { it.second.r }
        val worst = by.minBy { it.second.r }
        val step = current(path(book, rules)).takeIf { !it.done }
        fun parts(spoken: Boolean) = listOfNotNull(
            (if (l.first().paper) "На хартия: " else "") + summary(l, spoken),
            "По правилата: ${s.byRules} от ${s.count}",
            if (by.size > 1 && best.second.r != worst.second.r)
                "Най-добре: ${best.first} (${if (spoken) spokenR(best.second.r) else signedR(best.second.r)}), най-слабо: ${worst.first} (${if (spoken) spokenR(worst.second.r) else signedR(worst.second.r)})" else null,
            step?.let { "Пътят: стъпка ${it.n} „${it.name}“" + (it.progress.takeIf { p -> p.isNotEmpty() && !spoken }?.let { p -> " — $p" } ?: "") },
        )
        return Review("review:week:${Prop.weekKey(now, MarketTime.SOFIA)}", "Седмичен преглед", parts(false).joinToString(".\n") + ".", "Седмичен преглед. " + parts(true).joinToString(". ") + ".")
    }

    /** Един нов урок по днешните сделки: (ключ, текст). Всеки урок се казва веднъж. */
    fun lesson(book: TradeBook, now: Long, stopped: Boolean, seen: Set<String>): Pair<String, String>? {
        val ds = Prop.dayStart(now, MarketTime.SOFIA)
        val all = decisions(book.closed)
        val today = all.filter { (it.closedAt ?: 0) >= ds }
        val lastToday = all.firstOrNull()?.let { (it.closedAt ?: 0) >= ds } == true
        val manual = all.filter { it.r != null && it.planR != null && it.exitReason == "manual" }.take(10)
        val early = manual.sumOf { it.r!! - it.planR!! }
        val broke = decisions(book.open + book.closed).filter { it.openedAt >= ds }.firstNotNullOfOrNull { broken(it) }
        val stops = all.count { it.exitReason == "sl" }
        val list = listOf(
            "rules" to broke?.let { "Днес имаше сделка извън правилата ($it). Правилата пазят сметката в лошите дни — а те не се познават предварително." },
            "day-stop" to if (stopped) "Днес спря по правилата. Това е умението, което пази сметката: загубата остава малка, а утре е нов ден." else null,
            "first-stop" to if (stops > 0 && stops == today.count { it.exitReason == "sl" }) "Първият ти стоп. Загубата е колкото беше сметната — около 1R. Стопът е цената на идеята, не провал." else null,
            "losing-streak" to if (lastToday && all.size >= 3 && all.take(3).all(::loss)) "Три загуби подред — случва се и на добрите стратегии. Не вдигай риска, за да си върнеш: правилата спират лошия ден." else null,
            "early" to if (manual.size >= 3 && early <= -2) "Затваряш рано: в последните ${manual.size} ръчно затворени сделки по плана щеше да имаш ${Speech.r(-early)}R повече. Остави стопа и целта да си свършат работата." else null,
            "winning-streak" to if (lastToday && all.size >= 4 && all.take(4).all(::win)) "Четири печалби подред. Сега е изкушението да вдигнеш риска — не го прави: серията не променя шансовете на следващата сделка." else null,
        )
        return list.firstOrNull { (k, v) -> v != null && k !in seen }?.let { it.first to it.second!! }
    }

    /** Ред за сутрешния обзор: колко може да рискуваш днес в основната сметка и кога да спреш. */
    fun morning(st: PropStatus): String {
        val a = st.account
        val my = st.rules
        st.personalStop?.let { return "${a.name}: ${it.text}" }
        val base = if (a.prop) a.size else st.balance
        val stops = listOfNotNull(my.dayLosses.takeIf { it > 0 }?.let { "след $it губещи" },
            my.dayPct.takeIf { it > 0 }?.let { "при −${Prop.money((if (a.prop) a.size else st.dayStartBalance) * it / 100, a.currency)}" })
        return "Днес по правилата (${a.name}): риск до ${Prop.money(base * st.riskPct / 100, a.currency)} на сделка (${Prop.pct(st.riskPct)})" +
            (if (st.halved) ", наполовина заради спада" else "") + (if (stops.isNotEmpty()) "; спри ${stops.joinToString(" или ")}" else "") + "."
    }
}
