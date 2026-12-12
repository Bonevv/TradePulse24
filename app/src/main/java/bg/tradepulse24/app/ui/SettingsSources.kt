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
import androidx.compose.ui.graphics.Color
import bg.tradepulse24.app.Secrets
import bg.tradepulse24.engine.AiClient
import bg.tradepulse24.engine.CalendarSources
import bg.tradepulse24.engine.Claude
import bg.tradepulse24.engine.DataKeys
import bg.tradepulse24.engine.Feed
import bg.tradepulse24.engine.Feeds
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.PriceSources
import bg.tradepulse24.engine.Results
import bg.tradepulse24.engine.Settings

/** Цена на услугата — показва се до всеки ключ и в реда на AI доставчиците. */
internal enum class Cost(val label: String, val color: Color) {
    FREE("безплатно", Buy),
    PARTLY("частично безплатно", Info),
    PAID("платено", Medium),
    CHECK("цената не е потвърдена", Muted),
    DEPENDS("зависи от услугата", Muted),
}

internal data class KeyInfo(val name: String, val title: String, val cost: Cost, val price: String, val why: String, val url: String, val urlText: String)

private data class KeyGroup(val id: String, val title: String, val hint: String, val keys: List<KeyInfo>, val open: Boolean)

private val KEY_GROUPS = listOf(
    KeyGroup("prices", "Цени", "Нужен е поне един. Tiingo, Twelve Data и OANDA (демо) са безплатни. Редът е в Настройки → Цени и графики.", listOf(
        KeyInfo(Secrets.TIINGO, "Tiingo — цени (основен)", Cost.FREE, "Безплатен план: 50 заявки на час, 1000 на ден — стига за 8 инструмента на 15 минути.",
            "Основният източник на цени.", "https://www.tiingo.com/account/api/token", "tiingo.com → Account → API Token"),
        KeyInfo(Secrets.TWELVE, "Twelve Data — цени (резерв + дневни свещи)", Cost.FREE, "Безплатен план: 800 заявки на ден, 8 в минута.",
            "Резерв за цените и дневните свещи.", "https://twelvedata.com/account/api-keys", "twelvedata.com → API Keys"),
        KeyInfo(DataKeys.OANDA, "OANDA — цени от брокер (демо сметка)", Cost.FREE, "Демо сметката е безплатна. Токен: Manage API Access → Generate.",
            "Средната цена от брокера. Избери демо или истинска сметка в Настройки → Цени и графики.", "https://www.oanda.com/demo-account/tpa/personal_token", "oanda.com → Manage API Access"),
        KeyInfo(DataKeys.POLYGON, "Polygon / Massive — цени", Cost.PAID, "Безплатният им план е само до вчера и 5 заявки в минута — за сигнали трябва платен план за валути.",
            "Само ако вече плащаш. Форматът не е проверен с истински ключ — „Провери“ ще покаже.", "https://polygon.io/dashboard/api-keys", "polygon.io → API Keys"),
    ), true),
    KeyGroup("free-ai", "Безплатен AI", "За превода и оценката на заглавията (много заявки) — само тези два. И за въпросите, ако няма друг.", listOf(
        KeyInfo(Secrets.GROQ, "Groq", Cost.FREE, "Безплатно, с дневен лимит на заявките. Без карта.",
            "Бърз. Ключът започва с gsk_.", "https://console.groq.com/keys", "console.groq.com → API Keys"),
        KeyInfo(Secrets.GEMINI, "Gemini", Cost.FREE, "Безплатно, с дневен лимит. При безплатния план Google може да ползва заявките за подобряване на продуктите си.",
            "От Google AI Studio.", "https://aistudio.google.com/apikey", "aistudio.google.com → Get API key"),
    ), true),
    KeyGroup("paid-ai", "Още AI (по желание)", "Повечето са платени — до всеки пише цената. Ползват се само за въпросите към Пулс, „Обясни с AI“ и сутрешния обзор, по реда в раздел AI и с дневен лимит.", listOf(
        KeyInfo(AiClient.OPENAI, "OpenAI (ChatGPT)", Cost.PAID, "Само с предплатени кредити (карта). Плащаш според използването.",
            "Автоматично: най-новият „mini“ модел.", "https://platform.openai.com/api-keys", "platform.openai.com → API keys"),
        KeyInfo(AiClient.CLAUDE, "Claude (Anthropic)", Cost.PAID, "Само с предплатени кредити (карта). Плащаш според използването.",
            "По подразбиране ${Claude.DEFAULT_MODEL} — най-способният и най-скъп; по-евтини: ${Claude.CHEAPER.joinToString(", ")}.", "https://console.anthropic.com/settings/keys", "console.anthropic.com → API Keys"),
        KeyInfo(AiClient.MISTRAL, "Mistral", Cost.PARTLY, "Безплатен план „Experiment“ с ниски лимити (иска телефонен номер); над него — плащане според използването.",
            "По подразбиране mistral-small-latest.", "https://console.mistral.ai/api-keys", "console.mistral.ai → API Keys"),
        KeyInfo(AiClient.DEEPSEEK, "DeepSeek", Cost.PAID, "Предплащане: зареждаш сума. Много евтин.",
            "По подразбиране deepseek-chat.", "https://platform.deepseek.com/api_keys", "platform.deepseek.com → API keys"),
        KeyInfo(AiClient.XAI, "xAI (Grok)", Cost.PAID, "Предплатени кредити. Плащаш според използването.",
            "Автоматично: най-новият бърз модел.", "https://console.x.ai", "console.x.ai → API Keys"),
        KeyInfo(AiClient.OPENROUTER, "OpenRouter", Cost.PARTLY, "Ключът е безплатен. Безплатни са само моделите с „:free“ в името (с дневен лимит); другите искат кредити.",
            "Един ключ за много модели. По подразбиране openrouter/auto — той е платен; за безплатно впиши модел с „:free“.", "https://openrouter.ai/keys", "openrouter.ai → Keys"),
        KeyInfo(AiClient.CUSTOM, "Друг (съвместим с OpenAI)", Cost.DEPENDS, "Зависи от услугата, която впишеш.",
            "Всяка услуга с адрес …/chat/completions. Адресът и моделът се задават в раздел AI.", "", ""),
    ), false),
    KeyGroup("data", "Данни (по желание)", "Резултати от календара и още новини. Всичко работи и без тях.", listOf(
        KeyInfo(DataKeys.JBLANKED, "JBlanked — резултати от календара", Cost.CHECK, "Не успях да проверя цената им — виж в сайта. „Провери“ показва дали ключът работи.",
            "Готови резултати за събитията на ForexFactory. Пита се само когато има излязла новина без резултат.", "https://www.jblanked.com/news/api/docs/calendar/", "jblanked.com → News API"),
        KeyInfo(DataKeys.FMP, "FMP — календар и резултати", Cost.CHECK, "Има безплатен план, но календарът може да е само в платения. „Провери“ ще покаже.",
            "Резултати с точен час и (ако го включиш в Настройки → Календар) следващите 3 седмици.", "https://site.financialmodelingprep.com/developer/docs", "financialmodelingprep.com → API key"),
        KeyInfo(DataKeys.FINNHUB, "Finnhub — новини (и календар)", Cost.PARTLY, "Новините — безплатен план, 60 заявки в минута. Икономическият календар — само в платения.",
            "Включи го в Настройки → Заглавия; календара — в Настройки → Календар, ако плащаш.", "https://finnhub.io/dashboard", "finnhub.io → Dashboard"),
        KeyInfo(DataKeys.ALPHA_VANTAGE, "Alpha Vantage — новини с тон", Cost.FREE, "Безплатен план: 25 заявки на ден; приложението пита най-много на 2 часа.",
            "Включи го и в Настройки → Заглавия.", "https://www.alphavantage.co/support/#api-key", "alphavantage.co → Get free API key"),
        KeyInfo(DataKeys.TRADING_ECONOMICS, "Trading Economics — календар", Cost.PAID, "Само платен абонамент (гост достъпът е спрян).",
            "Календар за следващите 3 седмици. Включи го в Настройки → Календар.", "https://tradingeconomics.com/api/", "tradingeconomics.com → API"),
    ), false),
)

