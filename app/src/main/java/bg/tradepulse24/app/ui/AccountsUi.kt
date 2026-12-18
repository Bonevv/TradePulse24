package bg.tradepulse24.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.app.nowSeconds
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.Coach
import bg.tradepulse24.engine.MyRules
import bg.tradepulse24.engine.MyTrade
import bg.tradepulse24.engine.Prop
import bg.tradepulse24.engine.PropAccount
import bg.tradepulse24.engine.PropFirms
import bg.tradepulse24.engine.PropRules
import bg.tradepulse24.engine.PropStatus
import bg.tradepulse24.engine.Risk
import bg.tradepulse24.engine.Speech
import bg.tradepulse24.engine.TradeBook
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private fun m(v: Double?, cur: String) = Prop.money(v, cur)
private fun p(v: Double?) = Prop.pct(v)
private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private fun dateText(t: Long) = MarketTime.sofia(t).toLocalDate().format(DATE)

fun stateColor(state: String): Color = when (state) {
    "ok" -> Buy; "passed" -> Info; "warn", "paused" -> Warn; "danger", "breach" -> Sell; else -> Muted
}

fun stateText(state: String): String = when (state) {
    "ok" -> "В норма"; "passed" -> "Целта е постигната"; "warn" -> "Внимание"; "paused" -> "Пауза до утре"
    "danger" -> "Близо до лимит"; "breach" -> "Под дъното!"; else -> "Неактивна"
}

/** Малкото „?“ с обяснение и пример с числа. Само текст — без полета. */
@Composable
internal fun Why(title: String, text: String, example: String = "") {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 4.dp).size(22.dp).border(1.dp, Info.copy(alpha = 0.7f), CircleShape).clickable { open = true }, contentAlignment = Alignment.Center) {
        Text("?", color = Info, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, confirmButton = { TextButton(onClick = { open = false }) { Text("Разбрах") } },
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text(text, fontSize = 14.sp, lineHeight = 20.sp)
                if (example.isNotBlank()) {
                    Text("ПРИМЕР", color = Info, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
                    Text(example, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
        })
}

@Composable
private fun Big(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, fontSize = 11.sp, color = Muted, lineHeight = 14.sp)
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountsScreen(state: UiState, vm: MainViewModel) {
    val book = state.accounts
    val main = book.main
    // Основната първа: нейният лот е в изречението при сигнала.
    val active = book.active.sortedBy { if (it.id == main?.id) 0 else 1 }
    val inactive = book.accounts.filter { !it.active }
    val many = active.size > 1
    var adding by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf("prop") }
    // „Първи стъпки“ в „Сигнали“ отваря формуляра за избрания вид сметка.
    LaunchedEffect(state.addKind) { state.addKind?.let { kind = it; adding = true; vm.addShown() } }
    fun add(k: String) { kind = k; adding = true }
    LazyVerticalGrid(GridCells.Adaptive(380.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        fullLine("head") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Моите сметки", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Button(onClick = { if (adding) adding = false else add("prop") }) { Text(if (adding) "Затвори" else "＋ Добави") }
                }
                Hint("Брокерът не се пипа: балансът се смята от „Влязох“ и „Затвори“. Синхронизирай с платформата поне веднъж на ден — така комисионите и суаповете влизат в сметката." +
                    if (many) " ★ — основната сметка: нейният лот е в изречението при сигнала." else "")
            }
        }
        if (adding) fullLine("add") { AddAccountForm(state, vm, kind, { kind = it }) { adding = false } }
        fullLine("rules") { MyRulesPanel(state, vm) }
        if (book.accounts.isEmpty() && !adding) fullLine("empty") {
            Panel {
                Text("Още няма сметки", fontWeight = FontWeight.SemiBold)
                Hint("Добави сметката си — лична, prop (FTMO, The5%ers, FundedNext, FundingPips или друга) или „на хартия“ за упражнение без пари. Приложението ще:\n" +
                    "• казва с едно изречение при всеки сигнал какво да направиш и с колко лота;\n" +
                    "• показва колко още можеш да загубиш днес, ако всички стопове ударят;\n" +
                    "• спира те преди „Влязох“ при дневен стоп, новини, уикенд и лимитите на фирмата;\n" +
                    "• напомня за теглене, минимум дни, неактивност и скалиране.")
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { add("personal") }) { Text("Лична") }
                    OutlinedButton(onClick = { add("prop") }) { Text("Prop фирма") }
                    OutlinedButton(onClick = { add("paper") }) { Text("📝 На хартия") }
                }
            }
        }
        items(active, key = { "a-" + it.id }) { AccountCard(it, state, vm, main = it.id == main?.id, many = many) }
        val loose = state.trades.open.filter { it.account == null }
        if (loose.isNotEmpty()) fullLine("loose") {
            Panel {
                Text("Сделки без сметка · ${loose.size}", fontWeight = FontWeight.SemiBold)
                for ((cur, l) in loose.groupBy { it.currency }) for (e in Prop.exposure(l, state.prices.quotes, null).take(4)) Hint(Prop.exposureText(e, cur))
                Hint("За тях лимитите и „Моите правила“ не се проверяват. Следващия път избери сметка във „Влязох“ или „＋ Сделка“.", Muted)
            }
        }
        fullLine("path") { PathPanel(state) }
        val honest = Prop.honest(book.accounts)
        if (honest.isNotEmpty()) fullLine("honest") {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Честен баланс на prop сметките", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Why("Честен баланс", "Колко си платил за изпитания (такси, нулирания, добавки) срещу колко реално си получил: тегления и върнати такси. Печалбата в сметката на фирмата не е твоя, докато не я изтеглиш.",
                        "Две изпитания по 540 $ = 1 080 $ такси. Едно теглене 800 $ + върната такса 540 $ = 1 340 $. Нето: +260 $.")
                }
                for ((cur, h) in honest) {
                    Line("Платени такси", m(-h.fees, cur), Sell)
                    Line("Получени тегления", m(h.received, cur), Buy)
                    if (h.refunded > 0) Line("Върнати такси", m(h.refunded, cur), Buy)
                    Line("Нето", m(h.net, cur), if (h.net >= 0) Buy else Sell)
                }
            }
        }
        if (inactive.isNotEmpty()) {
            fullLine("h-old") { SectionTitle("Неактивни · ${inactive.size}") }
            items(inactive, key = { "i-" + it.id }) { a ->
                var deleting by rememberSaveable(a.id + "del") { mutableStateOf(false) }
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name, fontWeight = FontWeight.SemiBold)
                            Hint((if (a.status == "failed") "загубена" else "приключена") + " · " + (a.history.lastOrNull()?.let { dateText(it.at) } ?: "") +
                                if (a.prop) " · такса ${m(a.fee + a.extraFees, a.currency)} · получени ${m(a.payouts.sumOf { it.received } + a.refunded, a.currency)}" else "")
                        }
                        TextButton(onClick = { vm.reopenAccount(a.id) }) { Text("Активирай") }
                        TextButton(onClick = { deleting = true }) { Text("✕", color = Muted) }
                    }
                }
                if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Да изтрия ли „${a.name}“?") },
                    text = { Text("Сметката изчезва и от честния баланс. Сделките остават в „Моите сделки“.") },
                    confirmButton = { TextButton(onClick = { vm.deleteAccount(a.id); deleting = false }) { Text("Изтрий", color = Sell) } },
                    dismissButton = { TextButton(onClick = { deleting = false }) { Text("Отказ") } })
            }
        }
    }
}

// ——— Моите правила ———

/** „Риск 0,5% на сделка · спри след 2 губещи или при −1,5% за деня · …“ — правилата с думи. */
fun rulesText(r: MyRules, newsMinutes: Int): String {
    val day = listOfNotNull(r.dayLosses.takeIf { it > 0 }?.let { "след $it губещи" }, r.dayPct.takeIf { it > 0 }?.let { "при −${p(it)} за деня" })
    return listOfNotNull(
        "Риск ${p(r.riskPct)} на сделка",
        day.takeIf { it.isNotEmpty() }?.let { "спри " + it.joinToString(" или ") },
        r.weekPct.takeIf { it > 0 }?.let { "седмичен стоп −${p(it)}" },
        r.openPct.takeIf { it > 0 }?.let { "до ${p(it)} в отворени сделки" },
        r.currencyPct.takeIf { it > 0 }?.let { "до ${p(it)} в една валута" },
        r.drawdownPct.takeIf { it > 0 }?.let { "рискът наполовина при спад ${p(it)}" },
        if (r.needStop) "само със стоп" else "стопът не е задължителен",
        if (newsMinutes > 0) "пауза ±$newsMinutes мин около важни новини" else null,
    ).joinToString(" · ") + "."
}

