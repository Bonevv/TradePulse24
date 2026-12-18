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
import bg.tradepulse24.app.Secrets
import bg.tradepulse24.engine.Backward
import bg.tradepulse24.engine.Catalog
import bg.tradepulse24.engine.CatalogEntry
import bg.tradepulse24.engine.Crosses
import bg.tradepulse24.engine.Forward
import bg.tradepulse24.engine.Guide
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.Management
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.Odds
import bg.tradepulse24.engine.PairEval
import bg.tradepulse24.engine.Paper
import bg.tradepulse24.engine.TradeHours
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

@Composable
fun StrategiesScreen(state: UiState, vm: MainViewModel) {
    val catalog = vm.catalog
    var onlyApproved by rememberSaveable { mutableStateOf(true) }
    var onlyMine by rememberSaveable { mutableStateOf(false) }
    var pair by rememberSaveable { mutableStateOf("") }
    val style = state.settings.tradeStyle
    val ranked = remember(catalog, style) { catalog.ranked(style) }
    // Препоръката и защо силните извън нея са прескочени — от самия подбор.
    val pick = remember(catalog, style) { catalog.pick(style) }
    val recommended = pick.keys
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
        if (state.selection.isNotEmpty()) fullLine("risk") { RiskPanel(state, catalog) }
        fullLine("paper") { PaperPanel(state, vm, catalog) }
        fullLine("filters") {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(onlyApproved, { onlyApproved = !onlyApproved }, label = { Text("Само одобрени") })
                    FilterChip(onlyMine, { onlyMine = !onlyMine }, label = { Text("Само следените") })
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(pair.isEmpty(), { pair = "" }, label = { Text("Всички") })
                    for (i in Instruments.SIGNALS) FilterChip(pair == i.key, { pair = if (pair == i.key) "" else i.key }, label = { Text(i.name) })
                }
                Hint("Показани: ${shown.size}" + if (onlyApproved) " · от най-вероятно печелившата" else "")
            }
        }
        items(shown, key = { it.key }) { r ->
            val chance = catalog.chance(r.key)?.takeIf { r.key in approved }
            val why = chance?.let { whyNot(r.key, r.entry, it.edge, r.key in ranked, pick, catalog) }
            val since = state.settings.paper[r.key]
            StrategyCard(r, chance, why, r.key in recSet, r.key in state.selection, r.key in approved, catalog,
                paper = since?.let { it to Paper.stats(state.paperBook, r.key) }, togglePaper = { vm.setPaper(listOf(r.key), since == null) }) { vm.toggle(r.key) }
        }
    }
}

/**
 * „6 комбинации · 4 инструмента · ≈ 87 сделки/мес.“; ако от поне 4 над половината са на един инструмент — и колко („12 на XAU/USD“).
 * Сделките на месец са тези, които мога да хвана (в часовете ми, ако са зададени); някои съвпадат и се сливат в един план.
 */
private fun spread(keys: Collection<String>, catalog: Catalog): String {
    val byPair = keys.groupingBy { it.substringAfter('|') }.eachCount()
    var base = "${keys.size} ${if (keys.size == 1) "комбинация" else "комбинации"} · ${byPair.size} ${if (byPair.size == 1) "инструмент" else "инструмента"}"
    val perMonth = keys.mapNotNull { catalog.perMonthMine(it) }
    if (perMonth.isNotEmpty()) base += " · " + perMonthText(perMonth.sum()).replace(' ', ' ') + "/мес."
    val top = byPair.maxByOrNull { it.value } ?: return base
    return if (keys.size >= 4 && byPair.size > 1 && top.value * 2 > keys.size) "$base · ${top.value} на ${pairNoBreak(top.key)}" else base
}

