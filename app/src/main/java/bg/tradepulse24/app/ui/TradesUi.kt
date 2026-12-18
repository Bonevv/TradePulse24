package bg.tradepulse24.app.ui

import android.content.ClipData
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.AssetKind
import bg.tradepulse24.engine.Chance
import bg.tradepulse24.engine.ContractSpec
import bg.tradepulse24.engine.Coach
import bg.tradepulse24.engine.Crosses
import bg.tradepulse24.engine.Impact
import bg.tradepulse24.engine.Instrument
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.Levels
import bg.tradepulse24.engine.Management
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.MyTrade
import bg.tradepulse24.engine.MyNews
import bg.tradepulse24.engine.MyTrades
import bg.tradepulse24.engine.Payoff
import bg.tradepulse24.engine.PriceSources
import bg.tradepulse24.engine.GuardIssue
import bg.tradepulse24.engine.GuardResult
import bg.tradepulse24.engine.Prop
import bg.tradepulse24.engine.PropAccount
import bg.tradepulse24.engine.PropStatus
import bg.tradepulse24.engine.Risk
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.Speech
import bg.tradepulse24.engine.Guide as TradeGuide
import kotlin.math.abs
import kotlinx.coroutines.delay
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

/**
 * Какво значи всеки режим: „Следвай стратегията“, „Стоп по стратегията · мои цели“, „Моите нива“.
 * auto — включено „Затваряй моите сделки сами в дневника“ (Настройки); без него само казвам, а затваряш ти.
 * cfd — индекс или петрол: не я затварям сам никога (цената при брокера е различна) — само казвам при стопа и целите.
 */
internal fun modeHint(levels: Levels, auto: Boolean, cfd: Boolean = false): String = when (levels) {
    Levels.STRATEGY -> "Стопът и целите са на стратегията. " +
        (if (auto) "Когато тя мести стопа, затваря част или излиза — правя същото в дневника и ти казвам да го направиш при брокера. "
            else "Когато мести стопа — местя го и тук и ти казвам да го направиш при брокера; когато стигне цел или излезе — казвам ти, а затваряш с „Затвори“. ") +
        "Искаш свои цели? Избери „${Levels.MIXED.label}“."
    Levels.MIXED -> "Стопът следва стратегията, но само към по-малък риск — никога назад, и ти казвам кога да го преместиш при брокера. " +
        (if (auto) "Целите са твои: при две — на цел 1 половината и стопът на входа, на цел 2 — останалото."
            else "Целите са твои: казвам ти, когато цената ги стигне, а затваряш с „Затвори“ (при две — на цел 1 половината и стопът на входа).")
    Levels.MINE -> when {
        cfd -> "Казвам ти, когато цената от OANDA стигне твоя стоп или цел. Не я затварям сам — при брокера цената е малко различна; когато я затвори, натисни „Затвори“."
        auto -> "Затварям в дневника при твоя стоп или цел. При две цели: на цел 1 — половината и стопът на входа, на цел 2 — останалото."
        else -> "Казвам ти, когато цената стигне твоя стоп или цел, а затваряш с „Затвори“. При две цели: на цел 1 — половината и стопът на входа."
    }
}

/** Изборът как се следят стопът и целите — трите режима. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LevelsChips(mode: Levels, onSelect: (Levels) -> Unit) {
    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (m in Levels.entries) FilterChip(mode == m, { onSelect(m) }, label = { Text(m.label, fontSize = 12.sp) })
    }
}

/** Бърза цел в R: цената на k × риска от входа. */
internal fun rTarget(entry: Double, stop: Double, dir: Int, k: Double): Double = entry + dir * k * kotlin.math.abs(entry - stop)

private val R_TARGETS = listOf(1.0, 1.5, 2.0, 3.0)

/** Извън основните осем — за твои сделки и калкулатора: кръстосаните двойки (шест от тях — и за сигнали, по цена от основните), среброто, индексите и петролът. */
private val OTHERS = Instruments.ALL.filter { !it.core }
private val OTHER_GROUPS = listOf(
    "Двойки и сребро" to OTHERS.filter { it.kind == AssetKind.FX || it.kind == AssetKind.METAL },
    "Индекси" to OTHERS.filter { it.kind == AssetKind.INDEX },
    "Петрол" to OTHERS.filter { it.kind == AssetKind.OIL },
)

/** „1“, „0,1“, „100“ — размерът на договора без излишни нули. */
private fun plain(v: Double): String = java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString().replace('.', ',')

/** „пипса“ или „пункта“ (индексите) — след число. */
private fun units(pair: String): String = Instruments.get(pair)?.units ?: "пипса"

