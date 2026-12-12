package bg.tradepulse24.engine

/**
 * Кое известие засяга моите сделки — за да е ясно още от заглавието:
 * 💼 — твоята сделка (от „Влязох“): какво да направиш при брокера; 📡 — само сигнал на стратегията, без твоя сделка.
 * Новина (напомняне, резултат, важно заглавие) за валута на отворена моя сделка казва дали е в полза или срещу нея.
 */
object MyNews {
    const val MINE = "💼"
    const val SIGNAL = "📡"

    /** Моите отворени сделки на един инструмент в една посока (в няколко сметки — заедно). */
    data class Group(val pair: String, val name: String, val dir: Int, val trades: List<MyTrade>) {
        val ids: List<String> get() = trades.map { it.id }
        private val paper: Boolean get() = trades.all { it.paper }
        private val side: String get() = if (dir > 0) "покупка" else "продажба"
        private val where: String get() = when {
            paper -> " на хартия"
            trades.size > 1 -> " (${trades.size} сметки)"
            else -> ""
        }
        /** „твоята покупка XAU/USD“, „твоята продажба EUR/USD (2 сметки)“, „твоята покупка XAU/USD на хартия“. */
        val label: String get() = "твоята $side $name$where"
        /** За глас: „твоята покупка по XAU/USD“. */
        val spoken: String get() = "твоята${if (paper) " хартиена" else ""} $side по $name"
        /** Стопът — когато сделката е една и има стоп. */
        val stop: Double? get() = trades.singleOrNull()?.stop
    }

    fun groups(open: List<MyTrade>): List<Group> =
        open.groupBy { it.pair to it.dir }.map { (k, list) -> Group(k.first, list.first().pairName.ifEmpty { k.first }, k.second, list) }

    /** Редове към известието, изречение за гласа и сделките, които засяга. */
    data class Hit(val lines: List<String>, val speech: String, val about: List<String>)

    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

    /**
     * Преди новината: по-добри данни (ястребов тон) — в полза или срещу всяка засегната сделка; колко обикновено мести новината
     * инструмента срещу стопа (move, по веднъж на инструмент); какво да направиш със сделката (advise — Guide.beforeNews, редове „👉 …“);
     * правилото на prop фирмата, ако сметката има такова. null — новината не засяга отворена моя сделка.
     */
    fun before(e: CalendarEvent, open: List<MyTrade>, accounts: List<PropAccount> = emptyList(), advise: (Group) -> List<String> = { emptyList() },
               move: (Group) -> String? = { null }): Hit? {
        val hit = groups(open).filter { Impact.touches(it.pair, e.currency) }
        if (hit.isEmpty()) return null
        val k = Impact.kind(e)
        val (good, bad) = if (k == Impact.Kind.TALK) "ястребов тон" to "гълъбов" else "по-добри данни" to "по-слаби"
        val lines = ArrayList<String>()
        val spoken = ArrayList<String>()
        val moved = HashSet<String>()
        val todo = ArrayList<String>()
        for (g in hit.take(4)) {
            val s = Impact.sign(g.pair, e.currency)
            val help = s * g.dir > 0
            when {
                k == Impact.Kind.HOLIDAY -> lines.add("$MINE ${cap(g.label)}: празник за ${e.currency} — по-тънък пазар, възможни резки движения.")
                // Индекс или петрол: новината го мести, но в коя посока — неясно (силни данни могат и да го качат, и да го свалят).
                s == 0 -> {
                    lines.add("$MINE ${cap(g.label)}: новина за ${e.currency} — посоката за ${g.name} е неясна, цената може да скочи и нагоре, и надолу.")
                    spoken.add("Имаш отворена ${g.spoken.removePrefix("твоята ")}: посоката от новината е неясна, но цената може да скочи.")
                    if (moved.add(g.pair)) move(g)?.let { lines.add(it) }
                    advise(g).let { a -> lines.addAll(a); todo.addAll(a) }
                }
                else -> {
                    lines.add("$MINE ${cap(g.label)}: $good за ${e.currency} — ${if (help) "в нейна полза" else "срещу нея"}, $bad — ${if (help) "срещу нея" else "в нейна полза"}.")
                    spoken.add("Имаш отворена ${g.spoken.removePrefix("твоята ")}: $good ${if (help) "са в нейна полза" else "са срещу нея"}.")
                    if (moved.add(g.pair)) move(g)?.let { lines.add(it) }
                    advise(g).let { a -> lines.addAll(a); todo.addAll(a) }
                }
            }
        }
        // Правилото на фирмата за новини — за сметките със засегнати сделки.
        val ids = hit.flatMap { it.trades }.mapNotNull { it.account }.toSet()
        for (a in accounts.filter { it.id in ids && Prop.newsCovered(it) }) {
            val rule = Prop.firstSentence(a.rules?.newsEffect.orEmpty())
            if (rule.isNotBlank()) lines.add("📋 ${a.name}: $rule")
        }
        if (todo.isEmpty()) lines.add("Около новината цената скача и стопът може да се изпълни по-лошо — не го мести по-близо.")
        if (spoken.isEmpty()) spoken.add("Имаш отворена сделка по ${hit.first().name}.")
        // Гласът казва и първото указание: „Съвет: премести стопа на входа 1,1 преди новината.“
        val say = todo.firstOrNull()?.substringAfter(": ")?.substringBefore(" — ")?.let { " Съвет: " + it.replaceFirstChar { c -> c.lowercase() } + "." } ?: ""
        return Hit(lines, spoken.take(2).joinToString(" ") + say, hit.flatMap { it.ids })
    }

