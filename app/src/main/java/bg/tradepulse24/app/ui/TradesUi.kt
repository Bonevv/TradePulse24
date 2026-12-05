package bg.tradepulse24.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.MyTrade
import bg.tradepulse24.engine.MyTrades
import bg.tradepulse24.engine.Risk
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.Speech
import kotlin.math.abs

/** Число от полето: приема и запетая, и точка. */
private fun parse(text: String): Double? = text.trim().replace(" ", "").replace(',', '.').toDoubleOrNull()

/** Цена за полето, без групиране на хилядите. */
private fun field(v: Double?, pair: String): String = v?.let { Speech.price(it, pair).replace(" ", "") } ?: ""

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) =
    OutlinedTextField(value, { onChange(it.filter { c -> c.isDigit() || c == '.' || c == ',' }) }, modifier, singleLine = true,
        label = { Text(label, fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))

/**
 * Формуляр направо в картата (не в отделен прозорец): клавиатурата не закрива сигнала, а формулярът се вижда до цените му.
 */
@Composable
private fun InlineForm(title: String, content: @Composable () -> Unit, confirm: @Composable () -> Unit, dismiss: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)
        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).padding(10.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        content()
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { confirm(); dismiss() }
    }
}

/**
 * „Влязох“: записва сделката с връзка към сигнала. Входът, стопът и целите са предложени от сигнала, лотът — по сметката и риска.
 * При две противоположни чакащи поръчки първо се избира посоката.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnterTradeForm(s: Signal, state: UiState, vm: MainViewModel, onDismiss: () -> Unit) {
    val quote = state.prices.quotes[s.pair]?.price
    val dirs = if (s.status == "open") listOf(s.direction) else s.orders.map { it.dir }.distinct().ifEmpty { listOf(s.direction) }.filter { it != 0 }
    var dir by rememberSaveable(s.id) { mutableStateOf(dirs.singleOrNull() ?: 0) }
    val draft = if (dir != 0) MyTrades.draft(s, dir, if (s.status == "open") null else quote) else null
    var entry by rememberSaveable(s.id, dir) { mutableStateOf(field(draft?.entry, s.pair)) }
    var stop by rememberSaveable(s.id, dir) { mutableStateOf(field(draft?.stop, s.pair)) }
    var tp1 by rememberSaveable(s.id, dir) { mutableStateOf(field(draft?.tp1, s.pair)) }
    var tp2 by rememberSaveable(s.id, dir) { mutableStateOf(field(draft?.tp2, s.pair)) }
    val st = state.settings
    val suggested = run {
        val e = parse(entry); val sl = parse(stop)
        if (e != null && sl != null && st.balance > 0) Risk.size(s.pair, e, sl, st.balance, st.riskPct, st.accountCurrency) { state.prices.quotes[it]?.price }?.lots else null
    }
    var lots by rememberSaveable(s.id, dir) { mutableStateOf(suggested?.let { num(it) } ?: "") }
    var note by rememberSaveable(s.id) { mutableStateOf("") }
    val e = parse(entry); val l = parse(lots)
    val stopValue = parse(stop)
    val wrongStop = e != null && stopValue != null && dir != 0 && (e - stopValue) * dir <= 0
    InlineForm("✅ Влязох · ${s.pairName.ifEmpty { Instruments.get(s.pair)?.name ?: s.pair }}",
        content = {
            Column {
                Hint("По сигнал: ${s.strategyName} · ${s.tfLabel} · ${MarketTime.label(s.signalTime, state.now)}")
                if (dirs.size > 1) {
                    Hint("Две поръчки — в коя посока влезе?")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (d in dirs) FilterChip(dir == d, { dir = d }, label = { Text(if (d > 0) "Купих" else "Продадох") })
                    }
                } else if (dir != 0) Text(if (dir > 0) "Покупка" else "Продажба", color = dirColor(dir), fontWeight = FontWeight.SemiBold)
                if (dir != 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        NumberField("Цена на входа", entry, Modifier.weight(1f)) { entry = it }
                        NumberField("Лотове", lots, Modifier.weight(1f)) { lots = it }
                    }
                    if (suggested != null) Hint("По сметката и риска ${Speech.r(st.riskPct)}%: ${num(suggested)} лота")
                    else if (st.balance <= 0) Hint("Въведи сметката в Настройки → Риск, за да предлагам лота.")
                    if (s.status != "open" && quote != null) Hint("Текуща цена ${px(quote, s.pair)} — смени я с цената от брокера.")
                    NumberField("Стоп", stop, Modifier.fillMaxWidth()) { stop = it }
                    if (wrongStop) Hint("Стопът е от грешната страна на входа.", Warn)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NumberField("Цел 1", tp1, Modifier.weight(1f)) { tp1 = it }
                        NumberField("Цел 2", tp2, Modifier.weight(1f)) { tp2 = it }
                    }
                    OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Бележка (по желание)", fontSize = 12.sp) }, maxLines = 2)
                    Hint("Записва се само в телефона. Приложението следи стопа, целите и стратегията и напомня; брокерът не се пипа.")
                }
            }
        },
        confirm = {
            Button(onClick = {
                vm.enterTrade(s, dir, e!!, l!!, parse(stop), parse(tp1), parse(tp2), note)
                onDismiss()
            }, enabled = dir != 0 && e != null && e > 0 && l != null && l > 0 && !wrongStop) { Text("Запиши") }
        },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

@Composable
private fun CloseTradeForm(t: MyTrade, state: UiState, vm: MainViewModel, onDismiss: () -> Unit) {
    val quote = state.prices.quotes[t.pair]?.price
    var price by rememberSaveable(t.id) { mutableStateOf(field(quote, t.pair)) }
    var reason by rememberSaveable(t.id) { mutableStateOf("manual") }
    val p = parse(price)
    InlineForm("Затвори · ${t.pairName}",
        content = {
            Column {
                Hint("Въведи цената, на която брокерът затвори сделката.")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    for ((label, v) in listOf("Стоп" to t.stop, "Цел 1" to t.tp1, "Цел 2" to t.tp2)) if (v != null)
                        TextButton(onClick = { price = field(v, t.pair); reason = when (label) { "Стоп" -> "sl"; "Цел 1" -> "tp1"; else -> "tp2" } }) { Text(label, fontSize = 12.sp) }
                }
                NumberField("Цена на изхода", price, Modifier.fillMaxWidth()) { price = it }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((k, v) in MyTrades.REASONS) FilterChip(reason == k, { reason = k }, label = { Text(v, fontSize = 11.sp) })
                }
                if (p != null) {
                    val r = MyTrades.pnl(t, p) { state.prices.quotes[it]?.price }
                    Text("Резултат: ${signed(r.pips, 1)} пипса" + (r.money?.let { " · ${signed(it)} ${r.currency}" } ?: "") + (r.r?.let { " · ${signed(it)}R" } ?: ""),
                        color = if (r.pips >= 0) Buy else Sell, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                }
            }
        },
        confirm = { Button(onClick = { vm.closeTrade(t.id, p!!, reason); onDismiss() }, enabled = p != null && p > 0) { Text("Затвори") } },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

@Composable
private fun EditTradeForm(t: MyTrade, vm: MainViewModel, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var stop by rememberSaveable(t.id) { mutableStateOf(field(t.stop, t.pair)) }
    var tp1 by rememberSaveable(t.id) { mutableStateOf(field(t.tp1, t.pair)) }
    var tp2 by rememberSaveable(t.id) { mutableStateOf(field(t.tp2, t.pair)) }
    var lots by rememberSaveable(t.id) { mutableStateOf(num(t.lots)) }
    val l = parse(lots)
    InlineForm("Стоп и цели · ${t.pairName}",
        content = {
            Column {
                t.modelStop?.takeIf { ms -> t.stop.let { it == null || abs(ms - it) > 1e-9 } }?.let { ms ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Hint("Стопът на стратегията: ${px(ms, t.pair)}", Info)
                        TextButton(onClick = { stop = field(ms, t.pair) }) { Text("Вземи го", fontSize = 12.sp) }
                    }
                }
                NumberField("Стоп", stop, Modifier.fillMaxWidth()) { stop = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumberField("Цел 1", tp1, Modifier.weight(1f)) { tp1 = it }
                    NumberField("Цел 2", tp2, Modifier.weight(1f)) { tp2 = it }
                }
                NumberField("Лотове (ако си затворил част)", lots, Modifier.fillMaxWidth()) { lots = it }
                Hint("Напомнянията за новите нива ще дойдат отново.")
                TextButton(onClick = onDelete) { Text("Изтрий сделката (без история)", color = Sell, fontSize = 13.sp) }
            }
        },
        confirm = {
            Button(onClick = {
                val ns = parse(stop); val n1 = parse(tp1); val n2 = parse(tp2)
                // Сменено ниво → напомнянето за него може да дойде пак.
                val reset = buildSet { if (ns != t.stop) add("sl"); if (n1 != t.tp1) add("tp1"); if (n2 != t.tp2) add("tp2") }
                vm.updateTrade(t.copy(stop = ns, tp1 = n1, tp2 = n2, lots = l ?: t.lots, alerts = t.alerts - reset))
                onDismiss()
            }, enabled = l != null && l > 0) { Text("Запази") }
        },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

/** Отворена моя сделка: от кой сигнал е, текуща печалба/загуба, стоп и цели, какво прави стратегията. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyTradeCard(t: MyTrade, state: UiState, vm: MainViewModel) {
    var closing by rememberSaveable(t.id + "c") { mutableStateOf(false) }
    var editing by rememberSaveable(t.id + "e") { mutableStateOf(false) }
    var deleting by rememberSaveable(t.id + "d") { mutableStateOf(false) }
    val quote = state.prices.quotes[t.pair]
    val pnl = quote?.let { q -> MyTrades.pnl(t, q.price) { state.prices.quotes[it]?.price } }
    val signal = state.run?.signals.orEmpty().firstOrNull { it.id == t.signalId }
    val color = when { pnl == null -> Muted; pnl.pips >= 0 -> Buy; else -> Sell }
    Panel(border = dirColor(t.dir)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.pairName, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Pill((if (t.dir > 0) "КУПИХ " else "ПРОДАДОХ ") + num(t.lots) + " лота", dirColor(t.dir))
            Spacer(Modifier.weight(1f))
            if (pnl != null) Column(horizontalAlignment = Alignment.End) {
                Text(pnl.money?.let { "${signed(it)} ${pnl.currency}" } ?: "${signed(pnl.pips, 1)} п.", color = color, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("${signed(pnl.pips, 1)} пипса" + (pnl.r?.let { " · ${signed(it)}R" } ?: ""), color = color, fontSize = 12.sp)
            }
        }
        Text("По сигнал: ${t.strategyName} · ${t.tfLabel}", fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp))
        Hint("Влязох ${MarketTime.label(t.openedAt, state.now)} на ${px(t.entry, t.pair)}" +
            (quote?.let { " · сега ${px(it.price, t.pair)} (${MarketTime.label(it.time, state.now)})" } ?: " · няма текуща цена"))
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Stat("Вход", px(t.entry, t.pair)); Stat("Стоп", px(t.stop, t.pair), Sell); Stat("Цел 1", px(t.tp1, t.pair), Buy); Stat("Цел 2", px(t.tp2, t.pair), Buy)
        }
        if ("sl" in t.alerts) Hint("⚠ Цената стигна стопа — ако брокерът я затвори, натисни „Затвори“.", Sell)
        else if ("tp2" in t.alerts) Hint("✓ Цената стигна цел 2.", Buy)
        else if ("tp1" in t.alerts) Hint("✓ Цената стигна цел 1 — стратегията обикновено мести стопа на входа.", Buy)
        when {
            signal == null -> Hint("Сигналът вече не е в списъка — стопа и целите следиш сам.", Muted)
            signal.status == "closed" || signal.status == "cancelled" -> Hint("Стратегията излезе: ${Speech.reason(signal.reason)}" + (signal.r?.let { " · моделът ${signed(it)}R" } ?: "") + ". Помисли дали да затвориш и ти.", Warn)
            signal.status == "open" && signal.stop != null && t.stop.let { it != null && abs(signal.stop!! - it) > 1e-9 } ->
                Hint("Стратегията държи стопа на ${px(signal.stop, t.pair)} (твоят е ${px(t.stop, t.pair)}).", Info)
            signal.status == "open" -> Hint("Стратегията още е в сделката.", Muted)
            else -> Hint("Сигналът на стратегията още чака изпълнение.", Muted)
        }
        if (t.note.isNotBlank()) Hint("📝 ${t.note}")
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { closing = !closing; editing = false }) { Text("Затвори") }
            OutlinedButton(onClick = { editing = !editing; closing = false }) { Text("Стоп и цели") }
            if (signal != null) OutlinedButton(onClick = { vm.chartFor(t) }) { Text("📈") }
        }
        if (closing) CloseTradeForm(t, state, vm) { closing = false }
        if (editing) EditTradeForm(t, vm, onDelete = { editing = false; deleting = true }) { editing = false }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Да изтрия ли сделката?") },
        text = { Text("Изтриването не я записва в историята. Ако сделката е приключила, по-добре „Затвори“.") },
        confirmButton = { TextButton(onClick = { vm.deleteTrade(t.id); deleting = false }) { Text("Изтрий", color = Sell) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Отказ") } })
}

/** Историята на моите сделки: обобщение и последните затворени. */
@Composable
fun MyTradesHistory(state: UiState, vm: MainViewModel) {
    val book = state.trades
    var all by rememberSaveable { mutableStateOf(false) }
    val totals = book.totals()
    val cur = book.closed.firstOrNull()?.currency ?: state.settings.accountCurrency
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${totals.count} " + (if (totals.count == 1) "сделка" else "сделки") + " · печеливши ${totals.wins}" + if (totals.count > 0) " (${totals.wins * 100 / totals.count}%)" else "", fontWeight = FontWeight.SemiBold)
                Hint("Общо ${signed(totals.money)} $cur · ${signed(totals.r)}R")
            }
            Text(signed(totals.money), color = if (totals.money >= 0) Buy else Sell, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        val shown = if (all) book.closed else book.closed.take(5)
        for (t in shown) {
            var deleting by rememberSaveable(t.id + "hd") { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${t.pairName} · ${if (t.dir > 0) "покупка" else "продажба"} ${num(t.lots)} лота", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Hint("${t.strategyName} · ${px(t.entry, t.pair)} → ${px(t.exitPrice, t.pair)} · ${MyTrades.REASONS[t.exitReason] ?: "—"} · ${t.closedAt?.let { MarketTime.label(it, state.now) } ?: ""}")
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(t.money?.let { signed(it) } ?: "—", color = if ((t.money ?: t.r ?: 0.0) >= 0) Buy else Sell, fontWeight = FontWeight.SemiBold)
                    Text(t.r?.let { "${signed(it)}R" } ?: "", color = Muted, fontSize = 11.sp)
                }
                TextButton(onClick = { deleting = true }) { Text("✕", color = Muted) }
            }
            if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Да изтрия ли от историята?") },
                confirmButton = { TextButton(onClick = { vm.deleteTrade(t.id); deleting = false }) { Text("Изтрий", color = Sell) } },
                dismissButton = { TextButton(onClick = { deleting = false }) { Text("Отказ") } })
        }
        if (book.closed.size > 5) TextButton(onClick = { all = !all }) { Text(if (all) "По-малко" else "Всички ${book.closed.size}") }
        Hint("Парите са във валутата на сметката по цената при затваряне; спредът и комисионата не са включени.", Muted)
    }
}

/** Знак на сигнала, по който вече има моя сделка. */
@Composable
fun EnteredMark(s: Signal, state: UiState) {
    val mine = state.trades.open.filter { it.signalId == s.id }
    if (mine.isEmpty()) return
    val t = mine.first()
    Text("✅ Влязъл си: ${if (t.dir > 0) "покупка" else "продажба"} ${num(t.lots)} лота на ${px(t.entry, t.pair)}" + if (mine.size > 1) " (+${mine.size - 1})" else "",
        color = Info, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
}