/** Защо няма цена за избрания инструмент и какво да направиш. */
private fun noQuote(state: UiState, inst: Instrument?, name: String, calc: Boolean): String {
    val what = if (calc) "входа" else "цената"
    // Индекс или петрол — цената е само от OANDA.
    val oanda = inst?.cfd == true && state.settings.prices(state.keyset()).none { PriceSources.supports(it, inst) }
    return when {
        state.refreshing && !oanda -> "Тегля цената на $name… Междувременно може да въведеш $what от брокера."
        !state.keyset().hasPrices -> "Няма ключ за цени — въведи $what от брокера (ключ: Настройки → Ключове)."
        oanda -> "Цената на $name идва само от OANDA, а ключ за нея няма (или е изключена) — въведи $what от брокера."
        else -> "Няма текуща цена за $name — въведи $what от брокера. Ако източникът на цени я дава, ще дойде след малко."
    }
}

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
 * „✅ Влязох“ / „✅ Сложих поръчката“: записва сделката (или поръчката, която чака цената при брокера) с връзка към сигнала.
 * Входът, стопът и целите са от плана; лотът — от пазача по сметката и „Моите правила“. Избираш в кои сметки (по подразбиране — основната);
 * за всяка лотът е по най-лошия случай, а пазачът казва какво пречи. Какво е предложил пазачът се записва — за „по правилата“ и „Пътят“.
 * asOrder — започва с „📋 Сложих поръчка“; level — входът от плана (нивото на поръчката или цената сега).
 * Две поръчки в двете посоки — по подразбиране „Двете“: всяка със свой лот по своя стоп (както в „СЕГА“) — рискът е в правилата,
 * която и да се задейства. Поръчка, чийто стоп цената вече е минала, не се предлага.
 * Отгоре — второто предупреждение за важна новина по пътя на сделката (първото е в картата на сигнала).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnterTradeForm(s: Signal, state: UiState, vm: MainViewModel, asOrder: Boolean = false, level: Double? = null, onDismiss: () -> Unit) {
    val quote = state.prices.quotes[s.pair]?.price
    val dirs = if (s.status == "open") listOf(s.direction) else s.orders.map { it.dir }.distinct().ifEmpty { listOf(s.direction) }.filter { it != 0 }
    var order by rememberSaveable(s.id + "mode") { mutableStateOf(asOrder) }
    // Двете поръчки на стратегията (която се задейства първа, отменя другата) — само при „Сложих поръчка“.
    // Поръчка, чийто стоп цената вече е минала, не важи — не се предлага (от двете остава другата).
    val legs2 = if (s.status == "open") emptyList() else s.orders.filter { it.entry != null && it.dir != 0 }.distinctBy { it.dir }
        .filter { o -> quote == null || o.stop == null || (quote - o.stop!!) * o.dir > 0 }.map { o ->
            OrderLeg(o.dir, MyTrades.orderType(o.dir, o.entry!!, quote, if (o.type == "limit") "limit" else "stop"), o.entry!!, o.stop, o.tp1, o.tp2)
        }
    val two = legs2.size > 1
    var both by rememberSaveable(s.id + "both") { mutableStateOf(two) }
    val oco = order && both && two
    var dir by rememberSaveable(s.id) { mutableStateOf(dirs.singleOrNull() ?: legs2.singleOrNull()?.dir ?: 0) }
    val draft = if (dir != 0) MyTrades.draft(s, dir, if (s.status == "open") null else quote) else null
    // Входът: поръчка — нивото ѝ (от плана или на стратегията); сделка — цената при брокера (предложена: текущата).
    val orderLevel = level?.takeIf { dirs.size == 1 } ?: s.orders.firstOrNull { it.dir == dir }?.entry ?: draft?.entry
    val tradeLevel = (if (s.status == "open") quote else null) ?: draft?.entry
    var entry by rememberSaveable(s.id, dir, order) { mutableStateOf(field(if (order) orderLevel else tradeLevel, s.pair)) }
    var stop by rememberSaveable(s.id, dir) { mutableStateOf(field(draft?.stop, s.pair)) }
    var tp1 by rememberSaveable(s.id, dir) { mutableStateOf(field(draft?.tp1, s.pair)) }
    var tp2 by rememberSaveable(s.id, dir) { mutableStateOf(field(draft?.tp2, s.pair)) }
    // Избраните сметки ("-" = без сметка) — като текст, за да преживеят завъртане на екрана. По подразбиране — основната.
    var chosenText by rememberSaveable(s.id + "acc") { mutableStateOf(state.accounts.main?.id ?: NONE) }
    var custom by rememberSaveable(s.id + "lots") { mutableStateOf(mapOf<String, String>()) }
    // Лотовете на втората поръчка при „Двете“ (на първата — custom).
    var customB by rememberSaveable(s.id + "lotsB") { mutableStateOf(mapOf<String, String>()) }
    var override by rememberSaveable(s.id + "ovr") { mutableStateOf(false) }
    var note by rememberSaveable(s.id) { mutableStateOf("") }
    // „Следвай стратегията“ (нивата ѝ), „Стоп по стратегията · мои цели“ (целите се променят) или „Моите нива“ (всичко се променя).
    var mode by rememberSaveable(s.id, dir) { mutableStateOf(Levels.STRATEGY) }
    val e = parse(entry)
    val stopValue = parse(stop)
    val wrongStop = e != null && stopValue != null && dir != 0 && (e - stopValue) * dir <= 0
    // Видът на една поръчка — по нивото спрямо цената сега (Buy над цената — Stop, под нея — Limit).
    val fallbackType = s.orders.firstOrNull { it.dir == dir }?.type?.takeIf { it == "limit" || it == "stop" } ?: "limit"
    val type = if (dir != 0 && e != null) MyTrades.orderType(dir, e, quote, fallbackType) else fallbackType
    val typeName = (if (dir > 0) "Buy " else "Sell ") + (if (type == "limit") "Limit" else "Stop")
    // При двете поръчки — сметките са общи, а лотът на всяка е по нейния стоп; новината се мери по по-далечния стоп.
    val picks = if (oco) legs2.mapIndexed { i, l -> l to Pick(state, chosenText, if (i == 0) custom else customB, s.pair, l.dir, l.entry, l.stop, prefill = true) } else emptyList()
    val pick = picks.firstOrNull()?.second ?: Pick(state, chosenText, custom, s.pair, dir, e, stopValue, prefill = true)
    val all = picks.map { it.second }.ifEmpty { listOf(pick) }
    val wide = legs2.maxByOrNull { l -> l.stop?.let { abs(l.entry - it) } ?: 0.0 }
    val risk = if (oco) wide?.stop?.let { abs(wide.entry - it) } else e?.let { x -> stopValue?.let { abs(x - it) } }
    val ahead = remember(s.id, risk, state.calendar, state.cycle.moves, state.now / 60) {
        TradeGuide.newsAhead(s.pair, risk, TradeGuide.horizon(s, state.run?.hold(s.key), state.now), state.calendar.events, state.cycle.moves, state.now)
    }
    val name = s.pairName.ifEmpty { Instruments.get(s.pair)?.name ?: s.pair }
    InlineForm((if (order) "📋 Сложих поръчката · " else "✅ Влязох · ") + name,
        content = {
            Column {
                // Второто предупреждение: важна новина, докато сделката обикновено е отворена.
                ahead?.takeIf { it.level >= TradeGuide.Level.MEDIUM }?.let { NewsWarning(it, s.pair, state.now, order) }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(order, { order = true }, label = { Text("📋 Сложих поръчка", fontSize = 13.sp) })
                    FilterChip(!order, { order = false }, label = { Text("✅ Вече съм в сделка", fontSize = 13.sp) })
                }
                Hint(if (order) "Поръчката чака цената при брокера. Сложи стопа и целта заедно с нея — тогава всичко е готово, дори да не гледаш. " +
                    "Стигне ли цената входа, я правя сделка тук и я следя; отмени ли я стратегията — казвам ти да я изтриеш."
                    else "Сделката вече е отворена при брокера — въведи цената, на която е изпълнена.")
                Hint("По сигнал: ${s.strategyName} · ${s.tfLabel} · ${MarketTime.label(s.signalTime, state.now)}", Muted)
                if (order && two) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(both, { both = true }, label = { Text("Двете", fontSize = 12.sp) })
                        for (l in legs2) FilterChip(!both && dir == l.dir, { both = false; dir = l.dir }, label = { Text("Само " + (if (l.dir > 0) "Buy " else "Sell ") + (if (l.type == "limit") "Limit" else "Stop"), fontSize = 12.sp) })
                    }
                } else if (!order && dirs.size > 1) {
                    Hint("Две поръчки — в коя посока влезе?")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (d in dirs) FilterChip(dir == d, { dir = d }, label = { Text(if (d > 0) "Купих" else "Продадох") })
                    }
                }
                if (oco) {
                    Hint("Сложи двете при брокера, всяка със стоп и цел. Която се задейства първа — изтрий другата (ще ти кажа). " +
                        "Лотът на всяка е по нейния стоп — така рискът е в правилата, която и да се изпълни.")
                    AccountChips(pick) { chosenText = pick.toggle(it) }
                    picks.forEachIndexed { i, (l, p) ->
                        Text((if (l.dir > 0) "Buy " else "Sell ") + (if (l.type == "limit") "Limit" else "Stop") + " ${px(l.entry, s.pair)}" +
                            (l.stop?.let { " · стоп ${px(it, s.pair)}" } ?: "") + ((l.tp1 ?: l.tp2)?.let { " · цел ${px(it, s.pair)}" } ?: ""),
                            color = dirColor(l.dir), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                        AccountRows(p, { chosenText = p.toggle(it) }, chips = false) { id, v -> if (i == 0) custom = custom + (id to v) else customB = customB + (id to v) }
                    }
                } else if (dir != 0) {
                    if (order) Text("Вид: $typeName", color = dirColor(dir), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                    else if (dirs.size == 1) Text(if (dir > 0) "Покупка" else "Продажба", color = dirColor(dir), fontWeight = FontWeight.SemiBold)
                    LevelsChips(mode) { m ->
                        // Нивата на стратегията: при нейния режим — всички, при смесения — стопът (целите остават въведените).
                        if (m != Levels.MINE) stop = field(draft?.stop, s.pair)
                        if (m == Levels.STRATEGY) { tp1 = field(draft?.tp1, s.pair); tp2 = field(draft?.tp2, s.pair) }
                        mode = m
                    }
                    Hint(modeHint(mode, state.settings.autoClose))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        NumberField(if (order) "Вход на поръчката" else "Цена на входа", entry, Modifier.weight(1f)) { entry = it }
                        NumberField("Стоп", stop, Modifier.weight(1f), enabled = mode == Levels.MINE) { stop = it }
                    }
                    if (quote != null && (order || s.status != "open")) Hint("Сега ${px(quote, s.pair)}" + (if (order) " — входът е нивото на поръчката, не текущата цена." else " — смени я с цената от брокера."))
                    if (wrongStop) Hint("Стопът е от грешната страна на входа.", Warn)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NumberField("Цел 1", tp1, Modifier.weight(1f), enabled = mode != Levels.STRATEGY) { tp1 = it }
                        NumberField("Цел 2", tp2, Modifier.weight(1f), enabled = mode != Levels.STRATEGY) { tp2 = it }
                    }
                    wrongTarget(e, dir, parse(tp1), parse(tp2))?.let { Hint(it, Warn) }
                    if (mode != Levels.STRATEGY && e != null && stopValue != null && !wrongStop) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Бърза цел:", fontSize = 12.sp, color = Muted, modifier = Modifier.align(Alignment.CenterVertically))
                        for (k in R_TARGETS) TextButton(onClick = { tp1 = field(rTarget(e, stopValue, dir, k), s.pair); tp2 = "" }) { Text("${Speech.r(k)}R", fontSize = 12.sp) }
                    }
                    // Колко може да спечели — с лота на първата сметка (основната) или въведения.
                    val lotsNow = pick.rows.firstOrNull()?.let { pick.lots(it) }
                    if (e != null && stopValue != null && !wrongStop) {
                        val perR = lotsNow?.let { Payoff.perR(s.pair, e, stopValue, it, pick.currency) { p -> state.prices.quotes[p]?.price } }
                        val half = if (mode == Levels.STRATEGY) Payoff.half(s) else 0.5
                        Payoff.line(s.pair, dir, e, stopValue, parse(tp1), parse(tp2), half, perR, pick.currency, vm.catalog.eval(s.strategy, s.pair), vm.catalog.chance(s.key))?.let { pay ->
                            Text("🎯 " + pay.text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    AccountRows(pick, { chosenText = pick.toggle(it) }) { id, v -> custom = custom + (id to v) }
                }
                if ((oco || dir != 0) && all.any { it.blocked }) Row(verticalAlignment = Alignment.CenterVertically) {
                    val pause = all.flatMap { it.guards.values }.filter { it.blocked }.all { it.newsOnly }
                    Checkbox(override, { override = it })
                    Hint((if (pause) "Сега е пауза за новина." else "Пазачът казва „не“.") +
                        (if (order) " Записвам само ако вече си я сложил при брокера" else " Записвам само ако вече си влязъл при брокера") +
                        " — остава отбелязана като извън правилата.", if (pause) Warn else Sell)
                }
                if (oco || dir != 0) {
                    OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Бележка (по желание)", fontSize = 12.sp) }, maxLines = 2)
                    Hint("Записва се само в телефона. Брокерът не се пипа — " + when {
                        order -> "поръчката, стопа и целта слагаш ти."
                        state.settings.autoClose -> "затварям я в дневника при стоп, цел или изход на стратегията и ти казвам какво да направиш там."
                        else -> "следя стопа, целите и стратегията и напомням; затваряш с „Затвори“."
                    })
                }
            }
        },
        confirm = {
            val outside = { p: Pick -> { id: String -> p.guards[id]?.blocked == true } }
            // „Следвай стратегията“ — само ако нивата са нейните. Смесено: стопът е нейният (полето не се пипа), целите — въведените.
            val levels = if (mode == Levels.STRATEGY && !MyTrades.sameAsSignal(s, dir, stopValue, parse(tp1), parse(tp2))) Levels.MINE else mode
            val ok = all.all { it.ready } && (all.none { it.blocked } || override)
            val many = if (pick.rows.size > 1) " в ${pick.rows.size}" else ""
            when {
                oco -> Button(onClick = { vm.placeOrders(s, picks.map { (l, p) -> l to p.entries(outside(p)) }, note, Levels.STRATEGY); onDismiss() }, enabled = ok) { Text("Запиши двете$many") }
                order -> Button(onClick = {
                    vm.placeOrders(s, listOf(OrderLeg(dir, type, e!!, stopValue, parse(tp1), parse(tp2)) to pick.entries(outside(pick))), note, levels)
                    onDismiss()
                }, enabled = dir != 0 && e != null && e > 0 && !wrongStop && ok) { Text("Запиши поръчката$many") }
                else -> Button(onClick = {
                    vm.enterTrades(s, dir, e!!, pick.entries(outside(pick)), stopValue, parse(tp1), parse(tp2), note, levels)
                    onDismiss()
                }, enabled = dir != 0 && e != null && e > 0 && !wrongStop && ok) { Text("Запиши$many") }
            }
        },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