/** Цената по име на ключа или доставчика. */
internal val COST: Map<String, Cost> = KEY_GROUPS.flatMap { it.keys }.associate { it.name to it.cost }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeysSection(state: UiState, vm: MainViewModel) {
    val context = LocalContext.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (c in listOf(Cost.FREE, Cost.PARTLY, Cost.PAID, Cost.CHECK)) Pill(c.label, c.color)
    }
    Hint("Цените са според сайтовете на услугите и може да се променят. „Провери“ до ключа прави истинска заявка. „?“ до всеки ред показва пълното описание.")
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

/** Разменя местата на a и b (за стрелките, когато част от списъка е скрита под „Още“). */
private fun <T> List<T>.swap(a: T, b: T): List<T> {
    val i = indexOf(a); val j = indexOf(b)
    if (i < 0 || j < 0) return this
    return toMutableList().also { it[i] = b; it[j] = a }
}

/** „▸ Още N …“ / „▴ Скрий …“ — за платените и тези с ключ, когато не се ползват. */
@Composable
internal fun MoreToggle(open: Boolean, more: String, less: String, onToggle: () -> Unit) {
    TextButton(onClick = onToggle) { Text(if (open) "▴ $less" else "▸ $more", fontSize = 13.sp) }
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
    TipBox("Всички могат да имат ключ — отговаря първият, другите са резерв при грешка или лимит. Заглавията — винаги само Groq/Gemini.",
        "Groq + Gemini (безплатни). По желание един платен най-горе: Claude или OpenAI за качество, DeepSeek за най-ниска цена.")
    Text("Ред на доставчиците", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
    val order = s.aiOrder
    // Безплатните и тези с ключ — винаги; другите (повечето платени) — под „Още“, докато нямат ключ.
    var more by rememberSaveable { mutableStateOf(false) }
    val hidden = order.filter { state.keys[it] != true && it !in AiClient.FREE }
    val shown = if (more) order else order - hidden.toSet()
    for ((i, p) in shown.withIndex()) {
        val has = state.keys[p] == true
        val cost = COST[p] ?: if (p in AiClient.FREE) Cost.FREE else Cost.PAID
        SourceRow(AiClient.NAMES[p] ?: p, cost, if (has) "ключът е запазен" else "няма ключ", if (has) Buy else Muted, has, Guides.ai(p), rank = i + 1,
            onUp = if (i > 0) ({ set { it.copy(aiOrder = order.swap(p, shown[i - 1])) } }) else null,
            onDown = if (i < shown.size - 1) ({ set { it.copy(aiOrder = order.swap(p, shown[i + 1])) } }) else null,
            extra = if (!has) null else ({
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
            }))
    }
    if (hidden.isNotEmpty()) MoreToggle(more, "Още ${hidden.size} доставчици — повечето платени, без ключ", "Скрий доставчиците без ключ") { more = !more }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Text("Дневен лимит извън Groq и Gemini", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in listOf(20, 50, 100, 200, 500)) FilterChip(s.paidAiLimit == n, { set { it.copy(paidAiLimit = n) } }, label = { Text("$n") })
    }
    Hint("Днес: ${state.paidToday} от ${s.paidAiLimit}. Броят се заявките към всички освен Groq и Gemini (и към безплатната част на Mistral и OpenRouter). " +
        "При лимита въпросите минават на Groq/Gemini (ако има ключ). Броячът се нулира в полунощ по София.",
        if (state.paidToday >= s.paidAiLimit) Warn else Muted)
}

