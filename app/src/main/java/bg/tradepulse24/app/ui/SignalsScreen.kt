package bg.tradepulse24.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.Catalog
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.Order
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.Speech
import kotlin.math.abs

fun LazyGridScope.fullLine(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
fun SignalsScreen(state: UiState, vm: MainViewModel, openSettings: () -> Unit, openAsk: () -> Unit) {
    val signals = state.run?.signals.orEmpty()
    val current = signals.filter { it.current }.sortedWith(compareBy({ if (it.status == "open") 0 else 1 }, { -it.signalTime }))
    val recent = signals.filter { !it.current && (it.exitTime ?: it.signalTime) >= state.now - 3 * 86400 }.sortedByDescending { it.exitTime ?: it.signalTime }.take(24)
    LazyVerticalGrid(GridCells.Adaptive(360.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        fullLine("status") { StatusPanel(state, vm, openSettings) }
        fullLine("h-active") { SectionTitle("Активни сигнали · ${current.size}") }
        if (current.isEmpty()) fullLine("none") {
            Panel { Hint(if (state.selection.isEmpty()) "Не следиш нито една стратегия. Избери от „Стратегии“." else "Няма чакащи поръчки или отворени сделки по избраните ${state.selection.size} стратегии. Сигналите се проверяват на 15 минути.") }
        }
        items(current, key = { it.id }) { SignalCard(it, state, vm, vm.catalog, openAsk) }
        if (recent.isNotEmpty()) {
            fullLine("h-recent") { SectionTitle("Последни 3 дни") }
            items(recent, key = { "r-" + it.id }) { ClosedCard(it, state) }
        }
        if (state.cycle.log.isNotEmpty()) {
            fullLine("h-log") { SectionTitle("Последни съобщения") }
            fullLine("log") {
                Panel {
                    state.cycle.log.take(15).forEachIndexed { i, a ->
                        if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Row(verticalAlignment = Alignment.Top) {
                            Text(MarketTime.label(a.time, state.now), color = Muted, fontSize = 12.sp, modifier = Modifier.width(64.dp))
                            Column(Modifier.weight(1f).clickable { vm.speak(a.speech) }) {
                                Text(a.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(a.body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 3)
                            }
                        }
                    }
                }
            }
        }
        fullLine("foot") { Hint("Сигналите са от механични стратегии с исторически тест. Не са гаранция и не са инвестиционен съвет. Винаги проверявай цената при брокера си.", Muted) }
    }
}

@Composable
private fun StatusPanel(state: UiState, vm: MainViewModel, openSettings: () -> Unit) {
    val market = state.run?.market?.label ?: if (MarketTime.marketOpenAt(state.now)) "Пазарът е отворен" else "Пазарът е затворен"
    val open = MarketTime.marketOpenAt(state.now)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(market, fontWeight = FontWeight.SemiBold, color = if (open) Buy else Warn)
                val updated = state.prices.updated
                Hint(if (updated > 0) "Цени: ${MarketTime.label(updated, state.now)} · ${state.prices.source}" else "Цените още не са обновявани")
                if (state.cycle.lastRun > 0) Hint("Последна проверка: ${MarketTime.label(state.cycle.lastRun, state.now)} · следва автоматично на ~15 мин")
            }
            if (state.refreshing) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            else Button(onClick = { vm.refresh() }) { Text("Обнови") }
        }
        val missing = state.keys[bg.tradepulse24.app.Secrets.TIINGO] != true && state.keys[bg.tradepulse24.app.Secrets.TWELVE] != true
        if (missing) {
            Spacer(Modifier.height(8.dp))
            Text("Няма ключ за цени. Сигналите се смятат по вградената история (до ${MarketTime.label(state.coverage.values.filterNotNull().maxOrNull() ?: 0, state.now)}).", color = Warn, fontSize = 13.sp)
            TextButton(onClick = openSettings) { Text("Добави безплатен ключ (Tiingo) →") }
        }
        if (state.keys[bg.tradepulse24.app.Secrets.GROQ] != true && state.keys[bg.tradepulse24.app.Secrets.GEMINI] != true) {
            Hint("Без AI ключ: календарът и сигналите работят, но заглавията не се превеждат и Пулс не отговаря.", Warn)
        }
        val stale = state.prices.quotes.filterKeys { k -> state.selection.any { it.endsWith("|$k") } }.filterValues { open && state.now - it.time > 45 * 60 }
        if (stale.isNotEmpty()) Hint("Стари цени: " + stale.entries.joinToString { "${Instruments.get(it.key)?.name} (${(state.now - it.value.time) / 60} мин)" }, Warn)
        for (e in state.cycle.errors.take(3)) Hint("⚠ $e", Warn)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignalCard(s: Signal, state: UiState, vm: MainViewModel, catalog: Catalog, openAsk: () -> Unit) {
    var expanded by rememberSaveable(s.id) { mutableStateOf(false) }
    val dir = s.direction
    val eval = remember(s.strategy, s.pair) { catalog.eval(s.strategy, s.pair) }
    Panel(Modifier.animateContentSize().clickable { expanded = !expanded }, border = dirColor(dir)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.pairName.ifEmpty { s.pair }, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Pill(dirText(dir), dirColor(dir))
            Spacer(Modifier.weight(1f))
            Pill(if (s.status == "open") "Отворена" else "Чакаща поръчка", if (s.status == "open") Info else Muted)
        }
        Text("${s.strategyName} · ${s.tfLabel} · ${if (s.style == "swing") "суинг" else "дневна"}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        if (s.status == "open") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Stat("Вход", px(s.fillPrice, s.pair)); Stat("Стоп", px(s.stop, s.pair), Sell); Stat("Цел 1", px(s.tp1, s.pair), Buy); Stat("Цел 2", px(s.tp2, s.pair), Buy)
            }
            val quote = state.prices.quotes[s.pair]
            val risk = if (s.fillPrice != null && s.stop0 != null) abs(s.fillPrice!! - s.stop0!!) else null
            if (quote != null && risk != null && risk > 0 && s.fillPrice != null) {
                val r = (quote.price - s.fillPrice!!) * dir / risk
                Hint("Сега: ${px(quote.price, s.pair)} (${MarketTime.label(quote.time, state.now)}) · ${signed(r)}R", if (r >= 0) Buy else Sell)
            }
            s.fillTime?.let { Hint("Вход: ${MarketTime.label(it, state.now)}") }
        } else {
            for (o in s.orders) OrderRow(o, s.pair)
            val quote = state.prices.quotes[s.pair]
            if (quote != null) Hint("Сега: ${px(quote.price, s.pair)} (${MarketTime.label(quote.time, state.now)})")
        }
        Hint("Сигнал: ${MarketTime.label(s.signalTime, state.now)}" + (s.validUntil?.let { " · валиден до ${MarketTime.label(it, state.now)}" } ?: ""))
        if (eval != null) {
            Spacer(Modifier.height(4.dp))
            Hint("Тест: ${eval.trades} сделки · средно ${signed(eval.avgR)}R · ${eval.bench?.pct ?: "—"}% над случайни входове · със стрес ${signed(eval.stressR)}R",
                if (eval.allowed) Buy else Warn)
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            if (s.why.isNotBlank()) Text(s.why, fontSize = 14.sp)
            if (s.short.isNotBlank()) Hint(s.short)
            if (s.exitRules.isNotEmpty()) {
                Text("Изход:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                for (r in s.exitRules) Hint("• $r", MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.readSignal(s) }) { Text("🔊 Прочети") }
                OutlinedButton(onClick = { vm.askAbout(s); openAsk() }) { Text("Пулс: обясни") }
            }
        } else Hint("Докосни за подробности", Muted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderRow(o: Order, pair: String) {
    val type = when (o.type) { "limit" -> "Лимит"; "market" -> "По пазара"; else -> "Стоп поръчка" }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Text("$type · ${if (o.dir > 0) "покупка" else "продажба"}", color = dirColor(o.dir), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Stat("Вход", px(o.entry, pair)); Stat("Стоп", px(o.stop, pair), Sell); Stat("Цел 1", px(o.tp1, pair), Buy); Stat("Цел 2", px(o.tp2, pair), Buy)
        }
    }
}

@Composable
private fun ClosedCard(s: Signal, state: UiState) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.pairName, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            if (s.direction != 0) Pill(dirText(s.direction), dirColor(s.direction))
            Spacer(Modifier.weight(1f))
            when (s.status) {
                "closed" -> Text("${signed(s.r)}R", color = if ((s.r ?: 0.0) >= 0) Buy else Sell, fontWeight = FontWeight.Bold)
                else -> Pill("Отменена", Muted)
            }
        }
        Hint("${s.strategyName} · ${s.tfLabel} · ${Speech.reason(s.reason)} · ${MarketTime.label(s.exitTime ?: s.signalTime, state.now)}")
    }
}