/** Защо силна комбинация (поне Odds.GOOD) не е в препоръката: какво я спира (Catalog.blocker) или защо подборът я прескочи (Catalog.pick). */
private fun whyNot(key: String, entry: CatalogEntry, edge: Double, ranked: Boolean, pick: Catalog.Pick, catalog: Catalog): String? {
    if (edge < Odds.GOOD || key in pick.keys) return null
    if (!ranked) return "Еднакви сделки с друга комбинация — в сравнението се брои веднъж."
    if (catalog.forwardState(key) == Forward.State.WEAKER) return "Не е в препоръката: след теста печели ясно по-малко от очакваното."
    if (entry.provisional && !catalog.confirmed(key)) {
        val o = catalog.outside(key)
        return if ((o?.n ?: 0) >= Forward.CONFIRM) "Не е в препоръката: предварителна, която не се потвърди — ${catalog.outsideLine(key)}."
        else "Не е в препоръката: предварителна — влиза, когато извън теста (назад и след него) има поне ${Forward.CONFIRM} сделки и общо е на плюс (засега ${o?.n ?: 0})."
    }
    catalog.share(key)?.let { if (it < TradeHours.MIN_SHARE) return "Не е в препоръката: в часовете ти (${catalog.tradeHours.label}) идват само ${(it * 100).toInt()}% от сигналите ѝ." }
    val skip = pick.skipped[key] ?: return null
    return when (skip.kind) {
        Catalog.Skip.SIMILAR -> {
            val other = skip.other.orEmpty()
            val name = catalog.entry(other.substringBefore('|'))?.name ?: other.substringBefore('|')
            "Не е в препоръката: седмичният ѝ резултат в теста върви с „$name · ${pairNoBreak(other.substringAfter('|'))}“ (корелация ${Guide.num(skip.corr ?: 0.0, 2)}) — " +
                "двете са по-скоро един залог. В препоръката е тази, която носи повече на месец."
        }
        Catalog.Skip.SLOTS -> "Не е в препоръката: вече има ${Odds.PER_PAIR} ${if (entry.style == "swing") "суинг" else "дневни"} на " +
            "${pairNoBreak(key.substringAfter('|'))}, които носят повече на месец."
        else -> "Не е в препоръката: вече има ${Odds.MAX}, които носят повече на месец."
    }
}

/** Топ 15 и всички одобрени — само за сведение: в тях има предварителни и слаби, затова не се избират с едно докосване. */
private fun groupsInfo(catalog: Catalog, ranked: List<String>, top: List<String>): String {
    fun provisional(keys: List<String>) = keys.count { catalog.entry(it.substringBefore('|'))?.provisional == true }
    val weak = ranked.count { (catalog.chance(it)?.edge ?: 0.0) < 0.5 }
    val parts = ArrayList<String>()
    if (ranked.size > top.size) parts += "Топ ${top.size} — средно ${catalog.meanEdge(top)?.let(::chancePct) ?: "—"}" +
        provisional(top).takeIf { it > 0 }?.let { ", от тях $it предварителни" }.orEmpty()
    parts += "всички одобрени (${ranked.size}) — средно ${catalog.meanEdge(ranked)?.let(::chancePct) ?: "—"}" + weak.takeIf { it > 0 }?.let { ", $it под 50%" }.orEmpty()
    return "За сведение: " + parts.joinToString(" · ") + ". Не се избират наведнъж — отметни отделни карти отдолу, ако искаш."
}

/**
 * „Коя е по-вероятно да печели“: какво следиш (★ Препоръчаните или твоят избор), за сведение — Топ 15 и всички одобрени; отдолу — препоръката
 * по име, моите разходи и часове и проверките извън теста. Статистика от минали данни, не прогноза.
 */