/** Цел от грешната страна на входа (щеше да се „вземе“ веднага). null — целите са наред. */
internal fun wrongTarget(entry: Double?, dir: Int, tp1: Double?, tp2: Double?): String? {
    if (entry == null || dir == 0) return null
    val bad = listOfNotNull(tp1?.takeIf { (it - entry) * dir <= 0 }?.let { "цел 1" }, tp2?.takeIf { (it - entry) * dir <= 0 }?.let { "цел 2" })
    return if (bad.isEmpty()) null else bad.joinToString(" и ").replaceFirstChar { it.uppercase() } + (if (bad.size > 1) " са" else " е") + " от грешната страна на входа."
}

private const val NONE = "-"

/**
 * Сметките във формуляр за сделка — общото на „Влязох“ и „＋ Добави сделка“: избраните, пазачът за всяка и лотовете.
 * prefill — в полето е предложеният от пазача лот („Влязох“: влизаш сега по правилата); иначе лотът се въвежда (сделката вече е при брокера).
 */
internal class Pick(state: UiState, chosenText: String, private val custom: Map<String, String>, pair: String, dir: Int, entry: Double?, stop: Double?, val prefill: Boolean,
                    spec: ContractSpec? = null) {
    val accounts: List<PropAccount> = state.accounts.active
    val main: PropAccount? = state.accounts.main
    val chosen: Set<String> = chosenText.split(',').filter { it.isNotEmpty() }.toSet()
    private val selected = accounts.filter { it.id in chosen }
    val statuses: Map<String, PropStatus> = selected.associate { a -> a.id to Prop.status(a, state.trades, state.prices.quotes, state.now, state.settings.rules) }
    /** Пазачът за всяка избрана сметка; еднаквите сделки в няколко сметки (правилата на фирмите) — само истинските. */
    val guards: Map<String, GuardResult> = if (entry != null && dir != 0) selected.filter { !it.paper }.let { together ->
        selected.associate { a -> a.id to Prop.guard(statuses.getValue(a.id), pair, dir, entry, stop, state.now, state.calendar.events, state.prices.quotes, state.settings.newsGuardMinutes, together, state.trades, spec) }
    } else emptyMap()
    /** Лотът по правилата (при пауза за новина — този след нея). */
    fun suggested(id: String): Double? = guards[id]?.ruleLots?.takeIf { it > 0 }
    fun lots(id: String): Double? = if (id in custom) parse(custom.getValue(id)) else if (prefill) suggested(id) else null
    fun text(id: String): String = custom[id] ?: if (prefill) suggested(id)?.let { num(it) } ?: "" else ""
    val order: (String) -> Int = { id -> if (id == main?.id) -1 else accounts.indexOfFirst { it.id == id }.let { if (it < 0) 999 else it } }
    val rows: List<String> = if (accounts.isEmpty()) listOf(NONE) else chosen.filter { id -> id == NONE || accounts.any { it.id == id } }.sortedBy(order)
    val blocked: Boolean get() = guards.values.any { it.blocked }
    val ready: Boolean get() = rows.isNotEmpty() && rows.all { (lots(it) ?: 0.0) > 0 }
    /** Валутата на първата сметка (основната) — за „колко може да спечели“. */
    val currency: String get() = accounts.firstOrNull { it.id == rows.firstOrNull() }?.currency ?: main?.currency ?: "USD"
    /** Изборът след докосване на сметка. */
    fun toggle(id: String): String = (if (id in chosen) chosen - id else chosen + id).joinToString(",")
    /** Какво се записва за всяка сметка; outside — сделката е извън правилата (за „по правилата“ и „Пътят“). */
    fun entries(outside: (String) -> Boolean): List<Entered> =
        rows.map { id -> Entered(accounts.firstOrNull { it.id == id }, lots(id)!!, suggested(id), statuses[id]?.riskPct, outside(id)) }
}

