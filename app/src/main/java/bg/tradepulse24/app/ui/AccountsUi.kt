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

@Composable
fun AccountsScreen(state: UiState, vm: MainViewModel) {
    val book = state.accounts
    val active = book.active
    val inactive = book.accounts.filter { !it.active }
    var adding by rememberSaveable { mutableStateOf(false) }
    LazyVerticalGrid(GridCells.Adaptive(380.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        fullLine("head") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Моите сметки", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Button(onClick = { adding = !adding }) { Text(if (adding) "Затвори" else "＋ Добави") }
                }
                Hint("Брокерът не се пипа: балансът се смята от сделките, отбелязани с „Влязох“ и „Затвори“. Синхронизирай с платформата поне веднъж на ден — така комисионите и суаповете влизат в сметката.")
            }
        }
        if (adding) fullLine("add") { AddAccountForm(state, vm) { adding = false } }
        if (book.accounts.isEmpty() && !adding) fullLine("empty") {
            Panel {
                Text("Още няма сметки", fontWeight = FontWeight.SemiBold)
                Hint("Добави prop сметка (FTMO, The5%ers, FundedNext, FundingPips или друга) или лична сметка. Приложението ще:\n" +
                    "• показва колко още можеш да загубиш днес и общо, ако всички стопове ударят;\n" +
                    "• смята лота за всяка сметка при всеки сигнал;\n" +
                    "• спира те преди „Влязох“ при дневен лимит, новини, уикенд или личен стоп;\n" +
                    "• напомня за теглене, минимум дни, неактивност и скалиране.")
            }
        }
        items(active, key = { "a-" + it.id }) { AccountCard(it, state, vm) }
        val loose = state.trades.open.filter { it.account == null && !it.paper }
        if (loose.isNotEmpty()) fullLine("loose") {
            Panel {
                Text("Сделки без сметка · ${loose.size}", fontWeight = FontWeight.SemiBold)
                val base = state.settings.balance.takeIf { it > 0 }
                for (e in Prop.exposure(loose, state.prices.quotes, base).take(4)) Hint(Prop.exposureText(e, state.settings.accountCurrency), if ((e.risesPct ?: 0.0) >= 2 || (e.fallsPct ?: 0.0) >= 2) Warn else Muted)
                if (base == null) Hint("Въведи сметката в Настройки → Риск, за да виждаш процентите.")
            }
        }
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
        val paper = state.trades.paperTotals()
        val paperOpen = state.trades.open.count { it.paper }
        if (paper.count > 0 || paperOpen > 0) fullLine("paper") {
            Panel {
                Text("📝 На хартия", fontWeight = FontWeight.SemiBold)
                Hint((if (paperOpen > 0) "Отворени: $paperOpen · " else "") +
                    (if (paper.count == 0) "още няма затворени." else "затворени: ${paper.count}, печеливши ${paper.wins} · ${signed(paper.money)} ${state.settings.accountCurrency} · ${signed(paper.r)}R."))
                Hint("Не влизат в сметките, в риска и в сбора на историята.", Muted)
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
                                " · такса ${m(a.fee + a.extraFees, a.currency)} · получени ${m(a.payouts.sumOf { it.received } + a.refunded, a.currency)}")
                        }
                        TextButton(onClick = { vm.reopenAccount(a.id) }) { Text("Активирай") }
                        TextButton(onClick = { deleting = true }) { Text("✕", color = Muted) }
                    }
                }
                if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Да изтрия ли „${a.name}“?") },
                    text = { Text("Сметката изчезва от честния баланс. Сделките остават в „Моите сделки“.") },
                    confirmButton = { TextButton(onClick = { vm.deleteAccount(a.id); deleting = false }) { Text("Изтрий", color = Sell) } },
                    dismissButton = { TextButton(onClick = { deleting = false }) { Text("Отказ") } })
            }
        }
    }
}

