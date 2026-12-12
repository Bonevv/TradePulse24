package bg.tradepulse24.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.app.Secrets
import bg.tradepulse24.engine.AiClient
import bg.tradepulse24.engine.CalendarSources
import bg.tradepulse24.engine.PriceSources
import bg.tradepulse24.engine.Results

/** Страниците на Настройки: начален списък с категории, всяка се отваря отделно. */
internal enum class SettingsPage(val icon: String, val title: String, val tint: Color, val guide: Guide?) {
    STRATEGIES("📊", "Стратегии", Gold, null),
    BROKER("🏦", "Моят брокер и часове", Info, null),
    KEYS("🔑", "Ключове", Warn, Guides.KEYS),
    PRICES("📈", "Цени и графики", Buy, Guides.PRICES),
    CALENDAR("📅", "Календар", Info, Guides.CALENDAR),
    RESULTS("🎯", "Резултати от новините", Medium, Guides.RESULTS),
    FEEDS("📰", "Заглавия", Info, Guides.FEEDS),
    AI("✨", "AI", Color(0xFFB39DFF), Guides.AI),
    VOICE("🔊", "Глас", Buy, null),
    ALERTS("🔔", "Известия", Warn, null),
    UPDATES("⬇️", "Обновления", Info, null),
    STATUS("🩺", "Състояние", Buy, null),
}

private data class Summary(val text: String, val color: Color = Muted)

private fun summary(page: SettingsPage, state: UiState): Summary {
    val s = state.settings
    val keys = state.keyset()
    return when (page) {
        SettingsPage.STRATEGIES -> state.selection.size.let { n ->
            val style = when (s.tradeStyle) { "day" -> " · само дневни"; "swing" -> " · само суинг"; else -> "" }
            if (n == 0) Summary("Не следиш нито една — няма да има сигнали", Warn)
            else Summary("Следиш $n · кои дават сигнали и с какъв шанс$style")
        }
        SettingsPage.BROKER -> Summary(brokerSummary(s))
        SettingsPage.KEYS -> {
            val saved = (Secrets.ALL - Secrets.GITHUB).count { state.keys[it] == true }
            if (!keys.hasPrices) Summary("Няма ключ за цени — нужен е поне един", Warn) else Summary("$saved запазени · криптирани само в телефона")
        }
        SettingsPage.PRICES -> s.prices(keys).let { list ->
            if (list.isEmpty()) Summary("Няма включен източник с ключ", Warn)
            else Summary("Основен: ${PriceSources.NAMES[list[0]]}" + (if (list.size > 1) " · резерв: " + list.drop(1).joinToString { PriceSources.NAMES[it].orEmpty() } else ""))
        }
        SettingsPage.CALENDAR -> s.calendars(keys).let { list ->
            val errors = list.count { state.calendar.sources[it]?.error != null }
            Summary(list.joinToString(" + ") { CalendarSources.name(it).substringBefore(" (") } + if (errors > 0) " · грешки: $errors" else "", if (errors > 0) Warn else Muted)
        }
        SettingsPage.RESULTS -> Summary(s.results().joinToString(" → ") { Results.NAMES[it].orEmpty().substringBefore(" (") })
        SettingsPage.FEEDS -> {
            val on = s.feeds.count { it.enabled }
            val bad = s.feeds.count { it.enabled && state.headlines.status[it.id]?.ok == false }
            Summary("$on включени" + if (bad > 0) " · с грешка: $bad" else "", if (bad > 0) Warn else Muted)
        }
        SettingsPage.AI -> s.aiOrder.filter { state.keys[it] == true }.let { list ->
            if (list.isEmpty()) Summary("Няма ключ — въпросите и преводът не работят", Warn)
            else Summary("Отговаря: ${AiClient.NAMES[list[0]]}" + (if (list.size > 1) " · резерв: ${list.size - 1}" else "") + " · платени днес ${state.paidToday}/${s.paidAiLimit}")
        }
        SettingsPage.VOICE -> Summary(if (s.voiceOn) "Включен · тихи часове ${s.quietFrom}:00–${s.quietTo}:00" else "Изключен")
        SettingsPage.ALERTS -> Summary(listOfNotNull("сигнали".takeIf { s.notifySignals }, "новини".takeIf { s.notifyEvents }).joinToString(" и ").ifEmpty { "изключени" } +
            if (s.eventMinutes > 0) " · напомняне ${s.eventMinutes} мин преди" else "")
        SettingsPage.UPDATES -> state.update?.let { Summary("Има нова версия: ${it.name}", Info) } ?: Summary("Версия ${state.versionName}")
        SettingsPage.STATUS -> statusProblems(state).let { n -> if (n > 0) Summary("$n източника с проблем или пауза", Warn) else Summary("Всички източници работят") }
    }
}

@Composable
internal fun SettingsHome(state: UiState, open: (SettingsPage) -> Unit) {
    Text("Настройки", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
    Hint("Всеки избор има „?“ с пълно описание: цена, как се включва, какво да очакваш и с кое се комбинира.")
    Group("Търговия", listOf(SettingsPage.STRATEGIES, SettingsPage.BROKER), state, open)
    Group("Източници на данни", listOf(SettingsPage.KEYS, SettingsPage.PRICES, SettingsPage.CALENDAR, SettingsPage.RESULTS, SettingsPage.FEEDS, SettingsPage.AI), state, open)
    Group("Приложение", listOf(SettingsPage.VOICE, SettingsPage.ALERTS, SettingsPage.UPDATES, SettingsPage.STATUS), state, open)
}

@Composable
private fun Group(title: String, pages: List<SettingsPage>, state: UiState, open: (SettingsPage) -> Unit) {
    SectionTitle(title.uppercase())
    Panel {
        pages.forEachIndexed { i, p ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 52.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val sum = summary(p, state)
            Row(Modifier.fillMaxWidth().clickable { open(p) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).background(p.tint.copy(alpha = 0.14f), RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                    Text(p.icon, fontSize = 18.sp)
                }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(p.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(sum.text, fontSize = 12.sp, color = sum.color, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
                }
                if (sum.color == Warn) Box(Modifier.padding(end = 8.dp).size(8.dp).background(Warn, CircleShape))
                Text("›", fontSize = 24.sp, color = Muted)
            }
        }
    }
}

/** Горната лента на отворена страница: назад, заглавие и „?“. */
@Composable
internal fun PageHeader(page: SettingsPage, back: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).clickable(onClick = back), contentAlignment = Alignment.Center) {
            Text("‹", fontSize = 26.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(bottom = 3.dp))
        }
        Text(page.icon + "  " + page.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 12.dp))
        HelpIcon(page.guide)
    }
    if (page == SettingsPage.KEYS) Hint("Пазят се криптирани само в този телефон (Android Keystore).")
}