/** Кои сметки: докосване избира или маха (и „Без сметка“). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountChips(p: Pick, onToggle: (String) -> Unit) {
    val accounts = p.accounts
    if (accounts.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (a in accounts.sortedBy { p.order(it.id) }) FilterChip(a.id in p.chosen, { onToggle(a.id) }, label = { Text((if (a.paper) "📝 " else "") + a.name, fontSize = 12.sp) })
        FilterChip(NONE in p.chosen, { onToggle(NONE) }, label = { Text("Без сметка", fontSize = 12.sp) })
    }
    if (accounts.isNotEmpty() && p.rows.isEmpty()) Hint("Избери сметка (или „Без сметка“).", Warn)
}

/** Избор на сметките (chips — изборът е тук, а не над двете поръчки) и лотът за всяка: какво предлага пазачът и какво пречи. */
@Composable
private fun AccountRows(p: Pick, onToggle: (String) -> Unit, chips: Boolean = true, onLots: (String, String) -> Unit) {
    val accounts = p.accounts
    if (chips) AccountChips(p, onToggle)
    for (id in p.rows) {
        val a = accounts.firstOrNull { it.id == id }
        val g = p.guards[id]
        val cur = a?.currency ?: "USD"
        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(a?.let { (if (it.paper) "📝 " else "") + it.name } ?: if (accounts.isEmpty()) "Лотове" else "Без сметка", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                NumberField("Лотове", p.text(id), Modifier.width(130.dp)) { v -> onLots(id, v) }
            }
            if (g != null) {
                g.sizing?.takeIf { !it.tooSmall && (!g.blocked || g.newsOnly) }?.let { z ->
                    Hint((if (p.prefill) "Предложено" else "По правилата") + " ${num(g.ruleLots)} лота · риск ${Prop.money(z.actualRisk, cur)} (до ${Prop.money(g.allowed, cur)} позволени)")
                }
                val l = p.lots(id)
                val s = p.suggested(id)
                if (l != null && s != null && l > s * 1.1 + 0.005) Hint("Лотът е над този по правилата — сделката ще се брои извън правилата.", Warn)
                for (i in g.issues) if (i.level == "stop") Hint((if (i.code == "news") "⏳ " else "⛔ ") + i.text, if (i.code == "news") Warn else Sell) else Hint(issueLine(i), issueColor(i))
                if (a?.paper == true) Hint("На хартия: следя я като истинска, но не влиза в истинските сметки и резултати.", Info)
            } else if (a == null) Hint(if (accounts.isEmpty()) "Добави сметка в „Сметки“ (лична, prop или на хартия) — тогава предлагам лота и пазя лимитите."
                else "Без сметка: въведи лота сам — лимитите и „Моите правила“ не се проверяват.", Muted)
        }
    }
}

/**
 * Лотът по правилата за една сметка — голям, с това как е сметнат (риск в пари и %, стоп в пипсове, стойност на пипса) и какво пречи.
 * showNews — да се каже ли паузата за новина (в „Колко да взема“ при сигнала тя вече е в изречението горе).
 */
@Composable
internal fun LotBlock(g: GuardResult, st: PropStatus, dir: Int, showNews: Boolean = true) {
    val stops = g.issues.filter { it.level == "stop" }
    val z = g.sizing?.takeIf { !it.tooSmall && (stops.isEmpty() || g.newsOnly) }
    if (g.newsOnly) { if (showNews) Hint("⏳ " + stops.first().text, Warn) }
    else stops.firstOrNull()?.let { Hint("⛔ " + it.text, Sell) }
    if (z != null) {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (g.newsOnly) "След новината: " else "") + "${if (dir > 0) "Купи" else "Продай"} ${num(z.lots)} лота", fontSize = 20.sp,
                fontWeight = FontWeight.Bold, color = dirColor(dir), modifier = Modifier.weight(1f, fill = false))
            Why("Как се смята лотът", Risk.WHY, Risk.WHY_EXAMPLE)
        }
        Hint("${(if (st.account.paper) "📝 " else "") + st.account.name}: ${Risk.explain(z, st.base)}")
        for (i in g.issues.filter { it.level != "stop" }) Hint(issueLine(i), issueColor(i))
    } else if (stops.isEmpty() && g.sizing == null) Hint(g.issues.firstOrNull { it.code == "contract" }?.text
        ?: "Не мога да сметна лота: липсва цена за превръщане в ${st.currency}. Натисни „Обнови“.", Warn)
}

/** Бележка на пазача (без „не“) с иконата ѝ: ✂ лотът е намален, ↓ закръглен, ½ наполовина, ⚠ внимание, ℹ за сведение. */
internal fun issueLine(i: GuardIssue): String = (if (Prop.lotNote(i)) Prop.noteIcon(i) else if (i.level == "warn") "⚠" else "ℹ") + " " + i.text

/** Цветът ѝ: намаленият лот и рискът наполовина — жълто като предупреждението; другото — бледо. */
// „Още един лимит“ (Prop.MORE) е бледо: лотът е по най-строгия (✂ в жълто).
internal fun issueColor(i: GuardIssue): Color = if (i.level == "warn" || i.code == Prop.CUT || i.code == Prop.HALF) Warn else Muted

