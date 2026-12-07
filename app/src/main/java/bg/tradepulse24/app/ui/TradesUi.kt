package bg.tradepulse24.app.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.Coach
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.MyTrade
import bg.tradepulse24.engine.MyNews
import bg.tradepulse24.engine.MyTrades
import bg.tradepulse24.engine.Payoff
import bg.tradepulse24.engine.Prop
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.Speech
import kotlin.math.abs
import kotlinx.coroutines.launch

/** Число от полето: приема и запетая, и точка. */
internal fun parse(text: String): Double? = text.trim().replace(" ", "").replace(',', '.').toDoubleOrNull()

/** Цена за полето, без групиране на хилядите. */
private fun field(v: Double?, pair: String): String = v?.let { Speech.price(it, pair).replace(" ", "") } ?: ""

@Composable
internal fun NumberField(label: String, value: String, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (String) -> Unit) =
    OutlinedTextField(value, { onChange(it.filter { c -> c.isDigit() || c == '.' || c == ',' }) }, modifier, enabled = enabled, singleLine = true,
        label = { Text(label, fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))

/** Цена за брокера: с точка и без групиране (така се поставя в MetaTrader). */
internal fun plain(v: Double, pair: String): String = Speech.price(v, pair).replace(',', '.')

/** „Следвай стратегията“ / „Моите нива“ — какво значи всяко. */
internal fun modeHint(follow: Boolean, signal: Boolean = true): String = if (follow)
    "Стопът и целите са на стратегията. Когато тя мести стопа, затваря част или излиза — правя същото в дневника и ти казвам да го направиш при брокера."
    else "Затварям при твоя стоп или цел." + (if (signal) " При две цели: на цел 1 — половината и стопът на входа, на цел 2 — останалото." else "")

/** Бърза цел в R: цената на k × риска от входа. */
internal fun rTarget(entry: Double, stop: Double, dir: Int, k: Double): Double = entry + dir * k * kotlin.math.abs(entry - stop)

private val R_TARGETS = listOf(1.0, 1.5, 2.0, 3.0)

/**
 * Формуляр направо в картата (не в отделен прозорец): клавиатурата не закрива сигнала, а формулярът се вижда до цените му.
 */
@Composable
internal fun InlineForm(title: String, content: @Composable () -> Unit, confirm: @Composable () -> Unit, dismiss: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)
        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).padding(10.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        content()
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { confirm(); dismiss() }
    }
}

