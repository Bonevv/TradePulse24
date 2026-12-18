package bg.tradepulse24.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.Catalog
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.Paper
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.Speech
import java.time.format.DateTimeFormatter

private val PAPER_DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** Двойките, за които се предлага хартия: тестът не намери там стратегия с поне Odds.GOOD шанс (бият случайните колкото на късмет). */
internal val PAPER_PAIRS = listOf("EURUSD", "GBPUSD")

/** „от 16.12.2026 · 5 сделки · общо +1,2R“ (или „от 16.12.2026 · още няма приключила сделка“). */
internal fun paperLine(since: Long, st: Paper.Stats): String =
    "от ${MarketTime.sofia(since).toLocalDate().format(PAPER_DAY)} · " +
        if (st.n == 0) "още няма приключила сделка" else "${st.n} ${if (st.n == 1) "сделка" else "сделки"} · общо ${paperR(st.sumR)} · печеливши ${st.wins}"

/** „+1,2R“, „−0,6R“ — с истински минус, като навсякъде. */
internal fun paperR(v: Double) = (if (v < -0.00001) "−" else "+") + num(kotlin.math.abs(v), 1) + "R"

/** Стилът за предложението: дневна, освен ако търгувам само суинг — на хартия се гледат по-честите сигнали. */
private fun paperStyle(style: String) = if (style == "swing") "swing" else "day"

/**
 * Версия 11 — „📝 На хартия“ в „Стратегии“: какво е и защо (EUR/USD и GBP/USD нямат одобрена стратегия), следените на хартия с резултата
 * им и бутон за най-близките до одобрение на тези две двойки. Само за наблюдение — без истински пари.
 */
@Composable
internal fun PaperPanel(state: UiState, vm: MainViewModel, catalog: Catalog) {
    val paper = state.settings.paper.filterKeys { it !in state.selection }
    val style = paperStyle(state.settings.tradeStyle)
    val suggest = remember(catalog, paper.keys, state.selection, style) { Paper.suggest(catalog, PAPER_PAIRS, 2, paper.keys + state.selection, style) }
    Panel {
        Text("📝 На хартия — само за наблюдение", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Hint("На EUR/USD и GBP/USD тестът не намери стратегия с поне ${chancePct(bg.tradepulse24.engine.Odds.GOOD)} шанс да е печеливша: от ~160 на всяка двойка " +
            "само 6–8 бият случайните входове — колкото се пада и на късмет. Затова там няма препоръчани. " +
            "Можеш да следиш някои само на хартия: сигналите им са в „Сигнали“, отбелязани „на хартия“, без известия, глас и лот, а всяка приключила " +
            "сделка се записва тук. Не са за истински пари.")
        Spacer(Modifier.height(6.dp))
        if (paper.isEmpty()) {
            if (suggest.isNotEmpty()) {
                OutlinedButton(onClick = { vm.setPaper(suggest, true) }) {
                    Text("＋ На хартия: по 2 ${if (style == "swing") "суинг" else "дневни"} на EUR/\u2060USD и GBP/\u2060USD")
                }
                Hint("Най-близките по теста срещу случайните входове — никоя не е в препоръката: " +
                    suggest.joinToString("; ") { k -> (catalog.entry(k.substringBefore('|'))?.name ?: k) + " · " + (Instruments.get(k.substringAfter('|'))?.name ?: "") } + ".")
            }
            Hint("Или отметни „📝 На хартия“ в картата на която и да е стратегия отдолу.")
        } else {
            val total = Paper.stats(state.paperBook)
            for ((key, since) in paper.entries.sortedBy { it.key.substringAfter('|') + it.key }) {
                val entry = catalog.entry(key.substringBefore('|'))
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${entry?.name ?: key} · ${Instruments.get(key.substringAfter('|'))?.name ?: key.substringAfter('|')} · ${entry?.tf ?: ""}",
                            fontSize = 14.sp, lineHeight = 18.sp)
                        Hint(paperLine(since, Paper.stats(state.paperBook, key)) +
                            (catalog.forwardOf(key)?.takeIf { it.n > 0 }?.let { f -> " · след теста ${f.n}, общо ${paperR(f.totalR)}" } ?: ""))
                    }
                    TextButton(onClick = { vm.setPaper(listOf(key), false) }) { Text("Махни") }
                }
            }
            if (total.n > 0) Text("Общо на хартия: ${total.n} ${if (total.n == 1) "сделка" else "сделки"} · ${paperR(total.sumR)} · печеливши ${total.wins}",
                fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            Hint("„След теста“ — всичките ѝ сделки от края на теста насам (с разходите от теста). За одобрение трябват стотици сделки — " +
                "няколко седмици на хартия не доказват нищо, само показват как се държи.")
        }
    }
}

/** Карта на сигнал на хартия в „Сигнали“: какво прави стратегията — без лот, без „Влязох“. */
@Composable
internal fun PaperSignalCard(s: Signal, now: Long) {
    fun p(v: Double?) = Speech.price(v, s.pair)
    val dir = s.direction
    Panel(border = Muted) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.pairName.ifBlank { s.pair }, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Pill("📝 НА ХАРТИЯ", Info)
        }
        Text("${s.strategyName} · ${s.tfLabel}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val what = when {
            s.status == "open" -> (if (dir > 0) "▲ Купи" else "▼ Продай") + " на ${p(s.fillPrice)} (${MarketTime.label(s.fillTime ?: s.signalTime, now)}) · стоп ${p(s.stop)}" +
                (s.tp1?.let { " · цел ${p(it)}" } ?: "")
            else -> s.orders.filter { it.entry != null }.joinToString("\n") { o ->
                (if (o.dir > 0) "▲ Купи" else "▼ Продай") + " при ${p(o.entry)} · стоп ${p(o.stop)}" + (o.tp1?.let { " · цел ${p(it)}" } ?: "")
            }.ifBlank { "Чака поръчка" } + (s.validUntil?.let { "\nВажи до ${MarketTime.label(it, now)}" } ?: "")
        }
        Text(what, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp))
        Hint("Само за наблюдение: не е в препоръката — не влизай с истински пари. Резултатът се записва в „Стратегии → На хартия“.", Warn)
    }
}

/** Отметката в картата на стратегията. */
@Composable
internal fun PaperChip(on: Boolean, toggle: () -> Unit) {
    androidx.compose.material3.FilterChip(on, toggle, label = { Text(if (on) "📝 На хартия ✓" else "📝 На хартия", fontSize = 12.sp) })
}