/** „Моите правила“: рискът и стоповете — на едно място, за всички сметки. */
@Composable
fun MyRulesPanel(state: UiState, vm: MainViewModel) {
    val s = state.settings
    val own = state.accounts.active.filter { it.riskPct != null }
    var editing by rememberSaveable { mutableStateOf(false) }
    Panel(border = if (s.rulesChosen) null else Info) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("⚖️ Моите правила", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.width(6.dp))
            Pill(if (s.rulesChosen) MyRules.name(s.rules) else "не са избрани", if (s.rulesChosen) Info else Warn)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { editing = !editing }) { Text(if (editing) "Затвори" else "Промени") }
        }
        Text(rulesText(s.rules, s.newsGuardMinutes), fontSize = 13.sp, lineHeight = 18.sp)
        // Колко пълни сделки побират лимитите — само когато някой побира под 2 (тогава лотът често е намален); и при собствения риск на сметка
        // (лимитите са същите, а рискът на сделка — друг). Винаги — докато ги променяш и в „Защо?“ при сигнала.
        Prop.capacity(s.rules.riskPct, s.rules, tight = true).takeIf { it.isNotBlank() }?.let { Hint(it, Warn) }
        for ((r, names) in own.groupBy { it.riskPct!! }.filterKeys { kotlin.math.abs(it - s.rules.riskPct) > 1e-9 })
            Prop.capacity(r, s.rules, tight = true).takeIf { it.isNotBlank() }?.let { Hint(names.joinToString { a -> a.name } + ": " + it.replaceFirstChar { c -> c.lowercase() }, Warn) }
        Hint("Важат за всички сметки. Пазачът ги проверява преди „Влязох“ и намалява лота до най-близкия лимит; в prop сметка важи и правилото на фирмата — по-строгото.", Muted)
        if (own.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Hint("Собствен риск: " + own.joinToString { "${it.name} ${p(it.riskPct)}" }, Info) }
            TextButton(onClick = { vm.clearOwnRisk() }) { Text("Всички по правилата", fontSize = 12.sp) }
        }
        if (!s.rulesChosen && !editing) Hint("Избери „Начинаещ“ или „Опитен“ с „Промени“ (или от „Първи стъпки“ в „Сигнали“).", Warn)
        if (editing) RulesForm(s.rules, s.newsGuardMinutes, vm) { editing = false }
    }
}

private fun <T : Comparable<T>> opts(values: List<T>, current: T): List<T> = (values + current).distinct().sorted()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> RuleRow(label: String, values: List<T>, selected: T, text: (T) -> String, why: String, example: String = "", onSelect: (T) -> Unit) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Why(label, why, example)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (v in values) FilterChip(v == selected, { onSelect(v) }, label = { Text(text(v), fontSize = 12.sp) }) }
}

/** Редакторът на „Моите правила“: готовите (Начинаещ / Опитен) или свои числа; всяко с „?“ и пример. */
@Composable
private fun RulesForm(start: MyRules, startNews: Int, vm: MainViewModel, onDone: () -> Unit) {
    var risk by rememberSaveable { mutableStateOf(start.riskPct) }
    var losses by rememberSaveable { mutableStateOf(start.dayLosses) }
    var day by rememberSaveable { mutableStateOf(start.dayPct) }
    var week by rememberSaveable { mutableStateOf(start.weekPct) }
    var open by rememberSaveable { mutableStateOf(start.openPct) }
    var currency by rememberSaveable { mutableStateOf(start.currencyPct) }
    var dd by rememberSaveable { mutableStateOf(start.drawdownPct) }
    var needStop by rememberSaveable { mutableStateOf(start.needStop) }
    var news by rememberSaveable { mutableStateOf(startNews) }
    val edited = MyRules(risk, losses, day, week, open, currency, dd, needStop)
    fun use(r: MyRules) { risk = r.riskPct; losses = r.dayLosses; day = r.dayPct; week = r.weekPct; open = r.openPct; currency = r.currencyPct; dd = r.drawdownPct; needStop = r.needStop }
    fun off(v: Double, f: (Double) -> String) = if (v == 0.0) "без" else f(v)
    InlineForm("Промени правилата",
        content = {
            Column {
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(edited == MyRules.BEGINNER, { use(MyRules.BEGINNER) }, label = { Text("Начинаещ") })
                    FilterChip(edited == MyRules.EXPERIENCED, { use(MyRules.EXPERIENCED) }, label = { Text("Опитен") })
                }
                Hint("Начинаещ: риск 0,5% на сделка, спираш след 2 губещи или при −1,5% за деня, −4% за седмицата, само със стоп. Опитен: риск 1%, след 3 губещи или −3% за деня, −6% за седмицата. Или избери свои числа отдолу.")
                RuleRow("Риск на сделка", opts(listOf(0.25, 0.5, 1.0, 2.0), risk), risk, { p(it) },
                    "Колко губиш, ако стопът се удари. Лотът се смята така, че загубата до стопа да е точно толкова. При prop сметка — % от началния размер; при другите — от баланса. Професионалистите рядко рискуват над 1% на сделка: 10 загуби подред (случва се) при 2% са −18%, при 0,5% — около −5%.",
                    "Сметка 5 000 $, риск 0,5% = 25 $. Стоп 20 пипса на EUR/USD (1 пипс = 10 $ на 1 лот) → 25 ÷ 200 = 0,12 лота.") { risk = it }
                RuleRow("Спри след губещи сделки за деня", opts(listOf(0, 1, 2, 3, 4), losses), losses, { if (it == 0) "без" else "$it" },
                    "След толкова губещи сделки за деня пазачът казва „Не днес“ до утре. Един сигнал в няколко сметки се брои като една загуба. Лошият ден обикновено става по-лош, ако продължиш — особено с желание „да си върнеш“.",
                    "Правило 2: губиш сутрин на EUR/USD и следобед на златото → до края на деня изречението при сигналите е „Не днес“.") { losses = it }
                RuleRow("Дневен стоп", opts(listOf(0.0, 1.0, 1.5, 2.0, 3.0), day), day, { off(it) { v -> "−" + p(v) } },
                    "Ако за деня сметката е на минус толкова (затворените плюс отворените сделки), спираш до утре. Лотът на всяка нова сделка се намалява така, че дори всички отворени сделки да ударят стопа, да не минеш този стоп. При prop — % от размера; при другите — от баланса в началото на деня.",
                    "Сметка 5 000 $, стоп 1,5% = 75 $. Днес си на −50 $ → следващата сделка може да рискува най-много 25 $.") { day = it }
                RuleRow("Седмичен стоп", opts(listOf(0.0, 3.0, 4.0, 6.0, 8.0), week), week, { off(it) { v -> "−" + p(v) } },
                    "Същото за седмицата (от понеделник). Пази от седмица, в която всеки ден е „само малко“ на минус.",
                    "Сметка 5 000 $, стоп 4% = 200 $. До сряда си на −180 $ → рискът е до 20 $; при −200 $ — „Не тази седмица“ до понеделник.") { week = it }
                RuleRow("Общ риск в отворени сделки", opts(listOf(0.0, 1.5, 2.0, 3.0, 4.0), open), open, { off(it) { v -> "до " + p(v) } },
                    "Сборът от загубите, ако всички отворени сделки ударят стопа. Пази от много сделки наведнъж, които падат заедно — например при изненадваща новина.",
                    "Правило 2% при 5 000 $ = 100 $. Имаш 2 отворени сделки по 25 $ риск → следващата може до 50 $.") { open = it }
                RuleRow("Риск в една валута", opts(listOf(0.0, 1.0, 1.5, 2.0, 3.0), currency), currency, { off(it) { v -> "до " + p(v) } },
                    "Колко губиш, ако една валута (напр. USD) поскъпне или поевтинее спрямо всички. Покупка на EUR/USD и покупка на GBP/USD са почти една и съща сделка срещу долара.",
                    "Правило 1,5% при 5 000 $ = 75 $. Купил си EUR/USD с риск 50 $ → покупка на GBP/USD може да рискува до 25 $.") { currency = it }
                RuleRow("Рискът наполовина при спад от върха", opts(listOf(0.0, 5.0, 8.0, 10.0), dd), dd, { off(it) { v -> p(v) } },
                    "Ако сметката падне толкова под най-високия си баланс, рискът на сделка става наполовина. Пълният се връща, когато спадът намалее наполовина. Тегленията и ръчните поправки на баланса не се броят за спад.",
                    "Връх 10 000 $, правило 5%: под 9 500 $ рискът става наполовина (0,5% → 0,25%); над 9 750 $ отново е 0,5%.") { dd = it }
                RuleRow("Всяка сделка със стоп", listOf(true, false), needStop, { if (it) "задължително" else "само предупреждение" },
                    "Задължително: без стоп „Влязох“ казва „не“ и сделката се брои извън правилата. Само предупреждение: лотът се въвежда ръчно, защото без стоп не може да се сметне.") { needStop = it }
                RuleRow("Пауза около важни новини", opts(listOf(0, 5, 15, 30), news), news, { if (it == 0) "без" else "±$it мин" },
                    "Без нови сделки толкова минути преди и след важна (червена) новина за валутите на инструмента: тогава цената скача и стоповете се удрят случайно. Правилата на prop фирмите за новини се проверяват отделно.",
                    "Пауза ±15 мин, доклад за заетостта в САЩ в 15:30 → от 15:15 до 15:45 изречението при сигналите с USD е „Изчакай“.") { news = it }
                Prop.capacity(risk, edited).takeIf { it.isNotBlank() }?.let { Hint(it, Info) }
                Hint("Отделен риск за една сметка (напр. по-малко в prop) — „Още“ в картата ѝ.", Muted)
            }
        },
        confirm = { Button(onClick = { vm.saveRules(edited, news); onDone() }) { Text("Запази") } },
        dismiss = { TextButton(onClick = onDone) { Text("Отказ") } })
}