/**
 * „Влязох“: записва сделката с връзка към сигнала. Входът, стопът и целите са от сигнала; лотът — от пазача по сметката и „Моите правила“.
 * Избираш в кои сметки си влязъл (по подразбиране — основната); за всяка лотът е по най-лошия случай, а пазачът казва какво пречи.
 * Какво е предложил пазачът се записва — за „по правилата“ и „Пътят“. При две противоположни чакащи поръчки първо се избира посоката.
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
    val accounts = state.accounts.active
    val main = state.accounts.main
    // Избраните сметки ("-" = без сметка) — като текст, за да преживеят завъртане на екрана. По подразбиране — основната.
    var chosenText by rememberSaveable(s.id + "acc") { mutableStateOf(main?.id ?: NONE) }
    val chosen = chosenText.split(',').filter { it.isNotEmpty() }.toSet()
    var custom by rememberSaveable(s.id + "lots") { mutableStateOf(mapOf<String, String>()) }
    var override by rememberSaveable(s.id + "ovr") { mutableStateOf(false) }
    var note by rememberSaveable(s.id) { mutableStateOf("") }
    // „Следвай стратегията“ (нивата ѝ) или „Моите нива“ (полетата се променят).
    var follow by rememberSaveable(s.id, dir) { mutableStateOf(true) }
    val e = parse(entry)
    val stopValue = parse(stop)
    val wrongStop = e != null && stopValue != null && dir != 0 && (e - stopValue) * dir <= 0
    val selected = accounts.filter { it.id in chosen }
    val statuses = selected.associate { a -> a.id to Prop.status(a, state.trades, state.prices.quotes, state.now, state.settings.rules) }
    // Еднаквите сделки в няколко сметки (правилата на фирмите) — само истинските.
    val together = selected.filter { !it.paper }
    val guards = if (e != null && dir != 0) selected.associate { a ->
        a.id to Prop.guard(statuses.getValue(a.id), s.pair, dir, e, stopValue, state.now, state.calendar.events, state.prices.quotes, state.settings.newsGuardMinutes, together, state.trades)
    } else emptyMap()
    // Предложението е лотът по правилата (при пауза за новина — този след нея); полето може да се промени.
    fun lotsFor(id: String): Double? = if (id in custom) parse(custom.getValue(id)) else guards[id]?.ruleLots?.takeIf { it > 0 }
    val order = { id: String -> if (id == main?.id) -1 else accounts.indexOfFirst { it.id == id }.let { if (it < 0) 999 else it } }
    val rows: List<String> = if (accounts.isEmpty()) listOf(NONE) else chosen.filter { id -> id == NONE || accounts.any { it.id == id } }.sortedBy(order)
    val blocked = guards.values.any { it.blocked }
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
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(follow, {
                            follow = true
                            stop = field(draft?.stop, s.pair); tp1 = field(draft?.tp1, s.pair); tp2 = field(draft?.tp2, s.pair)
                        }, label = { Text("Следвай стратегията", fontSize = 12.sp) })
                        FilterChip(!follow, { follow = false }, label = { Text("Моите нива", fontSize = 12.sp) })
                    }
                    Hint(modeHint(follow))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        NumberField("Цена на входа", entry, Modifier.weight(1f)) { entry = it }
                        NumberField("Стоп", stop, Modifier.weight(1f), enabled = !follow) { stop = it }
                    }
                    if (s.status != "open" && quote != null) Hint("Текуща цена ${px(quote, s.pair)} — смени я с цената от брокера.")
                    if (wrongStop) Hint("Стопът е от грешната страна на входа.", Warn)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NumberField("Цел 1", tp1, Modifier.weight(1f), enabled = !follow) { tp1 = it }
                        NumberField("Цел 2", tp2, Modifier.weight(1f), enabled = !follow) { tp2 = it }
                    }
                    if (!follow && e != null && stopValue != null && !wrongStop) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Бърза цел:", fontSize = 12.sp, color = Muted, modifier = Modifier.align(Alignment.CenterVertically))
                        for (k in R_TARGETS) TextButton(onClick = { tp1 = field(rTarget(e, stopValue, dir, k), s.pair); tp2 = "" }) { Text("${Speech.r(k)}R", fontSize = 12.sp) }
                    }
                    // Колко може да спечели — с лота на първата сметка (основната) или въведения.
                    val first = rows.firstOrNull()
                    val lotsNow = first?.let { lotsFor(it) }
                    val cur = accounts.firstOrNull { it.id == first }?.currency ?: main?.currency ?: "USD"
                    if (e != null && stopValue != null && !wrongStop) {
                        val perR = lotsNow?.let { Payoff.perR(s.pair, e, stopValue, it, cur) { p -> state.prices.quotes[p]?.price } }
                        val half = if (follow) Payoff.half(s) else 0.5
                        Payoff.line(s.pair, dir, e, stopValue, parse(tp1), parse(tp2), half, perR, cur, vm.catalog.eval(s.strategy, s.pair), vm.catalog.chance(s.key))?.let { pay ->
                            Text("🎯 " + pay.text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    if (accounts.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (a in accounts.sortedBy { order(it.id) }) FilterChip(a.id in chosen, { chosenText = (if (a.id in chosen) chosen - a.id else chosen + a.id).joinToString(",") },
                            label = { Text((if (a.paper) "📝 " else "") + a.name, fontSize = 12.sp) })
                        FilterChip(NONE in chosen, { chosenText = (if (NONE in chosen) chosen - NONE else chosen + NONE).joinToString(",") }, label = { Text("Без сметка", fontSize = 12.sp) })
                    }
                    for (id in rows) {
                        val a = accounts.firstOrNull { it.id == id }
                        val g = guards[id]
                        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(a?.let { (if (it.paper) "📝 " else "") + it.name } ?: if (accounts.isEmpty()) "Лотове" else "Без сметка", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                NumberField("Лотове", custom[id] ?: lotsFor(id)?.let { num(it) } ?: "", Modifier.width(130.dp)) { v -> custom = custom + (id to v) }
                            }
                            if (g != null) {
                                g.sizing?.takeIf { !it.tooSmall && (!g.blocked || g.newsOnly) }?.let { z ->
                                    Hint("Предложено ${num(g.ruleLots)} лота · риск ${Prop.money(z.actualRisk, a?.currency ?: "USD")} (до ${Prop.money(g.allowed, a?.currency ?: "USD")} позволени)")
                                }
                                for (i in g.issues) Hint((when (i.level) { "stop" -> if (i.code == "news") "⏳ " else "⛔ "; "warn" -> "⚠ "; else -> "ℹ " }) + i.text, when (i.level) { "stop" -> if (i.code == "news") Warn else Sell; "warn" -> Warn; else -> Muted })
                                if (a?.paper == true) Hint("На хартия: следя я като истинска, но не влиза в истинските сметки и резултати.", Info)
                            } else if (a == null) Hint(if (accounts.isEmpty()) "Добави сметка в „Сметки“ (лична, prop или на хартия) — тогава предлагам лота и пазя лимитите."
                                else "Без сметка: въведи лота сам — лимитите и „Моите правила“ не се проверяват.", Muted)
                        }
                    }
                    if (blocked) Row(verticalAlignment = Alignment.CenterVertically) {
                        val pause = guards.values.filter { it.blocked }.all { it.newsOnly }
                        Checkbox(override, { override = it })
                        Hint((if (pause) "Сега е пауза за новина." else "Пазачът казва „не“.") +
                            " Записвам само ако вече си влязъл при брокера — сделката остава отбелязана като извън правилата.", if (pause) Warn else Sell)
                    }
                    OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Бележка (по желание)", fontSize = 12.sp) }, maxLines = 2)
                    Hint("Записва се само в телефона. " + (if (state.settings.autoClose) "Затварям я в дневника при стоп, цел или изход на стратегията и ти казвам какво да направиш при брокера — " +
                        "там я затваряш ти (или стопът и целта, ако си ги сложил)." else "Следя стопа, целите и стратегията и напомням; затваряш с „Затвори“.") + " Брокерът не се пипа.")
                }
            }
        },
        confirm = {
            val ready = rows.isNotEmpty() && rows.all { (lotsFor(it) ?: 0.0) > 0 }
            Button(onClick = {
                val entries = rows.map { id ->
                    val g = guards[id]
                    Entered(accounts.firstOrNull { it.id == id }, lotsFor(id)!!, g?.ruleLots?.takeIf { it > 0 }, statuses[id]?.riskPct, g?.blocked == true)
                }
                vm.enterTrades(s, dir, e!!, entries, stopValue, parse(tp1), parse(tp2), note, follow && MyTrades.sameAsSignal(s, dir, stopValue, parse(tp1), parse(tp2)))
                onDismiss()
            }, enabled = dir != 0 && e != null && e > 0 && ready && !wrongStop && (!blocked || override)) { Text(if (rows.size > 1) "Запиши в ${rows.size}" else "Запиши") }
        },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

private const val NONE = "-"

/** „Затвори“: цената при брокера, причината и колко лота (по-малко — частично затваряне, сделката остава с останалите). */
@Composable
private fun CloseTradeForm(t: MyTrade, state: UiState, vm: MainViewModel, onDismiss: () -> Unit) {
    val quote = state.prices.quotes[t.pair]?.price
    var price by rememberSaveable(t.id) { mutableStateOf(field(quote, t.pair)) }
    var reason by rememberSaveable(t.id) { mutableStateOf("manual") }
    var lots by rememberSaveable(t.id + "l") { mutableStateOf(num(t.lots)) }
    val p = parse(price)
    val l = parse(lots)
    val part = l != null && l < t.lots - 0.005
    InlineForm("Затвори · ${t.pairName}",
        content = {
            Column {
                Hint("Въведи цената, на която брокерът затвори сделката.")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    for ((label, v) in listOf("Стоп" to t.stop, "Цел 1" to t.tp1, "Цел 2" to t.tp2)) if (v != null)
                        TextButton(onClick = { price = field(v, t.pair); reason = when (label) { "Стоп" -> "sl"; "Цел 1" -> "tp1"; else -> "tp2" } }) { Text(label, fontSize = 12.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumberField("Цена на изхода", price, Modifier.weight(1.4f)) { price = it }
                    NumberField("Лотове", lots, Modifier.weight(1f)) { lots = it }
                }
                if (part) Hint("Частично: затварям ${num(l)} от ${num(t.lots)} лота — останалите ${num(t.lots - l!!)} още се следят.", Info)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (k in MyTrades.MANUAL) FilterChip(reason == k, { reason = k }, label = { Text(MyTrades.REASONS[k] ?: k, fontSize = 11.sp) })
                }
                if (p != null && l != null && l > 0) {
                    val r = MyTrades.pnl(t.copy(lots = minOf(l, t.lots)), p) { state.prices.quotes[it]?.price }
                    Text("Резултат: ${signed(r.pips, 1)} пипса" + (r.money?.let { " · ${signed(it)} ${r.currency}" } ?: "") + (r.r?.let { " · ${signed(it)}R" } ?: ""),
                        color = if (r.pips >= 0) Buy else Sell, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                }
            }
        },
        confirm = { Button(onClick = { vm.closeTrade(t.id, minOf(l!!, t.lots), p!!, reason); onDismiss() }, enabled = p != null && p > 0 && l != null && l >= 0.01) { Text(if (part) "Затвори част" else "Затвори") } },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

/** „Стоп и цели“: „Следвай стратегията“ или моите нива (с бърза цел в R), и лотът (поправка). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditTradeForm(t: MyTrade, signal: Signal?, vm: MainViewModel, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var follow by rememberSaveable(t.id + "f") { mutableStateOf(t.follow) }
    var stop by rememberSaveable(t.id) { mutableStateOf(field(t.stop, t.pair)) }
    var tp1 by rememberSaveable(t.id) { mutableStateOf(field(t.tp1, t.pair)) }
    var tp2 by rememberSaveable(t.id) { mutableStateOf(field(t.tp2, t.pair)) }
    var lots by rememberSaveable(t.id) { mutableStateOf(num(t.lots)) }
    val l = parse(lots)
    val canFollow = signal != null && signal.current
    InlineForm("Стоп и цели · ${t.pairName}",
        content = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (canFollow || t.follow) FilterChip(follow, { follow = true }, label = { Text("Следвай стратегията", fontSize = 12.sp) })
                    FilterChip(!follow, { follow = false }, label = { Text("Моите нива", fontSize = 12.sp) })
                }
                Hint(modeHint(follow))
                if (follow) {
                    Hint("Сега: стоп ${px(signal?.stop ?: t.stop, t.pair)} · цели ${px(signal?.tp1 ?: t.tp1, t.pair)} / ${px(signal?.tp2 ?: t.tp2, t.pair)}", Info)
                } else {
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
                    val s0 = t.risk?.let { t.entry - t.dir * it }
                    if (s0 != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Бърза цел:", fontSize = 12.sp, color = Muted, modifier = Modifier.align(Alignment.CenterVertically))
                        for (k in R_TARGETS) TextButton(onClick = { tp1 = field(rTarget(t.entry, s0, t.dir, k), t.pair); tp2 = "" }) { Text("${Speech.r(k)}R", fontSize = 12.sp) }
                    }
                    Hint("Новите нива важат от следващите 15 минути. Премести ги и при брокера.")
                }
                NumberField("Лотове (поправка)", lots, Modifier.fillMaxWidth()) { lots = it }
                Hint("Затворил си част? По-добре „Затвори“ с по-малко лотове — така частта остава в историята.")
                TextButton(onClick = onDelete) { Text("Изтрий сделката (без история)", color = Sell, fontSize = 13.sp) }
            }
        },
        confirm = {
            Button(onClick = { vm.editTrade(t.id, parse(stop), parse(tp1), parse(tp2), l ?: t.lots, follow); onDismiss() }, enabled = l != null && l > 0) { Text("Запази") }
        },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

/** Стоп или цел, който се копира с докосване (за брокера). */
@Composable
private fun CopyStat(label: String, value: Double?, pair: String, color: androidx.compose.ui.graphics.Color, vm: MainViewModel) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Stat(label, px(value, pair), color, Modifier.clickable(enabled = value != null) {
        val text = plain(value!!, pair)
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("TradePulse24", text))) }
        vm.say("Копирано: $text — постави го при брокера.")
    })
}

