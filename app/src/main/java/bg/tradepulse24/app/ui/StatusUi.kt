package bg.tradepulse24.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.app.Alarm
import bg.tradepulse24.engine.AiClient
import bg.tradepulse24.engine.CalendarSources
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.PriceSources
import bg.tradepulse24.engine.Timing

/** Един ред: точка с цвят, име, кога и какво. */
@Composable
private fun StatusRow(name: String, color: Color, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Text("●", color = color, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, end = 8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (detail.isNotBlank()) Text(detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 16.sp)
        }
    }
}

/** „1 мин 15 сек“, „45 сек“. */
internal fun secs(s: Long): String = when {
    s < 60 -> "$s сек"
    s % 60 == 0L -> "${s / 60} мин"
    else -> "${s / 60} мин ${s % 60} сек"
}

/** Брой източници с проблем — за реда в Настройки. */
internal fun statusProblems(state: UiState): Int {
    val s = state.settings
    val feeds = s.feeds.count { it.enabled && state.headlines.status[it.id]?.ok == false }
    val calendars = s.calendars(state.keyset()).count { state.calendar.sources[it]?.error != null }
    val ai = s.aiOrder.count { state.keys[it] == true && (state.aiState.blocked[it] ?: 0) > state.now }
    return feeds + calendars + ai + state.cycle.errors.size.coerceAtMost(1)
}

/**
 * „Състояние“: кой източник работи, кога за последно и защо не. Временните ограничения (429, претоварен AI)
 * не са грешка на приложението — показва се до кога траят и какво го замества междувременно.
 */
@Composable
internal fun StatusSection(state: UiState) {
    val now = state.now
    val s = state.settings
    fun ago(t: Long?) = if (t == null || t <= 0) "никога" else MarketTime.label(t, now)

    SectionTitle("ЦИКЪЛ")
    Panel {
        val exact = Alarm.exact(LocalContext.current)
        StatusRow("Последно обновяване", if (now - state.cycle.lastRun < 3600) Buy else Warn, ago(state.cycle.lastRun) + " · " +
            if (exact) "сама точно след всяка 15-минутна свещ (делнично 07–23 ч., иначе на час)" else "сама на ~15 минути — Android не разрешава точен час")
        val lags = Timing.lags(state.prices)
        if (lags == null) StatusRow("Закъснение на сигналите", Muted, "Мери се от следващите свещи.")
        else StatusRow("Закъснение на сигналите", if (lags.p90 <= 300) Buy else Warn,
            "Последните ${lags.n} свещи: обикновено ${secs(lags.median)} след затварянето, 9 от 10 — до ${secs(lags.p90)}" +
                (if (lags.late > 0) " · над 5 минути: ${lags.late}" else "") + ". Около минута е нарочно — тогава източникът вече дава свещта.")
        BatteryHint()
        for (e in state.cycle.errors) StatusRow("Грешка", Warn, e)
        if (state.cycle.errors.isEmpty()) Hint("Без грешки в последния цикъл.", Buy)
    }

    SectionTitle("ЦЕНИ")
    Panel {
        val sources = s.prices(state.keyset())
        if (sources.isEmpty()) StatusRow("Няма източник с ключ", Warn, "Добави ключ за Tiingo, Twelve Data или OANDA.")
        for (id in sources) {
            val block = state.prices.blocked[id]
            StatusRow(PriceSources.NAMES[id] ?: id, if (block != null && block.until > now) Warn else Buy,
                if (block != null && block.until > now) "на пауза до ${MarketTime.label(block.until, now)}" + (block.reason.takeIf { it.isNotBlank() }?.let { " — $it" } ?: "") else "работи")
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
        for (i in Instruments.ALL.filter { it.core || it.key in state.prices.quotes }) {
            val q = state.prices.quotes[i.key]
            val fresh = q != null && now - q.time < 3 * 3600
            Line(i.name, q?.let { "${px(it.price, i.key)} · ${MarketTime.label(it.time, now)}" + (it.source.takeIf { x -> x.isNotBlank() }?.let { x -> " · ${PriceSources.NAMES[x] ?: x}" } ?: "") } ?: "няма цена",
                if (fresh) MaterialTheme.colorScheme.onSurface else Muted)
        }
        for (e in state.prices.errors.take(3)) Hint(e, Warn)
    }

    SectionTitle("AI")
    Panel {
        val providers = s.aiOrder.filter { state.keys[it] == true }
        if (providers.isEmpty()) StatusRow("Няма AI ключ", Warn, "Добави безплатен ключ за Groq или Gemini.")
        for (id in providers) {
            val ai = state.aiState
            val blocked = (ai.blocked[id] ?: 0).takeIf { it > now }
            val ok = ai.okAt[id]
            val errAt = ai.errorAt[id]
            val err = ai.lastError[id]?.takeIf { errAt != null && (ok == null || errAt > ok) }
            val color = when { blocked != null -> Warn; err != null -> Sell; ok != null -> Buy; else -> Muted }
            StatusRow(AiClient.NAMES[id] ?: id, color, listOfNotNull(
                blocked?.let { "на пауза до ${MarketTime.label(it, now)} — отговаря следващият по реда" },
                "последен отговор: ${ago(ok)}" + (ai.lastModel[id]?.let { " · $it" } ?: ""),
                err?.let { "последна грешка (${ago(errAt)}): $it" },
            ).joinToString("\n"))
        }
        Hint("При претоварен сървър (503) AI опитва още веднъж след 3 секунди, после го оставя на пауза 15 минути. Ако отговори следващият доставчик, грешка не се показва.")
    }

    SectionTitle("КАЛЕНДАР")
    Panel {
        for (id in s.calendars(state.keyset())) {
            val st = state.calendar.sources[id]
            StatusRow(CalendarSources.name(id), when { st == null -> Muted; st.error != null -> Warn; else -> Buy },
                if (st == null) "още не е питан" else listOfNotNull("проверен ${ago(st.at)}", "последно успешно ${ago(st.ok)} · ${st.count} събития", st.error?.let { "грешка: $it" }).joinToString(" · "))
        }
    }

    SectionTitle("ЗАГЛАВИЯ")
    Panel {
        for (f in s.feeds.filter { it.enabled }) {
            val st = state.headlines.status[f.id]
            val paused = st != null && st.until > now
            StatusRow(f.name, when { st == null -> Muted; paused -> Warn; !st.ok -> Sell; else -> Buy },
                when {
                    st == null -> if (f.kind == "api" && state.keys[f.id] != true) "без ключ — не се пита" else "още не е питан"
                    paused -> st.error ?: "временно ограничен до ${MarketTime.label(st.until, now)}"
                    !st.ok -> "грешка ${ago(st.at)}: ${st.error ?: "—"}"
                    else -> "${ago(st.at)} · ${st.count} заглавия"
                })
        }
        Hint("Google News е неофициален RSS и ограничава честите заявки (429): пита се най-много на 30 минути; при ограничение — пауза 2 часа. Другите източници работят междувременно.")
    }
}