// ——— Пътят и резултатите ———

/** „Пътят“ (хартия → малко → нормално → професионално) и резултатите: по правилата ли търгуваш и ти срещу плана на стратегиите. */
@Composable
fun PathPanel(state: UiState) {
    val book = state.trades
    val path = remember(book, state.settings.rules) { Coach.path(book, state.settings.rules) }
    val step = Coach.current(path)
    var open by rememberSaveable { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🧭 Пътят · стъпка ${step.n} от ${path.size}: ${step.name}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = { open = !open }) { Text(if (open) "По-малко" else "Резултати") }
        }
        Hint(step.goal)
        if (step.need > 0) {
            Text(step.progress, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
            LinearProgressIndicator(progress = { (step.count.toFloat() / step.need).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 3.dp), color = Info,
                drawStopIndicator = {})
        }
        if (open) {
            Column(Modifier.padding(top = 8.dp)) {
                for (s in path) Hint((if (s.done) "✓ " else if (s.n == step.n) "● " else "○ ") + "${s.n}. ${s.name}" + when {
                    s.done -> ""
                    s.optional -> " — по избор при риск 1% („Опитен“)"
                    s.progress.isNotEmpty() -> " — ${s.progress}"
                    else -> ""
                }, if (s.done) Buy else if (s.n == step.n) MaterialTheme.colorScheme.onSurface else Muted)
                Hint("Пътят само насочва — нищо не се заключва. Изпълнена стъпка остава изпълнена.", Muted)
            }
            Results(book)
        }
    }
}