/** Таблото на една сметка: колко остава днес и общо, цел, дни, теглене, скалиране, риск по валута. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountCard(a: PropAccount, state: UiState, vm: MainViewModel) {
    val st = remember(a, state.trades, state.prices, state.now / 60) { Prop.status(a, state.trades, state.prices.quotes, state.now) }
    val cur = a.currency
    val r = a.rules
    var page by rememberSaveable(a.id + "p") { mutableStateOf("") }
    var confirmPass by rememberSaveable(a.id + "cp") { mutableStateOf(false) }
    fun toggle(name: String) { page = if (page == name) "" else name }
    Panel(border = stateColor(st.state)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(a.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
            Pill(stateText(st.state), stateColor(st.state))
        }
        Hint(listOfNotNull(r?.let { "${it.firmName} · ${it.name}" } ?: "Лична сметка", m(a.size, cur), a.stageName(), a.platform.takeIf { it.isNotBlank() }).joinToString(" · "))
        for (n in st.notes.take(2)) Hint(n, if (st.state == "breach") Sell else Warn)
        st.personalStop?.let { Hint("✋ $it", Warn) }

        if (st.dailySafe != null || st.maxSafe != null) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                st.dailySafe?.let { Big(if (a.prop) "Днес можеш да загубиш още" else "До личния дневен стоп", m(maxOf(0.0, it), cur), if (it <= 0) Sell else if (it < (st.dailyLimit ?: 0.0) * 0.3) Warn else Buy, Modifier.weight(1f)) }
                st.maxSafe?.let { Big("Общо до дъното", m(maxOf(0.0, it), cur), if (it <= 0) Sell else Buy, Modifier.weight(1f)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Hint("С резерв ${p(a.bufferPct)} и ако всички отворени сделки ударят стоп." + if (st.dailyApprox) " Дневното дъно е приблизително." else "", Muted) }
                Why("Колко мога да загубя", "Сумата е колко още може да падне equity, преди да стигнеш дъното, минус резерва (${p(a.bufferPct)} от лимита) и минус загубата, ако всички отворени сделки ударят стопа. Спредът, комисионите и плъзгането не се знаят предварително — резервът е за тях.",
                    st.dailyLimit?.let { "Дневен лимит ${m(it, cur)}, резерв ${p(a.bufferPct)} = ${m(it * a.bufferPct / 100, cur)}. Днес си на ${m(st.today, cur)}, отворените сделки рискуват ${m(st.openRisk, cur)}. Остават ${m(st.dailySafe, cur)}." } ?: "")
            }
        }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Баланс", m(st.balance, cur), width = 110.dp)
            Stat("Equity", st.equity?.let { m(it, cur) } ?: "—", width = 110.dp)
            Stat("Днес", m(st.today, cur), if (st.today >= 0) Buy else Sell, width = 100.dp)
            Stat("Отворен риск", m(st.openRisk, cur), if (st.openRisk > 0) Warn else MaterialTheme.colorScheme.onSurface, width = 100.dp)
        }
        if (st.dailyFloor != null) Hint("Дневно дъно ${m(st.dailyFloor, cur)}" + (if (st.dailyFloorManual) " (от таблото)" else "") + " · нулиране ${MarketTime.label(st.resetAt, state.now)}" +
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
        val mine = state.trades.open.filter { it.account == a.id && !it.paper }
        if (mine.isNotEmpty()) {
            Text("Риск по валута, ако всички ударят стоп", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
            for (e in Prop.exposure(mine, state.prices.quotes, a.size).take(3)) Hint(Prop.exposureText(e, cur), if (maxOf(e.risesPct ?: 0.0, e.fallsPct ?: 0.0) >= (r?.daily(a.size) ?: 2.0) * 0.6) Warn else MaterialTheme.colorScheme.onSurfaceVariant)
        }

        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (r != null) OutlinedButton(onClick = { toggle("rules") }) { Text("📋 Правила") }
            OutlinedButton(onClick = { toggle("sync") }) { Text("🔄 Синхронизирай") }
            if (r != null && !a.funded) Button(onClick = { confirmPass = true }) { Text("✅ Минах фаза") }
            if (r != null && a.funded) OutlinedButton(onClick = { toggle("payout") }) { Text("💸 Теглене") }
            if (r != null && a.funded && r.scaling.kind != "none") OutlinedButton(onClick = { toggle("scale") }) { Text("📈 Скалирах") }
            TextButton(onClick = { toggle("more") }) { Text("⋯ Още") }
        }
        when (page) {
            "rules" -> RulesView(a, st, state, vm)
            "sync" -> SyncForm(a, st, vm) { page = "" }
            "payout" -> PayoutForm(a, st, vm) { page = "" }
            "scale" -> ScaleForm(a, st, vm) { page = "" }
            "more" -> MoreForm(a, vm) { page = "" }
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
private fun MoreForm(a: PropAccount, vm: MainViewModel, onDone: () -> Unit) {
    var name by rememberSaveable(a.id + "mn") { mutableStateOf(a.name) }
    var risk by rememberSaveable(a.id + "mr") { mutableStateOf(a.riskPct) }
    var buffer by rememberSaveable(a.id + "mb") { mutableStateOf(a.bufferPct) }
    var losses by rememberSaveable(a.id + "ml") { mutableStateOf(a.stopLosses) }
    var dayPct by rememberSaveable(a.id + "md") { mutableStateOf(a.stopDayPct) }
    var fee by rememberSaveable(a.id + "mf") { mutableStateOf(num(a.fee)) }
    var extra by rememberSaveable(a.id + "mx") { mutableStateOf(num(a.extraFees)) }
    var refunded by rememberSaveable(a.id + "mrf") { mutableStateOf(num(a.refunded)) }
    var option by rememberSaveable(a.id + "mo") { mutableStateOf(a.payoutOption) }
    var platform by rememberSaveable(a.id + "mp") { mutableStateOf(a.platform) }
    var ask by rememberSaveable(a.id + "ma") { mutableStateOf("") }
    InlineForm("Настройки на сметката",
        content = {
            Column {
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Име", fontSize = 12.sp) })
                ChipRow("Риск на сделка", listOf(0.25, 0.5, 1.0, 2.0), risk, { p(it) }) { risk = it }
                ChipRow("Резерв от лимитите", listOf(10.0, 15.0, 20.0, 30.0), buffer, { p(it) }) { buffer = it }
                ChipRow("Личен стоп: губещи сделки за деня", listOf(0, 2, 3), losses, { if (it == 0) "без" else "$it" }) { losses = it }
                ChipRow("Личен стоп: дневна загуба", listOf(0.0, 1.0, 2.0, 3.0), dayPct, { if (it == 0.0) "без" else "−" + p(it) }) { dayPct = it }
                a.rules?.payoutOptions?.takeIf { it.size > 1 }?.let { opts ->
                    Text("Начин на теглене", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (o in opts) FilterChip(option == o.id, { option = o.id }, label = { Text("${o.name} · ${p(o.split)}", fontSize = 12.sp) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumberField("Такса", fee, Modifier.weight(1f)) { fee = it }
                    NumberField("Други такси", extra, Modifier.weight(1f)) { extra = it }
                    NumberField("Върнати", refunded, Modifier.weight(1f)) { refunded = it }
                }
                OutlinedTextField(platform, { platform = it.take(30) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Платформа (MT5, cTrader…)", fontSize = 12.sp) })
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { ask = "fail" }) { Text("Загубих сметката", color = Sell) }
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
                vm.saveAccount(a.copy(name = name.ifBlank { a.name }, riskPct = risk, bufferPct = buffer, stopLosses = losses, stopDayPct = dayPct, fee = parse(fee) ?: a.fee,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddAccountForm(state: UiState, vm: MainViewModel, onDone: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf("prop") }
    var firm by rememberSaveable { mutableStateOf(PropFirms.FTMO) }
    var program by rememberSaveable { mutableStateOf(PropFirms.byFirm(PropFirms.FTMO).first().program) }
    var customName by rememberSaveable { mutableStateOf("") }
    var size by rememberSaveable { mutableStateOf("") }
    var stage by rememberSaveable { mutableStateOf(1) }
    var name by rememberSaveable { mutableStateOf("") }
    var cur by rememberSaveable { mutableStateOf("USD") }
    var bought by rememberSaveable { mutableStateOf(LocalDate.now(MarketTime.SOFIA).format(DATE)) }
    var fee by rememberSaveable { mutableStateOf("") }
    var option by rememberSaveable { mutableStateOf("") }
    var risk by rememberSaveable { mutableStateOf(0.5) }
    var losses by rememberSaveable { mutableStateOf(0) }
    var dayPct by rememberSaveable { mutableStateOf(0.0) }
    var current by rememberSaveable { mutableStateOf("") }
    var custom by remember { mutableStateOf<PropRules?>(null) }
    val template = if (firm == PropFirms.CUSTOM) PropFirms.custom(customName) else PropFirms.get(program) ?: PropFirms.ALL.first()
    val rules = if (firm == PropFirms.CUSTOM) (custom ?: template).copy(firmName = customName.ifBlank { "Друга фирма" }) else template
    val sz = parse(size)
    val date = runCatching { LocalDate.parse(bought.trim(), DATE) }.getOrNull()
    InlineForm(if (kind == "prop") "Нова prop сметка" else "Нова лична сметка",
        content = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(kind == "prop", { kind = "prop"; risk = 0.5 }, label = { Text("Prop фирма") })
                    FilterChip(kind == "personal", { kind = "personal"; risk = 1.0 }, label = { Text("Лична сметка") })
                }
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
                    NumberField("Начален баланс", size, Modifier.fillMaxWidth()) { size = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(name, { name = it.take(40) }, Modifier.weight(1f), singleLine = true, label = { Text("Име (по желание)", fontSize = 12.sp) })
                    for (c in Risk.CURRENCIES) FilterChip(cur == c, { cur = c }, label = { Text(c) })
                }
                ChipRow("Риск на сделка (" + (if (kind == "prop") "от размера" else "от баланса") + ")", listOf(0.25, 0.5, 1.0, 2.0), risk, { p(it) }) { risk = it }
                ChipRow("Личен стоп: губещи сделки за деня", listOf(0, 2, 3), losses, { if (it == 0) "без" else "$it" }) { losses = it }
                ChipRow("Личен стоп: дневна загуба", listOf(0.0, 1.0, 2.0, 3.0), dayPct, { if (it == 0.0) "без" else "−" + p(it) }) { dayPct = it }
                NumberField("Текущ баланс, ако сметката вече търгува (по желание)", current, Modifier.fillMaxWidth()) { current = it }
                Hint("Сделките преди днес не са в приложението — с текущия баланс сметката започва от правилното място.")
            }
        },
        confirm = {
            Button(onClick = {
                val now = nowSeconds()
                val boughtAt = (date ?: LocalDate.now(MarketTime.SOFIA)).atTime(12, 0).atZone(MarketTime.SOFIA).toEpochSecond().coerceAtMost(now)
                var acc = Prop.create("acc-$now-${(1000..9999).random()}", name.trim(), if (kind == "prop") rules else null, sz!!, cur, if (kind == "prop") stage else 0,
                    if (kind == "prop") boughtAt else now, parse(fee) ?: 0.0, option, now, risk).copy(stopLosses = losses, stopDayPct = dayPct)
                parse(current)?.let { acc = Prop.sync(acc, TradeBook(), it, now) }
                vm.addAccount(acc)
                onDone()
            }, enabled = sz != null && sz > 0 && (kind == "personal" || date != null) && (firm != PropFirms.CUSTOM || customName.isNotBlank() || kind == "personal")) { Text("Добави") }
        },
        dismiss = { TextButton(onClick = onDone) { Text("Отказ") } })
}

/** Лот по сметки за сигнал (в разгънатия сигнал): колко за всяка сметка и дали пазачът спира. */
@Composable
fun AccountLots(pair: String, dir: Int, entry: Double?, stop: Double?, state: UiState) {
    val accounts = state.accounts.active
    if (accounts.isEmpty() || entry == null || dir == 0) return
    Column(Modifier.padding(top = 6.dp)) {
        Text("Лот по сметки", fontSize = 12.sp, color = Muted)
        for (a in accounts) {
            val st = Prop.status(a, state.trades, state.prices.quotes, state.now)
            val g = Prop.guard(st, pair, dir, entry, stop, state.now, state.calendar.events, state.prices.quotes, book = state.trades)
            val stopIssue = g.issues.firstOrNull { it.level == "stop" }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.name, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
                if (stopIssue != null) Text("⛔ не", color = Sell, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                else Text("${num(g.lots)} лота · ${m(g.sizing?.actualRisk, a.currency)}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (g.issues.any { it.level == "warn" }) Warn else Buy)
            }
            (stopIssue ?: g.issues.firstOrNull { it.level == "warn" })?.let { Hint(it.text, if (it.level == "stop") Sell else Warn) }
        }
    }
}

/** 100000 → „100K“, 2500 → „2,5K“. */
fun sizeLabel(v: Double): String = if (v >= 1000) Speech.r(v / 1000) + "K" else num(v, 0)
