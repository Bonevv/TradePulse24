package bg.tradepulse24.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import bg.tradepulse24.engine.Catalog
import bg.tradepulse24.engine.CatalogEntry
import bg.tradepulse24.engine.Forward
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.Odds
import bg.tradepulse24.engine.PairEval
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.floor

private data class Row3(val key: String, val entry: CatalogEntry, val eval: PairEval)

private fun statusColor(status: String) = when (status) { "suitable" -> Buy; "watch" -> Info; "random", "unstable", "few" -> Warn; else -> Sell }

/** Вероятност в цели проценти, закръглена надолу (не надценява; „65%“ значи поне 65%) и без „0%“ и „100%“: статистиката не дава сигурност. */
internal fun chanceInt(p: Double) = floor(p * 100).toInt().coerceIn(1, 99)
internal fun chancePct(p: Double) = "${chanceInt(p)}%"

/** Шансът след TRADES сделки да си на минус — допълва показания „% за плюс“ до 100. */
private fun lossPct(after: Double) = "${100 - chanceInt(after)}%"

/** ≥ 80% — зелено, ≥ 65% (прагът за препоръка) — синьо, ≥ 50% — жълто, под 50% — червено. */
internal fun chanceColor(p: Double) = when { p >= 0.8 -> Buy; p >= Odds.GOOD -> Info; p >= 0.5 -> Warn; else -> Sell }

private fun pairName(pair: String) = Instruments.get(pair)?.name ?: pair

/** „USD/JPY“ без пренасяне на нов ред след „/“ (за редове, които се пренасят). */
private fun pairNoBreak(pair: String) = pairName(pair).replace("/", "/\u2060")

/** „≈ 24 сделки“, „≈ 1,5 сделки“, „≈ 1 сделка“ — колко често дава сигнал (по теста). */
internal fun perMonthText(pm: Double): String {
    val v = if (pm >= 10) num(pm, 0) else num(pm, 1).removeSuffix(",0")
    return "≈ $v ${if (v == "1") "сделка" else "сделки"}"
}

/** Очакваният резултат на месец: „+1,2R“, „−0,3R“ (минусът — като в реда „🔭“ до него); около нулата — „около 0R“ (не „0,0R“). */
private fun monthR(v: Double) = if (abs(v) < 0.05) "около 0R" else (if (v > 0) "+" else "−") + num(abs(v), 1) + "R"

private val DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** Цветът на проверката „от теста насам“: потвърдена — зелено, ясно по-слаба — червено, на минус без тревога — жълто. */
private fun forwardColor(s: Forward.State): Color = when (s) {
    Forward.State.CONFIRMED -> Buy
    Forward.State.WEAKER -> Sell
    Forward.State.UNCONFIRMED -> Warn
    else -> Muted
}

/** Етикетът на картата от проверката „от теста насам“ (за предварителните — и докъде е стигнала). */
private fun forwardPill(s: Forward.State, n: Int, provisional: Boolean): Pair<String, Color>? = when (s) {
    Forward.State.CONFIRMED -> "✓ потвърдена след теста" to Buy
    Forward.State.WEAKER -> "⚠ по-слаба след теста" to Sell
    Forward.State.UNCONFIRMED -> if (provisional) "не се потвърди" to Warn else null
    Forward.State.PENDING, Forward.State.NONE -> if (provisional) "проверява се $n/${Forward.CONFIRM}" to Info else null
}