@Composable
private fun ComparePanel(state: UiState, vm: MainViewModel, catalog: Catalog, style: String, ranked: List<String>, recommended: List<String>) {
    val selection = state.selection
    val top = ranked.take(15)
    val recSet = recommended.toSet()
    val best = recommended.firstOrNull()?.let { key -> catalog.chance(key)?.let { key to it } }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🏆 Коя е по-вероятно да печели", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Why("Как се смята вероятността", explain(catalog, top), best?.let { (key, c) -> example(catalog, key, c) } ?: "")
        }
        Hint("Всяка одобрена комбинация е сравнена с всички ${catalog.tested} тествани — с по-високите разходи и с поправка за късмета. Статистика от минали данни, не прогноза.")
        Spacer(Modifier.height(6.dp))
        StylePicker(style) { vm.setStyle(it) }
        val choose: @Composable () -> Unit = {
            Column {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Какво следиш:", fontSize = 13.sp, color = Muted, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                    if (selection.isNotEmpty()) TextButton(onClick = { vm.setSelection(emptySet()) }) { Text("Изчисти") }
                }
                if (recommended.isNotEmpty()) GroupRow("★ Препоръчаните", spread(recommended, catalog), catalog.meanEdge(recommended), selection == recSet) { vm.setSelection(recSet) }
                if (selection.isNotEmpty() && selection != recSet) GroupRow("Твоят избор", spread(selection, catalog), catalog.meanEdge(selection), true, null)
                if (selection.isEmpty()) Hint("Не следиш нищо — избери ★ Препоръчаните или отметни карти отдолу.", Warn)
                Hint(groupsInfo(catalog, ranked, top))
                if (best != null) Text("👉 Най-разумно: ★ Препоръчаните — всяка поне ${chancePct(Odds.GOOD)}, първо тези, които носят най-много на месец, " +
                    "до ${Odds.PER_PAIR} на инструмент в дневната и ${Odds.PER_PAIR} в суинг.", color = Info, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp))
                else Hint("За този стил няма комбинация с поне ${chancePct(Odds.GOOD)} и чист тест — по подразбиране се следят най-вероятните 5.", Warn)
                MineLine(state, catalog) { vm.openSettingsPage(SettingsPage.BROKER.name) }
                state.setCheck?.let { SetLine(it) }
                ForwardLine(state.forward, catalog, state.now, state.refreshing) { vm.checkForward() }
                BackLine(state.back, (listOf(Secrets.TIINGO, Secrets.TWELVE) + Secrets.PRICE_EXTRA).any { state.keys[it] == true })
            }
        }
        val list: @Composable () -> Unit = {
            Column {
                Text("★ Препоръката — първо тази, която носи най-много на месец:", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                recommended.forEachIndexed { i, key -> RecRow(i + 1, key, catalog) }
                val perMonth = recommended.mapNotNull { catalog.perMonthMine(it) }.sum()
                val monthly = recommended.mapNotNull { catalog.monthlyR(it) }.sum()
                if (perMonth > 0) Hint("Общо ${perMonthText(perMonth)} на месец${if (catalog.tradeHours.all) "" else " в часовете ти"} (някои съвпадат и стават един план) · " +
                    "очаквано ${monthR(monthly)} на месец, ако влизаш във всеки сигнал — след поправката за късмета, не е обещание.")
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
    val perMonth = catalog.perMonthMine(key)
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$n.", color = Muted, fontSize = 13.sp, modifier = Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // „USD/JPY · H1 · ≈ 24 сделки и +1,9R на месец“ — по това е подредена препоръката.
            Hint("${pairName(key.substringAfter('|'))} · ${entry.tf} · " +
                (perMonth?.let { "${perMonthText(it)} и ${monthR(c.r * it)} на месец" } ?: "${chancePct(c.after)} за плюс след ${Odds.TRADES} сделки"))
        }
        Spacer(Modifier.width(8.dp))
        Pill(chancePct(c.edge), chanceColor(c.edge))
    }
}

/** Моите разходи при брокера и часовете — какво влиза в шанса и в очаквания резултат; „Промени“ отваря настройката. */
@Composable
private fun MineLine(state: UiState, catalog: Catalog, open: () -> Unit) {
    val costs = state.settings.broker.filterValues { it.set }
    val higher = catalog.extraPips.keys.map(::pairName)
    val text = "⚙ Разходи: " + when {
        costs.isEmpty() -> "както в теста"
        higher.isEmpty() -> "твоите (в рамките на теста)"
        else -> "твоите — по-високи при ${higher.joinToString()}"
    } + " · часове: ${state.settings.hours.label}"
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 13.sp, lineHeight = 17.sp, color = if (higher.isNotEmpty()) Warn else Muted, modifier = Modifier.weight(1f))
        TextButton(onClick = open) { Text("Промени") }
    }
}

/** Следените заедно след теста: общо срещу очакваното; тревога, ако са ясно под него. */
@Composable
private fun SetLine(c: Forward.SetCheck) {
    val color = when { c.alarm -> Sell; c.actual >= c.expected -> Buy; else -> Muted }
    Text("📊 " + c.line + (if (c.alarm) " — ясно под очакваното" else ""), color = color, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))
    if (c.alarm) Hint("Заедно са с ${num(-(c.z ?: 0.0), 1)} стандартни грешки под очакваното по теста — случайно е около веднъж на 100. Може пазарът да се е сменил: " +
        "намали риска или следи по-малко, докато не се оправят.", Sell)
    else if (c.n < Forward.ALARM_MIN) Hint("Още са малко (тревога — от ${Forward.ALARM_MIN} сделки нагоре). Очакваното е по теста, със същите по-високи разходи.")
}

