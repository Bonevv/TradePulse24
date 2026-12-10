package bg.tradepulse24.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.app.Secrets
import bg.tradepulse24.engine.Catalog
import bg.tradepulse24.engine.Chance
import bg.tradepulse24.engine.Entry
import bg.tradepulse24.engine.Impact
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.MyRules
import bg.tradepulse24.engine.Order
import bg.tradepulse24.engine.Payoff
import bg.tradepulse24.engine.Prop
import bg.tradepulse24.engine.PropStatus
import bg.tradepulse24.engine.Risk
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.SignalNews
import bg.tradepulse24.engine.Speech
import kotlin.math.abs

fun LazyGridScope.fullLine(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

fun toneColor(tone: Int): Color = when { tone > 0 -> Buy; tone < 0 -> Sell; else -> Warn }

@Composable
fun SignalsScreen(state: UiState, vm: MainViewModel, openSettings: () -> Unit, openAsk: () -> Unit, openAccounts: () -> Unit = {}) {
    val signals = state.run?.signals.orEmpty()
    val current = signals.filter { it.current }
    // Всички сигнали за един инструмент — в една карта. Първо тези с отворена сделка, после по-новите.
    val groups = current.groupBy { it.pair }.entries
        .sortedWith(compareBy({ g -> if (g.value.any { it.status == "open" }) 0 else 1 }, { g -> -g.value.maxOf { it.signalTime } }))
    var only by rememberSaveable { mutableStateOf<String?>(null) }
    // Отворената форма под „Моите сделки“: "" — няма, "calc" — „🧮 Колко лота?“, "add" — „＋ Добави сделка“.
    var adding by rememberSaveable { mutableStateOf("") }
    val shown = groups.filter { only == null || it.key == only }
    val recent = signals.filter { !it.current && (it.exitTime ?: it.signalTime) >= state.now - 3 * 86400 && (only == null || it.pair == only) }
        .sortedByDescending { it.exitTime ?: it.signalTime }.take(24)
    // Основната сметка: нейният лот е в изречението при всеки сигнал.
    val main = state.accounts.main
    val rules = state.settings.rules
    val mainStatus = remember(main, state.trades, state.prices, state.now / 60, rules) { main?.let { Prop.status(it, state.trades, state.prices.quotes, state.now, rules) } }
    val many = state.accounts.active.size > 1
    // Отвориш ли „🧮 Колко лота?“ или „＋ Добави сделка“, „Моите сделки“ идва горе — формата под тях да се вижда, а не да остане под края на екрана.
    // Редът преди тях: „status“ и (докато не е избрано как търгуваш) „first“.
    val grid = rememberLazyGridState()
    val mineAt = if (state.settings.rulesChosen) 1 else 2
    LaunchedEffect(adding) { if (adding.isNotEmpty()) grid.animateScrollToItem(mineAt) }
    LazyVerticalGrid(GridCells.Adaptive(360.dp), state = grid, contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        fullLine("status") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.update != null) UpdateBanner(state, vm, openSettings)
                StatusPanel(state, vm, openSettings)
            }
        }
        if (!state.settings.rulesChosen) fullLine("first") { FirstSteps(state, vm, openAccounts) }
        val mine = state.trades.open
        // „🧮 Колко лота?“ и „＋ Добави сделка“ — винаги тук, и без отворени сделки: лот по риска за всяка сделка и сделка, отворена сам.
        fullLine("h-mine") {
            Column {
                SectionTitle(if (mine.isEmpty()) "Моите сделки" else "Моите сделки · ${mine.size} отворени")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { adding = if (adding == "calc") "" else "calc" }) { Text(if (adding == "calc") "Скрий" else "🧮 Колко лота?") }
                    OutlinedButton(onClick = { adding = if (adding == "add") "" else "add" }) { Text(if (adding == "add") "Скрий" else "＋ Добави сделка") }
                }
            }
        }
        if (adding.isNotEmpty()) fullLine("form-$adding") { ManualTradeForm(state, vm, calc = adding == "calc") { adding = "" } }
        else if (mine.isEmpty()) fullLine("no-mine") {
            Hint("Колко лота за даден стоп — „🧮 Колко лота?“. По сигнал — „Влязох“ при него. Сделка, отворена сам — „＋ Добави сделка“: следя я в сметката, със стоп и цели.")
        }
        items(mine, key = { "m-" + it.id }) { MyTradeCard(it, state, vm) }
        fullLine("h-active") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Активни сигнали · ${current.size} по ${groups.size} инструмента", Modifier.weight(1f))
                FilterChip(state.settings.showDetails, { vm.showDetails(!state.settings.showDetails) }, label = { Text("Подробно") })
            }
        }
        if (main == null && state.settings.rulesChosen && current.isNotEmpty()) fullLine("nolot") {
            Hint("Лотът не се показва: добави сметка в „Сметки“ — лична, prop или на хартия.", Info)
        }
        if (groups.size > 1) fullLine("filter") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(only == null, { only = null }, label = { Text("Всички") })
                for ((pair, list) in groups) FilterChip(only == pair, { only = if (only == pair) null else pair }, label = { Text("${Instruments.get(pair)?.name ?: pair} · ${list.size}") })
            }
        }
        if (current.isEmpty()) fullLine("none") {
            Panel { Hint(if (state.selection.isEmpty()) "Не следиш нито една стратегия. Избери от „Стратегии“." else "Няма чакащи поръчки или отворени сделки по избраните ${state.selection.size} стратегии. Сигналите се проверяват на 15 минути.") }
        }
        items(shown, key = { "g-" + it.key }) { (pair, list) -> PairGroup(pair, list, state, vm, vm.catalog, mainStatus, many, openAsk) }
        if (recent.isNotEmpty()) {
            fullLine("h-recent") { SectionTitle("Последни 3 дни") }
            items(recent, key = { "r-" + it.id }) { ClosedCard(it, state, vm) }
        }
        if (state.trades.closed.isNotEmpty()) {
            fullLine("h-hist") { SectionTitle("Моите сделки · история") }
            fullLine("hist") { MyTradesHistory(state, vm) }
        }
        if (state.cycle.log.isNotEmpty()) {
            fullLine("h-log") { SectionTitle("Последни съобщения") }
            fullLine("log") {
                // „💼 Моите“ — само за сделките ми от „Влязох“ и сметките; „📡“ — сигнали, по които нямам сделка.
                var onlyMine by rememberSaveable { mutableStateOf(false) }
                val log = if (onlyMine) state.cycle.log.filter { it.mine } else state.cycle.log
                Panel {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(!onlyMine, { onlyMine = false }, label = { Text("Всички", fontSize = 12.sp) })
                        FilterChip(onlyMine, { onlyMine = true }, label = { Text("💼 Моите сделки", fontSize = 12.sp) })
                    }
                    Hint("💼 — засяга твоя сделка (какво да направиш при брокера). 📡 — само сигнал на стратегията, нямаш сделка по него.")
                    Spacer(Modifier.height(6.dp))
                    if (log.isEmpty()) Hint("Още няма съобщения за твоите сделки.", Muted)
                    log.take(15).forEachIndexed { i, a ->
                        if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Row(verticalAlignment = Alignment.Top) {
                            Text(MarketTime.label(a.time, state.now), color = Muted, fontSize = 12.sp, modifier = Modifier.width(64.dp))
                            Column(Modifier.weight(1f).clickable { vm.speak(a.speech.ifBlank { a.title + ". " + a.body }) }) {
                                Text(a.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(a.body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 4)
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
        val missing = state.keys[Secrets.TIINGO] != true && state.keys[Secrets.TWELVE] != true
        if (missing) {
            Spacer(Modifier.height(8.dp))
            Text("Няма ключ за цени. Сигналите се смятат по вградената история (до ${MarketTime.label(state.coverage.values.filterNotNull().maxOrNull() ?: 0, state.now)}).", color = Warn, fontSize = 13.sp)
            TextButton(onClick = openSettings) { Text("Добави безплатен ключ (Tiingo) →") }
        }
        if (!state.hasAi()) {
            Hint("Без AI ключ: календарът и сигналите работят, но заглавията не се превеждат и Пулс не отговаря.", Warn)
        } else if (!state.hasFreeAi()) Hint("Без ключ за Groq или Gemini заглавията не се превеждат (платеният AI се ползва само за въпроси, обяснения и обзор).", Muted)
        if (!state.settings.voiceOn) Hint("🔇 Гласът е изключен (Настройки → Глас). Известията остават.", Muted)
        val stale = state.prices.quotes.filterKeys { k -> state.selection.any { it.endsWith("|$k") } }.filterValues { open && state.now - it.time > 45 * 60 }
        if (stale.isNotEmpty()) Hint("Стари цени: " + stale.entries.joinToString { "${Instruments.get(it.key)?.name} (${(state.now - it.value.time) / 60} мин)" }, Warn)
        for (e in state.cycle.errors.take(3)) Hint("⚠ $e", Warn)
    }
}

/** Една карта за инструмент: колко сигнала, в коя посока, предупреждение при противоречие и редовете под нея. */
@Composable
private fun PairGroup(pair: String, list: List<Signal>, state: UiState, vm: MainViewModel, catalog: Catalog, main: PropStatus?, many: Boolean, openAsk: () -> Unit) {
    val sorted = list.sortedWith(compareBy({ if (it.status == "open") 0 else 1 }, { -it.signalTime }))
    val buys = list.count { it.direction > 0 }
    val sells = list.count { it.direction < 0 }
    val conflict = buys > 0 && sells > 0
    val quote = state.prices.quotes[pair]
    val tint = when { conflict -> Warn; buys > 0 -> Buy; sells > 0 -> Sell; else -> Warn }
    Panel(Modifier.animateContentSize(), border = tint) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Instruments.get(pair)?.name ?: pair, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            if (buys > 0) Pill("▲ $buys купува", Buy)
            if (buys > 0 && sells > 0) Spacer(Modifier.width(4.dp))
            if (sells > 0) Pill("▼ $sells продава", Sell)
            Spacer(Modifier.weight(1f))
            if (quote != null) Column(horizontalAlignment = Alignment.End) {
                Text(px(quote.price, pair), fontWeight = FontWeight.SemiBold)
                Text(MarketTime.label(quote.time, state.now), color = Muted, fontSize = 11.sp)
            }
        }
        if (conflict) Hint("⚠ Сигнали в различни посоки. Не влизай и в двете — избери по-силната стратегия (виж „Тест“) или изчакай.", Warn)
        else if (list.size > 1 && list.all { it.direction != 0 && it.direction == list[0].direction })
            Hint("${list.size} стратегии са в една посока — по-силен сигнал, но рискувай колкото за една сделка.", Muted)
        sorted.forEachIndexed { i, s ->
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SignalRow(s, state, vm, catalog, main, many, openAsk)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignalRow(s: Signal, state: UiState, vm: MainViewModel, catalog: Catalog, main: PropStatus?, many: Boolean, openAsk: () -> Unit) {
    var expanded by rememberSaveable(s.id) { mutableStateOf(false) }
    val details = state.settings.showDetails
    val dir = s.direction
    val quote = state.prices.quotes[s.pair]
    val news = state.calendar.events
    val advice = remember(s, quote, state.now / 60, news, state.settings.newsGuardMinutes) { Entry.advice(s, quote?.price, state.now, news, state.settings.newsGuardMinutes) }
    // Едно изречение: какво да направиш сега и с колко лота (основната сметка) — същото като в известието и гласа.
    val verdict = remember(s, quote, state.now / 60, news, main, state.trades, state.settings) { SignalNews.verdict(s, state.now, state.settings, state.prices.quotes, news, main, many, state.trades) }
    val warnings = remember(s, state.now / 60, news) { Impact.warnings(s, news, state.now) }
    val eval = remember(s.strategy, s.pair) { catalog.eval(s.strategy, s.pair) }
    Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(dirText(dir), dirColor(dir))
            Spacer(Modifier.width(6.dp))
            Text("${s.strategyName} · ${s.tfLabel}", fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 2,
                overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
            Text("📈", fontSize = 18.sp, modifier = Modifier.clickable { vm.openChart(s) }.padding(horizontal = 8.dp))
            Pill(if (s.status == "open") "Отворена" else "Чакаща", if (s.status == "open") Info else Muted)
        }
        EnteredMark(s, state)
        // Колко може да спечели: при стопа и при целта (с лота от основната сметка), колко често печели стратегията и средно на сделка.
        val payoff = remember(verdict, eval) {
            verdict?.plan?.takeIf { verdict.tone >= 0 }?.let { p -> Payoff.line(s.pair, p.dir, p.entry, p.stop, p.tp1, p.tp2, Payoff.half(s), p.sizing, eval, catalog.chance(s.key)) }
        }
        if (verdict != null) Text(verdict.text.trim(), color = toneColor(verdict.tone), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 4.dp))
        else if (quote == null && state.trades.open.none { it.signalId == s.id }) {
            Hint("Няма текуща цена — не мога да кажа дали още може да се влезе.", Warn)
            // Лотът все пак се смята — по входа и стопа на сигнала.
            val byLevels = remember(s, main, state.trades, state.now / 60, news, state.settings) { SignalNews.byLevels(s, state.now, state.settings, state.prices.quotes, news, main, state.trades) }
            byLevels?.let { Hint(it, MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (payoff != null) Text("🎯 " + payoff.text, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp),
            color = if (payoff.tone < 0) Warn else MaterialTheme.colorScheme.onSurfaceVariant)
        // Важни новини за валутите на инструмента: предстоящи до 4 ч. и излезли до 1 ч. — как засягат точно този сигнал.
        // Когато изречението вече е „изчакай новината“: накратко — не се повтаря; подробно — новината е в обяснението по-долу.
        val waitNews = verdict?.news == true
        if (!waitNews || (expanded && !details)) for (w in warnings.take(if (expanded) 3 else 1)) Text("⚠ " + w.text, fontSize = 13.sp,
            color = if (w.upcoming) Warn else MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
        if (details) {
            val brief = if (s.status == "open") "Вход ${px(s.fillPrice, s.pair)} · стоп ${px(s.stop, s.pair)} · цел ${px(s.tp1, s.pair)}"
                else s.orders.joinToString("\n") { o -> "${orderName(o)} ${px(o.entry, s.pair)} · стоп ${px(o.stop, s.pair)} · цел ${px(o.tp1, s.pair)}" }
            Text(brief, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
        Hint((if (s.style == "swing") "суинг" else "дневна") + " · сигнал ${MarketTime.label(s.signalTime, state.now)}" +
            (s.fillTime?.let { " · вход ${MarketTime.label(it, state.now)}" } ?: "") + (s.validUntil?.takeIf { s.status != "open" }?.let { " · валиден до ${MarketTime.label(it, state.now)}" } ?: "") +
            if (expanded) "" else if (details) " · докосни за лот, цели и „Влязох“" else " · докосни за „Влязох“ и защо")
        if (expanded) {
            Spacer(Modifier.height(6.dp))
            // Накратко: как е сметнат лотът в изречението (в „Подробно“ е в „Колко да взема“).
            if (!details) verdict?.takeIf { it.lots != null }?.plan?.sizing?.let { z -> main?.let { st ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Лотът по риска: ${Risk.explain(z, st.base)}", fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Why("Как се смята лотът", Risk.WHY, Risk.WHY_EXAMPLE)
                }
            } }
            // Отворена сделка на стратегията: целта преди стопа по разстоянието сега (мени се с цената).
            quote?.let { Chance.reach(s, it.price) }?.let { r -> ChanceLine(r, s.pair) }
            // Предстояща важна новина: колко обикновено мести инструмента срещу стопа на сигнала.
            warnings.firstOrNull { it.upcoming }?.event?.let { e ->
                val stop = if (s.status == "open") quote?.price?.let { p -> s.stop?.let { (p - it) * dir } }
                    else verdict?.plan?.let { p -> p.stop?.let { abs(p.entry - it) } }
                Chance.find(state.cycle.moves, s.pair, e.currency)?.takeIf { it.count >= Chance.MIN_NEWS }?.let { m ->
                    Chance.moveLine(m, stop?.takeIf { it > 0 }, "стопа")?.let { Hint(it, MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            if (!details) {
                if (s.why.isNotBlank()) Text(s.why, fontSize = 14.sp)
            } else if (s.status == "open") {
                advice?.let { Text(it.detail, fontSize = 13.sp, color = toneColor(it.tone)) }
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Stat("Вход", px(s.fillPrice, s.pair)); Stat("Стоп", px(s.stop, s.pair), Sell); Stat("Цел 1", px(s.tp1, s.pair), Buy); Stat("Цел 2", px(s.tp2, s.pair), Buy)
                }
                val risk = if (s.fillPrice != null && s.stop0 != null) abs(s.fillPrice!! - s.stop0!!) else null
                if (quote != null && risk != null && risk > 0 && s.fillPrice != null) {
                    val r = (quote.price - s.fillPrice!!) * dir / risk
                    Hint("Сега: ${px(quote.price, s.pair)} (${MarketTime.label(quote.time, state.now)}) · моделът е на ${signed(r)}R", if (r >= 0) Buy else Sell)
                }
                if (advice != null && advice.tone >= 0) {
                    val entry = advice.level ?: s.fillPrice
                    val stop = s.stop
                    if (entry != null && stop != null) Plan(s.pair, dir, entry, stop, listOf("Цел 1 (стратегия)" to s.tp1, "Цел 2 (стратегия)" to s.tp2), state, main,
                        if (advice.kind == Entry.Kind.ENTER) "при вход сега на ~${px(entry, s.pair)}" else "при вход на ${px(entry, s.pair)}")
                } else if (advice != null) Hint("Лот и цели не се смятат — входът е изпуснат.", Muted)
            } else {
                if (advice?.kind == Entry.Kind.NEWS) Text(advice.detail, fontSize = 13.sp, color = toneColor(advice.tone), modifier = Modifier.padding(bottom = 6.dp))
                for (o in s.orders) {
                    val a = Entry.forOrder(s, o, quote?.price, state.now)
                    OrderBlock(o, s, a, state, main)
                }
                if (s.orders.count { it.entry != null } > 1) Hint("Две поръчки: която се задейства първа, другата се отменя (OCO).", Muted)
            }
            if (details && eval != null) {
                Spacer(Modifier.height(6.dp))
                Hint("Тест: ${eval.trades} сделки · средно ${signed(eval.avgR)}R · ${eval.bench?.pct ?: "—"}% над случайни входове · със стрес ${signed(eval.stressR)}R",
                    if (eval.allowed) Buy else Warn)
            }
            if (details) {
                if (s.why.isNotBlank()) Text(s.why, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                if (s.short.isNotBlank()) Hint(s.short)
                if (s.exitRules.isNotEmpty()) {
                    Text("Изход:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    for (r in s.exitRules) Hint("• $r", MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Лот за всяка сметка — когато са няколко (за една е в „Колко да взема“).
                if (state.accounts.active.size > 1) {
                    val d = remember(s, quote?.price) { bg.tradepulse24.engine.MyTrades.draft(s, null, quote?.price) }
                    if (d != null) AccountLots(s.pair, d.dir, d.entry, d.stop, state)
                    if (s.status != "open" && s.orders.map { it.dir }.distinct().size > 1) Hint("Лотът е за първата поръчка; за другата — в „Влязох“.", Muted)
                }
            }
            if (payoff != null) Hint(payoff.detail, MaterialTheme.colorScheme.onSurfaceVariant)
            var entering by rememberSaveable(s.id + "in") { mutableStateOf(false) }
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { entering = !entering }, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Buy, contentColor = Color(0xFF0B1220))) { Text("✅ Влязох") }
                OutlinedButton(onClick = { vm.openChart(s) }) { Text("📈 Графика") }
                OutlinedButton(onClick = { vm.readSignal(s) }) { Text("🔊 Прочети") }
                OutlinedButton(onClick = { vm.askAbout(s); openAsk() }) { Text("Пулс: обясни") }
            }
            Hint("„Влязох“ записва сделката ти по този сигнал: следя печалбата и я затварям в дневника при стопа или целта — по стратегията или по твоите нива. При брокера стопа и целта слагаш ти.", Muted)
            if (entering) EnterTradeForm(s, state, vm) { entering = false }
        }
    }
}

private fun orderName(o: Order): String = when (o.type) {
    "market" -> if (o.dir > 0) "Buy" else "Sell"
    "limit" -> if (o.dir > 0) "Buy Limit" else "Sell Limit"
    else -> if (o.dir > 0) "Buy Stop" else "Sell Stop"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderBlock(o: Order, s: Signal, advice: Entry.Advice?, state: UiState, main: PropStatus?) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text("${orderName(o)} · ${if (o.dir > 0) "покупка" else "продажба"}", color = dirColor(o.dir), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (advice != null) Text(advice.detail, fontSize = 13.sp, color = toneColor(advice.tone))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Stat("Вход", px(o.entry, s.pair)); Stat("Стоп", px(o.stop, s.pair), Sell); Stat("Цел 1", px(o.tp1, s.pair), Buy); Stat("Цел 2", px(o.tp2, s.pair), Buy)
        }
        val entry = if (advice != null && advice.kind != Entry.Kind.PLACE) advice.level else o.entry
        if (entry != null && o.stop != null && (advice == null || advice.tone >= 0))
            Plan(s.pair, o.dir, entry, o.stop!!, listOf("Цел 1 (стратегия)" to o.tp1, "Цел 2 (стратегия)" to o.tp2), state, main, "при вход на ${px(entry, s.pair)}")
    }
}

/** „Колко да взема“: лотът за основната сметка (от пазача, по „Моите правила“ и лимитите) и целите с пипсове и пари. */
@Composable
private fun Plan(pair: String, dir: Int, entry: Double, stop: Double, own: List<Pair<String, Double?>>, state: UiState, main: PropStatus?, where: String) {
    val g = remember(main, pair, dir, entry, stop, state.now / 60) {
        main?.let { Prop.guard(it, pair, dir, entry, stop, state.now, state.calendar.events, state.prices.quotes, state.settings.newsGuardMinutes, book = state.trades) }
    }
    val stops = g?.issues?.filter { it.level == "stop" }.orEmpty()
    val z = g?.sizing?.takeIf { !it.tooSmall && (stops.isEmpty() || g?.newsOnly == true) }
    val inst = Instruments.get(pair)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).padding(10.dp)) {
        Text("Колко да взема · $where", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        if (main == null) Hint("Добави сметка в „Сметки“ (лична, prop или на хартия) — тогава тук е лотът.")
        // Паузата за новина е в изречението и обяснението горе — тук само „След новината: …“.
        if (main != null && g != null) LotBlock(g, main, dir, showNews = false)
        Text("Примерни цели (TP)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        for (t in Risk.targets(entry, stop, dir, own)) {
            val pips = if (inst != null) (t.price - entry) * dir / inst.pip else null
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                val mine = t.label.contains("стратегия")
                Text(if (mine) t.label.substringBefore(" (") else "пример", fontSize = 12.sp, color = if (mine) Info else Muted, modifier = Modifier.weight(1.1f), maxLines = 1)
                Text(px(t.price, pair), fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text("${Speech.r(t.r)}R", fontSize = 12.sp, color = Muted, modifier = Modifier.weight(0.6f))
                Text(pips?.let { "+${num(it, 1)} п." } ?: "", fontSize = 12.sp, color = Muted, modifier = Modifier.weight(0.9f))
                Text(if (z != null && inst != null) "+${money(z.money(entry, t.price, dir, inst))} ${z.currency}" else "", fontSize = 12.sp, color = Buy, modifier = Modifier.weight(1.1f))
            }
        }
        Hint("1R = разстоянието до стопа. „Цел 1“ и „Цел 2“ са на стратегията (от теста); другите са примерни 1R–3R. Спредът и комисионата не са включени.")
    }
}

fun money(v: Double): String {
    val whole = Math.round(v)
    return if (abs(v) >= 100) String.format(java.util.Locale.US, "%,d", whole).replace(',', '\u00A0') else num(v)
}

/** „Първи стъпки“ — докато не е избрано как търгуваш: сметка (от нея е лотът) и „Начинаещ“ или „Опитен“. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FirstSteps(state: UiState, vm: MainViewModel, openAccounts: () -> Unit) {
    val accounts = state.accounts.active
    Panel(border = Info) {
        Text("👋 Първи стъпки", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Hint("Две неща — и при всеки сигнал ще виждаш едно изречение: какво да направиш, с колко лота и кога да спреш.")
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
        Hint("${s.strategyName} · ${s.tfLabel} · ${Speech.reason(s.reason)} · ${MarketTime.label(s.exitTime ?: s.signalTime, state.now)} · 📈 докосни за графика")
    }
}