@Composable
fun StrategiesScreen(state: UiState, vm: MainViewModel) {
    val catalog = vm.catalog
    var onlyApproved by rememberSaveable { mutableStateOf(true) }
    var onlyMine by rememberSaveable { mutableStateOf(false) }
    var pair by rememberSaveable { mutableStateOf("") }
    val style = state.settings.tradeStyle
    val ranked = remember(catalog, style) { catalog.ranked(style) }
    val recommended = remember(catalog, style) { catalog.recommended(style) }
    val approved = remember(catalog) { catalog.approved.toSet() }
    // „Само одобрени“ — без двойниците (различни имена, еднакви сделки), както в сравнението.
    val unique = remember(catalog) { catalog.ranked().toSet() }
    // Одобрените — от най-вероятно печелившата; след тях неодобрените — по теста срещу случайни входове.
    val rows = remember(catalog) {
        catalog.entries.flatMap { e -> e.pairs.map { p -> Row3("${e.id}|${p.pair}", e, p) } }
            .sortedWith(compareBy({ if (it.key in approved) 0 else 1 }, { if (it.key in approved) -(catalog.chance(it.key)?.edge ?: -1.0) else 0.0 }, { -(it.eval.bench?.z ?: -9.0) }))
    }
    val shown = rows.filter { r ->
        (!onlyApproved || r.key in unique) && (!onlyMine || r.key in state.selection) && (pair.isEmpty() || r.eval.pair == pair) && catalog.styleOk(r.entry.id, style)
    }.take(400)
    val recSet = recommended.toSet()
    LazyVerticalGrid(GridCells.Adaptive(360.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fullLine("compare") { ComparePanel(state, vm, catalog, style, ranked, recommended) }
        fullLine("filters") {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(onlyApproved, { onlyApproved = !onlyApproved }, label = { Text("Само одобрени") })
                    FilterChip(onlyMine, { onlyMine = !onlyMine }, label = { Text("Само следените") })
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(pair.isEmpty(), { pair = "" }, label = { Text("Всички") })
                    for (i in Instruments.CORE) FilterChip(pair == i.key, { pair = if (pair == i.key) "" else i.key }, label = { Text(i.name) })
                }
                Hint("Показани: ${shown.size}" + if (onlyApproved) " · от най-вероятно печелившата" else "")
            }
        }
        items(shown, key = { it.key }) { r ->
            val chance = catalog.chance(r.key)?.takeIf { r.key in approved }
            val why = chance?.let { whyNot(r.key, r.entry, it.edge, r.key in ranked, recommended, catalog) }
            StrategyCard(r, chance, why, r.key in recSet, r.key in state.selection, r.key in approved, catalog) { vm.toggle(r.key) }
        }
    }
}

private class Group(val title: String, val keys: List<String>, val mine: Boolean = false)

/**
 * „6 комбинации · 4 инструмента · ≈ 87 сделки/мес.“; ако от поне 4 над половината са на един инструмент — и колко („12 на XAU/USD“).
 * Сделките на месец са по теста (сбор за групата; някои съвпадат и се сливат в един план).
 */
private fun spread(keys: Collection<String>, catalog: Catalog): String {
    val byPair = keys.groupingBy { it.substringAfter('|') }.eachCount()
    var base = "${keys.size} ${if (keys.size == 1) "комбинация" else "комбинации"} · ${byPair.size} ${if (byPair.size == 1) "инструмент" else "инструмента"}"
    val perMonth = keys.mapNotNull { catalog.perMonth(it) }
    if (perMonth.isNotEmpty()) base += " · " + perMonthText(perMonth.sum()).replace(' ', '\u00A0') + "/мес."
    val top = byPair.maxByOrNull { it.value } ?: return base
    return if (keys.size >= 4 && byPair.size > 1 && top.value * 2 > keys.size) "$base · ${top.value}\u00A0на\u00A0${pairNoBreak(top.key)}" else base
}

/** Защо силна комбинация (поне Odds.GOOD) не е в препоръката — същите правила като Catalog.recommended. */
private fun whyNot(key: String, entry: CatalogEntry, edge: Double, ranked: Boolean, recommended: List<String>, catalog: Catalog): String? {
    if (edge < Odds.GOOD || key in recommended) return null
    if (!ranked) return "Еднакви сделки с друга комбинация — в сравнението се брои веднъж."
    val state = catalog.forwardState(key)
    if (state == Forward.State.WEAKER) return "Не е в препоръката: след теста печели ясно по-малко от очакваното."
    if (entry.provisional && state == Forward.State.UNCONFIRMED)
        return "Не е в препоръката: предварителна, която не се потвърди — ${Forward.line(catalog.forwardOf(key))}."
    if (entry.provisional && state != Forward.State.CONFIRMED)
        return "Не е в препоръката: предварителна — влиза, когато след теста има поне ${Forward.CONFIRM} сделки и общо е на плюс (засега ${catalog.forwardOf(key)?.n ?: 0})."
    val pair = key.substringAfter('|')
    val swing = entry.style == "swing"
    if (recommended.count { it.substringAfter('|') == pair && (catalog.entry(it.substringBefore('|'))?.style == "swing") == swing } >= Odds.PER_PAIR)
        return "Не е в препоръката: вече има ${Odds.PER_PAIR} ${if (swing) "суинг" else "дневни"} на\u00A0${pairNoBreak(pair)}, които носят повече на месец."
    if (recommended.size >= Odds.MAX) return "Не е в препоръката: вече има ${Odds.MAX}, които носят повече на месец."
    return null
}

