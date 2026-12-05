package bg.tradepulse24.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.app.Secrets
import bg.tradepulse24.engine.AiClient
import bg.tradepulse24.engine.Claude
import bg.tradepulse24.engine.DataKeys
import bg.tradepulse24.engine.Feed
import bg.tradepulse24.engine.Feeds
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.Results
import bg.tradepulse24.engine.Settings

internal data class KeyInfo(val name: String, val title: String, val why: String, val url: String, val urlText: String)

private data class KeyGroup(val id: String, val title: String, val hint: String, val keys: List<KeyInfo>, val open: Boolean)

private val KEY_GROUPS = listOf(
    KeyGroup("prices", "Цени", "Нужен е поне един. Без него сигналите спират.", listOf(
        KeyInfo(Secrets.TIINGO, "Tiingo — цени (основен)", "Безплатно: 50 заявки на час, 1000 на ден. Стига за 8 инструмента на 15 минути.", "https://www.tiingo.com/account/api/token", "tiingo.com → Account → API Token"),
        KeyInfo(Secrets.TWELVE, "Twelve Data — цени (резерв + дневни свещи)", "Безплатно: 800 заявки на ден, 8 в минута.", "https://twelvedata.com/account/api-keys", "twelvedata.com → API Keys"),
    ), true),
    KeyGroup("free-ai", "Безплатен AI", "За превода и оценката на заглавията (много заявки) — само тези два. И за въпросите, ако няма платен.", listOf(
        KeyInfo(Secrets.GROQ, "Groq", "Безплатно, бърз. Ключът започва с gsk_.", "https://console.groq.com/keys", "console.groq.com → API Keys"),
        KeyInfo(Secrets.GEMINI, "Gemini", "Безплатно от Google AI Studio.", "https://aistudio.google.com/apikey", "aistudio.google.com → Get API key"),
    ), true),
    KeyGroup("paid-ai", "Платен AI (по желание)", "Само за въпросите към Пулс, „Обясни с AI“ и сутрешния обзор — по реда в раздел AI, с дневен лимит. Плащаш директно на услугата.", listOf(
        KeyInfo(AiClient.OPENAI, "OpenAI (ChatGPT)", "Плащане според използването. Автоматично: най-новият „mini“ модел.", "https://platform.openai.com/api-keys", "platform.openai.com → API keys"),
        KeyInfo(AiClient.CLAUDE, "Claude (Anthropic)", "Плащане според използването. По подразбиране ${Claude.DEFAULT_MODEL} — най-способният и най-скъп; по-евтини: ${Claude.CHEAPER.joinToString(", ")}.", "https://console.anthropic.com/settings/keys", "console.anthropic.com → API Keys"),
        KeyInfo(AiClient.MISTRAL, "Mistral", "Има безплатен план „Experiment“ с ограничения. По подразбиране mistral-small-latest.", "https://console.mistral.ai/api-keys", "console.mistral.ai → API Keys"),
        KeyInfo(AiClient.DEEPSEEK, "DeepSeek", "Евтин, с предплащане. По подразбиране deepseek-chat.", "https://platform.deepseek.com/api_keys", "platform.deepseek.com → API keys"),
        KeyInfo(AiClient.XAI, "xAI (Grok)", "Плащане според използването. Автоматично: най-новият бърз модел.", "https://console.x.ai", "console.x.ai → API Keys"),
        KeyInfo(AiClient.OPENROUTER, "OpenRouter", "Един ключ за много модели. По подразбиране openrouter/auto; моделите с „:free“ са безплатни.", "https://openrouter.ai/keys", "openrouter.ai → Keys"),
        KeyInfo(AiClient.CUSTOM, "Друг (съвместим с OpenAI)", "Всяка услуга с адрес …/chat/completions. Адресът и моделът се задават в раздел AI.", "", ""),
    ), false),
    KeyGroup("data", "Данни (по желание)", "Резултати от календара и още новини. Всичко работи и без тях.", listOf(
        KeyInfo(DataKeys.JBLANKED, "JBlanked — резултати от календара", "Готови резултати за събитията на ForexFactory. Пита се само когато има излязла новина без резултат.", "https://www.jblanked.com/news/api/docs/calendar/", "jblanked.com → News API"),
        KeyInfo(DataKeys.FMP, "FMP — икономически календар", "Резултати с точен час. Безплатният план може да не включва календара — „Провери“ ще покаже.", "https://site.financialmodelingprep.com/developer/docs", "financialmodelingprep.com → API key"),
        KeyInfo(DataKeys.FINNHUB, "Finnhub — Forex новини", "Безплатно: 60 заявки в минута. Включи го и в Източници на заглавия.", "https://finnhub.io/dashboard", "finnhub.io → Dashboard"),
        KeyInfo(DataKeys.ALPHA_VANTAGE, "Alpha Vantage — новини с тон", "Безплатно: 25 заявки на ден; приложението пита най-много на 2 часа.", "https://www.alphavantage.co/support/#api-key", "alphavantage.co → Get free API key"),
    ), false),
)