@Composable
internal fun ResultsSection(state: UiState, vm: MainViewModel) {
    val s = state.settings
    fun set(change: (Settings) -> Settings) = vm.updateSettings(change)
    TipBox("И четирите заедно — така е най-сигурно.", "Редът по подразбиране: официални → услуга с ключ → заглавия → AI (най-несигурен, затова последен).")
    Hint("Безплатният календар на ForexFactory няма резултати. Те се търсят от източниците по-долу — по-горният заменя по-долния, ако резултатът се различава. При всяка новина пише откъде е резултатът.")
    val order = s.resultOrder
    for ((i, r) in order.withIndex()) {
        val on = r !in s.resultOff
        val needsKey = r == Results.API && state.keys[DataKeys.JBLANKED] != true && state.keys[DataKeys.FMP] != true
        val cost = if (r == Results.API) Cost.CHECK else Cost.FREE
        SourceRow(Results.NAMES[r] ?: r, cost, if (on && needsKey) "няма ключ за JBlanked или FMP — пропуска се" else null, Warn, on, Guides.result(r), rank = i + 1,
            onUp = if (i > 0) ({ set { it.copy(resultOrder = order.move(i, -1)) } }) else null,
            onDown = if (i < order.size - 1) ({ set { it.copy(resultOrder = order.move(i, 1)) } }) else null,
            checked = on, onCheck = { v -> set { it.copy(resultOff = if (v) it.resultOff - r else it.resultOff + r) } },
            note = Results.HINTS[r])
    }
    state.calendar.resultsError?.let { Notice("Последна грешка при JBlanked/FMP: $it") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeedsSection(state: UiState, vm: MainViewModel) {
    val s = state.settings
    fun set(change: (Settings) -> Settings) = vm.updateSettings(change)
    fun change(id: String, f: (Feed) -> Feed) = set { cur -> cur.copy(feeds = cur.feeds.map { if (it.id == id) f(it) else it }) }
    TipBox("3–5 новинарски + централните банки + 1–2 статистики. Повече само забавят превода (AI превежда до 20 заглавия на проверка).",
        "FXStreet + investingLive (банки) + Google News: Forex; банките на валутите, които търгуваш; Статистика Канада.")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Pill(Cost.FREE.label, Cost.FREE.color)
        Hint("  Всички RSS са безплатни и без ключ. Finnhub и Alpha Vantage искат ключ (безплатен план).")
    }
    var moreApi by rememberSaveable { mutableStateOf(false) }
    for ((kind, title) in Feeds.KINDS) {
        val list = s.feeds.filter { it.kind == kind }
        if (list.isEmpty()) continue
        // Услугите с ключ (Finnhub, Alpha Vantage) — под „Още“, докато нито една няма ключ и не е включена.
        if (kind == "api" && list.none { it.enabled || state.keys[it.id] == true }) {
            MoreToggle(moreApi, "$title: ${list.joinToString { it.name.substringBefore(" ") }}", "Скрий услугите с ключ") { moreApi = !moreApi }
            if (!moreApi) continue
        }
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
                    missingKey -> Hint("Нужен е ключ — безплатен план (Ключове → Данни).", if (f.enabled) Warn else Muted)
                    st != null -> Hint(if (st.ok) "OK · ${st.count} заглавия · ${MarketTime.label(st.at, state.now)}" else "Грешка: ${st.error}", if (st.ok) Muted else Warn)
                    !f.checked -> Hint("Адресът не е проверен — включи го и виж дали отговаря.", Muted)
                }
            }
            HelpIcon(Guides.feed(f))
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

/** Източниците на цени: ред, включване, цена, състояние и „?“. */
@Composable
internal fun PriceSourcesSection(state: UiState, vm: MainViewModel) {
    val s = state.settings
    fun set(change: (Settings) -> Settings) = vm.updateSettings(change)
    TipBox("Колкото искаш, но наведнъж работи само първият с ключ — другите са резерв при отказ или лимит.",
        "Tiingo + Twelve Data (безплатни). OANDA демо — трети резерв или основен, ако търгуваш при OANDA. Polygon — само ако вече плащаш.")
    val order = PriceSources.normalize(s.priceOrder)
    val blocked = state.prices.blocked.filterValues { it.until > state.now }
    for ((i, p) in order.withIndex()) {
        val on = p !in s.priceOff
        val has = state.keys[p] == true
        val cost = if (p in PriceSources.FREE) Cost.FREE else Cost.PAID
        val (status, color) = when {
            !has -> "няма ключ — пропуска се" to Muted
            !on -> "изключен" to Muted
            blocked[p] != null -> "ограничен до ${MarketTime.label(blocked[p]!!.until, state.now)}" to Warn
            else -> "ключът е запазен" to Buy
        }
        SourceRow(PriceSources.NAMES[p] ?: p, cost, status, color, on && has, Guides.price(p), rank = i + 1,
            onUp = if (i > 0) ({ set { it.copy(priceOrder = order.move(i, -1)) } }) else null,
            onDown = if (i < order.size - 1) ({ set { it.copy(priceOrder = order.move(i, 1)) } }) else null,
            checked = on, onCheck = { v -> set { it.copy(priceOff = if (v) it.priceOff - p else it.priceOff + p) } },
            extra = if (p == PriceSources.OANDA && has) ({
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!s.oandaLive, { set { it.copy(oandaLive = false) } }, label = { Text("демо сметка") })
                    FilterChip(s.oandaLive, { set { it.copy(oandaLive = true) } }, label = { Text("истинска сметка") })
                }
            }) else null)
    }
    val sources = state.prices.quotes.values.map { it.source }.distinct()
    Hint(if (sources.isEmpty()) "Още няма изтеглени цени." else "Последните цени са от: " + sources.joinToString(), Muted)
    Hint("Не са вградени: TraderMade (безплатно ~1000 заявки на месец — не стигат) и cTrader (иска регистрирано приложение). Подробно — в „?“ горе.", Muted)
}