/**
 * „Коя е по-вероятно да печели“: групите (Препоръчаните / Топ 15 / Всички одобрени / Твоят избор) със средната вероятност —
 * избират се с едно докосване; отдолу — препоръката по име. Статистика от минали данни, не прогноза.
 */
@Composable
private fun ComparePanel(state: UiState, vm: MainViewModel, catalog: Catalog, style: String, ranked: List<String>, recommended: List<String>) {
    val selection = state.selection
    val top = ranked.take(15)
    val groups = buildList {
        if (recommended.isNotEmpty()) add(Group("★ Препоръчаните", recommended))
        if (ranked.size > top.size) add(Group("Топ ${top.size}", top))
        add(Group("Всички одобрени", ranked))
        if (selection.isNotEmpty() && none { it.keys.toSet() == selection }) add(Group("Твоят избор", selection.toList(), mine = true))
    }
    val best = recommended.firstOrNull()?.let { key -> catalog.chance(key)?.let { key to it } }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🏆 Коя е по-вероятно да печели", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Why("Как се смята вероятността", explain(catalog, top), best?.let { (key, c) -> example(catalog, key, c) } ?: "")
        }
        Hint("Всяка одобрена комбинация е сравнена с всички ${catalog.prior.tested} тествани — с по-високите разходи и с поправка за късмета. Статистика от минали данни, не прогноза.")
        Spacer(Modifier.height(6.dp))
        StylePicker(style) { vm.setStyle(it) }
        val choose: @Composable () -> Unit = {
            Column {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Средна вероятност да е печеливша. Избери какво да следиш:", fontSize = 13.sp, color = Muted, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                    if (selection.isNotEmpty()) TextButton(onClick = { vm.setSelection(emptySet()) }) { Text("Изчисти") }
                }
                for (g in groups) {
                    val picked = g.mine || g.keys.toSet() == selection
                    GroupRow(g.title, spread(g.keys, catalog), catalog.meanEdge(g.keys), picked, if (g.mine) null else ({ vm.setSelection(g.keys.toSet()) }))
                }
                if (selection.isEmpty()) Hint("Не следиш нищо — избери група или отметни карти отдолу.", Warn)
                if (best != null) {
                    // „Препоръчаните“ имат най-високия среден шанс от групите — тогава го казваме; иначе само правилата за избора им.
                    val recMean = catalog.meanEdge(recommended) ?: 0.0
                    val highest = groups.filter { !it.mine && it.keys != recommended }.mapNotNull { catalog.meanEdge(it.keys) }.all { recMean >= it - 0.005 }
                    Text("👉 Най-разумно: ★ Препоръчаните — всяка поне ${chancePct(Odds.GOOD)}, първо тези, които носят най-много на месец, " +
                        "до ${Odds.PER_PAIR} на инструмент в дневната и ${Odds.PER_PAIR} в суинг." +
                        if (highest && groups.size > 1) " Повече комбинации дават повече сигнали, но по-нисък среден шанс." else "",
                        color = Info, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp))
                } else Hint("За този стил няма комбинация с поне ${chancePct(Odds.GOOD)} и чист тест — по подразбиране се следят най-вероятните 5.", Warn)
                ForwardLine(state.forward, catalog, state.now, state.refreshing) { vm.checkForward() }
            }
        }
        val list: @Composable () -> Unit = {
            Column {
                Text("★ Препоръката — първо тази, която носи най-много на месец:", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                recommended.forEachIndexed { i, key -> RecRow(i + 1, key, catalog) }
                val perMonth = recommended.mapNotNull { catalog.perMonth(it) }.sum()
                val monthly = recommended.mapNotNull { catalog.monthlyR(it) }.sum()
                if (perMonth > 0) Hint("Общо ${perMonthText(perMonth)} на месец (някои съвпадат и стават един план) · очаквано ${monthR(monthly)} на месец, " +
                    "ако влизаш във всеки сигнал — след поправката за късмета, не е обещание.")
                val after = recommended.mapNotNull { catalog.chance(it)?.after }.maxOrNull() ?: 0.5
                Hint("Дори при най-добрата от тях остава ${lossPct(after)} шанс след ${Odds.TRADES} сделки да си на минус — затова рискът на сделка е малък.")
            }
        }
        BoxWithConstraints {
            if (maxWidth >= 720.dp && best != null) Row {
                Box(Modifier.weight(1f)) { choose() }
                Spacer(Modifier.width(24.dp))
                Box(Modifier.weight(1f)) { list() }
            } else Column {
                choose()
                if (best != null) list()
            }
        }
    }
}