@Composable
internal fun KeysSection(state: UiState, vm: MainViewModel) {
    val context = LocalContext.current
    for (g in KEY_GROUPS) {
        var open by rememberSaveable(g.id) { mutableStateOf(g.open || g.keys.any { state.keys[it.name] == true }) }
        val saved = g.keys.count { state.keys[it.name] == true }
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (open) "▾ " else "▸ ") + g.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Pill("$saved от ${g.keys.size}", if (saved > 0) Buy else Muted)
        }
        if (open) {
            Hint(g.hint)
            for (k in g.keys) KeyField(k, state.keys[k.name] == true, state.checking == k.name, vm) {
                if (k.url.isNotEmpty()) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(k.url))) }
            }
        }
    }
}

private fun Settings.withModel(p: String, model: String): Settings = when (p) {
    AiClient.GROQ -> copy(groqModel = model)
    AiClient.GEMINI -> copy(geminiModel = model)
    else -> copy(aiModels = if (model.isBlank()) aiModels - p else aiModels + (p to model))
}

private fun <T> List<T>.move(i: Int, by: Int): List<T> {
    val j = i + by
    if (i !in indices || j !in indices) return this
    return toMutableList().also { val x = it[i]; it[i] = it[j]; it[j] = x }
}

@Composable
internal fun AiOrderSection(state: UiState, vm: MainViewModel) {
    val s = state.settings
    fun set(change: (Settings) -> Settings) = vm.updateSettings(change)
    Text("Ред на доставчиците", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    Hint("Въпроси, обяснения и обзор: първият с ключ; при грешка, отказ или лимит — следващият. Заглавията — винаги само Groq/Gemini.")
    val order = s.aiOrder
    for ((i, p) in order.withIndex()) {
        val has = state.keys[p] == true
        val free = p in AiClient.FREE
        Column(Modifier.padding(vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}.", color = Muted, modifier = Modifier.width(26.dp))
                Text(AiClient.NAMES[p] ?: p, fontWeight = if (has) FontWeight.SemiBold else FontWeight.Normal, color = if (has) androidx.compose.material3.MaterialTheme.colorScheme.onSurface else Muted)
                Pill(if (free) "безплатен" else "платен", if (free) Buy else Info, Modifier.padding(start = 6.dp))
                if (!has) Hint("  няма ключ")
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                TextButton(onClick = { set { it.copy(aiOrder = order.move(i, -1)) } }, enabled = i > 0) { Text("↑") }
                TextButton(onClick = { set { it.copy(aiOrder = order.move(i, 1)) } }, enabled = i < order.size - 1) { Text("↓") }
            }
            if (has) {
                val auto = AiClient.DEFAULT_MODEL[p]?.let { "празно = $it" } ?: if (p == AiClient.CUSTOM) "задължително" else "празно = автоматично"
                ModelField("Модел ($auto)", s.model(p)) { v -> set { it.withModel(p, v) } }
                if (p == AiClient.CUSTOM) {
                    var base by rememberSaveable(s.customAiBase) { mutableStateOf(s.customAiBase) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                        OutlinedTextField(base, { base = it.trim() }, Modifier.weight(1f), singleLine = true, label = { Text("Адрес (https://…/v1 или …/chat/completions)", fontSize = 12.sp) })
                        TextButton(onClick = { set { it.copy(customAiBase = base) } }, enabled = base != s.customAiBase) { Text("OK") }
                    }
                    if (s.customAiBase.isNotBlank() && AiClient.customUrl(s.customAiBase) == null) Hint("Адресът трябва да започва с https://", Warn)
                }
            }
        }
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Text("Дневен лимит на платените заявки", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in listOf(20, 50, 100, 200, 500)) FilterChip(s.paidAiLimit == n, { set { it.copy(paidAiLimit = n) } }, label = { Text("$n") })
    }
    Hint("Днес: ${state.paidToday} от ${s.paidAiLimit}. При лимита въпросите минават на безплатните (ако има ключ). Броячът се нулира в полунощ по София.",
        if (state.paidToday >= s.paidAiLimit) Warn else Muted)
}