/** Източниците на календара: включване, цена, нужен ключ, последна проверка и „?“. */
@Composable
internal fun CalendarSourcesSection(state: UiState, vm: MainViewModel) {
    val s = state.settings
    fun set(change: (Settings) -> Settings) = vm.updateSettings(change)
    Notice("ForexFactory дава безплатно само текущата седмица (неделя – събота) — новата се появява в неделя. За следващите седмици включи още източници.")
    TipBox("Всички заедно — повторенията се махат автоматично.",
        "Безплатно: ForexFactory + Централни банки + ONS. За пълни следващи седмици с прогнози — ЕДИН платен (FMP или Finnhub).")
    // Тези с ключ (FMP, Finnhub, Trading Economics) — под „Още“, докато нямат ключ и са изключени.
    var more by rememberSaveable { mutableStateOf(false) }
    val hidden = CalendarSources.ALL.filter { id -> CalendarSources.KEY[id]?.let { state.keys[it] != true } == true && id !in s.calendarOn }
    for (id in CalendarSources.ALL) {
        if (!more && id in hidden) continue
        val on = id in s.calendarOn
        val key = CalendarSources.KEY[id]
        val hasKey = key == null || state.keys[key] == true
        val st = state.calendar.sources[id]
        val cost = when (id) { in CalendarSources.FREE -> Cost.FREE; CalendarSources.FMP -> Cost.CHECK; else -> Cost.PAID }
        val (status, color) = when {
            !hasKey -> "нужен е ключ (Ключове → Данни)" to (if (on) Warn else Muted)
            !on -> "изключен" to Muted
            st == null -> "още не е проверен" to Muted
            st.error != null -> "грешка: ${st.error}" to Warn
            else -> "OK · ${st.count} събития · ${MarketTime.label(st.ok, state.now)}" to Muted
        }
        SourceRow(CalendarSources.name(id), cost, status, color, on && hasKey, Guides.calendar(id),
            checked = on, onCheck = { v -> set { it.copy(calendarOn = if (v) it.calendarOn + id else it.calendarOn - id) } },
            note = if (id == CalendarSources.BANKS && on) "Датите стигат до ${CalendarSources.BANKS_UNTIL.monthValue}.${CalendarSources.BANKS_UNTIL.year}." else null)
    }
    if (hidden.isNotEmpty()) MoreToggle(more, "Още ${hidden.size} с ключ: ${hidden.joinToString { CalendarSources.name(it).substringBefore(" (") }}", "Скрий източниците без ключ") { more = !more }
}
