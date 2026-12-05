package bg.tradepulse24.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.Calendar
import bg.tradepulse24.engine.CalendarEvent
import bg.tradepulse24.engine.Headline
import bg.tradepulse24.engine.Impact
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime

@Composable
fun NewsScreen(state: UiState, vm: MainViewModel, initialTab: Int = 0) {
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    val speaking by vm.voice.speaking.collectAsState()
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf("Календар", "Заглавия", "Обзор").forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (speaking) Button(onClick = { vm.stopSpeaking() }) { Text("⏹ Спри") }
            else Button(onClick = { vm.readNews() }) { Text("🔊 Прочети новините") }
            if (state.refreshing) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            else OutlinedButton(onClick = { vm.refresh() }) { Text("Обнови") }
        }
        when (tab) {
            0 -> CalendarTab(state, vm)
            1 -> HeadlinesTab(state)
            else -> BriefTab(state, vm)
        }
    }
}

@Composable
private fun CalendarTab(state: UiState, vm: MainViewModel) {
    var level by rememberSaveable { mutableIntStateOf(0) }
    val from = state.now - 18 * 3600
    val events = state.calendar.events.filter { e ->
        e.time >= from && e.currency in Instruments.CURRENCIES && when (level) { 0 -> e.impact == "high"; 1 -> e.impact == "high" || e.impact == "medium"; else -> true }
    }
    LazyVerticalGrid(GridCells.Adaptive(380.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fullLine("filter") {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Важни", "Средни и важни", "Всички").forEachIndexed { i, t -> FilterChip(selected = level == i, onClick = { level = i }, label = { Text(t) }) }
                }
                val updated = state.calendar.updated
                Hint(if (updated > 0) "Календар ForexFactory · обновен ${MarketTime.label(updated, state.now)} · часовете са по София" else "Календарът още не е изтеглен. Натисни „Обнови“.")
                state.calendar.error?.let { Hint("⚠ $it", Warn) }
            }
        }
        // Първо предстоящите (от най-близката), после излезлите — най-новите горе и ясно отбелязани като минали.
        val upcoming = events.filter { it.time > state.now }.sortedBy { it.time }
        val past = events.filter { it.time <= state.now }.sortedByDescending { it.time }
        fun dayLabel(t: Long) = when (MarketTime.dayKey(t)) {
            MarketTime.dayKey(state.now) -> "Днес"; MarketTime.dayKey(state.now + 86400) -> "Утре"; MarketTime.dayKey(state.now - 86400) -> "Вчера"
            else -> MarketTime.sofia(t).let { "%02d.%02d".format(it.dayOfMonth, it.monthValue) }
        }
        fullLine("h-up") { SectionTitle(if (upcoming.isEmpty()) "Предстоящи · няма" else "Предстоящи") }
        var lastDay = ""
        for (e in upcoming) {
            val day = MarketTime.dayKey(e.time)
            if (day != lastDay) {
                lastDay = day
                fullLine("d-$day") { Text(dayLabel(e.time), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            item(key = e.id) { EventCard(e, state, vm) }
        }
        if (past.isNotEmpty()) {
            fullLine("h-past") { SectionTitle("Вече излезли · последните 18 часа") }
            items(past, key = { "p-" + it.id }) { EventCard(it, state, vm) }
        }
        if (events.isEmpty()) fullLine("empty") { Panel { Hint("Няма събития с избраната важност за следващите дни.") } }
    }
}

/** „5 мин“, „2 ч 10 мин“, „1 ден 3 ч“. */
fun span(seconds: Long): String {
    val m = (seconds / 60).coerceAtLeast(1)
    return when {
        m < 60 -> "$m мин"
        m < 24 * 60 -> "${m / 60} ч" + (if (m % 60 > 0) " ${m % 60} мин" else "")
        else -> "${m / 1440} " + (if (m / 1440 == 1L) "ден" else "дни") + (if ((m % 1440) / 60 > 0) " ${(m % 1440) / 60} ч" else "")
    }
}

private fun dayWord(t: Long, now: Long) = if (MarketTime.dayKey(t) == MarketTime.dayKey(now)) "" else "вчера, "

@Composable
private fun EventCard(e: CalendarEvent, state: UiState, vm: MainViewModel) {
    var open by rememberSaveable(e.id) { mutableStateOf(false) }
    val surprise = Calendar.surprise(e, state.calendar.history)
    val soon = e.time > state.now && e.time - state.now < 3600
    Panel(Modifier.animateContentSize().clickable { open = !open }, border = if (soon) impactColor(e.impact) else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(MarketTime.sofia(e.time).let { "%02d:%02d".format(it.hour, it.minute) }, fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp),
                color = if (e.time <= state.now) Muted else MaterialTheme.colorScheme.onSurface)
            Pill(e.currency, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Pill(impactText(e.impact), impactColor(e.impact))
            Spacer(Modifier.weight(1f))
            val diff = e.time - state.now
            when {
                diff <= 0 -> Text("излезе ${dayWord(e.time, state.now)}преди ${span(-diff)}", color = Muted, fontSize = 12.sp)
                soon -> Text("след ${span(diff)}", color = Warn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                diff < 24 * 3600 -> Text("след ${span(diff)}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
        }
        Text(e.titleBg.ifEmpty { e.title }, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        if (e.titleBg.isNotEmpty()) Hint(e.title)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Stat("Прогноза", e.forecast.ifBlank { "—" })
            Stat("Предишна", e.previous.ifBlank { "—" })
            val waiting = e.actual == null && e.time <= state.now
            Stat("Резултат", e.actual ?: if (!waiting) "—" else if (state.now - e.time < 45 * 60) "чака се" else "няма данни",
                when { surprise?.good == true -> Buy; surprise?.good == false -> Sell; waiting -> Muted; else -> MaterialTheme.colorScheme.onSurface }, width = 130.dp)
        }
        e.source?.let { Hint("Резултатът е от заглавие на $it", Muted) }
        if (e.actual == null && e.time <= state.now && state.now - e.time >= 45 * 60 && e.impact != "holiday")
            Hint("Безплатният календар не дава резултати. Търси се в новинарските заглавия — за тази новина не излезе такова.", Muted)
        surprise?.let { Hint(it.text + (it.z?.let { z -> " (z ${num(z, 1)})" } ?: ""), when (it.good) { true -> Buy; false -> Sell; null -> Muted }) }
        ImpactBlock(e, state, open)
        if (open) {
            if (e.explain.isNotBlank()) Text(e.explain, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { vm.readEvent(e) }) { Text("🔊 Прочети") }
                if (state.explaining == e.id) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
                else if (state.keys["groq"] == true || state.keys["gemini"] == true) OutlinedButton(onClick = { vm.explain(e) }) {
                    Text(if ((if (e.released || e.time <= state.now) e.aiAfter else e.aiBefore) == null) "✨ Обясни с AI" else "✨ Обясни пак")
                }
            }
            if (state.keys["groq"] != true && state.keys["gemini"] != true) Hint("За обяснение с AI добави ключ за Groq или Gemini в Настройки.", Muted)
        }
    }
}

/**
 * Как новината засяга валутите: по правила (винаги), твоите сигнали по засегнатите двойки и обяснение от AI, ако има.
 * Преди новината — какво следва при по-добро и по-лошо; след нея — какво обикновено следва от излезлия резултат.
 */
@Composable
private fun ImpactBlock(e: CalendarEvent, state: UiState, open: Boolean) {
    val outlook = Impact.outlook(e) ?: return
    val after = Impact.after(e)
    Column(Modifier.padding(top = 6.dp)) {
        if (after != null) {
            Text(after, fontSize = 13.sp, color = when (Impact.good(e)) { true -> Buy; false -> Sell; null -> MaterialTheme.colorScheme.onSurfaceVariant })
            if (open) { Hint(outlook.better); if (outlook.worse.isNotBlank()) Hint(outlook.worse) }
        } else {
            Text(outlook.better, fontSize = 13.sp, color = if (outlook.kind == Impact.Kind.HOLIDAY) Warn else Buy)
            if (outlook.worse.isNotBlank()) Text(outlook.worse, fontSize = 13.sp, color = Sell)
        }
        val recent = e.time > state.now - 3 * 3600
        if (recent) {
            val mine = state.run?.signals.orEmpty().filter { it.current && Impact.sign(it.pair, e.currency) != 0 }
            for (sig in mine.take(if (open) 6 else 2)) Impact.forSignal(sig, e)?.let {
                Text("⚠ Твой сигнал ${sig.pairName.ifEmpty { sig.pair }} · ${sig.strategyName}: $it", fontSize = 13.sp, color = Warn, modifier = Modifier.padding(top = 2.dp))
            }
            if (!open && mine.size > 2) Hint("… и още ${mine.size - 2} сигнала — докосни за всички", Muted)
        }
        val ai = if (after != null || e.time <= state.now) e.aiAfter ?: e.aiBefore else e.aiBefore
        if (ai != null) {
            val label = if (ai == e.aiAfter) "AI след новината" else "AI преди новината"
            if (open) { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Info, modifier = Modifier.padding(top = 6.dp)); Text(ai, fontSize = 13.sp, lineHeight = 19.sp) }
            else Hint("✨ $label — докосни, за да го прочетеш", Info)
        }
        if (open) Hint("Обичайната реакция по правилата, не гаранция: пазарът понякога вече е заложил резултата или гледа ревизиите.", Muted)
    }
}

@Composable
private fun HeadlinesTab(state: UiState) {
    var important by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val items = state.headlines.items.filter { !important || it.impact == "high" || it.impact == "medium" }.take(150)
    LazyVerticalGrid(GridCells.Adaptive(380.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fullLine("filter") {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !important, onClick = { important = false }, label = { Text("Всички") })
                    FilterChip(selected = important, onClick = { important = true }, label = { Text("Само важните") })
                }
                val failed = state.headlines.status.filterValues { !it.ok }
                Hint("Източници: " + state.settings.feeds.filter { it.enabled }.joinToString { it.name } + (if (state.headlines.updated > 0) " · ${MarketTime.label(state.headlines.updated, state.now)}" else ""))
                if (failed.isNotEmpty()) Hint("Не отговориха: " + failed.keys.joinToString { id -> state.settings.feeds.firstOrNull { it.id == id }?.name ?: id }, Warn)
                if (state.keys["groq"] != true && state.keys["gemini"] != true) Hint("Добави AI ключ, за да се превеждат заглавията и да се оценява важността им.", Warn)
            }
        }
        items(items, key = { it.id }) { h -> HeadlineCard(h, state.now) { if (h.link.isNotBlank()) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(h.link))) } } }
        if (items.isEmpty()) fullLine("empty") { Panel { Hint("Няма заглавия. Натисни „Обнови“ или включи източници от Настройки.") } }
    }
}

