package bg.tradepulse24.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.CatalogEntry
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.PairEval

private data class Row3(val key: String, val entry: CatalogEntry, val eval: PairEval)

private fun statusColor(status: String) = when (status) { "suitable" -> Buy; "watch" -> Info; "random", "unstable", "few" -> Warn; else -> Sell }

@Composable
fun StrategiesScreen(state: UiState, vm: MainViewModel) {
    val catalog = vm.catalog
    var onlyApproved by rememberSaveable { mutableStateOf(true) }
    var onlyMine by rememberSaveable { mutableStateOf(false) }
    var pair by rememberSaveable { mutableStateOf("") }
    var style by rememberSaveable { mutableStateOf("") }
    val ranked = remember(catalog) { catalog.ranked() }
    val rows = remember(catalog) {
        val order = ranked.withIndex().associate { it.value to it.index }
        catalog.entries.flatMap { e -> e.pairs.map { p -> Row3("${e.id}|${p.pair}", e, p) } }
            .sortedWith(compareBy({ order[it.key] ?: Int.MAX_VALUE }, { -(it.eval.bench?.z ?: -9.0) }))
    }
    val approved = remember(catalog) { catalog.approved.toSet() }
    val shown = rows.filter { r ->
        (!onlyApproved || r.key in approved) && (!onlyMine || r.key in state.selection) && (pair.isEmpty() || r.eval.pair == pair) && (style.isEmpty() || r.entry.style == style)
    }.take(400)
    LazyVerticalGrid(GridCells.Adaptive(360.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fullLine("intro") {
            Panel {
                Text("Следиш ${state.selection.size} комбинации", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Hint("Одобрени са само комбинации, които в историческия тест печелят по-добре от случайни входове със същия дял покупки (z ≥ 1,65), печелят и в първия, и в последния (отделен) период и остават на плюс при двоен спред, приплъзване и суап. Тестът е върху минали данни — не е гаранция.")
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.setSelection(catalog.defaults().toSet()) }) { Text("Топ 15") }
                    OutlinedButton(onClick = { vm.setSelection(ranked.toSet()) }) { Text("Всички одобрени (${ranked.size})") }
                    OutlinedButton(onClick = { vm.setSelection(ranked.filter { k -> catalog.entry(k.substringBefore('|'))?.style == "day" }.toSet()) }) { Text("Само дневни") }
                    OutlinedButton(onClick = { vm.setSelection(emptySet()) }) { Text("Нищо") }
                }
            }
        }
        fullLine("filters") {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(onlyApproved, { onlyApproved = !onlyApproved }, label = { Text("Само одобрени") })
                    FilterChip(onlyMine, { onlyMine = !onlyMine }, label = { Text("Само следените") })
                    FilterChip(style == "day", { style = if (style == "day") "" else "day" }, label = { Text("Дневни") })
                    FilterChip(style == "swing", { style = if (style == "swing") "" else "swing" }, label = { Text("Суинг") })
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(pair.isEmpty(), { pair = "" }, label = { Text("Всички") })
                    for (i in Instruments.ALL) FilterChip(pair == i.key, { pair = if (pair == i.key) "" else i.key }, label = { Text(i.name) })
                }
                Hint("Показани: ${shown.size}")
            }
        }
        items(shown, key = { it.key }) { r -> StrategyCard(r, r.key in state.selection, r.key in approved) { vm.toggle(r.key) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StrategyCard(r: Row3, selected: Boolean, approved: Boolean, toggle: () -> Unit) {
    var open by rememberSaveable(r.key) { mutableStateOf(false) }
    val e = r.eval
    Panel(Modifier.animateContentSize().clickable { open = !open }, border = if (selected) MaterialTheme.colorScheme.primary else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.entry.name, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Text("${Instruments.get(e.pair)?.name ?: e.pair} · ${r.entry.tf} · ${if (r.entry.style == "swing") "суинг" else "дневна"}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            Checkbox(checked = selected, onCheckedChange = { toggle() })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(e.label.ifEmpty { e.status }, statusColor(e.status))
            Spacer(Modifier.width(6.dp))
            if (r.entry.provisional) Pill("предварителна", Warn)
        }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Stat("Сделки", "${e.trades}")
            Stat("Средно", "${signed(e.avgR)}R", if ((e.avgR ?: 0.0) > 0) Buy else Sell)
            Stat("Над случ.", e.bench?.let { "${it.pct}%" } ?: "—", if ((e.bench?.z ?: 0.0) >= 1.65) Buy else Warn)
            Stat("Със стрес", "${signed(e.stressR)}R", if ((e.stressR ?: -1.0) > 0) Buy else Sell)
        }
        if (open) {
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