@Composable
private fun GroupRow(title: String, sub: String, edge: Double?, picked: Boolean, onPick: (() -> Unit)?) {
    val base = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
    Row((if (onPick != null) base.selectable(picked, onClick = onPick, role = Role.RadioButton) else base).padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = picked, onClick = null, modifier = Modifier.padding(start = 4.dp, end = 10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 19.sp)
            Text(sub, fontSize = 12.sp, color = Muted, lineHeight = 16.sp)
            if (edge != null) LinearProgressIndicator(progress = { edge.toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp),
                color = chanceColor(edge), trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {})
        }
        Text(edge?.let(::chancePct) ?: "—", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = edge?.let(::chanceColor) ?: Muted,
            textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
    }
}

@Composable
private fun RecRow(n: Int, key: String, catalog: Catalog) {
    val entry = catalog.entry(key.substringBefore('|')) ?: return
    val c = catalog.chance(key) ?: return
    val perMonth = catalog.perMonth(key)
    val f = catalog.forwardOf(key)?.takeIf { it.n > 0 }
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$n.", color = Muted, fontSize = 13.sp, modifier = Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // „USD/JPY · H1 · ≈ 24 сделки и +1,9R на месец“ — по това е подредена препоръката.
            Hint("${pairName(key.substringAfter('|'))} · ${entry.tf} · " +
                (perMonth?.let { "${perMonthText(it)} и ${monthR(c.r * it)} на месец" } ?: "${chancePct(c.after)} за плюс след ${Odds.TRADES} сделки"))
            if (f != null) Hint("🔭 ${Forward.line(f)}", forwardColor(catalog.forwardState(key)))
        }
        Spacer(Modifier.width(8.dp))
        Pill(chancePct(c.edge), chanceColor(c.edge))
    }
}

/** Редът за проверката „от теста насам“: докъде е стигнала, колко сделки има след теста, и бутонът „Провери сега“. */
@Composable
private fun ForwardLine(f: Forward.Status, catalog: Catalog, now: Long, busy: Boolean, check: () -> Unit) {
    val end = MarketTime.sofia(catalog.dataEnd).toLocalDate().format(DAY)
    val text = when {
        f.pending > 0 -> "🔭 Проверка от теста насам: върви — остават ${f.pending} ${if (f.pending == 1) "стратегия" else "стратегии"}."
        f.doneAt > 0 -> "🔭 След края на теста (${end}): ${f.trades} ${if (f.trades == 1) "сделка" else "сделки"} в ${f.combos} " +
            "${if (f.combos == 1) "комбинация" else "комбинации"} · проверено ${MarketTime.label(f.doneAt, now)}."
        else -> "🔭 Проверка от теста насам: още не е минала — върви сама веднъж на ден."
    }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Info, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
        Why("Проверка „от теста насам“", forwardWhy(end))
        TextButton(onClick = check, enabled = !busy) { Text("Провери сега") }
    }
    f.errors.firstOrNull()?.let { Hint("Грешка при проверката: $it", Warn) }
}