@Composable
private fun HeadlineCard(h: Headline, now: Long, open: () -> Unit) {
    Panel(Modifier.clickable(onClick = open)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Hint("${MarketTime.label(h.time, now)} · ${h.source}")
            Spacer(Modifier.weight(1f))
            if (h.impact != null) Pill(impactText(h.impact), impactColor(h.impact))
        }
        Text(h.titleBg ?: h.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        if (h.titleBg != null) Hint(h.title)
        if (h.tone.isNotEmpty() || h.currencies.isNotEmpty()) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (h.tone.isNotEmpty()) for ((c, v) in h.tone) Pill("$c ${if (v > 0) "▲" else "▼"}", if (v > 0) Buy else Sell)
            else for (c in h.currencies.take(4)) Pill(c, Muted)
        }
        h.why?.takeIf { it.isNotBlank() }?.let { Hint(it, MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun BriefTab(state: UiState, vm: MainViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Panel {
            Text("Обзор от Пулс", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            if (state.brief.text.isNotBlank()) {
                Hint("Направен в ${MarketTime.label(state.brief.time, state.now)} (преди ${span(state.now - state.brief.time)}) · ${state.brief.model}")
                if (state.now - state.brief.time > 3 * 3600)
                    Hint("⚠ Обзорът е стар — часовете в него са от момента, в който е направен, и част от събитията вече са минали. Натисни „Нов обзор“ за свеж.", Warn)
                Spacer(Modifier.height(8.dp))
                Text(state.brief.text, fontSize = 15.sp, lineHeight = 22.sp)
            } else Hint("Още няма обзор. Автоматично се прави в делничните дни около ${state.settings.briefHour}:00 или с бутона долу.")
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.briefWorking) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                else Button(onClick = { vm.makeBrief(true) }) { Text("Нов обзор + глас") }
                if (state.brief.text.isNotBlank()) OutlinedButton(onClick = { vm.speak(state.brief.text) }) { Text("🔊 Прочети") }
            }
        }
        Spacer(Modifier.height(8.dp))
        Hint("Обзорът ползва само данните в приложението: календара, заглавията, активните сигнали и цените. AI няма достъп до интернет и може да греши.")
    }
}
