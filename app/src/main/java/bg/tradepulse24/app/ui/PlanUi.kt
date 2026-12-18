package bg.tradepulse24.app.ui

import android.content.ClipData
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.Chance
import bg.tradepulse24.engine.Entry
import bg.tradepulse24.engine.Impact
import bg.tradepulse24.engine.Levels
import bg.tradepulse24.engine.Management
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.MyOrder
import bg.tradepulse24.engine.Payoff
import bg.tradepulse24.engine.Prop
import bg.tradepulse24.engine.PropStatus
import bg.tradepulse24.engine.Risk
import bg.tradepulse24.engine.SignalNews
import bg.tradepulse24.engine.Guide as TradeGuide
import kotlinx.coroutines.launch

/*
 * Версия 7 — сигналите като напътствие: една карта на план (инструмент и посока) с кутия „СЕГА“ — какво да направиш, едро,
 * с нивата за брокера (докосване копира числото) и колко рискуваш и печелиш. Над нея — дневна или суинг и колко обикновено държи,
 * шансът (висок/среден/нисък с %), рискът сега и „🏆 най-добрият“. Подробностите са зад „Защо?“, за да не тежи картата.
 */

/** Дневна — небесно синьо, суинг — нощно виолетово, най-добрият — златно. */
val Day = Color(0xFF6EC6FF)
val Night = Color(0xFFB39DFF)
val Gold = Color(0xFFFFD166)

fun chanceColor(l: TradeGuide.Level?): Color = when (l) { TradeGuide.Level.HIGH -> Buy; TradeGuide.Level.MEDIUM -> Warn; TradeGuide.Level.LOW -> Sell; null -> Muted }
fun riskColor(l: TradeGuide.Level): Color = when (l) { TradeGuide.Level.LOW -> Buy; TradeGuide.Level.MEDIUM -> Warn; TradeGuide.Level.HIGH -> Sell }