/** Отворена моя сделка: от кой сигнал е, резултат сега, стоп и цели (копират се), колко може да спечели, взетите части и какво прави стратегията. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyTradeCard(t: MyTrade, state: UiState, vm: MainViewModel) {
    var closing by rememberSaveable(t.id + "c") { mutableStateOf(false) }
    var editing by rememberSaveable(t.id + "e") { mutableStateOf(false) }
    var deleting by rememberSaveable(t.id + "d") { mutableStateOf(false) }
    val quotes = { p: String -> state.prices.quotes[p]?.price }
    val quote = state.prices.quotes[t.pair]
    val pnl = quote?.let { q -> MyTrades.pnl(t, q.price, quotes) }
    val taken = t.fills.takeIf { f -> f.isNotEmpty() && f.all { it.money != null } }?.sumOf { it.money!! }
    val signal = state.run?.signals.orEmpty().firstOrNull { it.id == t.signalId }
    val auto = state.settings.autoClose && !t.held
    val now = pnl?.money?.let { it + (taken ?: 0.0) }
    val color = when { pnl == null -> Muted; (now ?: pnl.pips) >= 0 -> Buy; else -> Sell }
    Panel(border = dirColor(t.dir)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.pairName, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Pill((if (t.dir > 0) "КУПИХ " else "ПРОДАДОХ ") + num(t.lots) + " лота", dirColor(t.dir))
            if (t.paper) { Spacer(Modifier.width(4.dp)); Pill("ХАРТИЯ", Muted) }
            Spacer(Modifier.weight(1f))
            if (pnl != null) Column(horizontalAlignment = Alignment.End) {
                Text(now?.let { "${signed(it)} ${pnl.currency}" } ?: "${signed(pnl.pips, 1)} п.", color = color, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                // R — за цялата позиция (с взетите части), както ще е в историята.
                Text("${signed(pnl.pips, 1)} пипса" + (quote.let { MyTrades.totalR(t, it.price) }?.let { " · ${signed(it)}R" } ?: ""), color = color, fontSize = 12.sp)
            }
        }
        Text("По сигнал: ${t.strategyName} · ${t.tfLabel}" + (if (t.account != null) " · ${t.accountName.ifBlank { state.accounts.get(t.account)?.name ?: "сметка" }}" else ""),
            fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp))
        Hint("Влязох ${MarketTime.label(t.openedAt, state.now)} на ${px(t.entry, t.pair)}" + (if (t.fills.isNotEmpty()) " с ${num(t.lots0)} лота" else "") +
            (quote?.let { " · сега ${px(it.price, t.pair)} (${MarketTime.label(it.time, state.now)})" } ?: " · няма текуща цена"))
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Stat("Вход", px(t.entry, t.pair))
            CopyStat("Стоп", t.stop, t.pair, Sell, vm); CopyStat("Цел 1", t.tp1, t.pair, Buy, vm); CopyStat("Цел 2", t.tp2, t.pair, Buy, vm)
        }
        // Колко може да спечели — целият резултат при стопа и при целта (с вече взетите части).
        val half = if (t.follow) signal?.let { Payoff.half(it) } ?: 0.5 else 0.5
        Payoff.trade(t, half, Payoff.stats(vm.catalog.eval(t.strategy, t.pair)), quotes)?.let {
            Text("🎯 $it", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
        }
        for (f in t.fills) Hint("✂ ${num(f.lots)} лота на ${px(f.price, t.pair)}" + (f.money?.let { " · ${signed(it)} ${t.currency}" } ?: "") +
            " · ${MyTrades.REASONS[f.reason] ?: f.reason}" + (if (f.auto) " · автоматично" else "") + " · ${MarketTime.label(f.time, state.now)}", Buy.takeIf { (f.money ?: 0.0) >= 0 } ?: Sell)
        // Как се следи.
        when {
            t.held -> Hint("⏸ Върната отворена: не я затварям сама, докато не смениш стопа или целите (или „Следвай стратегията“). Напомнянията остават.", Warn)
            auto -> Hint(if (t.follow) "🧭 Следвам стратегията — местя стопа и затварям като нея. Докосни стоп или цел, за да ги копираш за брокера."
                else "🧭 Моите нива — затварям при стопа или целта. Докосни стоп или цел, за да ги копираш за брокера.", Info)
            else -> Hint("Автоматичното затваряне е изключено (Настройки → Известия) — напомням, а затваряш с „Затвори“.", Muted)
        }
        if (!auto) {
            if ("sl" in t.alerts) Hint("⚠ Цената стигна стопа — ако брокерът я затвори, натисни „Затвори“.", Sell)
            else if ("tp2" in t.alerts) Hint("✓ Цената стигна цел 2.", Buy)
            else if ("tp1" in t.alerts) Hint("✓ Цената стигна цел 1 — стратегията обикновено мести стопа на входа.", Buy)
        }
        val following = auto && t.follow
        when {
            signal == null -> Hint(if (auto) "Стратегията вече не е в списъка — следя твоите стоп и цели." else "Сигналът вече не е в списъка — стопа и целите следиш сам.", Muted)
            signal.status == "closed" || signal.status == "cancelled" -> Hint("Стратегията излезе: ${Speech.reason(signal.reason)}" + (signal.r?.let { " · моделът ${signed(it)}R" } ?: "") +
                ". Помисли дали да затвориш и ти.", Warn)
            signal.status == "open" && following -> Hint("Стратегията още е в сделката.", Muted)
            signal.status == "open" && signal.stop != null && t.stop.let { it != null && abs(signal.stop!! - it) > 1e-9 } ->
                Hint("Стратегията държи стопа на ${px(signal.stop, t.pair)} (твоят е ${px(t.stop, t.pair)}).", Info)
            signal.status == "open" -> Hint("Стратегията още е в сделката.", Muted)
            else -> Hint("Сигналът на стратегията още чака изпълнение" + (if (following) " — дотогава следя твоите стоп и цели." else "."), Muted)
        }
        if (t.note.isNotBlank()) Hint("📝 ${t.note}")
        // Последното известие за тази сделка (💼) — докосване го прочита.
        state.cycle.log.firstOrNull { t.id in it.about }?.let { a ->
            val what = a.title.removePrefix("${MyNews.MINE} ").removePrefix("Твоята сделка · ").removePrefix("Сделка на хартия · ")
            Text("🔔 ${MarketTime.label(a.time, state.now)} · $what — ${a.body.lineSequence().first()}", fontSize = 12.sp, lineHeight = 16.sp, color = Info,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp).clickable { vm.speak(a.speech.ifBlank { a.title + ". " + a.body }) })
        }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { closing = !closing; editing = false }) { Text("Затвори") }
            OutlinedButton(onClick = { editing = !editing; closing = false }) { Text("Стоп и цели") }
            if (signal != null) OutlinedButton(onClick = { vm.chartFor(t) }) { Text("📈") }
        }
        if (closing) CloseTradeForm(t, state, vm) { closing = false }
        if (editing) EditTradeForm(t, signal, vm, onDelete = { editing = false; deleting = true }) { editing = false }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Да изтрия ли сделката?") },
        text = { Text("Изтриването не я записва в историята. Ако сделката е приключила, по-добре „Затвори“.") },
        confirmButton = { TextButton(onClick = { vm.deleteTrade(t.id); deleting = false }) { Text("Изтрий", color = Sell) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Отказ") } })
}

/** Поправка на изхода (цената или причината при брокера са други). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FixExitForm(t: MyTrade, state: UiState, vm: MainViewModel, onDismiss: () -> Unit) {
    var price by rememberSaveable(t.id + "fx") { mutableStateOf(field(t.exitPrice, t.pair)) }
    var reason by rememberSaveable(t.id + "fr") { mutableStateOf(t.exitReason?.takeIf { it in MyTrades.MANUAL } ?: "sl") }
    val p = parse(price)
    InlineForm("Поправи изхода · ${t.pairName}",
        content = {
            Column {
                Hint("Цената, на която брокерът я затвори. Парите и R се смятат наново (с вече затворените части).")
                NumberField("Цена на изхода", price, Modifier.fillMaxWidth()) { price = it }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (k in MyTrades.MANUAL) FilterChip(reason == k, { reason = k }, label = { Text(MyTrades.REASONS[k] ?: k, fontSize = 11.sp) })
                }
            }
        },
        confirm = { Button(onClick = { vm.fixTrade(t.id, p!!, reason); onDismiss() }, enabled = p != null && p > 0) { Text("Запази") } },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

/** Историята на моите сделки: обобщение и последните затворени; докосване — поправи изхода или върни отворена. */
@Composable
fun MyTradesHistory(state: UiState, vm: MainViewModel) {
    val book = state.trades
    var all by rememberSaveable { mutableStateOf(false) }
    val totals = book.totals()
    val cur = book.closed.firstOrNull { !it.paper }?.currency ?: state.accounts.main?.currency ?: "USD"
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
            var open by rememberSaveable(t.id + "ho") { mutableStateOf(false) }
            var fixing by rememberSaveable(t.id + "hf") { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).clickable { open = !open; fixing = false }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${t.pairName} · ${if (t.dir > 0) "покупка" else "продажба"} ${num(t.lots0)} лота" + (if (t.paper) " · хартия" else "") + (t.accountName.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                        fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (t.paper) Muted else MaterialTheme.colorScheme.onSurface)
                    Hint("${t.strategyName} · ${px(t.entry, t.pair)} → ${px(t.exitPrice, t.pair)} · ${MyTrades.REASONS[t.exitReason] ?: "—"}" + (if (t.fills.isNotEmpty()) " · на ${t.fills.size + 1} части" else "") +
                        " · ${t.closedAt?.let { MarketTime.label(it, state.now) } ?: ""}" + (if (t.auto) " · 🤖" else ""))
                    if (t.unclear) Hint("⚠ неясно: стопът и целта в една 15-минутна свещ — броено е стоп. Провери при брокера.", Warn)
                    if (t.gap) Hint("Прескок отвъд стопа — броена е цената след него.", Warn)
                    Coach.broken(t)?.let { Hint("⚠ извън правилата: $it", Warn) }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(t.money?.let { signed(it) } ?: "—", color = if ((t.money ?: t.r ?: 0.0) >= 0) Buy else Sell, fontWeight = FontWeight.SemiBold)
                    Text(t.r?.let { "${signed(it)}R" } ?: "", color = Muted, fontSize = 11.sp)
                }
                TextButton(onClick = { deleting = true }) { Text("✕", color = Muted) }
            }
            if (open) {
                for (f in t.fills) Hint("✂ ${num(f.lots)} лота на ${px(f.price, t.pair)}" + (f.money?.let { " · ${signed(it)}" } ?: "") + " · ${MyTrades.REASONS[f.reason] ?: f.reason}")
                if (t.auto) Hint("🤖 Затворих я сама по цените, които виждам. При брокера цената може да е малко различна (спред, прескок).", Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { fixing = !fixing }) { Text("Поправи изхода", fontSize = 13.sp) }
                    OutlinedButton(onClick = { vm.reopenTrade(t.id); open = false }) { Text("Върни отворена", fontSize = 13.sp) }
                }
                if (fixing) FixExitForm(t, state, vm) { fixing = false; open = false }
            }
            if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Да изтрия ли от историята?") },
                confirmButton = { TextButton(onClick = { vm.deleteTrade(t.id); deleting = false }) { Text("Изтрий", color = Sell) } },
                dismissButton = { TextButton(onClick = { deleting = false }) { Text("Отказ") } })
        }
        if (book.closed.size > 5) TextButton(onClick = { all = !all }) { Text(if (all) "По-малко" else "Всички ${book.closed.size}") }
        val paper = book.paperTotals()
        if (paper.count > 0) Hint("📝 На хартия (не са в сбора горе): ${paper.count} · печеливши ${paper.wins} · ${signed(paper.money)} · ${signed(paper.r)}R")
        Hint("Парите са във валутата на сметката по цената при затваряне; спредът и комисионата не са включени. Докосни сделка, за да поправиш изхода или да я върнеш отворена.", Muted)
    }
}

/** Знак на сигнала, по който вече има моя сделка. */
@Composable
fun EnteredMark(s: Signal, state: UiState) {
    val mine = state.trades.open.filter { it.signalId == s.id }
    if (mine.isEmpty()) return
    val t = mine.first()
    val where = when {
        mine.all { it.paper } -> " на хартия"
        mine.size > 1 -> " в ${mine.size} сметки"
        t.accountName.isNotBlank() -> " в ${t.accountName}"
        else -> ""
    }
    Text("✅ Влязъл си$where: ${if (t.dir > 0) "покупка" else "продажба"} " + (if (mine.size > 1) "общо ${num(mine.sumOf { it.lots })}" else num(t.lots)) + " лота на ${px(t.entry, t.pair)}",
        color = Info, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
}