private fun forwardWhy(end: String) = listOf(
    "Тестът е по историята до $end. Всеки ден телефонът пуска одобрените стратегии (и избраните от теб) върху новите свещи след тази дата. " +
        "Тези сделки не са виждани при избора на правилата — чиста проверка, все едно си търгувал по сигналите.",
    "Всяка сделка след теста се добавя към шанса и тежи колкото една сделка от теста — затова в началото процентите се мърдат малко.",
    "Предварителните (правилата им са добавени, след като историята вече е разгледана) влизат в препоръката само когато след теста имат поне ${Forward.CONFIRM} сделки и общо са на плюс.",
    "Ако комбинация след поне ${Forward.ALARM_MIN} сделки печели ясно по-малко от очакваното (под 1% шанс това да е случайно), тя излиза от препоръката.",
    "Когато препоръката се смени, идва известие. Ако следиш ★ Препоръчаните, сигналите идват по новия списък; ако си избрал сам — решаваш ти.",
    "Сделките са по свещите в телефона: резултатът се гледа с по-високите разходи от теста (двоен спред, приплъзване, суап). Нужни са цени — ключ за Tiingo, Twelve Data или OANDA.",
).joinToString("\n\n")

/** Обяснението зад „?“ — с числата от каталога, без твърдения, които данните не показват. */
private fun explain(catalog: Catalog, top: List<String>): String {
    val parts = mutableListOf(
        "Всяка одобрена комбинация (стратегия + инструмент) е сравнена с всички ${catalog.prior.tested} тествани. Резултатът се мери след по-високите разходи " +
            "от теста (двоен спред, приплъзване, суап) и спрямо разсейването на сделките ѝ — така честно се сравняват стратегии с малки и с големи печалби на сделка.",
        "Поправка за късмета: при над хиляда теста някои излизат добре случайно. Затова резултатът на всяка се „свива“ към средното за всички — " +
            "толкова повече, колкото по-малко сделки има.",
        "„% да е печеливша“ — колко вероятно е истинският ѝ резултат да е над нулата. „% за плюс след ${Odds.TRADES} сделки“ — колко вероятно е сборът " +
            "от следващите ${Odds.TRADES} сделки да е на плюс. Второто е по-близо до 50%: и печелившата стратегия има губещи серии.",
        "„Одобрена“ значи, че е минала честния тест: печели повече от случайни входове със същия дял покупки (z ≥ 1,65), печели и в първия, и в последния " +
            "(отделен) период и остава на плюс при двоен спред, приплъзване и суап. Одобрена не значи сигурна — процентът показва колко. " +
            "Етикетът на картата (напр. „подходяща“) е от теста на самата комбинация, а процентът я сравнява с всички.",
        "„Предварителна“ — правилата ѝ са добавени или преработени, след като историята вече е разгледана. Тестът ѝ не е напълно чист " +
            "и процентът може да е завишен — затова влиза в препоръката само когато след теста има поне ${Forward.CONFIRM} сделки и общо е на плюс (проверката „от теста насам“).",
        "Препоръката е подредена по очаквания резултат на месец: очакваният R на сделка (след поправката) по колко сделки дава на месец в теста. " +
            "Така по-честите печеливши стратегии дават повече сигнали. Влизат само тези с поне ${chancePct(Odds.GOOD)}, до ${Odds.PER_PAIR} на инструмент " +
            "в дневната и ${Odds.PER_PAIR} в суинг търговията и до ${Odds.MAX} общо.",
        "Проверката „от теста насам“: всеки ден телефонът пуска одобрените стратегии върху новите свещи след края на теста. Тези сделки се добавят " +
            "към шанса; ако комбинация печели ясно по-малко от очакваното, излиза от препоръката.",
    )
    concentration(catalog, top)?.let { parts += it }
    parts += "Статистика от минали данни, не прогноза — пазарът се променя."
    return parts.joinToString("\n\n")
}