/** Етикет: шанс, риск, най-добрият. */
@Composable
internal fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.background(color.copy(alpha = 0.15f), RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 4.dp)) {
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** „▲ КУПИ“, „▼ ПРОДАЙ“, „⇅ ДВЕ ПОРЪЧКИ“. */
@Composable
internal fun SideTag(dir: Int) {
    val text = when { dir > 0 -> "▲ КУПИ"; dir < 0 -> "▼ ПРОДАЙ"; else -> "⇅ ДВЕ ПОРЪЧКИ" }
    Box(Modifier.background(dirColor(dir).copy(alpha = 0.2f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, color = dirColor(dir), fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** „☀ Дневна · обикновено ~5 ч · затваря до 22:00“ — винаги на видно място. */
@Composable
internal fun StyleBadge(st: TradeGuide.Style, modifier: Modifier = Modifier) {
    val c = if (st.swing) Night else Day
    Box(modifier.background(c.copy(alpha = 0.13f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
        Text(buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("${st.icon} ${st.label}") }
            append(" · ${st.hold}")
            if (st.note.isNotBlank()) append(" · ${st.note}")
        }, color = c, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

/** Кутията „СЕГА“: какво да направиш (едро), под него подробностите, нивата и парите. */
@Composable
internal fun NowBox(step: TradeGuide.Step, label: String = "СЕГА", content: @Composable ColumnScope.() -> Unit = {}) {
    val c = toneColor(step.tone)
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).background(c.copy(alpha = 0.09f), RoundedCornerShape(12.dp))
        .border(1.dp, c.copy(alpha = 0.45f), RoundedCornerShape(12.dp)).padding(12.dp)) {
        Text(label, color = c, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Text("${step.icon} ${step.text}", fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp, modifier = Modifier.padding(top = 2.dp))
        content()
    }
}

/** Цветът на ред за лота: намален (✂) и наполовина (½) — жълто; как е сметнат и закръглянето — като пояснение. */
@Composable
internal fun lotColor(line: String): Color = if (line.startsWith("✂") || line.startsWith("½")) Warn else MaterialTheme.colorScheme.onSurfaceVariant

/** Ред в кутията „СЕГА“ под указанието. */
@Composable
internal fun NowText(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = color, modifier = Modifier.padding(top = 4.dp))

/** Едно ниво за брокера: етикет и число; докосване копира числото (с точка, както го иска MetaTrader). */
@Composable
internal fun CopyLevel(label: String, value: Double?, pair: String, color: Color, vm: MainViewModel, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Column(modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
        .clickable(enabled = value != null) {
            val text = plain(value!!, pair)
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("TradePulse24", text))) }
            vm.say("Копирано: $text — постави го при брокера.")
        }.padding(horizontal = 8.dp, vertical = 5.dp)) {
        Text(label, fontSize = 11.sp, color = Muted, maxLines = 1)
        Text(px(value, pair), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

/** Нивата в един ред (празните се пропускат). */
@Composable
internal fun LevelsRow(pair: String, vm: MainViewModel, levels: List<Triple<String, Double?, Color>>) {
    val shown = levels.filter { it.second != null }
    if (shown.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((label, v, color) in shown) CopyLevel(label, v, pair, color, vm, Modifier.weight(1f))
    }
}

/** „Вход · Стоп · Цел 1 · Цел 2“ на плана от изречението. */
@Composable
private fun planLevels(p: Entry.Plan): List<Triple<String, Double?, Color>> = listOf(
    Triple("Вход", p.entry, MaterialTheme.colorScheme.onSurface), Triple("Стоп", p.stop, Sell),
    Triple(if (p.tp2 != null) "Цел 1" else "Цел", p.tp1, Buy), Triple("Цел 2", p.tp2, Buy))

/** Сегментите на „Сигнали“: Сега, Моите, История. dot — нещо чака действие. */
internal data class Seg(val key: String, val label: String, val count: Int = 0, val dot: Boolean = false)

/** Лентата с частите (закрепена горе): избраната е оцветена; числото — колко има; точката — нещо чака теб. */
@Composable
internal fun SegmentBar(items: List<Seg>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    Row(modifier.fillMaxWidth().selectableGroup().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(14.dp))
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (it in items) {
            val on = it.key == selected
            Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) Info.copy(alpha = 0.18f) else Color.Transparent)
                .selectable(on, role = Role.Tab) { onSelect(it.key) }.padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(it.label, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) Info else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                if (it.count > 0) {
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.background((if (on) Info else Muted).copy(alpha = 0.22f), CircleShape).padding(horizontal = 7.dp, vertical = 1.dp)) {
                        Text("${it.count}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (on) Info else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (it.dot) { Spacer(Modifier.width(5.dp)); Box(Modifier.size(8.dp).background(Warn, CircleShape)) }
            }
        }
    }
}

/**
 * Версия 10 — „🧭 Как се управлява“: стопът (фиксиран, на входа при…, плъзгащ, по линия), целите (фиксирани и къде, или без цел),
 * изходът по правило, часът и срокът — с цените за брокера; 💡 — сравнението от теста „стоп на входа при +1R“.
 */
@Composable
internal fun ManageBlock(lines: List<Management.Line>, title: String = "🧭 Как се управлява сделката") {
    if (lines.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).background(Info.copy(alpha = 0.07f), RoundedCornerShape(12.dp))
        .border(1.dp, Info.copy(alpha = 0.30f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(title, color = Info, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        for (l in lines) Row(Modifier.padding(top = 5.dp)) {
            Text(l.icon, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.width(24.dp))
            Text(l.text, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f),
                color = if (l.icon == "💡") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** Новината по пътя на сделката — цвят по опасността. */
@Composable
internal fun NewsAheadLine(n: TradeGuide.NewsAhead, pair: String, now: Long) {
    val color = when (n.level) { TradeGuide.Level.HIGH -> Sell; TradeGuide.Level.MEDIUM -> Warn; TradeGuide.Level.LOW -> MaterialTheme.colorScheme.onSurfaceVariant }
    Text("📰 " + TradeGuide.newsLine(n, pair, now), fontSize = 13.sp, lineHeight = 18.sp, color = color, fontWeight = if (n.level == TradeGuide.Level.LOW) FontWeight.Normal else FontWeight.Medium,
        modifier = Modifier.padding(top = 8.dp))
}

/**
 * Картата на един план: инструмент и посока, дневна/суинг, шанс и риск, „СЕГА“ с нивата, новината по пътя, рисковете
 * и бутоните. „✅ Сложих поръчката“ / „✅ Влязох“ — само когато може сега; иначе записът е в „Защо?“ („Вече съм вътре“).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetupCard(su: TradeGuide.Setup, state: UiState, vm: MainViewModel, main: PropStatus?, openAsk: () -> Unit) {
    val s = su.lead
    val now = state.now
    val step = remember(su, now / 60) { TradeGuide.step(su, now) }
    val v = su.verdict
    val skip = su.group == TradeGuide.Group.SKIP
    val quote = state.prices.quotes[su.pair]
    var why by rememberSaveable(su.id + "why") { mutableStateOf(false) }
    // "order" — „✅ Сложих поръчката“, "trade" — „✅ Влязох“ / „Вече съм вътре“.
    var form by rememberSaveable(su.id + "form") { mutableStateOf("") }
    val act = su.group == TradeGuide.Group.NOW && step.tone >= 0 && v != null
    val asOrder = v?.kind == Entry.Kind.PLACE || v?.kind == Entry.Kind.WAIT || v?.kind == Entry.Kind.AGAINST
    val tint = when (su.group) { TradeGuide.Group.NOW -> dirColor(su.side); TradeGuide.Group.WAIT -> Warn; TradeGuide.Group.SKIP -> Muted }
    // Една поръчка (или от двете важи само едната) — нивата ѝ едро, с копиране; двете — като текст.
    val plan = v?.plan?.takeIf { !skip && su.side != 0 && !su.closed }
    val payoff = remember(su) {
        if (v == null || v.tone < 0) null else plan?.let { p -> Payoff.line(s.pair, p.dir, p.entry, p.stop, p.tp1, p.tp2, Payoff.half(s), p.sizing, vm.catalog.eval(s.strategy, s.pair), vm.catalog.chance(s.key)) }
    }
    Panel(Modifier.animateContentSize(), border = tint) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(su.name, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            SideTag(su.side)
            Spacer(Modifier.weight(1f))
            if (quote != null) Column(horizontalAlignment = Alignment.End) {
                Text(px(quote.price, su.pair), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(MarketTime.label(quote.time, now), color = Muted, fontSize = 11.sp)
            }
        }
        StyleBadge(su.style, Modifier.padding(top = 8.dp))
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Tag(su.quality.label.replaceFirstChar { it.uppercase() }, chanceColor(su.quality.level))
            if (!skip) Tag("Риск ${su.risk.word}", riskColor(su.risk))
            if (su.best) Tag("🏆 Най-добър от ${su.of}", Gold)
        }
        NowBox(step) {
            // Под указанието: това, което не е в нивата („после 0,05 лота“, „която се задейства първа, отменя другата“) или защо.
            val fromVerdict = v != null && step.text == v.action && v.levels.isNotBlank()
            val extra = if (fromVerdict) v.levels.split(" · ").map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("стоп ") && !it.startsWith("цел ") }.joinToString(" · ")
                else step.detail
            if (extra.isNotBlank()) NowText(extra.replaceFirstChar { it.uppercase() })
            when {
                skip -> {}
                plan != null -> {
                    if (v.news) NowText("След новината:", Warn)
                    LevelsRow(su.pair, vm, planLevels(plan))
                }
                else -> TradeGuide.levels(s, su.price).takeIf { it.isNotEmpty() }?.let { l ->
                    NowText((if (v?.news == true) "След новината: " else "Нивата: ") + l.joinToString("\n"), MaterialTheme.colorScheme.onSurface)
                }
            }
            // От двете поръчки важи само едната — защо не и другата (за да не се сложи и тя).
            if (!skip) for (x in su.voided) NowText("✖ $x", Warn)
            payoff?.let { NowText("🎯 " + it.text, if (it.tone < 0) Warn else MaterialTheme.colorScheme.onSurfaceVariant) }
            // Лотът и защо е такъв (Версия 11): колко, от какъв риск — и какво го е намалило, с числата.
            if (v != null && !skip && !su.closed) for (x in v.lot) NowText(x, lotColor(x))
            // Без цена лотът все пак се казва — по входа и стопа на сигнала.
            if (v == null && !skip && !su.closed) {
                val byLevels = remember(s, main, state.trades, now / 60, state.calendar, state.settings) {
                    SignalNews.byLevels(s, now, state.settings, state.prices.quotes, state.calendar.events, main, state.trades)
                }
                byLevels?.let { NowText(it, MaterialTheme.colorScheme.onSurface) }
            }
        }
        // Как се управлява сделката: къде е стопът и кога се мести, целите, изходът и часът — по нивата на модела.
        if (!skip) {
            val manage = remember(su, now / 60) { Management.lines(s, Management.levels(s, su.side), now, vm.catalog.eval(s.strategy, s.pair)?.be1) }
            ManageBlock(manage)
        }
        if (!skip) su.news?.let { NewsAheadLine(it, su.pair, now) }
        // Рисковете сега (новината е на реда горе).
        if (!skip) for (h in su.hazards.filter { it.code != "news" }.take(2))
            Text("⚠ " + h.text, fontSize = 13.sp, lineHeight = 18.sp, color = riskColor(h.level), modifier = Modifier.padding(top = 4.dp))
        Text("${s.strategyName} · ${s.tfLabel} · сигнал ${MarketTime.label(s.signalTime, now)}" +
            (s.validUntil?.takeIf { s.status != "open" }?.let { " · важи до ${MarketTime.label(it, now)}" } ?: "") +
            (if (su.others.isNotEmpty()) " · + още ${su.others.size} в същата посока" else ""),
            fontSize = 12.sp, lineHeight = 16.sp, color = Muted, modifier = Modifier.padding(top = 8.dp))
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (act) Button(onClick = { form = if (form.isEmpty()) (if (asOrder) "order" else "trade") else "" },
                colors = ButtonDefaults.buttonColors(containerColor = Buy, contentColor = Color(0xFF0B1220))) {
                Text(if (asOrder) "✅ Сложих поръчката" else "✅ Влязох", fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(onClick = { why = !why }) { Text(if (why) "Скрий" else "Защо?") }
            OutlinedButton(onClick = { vm.openChart(s) }) { Text("📈") }
            OutlinedButton(onClick = { vm.speak(TradeGuide.announce(su, now, "").speech) }) { Text("🔊") }
        }
        if (why) WhyBlock(su, state, vm, main, payoff?.detail, act, openAsk) { form = "trade" }
        if (form.isNotEmpty()) EnterTradeForm(s, state, vm, asOrder = form == "order", level = plan?.entry) { form = "" }
    }
}

@Composable
private fun WhyTitle(text: String) = Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun WhyText(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = color)

/** „Защо?“: какво значи шансът, рисковете, лотът, колко може да спечели, защо е сигналът, другите стратегии, тестът. */
@Composable
private fun WhyBlock(su: TradeGuide.Setup, state: UiState, vm: MainViewModel, main: PropStatus?, payoff: String?, act: Boolean, openAsk: () -> Unit, enter: () -> Unit) {
    val s = su.lead
    val eval = remember(s.strategy, s.pair) { vm.catalog.eval(s.strategy, s.pair) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 4.dp)) {
        WhyTitle("Шансът: ${su.quality.label.removePrefix("шанс ")}")
        WhyText(TradeGuide.explain(su.quality, su.name))
        if (su.group != TradeGuide.Group.SKIP) {
            WhyTitle("Рискът сега: ${su.risk.word}")
            if (su.hazards.isEmpty()) WhyText("Няма важна новина близо, входът е навреме и нямаш друга сделка или поръчка на ${su.name}.")
            for (h in su.hazards) WhyText("• ${h.text} (${h.level.word})", riskColor(h.level))
            // Накъде мести новината при по-добри и при по-слаби данни — в полза или срещу сделката (в посоката, която важи сега).
            su.news?.let { n -> Impact.forSignal(if (su.side != 0) s.copy(dir = su.side) else s, n.event)?.let { WhyText("📰 " + it.replaceFirstChar { c -> c.uppercase() }) } }
        }
        // Как е сметнат лотът и какво го е намалило е в „СЕГА“; тук — колко пълни сделки побират лимитите ти и къде се променят.
        su.verdict?.takeIf { it.lot.isNotEmpty() || it.lots != null || it.lotSpoken.isNotBlank() }?.let { v -> main?.let { st ->
            WhyTitle("Лотът")
            // Другите лимити под риска на сделка (най-строгият е в „СЕГА“).
            for (x in v.lotMore) WhyText(x, Warn)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Prop.capacity(st.riskPct, st.rules).let { if (it.isBlank()) "" else "$it " } +
                    "Лимитите се променят в „Сметки“ → „⚖️ Моите правила“; риск само за една сметка — „Още“ в картата ѝ.",
                    fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Why("Как се смята лотът", Risk.WHY, Risk.WHY_EXAMPLE)
            }
        } }
        if (main == null) { WhyTitle("Лотът"); WhyText("Добави сметка в „Сметки“ (лична, prop или на хартия) — тогава казвам колко лота по риска ти.") }
        payoff?.let { WhyTitle("Колко може да спечели"); WhyText(it) }
        WhyTitle("Сигналът · ${s.strategyName} · ${s.tfLabel}")
        if (s.why.isNotBlank()) WhyText(s.why, MaterialTheme.colorScheme.onSurface)
        if (s.short.isNotBlank()) WhyText(s.short)
        for (r in s.exitRules) WhyText("• $r")
        val twins = su.others.filter { it.id in su.twins }
        if (twins.isNotEmpty()) WhyText("Същата сделка дава и: " + twins.joinToString { it.strategyName } + " — един план, рискът е като за една сделка.")
        val more = su.others.filter { it.id !in su.twins }
        if (more.isNotEmpty()) WhyText("В същата посока и: " + more.joinToString { "${it.strategyName} (${it.tfLabel})" } + ". Влизай веднъж — по нивата горе.")
        if (su.against.isNotEmpty()) WhyText("В обратната посока: " + su.against.joinToString { "${it.strategyName} (${it.tfLabel})" } + ".", Warn)
        eval?.let { WhyText("Тест: ${it.trades} сделки · средно ${signed(it.avgR)}R · ${it.bench?.pct ?: "—"}% над случайни входове · със стрес ${signed(it.stressR)}R", if (it.allowed) Buy else Warn) }
        state.prices.quotes[s.pair]?.let { Chance.reach(s, it.price) }?.let { r -> ChanceLine(r, s.pair) }
        // Лот по сметки — по същите нива като „СЕГА“ (поръчката на нейния вход; при две поръчки — за всяка); при „късно“ и „не влизай“ — не.
        if (state.accounts.active.size > 1) for (l in remember(su) { TradeGuide.sizeLegs(su) }) AccountLots(s.pair, l.dir, l.entry, l.stop, state, l.name)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { vm.askAbout(s); openAsk() }) { Text("🤖 Пулс: обясни", fontSize = 13.sp) }
            if (!act) TextButton(onClick = enter) { Text("Вече съм вътре — запиши", fontSize = 13.sp) }
        }
    }
}

/** „🏆 Кой е най-добър сега“: плановете, които може сега, един под друг — с шанса като лента. */
@Composable
internal fun BestNow(list: List<TradeGuide.Setup>) {
    Panel(border = Gold) {
        Text("🏆 Кой е най-добър сега", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Hint("Подредени по шанса на стратегията и по риска сега. Ако влизаш само в една сделка — първата.")
        list.forEachIndexed { i, su ->
            val q = su.quality
            val c = chanceColor(q.level)
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (i == 0) Gold else Muted, modifier = Modifier.width(24.dp))
                Column(Modifier.weight(1f)) {
                    Text("${su.name} · ${TradeGuide.side(su.side).lowercase().replaceFirstChar { it.uppercase() }}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = dirColor(su.side))
                    Text("${su.style.icon} ${su.style.label} · риск ${su.risk.word}", fontSize = 12.sp, color = riskColor(su.risk).takeIf { su.risk != TradeGuide.Level.LOW } ?: Muted)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(q.pct?.let { "$it%" } ?: "—", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c)
                    Text(q.level?.let { "шанс ${it.word}" } ?: "шанс неясен", fontSize = 11.sp, color = Muted)
                }
            }
            Box(Modifier.padding(start = 24.dp, top = 4.dp).fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape)) {
                Box(Modifier.fillMaxWidth(((q.pct ?: 0) / 100f).coerceIn(0.02f, 1f)).height(6.dp).background(c, CircleShape))
            }
        }
    }
}

/** „💼 Твоите сделки — направи сега“: указанията, които чакат теб (в „Сега“, за да не се изпуснат). */
@Composable
internal fun MineNow(items: List<Pair<String, TradeGuide.Step>>, open: () -> Unit) {
    Panel(border = Warn) {
        Text("💼 Твоите сделки — направи сега", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        for ((name, st) in items.take(3)) Text("${st.icon} $name: ${st.text}", fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp),
            color = if (st.tone < 0) Sell else MaterialTheme.colorScheme.onSurface)
        if (items.size > 3) Hint("+ още ${items.size - 3}")
        TextButton(onClick = open) { Text("Към „Моите“ →") }
    }
}

/** Моя поръчка при брокера (още не е изпълнена): какво да направиш сега, нивата и „✅ Изпълни се“ / „🗑 Изтрих я“. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OrderCard(o: MyOrder, state: UiState, vm: MainViewModel) {
    val s = state.run?.signals.orEmpty().firstOrNull { it.id == o.signalId }
    val quote = state.prices.quotes[o.pair]
    val step = remember(o, s, quote, state.now / 60, state.calendar, state.cycle.moves) { TradeGuide.forOrder(o, s, quote, state.calendar.events, state.cycle.moves, state.now) }
    var filling by rememberSaveable(o.id + "f") { mutableStateOf(false) }
    var deleting by rememberSaveable(o.id + "d") { mutableStateOf(false) }
    Panel(Modifier.animateContentSize(), border = dirColor(o.dir)) {
        // Горе: инструментът и цената сега; под тях — видът и лотът, а вдясно кога е цената.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(o.pairName, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (quote != null) Text(px(quote.price, o.pair), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Tag("📋 ${o.name} · ${num(o.lots)} лота", dirColor(o.dir))
                if (o.paper) Tag("ХАРТИЯ", Muted)
            }
            if (quote != null) Text(MarketTime.label(quote.time, state.now), color = Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp))
        }
        Text("Поръчка при брокера · ${o.strategyName} · ${o.tfLabel}" + (if (o.account != null) " · ${o.accountName.ifBlank { state.accounts.get(o.account)?.name ?: "сметка" }}" else ""),
            fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp))
        NowBox(step) {
            if (step.detail.isNotBlank()) NowText(step.detail)
            LevelsRow(o.pair, vm, listOf(Triple(o.name, o.entry, MaterialTheme.colorScheme.onSurface), Triple("Стоп", o.stop, Sell),
                Triple(if (o.tp2 != null) "Цел 1" else "Цел", o.tp1, Buy), Triple("Цел 2", o.tp2, Buy)))
        }
        Hint("Сложена ${MarketTime.label(o.placedAt, state.now)}" + (when (o.levels) { Levels.STRATEGY -> " · следва стратегията"; Levels.MIXED -> " · стоп по стратегията, мои цели"; Levels.MINE -> " · моите нива" }) +
            " · изпълнението я прави сделка в „Моите“ сама, по цените, които виждам.", Muted)
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (step.tone >= 0) Button(onClick = { filling = !filling }) { Text("✅ Изпълни се") }
            OutlinedButton(onClick = { deleting = true }) { Text("🗑 Изтрих я") }
            step.ack?.let { key -> OutlinedButton(onClick = { vm.ackTrade(o.id, key, TradeGuide.Act.DONE) }) { Text("Оставям я") } }
            if (s != null) OutlinedButton(onClick = { vm.openChart(s) }) { Text("📈") }
        }
        if (filling) FillOrderForm(o, state, vm) { filling = false }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Изтри ли я при брокера?") },
        text = { Text("Махам ${o.name} ${num(o.lots)} лота на ${px(o.entry, o.pair)} оттук. Ако сигналът още важи, пак ще е в „Сега“.") },
        confirmButton = { TextButton(onClick = { vm.deleteOrder(o.id); deleting = false }) { Text("Да, изтрих я", color = Sell) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Отказ") } })
}

/** „✅ Изпълни се“: цената, на която брокерът изпълни поръчката. Другата поръчка по сигнала (ако има) се маха. */
@Composable
private fun FillOrderForm(o: MyOrder, state: UiState, vm: MainViewModel, onDismiss: () -> Unit) {
    var price by rememberSaveable(o.id + "fp") { mutableStateOf(plain(o.entry, o.pair)) }
    val p = parse(price)
    val other = state.trades.orders.filter { it.id != o.id && it.signalId == o.signalId && it.account == o.account && it.dir != o.dir }
    InlineForm("✅ Изпълни се · ${o.pairName}",
        content = {
            Column {
                Hint("Цената, на която брокерът изпълни поръчката (при прескок може да е малко по-различна от ${px(o.entry, o.pair)}).")
                NumberField("Цена на изпълнение", price, Modifier.fillMaxWidth()) { price = it }
                if (other.isNotEmpty()) Hint("Изтрий и другата поръчка при брокера (" + other.joinToString { "${it.name} на ${px(it.entry, it.pair)}" } + ") — тук я махам.", Warn)
            }
        },
        confirm = { Button(onClick = { vm.fillOrder(o.id, p!!); onDismiss() }, enabled = p != null && p > 0) { Text("Запиши сделката") } },
        dismiss = { TextButton(onClick = onDismiss) { Text("Отказ") } })
}

/** Второто предупреждение за новината — във „Влязох“ и „Сложих поръчката“, преди записа. */
@Composable
internal fun NewsWarning(n: TradeGuide.NewsAhead, pair: String, now: Long, order: Boolean) {
    val c = if (n.level == TradeGuide.Level.HIGH) Sell else Warn
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).background(c.copy(alpha = 0.1f), RoundedCornerShape(10.dp))
        .border(1.dp, c.copy(alpha = 0.5f), RoundedCornerShape(10.dp)).padding(10.dp)) {
        Text("📰 Внимание: новина по пътя на сделката", color = c, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(TradeGuide.newsLine(n, pair, now), fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
        Text(when {
            n.level == TradeGuide.Level.HIGH && order -> "Поръчка близо до цената може да се задейства от скока. По-сигурно: сложи я след новината — сигналът ще е в „Сега“, ако още важи."
            n.level == TradeGuide.Level.HIGH -> "По-сигурно: изчакай новината и влез след нея — сигналът ще е в „Сега“, ако още важи."
            else -> "Ако влезеш — ${TradeGuide.NEWS_LEAD} мин преди новината ще ти кажа какво да направиш: стоп на входа, затвори или държи."
        }, fontSize = 13.sp, lineHeight = 18.sp, color = c, modifier = Modifier.padding(top = 4.dp))
    }
}