/** „🧮 Колко лота?“: сметките (при няколко — избор) и лотът по правилата за всяка. ready — входът и стопът са въведени и верни. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalcRows(p: Pick, dir: Int, ready: Boolean, onToggle: (String) -> Unit) {
    val accounts = p.accounts
    if (accounts.isEmpty()) {
        Hint("Добави сметка в „Сметки“ (лична, prop или на хартия) — лотът се смята от размера ѝ и риска на сделка в „Моите правила“.", Warn)
        return
    }
    if (accounts.size > 1) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (a in accounts.sortedBy { p.order(it.id) }) FilterChip(a.id in p.chosen, { onToggle(a.id) }, label = { Text((if (a.paper) "📝 " else "") + a.name, fontSize = 12.sp) })
    }
    val rows = p.rows.filter { id -> accounts.any { it.id == id } }
    if (rows.isEmpty()) Hint("Избери сметка.", Warn)
    if (!ready) return
    for (id in rows) {
        val g = p.guards[id] ?: continue
        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            if (rows.size > 1) Text(accounts.first { it.id == id }.let { (if (it.paper) "📝 " else "") + it.name }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            LotBlock(g, p.statuses.getValue(id), dir)
        }
    }
}

/**
 * Договорът при брокера за индекс или петрол: размерът (от спецификацията на символа) и валутата на печалбата.
 * Без него — само пунктове (пипсове), без лот и пари: размерът е различен при всеки брокер, затова не го гадая.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContractBlock(inst: Instrument, size: String, currency: String, spec: ContractSpec?, many: Boolean, onSize: (String) -> Unit, onCurrency: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp).border(1.dp, (if (spec == null) Warn else Muted).copy(alpha = 0.45f), RoundedCornerShape(10.dp)).padding(8.dp)) {
        Text("Договорът при брокера", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        NumberField("Размер на договора (Contract size)", size, Modifier.fillMaxWidth()) { onSize(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Печалбата е в", fontSize = 12.sp, color = Muted, modifier = Modifier.align(Alignment.CenterVertically))
            for (c in listOf(inst.profit ?: "USD", "USD", "EUR", "GBP").distinct()) FilterChip(currency == c, { onCurrency(c) }, label = { Text(c, fontSize = 12.sp) })
        }
        if (spec != null) {
            // Петролът: колко барела е лотът и колко струва 1 пипс (0,01).
            val value = if (inst.kind == AssetKind.OIL) "${plain(spec.size)} барела = ${Prop.money(spec.size * inst.pip, spec.currency)} на пипс (0,01)"
                else "${Prop.money(spec.size * inst.pip, spec.currency)} на пункт"
            Text("1 лот = $value", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Info, modifier = Modifier.padding(top = 2.dp))
        } else Hint("Виж го в платформата: MT4/MT5 — десен бутон на символа → „Спецификация“ → „Размер на договора“; cTrader — „Lot size“. " +
            "Без него виждам само ${inst.units}, без лот и пари.", Warn)
        Hint("При брокерите е като ${inst.aliases}." + (if (many) " Един договор за всички сметки — ако брокерите ти се различават, смятай ги поотделно." else ""), Muted)
    }
}

/**
 * „＋ Добави сделка“ — сделка, която си отворил сам, без сигнал (или по сигнал, който вече го няма). Следи се като останалите:
 * в сметката и лимитите, със стоп и цели (затварям в дневника при тях), с известия и в историята.
 * Лотът се въвежда (сделката вече е при брокера); пазачът казва какво би предложил и какво пречи, но не спира записа —
 * при „не“ сделката се брои извън правилата. account — сметката, от чиято карта е отворен формулярът.
 *
 * calc — „🧮 Колко лота?“: същите полета, но преди сделката — казва лота по „Моите правила“ и лимитите и не записва нищо.
 * „Влязох — запиши“ минава към записа със същите нива и предложения лот в полето (можеш да го смениш, ако при брокера е друг).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManualTradeForm(state: UiState, vm: MainViewModel, account: String? = null, calc: Boolean = false, onDismiss: () -> Unit) {
    var calcMode by rememberSaveable { mutableStateOf(calc) }
    var pair by rememberSaveable { mutableStateOf("") }
    var dir by rememberSaveable { mutableStateOf(0) }
    val quote = state.prices.quotes[pair]
    var entry by rememberSaveable(pair) { mutableStateOf(field(quote?.price, pair)) }
    var stop by rememberSaveable(pair) { mutableStateOf("") }
    var tp1 by rememberSaveable(pair) { mutableStateOf("") }
    var tp2 by rememberSaveable(pair) { mutableStateOf("") }
    // В калкулатора „Без сметка“ няма смисъл (лотът е от сметката) — по подразбиране основната или първата.
    var chosenText by rememberSaveable { mutableStateOf(account ?: state.accounts.main?.id ?: (if (calc) state.accounts.active.firstOrNull()?.id else null) ?: NONE) }
    var custom by rememberSaveable { mutableStateOf(mapOf<String, String>()) }
    var note by rememberSaveable { mutableStateOf("") }
    // Кога си влязъл: ден (преди колко дни) и час по София; по подразбиране — сега.
    var ago by rememberSaveable { mutableStateOf(0) }
    var time by rememberSaveable { mutableStateOf(MarketTime.hm(state.now)) }
    val e = parse(entry)
    val stopValue = parse(stop)
    val t1 = parse(tp1)
    val t2 = parse(tp2)
    val wrongStop = e != null && stopValue != null && dir != 0 && (e - stopValue) * dir <= 0
    val badTarget = wrongTarget(e, dir, t1, t2)
    val openedAt = MarketTime.at(state.now, ago, time)
    val future = openedAt != null && openedAt > state.now + 59
    // Пауза за новина е за нов вход: сделка отпреди 15+ минути не е „извън правилата“ заради нея.
    val late = openedAt != null && openedAt < state.now - 900
    val inst = Instruments.get(pair)
    val name = inst?.name
    // Индекс или петрол: договорът при брокера (размер и валута на печалбата) — помни се последният за инструмента.
    val cfd = inst?.cfd == true
    val saved = state.settings.contract(pair)
    var size by rememberSaveable(pair) { mutableStateOf(saved?.size?.let(::plain) ?: "") }
    var specCur by rememberSaveable(pair) { mutableStateOf(saved?.currency ?: inst?.profit ?: "USD") }
    val spec = if (cfd) parse(size)?.takeIf { it > 0 }?.let { ContractSpec(it, specCur) }?.takeIf { it.valid } else null
    LaunchedEffect(pair, spec) { if (spec != null) { delay(800); vm.rememberContract(pair, spec) } }
    // От калкулатора в полето е предложеният лот (влизаш сега по правилата); при „＋ Добави сделка“ — въвеждаш го ти.
    val pick = Pick(state, chosenText, custom, pair, dir, e, stopValue, prefill = calc, spec = spec)
    fun outside(id: String) = pick.guards[id]?.let { g -> g.blocked && !(g.newsOnly && late) } == true
    var more by rememberSaveable { mutableStateOf(false) }
    // Избран инструмент: цената му (и курсът за превръщане в сметката) се тегли, ако я няма — с малко изчакване, ако още избираш.
    LaunchedEffect(pair) { if (pair.isNotEmpty()) { delay(1200); vm.watchPair(pair) } }
    // Цената дойде след избора — входът се попълва с нея (веднъж; после е твой).
    var filled by rememberSaveable(pair) { mutableStateOf(quote != null) }
    LaunchedEffect(pair, quote != null) {
        if (!filled && quote != null) { if (entry.isEmpty()) entry = field(quote.price, pair); filled = true }
    }
    val levelsOk = e != null && stopValue != null && !wrongStop
    InlineForm((if (calcMode) "🧮 Колко лота" else "＋ Сделка без сигнал") + (name?.let { " · $it" } ?: ""),
        content = {
            Column {
                Hint(if (calcMode) "Избери инструмента, посоката, входа и стопа — казвам колко лота по „Моите правила“ и лимитите на сметката. Нищо не се записва, докато не натиснеш „Влязох“."
                    else "За сделка, която си отворил сам. Следя я като останалите: в сметката и лимитите, със стоп и цели, с известия и в историята.")
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in Instruments.CORE) FilterChip(pair == i.key, { pair = i.key }, label = { Text(i.name, fontSize = 12.sp) })
                    // Останалите — скрити, докато не ги поискаш (избраният остава видим).
                    if (!more) for (i in OTHERS) if (pair == i.key) FilterChip(true, { }, label = { Text(i.name, fontSize = 12.sp) })
                    AssistChip({ more = !more }, label = { Text(if (more) "▴ По-малко" else "▾ Още: двойки, сребро, индекси, петрол", fontSize = 12.sp) })
                }
                if (more) for ((label, list) in OTHER_GROUPS) {
                    Text(label, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in list) FilterChip(pair == i.key, { pair = i.key }, label = { Text(i.name, fontSize = 12.sp) })
                    }
                }
                if (inst != null && cfd) Hint("${if (inst.title.contains(inst.name)) inst.title else "${inst.title} (${inst.name})"} е без сигнали — само за твои сделки и за лота. Цената идва само от OANDA и е малко различна от тази при брокера; " +
                    "сделката не я затварям сам — напомням при стопа и целите.", Muted)
                else if (inst?.synthetic == true) Hint("Сигнали за ${inst.name} идват само от стратегия по нея, която следиш. В тях цената ѝ е сметната от ${Crosses.recipe(inst.key)} " +
                    "и може да е с няколко пипса различна от тази при брокера. За твоята сделка истинската ѝ цена се тегли 24 часа след избора (и докато сделката е отворена).", Muted)
                else if (inst?.core == false) Hint("${inst.name} е без сигнали — само за твои сделки и за лота. Цената ${if (inst.metal) "му" else "ѝ"} се тегли 24 часа след избора (и докато сделката е отворена).", Muted)
                if (inst != null && cfd) ContractBlock(inst, size, specCur, spec, state.accounts.active.size > 1, { size = it }, { specCur = it })
                if (pair.isEmpty()) Hint("Избери инструмента.", Info)
                else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(dir > 0, { dir = 1 }, label = { Text(if (calcMode) "Купувам" else "Купих") })
                        FilterChip(dir < 0, { dir = -1 }, label = { Text(if (calcMode) "Продавам" else "Продадох") })
                    }
                    if (dir == 0) Hint(if (calcMode) "Купуваш или продаваш?" else "Купи или продаде?", Info)
                }
                if (pair.isNotEmpty() && dir != 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        NumberField(if (calcMode) "Вход" else "Цена на входа", entry, Modifier.weight(1f)) { entry = it }
                        NumberField("Стоп", stop, Modifier.weight(1f)) { stop = it }
                    }
                    if (quote != null) Hint(if (calcMode) "Сега ${px(quote.price, pair)} (${MarketTime.label(quote.time, state.now)}) — за пазарна поръчка остави текущата цена, за Limit или Stop поръчка въведи нейната."
                        else "Сега ${px(quote.price, pair)} (${MarketTime.label(quote.time, state.now)}) — входът е цената при брокера.")
                    else Hint(noQuote(state, inst, name ?: pair, calcMode), Info)
                    when {
                        wrongStop -> Hint("Стопът е от грешната страна на входа.", Warn)
                        stopValue == null && calcMode -> Hint("Въведи стопа — от него зависи лотът: по-далечен стоп — по-малко лотове за същия риск.", Info)
                        stopValue == null -> Hint("Без стоп рискът не е известен и не мога да кажа лота по правилата — въведи стопа (и го сложи при брокера). Без него сделката се брои извън правилата.", Warn)
                    }
                    // Калкулаторът: отговорът е лотът — веднага под входа и стопа.
                    if (calcMode) CalcRows(pick, dir, levelsOk) { chosenText = pick.toggle(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = if (calcMode) 6.dp else 0.dp)) {
                        NumberField(if (calcMode) "Цел 1 (по желание)" else "Цел 1", tp1, Modifier.weight(1f)) { tp1 = it }
                        NumberField("Цел 2 (по желание)", tp2, Modifier.weight(1f)) { tp2 = it }
                    }
                    badTarget?.let { Hint(it, Warn) }
                    if (levelsOk) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Бърза цел:", fontSize = 12.sp, color = Muted, modifier = Modifier.align(Alignment.CenterVertically))
                        for (k in R_TARGETS) TextButton(onClick = { tp1 = field(rTarget(e!!, stopValue!!, dir, k), pair); tp2 = "" }) { Text("${Speech.r(k)}R", fontSize = 12.sp) }
                    }
                    // Цената вече е отвъд стопа или целта — при следващата проверка ще се затвори (само при запис: в калкулатора входът може да е бъдеща поръчка).
                    val fresh = quote?.takeIf { state.now - it.time <= 3 * 3600 }?.price
                    if (!calcMode && fresh != null && state.settings.autoClose && !cfd && !wrongStop && badTarget == null) when {
                        stopValue != null && (fresh - stopValue) * dir <= 0 -> Hint("Цената сега (${px(fresh, pair)}) е отвъд стопа — ще затворя сделката веднага. Провери стопа.", Sell)
                        listOfNotNull(t1, t2).any { (fresh - it) * dir >= 0 } -> Hint("Цената сега (${px(fresh, pair)}) вече е отвъд целта — ще я взема веднага. Провери целите.", Warn)
                    }
                    if (!calcMode) {
                        Hint(modeHint(Levels.MINE, state.settings.autoClose, cfd))
                        // Кога си влязъл при брокера.
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                            Text("Влязох", fontSize = 13.sp, modifier = Modifier.padding(end = 4.dp))
                            TextButton(onClick = { if (ago < 30) ago++ }, enabled = ago < 30) { Text("‹") }
                            Text(MarketTime.dayAgo(state.now, ago), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            TextButton(onClick = { if (ago > 0) ago-- }, enabled = ago > 0) { Text("›") }
                            OutlinedTextField(time, { v -> time = v.filter { it.isDigit() || it == ':' || it == '.' }.take(5) }, Modifier.width(96.dp), singleLine = true,
                                label = { Text("Час", fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = openedAt == null || future)
                        }
                        if (openedAt == null) Hint("Часът е като 14:30.", Warn)
                        else if (future) Hint("Този час още не е дошъл.", Warn)
                        else if (late) Hint("Стопът и целите се следят от сега нататък — преди записа не ги проверявам (може да са били други).", Muted)
                    }
                    // Колко може да спечели — с лота на първата сметка.
                    val lotsNow = pick.rows.firstOrNull()?.let { pick.lots(it) }
                    if (levelsOk) {
                        val perR = lotsNow?.let { Payoff.perR(pair, e!!, stopValue!!, it, pick.currency, spec) { p -> state.prices.quotes[p]?.price } }
                        Payoff.line(pair, dir, e!!, stopValue!!, t1, t2, 0.5, perR, pick.currency, null, null)?.let { pay ->
                            Text("🎯 " + pay.text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    if (calcMode) Hint("Лотът е за въведения вход. Ако при брокера влезеш на друга цена или със стоп на друго място — смени ги тук. „Влязох“ записва сделката със същите нива и лот.", Muted)
                    else {
                        AccountRows(pick, { chosenText = pick.toggle(it) }) { id, v -> custom = custom + (id to v) }
                        if (pick.rows.any(::outside)) Hint("Пазачът казва „не“. Записвам я, защото вече е при брокера, но се брои извън правилата.", Sell)
                        else if (pick.blocked) Hint("Паузата за новината е за нов вход — сделката ти е отпреди нея и не се брои извън правилата.", Muted)
                        OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Бележка (по желание): защо влезе", fontSize = 12.sp) }, maxLines = 2)
                        Hint("Записва се само в телефона. " + (if (state.settings.autoClose && !cfd) "Затварям я в дневника при стоп или цел и ти казвам какво да направиш при брокера." else "Напомням при стопа и целите; затваряш с „Затвори“.") +
                            " Брокерът не се пипа.")
                    }
                }
            }
        },
        confirm = {
            if (calcMode) Button(onClick = {
                // Към записа: влизаш сега — часът е сегашният.
                calcMode = false; ago = 0; time = MarketTime.hm(state.now)
            }, enabled = pair.isNotEmpty() && dir != 0 && e != null && e > 0 && !wrongStop && badTarget == null) { Text("✅ Влязох — запиши") }
            else Button(onClick = {
                vm.addManualTrade(pair, dir, e!!, pick.entries(::outside), stopValue, t1, t2, openedAt!!, note, spec)
                onDismiss()
            }, enabled = pair.isNotEmpty() && dir != 0 && e != null && e > 0 && !wrongStop && badTarget == null && pick.ready && openedAt != null && !future) {
                Text(if (pick.rows.size > 1) "Запиши в ${pick.rows.size}" else "Запиши")
            }
        },
        dismiss = {
            if (calc && !calcMode) TextButton(onClick = { calcMode = true }) { Text("‹ Лот") }
            TextButton(onClick = onDismiss) { Text(if (calcMode) "Затвори" else "Отказ") }
        })
}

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
                    Text("Резултат: ${signed(r.pips, 1)} ${units(t.pair)}" + (r.money?.let { " · ${signed(it)} ${r.currency}" } ?: "") + (r.r?.let { " · ${signed(it)}R" } ?: ""),
                        color = if (r.pips >= 0) Buy else Sell, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                }
            }
        },
        confirm = { Button(onClick = { vm.closeTrade(t.id, minOf(l!!, t.lots), p!!, reason); onDismiss() }, enabled = p != null && p > 0 && l != null && l >= 0.01) { Text(if (part) "Затвори част" else "Затвори") } },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

/** „Стоп и цели“: „Следвай стратегията“, стоп по стратегията с мои цели или моите нива (с бърза цел в R), и лотът (поправка). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditTradeForm(t: MyTrade, signal: Signal?, vm: MainViewModel, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var mode by rememberSaveable(t.id + "f") { mutableStateOf(t.levels) }
    var stop by rememberSaveable(t.id) { mutableStateOf(field(t.stop, t.pair)) }
    var tp1 by rememberSaveable(t.id) { mutableStateOf(field(t.tp1, t.pair)) }
    var tp2 by rememberSaveable(t.id) { mutableStateOf(field(t.tp2, t.pair)) }
    var lots by rememberSaveable(t.id) { mutableStateOf(num(t.lots)) }
    val l = parse(lots)
    val canFollow = signal != null && signal.current
    // Индекс или петрол: договорът при брокера (ако е записана без него — тук се добавя и парите се смятат оттук нататък).
    // Записана без договор — предлага се запомненият за инструмента (от „🧮 Колко лота?“ или друга сделка); вижда се „1 лот = …“ преди „Запази“.
    val inst = Instruments.get(t.pair)
    val cfd = inst?.cfd == true
    val known = t.spec ?: vm.state.value.settings.contract(t.pair)
    var size by rememberSaveable(t.id + "cs") { mutableStateOf(known?.size?.let(::plain) ?: "") }
    var specCur by rememberSaveable(t.id + "cc") { mutableStateOf(known?.currency ?: inst?.profit ?: "USD") }
    val spec = if (cfd) parse(size)?.takeIf { it > 0 }?.let { ContractSpec(it, specCur) }?.takeIf { it.valid } else null
    InlineForm("Стоп и цели · ${t.pairName}",
        content = {
            Column {
                // Без стратегия за следване (сделка без сигнал или сигналът е приключил) — само моите нива, без избор.
                if (canFollow || t.follow || t.stopFollow) LevelsChips(mode) { mode = it }
                Hint(modeHint(mode, vm.state.value.settings.autoClose, cfd))
                if (mode == Levels.STRATEGY) {
                    Hint("Сега: стоп ${px(signal?.stop ?: t.stop, t.pair)} · цели ${px(signal?.tp1 ?: t.tp1, t.pair)} / ${px(signal?.tp2 ?: t.tp2, t.pair)}", Info)
                } else {
                    // Стопът на стратегията сега (докато е в сделката), иначе последният видян.
                    val model = signal?.stop?.takeIf { signal.status == "open" } ?: t.modelStop
                    val other = model?.takeIf { ms -> t.stop.let { it == null || abs(ms - it) > 1e-9 } }
                    if (mode == Levels.MIXED) {
                        // Смесено: стопът не се въвежда — следва стратегията; тук се сменят целите и лотът.
                        Hint("Стопът сега: ${px(t.stop, t.pair)}" + (other?.let { ms ->
                            "; на стратегията — ${px(ms, t.pair)}" + (if (t.stop == null || (ms - t.stop!!) * t.dir > 0)
                                " (по-близо: премествам го, когато преместването е поне ¼ от риска или стига входа)." else " (по-далеч: твоят остава).")
                        } ?: "."), Info)
                    } else {
                        other?.let { ms ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Hint("Стопът на стратегията: ${px(ms, t.pair)}", Info)
                                TextButton(onClick = { stop = field(ms, t.pair) }) { Text("Вземи го", fontSize = 12.sp) }
                            }
                        }
                        NumberField("Стоп", stop, Modifier.fillMaxWidth()) { stop = it }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NumberField("Цел 1", tp1, Modifier.weight(1f)) { tp1 = it }
                        NumberField("Цел 2", tp2, Modifier.weight(1f)) { tp2 = it }
                    }
                    wrongTarget(t.entry, t.dir, parse(tp1), parse(tp2))?.let { Hint(it, Warn) }
                    if (mode == Levels.MINE && t.stop == null && parse(stop) == null) Hint("Без стоп рискът не е известен — сложи стоп и при брокера.", Warn)
                    val s0 = t.risk?.let { t.entry - t.dir * it }
                    if (s0 != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Бърза цел:", fontSize = 12.sp, color = Muted, modifier = Modifier.align(Alignment.CenterVertically))
                        for (k in R_TARGETS) TextButton(onClick = { tp1 = field(rTarget(t.entry, s0, t.dir, k), t.pair); tp2 = "" }) { Text("${Speech.r(k)}R", fontSize = 12.sp) }
                    }
                    Hint("Новите нива важат от следващите 15 минути. Премести ги и при брокера.")
                }
                NumberField("Лотове (поправка)", lots, Modifier.fillMaxWidth()) { lots = it }
                Hint("Затворил си част? По-добре „Затвори“ с по-малко лотове — така частта остава в историята.")
                if (inst != null && cfd) ContractBlock(inst, size, specCur, spec, false, { size = it }, { specCur = it })
                TextButton(onClick = onDelete) { Text("Изтрий сделката (без история)", color = Sell, fontSize = 13.sp) }
            }
        },
        confirm = {
            // Смесено: стопът остава този в дневника (следва стратегията); сменят се целите и лотът.
            Button(onClick = { vm.editTrade(t.id, if (mode == Levels.MIXED) t.stop else parse(stop), parse(tp1), parse(tp2), l ?: t.lots, mode, spec); onDismiss() },
                enabled = l != null && l > 0) { Text("Запази") }
        },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

/** „📏 Цел 1 преди стопа: ~3 от 10 — по разстоянието…“ с „?“ — как се смята и защо не е предсказание. */
@Composable
internal fun ChanceLine(r: Chance.Reach, pair: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Text("📏 " + Chance.text(r, pair), fontSize = 13.sp, color = Info, lineHeight = 18.sp, modifier = Modifier.weight(1f))
        Why("Целта преди стопа", Chance.WHY, Chance.WHY_EXAMPLE)
    }
}