/** Резултатите: истинските отделно от хартията, по правилата, ти срещу плана, по стратегия и по инструмент. */
@Composable
private fun Results(book: TradeBook) {
    val real = remember(book) { Coach.decisions(book.closed.filter { !it.paper }) }
    val paper = remember(book) { Coach.decisions(book.closed.filter { it.paper }) }
    Text("Резултати", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
    if (real.isEmpty() && paper.isEmpty()) {
        Hint("Още няма затворени сделки. Отбелязвай „Влязох“ и „Затвори“ — тук ще видиш дали търгуваш по правилата и колко печелиш или губиш спрямо плана на стратегиите.")
        return
    }
    val list = real.ifEmpty { paper }
    val s = Coach.stats(list)
    Text((if (real.isEmpty()) "На хартия" else "Истински") + " · ${s.count} " + (if (s.count == 1) "сделка" else "сделки") + " (един сигнал в няколко сметки се брои веднъж)",
        fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
    Line("Печеливши", "${s.wins} (${s.winPct}%)")
    if (s.withR > 0) Line("Общо", Coach.signedR(s.r) + if (s.withR < s.count) " (за ${s.withR})" else "", if (s.r >= 0) Buy else Sell)
    if (s.withR < s.count) Hint("R (резултатът спрямо риска) се смята само за сделка със стоп: ${s.withR} от ${s.count}.", Muted)
    Line("По правилата", "${s.byRules} от ${s.count} (${s.rulesPct}%)", if (s.rulesPct >= 90) Buy else Warn)
    if (s.compared > 0) {
        Line("Ти · планът на стратегиите", "${Coach.signedR(s.you)} · ${Coach.signedR(s.plan)}" + if (s.compared < s.count) " (за ${s.compared})" else "", if (s.you >= s.plan - 0.5) Buy else Warn)
        val gap = s.you - s.plan
        if (gap <= -1) Hint("Изоставаш от плана с ${Speech.r(Math.round(-gap * 10) / 10.0)}R — най-често от ранно затваряне, отдалечен стоп или по-лош вход.", Warn)
        else if (gap >= 1) Hint("Изпреварваш плана с ${Speech.r(Math.round(gap * 10) / 10.0)}R.", Buy)
    }
    val broke = list.mapNotNull { Coach.broken(it) }.groupingBy { if (it.startsWith("лот ")) "по-голям лот" else it }.eachCount()
    if (broke.isNotEmpty()) Hint("Извън правилата: " + broke.entries.joinToString { "${it.key} ×${it.value}" }, Warn)
    for ((title, key) in listOf("По стратегия" to { t: MyTrade -> t.strategyName }, "По инструмент" to { t: MyTrade -> t.pairName })) {
        val by = Coach.by(list, key)
        if (by.size < 2) continue
        Text(title, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
        for ((name, x) in by.take(5)) Line("$name · ${x.count}", (if (x.withR > 0) Coach.signedR(x.r) else "—") + " · ${x.winPct}% печеливши",
            if (x.withR == 0) Muted else if (x.r >= 0) Buy else Sell)
    }
    if (s.count < 30) Hint("Под 30 сделки резултатът е още до голяма степен случаен — не сменяй стратегия или риск заради него.", Muted)
    if (real.isNotEmpty() && paper.isNotEmpty()) Coach.stats(paper).let { x -> Hint("На хартия: ${x.count} · печеливши ${x.winPct}% · ${Coach.signedR(x.r)} · по правилата ${x.rulesPct}%", Muted) }
}

/** Таблото на една сметка: колко остава днес и общо, риск на сделка, цел, дни, теглене, скалиране, риск по валута. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountCard(a: PropAccount, state: UiState, vm: MainViewModel, main: Boolean = false, many: Boolean = false) {
    val my = state.settings.rules
    val st = remember(a, state.trades, state.prices, state.now / 60, my) { Prop.status(a, state.trades, state.prices.quotes, state.now, my) }
    val cur = a.currency
    val r = a.rules
    var page by rememberSaveable(a.id + "p") { mutableStateOf("") }
    var confirmPass by rememberSaveable(a.id + "cp") { mutableStateOf(false) }
    fun toggle(name: String) { page = if (page == name) "" else name }
    Panel(border = stateColor(st.state)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (main && many) "★ " else "") + a.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
            Pill(stateText(st.state), stateColor(st.state))
        }
        // Вид · размер (prop) или начален баланс; „Лична сметка“ не се повтаря, ако това е и името.
        Hint(listOfNotNull(r?.let { "${it.firmName} · ${it.name}" } ?: if (a.paper) "📝 На хартия — без истински пари" else "Лична сметка".takeIf { it != a.name },
            if (a.prop) m(a.size, cur) else "начален баланс ${m(a.size, cur)}",
            a.stageName().takeIf { a.prop }, a.platform.takeIf { it.isNotBlank() }).joinToString(" · "))
        for (n in st.notes.take(2)) Hint(n, if (st.state == "breach") Sell else Warn)
        st.personalStop?.let { Hint("✋ ${it.text}", Warn) }

        val dayBase = if (a.prop) a.size else st.dayStartBalance
        if (st.dailySafe != null || st.maxSafe != null || st.weekSafe != null) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                st.dailySafe?.let {
                    val ref = if (st.dailyMine) dayBase * my.dayPct / 100 else st.dailyLimit ?: 0.0
                    Big(if (st.dailyMine) "До дневния ти стоп" else "Днес можеш да загубиш още", m(maxOf(0.0, it), cur), if (it <= 0) Sell else if (it < ref * 0.3) Warn else Buy, Modifier.weight(1f))
                }
                st.maxSafe?.let { Big("Общо до дъното", m(maxOf(0.0, it), cur), if (it <= 0) Sell else Buy, Modifier.weight(1f)) }
                    ?: st.weekSafe?.let { Big("До седмичния ти стоп", m(maxOf(0.0, it), cur), if (it <= 0) Sell else Buy, Modifier.weight(1f)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Hint((if (a.prop) "С резерв ${p(a.bufferPct)} от лимитите на фирмата и ако" else "Ако") + " всички отворени сделки ударят стоп." + if (st.dailyApprox) " Дневното дъно е приблизително." else "", Muted)
                }
                // Примерът е с числата на сметката и се събира: стоп − затворените днес − загубата, ако отворените ударят стопа.
                // (Когато фирмата мери от най-високото ниво за деня, сборът е друг — тогава само „Остават“.)
                fun sm(v: Double) = (if (v > 0.005) "+" else "") + m(v, cur)
                val closedToday = st.balance - st.dayStartBalance
                val atStops = st.afterStops - st.balance
                fun today(start: Double) = if (st.dailySafe?.let { kotlin.math.abs(it - (start + closedToday + atStops)) < 1.0 } == true)
                    "Днес затворени: ${sm(closedToday)}; ако отворените ударят стопа: ${sm(atStops)}. Остават ${m(st.dailySafe, cur)}." else "Остават ${m(st.dailySafe, cur)}."
                if (a.prop) Why("Колко мога да загубя", "Колко още може да падне сметката, преди да стигнеш по-близкото от двете: дневния лимит на фирмата (минус резерв ${p(a.bufferPct)} за спреда, комисионите и плъзгането) и дневния ти стоп от „Моите правила“ (−${p(my.dayPct)} от размера). Отворените сделки се смятат, все едно са ударили стопа. „Общо до дъното“ — същото за максималната загуба.",
                    st.dailyLimit?.let { lim ->
                        val mine = a.size * my.dayPct / 100
                        val firm = lim * (1 - a.bufferPct / 100)
                        (if (st.dailyMine) "Дневният ти стоп ${m(mine, cur)} е по-близо от лимита на фирмата (${m(lim, cur)}, с резерв ${m(firm, cur)}). "
                            else "Лимитът на фирмата ${m(lim, cur)} с резерв ${p(a.bufferPct)} е ${m(firm, cur)}" + (if (my.dayPct > 0) " — по-близо от дневния ти стоп (${m(mine, cur)}). " else ". ")) +
                            today(if (st.dailyMine) mine else firm)
                    } ?: "")
                else Why("Колко мога да загубя", "Колко още може да падне сметката днес до дневния ти стоп от „Моите правила“ (−${p(my.dayPct)} от баланса в началото на деня), ако всички отворени сделки ударят стопа. Вдясно — същото за седмицата (−${p(my.weekPct)} от баланса в понеделник).",
                    "Баланс в началото на деня ${m(st.dayStartBalance, cur)}, стоп −${p(my.dayPct)} = ${m(st.dayStartBalance * my.dayPct / 100, cur)}. " + today(st.dayStartBalance * my.dayPct / 100))
            }
        }
        val base = if (a.prop) a.size else st.balance
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Риск на сделка: ${m(base * st.riskPct / 100, cur)} (${p(st.riskPct)})", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (st.halved) Warn else MaterialTheme.colorScheme.onSurface)
            Text(if (a.riskPct != null) " · собствен за сметката" else " · по правилата", fontSize = 12.sp, color = Muted)
        }
        if (st.halved) Hint("Наполовина: сметката е ${p(st.drawdownPct)} под върха ${m(st.peak, cur)}. Пълният риск се връща при спад до ${p(my.drawdownPct / 2)}.", Warn)
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Баланс", m(st.balance, cur), width = 110.dp)
            Stat("Equity", st.equity?.let { m(it, cur) } ?: "—", width = 110.dp)
            Stat("Днес", m(st.today, cur), if (st.today >= 0) Buy else Sell, width = 100.dp)
            Stat("Седмица", m(st.week, cur), if (st.week >= 0) Buy else Sell, width = 110.dp)
            Stat("Отворен риск", m(st.openRisk, cur), if (st.openRisk > 0) Warn else MaterialTheme.colorScheme.onSurface, width = 110.dp)
        }
        if (st.dailyFloor != null && a.prop) Hint("Дневно дъно ${m(st.dailyFloor, cur)}" + (if (st.dailyFloorManual) " (от таблото)" else "") + " · нулиране ${MarketTime.label(st.resetAt, state.now)}" +
            (st.maxFloor?.let { " · максимално дъно ${m(it, cur)}" } ?: ""))

        st.target?.let { target ->
            val progress = (st.profit / target).coerceIn(0.0, 1.0).toFloat()
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Цел ${p(r?.target(a.stage))}: ${m(st.profit, cur)} от ${m(target, cur)}", fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text("${(progress * 100).toInt()}%", fontSize = 13.sp, color = if (progress >= 1f) Buy else Muted)
            }
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 3.dp), color = if (progress >= 1f) Buy else Info)
        }
        if (st.minDays > 0) Hint("${if (r?.minDaysKind == "profit") "Печеливши дни (≥ ${p(r.profitDayPct)})" else "Търговски дни"}: ${st.days} от ${st.minDays}", if (st.days >= st.minDays) Buy else Muted)
        st.consistency?.let { c ->
            if (c.total > 0 || c.best > 0) Hint("Постоянство: най-добрият ден ${p((c.ratio ?: 1.0) * 100)} от печалбата (до ${p(c.pct)})" + if (!c.ok) " — нужни общо ${m(c.required, cur)}" else " ✓", if (c.ok) Buy else Warn)
        }
        st.payout?.let { po ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (po.ready) "💸 Може да теглиш ~${m(po.amount, cur)}" else "💸 Теглене" + (po.dueAt?.let { ": от ${MarketTime.label(it, state.now)}" } ?: ""), fontSize = 13.sp,
                    fontWeight = FontWeight.Medium, color = if (po.ready) Buy else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                Text("${po.option.name} · ${p(po.split)}", fontSize = 11.sp, color = Muted)
            }
            // Датата вече е в заглавието — не я повтаряй като условие.
            if (!po.ready) for (x in po.missing.filter { po.dueAt == null || !it.startsWith("От ") }.take(3)) Hint("• $x")
            else Hint("Тегли редовно — печалбата в сметката на фирмата още не е твоя.")
        }
        st.scaling?.let { sc ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("📈 Път към скалиране", fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (sc.eligible) Pill("готово", Buy)
            }
            for ((label, done) in sc.steps) Hint((if (done) "✓ " else "○ ") + label, if (done) Buy else Muted)
            sc.nextSize?.let { Hint("Следващ размер: ${m(it, cur)}" + (sc.split?.let { s -> " · дял ${p(s)}" } ?: "")) }
        }
        st.inactiveAt?.let { at ->
            val days = ((at - state.now) / 86_400).toInt()
            Hint("Неактивност: нова сделка до ${MarketTime.label(at, state.now)} ($days дни)", if (days <= 5) Warn else Muted)
        }
        val mine = state.trades.open.filter { it.account == a.id && it.paper == a.paper }
        if (mine.isNotEmpty()) {
            Text("Риск по валута, ако всички ударят стоп", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
            val warnAt = my.currencyPct.takeIf { it > 0 } ?: ((r?.daily(a.size) ?: 2.0) * 0.6)
            for (e in Prop.exposure(mine, state.prices.quotes, base).take(3)) Hint(Prop.exposureText(e, cur), if (maxOf(e.risesPct ?: 0.0, e.fallsPct ?: 0.0) >= warnAt) Warn else MaterialTheme.colorScheme.onSurfaceVariant)
        }

        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { toggle("calc") }) { Text("🧮 Лот") }
            OutlinedButton(onClick = { toggle("trade") }) { Text("＋ Сделка") }
            if (r != null) OutlinedButton(onClick = { toggle("rules") }) { Text("📋 Правила") }
            if (!a.paper) OutlinedButton(onClick = { toggle("sync") }) { Text("🔄 Синхронизирай") }
            if (r != null && !a.funded) Button(onClick = { confirmPass = true }) { Text("✅ Минах фаза") }
            if (r != null && a.funded) OutlinedButton(onClick = { toggle("payout") }) { Text("💸 Теглене") }
            if (r != null && a.funded && r.scaling.kind != "none") OutlinedButton(onClick = { toggle("scale") }) { Text("📈 Скалирах") }
            if (many && !main) TextButton(onClick = { vm.setMain(a.id) }) { Text("☆ Основна") }
            TextButton(onClick = { toggle("more") }) { Text("⋯ Още") }
        }
        when (page) {
            "calc" -> ManualTradeForm(state, vm, account = a.id, calc = true) { page = "" }
            "trade" -> ManualTradeForm(state, vm, account = a.id) { page = "" }
            "rules" -> RulesView(a, st, state, vm)
            "sync" -> SyncForm(a, st, vm) { page = "" }
            "payout" -> PayoutForm(a, st, vm) { page = "" }
            "scale" -> ScaleForm(a, st, vm) { page = "" }
            "more" -> MoreForm(a, my, vm) { page = "" }
        }
    }
    if (confirmPass) AlertDialog(onDismissRequest = { confirmPass = false },
        title = { Text("Мина ли фазата?") },
        text = { Text(if (a.stage >= (r?.phases ?: 1)) "Сметката става финансирана. Балансът започва отначало от ${m(a.size, cur)}; правилата за новини и уикенд на финансираната сметка влизат в сила." else "Започва фаза ${a.stage + 1}. Балансът започва отначало от ${m(a.size, cur)}.") },
        confirmButton = { TextButton(onClick = { vm.passPhase(a.id); confirmPass = false }) { Text("Да, минах") } },
        dismissButton = { TextButton(onClick = { confirmPass = false }) { Text("Отказ") } })
}

@Composable
private fun SyncForm(a: PropAccount, st: PropStatus, vm: MainViewModel, onDone: () -> Unit) {
    var balance by rememberSaveable(a.id + "sb") { mutableStateOf("") }
    var floor by rememberSaveable(a.id + "sf") { mutableStateOf(st.dailyFloorManual.takeIf { it }?.let { num(st.dailyFloor) } ?: "") }
    val b = parse(balance)
    val f = parse(floor)
    InlineForm("Синхронизирай с платформата",
        content = {
            Column {
                Hint("Сметнатият баланс е ${m(st.balance, a.currency)}. Въведи баланса от платформата (Balance, без отворените сделки) — разликата се записва като поправка.")
                NumberField("Баланс от платформата", balance, Modifier.fillMaxWidth()) { balance = it }
                if (b != null) Hint("Поправка: ${m(b - st.balance, a.currency)}", if (kotlin.math.abs(b - st.balance) > a.size * 0.002) Warn else Muted)
                if (a.prop) {
                    NumberField("Днешно дъно от таблото на фирмата (по желание)", floor, Modifier.fillMaxWidth()) { floor = it }
                    Hint("Ако таблото на фирмата показва дневното дъно (или „оставаща дневна загуба“ — тогава дъно = equity − остатъка), въведи го: днешните сметки стават точни.")
                }
            }
        },
        confirm = {
            Button(onClick = {
                if (b != null) vm.syncAccount(a.id, b)
                if (a.prop && (f != null || (floor.isBlank() && st.dailyFloorManual))) vm.setDayFloor(a.id, f)
                onDone()
            }, enabled = b != null || f != null || (floor.isBlank() && st.dailyFloorManual)) { Text("Запази") }
        },
        dismiss = { TextButton(onClick = onDone) { Text("Отказ") } })
}

@Composable
private fun PayoutForm(a: PropAccount, st: PropStatus, vm: MainViewModel, onDone: () -> Unit) {
    val po = st.payout
    var gross by rememberSaveable(a.id + "pg") { mutableStateOf(po?.gross?.takeIf { it > 0 }?.let { num(it) } ?: "") }
    var received by rememberSaveable(a.id + "pr") { mutableStateOf(po?.amount?.takeIf { it > 0 }?.let { num(it) } ?: "") }
    val g = parse(gross); val rc = parse(received)
    InlineForm("Теглене",
        content = {
            Column {
                Hint("Колко махна фирмата от сметката (печалбата) и колко получи ти (след дела ${p(po?.split)}" + (po?.let { if (it.min > 0) ", минимум ${m(it.min, a.currency)}" else "" } ?: "") + ").")
                NumberField("Махнато от сметката", gross, Modifier.fillMaxWidth()) { gross = it }
                NumberField("Получено от мен", received, Modifier.fillMaxWidth()) { received = it }
                a.rules?.refund?.takeIf { it.isNotBlank() && a.refunded == 0.0 && a.payouts.isEmpty() }?.let { Hint("Такса: $it Ако е върната, въведи я в „Още“.", Info) }
            }
        },
        confirm = { Button(onClick = { vm.payout(a.id, g!!, rc!!); onDone() }, enabled = g != null && g > 0 && rc != null && rc >= 0) { Text("Запиши") } },
        dismiss = { TextButton(onClick = onDone) { Text("Отказ") } })
}

@Composable
private fun ScaleForm(a: PropAccount, st: PropStatus, vm: MainViewModel, onDone: () -> Unit) {
    var size by rememberSaveable(a.id + "ss") { mutableStateOf(st.scaling?.nextSize?.let { num(it, 0) } ?: "") }
    val s = parse(size)
    InlineForm("Скалиране",
        content = {
            Column {
                st.scaling?.let { Hint(it.text) }
                NumberField("Новият размер на сметката", size, Modifier.fillMaxWidth()) { size = it }
                Hint("Сметката започва нов цикъл от новия размер; лимитите и лотовете се смятат наново. Синхронизирай баланса след това.")
            }
        },
        confirm = { Button(onClick = { vm.scaleAccount(a, s!!); onDone() }, enabled = s != null && s > 0) { Text("Запиши") } },
        dismiss = { TextButton(onClick = onDone) { Text("Отказ") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoreForm(a: PropAccount, my: MyRules, vm: MainViewModel, onDone: () -> Unit) {
    var name by rememberSaveable(a.id + "mn") { mutableStateOf(a.name) }
    var risk by rememberSaveable(a.id + "mr") { mutableStateOf(a.riskPct) }
    var buffer by rememberSaveable(a.id + "mb") { mutableStateOf(a.bufferPct) }
    var fee by rememberSaveable(a.id + "mf") { mutableStateOf(num(a.fee)) }
    var extra by rememberSaveable(a.id + "mx") { mutableStateOf(num(a.extraFees)) }
    var refunded by rememberSaveable(a.id + "mrf") { mutableStateOf(num(a.refunded)) }
    var option by rememberSaveable(a.id + "mo") { mutableStateOf(a.payoutOption) }
    var platform by rememberSaveable(a.id + "mp") { mutableStateOf(a.platform) }
    var ask by rememberSaveable(a.id + "ma") { mutableStateOf("") }
    val risks = listOf(null, 0.25, 0.5, 1.0, 2.0).let { l -> if (a.riskPct == null || a.riskPct in l) l else l + a.riskPct }
    InlineForm("Настройки на сметката",
        content = {
            Column {
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Име", fontSize = 12.sp) })
                ChipRow("Риск на сделка", risks, risk, { if (it == null) "по правилата (${p(my.riskPct)})" else p(it) }) { risk = it }
                Hint("„По правилата“ — от „Моите правила“; число — само за тази сметка (напр. по-малко в prop сметка). Дневният и седмичният стоп са общи.", Muted)
                if (a.prop) ChipRow("Резерв от лимитите на фирмата", listOf(10.0, 15.0, 20.0, 30.0), buffer, { p(it) }) { buffer = it }
                a.rules?.payoutOptions?.takeIf { it.size > 1 }?.let { opts ->
                    Text("Начин на теглене", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (o in opts) FilterChip(option == o.id, { option = o.id }, label = { Text("${o.name} · ${p(o.split)}", fontSize = 12.sp) }) }
                }
                if (a.prop) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumberField("Такса", fee, Modifier.weight(1f)) { fee = it }
                    NumberField("Други такси", extra, Modifier.weight(1f)) { extra = it }
                    NumberField("Върнати", refunded, Modifier.weight(1f)) { refunded = it }
                }
                if (!a.paper) OutlinedTextField(platform, { platform = it.take(30) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Платформа (MT5, cTrader…)", fontSize = 12.sp) })
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (a.prop) TextButton(onClick = { ask = "fail" }) { Text("Загубих сметката", color = Sell) }
                    TextButton(onClick = { ask = "close" }) { Text("Приключи") }
                    TextButton(onClick = { ask = "delete" }) { Text("Изтрий", color = Muted) }
                }
                if (a.history.isNotEmpty()) {
                    Text("История", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
                    for (h in a.history.takeLast(6).reversed()) Hint("${dateText(h.at)} · ${h.text}")
                }
            }
        },
        confirm = {
            Button(onClick = {
                vm.saveAccount(a.copy(name = name.ifBlank { a.name }, riskPct = risk, bufferPct = buffer, fee = parse(fee) ?: a.fee,
                    extraFees = parse(extra) ?: a.extraFees, refunded = parse(refunded) ?: a.refunded, payoutOption = option, platform = platform.trim()))
                onDone()
            }) { Text("Запази") }
        },
        dismiss = { TextButton(onClick = onDone) { Text("Отказ") } })
    if (ask.isNotEmpty()) AlertDialog(onDismissRequest = { ask = "" },
        title = { Text(when (ask) { "fail" -> "Загуби ли сметката?"; "close" -> "Да приключа ли сметката?"; else -> "Да изтрия ли сметката?" }) },
        text = { Text(when (ask) { "fail" -> "Сметката става неактивна и остава в честния баланс като загубена такса."; "close" -> "Сметката става неактивна (напр. след като си изтеглил и не я ползваш)."; else -> "Изтриването я маха и от честния баланс. Сделките остават в „Моите сделки“." }) },
        confirmButton = { TextButton(onClick = { when (ask) { "fail" -> vm.failAccount(a.id); "close" -> vm.closeAccount(a.id); else -> vm.deleteAccount(a.id) }; ask = ""; onDone() }) { Text("Да", color = Sell) } },
        dismissButton = { TextButton(onClick = { ask = "" }) { Text("Отказ") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(label: String, values: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    Text(label, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (v in values) FilterChip(v == selected, { onSelect(v) }, label = { Text(text(v), fontSize = 12.sp) }) }
}

// ——— Правила ———

@Composable
private fun RuleLine(label: String, value: String, title: String, why: String, example: String = "", color: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Muted, fontSize = 13.sp, modifier = Modifier.width(118.dp))
        Text(value, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), lineHeight = 17.sp)
        Why(title, why, example)
    }
}

/** „Правила“ на сметката: всяко правило с „?“ — обяснение и пример с числата на сметката. */
@Composable
fun RulesView(a: PropAccount, st: PropStatus, state: UiState, vm: MainViewModel) {
    val r = a.rules ?: return
    val cur = a.currency
    val size = a.size
    val uri = LocalUriHandler.current
    var editing by rememberSaveable(a.id + "re") { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("${r.firmName} · ${r.name}", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
        Hint("Правилата към ${r.asOf.ifBlank { "въведени ръчно" }} · проверени от теб: ${if (a.rulesCheckedAt > 0) dateText(a.rulesCheckedAt) else "—"}. Фирмите пазят старите правила за вече купените сметки, но ги променят за новите.")
        val d = r.daily(size); val mx = r.max(size)
        RuleLine("Цел", r.targets.mapIndexed { i, t -> (if (r.phases > 1) "фаза ${i + 1}: " else "") + "${p(t)} (${m(size * t / 100, cur)})" }.joinToString(" · "),
            "Цел на печалбата", "Колко печалба в % от началния размер трябва да имаш, за да минеш фазата. Брои се по баланса — отворените сделки трябва да са затворени. Във финансираната сметка цел няма.",
            "Сметка ${m(size, cur)}, цел ${p(r.targets.first())}: трябва баланс ${m(size * (1 + r.targets.first() / 100), cur)}.")
        val dailyEx = if (r.dailyBase == "day_high")
            "Ако в 00:00 балансът е ${m(size * 1.05, cur)}, а equity (с отворените сделки) — ${m(size * 1.06, cur)}, базата е по-голямото: ${m(size * 1.06, cur)}. Дъното за деня е ${m(size * 1.06 * (1 - d / 100), cur)}."
            else "Денят започва с баланс ${m(size * 1.02, cur)}. Дъното е ${m(size * 1.02, cur)} − ${p(d)} от ${m(size, cur)} = ${m(size * 1.02 - size * d / 100, cur)}. Ако до обяд затвориш +${m(size * 0.02, cur)}, пак може да загубиш ${m(size * (0.02 + d / 100), cur)} общо за деня — дъното не се мести през деня."
        RuleLine("Дневна загуба", "${p(d)} " + (if (r.dailyBase == "day_high") "от по-голямото от баланс и equity" else "от началния размер") + " · ${r.resetLabel}" + if (r.dailyPause) " · само пауза" else "",
            "Дневна загуба", (if (r.dailyBase == "day_high") "Дъното за деня се смята в 00:00 от по-голямото от баланса и equity (с отворените сделки) — значи и плаваща печалба вдига дъното." else "Дъното за деня = балансът в 00:00 минус ${p(d)} от началния размер. Плаващите загуби и комисионите през деня се броят.") +
                (if (r.dailyPause) " При удар сделките се затварят и сметката спира до утре — НЕ е нарушение." else " Ако equity падне под дъното дори за миг — сметката е загубена."),
            dailyEx)
        RuleLine("Максимална загуба", "${p(mx)} · " + when (r.maxType) { "eod_trailing" -> "плаваща в края на деня"; "trail_lock" -> "плаваща до началния размер"; else -> "фиксирана" } + " · дъно ${m(st.maxFloor, cur)}",
            "Максимална загуба", when (r.maxType) {
                "eod_trailing" -> "Дъното = най-високият баланс в 00:00 (или началният размер) минус ${p(mx)} от началния размер. Само се качва. ${if (r.resetsAfterPayout) "След теглене започва отначало." else ""}"
                "trail_lock" -> "Дъното следва най-високия баланс в края на деня, докато стигне началния размер — после спира там."
                else -> "Дъното е фиксирано: ${m(size * (1 - mx / 100), cur)}. Не се мести, колкото и да спечелиш."
            },
            if (r.maxType == "eod_trailing") "Начало ${m(size, cur)} → дъно ${m(size * (1 - mx / 100), cur)}. Ден завършва с ${m(size * 1.04, cur)} → дъно ${m(size * 1.04 - size * mx / 100, cur)}. Следващият ден завършва с ${m(size * 1.03, cur)} → дъното остава ${m(size * 1.04 - size * mx / 100, cur)}."
            else "Сметка ${m(size, cur)}: equity не бива да пада под ${m(size * (1 - mx / 100), cur)}.")
        if (r.minDays > 0) RuleLine("Минимум дни", "${r.minDays} " + if (r.minDaysKind == "profit") "печеливши (≥ ${p(r.profitDayPct)})" else "търговски",
            "Минимум дни", if (r.minDaysKind == "profit") "Печеливш ден = за деня затворените сделки дават поне ${p(r.profitDayPct)} от началния размер. Нужни са за минаване, теглене и скалиране." else "Търговски ден = ден, в който си отворил поне една сделка. Целта може да е стигната, но фазата не минава без тези дни — стига една малка сделка на ден.",
            if (r.minDaysKind == "profit") "При ${m(size, cur)} печеливш ден е поне ${m(size * r.profitDayPct / 100, cur)}." else "Стигнал си целта за 2 дни при минимум ${r.minDays}: отвори по една малка сделка още ${r.minDays - 2} дни.")
        r.consistencyPct?.let { c ->
            RuleLine("Постоянство", "най-добрият ден ≤ ${p(c)}" + when (r.consistencyKind) { "positive_days" -> " от печелившите дни"; "winning_trades" -> " от печелившите сделки"; else -> " от нетната печалба" } + if (r.consistencyIn == "all") " · и в изпитанието" else " · за теглене",
                "Постоянство", "Не е нарушение: просто не можеш да минеш или да теглиш, докато правилото не е изпълнено — трябва още печалба." +
                    (r.legacyConsistencyBefore?.let { " Сметки, купени преди ${it.split('-').reversed().joinToString(".")}, ползват старото правило (от печелившите дни)." } ?: ""),
                "Дни: +6 000, −2 000, +4 000, +2 000. Общо 10 000, най-добрият ден е 60%. Нужни са общо 12 000 (6 000 е 50% от 12 000).")
        }
        RuleLine("Новини", when (r.newsIn) { "none" -> "без ограничение"; "funded" -> "±${r.newsMinutes} мин · само финансирана"; else -> "±${r.newsMinutes} мин · винаги" },
            "Новини", r.newsEffect.ifBlank { "Без ограничение." }, "", if (r.newsIn != "none") Warn else MaterialTheme.colorScheme.onSurface)
        RuleLine("Уикенд", when (r.weekend) { "funded_close" -> "затваряш във финансираната"; "auto_close" -> "затварят се автоматично"; else -> "позволено" },
            "Задържане през уикенда", when (r.weekend) { "funded_close" -> "Във финансираната сметка позициите се затварят преди уикенда (почивка на пазара над 2 часа). В изпитанието е позволено."; "auto_close" -> "Във финансираната (Master) сметка отворените позиции се затварят автоматично в петък, освен с добавка Swing. Не е нарушение."; else -> "Може да държиш сделки през нощта и уикенда. Внимавай за гап в понеделник — стопът може да се изпълни на по-лоша цена." })
        r.riskCapPct?.let { RuleLine("Отворен риск", "≤ ${p(it)} от размера · финансирана", "Отворен риск", "Сборът от загубите до стоповете на всички отворени сделки (плюс плаващите загуби) не бива да надхвърля ${p(it)} от началния размер. Приложението намалява лота, за да не го надхвърлиш.", "При ${m(size, cur)}: общо до ${m(size * it / 100, cur)} риск в отворени сделки.") }
        RuleLine("Теглене", r.payoutOptions.joinToString(" · ") { "${it.name} ${p(it.split)}" } + if (r.minPayout > 0) " · мин. ${m(r.forSize(size)?.minPayout ?: r.minPayout, cur)}" else "",
            "Теглене", r.payoutOptions.joinToString("\n") { "• ${it.name} (${p(it.split)}): ${it.note.ifBlank { if (it.firstDays > 0) "първото след ${it.firstDays} дни, после на ${it.everyDays}" else "при изпълнени условия" }}" } + if (r.refund.isNotBlank()) "\n\nТакса: ${r.refund}" else "")
        if (r.inactivityDays > 0) RuleLine("Неактивност", "${r.inactivityDays} дни" + if (r.fundedInactivityDays > 0) " (${r.fundedInactivityDays} финансирана)" else "", "Неактивност", "Сметката изтича, ако толкова дни не отвориш нова сделка. Приложението напомня 5 дни преди срока.")
        if (r.leverage.isNotBlank()) RuleLine("Ливъридж", r.leverage, "Ливъридж", "Колко голяма позиция позволява сметката. При малък ливъридж (особено за златото) голям лот може да не се отвори заради маржина — приложението проверява това преди „Влязох“, когато ливъриджът е известен.")
        if (r.scaling.kind != "none") RuleLine("Скалиране", r.scaling.note.substringBefore(". ") + ".", "Скалиране", r.scaling.note)

        if (r.notes.isNotEmpty()) { Text("Как се смята", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 8.dp)); for (n in r.notes) Hint("• $n") }
        if (r.forbidden.isNotEmpty()) { Text("Забранено", fontSize = 12.sp, color = Sell, modifier = Modifier.padding(top = 8.dp)); for (n in r.forbidden) Hint("• $n") }
        if (r.unclear.isNotEmpty()) { Text("Неясно — провери", fontSize = 12.sp, color = Warn, modifier = Modifier.padding(top = 8.dp)); for (n in r.unclear) Hint("• $n", Warn) }
        if (r.sources.isNotEmpty()) {
            Text("Източници", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 8.dp))
            for (url in r.sources) Text(url.removePrefix("https://"), color = Info, fontSize = 12.sp, textDecoration = TextDecoration.Underline,
                modifier = Modifier.padding(vertical = 2.dp).clickable { runCatching { uri.openUri(url) } })
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.rulesChecked(a.id) }) { Text("Проверих правилата") }
            OutlinedButton(onClick = { editing = !editing }) { Text("Промени") }
        }
        if (editing) RulesEditor(r, "Промени правилата на тази сметка", onDismiss = { editing = false }) { vm.saveAccount(a.copy(rules = it)); editing = false }
    }
}