/** Редът за проверката „от теста насам“: докъде е стигнала, колко сделки има след теста, и бутонът „Провери сега“ (и за проверката назад). */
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

private val YEAR = DateTimeFormatter.ofPattern("MM.yyyy")

/** Редът за проверката назад: тегли ли още стара история, колко е сметнато и от кога е историята. */
@Composable
private fun BackLine(b: Backward.Status?, prices: Boolean) {
    if (b == null || b.pairs == 0) return
    fun month(t: Long) = MarketTime.sofia(t).toLocalDate().format(YEAR)
    val range = if (b.from > 0 && b.until > 0) " (${month(b.from)} – ${month(b.until)})" else ""
    val started = b.ready > 0 || b.from > 0
    val text = when {
        !prices && !started -> "⏪ Проверка назад, преди теста: нужен е ключ за цени (Tiingo, Twelve Data, OANDA или Polygon)."
        !started -> "⏪ Проверка назад, преди теста: тръгва с обновяването на цените — тегли се на части."
        b.complete -> "⏪ Назад, преди теста$range: готова — ${b.combos} ${if (b.combos == 1) "комбинация" else "комбинации"}" +
            (if (b.empty > 0) " · за ${b.empty} ${if (b.empty == 1) "инструмент" else "инструмента"} източникът няма стара история" else "") + "."
        b.ready < b.pairs -> "⏪ Назад, преди теста: тегля стара часова история — ${b.ready} от ${b.pairs} инструмента готови" +
            (if (b.from > 0) "; засега всички стигат поне до ${month(b.from)}" else "") + "."
        else -> "⏪ Назад, преди теста$range: смятам — ${b.done} от ${b.combos} комбинации."
    }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Info, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
        Why("Проверка назад", backWhy())
    }
    b.errors.firstOrNull()?.let { Hint("Грешка при проверката назад: $it", Warn) }
}

private fun forwardWhy(end: String) = listOf(
    "Тестът е по историята до $end. Всеки ден телефонът пуска одобрените стратегии (и избраните от теб) върху новите свещи след тази дата. " +
        "Тези сделки не са виждани при избора на правилата — чиста проверка, все едно си търгувал по сигналите.",
    "Всяка сделка след теста се добавя към шанса и тежи колкото една сделка от теста — затова в началото процентите се мърдат малко.",
    "Предварителните (правилата им са добавени, след като историята вече е разгледана) влизат в препоръката само когато извън теста — назад и след него — " +
        "имат поне ${Forward.CONFIRM} сделки и общо са на плюс; тогава шансът им е само по тези сделки.",
    "Ако комбинация след поне ${Forward.ALARM_MIN} сделки печели ясно по-малко от очакваното (под 1% шанс това да е случайно), тя излиза от препоръката. " +
        "Същото се гледа и за следените заедно — тогава идва известие.",
    "Когато препоръката се смени, идва известие. Ако следиш ★ Препоръчаните, сигналите идват по новия списък; ако си избрал сам — решаваш ти.",
    "„Провери сега“ пуска и следващата част от проверката назад. Сделките са по свещите в телефона: резултатът се гледа с по-високите разходи от теста " +
        "(двоен спред, приплъзване, суап). Нужни са цени — ключ за Tiingo, Twelve Data или OANDA.",
).joinToString("\n\n")

private fun backWhy() = listOf(
    "Тестът е по часовата история от края на 2023 г. Телефонът тегли и по-стара часова история (от около 2015 г., колкото дава източникът ти) и пуска " +
        "одобрените и избраните стратегии на 1 и 4 часа върху нея. Тези години не са виждани при избора на правилата — чиста проверка, и то на други пазари: " +
        "златото дълго в спад и в диапазон, йената преди големия ѝ ход.",
    "Сделките назад се добавят към шанса като тези след теста — всяка тежи колкото една от теста. Стратегия, която е печелила само в последните години, губи шанс.",
    "Тегли се на части (по 2 заявки на 15 минути, с „Провери сега“ — повече), за да не пречи на текущите цени и лимитите на източника. Колко назад стига, " +
        "зависи от източника и плана ти (за безплатните планове — неясно), затова се показва реалното начало. Когато един източник спре да дава по-стари свещи, " +
        "се минава на следващия с ключ, по реда в Настройки → Цени и графики.",
    "Без 15-минутни свещи: в часовата свещ стопът се проверява преди целта, затова часовите стратегии излизат малко по-слаби (средно с ~0,02R на сделка при проверка " +
        "върху периода на теста), а тези на 4 часа — практически същите. Дневните не са тук: тестът им вече е с история от 2008 г.",
).joinToString("\n\n")