    /** След резултата: в полза или срещу всяка засегната сделка (по числото спрямо прогнозата). null — не засяга моя сделка. */
    fun after(e: CalendarEvent, open: List<MyTrade>): Hit? {
        val hit = groups(open).filter { Impact.touches(it.pair, e.currency) }
        if (hit.isEmpty()) return null
        val g0 = Impact.good(e)
        val lines = ArrayList<String>()
        val spoken = ArrayList<String>()
        for (g in hit.take(4)) {
            if (g0 == null) { lines.add("$MINE ${cap(g.label)}: без ясна посока от самата новина."); continue }
            val s = Impact.sign(g.pair, e.currency)
            if (s == 0) { lines.add("$MINE ${cap(g.label)}: какво значи резултатът за ${g.name} — неясно (не следва само ${e.currency}). Гледай цената и стопа."); continue }
            val move = if (g0) s else -s
            val help = move * g.dir > 0
            val stop = g.stop?.takeIf { !help }?.let { " Стопът ти е ${Speech.price(it, g.pair)}." } ?: ""
            lines.add((if (help) "$MINE Резултатът е в полза на " else "⚠ $MINE Резултатът е срещу ") + "${g.label} (${g.name} ${Impact.arrow(move)}).$stop")
            spoken.add("Резултатът е ${if (help) "в полза на" else "срещу"} ${g.spoken}.")
        }
        return Hit(lines, spoken.take(2).joinToString(" "), hit.flatMap { it.ids })
    }

    /** Посоката на инструмента, когато валутата поскъпва — и за златото (XAU). */
    private fun sign(pair: String, currency: String): Int = if (pair == "XAUUSD" && currency == "XAU") 1 else Impact.sign(pair, currency)

    /** Заглавието засяга инструмента: по валутата му (и златото — по XAU); индексите и петролът — по валутата си, без посока. */
    private fun touches(pair: String, currency: String): Boolean = sign(pair, currency) != 0 || Impact.touches(pair, currency)

    /** Важно заглавие: по оценката на AI за валутите — в полза или срещу всяка засегната сделка. null — не засяга моя сделка. */
    fun headline(h: Headline, open: List<MyTrade>): Hit? {
        val hit = groups(open).filter { g -> h.currencies.any { touches(g.pair, it) } || h.tone.keys.any { touches(g.pair, it) } }
        if (hit.isEmpty()) return null
        val lines = ArrayList<String>()
        val spoken = ArrayList<String>()
        for (g in hit.take(4)) {
            val move = h.tone.entries.sumOf { (c, v) -> sign(g.pair, c) * v.coerceIn(-1, 1) }
            when {
                move == 0 -> lines.add("$MINE Засяга ${g.label} — посоката не е ясна.")
                move * g.dir > 0 -> { lines.add("$MINE По оценката на AI — в полза на ${g.label} (${g.name} ${Impact.arrow(move)})."); spoken.add("По оценката на AI това е в полза на ${g.spoken}.") }
                else -> { lines.add("⚠ $MINE По оценката на AI — срещу ${g.label} (${g.name} ${Impact.arrow(move)})."); spoken.add("По оценката на AI това е срещу ${g.spoken}.") }
            }
        }
        return Hit(lines, spoken.take(2).joinToString(" "), hit.flatMap { it.ids })
    }

    /** Известие с бележката за моите сделки: 💼 отпред, редовете под първия, гласът — накрая. */
    fun apply(a: Announcement, hit: Hit?, firstLines: Int = 1): Announcement {
        if (hit == null) return a
        val body = a.body.split("\n").let { l -> (l.take(firstLines) + hit.lines + l.drop(firstLines)).filter { it.isNotBlank() } }.joinToString("\n")
        return a.copy(title = "$MINE ${a.title}", body = body, speech = listOf(a.speech, hit.speech).filter { it.isNotBlank() }.joinToString(" "), about = hit.about)
    }
}