/** Редактор на основните числа в правилата (за „Друга фирма“ и за промени по сметката). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RulesEditor(r: PropRules, title: String, onDismiss: (() -> Unit)?, onSave: (PropRules) -> Unit) {
    val k = r.program + r.firmName
    var targets by rememberSaveable(k + "t") { mutableStateOf(r.targets.joinToString(", ") { Speech.r(it) }) }
    var daily by rememberSaveable(k + "d") { mutableStateOf(Speech.r(r.dailyPct)) }
    var base by rememberSaveable(k + "b") { mutableStateOf(r.dailyBase) }
    var max by rememberSaveable(k + "m") { mutableStateOf(Speech.r(r.maxPct)) }
    var type by rememberSaveable(k + "y") { mutableStateOf(r.maxType) }
    var days by rememberSaveable(k + "n") { mutableStateOf(r.minDays.toString()) }
    var news by rememberSaveable(k + "w") { mutableStateOf(r.newsMinutes.toString()) }
    var newsIn by rememberSaveable(k + "wi") { mutableStateOf(r.newsIn) }
    val list = targets.split(',', ';').mapNotNull { parse(it) }.filter { it > 0 }
    val edited = r.copy(targets = list.ifEmpty { r.targets }, phases = list.ifEmpty { r.targets }.size, dailyPct = parse(daily) ?: r.dailyPct, dailyBase = base,
        maxPct = parse(max) ?: r.maxPct, maxType = type, minDays = days.toIntOrNull() ?: r.minDays, newsMinutes = news.toIntOrNull() ?: r.newsMinutes,
        newsIn = if ((news.toIntOrNull() ?: 0) == 0) "none" else newsIn, sizes = r.sizes.map { it.copy(dailyPct = null, maxPct = null) }.takeIf { parse(daily) != r.dailyPct || parse(max) != r.maxPct } ?: r.sizes)
    val body: @Composable () -> Unit = {
        Column {
            OutlinedTextField(targets, { targets = it.take(20) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Цели по фази в % (напр. 8, 5)", fontSize = 12.sp) })
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumberField("Дневна загуба %", daily, Modifier.weight(1f)) { daily = it }
                NumberField("Макс. загуба %", max, Modifier.weight(1f)) { max = it }
                NumberField("Мин. дни", days, Modifier.weight(1f)) { days = it.filter { c -> c.isDigit() } }
            }
            Text("Дневната загуба се смята от", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(base == "initial", { base = "initial" }, label = { Text("баланса в 00:00 − % от размера", fontSize = 12.sp) })
                FilterChip(base == "day_high", { base = "day_high" }, label = { Text("по-голямото от баланс и equity", fontSize = 12.sp) })
            }
            Text("Максималната загуба е", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((id, label) in listOf("static" to "фиксирана", "eod_trailing" to "плаваща (край на деня)", "trail_lock" to "плаваща до началния размер"))
                    FilterChip(type == id, { type = id }, label = { Text(label, fontSize = 12.sp) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumberField("Новини ± мин", news, Modifier.width(120.dp)) { news = it.filter { c -> c.isDigit() } }
                FilterChip(newsIn == "funded", { newsIn = "funded" }, label = { Text("финансирана", fontSize = 12.sp) })
                FilterChip(newsIn == "all", { newsIn = "all" }, label = { Text("винаги", fontSize = 12.sp) })
            }
            Hint("Другите правила (теглене, скалиране) остават от шаблона. Записват се само за тази сметка.")
        }
    }
    if (onDismiss != null) InlineForm(title, content = body, confirm = { Button(onClick = { onSave(edited) }, enabled = list.isNotEmpty()) { Text("Запази") } },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
    else { body(); androidx.compose.runtime.LaunchedEffect(edited) { onSave(edited) } }
}

// ——— Добавяне ———

/** Нова сметка: prop (по шаблон на фирмата), лична или на хартия. Рискът и стоповете идват от „Моите правила“. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddAccountForm(state: UiState, vm: MainViewModel, kind: String, onKind: (String) -> Unit, onDone: () -> Unit) {
    var firm by rememberSaveable { mutableStateOf(PropFirms.FTMO) }
    var program by rememberSaveable { mutableStateOf(PropFirms.byFirm(PropFirms.FTMO).first().program) }
    var customName by rememberSaveable { mutableStateOf("") }
    var size by rememberSaveable { mutableStateOf(if (kind == "paper") "10000" else "") }
    var stage by rememberSaveable { mutableStateOf(1) }
    var name by rememberSaveable { mutableStateOf("") }
    var cur by rememberSaveable { mutableStateOf("USD") }
    var bought by rememberSaveable { mutableStateOf(LocalDate.now(MarketTime.SOFIA).format(DATE)) }
    var fee by rememberSaveable { mutableStateOf("") }
    var option by rememberSaveable { mutableStateOf("") }
    var current by rememberSaveable { mutableStateOf("") }
    var custom by remember { mutableStateOf<PropRules?>(null) }
    val template = if (firm == PropFirms.CUSTOM) PropFirms.custom(customName) else PropFirms.get(program) ?: PropFirms.ALL.first()
    val rules = if (firm == PropFirms.CUSTOM) (custom ?: template).copy(firmName = customName.ifBlank { "Друга фирма" }) else template
    val sz = parse(size)
    val date = runCatching { LocalDate.parse(bought.trim(), DATE) }.getOrNull()
    InlineForm(when (kind) { "prop" -> "Нова prop сметка"; "paper" -> "Нова сметка на хартия"; else -> "Нова лична сметка" },
        content = {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(kind == "prop", { onKind("prop") }, label = { Text("Prop фирма") })
                    FilterChip(kind == "personal", { onKind("personal") }, label = { Text("Лична сметка") })
                    FilterChip(kind == "paper", { onKind("paper"); if (size.isBlank()) size = "10000" }, label = { Text("📝 На хартия") })
                }
                if (kind == "paper") Hint("Упражнение без истински пари: сделките се следят като истински и минават през „Моите правила“, но не влизат в истинските сметки и резултати. Първата стъпка от „Пътят“ — 20 сделки на хартия.", Info)
                if (kind == "prop") {
                    Text("Фирма", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((id, label) in PropFirms.FIRMS) FilterChip(firm == id, { firm = id; PropFirms.byFirm(id).firstOrNull()?.let { program = it.program }; size = ""; fee = ""; option = "" }, label = { Text(label) })
                    }
                    if (firm == PropFirms.CUSTOM) {
                        OutlinedTextField(customName, { customName = it.take(30) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Име на фирмата", fontSize = 12.sp) })
                        RulesEditor(template, "", onDismiss = null) { if (it != custom) custom = it }
                    } else {
                        Text("Програма", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (r in PropFirms.byFirm(firm)) FilterChip(program == r.program, { program = r.program; size = ""; fee = ""; option = "" }, label = { Text(r.name) })
                        }
                        Hint("${p(rules.targets.first())}${if (rules.phases > 1) " + " + p(rules.targets.getOrNull(1)) else ""} цел · дневно ${p(rules.dailyPct)} · максимално ${p(rules.maxPct)}" +
                            (if (rules.minDays > 0) " · ${rules.minDays} дни" else "") + " · правила към ${rules.asOf}")
                        if (rules.unclear.isNotEmpty()) Hint("⚠ " + rules.unclear.first(), Warn)
                    }
                    if (rules.sizes.isNotEmpty()) {
                        Text("Размер", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (s in rules.sizes) FilterChip(sz == s.size, { size = num(s.size, 0); s.price?.let { fee = num(it) } },
                                label = { Text(sizeLabel(s.size) + (s.price?.let { " · ${Prop.money(it, "USD")}" } ?: ""), fontSize = 12.sp) })
                        }
                    }
                    NumberField("Размер на сметката", size, Modifier.fillMaxWidth()) { size = it }
                    Text("Етап", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in 1..rules.phases) FilterChip(stage == i, { stage = i }, label = { Text(if (rules.phases == 1) "Изпитание" else "Фаза $i") })
                        FilterChip(stage == 0, { stage = 0 }, label = { Text("Финансирана") })
                    }
                    if (rules.payoutOptions.size > 1) {
                        Text("Начин на теглене (избран при покупката)", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (o in rules.payoutOptions) FilterChip((option.ifEmpty { rules.payoutOptions.first().id }) == o.id, { option = o.id }, label = { Text("${o.name} · ${p(o.split)}", fontSize = 12.sp) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(bought, { bought = it.take(10) }, Modifier.weight(1f), singleLine = true, label = { Text("Купена на (дд.мм.гггг)", fontSize = 12.sp) }, isError = date == null)
                        NumberField("Платена такса", fee, Modifier.weight(1f)) { fee = it }
                    }
                    Hint("Датата на покупката решава кое правило важи, когато фирмата го промени (напр. постоянството при FTMO).")
                } else {
                    NumberField(if (kind == "paper") "Начален баланс (въображаем)" else "Начален баланс", size, Modifier.fillMaxWidth().padding(top = 6.dp)) { size = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(name, { name = it.take(40) }, Modifier.weight(1f), singleLine = true, label = { Text("Име (по желание)", fontSize = 12.sp) })
                    for (c in Risk.CURRENCIES) FilterChip(cur == c, { cur = c }, label = { Text(c) })
                }
                if (kind != "paper") {
                    NumberField("Текущ баланс, ако сметката вече търгува (по желание)", current, Modifier.fillMaxWidth()) { current = it }
                    Hint("Сделките преди днес не са в приложението — с текущия баланс сметката започва от правилното място.")
                }
                Hint("Рискът на сделка и стоповете са по „Моите правила“ (${p(state.settings.rules.riskPct)} на сделка). Отделен риск само за тази сметка — после от „Още“.", Muted)
            }
        },
        confirm = {
            Button(onClick = {
                val now = nowSeconds()
                val boughtAt = (date ?: LocalDate.now(MarketTime.SOFIA)).atTime(12, 0).atZone(MarketTime.SOFIA).toEpochSecond().coerceAtMost(now)
                val prop = kind == "prop"
                var acc = Prop.create("acc-$now-${(1000..9999).random()}", name.trim(), if (prop) rules else null, sz!!, cur, if (prop) stage else 0,
                    if (prop) boughtAt else now, if (prop) parse(fee) ?: 0.0 else 0.0, if (prop) option else "", now, paper = kind == "paper")
                if (kind != "paper") parse(current)?.let { acc = Prop.sync(acc, TradeBook(), it, now) }
                vm.addAccount(acc)
                onDone()
            }, enabled = sz != null && sz > 0 && (kind != "prop" || (date != null && (firm != PropFirms.CUSTOM || customName.isNotBlank())))) { Text("Добави") }
        },
        dismiss = { TextButton(onClick = onDone) { Text("Отказ") } })
}

/** Лот по сметки за сигнал (в „Подробно“): колко за всяка сметка и дали пазачът спира. Основната е първа. */
@Composable
fun AccountLots(pair: String, dir: Int, entry: Double?, stop: Double?, state: UiState, title: String = "") {
    val main = state.accounts.main
    val accounts = state.accounts.active.sortedBy { if (it.id == main?.id) 0 else 1 }
    if (accounts.isEmpty() || entry == null || dir == 0) return
    Column(Modifier.padding(top = 6.dp)) {
        Text("Лот по сметки" + if (title.isNotBlank()) " · $title" else "", fontSize = 12.sp, color = Muted)
        for (a in accounts) {
            val st = Prop.status(a, state.trades, state.prices.quotes, state.now, state.settings.rules)
            val g = Prop.guard(st, pair, dir, entry, stop, state.now, state.calendar.events, state.prices.quotes, state.settings.newsGuardMinutes, book = state.trades)
            // Пауза за новина: лотът е за след нея, а причината вече е в изречението горе — не се повтаря за всяка сметка.
            val stopIssue = g.issues.firstOrNull { it.level == "stop" }?.takeIf { !g.newsOnly }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text((if (a.id == main?.id && accounts.size > 1) "★ " else "") + (if (a.paper) "📝 " else "") + a.name, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
                when {
                    stopIssue != null -> Text("⛔ не", color = Sell, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    g.newsOnly && g.ruleLots > 0 -> Text("⏳ ${num(g.ruleLots)} лота след новината", color = Warn, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    g.newsOnly -> Text("⏳ след новината", color = Warn, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    else -> Text("${num(g.lots)} лота · ${m(g.sizing?.actualRisk, a.currency)}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = if (g.issues.any { it.level == "warn" || it.code == Prop.CUT || it.code == Prop.HALF }) Warn else Buy)
                }
            }
            (stopIssue ?: g.issues.firstOrNull { it.level == "warn" })?.let { Hint(it.text, if (it.level == "stop") Sell else Warn) }
            // Защо лотът в тази сметка е по-малък: най-строгият лимит с числата и рискът наполовина при спад.
            if (stopIssue == null) listOfNotNull(g.issues.firstOrNull { it.code == Prop.CUT }, g.issues.firstOrNull { it.code == Prop.HALF })
                .forEach { Hint(issueLine(it), Warn) }
        }
    }
}

/** 100000 → „100K“, 2500 → „2,5K“. */
fun sizeLabel(v: Double): String = if (v >= 1000) Speech.r(v / 1000) + "K" else num(v, 0)
