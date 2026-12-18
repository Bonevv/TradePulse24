package bg.tradepulse24.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.app.Secrets
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.MyRules
import bg.tradepulse24.engine.Prop
import bg.tradepulse24.engine.PropStatus
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.Speech
import bg.tradepulse24.engine.Guide as TradeGuide

fun LazyGridScope.fullLine(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

fun toneColor(tone: Int): Color = when { tone > 0 -> Buy; tone < 0 -> Sell; else -> Warn }

/** Частите на „Сигнали“: „Сега“ — плановете по сигналите; „Моите“ — поръчките и сделките ми; „История“ — затворените и съобщенията. */
const val SEG_NOW = "now"
const val SEG_MINE = "mine"
const val SEG_HISTORY = "history"

/**
 * „Сигнали“ (версия 7): горе — закрепена лентата с трите части, под нея списъкът. „Сега“: обновлението, състоянието, какво чака теб
 * по моите сделки, „🏆 Кой е най-добър сега“ и картите с план — първо тези, в които може сега, после „Изчакай“ и (скрити) „Пропусни“.
 * „Моите“: състоянието (цените), поръчките и сделките. „История“: затворените, съобщенията и последните сигнали.
 */
@Composable
fun SignalsScreen(state: UiState, vm: MainViewModel, openSettings: () -> Unit, openAsk: () -> Unit, openAccounts: () -> Unit = {}, openStrategies: () -> Unit = openSettings) {
    var seg by rememberSaveable { mutableStateOf(SEG_NOW) }
    // Известие за моя сделка (или „Към „Моите““) отваря „Моите“.
    LaunchedEffect(state.segment) { state.segment?.let { seg = it; vm.segmentShown() } }
    val signals = state.run?.signals.orEmpty()
    val main = state.accounts.main
    val rules = state.settings.rules
    val mainStatus = remember(main, state.trades, state.prices, state.now / 60, rules) { main?.let { Prop.status(it, state.trades, state.prices.quotes, state.now, rules) } }
    val many = state.accounts.active.size > 1
    val setups = remember(state.run, state.prices, state.now / 60, state.calendar, mainStatus, state.trades, state.settings, state.cycle.moves) {
        TradeGuide.setups(signals, state.run?.holds.orEmpty(), state.now, state.settings, state.prices.quotes, state.calendar.events, mainStatus, many, state.trades, vm.catalog, state.cycle.moves)
    }
    // Указанията за моите сделки и поръчки, които чакат теб — в „Сега“ (за да не се изпуснат) и точката на „Моите“.
    val todo = remember(state.trades, state.run, state.prices, state.now / 60, state.calendar, state.cycle.moves) {
        (state.trades.open.mapNotNull { t ->
            val st = TradeGuide.forTrade(t, signals.firstOrNull { it.id == t.signalId }, state.prices.quotes[t.pair], state.calendar.events, state.cycle.moves, state.now)
            if (st.ack != null || st.tone < 1) t.pairName to st else null
        } + state.trades.orders.mapNotNull { o ->
            val st = TradeGuide.forOrder(o, signals.firstOrNull { it.id == o.signalId }, state.prices.quotes[o.pair], state.calendar.events, state.cycle.moves, state.now)
            if (st.tone < 1) "${o.pairName} (поръчка)" to st else null
        }).distinctBy { it.first + "|" + it.second.text }
    }
    var adding by rememberSaveable { mutableStateOf("") }
    var showSkip by rememberSaveable { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    // Друга част — списъкът от началото (след завъртане на екрана мястото се пази).
    var shown by rememberSaveable { mutableStateOf(seg) }
    LaunchedEffect(seg) { if (seg != shown) { shown = seg; grid.scrollToItem(0) } }
    // „🧮 Колко лота?“ / „＋ Добави сделка“ — до бутоните, за да се вижда и формата (преди тях е само състоянието).
    LaunchedEffect(adding) { if (adding.isNotEmpty()) grid.animateScrollToItem(1) }
    Column(Modifier.fillMaxSize()) {
        val now = setups.count { it.group == TradeGuide.Group.NOW }
        SegmentBar(listOf(Seg(SEG_NOW, "Сега", now), Seg(SEG_MINE, "Моите", state.trades.open.size + state.trades.orders.size, dot = todo.isNotEmpty()),
            Seg(SEG_HISTORY, "История")), seg, Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)) { seg = it }
        LazyVerticalGrid(GridCells.Adaptive(360.dp), state = grid, modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (seg) {
                SEG_MINE -> {
                    fullLine("status") { StatusPanel(state, vm, openSettings) }
                    minePart(state, vm, adding) { adding = it }
                }
                SEG_HISTORY -> historyPart(state, vm)
                else -> {
                    fullLine("status") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (state.update != null) UpdateBanner(state, vm, openSettings)
                            StatusPanel(state, vm, openSettings)
                        }
                    }
                    // Докато не е избрано как търгуваш — „Първи стъпки“ (от тях зависи лотът в картите).
                    if (!state.settings.rulesChosen) fullLine("first") { FirstSteps(state, vm, openAccounts) }
                    nowPart(state, vm, mainStatus, setups, todo, showSkip, { showSkip = !showSkip }, { seg = SEG_MINE }, openAsk, openStrategies)
                }
            }
        }
    }
}