/**
 * Отворена моя сделка: горе — инструментът, посоката, лотът и резултатът сега; кутията „СЕГА“ — какво да направиш при брокера
 * (стоп и цел, преместване на стопа, преди новина, затваряне), с нивата (докосване копира числото) и бутона за стъпката.
 * Под нея — следващата новина и бутоните; подробностите (колко може да спечели, частите, как се следи) — в „Още“.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyTradeCard(t: MyTrade, state: UiState, vm: MainViewModel) {
    var closing by rememberSaveable(t.id + "c") { mutableStateOf(false) }
    var editing by rememberSaveable(t.id + "e") { mutableStateOf(false) }
    var deleting by rememberSaveable(t.id + "d") { mutableStateOf(false) }
    var more by rememberSaveable(t.id + "m") { mutableStateOf(false) }
    val quotes = { p: String -> state.prices.quotes[p]?.price }
    val quote = state.prices.quotes[t.pair]
    val pnl = quote?.let { q -> MyTrades.pnl(t, q.price, quotes) }
    val taken = t.fills.takeIf { f -> f.isNotEmpty() && f.all { it.money != null } }?.sumOf { it.money!! }
    val signal = state.run?.signals.orEmpty().firstOrNull { it.id == t.signalId }
    // Индекс или петрол — не се затваря сам (цената при брокера е различна): само напомняния.
    val auto = state.settings.autoClose && !t.held && !MyTrades.cfd(t)
    val now = pnl?.money?.let { it + (taken ?: 0.0) }
    val color = when { pnl == null -> Muted; (now ?: pnl.pips) >= 0 -> Buy; else -> Sell }
    val step = remember(t, signal, quote, state.calendar, state.cycle.moves, state.now / 60) {
        TradeGuide.forTrade(t, signal, quote, state.calendar.events, state.cycle.moves, state.now)
    }
    Panel(Modifier.animateContentSize(), border = dirColor(t.dir)) {
        // Горе: инструментът и печалбата сега; под тях — посоката и лотът, а вдясно пипсовете и R (за цялата позиция, с взетите части).
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.pairName, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (pnl != null) Text(now?.let { "${signed(it)} ${pnl.currency}" } ?: "${signed(pnl.pips, 1)} п.", color = color, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Tag((if (t.dir > 0) "▲ КУПИХ " else "▼ ПРОДАДОХ ") + num(t.lots) + " лота", dirColor(t.dir))
                if (t.paper) Tag("ХАРТИЯ", Muted)
            }
            if (pnl != null) Text("${signed(pnl.pips, 1)} ${units(t.pair)}" + (quote.let { MyTrades.totalR(t, it.price) }?.let { " · ${signed(it)}R" } ?: ""),
                color = color, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
        }
        Text((if (t.noSignal) "Без сигнал · записана на ръка" else "${t.strategyName} · ${t.tfLabel}") +
            (if (t.account != null) " · ${t.accountName.ifBlank { state.accounts.get(t.account)?.name ?: "сметка" }}" else ""),
            fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp))
        signal?.let { s -> StyleBadge(TradeGuide.style(s, state.run?.hold(s.key)), Modifier.padding(top = 6.dp)) }
        NowBox(step) {
            if (step.detail.isNotBlank()) NowText(step.detail)
            LevelsRow(t.pair, vm, listOf(Triple("Вход", t.entry, MaterialTheme.colorScheme.onSurface), Triple("Стоп", t.stop, Sell),
                Triple(if (t.tp2 != null && !t.firstDone) "Цел 1" else "Цел", t.tp1?.takeIf { !t.firstDone || t.tp2 == null }, Buy), Triple("Цел 2", t.tp2, Buy)))
            val ack = step.ack
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (step.act) {
                    TradeGuide.Act.DONE -> if (ack != null) Button(onClick = { vm.ackTrade(t.id, ack, TradeGuide.Act.DONE) }) { Text(if (step.tone > 0) "✅ Разбрах" else "✅ Направих го") }
                    TradeGuide.Act.BREAKEVEN -> if (ack != null) Button(onClick = { vm.ackTrade(t.id, ack, TradeGuide.Act.BREAKEVEN) }) { Text("✅ Преместих го") }
                    TradeGuide.Act.CLOSE -> {
                        Button(onClick = { closing = true; editing = false }) { Text("Затвори") }
                        if (ack != null) OutlinedButton(onClick = { vm.ackTrade(t.id, ack, TradeGuide.Act.DONE) }) { Text("Държа я") }
                    }
                    TradeGuide.Act.STOP -> Button(onClick = { editing = true; closing = false }) { Text("Въведи стопа") }
                    TradeGuide.Act.NONE -> {}
                }
            }
        }
        // Как я управлява стратегията (Версия 10): при „Следвай стратегията“ и „Стоп по стратегията“ — по нивата на модела, с текущия стоп.
        if (signal != null && !t.noSignal && (t.follow || t.stopFollow) && signal.status == "open") {
            val manage = remember(signal, t.entry, t.risk, state.now / 60) {
                val lv = Management.levels(signal)
                // Версия 11: ако моят вход е друг — и нивата от моя вход (📍).
                (Management.lines(signal, lv, state.now, vm.catalog.eval(signal.strategy, signal.pair)?.be1) + Management.mine(signal, lv, t.entry, t.risk))
                    .filter { t.follow || it.icon == "🛡" || it.icon == "💡" || it.icon == "📍" }
            }
            ManageBlock(manage, if (t.follow) "🧭 Как я управлява стратегията" else "🧭 Стопът по стратегията (целите са твои)")
        }
        // Следващата важна новина (до 12 ч.), ако не е вече в указанието горе.
        Impact.relevant(t.pair, state.calendar.events).filter { !it.tentative && it.time in state.now..(state.now + 12 * 3600) }.minByOrNull { it.time }
            ?.takeIf { e -> !step.detail.contains(e.titleBg.ifEmpty { e.title }) }?.let { e ->
                Text("📰 ${MarketTime.label(e.time, state.now)} · ${e.currency} ${e.titleBg.ifEmpty { e.title }} · ${TradeGuide.NEWS_LEAD} мин преди нея ще ти кажа какво да направиш",
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Warn, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
            }
        if (t.held) Hint("⏸ Върната отворена: не я затварям сама, докато не смениш стопа или целите (или „Следвай стратегията“). Напомнянията остават.", Warn)
        if (!auto && "sl" in t.alerts) Hint("⚠ Цената стигна стопа — ако брокерът я затвори, натисни „Затвори“.", Sell)
        Hint("Влязох ${MarketTime.label(t.openedAt, state.now)} на ${px(t.entry, t.pair)}" + (if (t.fills.isNotEmpty()) " с ${num(t.lots0)} лота" else "") +
            (quote?.let { " · сега ${px(it.price, t.pair)} (${MarketTime.label(it.time, state.now)})" } ?: " · няма текуща цена"), Muted)
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (step.act != TradeGuide.Act.CLOSE) OutlinedButton(onClick = { closing = !closing; editing = false }) { Text("Затвори") }
            OutlinedButton(onClick = { editing = !editing; closing = false }) { Text("Стоп и цели") }
            if (signal != null) OutlinedButton(onClick = { vm.chartFor(t) }) { Text("📈") }
            TextButton(onClick = { more = !more }) { Text(if (more) "Скрий ▴" else "Още ▾") }
        }
        if (closing) CloseTradeForm(t, state, vm) { closing = false }
        if (editing) EditTradeForm(t, signal, vm, onDelete = { editing = false; deleting = true }) { editing = false }
        if (more) TradeMore(t, state, vm, signal, quote?.price, auto)
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Да изтрия ли сделката?") },
        text = { Text("Изтриването не я записва в историята. Ако сделката е приключила, по-добре „Затвори“.") },
        confirmButton = { TextButton(onClick = { vm.deleteTrade(t.id); deleting = false }) { Text("Изтрий", color = Sell) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Отказ") } })
}

/** „Още“ при моя сделка: колко може да спечели, целта преди стопа, новината, взетите части, как се следи, стратегията, бележката, последното известие. */
@Composable
private fun TradeMore(t: MyTrade, state: UiState, vm: MainViewModel, signal: Signal?, price: Double?, auto: Boolean) {
    val quotes = { p: String -> state.prices.quotes[p]?.price }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).padding(10.dp)) {
        // Колко може да спечели — целият резултат при стопа и при целта (с вече взетите части).
        val half = if (t.follow) signal?.let { Payoff.half(it) } ?: 0.5 else 0.5
        Payoff.trade(t, half, Payoff.stats(vm.catalog.eval(t.strategy, t.pair)), quotes)?.let {
            Text("🎯 $it", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 18.sp)
        }
        // Целта преди стопа по разстоянието — мени се с цената; посоката не се гадае.
        price?.let { Chance.reach(t, it) }?.let { r -> ChanceLine(r, t.pair) }
        // Следващата важна новина: в полза или срещу сделката и колко обикновено мести инструмента.
        Impact.relevant(t.pair, state.calendar.events).filter { !it.tentative && it.time in state.now..(state.now + 12 * 3600) }.minByOrNull { it.time }?.let { e ->
            MyNews.before(e, listOf(t))?.lines?.firstOrNull()?.let { Hint("📰 " + it.removePrefix("${MyNews.MINE} "), MaterialTheme.colorScheme.onSurfaceVariant) }
            Chance.moveLine(Chance.find(state.cycle.moves, t.pair, e.currency), Chance.stopDistance(listOf(t), price))?.let { Hint(it) }
        }
        for (f in t.fills) Hint("✂ ${num(f.lots)} лота на ${px(f.price, t.pair)}" + (f.money?.let { " · ${signed(it)} ${t.currency}" } ?: "") +
            " · ${MyTrades.REASONS[f.reason] ?: f.reason}" + (if (f.auto) " · автоматично" else "") + " · ${MarketTime.label(f.time, state.now)}", Buy.takeIf { (f.money ?: 0.0) >= 0 } ?: Sell)
        // Как се следи.
        when {
            t.held -> {}
            auto -> Hint(when {
                t.follow -> "🧭 Следвам стратегията — местя стопа и затварям като нея и ти казвам какво да направиш при брокера."
                t.stopFollow -> "🧭 Стопът следва стратегията (само към по-малък риск), целите са твои — затварям в дневника при стопа или целта."
                else -> "🧭 Моите нива — затварям в дневника при стопа или целта."
            }, Info)
            MyTrades.cfd(t) -> Hint("🧭 ${t.pairName} не я затварям сам: цената при брокера е малко различна от тази на OANDA. Напомням при стопа и целите — затваряш с „Затвори“." +
                (t.spec?.let { " Договор: ${plain(it.size)} · печалба в ${it.currency}." }
                    ?: " Без договор: виждам ${if (Instruments.get(t.pair)?.kind == AssetKind.INDEX) "пунктовете" else "пипсовете"}, но не и парите — въведи го в „Стоп и цели“."), Muted)
            else -> Hint("Автоматичното затваряне е изключено (Настройки → Известия) — напомням, а затваряш с „Затвори“.", Muted)
        }
        if (!auto && "sl" !in t.alerts) {
            if ("tp2" in t.alerts) Hint("✓ Цената стигна цел 2.", Buy)
            else if ("tp1" in t.alerts) Hint("✓ Цената стигна цел 1" + when {
                t.follow -> " — стратегията обикновено мести стопа на входа."
                t.tp2 != null && !t.firstDone -> " — при две цели: затвори половината и премести стопа на входа."
                else -> "."
            }, Buy)
        }
        when {
            t.noSignal -> {}
            signal == null -> Hint(if (auto) "Стратегията вече не е в списъка — следя твоите стоп и цели." else "Сигналът вече не е в списъка — стопа и целите следиш сам.", Muted)
            signal.status == "closed" || signal.status == "cancelled" -> Hint("Стратегията излезе: ${Speech.reason(signal.reason)}" + (signal.r?.let { " · моделът ${signed(it)}R" } ?: "") + ".", Warn)
            signal.status == "open" && !(auto && t.follow) && signal.stop != null && t.stop.let { it != null && abs(signal.stop!! - it) > 1e-9 } ->
                Hint("Стратегията държи стопа на ${px(signal.stop, t.pair)} (твоят е ${px(t.stop, t.pair)})" +
                    (if (t.stopFollow && !t.held) { if ((signal.stop!! - t.stop!!) * t.dir > 0) " — местя го, щом преместването си струва." else " — по-далеч е, твоят остава." } else ".") , Info)
            signal.status == "open" -> Hint("Стратегията още е в сделката.", Muted)
            else -> Hint("Сигналът на стратегията още чака изпълнение" + (if (auto && t.follow) " — дотогава следя нивата на поръчката." else "."), Muted)
        }
        if (t.note.isNotBlank()) Hint("📝 ${t.note}")
        // Последното известие за тази сделка (💼) — докосване го прочита.
        state.cycle.log.firstOrNull { t.id in it.about }?.let { a ->
            val what = a.title.removePrefix("${MyNews.MINE} ").removePrefix("Твоята сделка · ").removePrefix("Сделка на хартия · ")
            Text("🔔 ${MarketTime.label(a.time, state.now)} · $what — ${a.body.lineSequence().first()}", fontSize = 12.sp, lineHeight = 16.sp, color = Info,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp).clickable { vm.speak(a.speech.ifBlank { a.title + ". " + a.body }) })
        }
    }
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