/** Ако над половината от Топ 15 са на един инструмент — колко и дали печелят главно от покупките (по данните от теста). */
private fun concentration(catalog: Catalog, top: List<String>): String? {
    val (pair, keys) = top.groupBy { it.substringAfter('|') }.maxByOrNull { it.value.size } ?: return null
    if (keys.size * 2 <= top.size) return null
    val evals = keys.mapNotNull { catalog.evalOf(it) }
    fun total(side: (PairEval) -> bg.tradepulse24.engine.Side?) = evals.sumOf { e -> side(e)?.let { it.trades * (it.avgR ?: 0.0) } ?: 0.0 }
    val long = total { it.long }; val short = total { it.short }
    val bias = if (long > 0 && long >= 2 * maxOf(short, 0.0)) " и печелят главно от покупките" else if (short > 0 && short >= 2 * maxOf(long, 0.0)) " и печелят главно от продажбите" else ""
    return "${keys.size} от Топ ${top.size} са на ${pairName(pair)}$bias. Ако този пазар смени поведението си, могат да губят заедно — " +
        "затова препоръката взема най-много ${Odds.PER_PAIR} на инструмент в дневната и ${Odds.PER_PAIR} в суинг търговията и до ${Odds.MAX} общо."
}

private fun example(catalog: Catalog, key: String, c: Odds.Chance): String {
    val entry = catalog.entry(key.substringBefore('|'))
    val e = catalog.evalOf(key)
    return "„${entry?.name ?: key}“ (${pairName(key.substringAfter('|'))} · ${entry?.tf ?: ""}): ${chancePct(c.edge)} да е печеливша и ${chancePct(c.after)} за плюс " +
        "след ${Odds.TRADES} сделки — тоест около ${lossPct(c.after)} шанс след ${Odds.TRADES} сделки пак да си на минус. " +
        "Очаквано на сделка след поправката: ${signed(c.r)}R (в теста със стрес: ${signed(e?.stressR)}R)." +
        (catalog.perMonth(key)?.let { " Дава ${perMonthText(it)} на месец — очаквано ${monthR(c.r * it)} на месец." } ?: "")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StrategyCard(r: Row3, chance: Odds.Chance?, whyNot: String?, recommended: Boolean, selected: Boolean, approved: Boolean, catalog: Catalog, toggle: () -> Unit) {
    var open by rememberSaveable(r.key) { mutableStateOf(false) }
    val e = r.eval
    // Проверката „от теста насам“ — за одобрените и за избраните (тях телефонът проверява).
    val checked = approved || selected
    val fwd = catalog.forwardOf(r.key)?.takeIf { checked && it.n > 0 }
    val fwdState = if (checked) catalog.forwardState(r.key) else Forward.State.NONE
    val perMonth = catalog.perMonth(r.key)
    Panel(Modifier.animateContentSize().clickable { open = !open }, border = if (selected) MaterialTheme.colorScheme.primary else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.entry.name, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Text("${pairName(e.pair)} · ${r.entry.tf} · ${if (r.entry.style == "swing") "суинг" else "дневна"}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            Checkbox(checked = selected, onCheckedChange = { toggle() })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (recommended) Pill("★ препоръчана", Buy)
            Pill(e.label.ifEmpty { e.status }, statusColor(e.status))
            if (r.entry.provisional) Pill("предварителна", Warn)
            if (checked) forwardPill(fwdState, fwd?.n ?: 0, r.entry.provisional && approved)?.let { (t, c) -> Pill(t, c) }
        }
        chance?.let { c ->
            Text("🎯 ${chancePct(c.edge)} да е печеливша · ${chancePct(c.after)} за плюс след ${Odds.TRADES} сделки", color = chanceColor(c.edge),
                fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))
        }
        if (perMonth != null) Hint("📅 ${perMonthText(perMonth)} на месец" + (chance?.let { " · очаквано ${monthR(it.r * perMonth)} на месец" } ?: ""))
        if (fwd != null) Text("🔭 ${Forward.line(fwd)}", color = forwardColor(fwdState), fontSize = 13.sp, lineHeight = 17.sp)
        whyNot?.let { Hint(it, if (r.entry.provisional || fwdState == Forward.State.WEAKER) Warn else Muted) }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Stat("Сделки", "${e.trades}")
            Stat("Средно", "${signed(e.avgR)}R", if ((e.avgR ?: 0.0) > 0) Buy else Sell)
            Stat("Над случ.", e.bench?.let { "${it.pct}%" } ?: "—", if ((e.bench?.z ?: 0.0) >= 1.65) Buy else Warn)
            Stat("Със стрес", "${signed(e.stressR)}R", if ((e.stressR ?: -1.0) > 0) Buy else Sell)
        }
        if (open) {
            chance?.let {
                Line("Очаквано на сделка", "${signed(it.r)}R", if (it.r > 0) Buy else Sell)
                Hint("След поправката за късмета — по-малко от теста, защото част от резултата там е случайност." +
                    if (it.forward > 0) " По теста: ${signed(it.testR)}R; с ${it.forward} ${if (it.forward == 1) "сделка" else "сделки"} след теста: ${signed(it.r)}R." else "")
            }
            if (fwd != null) {
                Line("След теста", "${fwd.n} · ${signed(fwd.avgStress)}R", forwardColor(fwdState))
                Hint("Сделки със сигнал след края на теста, по свещите в телефона — R при по-високите разходи от теста. Общо ${signed(fwd.totalR, 1)}R, печеливши ${fwd.wins} от ${fwd.n}.")
                if (fwdState == Forward.State.WEAKER) Hint("След теста печели ясно по-малко от очакваното (под 1% шанс това да е случайно) — не влиза в препоръката.", Warn)
            }
            if (r.entry.provisional && chance != null) Hint("Предварителна: правилата ѝ са добавени или преработени, след като историята вече е разгледана — " +
                "тестът ѝ не е напълно чист и процентът може да е завишен. " + when (fwdState) {
                    Forward.State.CONFIRMED -> "Потвърди се: след теста има ${fwd?.n ?: 0} сделки и общо е на плюс — може да е в препоръката."
                    Forward.State.UNCONFIRMED -> "Не се потвърди: след теста има ${fwd?.n ?: 0} сделки, но общо не е на плюс — не влиза в препоръката."
                    else -> "Затова влиза в препоръката само когато след теста има поне ${Forward.CONFIRM} сделки и общо е на плюс (засега ${fwd?.n ?: 0})."
                }, Warn)
            Line("Печеливши", e.winRate?.let { num(it, 1) + "%" } ?: "—")
            Line("Profit factor", num(e.profitFactor))
            Line("t-статистика", num(e.tStat))
            Line("z срещу случайни входове", num(e.bench?.z) + " (${e.bench?.runs ?: 0} симулации)")
            e.long?.let { Line("Покупки", "${it.trades} · ${signed(it.avgR)}R") }
            e.short?.let { Line("Продажби", "${it.trades} · ${signed(it.avgR)}R") }
            if (e.years.isNotEmpty()) Hint("По години: " + e.years.joinToString(" · ") { y -> "${y.getOrNull(0)?.toInt() ?: "?"}: ${signed(y.getOrNull(2))}R" })
            if (e.reason.isNotBlank()) Hint(e.reason, if (approved) Muted else Warn)
            if (r.entry.short.isNotBlank()) Text(r.entry.short, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            if (r.entry.rules.isNotEmpty()) { Text("Вход:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)); r.entry.rules.forEach { Hint("• $it", MaterialTheme.colorScheme.onSurfaceVariant) } }
            if (r.entry.exitRules.isNotEmpty()) { Text("Изход:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)); r.entry.exitRules.forEach { Hint("• $it", MaterialTheme.colorScheme.onSurfaceVariant) } }
            r.entry.note?.let { Hint(it) }
            if (!approved && selected) Hint("Внимание: тази комбинация не мина честния тест.", Warn)
        }
    }
}

/** Стил на търговия — тук е единственото място: избира кои стратегии се следят. */
@Composable
fun StylePicker(style: String, onPick: (String) -> Unit) {
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Стил:", color = Muted, fontSize = 13.sp)
            FilterChip(style == "day", { onPick("day") }, label = { Text("Дневна") })
            FilterChip(style == "swing", { onPick("swing") }, label = { Text("Суинг") })
            FilterChip(style == "all", { onPick("all") }, label = { Text("И двете") })
        }
        Hint(when (style) {
            "day" -> "Само дневни стратегии: влизане и излизане в рамките на деня."
            "swing" -> "Само суинг: сделките се държат от няколко дни до седмици."
            else -> "Дневни и суинг стратегии заедно."
        })
    }
}