@Composable
internal fun ResultsSection(state: UiState, vm: MainViewModel) {
    val s = state.settings
    fun set(change: (Settings) -> Settings) = vm.updateSettings(change)
    Hint("Безплатният календар на ForexFactory няма резултати. Те се търсят от източниците по-долу — по-горният заменя по-долния, ако резултатът се различава. " +
        "Ако самият календар даде резултата, той е с предимство. При всяка новина пише откъде е резултатът.")
    val order = s.resultOrder
    for ((i, r) in order.withIndex()) {
        val on = r !in s.resultOff
        val needsKey = r == Results.API && state.keys[DataKeys.JBLANKED] != true && state.keys[DataKeys.FMP] != true
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}.", color = Muted, modifier = Modifier.width(26.dp))
            Column(Modifier.weight(1f)) {
                Text(Results.NAMES[r] ?: r, fontSize = 14.sp, color = if (on) androidx.compose.material3.MaterialTheme.colorScheme.onSurface else Muted)
                Hint(Results.HINTS[r].orEmpty())
                if (on && needsKey) Hint("Няма ключ за JBlanked или FMP — пропуска се.", Warn)
            }
            TextButton(onClick = { set { it.copy(resultOrder = order.move(i, -1)) } }, enabled = i > 0) { Text("↑") }
            TextButton(onClick = { set { it.copy(resultOrder = order.move(i, 1)) } }, enabled = i < order.size - 1) { Text("↓") }
            Switch(on, { v -> set { it.copy(resultOff = if (v) it.resultOff - r else it.resultOff + r) } })
        }
    }
    state.calendar.resultsError?.let { Hint("Последна грешка при JBlanked/FMP: $it", Warn) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeedsSection(state: UiState, vm: MainViewModel) {
    val s = state.settings
    fun set(change: (Settings) -> Settings) = vm.updateSettings(change)
    fun change(id: String, f: (Feed) -> Feed) = set { cur -> cur.copy(feeds = cur.feeds.map { if (it.id == id) f(it) else it }) }
    for ((kind, title) in Feeds.KINDS) {
        val list = s.feeds.filter { it.kind == kind }
        if (list.isEmpty()) continue
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        if (kind == "official") Hint("Само за някои показатели (заетост, инфлация и др.) — резултатът се чете от текста на съобщението.")
        for (f in list) FeedRow(f, state, { v -> change(f.id) { it.copy(enabled = v) } },
            { url -> change(f.id) { it.copy(url = url, edited = true) } },
            { change(f.id) { d -> Feeds.DEFAULT.firstOrNull { it.id == d.id }?.let { d.copy(url = it.url, edited = false) } ?: d } },
            { set { cur -> cur.copy(feeds = cur.feeds.filter { it.id != f.id }) } })
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Text("Добави свой RSS", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("news") }
    var currency by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Име (по желание)", fontSize = 12.sp) })
    OutlinedTextField(url, { url = it.trim() }, Modifier.fillMaxWidth().padding(top = 4.dp), singleLine = true, label = { Text("Адрес на RSS или Atom (https://…)", fontSize = 12.sp) })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((k, t) in Feeds.KINDS) if (k != "api") FilterChip(kind == k, { kind = k }, label = { Text(t) })
    }
    if (kind == "official") {
        Hint("Валута на държавата (нужна, за да се сравни с календара):")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in Instruments.CURRENCIES.filter { it != "XAU" }) FilterChip(currency == c, { currency = c }, label = { Text(c) })
        }
    }
    val okUrl = url.startsWith("https://") || url.startsWith("http://")
    val exists = s.feeds.any { it.url.equals(url, true) }
    if (url.isNotEmpty() && !okUrl) Hint("Адресът трябва да започва с https://", Warn)
    if (exists) Hint("Този адрес вече е в списъка.", Warn)
    Button(onClick = {
        val feed = Feeds.custom(name, url, kind, if (kind == "official" && currency.isNotEmpty()) listOf(currency) else emptyList())
        set { it.copy(feeds = it.feeds + feed) }
        name = ""; url = ""; currency = ""
    }, enabled = okUrl && !exists && (kind != "official" || currency.isNotEmpty()), modifier = Modifier.padding(top = 6.dp)) { Text("Добави") }
    Hint("След добавяне натисни „Обнови“ — до източника ще пише OK или грешката.")
}

@Composable
private fun FeedRow(f: Feed, state: UiState, onEnable: (Boolean) -> Unit, onUrl: (String) -> Unit, onReset: () -> Unit, onDelete: () -> Unit) {
    val st = state.headlines.status[f.id]
    var edit by rememberSaveable(f.id) { mutableStateOf(false) }
    val api = f.kind == "api"
    val missingKey = api && state.keys[f.id] != true
    Column(Modifier.padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(f.name + (if (f.custom) " · твой" else "") + (if (f.edited) " · сменен адрес" else ""), fontSize = 14.sp)
                when {
                    missingKey -> Hint("Нужен е ключ (Ключове → Данни).", if (f.enabled) Warn else Muted)
                    st != null -> Hint(if (st.ok) "OK · ${st.count} заглавия · ${MarketTime.label(st.at, state.now)}" else "Грешка: ${st.error}", if (st.ok) Muted else Warn)
                    !f.checked -> Hint("Адресът не е проверен — включи го и виж дали отговаря.", Muted)
                }
            }
            if (!api) TextButton(onClick = { edit = !edit }) { Text(if (edit) "✕" else "✎", fontSize = 14.sp) }
            Switch(f.enabled, onEnable)
        }
        if (edit && !api) {
            var url by rememberSaveable(f.id, f.url) { mutableStateOf(f.url) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(url, { url = it.trim() }, Modifier.weight(1f), singleLine = true, label = { Text("Адрес", fontSize = 12.sp) })
                TextButton(onClick = { onUrl(url); edit = false }, enabled = url != f.url && url.startsWith("http")) { Text("OK") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (f.edited) TextButton(onClick = { onReset(); edit = false }) { Text("Върни стария адрес") }
                if (f.custom) TextButton(onClick = onDelete) { Text("Изтрий", color = Sell) }
            }
        }
    }
}