/** Обяснението зад „?“ — с числата от каталога, без твърдения, които данните не показват. */
private fun explain(catalog: Catalog, top: List<String>): String {
    val parts = mutableListOf(
        "Всяка одобрена комбинация (стратегия + инструмент) е сравнена с всички ${catalog.tested} тествани. Резултатът се мери след по-високите разходи " +
            "от теста (двоен спред, приплъзване, суап) и спрямо разсейването на сделките ѝ — така честно се сравняват стратегии с малки и с големи печалби на сделка.",
        "Поправка за късмета: при над хиляда теста някои излизат добре случайно. Затова резултатът на всяка се „свива“ към средното за всички — " +
            "толкова повече, колкото по-малко сделки има. Кръстосаните двойки (EUR/JPY и др.) се свиват към своето средно (${catalog.crossPrior.tested} тествани): " +
            "разходите им са по-високи, а цените им са сметнати от основните — затова и минават проверката три пъти (със средната, най-широката и най-тясната възможна свещ).",
        "„% да е печеливша“ — колко вероятно е истинският ѝ резултат да е над нулата. „% за плюс след ${Odds.TRADES} сделки“ — колко вероятно е сборът " +
            "от следващите ${Odds.TRADES} сделки да е на плюс. Второто е по-близо до 50%: и печелившата стратегия има губещи серии.",
        "„Одобрена“ значи, че е минала честния тест: печели повече от случайни входове със същия дял покупки (z ≥ 1,65), печели и в първия, и в последния " +
            "(отделен) период и остава на плюс при двоен спред, приплъзване и суап. Одобрена не значи сигурна — процентът показва колко.",
        "„Предварителна“ — правилата ѝ са добавени или преработени, след като историята вече е разгледана. Тестът ѝ не е напълно чист — затова влиза в препоръката " +
            "само когато извън теста (назад и след него) има поне ${Forward.CONFIRM} сделки и общо е на плюс, и тогава шансът ѝ е само по тях.",
        "Сделките извън теста — назад (по-стара история) и след края му — се добавят към шанса. Ако комбинация след теста печели ясно по-малко от очакваното, излиза от препоръката.",
        "Препоръката е подредена по очаквания резултат на месец: очакваният R на сделка (след поправката) по колко сделки дава на месец" +
            (if (catalog.tradeHours.all) "" else " в часовете ти") + ". Влизат само тези с поне ${chancePct(Odds.GOOD)}, до ${Odds.PER_PAIR} на инструмент " +
            "в дневната и ${Odds.PER_PAIR} в суинг търговията и до ${Odds.MAX} общо. Като портфейл: не влиза комбинация, чийто седмичен резултат в теста върви с вече " +
            "избрана (корелация поне ${Guide.num(Odds.CORR, 1)}) — двете са по-скоро един залог в двоен размер, а не два различни.",
        "Разходите при твоя брокер (Настройки → Моят брокер и часове): ако спредът и комисионата ти са над двойния спред от теста, разликата се маха от всяка сделка — " +
            "шансът пада. По-ниските не го вдигат: тестът остава по-строгият.",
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
        (catalog.perMonthMine(key)?.let { " Дава ${perMonthText(it)} на месец — очаквано ${monthR(c.r * it)} на месец." } ?: "")
}

/**
 * Картата: 3 реда — име, инструмент · графика · стил, шанс и колко носи на месец (или защо не е одобрена); етикетите само ако има нещо важно.
 * Останалото (числата от теста, проверките извън него, разходите, часовете, правилата) — под „Подробно“.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StrategyCard(r: Row3, chance: Odds.Chance?, whyNot: String?, recommended: Boolean, selected: Boolean, approved: Boolean, catalog: Catalog,
                         paper: Pair<Long, Paper.Stats>? = null, togglePaper: () -> Unit = {}, toggle: () -> Unit) {
    var open by rememberSaveable(r.key) { mutableStateOf(false) }
    val e = r.eval
    // Проверките извън теста — за одобрените, за избраните и за тези на хартия (тях телефонът проверява).
    val checked = approved || selected || paper != null
    val fwd = catalog.forwardOf(r.key)?.takeIf { checked && it.n > 0 }
    val back = catalog.backOf(r.key)?.takeIf { checked && it.n > 0 }
    val fwdState = if (checked) catalog.forwardState(r.key) else Forward.State.NONE
    val perMonth = catalog.perMonthMine(r.key)
    val outside = if (checked) catalog.outside(r.key) else null
    Panel(Modifier.animateContentSize().clickable { open = !open }, border = if (selected) MaterialTheme.colorScheme.primary else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.entry.name, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Text("${pairName(e.pair)} · ${r.entry.tf} · ${if (r.entry.style == "swing") "суинг" else "дневна"}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            Checkbox(checked = selected, onCheckedChange = { toggle() })
        }
        if (chance != null) Text("🎯 ${chancePct(chance.edge)} да е печеливша" + (perMonth?.let { " · ${perMonthText(it)} и ${monthR(chance.r * it)} на месец" } ?: ""),
            color = chanceColor(chance.edge), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
        else Text("Не е одобрена: ${e.label.ifEmpty { e.status }}", color = statusColor(e.status), fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
        val pills = buildList {
            if (recommended) add("★ препоръчана" to Buy)
            if (fwdState == Forward.State.WEAKER) add("⚠ по-слаба след теста" to Sell)
            if (r.entry.provisional) add(when {
                approved && catalog.confirmed(r.key) -> "✓ предварителна, потвърдена" to Buy
                approved && (outside?.n ?: 0) >= Forward.CONFIRM -> "предварителна, не се потвърди" to Warn
                approved -> "предварителна · ${outside?.n ?: 0}/${Forward.CONFIRM}" to Warn
                else -> "предварителна" to Warn
            })
        }
        if (pills.isNotEmpty()) FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            pills.forEach { (t, c) -> Pill(t, c) }
        }
        whyNot?.let { Hint(it, if (r.entry.provisional || fwdState == Forward.State.WEAKER) Warn else Muted) }
        // Версия 11: „на хартия“ — само за неследените истински (следените вече дават сигнали за пари).
        if (!selected) Row(verticalAlignment = Alignment.CenterVertically) {
            PaperChip(paper != null, togglePaper)
            if (paper != null) Text(paperLine(paper.first, paper.second), fontSize = 12.sp, lineHeight = 16.sp, color = Muted, modifier = Modifier.padding(start = 8.dp).weight(1f))
        }
        Text(if (open) "Скрий ▴" else "Подробно ▾", color = Info, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        if (open) {
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(e.label.ifEmpty { e.status }, statusColor(e.status))
            }
            chance?.let { c ->
                Line("Шанс за плюс след ${Odds.TRADES} сделки", chancePct(c.after), chanceColor(c.after))
                Line("Очаквано на сделка", "${signed(c.r)}R", if (c.r > 0) Buy else Sell)
                Hint("След поправката за късмета — по-малко от теста, защото част от резултата там е случайност. По теста: ${signed(c.testR)}R." +
                    (if (c.outside > 0) " С ${c.outside} ${if (c.outside == 1) "сделка" else "сделки"} извън теста${if (c.fresh) " (за предварителна — само по тях)" else ""}." else "") +
                    (if (c.cost > 0.0005) " Разходите при брокера ти махат ${num(c.cost, 3)}R на сделка." else ""))
            }
            FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Stat("Сделки", "${e.trades}")
                Stat("Средно", "${signed(e.avgR)}R", if ((e.avgR ?: 0.0) > 0) Buy else Sell)
                Stat("Над случ.", e.bench?.let { "${it.pct}%" } ?: "—", if ((e.bench?.z ?: 0.0) >= 1.65) Buy else Warn)
                Stat("Със стрес", "${signed(e.stressR)}R", if ((e.stressR ?: -1.0) > 0) Buy else Sell)
            }
            catalog.perMonth(r.key)?.let { pm ->
                val share = catalog.share(r.key)
                Line("Сигнали на месец", perMonthText(pm) + (share?.let { " · в часовете ти ${(it * 100).toInt()}%" } ?: ""))
                catalog.inHours(r.key)?.let { (n, avg) ->
                    if (n >= 30 && (avg ?: 0.0) <= 0 && (e.stressR ?: 0.0) > 0)
                        Hint("В часовете ти (${catalog.tradeHours.label}) в теста е на минус: $n сделки, средно ${signed(avg)}R при стрес. Може да е случайно (малко сделки), но внимавай.", Warn)
                }
            }
            if (fwd != null) {
                Line("След теста", "${fwd.n} · ${signed(fwd.avgStress)}R", forwardColor(fwdState))
                Hint("Сделки със сигнал след края на теста, по свещите в телефона — R при по-високите разходи от теста. Общо ${signed(fwd.totalR, 1)}R, печеливши ${fwd.wins} от ${fwd.n}.")
                if (fwdState == Forward.State.WEAKER) Hint("След теста печели ясно по-малко от очакваното (под 1% шанс това да е случайно) — не влиза в препоръката.", Warn)
            }
            if (back != null) {
                Line("Назад, преди теста", "${back.n} · ${signed(back.avgStress)}R", if ((back.avgStress ?: 0.0) > 0) Buy else Warn)
                Hint("${Backward.span(back)}, по по-стара часова история — R при по-високите разходи от теста. По години: " +
                    back.years.joinToString(" · ") { y -> "${y.getOrNull(0)?.toInt() ?: "?"}: ${signed((y.getOrNull(2) ?: 0.0) / maxOf(1.0, y.getOrNull(1) ?: 1.0))}R" })
            }
            if (r.entry.provisional && chance != null) Hint("Предварителна: правилата ѝ са добавени или преработени, след като историята вече е разгледана — " +
                "тестът ѝ не е напълно чист. " + when {
                    catalog.confirmed(r.key) -> "Потвърди се: ${catalog.outsideLine(r.key)} — шансът ѝ е само по тях."
                    (outside?.n ?: 0) >= Forward.CONFIRM -> "Не се потвърди: ${catalog.outsideLine(r.key)} — не влиза в препоръката."
                    else -> "Затова влиза в препоръката само когато извън теста (назад и след него) има поне ${Forward.CONFIRM} сделки и общо е на плюс (засега ${outside?.n ?: 0})."
                }, Warn)
            Line("Печеливши", e.winRate?.let { num(it, 1) + "%" } ?: "—")
            Line("Profit factor", num(e.profitFactor))
            Line("t-статистика", num(e.tStat))
            Line("z срещу случайни входове", num(e.bench?.z) + " (${e.bench?.runs ?: 0} симулации)")
            e.long?.let { Line("Покупки", "${it.trades} · ${signed(it.avgR)}R") }
            e.short?.let { Line("Продажби", "${it.trades} · ${signed(it.avgR)}R") }
            if (e.years.isNotEmpty()) Hint("По години в теста: " + e.years.joinToString(" · ") { y -> "${y.getOrNull(0)?.toInt() ?: "?"}: ${signed(y.getOrNull(2))}R" })
            if (e.reason.isNotBlank()) Hint(e.reason, if (approved) Muted else Warn)
            Crosses.recipe(e.pair)?.let { recipe ->
                fun mode(name: String, m: bg.tradepulse24.engine.ModeEval?) = m?.let { "$name ${signed(it.avgR)}R — ${if (it.allowed) "минава" else "не минава"}" }
                val modes = listOfNotNull(mode("с най-широката", e.modes?.get("wide")), mode("с най-тясната", e.modes?.get("narrow")))
                Hint("Кръстосана двойка: цените ѝ са сметнати от $recipe — върхът и дъното на свещите са приблизителни, затова нивата може да са " +
                    "с няколко пипса различни от графиката при брокера." + (if (modes.isNotEmpty()) " Проверката и с другите възможни свещи: ${modes.joinToString("; ")}." else ""))
            }
            e.be1?.let { d ->
                Hint("Ако местиш стопа на входа, когато цената стигне +1R: ${signed(d)}R на сделка в теста (при стрес) — " + when {
                    d < -Management.BE_SAME -> "по-лошо; стратегията печели, като държи стопа на място."
                    d > Management.BE_SAME -> "малко по-добре, но не е част от проверената стратегия (сравнение по същата история)."
                    else -> "практически същото."
                })
            }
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