private fun LazyGridScope.nowPart(state: UiState, vm: MainViewModel, main: PropStatus?, setups: List<TradeGuide.Setup>, todo: List<Pair<String, TradeGuide.Step>>,
                                  showSkip: Boolean, toggleSkip: () -> Unit, openMine: () -> Unit, openAsk: () -> Unit, openStrategies: () -> Unit) {
    val nowList = setups.filter { it.group == TradeGuide.Group.NOW }
    val waitList = setups.filter { it.group == TradeGuide.Group.WAIT }
    val skipList = setups.filter { it.group == TradeGuide.Group.SKIP }
    main?.personalStop?.let { ps ->
        fullLine("day-stop") {
            Panel(border = Sell) {
                Text("⛔ " + ps.short, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Sell)
                Hint(ps.text + " Пазиш сметката — сигналите по-долу са само за преглед.", MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (todo.isNotEmpty()) fullLine("todo") { MineNow(todo, openMine) }
    if (main == null && state.settings.rulesChosen && setups.isNotEmpty()) fullLine("nolot") {
        Hint("Лотът не се казва: добави сметка в „Сметки“ — лична, prop или на хартия.", Info)
    }
    if (nowList.size >= 2) fullLine("best") { BestNow(nowList) }
    if (nowList.isNotEmpty()) {
        fullLine("h-now") { SectionTitle("✅ Може сега · ${nowList.size}") }
        items(nowList, key = { "su-" + it.id }) { SetupCard(it, state, vm, main, openAsk) }
    } else if (setups.isNotEmpty()) fullLine("h-now") {
        Panel { Hint("Сега няма сигнал, в който да влезеш. По-долу е какво чака и защо — щом може, идва известие.", MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (waitList.isNotEmpty()) {
        fullLine("h-wait") { SectionTitle("⏳ Изчакай · ${waitList.size}") }
        items(waitList, key = { "su-" + it.id }) { SetupCard(it, state, vm, main, openAsk) }
    }
    if (skipList.isNotEmpty()) {
        fullLine("h-skip") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("⛔ Пропусни · ${skipList.size}", Modifier.weight(1f))
                TextButton(onClick = toggleSkip) { Text(if (showSkip) "Скрий" else "Покажи защо") }
            }
        }
        if (showSkip) items(skipList, key = { "su-" + it.id }) { SetupCard(it, state, vm, main, openAsk) }
    }
    if (setups.isEmpty()) fullLine("none") {
        Panel {
            Text(if (state.selection.isEmpty()) "Не следиш нито една стратегия" else "Няма сигнали сега", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Hint(if (state.selection.isEmpty()) "Избери кои да следиш — най-лесно „★ Препоръчаните“."
                else "Проверявам по избраните ${state.selection.size} стратегии на 15 минути. Нов сигнал идва с известие и е тук — с точно какво да направиш.",
                MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // Версия 11: сигналите на хартия — отделно, само за наблюдение (без лот и „Влязох“).
    val paper = state.paperRun?.signals.orEmpty().filter { it.current }.sortedByDescending { it.fillTime ?: it.signalTime }
    if (paper.isNotEmpty()) {
        fullLine("h-paper") { SectionTitle("📝 На хартия · ${paper.size}") }
        items(paper, key = { "p-" + it.id }) { PaperSignalCard(it, state.now) }
    }
    fullLine("strategies") {
        TextButton(onClick = openStrategies) { Text("📊 Следиш ${state.selection.size} " + (if (state.selection.size == 1) "стратегия" else "стратегии") + " · избери кои →", fontSize = 13.sp) }
    }
    fullLine("foot") { Hint("Сигналите са от механични стратегии с исторически тест. Не са гаранция и не са инвестиционен съвет. Винаги проверявай цената при брокера си.", Muted) }
}

private fun LazyGridScope.minePart(state: UiState, vm: MainViewModel, adding: String, setAdding: (String) -> Unit) {
    val open = state.trades.open
    val orders = state.trades.orders
    // „🧮 Колко лота?“ и „＋ Добави сделка“ — винаги горе: лот по риска за всяка сделка и сделка, отворена сам.
    fullLine("h-mine") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { setAdding(if (adding == "calc") "" else "calc") }) { Text(if (adding == "calc") "Скрий" else "🧮 Колко лота?") }
            OutlinedButton(onClick = { setAdding(if (adding == "add") "" else "add") }) { Text(if (adding == "add") "Скрий" else "＋ Добави сделка") }
        }
    }
    if (adding.isNotEmpty()) fullLine("form-$adding") { ManualTradeForm(state, vm, calc = adding == "calc") { setAdding("") } }
    if (orders.isNotEmpty()) {
        fullLine("h-orders") { SectionTitle("📋 Поръчки при брокера · ${orders.size}") }
        items(orders, key = { "o-" + it.id }) { OrderCard(it, state, vm) }
    }
    if (open.isNotEmpty()) {
        fullLine("h-open") { SectionTitle("💼 Отворени сделки · ${open.size}") }
        items(open, key = { "m-" + it.id }) { MyTradeCard(it, state, vm) }
    }
    if (open.isEmpty() && orders.isEmpty() && adding.isEmpty()) fullLine("no-mine") {
        Panel {
            Text("Нямаш отворени сделки и поръчки", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Hint("По сигнал — „✅ Влязох“ или „✅ Сложих поръчката“ в картата му в „Сега“: следя я и ти казвам кога да местиш стопа и какво да направиш преди новина. " +
                "Сделка, отворена сам — „＋ Добави сделка“. Колко лота за даден стоп — „🧮 Колко лота?“.", MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun LazyGridScope.historyPart(state: UiState, vm: MainViewModel) {
    val recent = state.run?.signals.orEmpty().filter { !it.current && (it.exitTime ?: it.signalTime) >= state.now - 3 * 86400 }
        .sortedByDescending { it.exitTime ?: it.signalTime }.take(24)
    if (state.trades.closed.isNotEmpty()) {
        fullLine("h-hist") { SectionTitle("💼 Моите сделки · история") }
        fullLine("hist") { MyTradesHistory(state, vm) }
    }
    if (state.cycle.log.isNotEmpty()) {
        fullLine("h-log") { SectionTitle("🔔 Съобщения") }
        fullLine("log") { LogPanel(state, vm) }
    }
    if (recent.isNotEmpty()) {
        fullLine("h-recent") { SectionTitle("📡 Сигнали · последни 3 дни") }
        items(recent, key = { "r-" + it.id }) { ClosedCard(it, state, vm) }
    }
    if (state.trades.closed.isEmpty() && state.cycle.log.isEmpty() && recent.isEmpty()) fullLine("no-hist") {
        Panel { Hint("Още няма история: тук идват затворените ти сделки, съобщенията и сигналите от последните 3 дни.", MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Последните съобщения; „💼 Моите сделки“ — само тези за моите сделки и поръчки. Докосване — прочита съобщението. */
@Composable
private fun LogPanel(state: UiState, vm: MainViewModel) {
    var onlyMine by rememberSaveable { mutableStateOf(false) }
    val log = if (onlyMine) state.cycle.log.filter { it.mine } else state.cycle.log
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(!onlyMine, { onlyMine = false }, label = { Text("Всички", fontSize = 12.sp) })
            FilterChip(onlyMine, { onlyMine = true }, label = { Text("💼 Моите сделки", fontSize = 12.sp) })
        }
        Hint("💼 — засяга твоя сделка или поръчка (какво да направиш при брокера). 📡 — само сигнал на стратегията, нямаш сделка по него. Докосни — прочитам го.")
        Spacer(Modifier.height(6.dp))
        if (log.isEmpty()) Hint("Още няма съобщения за твоите сделки.", Muted)
        log.take(20).forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row(verticalAlignment = Alignment.Top) {
                Text(MarketTime.label(a.time, state.now), color = Muted, fontSize = 12.sp, modifier = Modifier.width(64.dp))
                Column(Modifier.weight(1f).clickable { vm.speak(a.speech.ifBlank { a.title + ". " + a.body }) }) {
                    Text(a.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(a.body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 5)
                }
            }
        }
    }
}

@Composable
private fun UpdateBanner(state: UiState, vm: MainViewModel, openSettings: () -> Unit) {
    val info = state.update ?: return
    Panel(border = Info) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Нова версия: ${info.name}", fontWeight = FontWeight.SemiBold, color = Info)
                Hint("Имаш ${state.versionName}. Обновяването пази ключовете и настройките.")
            }
            val progress = state.downloading
            if (progress != null) Text("${(progress * 100).toInt()}%", color = Info, fontWeight = FontWeight.Bold)
            else Button(onClick = { vm.installUpdate() }) { Text("Обнови") }
        }
        TextButton(onClick = openSettings) { Text("Какво е новото →", fontSize = 13.sp) }
    }
}

/** Състоянието в един ред: пазарът, кога са цените и проверката, „Обнови“. Под него — само ако нещо липсва или е старо. */
@Composable
private fun StatusPanel(state: UiState, vm: MainViewModel, openSettings: () -> Unit) {
    val open = MarketTime.marketOpenAt(state.now)
    val market = state.run?.market?.label ?: if (open) "Пазарът е отворен" else "Пазарът е затворен"
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(if (open) Buy else Warn, CircleShape))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(market, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = if (open) MaterialTheme.colorScheme.onSurface else Warn)
                val updated = state.prices.updated
                Hint((if (updated > 0) "Цени ${MarketTime.label(updated, state.now)} · ${state.prices.source}" else "Цените още не са обновявани") +
                    (if (state.cycle.lastRun > 0) " · проверка ${MarketTime.label(state.cycle.lastRun, state.now)}, сама след всяка свещ" else ""))
            }
            if (state.refreshing) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            else FilledTonalButton(onClick = { vm.refresh() }) { Text("⟳ Обнови") }
        }
        val missing = state.keys[Secrets.TIINGO] != true && state.keys[Secrets.TWELVE] != true
        if (missing) {
            Spacer(Modifier.height(8.dp))
            Text("Няма ключ за цени. Сигналите се смятат по вградената история (до ${MarketTime.label(state.coverage.values.filterNotNull().maxOrNull() ?: 0, state.now)}).", color = Warn, fontSize = 13.sp)
            TextButton(onClick = openSettings) { Text("Добави безплатен ключ (Tiingo) →") }
        }
        if (!state.hasAi()) Hint("Без AI ключ: сигналите и календарът работят, но заглавията не се превеждат и Пулс не отговаря.", Warn)
        else if (!state.hasFreeAi()) Hint("Без ключ за Groq или Gemini заглавията не се превеждат (платеният AI се ползва само за въпроси, обяснения и обзор).", Muted)
        if (!state.settings.voiceOn) Hint("🔇 Гласът е изключен (Настройки → Глас). Известията остават.", Muted)
        BatteryHint()
        val stale = state.prices.quotes.filterKeys { k -> state.selection.any { it.endsWith("|$k") } }.filterValues { open && state.now - it.time > 45 * 60 }
        if (stale.isNotEmpty()) Hint("Стари цени: " + stale.entries.joinToString { "${Instruments.get(it.key)?.name} (${(state.now - it.value.time) / 60} мин)" }, Warn)
        for (e in state.cycle.errors.take(3)) Hint("⚠ $e", Warn)
    }
}

/** „Първи стъпки“ — докато не е избрано как търгуваш: сметка (от нея е лотът) и „Начинаещ“ или „Опитен“. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FirstSteps(state: UiState, vm: MainViewModel, openAccounts: () -> Unit) {
    val accounts = state.accounts.active
    Panel(border = Info) {
        Text("👋 Първи стъпки", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Hint("Две неща — и при всеки сигнал ще виждаш какво точно да направиш, с колко лота и кога да спреш.")
        Text("1. Сметка" + if (accounts.isNotEmpty()) " ✓" else "", fontWeight = FontWeight.SemiBold, color = if (accounts.isNotEmpty()) Buy else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 10.dp))
        if (accounts.isEmpty()) {
            Hint("От нея се смята лотът. Без истински пари? Започни „На хартия“.")
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((kind, label) in listOf("personal" to "Лична", "prop" to "Prop фирма", "paper" to "📝 На хартия"))
                    OutlinedButton(onClick = { vm.startAdd(kind); openAccounts() }) { Text(label) }
            }
        } else Hint(accounts.joinToString { it.name })
        Text("2. Как търгуваш?", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.choosePreset(MyRules.BEGINNER) }) { Text("Начинаещ") }
            Button(onClick = { vm.choosePreset(MyRules.EXPERIENCED) }) { Text("Опитен") }
        }
        Hint("Начинаещ: риск 0,5% на сделка, спираш след 2 губещи или при −1,5% за деня. Опитен: риск 1%, след 3 губещи или при −3%. Важи за всички сметки; промени по всяко време в „Сметки“ → „Моите правила“.")
    }
}

/** Приключил сигнал на стратегията (последните 3 дни): резултатът на модела; докосване — графиката. */
@Composable
private fun ClosedCard(s: Signal, state: UiState, vm: MainViewModel) {
    Panel(Modifier.clickable { vm.openChart(s) }) {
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
        Hint("${s.strategyName} · ${s.tfLabel} · ${if (s.style == "swing") "🌙 суинг" else "☀ дневна"} · ${Speech.reason(s.reason)} · ${MarketTime.label(s.exitTime ?: s.signalTime, state.now)} · 📈 докосни за графика")
    }
}
