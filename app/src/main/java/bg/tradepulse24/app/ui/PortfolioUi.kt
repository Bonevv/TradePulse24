package bg.tradepulse24.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.Catalog
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.Portfolio
import bg.tradepulse24.engine.Prop
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

private val D = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val M = DateTimeFormatter.ofPattern("MM.yyyy")
private val SOFIA = ZoneId.of("Europe/Sofia")

private fun date(t: Long) = Instant.ofEpochSecond(t).atZone(SOFIA).toLocalDate()

/** „−12,4R“ */
private fun lossR(v: Double) = (if (v < 0) "−" else "") + Portfolio.r(v) + "R"

/** „+38,2R“ / „−3R“ */
private fun signR(v: Double) = (if (v < 0) "−" else "+") + Portfolio.r(v) + "R"

/** Загуба в R и какво е при моя риск: „−12,4R ≈ −6,2%“. */
private fun loss(r: Double, pct: Double) = "−${Portfolio.r(r)}R ≈ −${Prop.pct(abs(pct))}"

private fun months(n: Int) = if (n == 1) "1 месец" else "$n месеца"

/**
 * Версия 11: „⚖ Рискът на следените заедно“ — по сделките им в теста. Колко е бил най-големият спад, най-лошият ден, седмица и месец, най-дългата
 * серия загуби и колко са били отворени наведнъж; в % при моя риск на сделка срещу лимитите на основната сметка (или 10% при лична); разумният
 * риск на сделка за тези; как е вървял наборът, когато най-честият му инструмент (обикновено златото) е падал.
 */
@Composable
internal fun RiskPanel(state: UiState, catalog: Catalog) {
    val selection = state.selection
    val risk = remember(catalog, selection) { Portfolio.of(catalog, selection) }
    if (selection.isEmpty()) return
    val main = state.accounts.main
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("⚖ Рискът на следените заедно", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Why("Как се смята рискът на следените", WHY, risk?.let { example(it, Portfolio.advice(it, main, state.settings.rules)) } ?: "")
        }
        if (risk == null) {
            Hint("Нито една от следените няма сделки в каталога (не са одобрени от теста) — няма по какво да се смята.", Warn)
            return@Panel
        }
        val a = remember(risk, main, state.settings.rules) { Portfolio.advice(risk, main, state.settings.rules) }
        val rules = state.settings.rules
        Hint("По сделките им в теста · ${date(risk.from).format(M)}–${date(risk.to).format(M)} (${months(Math.round(risk.span).toInt())}) · " +
            "${risk.deals} ${if (risk.deals == 1) "сделка" else "сделки"} · общо ${signR(risk.totalR)}")
        if (risk.missing.isNotEmpty()) Hint("Без ${risk.missing.size} от следените — нямат сделки в теста за същия период" +
            (if (catalog.tradeHours.all) "" else " и часовете ти") + " (неодобрените не се пазят).", Warn)
        Spacer(Modifier.height(6.dp))
        val whose = when {
            main?.riskPct != null -> "на сметка „${main.name}“"
            else -> "по „Моите правила“"
        }
        Text("При твоя риск ${Prop.pct(a.riskPct)} на сделка ($whose):", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp)
        Line("Най-големият спад", loss(risk.dd.r, a.ddPct), Warn)
        Hint(ddWhen(risk.dd))
        Line("При 95 от 100 разбърквания", "до " + loss(risk.dd95, a.dd95Pct), Warn)
        Line("Най-лошият ден", if (risk.worstDay.second < 0) loss(-risk.worstDay.second, a.dayPct) + " · " + risk.worstDay.first.format(D) else "няма губещ ден")
        Line("Най-лошата седмица", if (risk.worstWeek.second < 0) loss(-risk.worstWeek.second, -risk.worstWeek.second * a.riskPct) else "няма губеща")
        Line("Най-лошият месец", if (risk.worstMonth.second < 0) loss(-risk.worstMonth.second, -risk.worstMonth.second * a.riskPct) + " · " + risk.worstMonth.first.format(M) else "няма губещ")
        if (risk.months > 0) Line("Месеци на минус", "${risk.losingMonths} от ${risk.months}")
        Line("Най-дълга серия загуби", "${risk.streak} поред")
        Line("Без най-добрите ${risk.top} ${if (risk.top == 1) "сделка" else "сделки"} (1%)", "общо ${signR(risk.withoutTop)}",
            if (risk.withoutTop <= 0) Sell else androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
        if (risk.withoutTop <= 0) Hint("Целият резултат в теста идва от няколко много големи печалби: без тях наборът е на минус. " +
            "Пропуснеш ли ги — или ако не се повторят — губиш.", Sell)
        val openOver = rules.openPct > 0 && a.openPct > rules.openPct + 1e-9
        Line("Отворени наведнъж", "до ${risk.maxOpen} ≈ ${Prop.pct(a.openPct)} риск", if (openOver) Warn else androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
        if (openOver) Hint("Над лимита ти за отворен риск (${Prop.pct(rules.openPct)}) — тогава пазачът не пуска още сделки и някои сигнали се пропускат.")
        Spacer(Modifier.height(6.dp))
        val l = a.limits
        Hint(if (l.prop) "Лимитите на ${l.name}: " + (l.dayPct?.let { "дневен ${Prop.pct(it)}, " } ?: "") + "общ ${Prop.pct(l.maxPct)}" +
            (if (l.buffer > 0) " — с резерв ${Prop.pct(l.buffer)}: " + (l.dayUsable?.let { "${Prop.pct(it)} и " } ?: "") + Prop.pct(l.maxUsable) else "") + "."
            else "Няма prop сметка като основна — приемам спад до ${Prop.pct(l.maxPct)} като поносим.")
        val why = when (a.by) {
            "max" -> "така спадът при 95 от 100 разбърквания (${Portfolio.r(risk.dd95)}R) остава под ${if (l.prop) "общия лимит с резерва" else "${Prop.pct(l.maxPct)}"}"
            "day" -> "така и най-лошият ден от теста (${Portfolio.r(-risk.worstDay.second)}R) остава под дневния лимит с резерва"
            else -> "спадът в теста е малък, но над ${Prop.pct(Portfolio.MAX_RISK)} на сделка не е разумно"
        }
        Text("👉 Разумен риск на сделка за тези: до ${Prop.pct(a.suggested)} — $why.", color = Info, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
        if (a.ok) Text("✓ Твоят риск ${Prop.pct(a.riskPct)} е в рамките.", color = Buy, fontSize = 13.sp, lineHeight = 18.sp)
        else {
            val limit = if (l.prop) "общия лимит с резерва (${Prop.pct(l.maxUsable)})" else Prop.pct(l.maxPct)
            val why2 = when {
                a.by == "day" -> "най-лошият ден в теста (−${Prop.pct(a.dayPct)}) минава дневния лимит с резерва (${Prop.pct(l.dayUsable ?: 0.0)})"
                a.ddPct > l.maxUsable -> "само спадът в теста (−${Prop.pct(a.ddPct)}) вече е над $limit"
                else -> "при по-лош ред на същите седмици спадът (−${Prop.pct(a.dd95Pct)}) минава $limit"
            }
            Text("⚠ Твоят риск ${Prop.pct(a.riskPct)} е над него: $why2. Намали го в Сметки или следи по-малко стратегии.", color = Sell, fontSize = 13.sp, lineHeight = 18.sp)
        }
        for (m in risk.moves) {
            val name = Instruments.get(m.pair)?.name ?: m.pair
            val text = StringBuilder("📉 $name е ${(m.share * 100).toInt()}% от сделките. ")
            if (m.down > 0) text.append("Когато падаше (${months(m.down)}): средно ${signR(m.downR)} на месец")
            else text.append("В теста не е падал нито един пълен месец")
            if (m.up > 0) text.append(" · когато растеше (${months(m.up)}): ${signR(m.upR)}")
            text.append(".")
            m.worst?.let { text.append(" Най-лошият му месец (${it.format(M)}, −${num(abs(m.worstChange) * 100, 1)}%): наборът ${signR(m.worstR)}.") }
            Text(text.toString(), fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp),
                color = if (m.down > 0 && m.downR < 0) Warn else androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
            if (m.down < 6) Hint("Малко месеци на спад — изводът е несигурен.")
        }
        Hint("Само по теста, с еднакъв риск на всяка сделка и без дневните ти стопове и намаляването на риска при спад (с тях най-лошите дни са по-малки). " +
            "Бъдещият спад може да е по-голям.")
    }
}

/** „от 14.03.2025 до 02.05.2025 · до върха се върна след 41 дни“ */
private fun ddWhen(dd: Portfolio.Drawdown): String {
    if (dd.r <= 0) return "Няма спад в теста."
    val base = "от ${date(dd.peak).format(D)} до ${date(dd.trough).format(D)}"
    val back = dd.recovered?.let { "до върха се върна след ${ChronoUnit.DAYS.between(date(dd.peak), date(it))} дни" } ?: "до края на теста не се върна до върха"
    return "$base · $back"
}

private const val WHY = "Сделките на всички следени от теста са наредени по времето на изхода — както би вървяла сметката, ако влизаш във всеки сигнал " +
    "със същия риск. Сравняват се едни и същи месеци: периодът започва там, където започва най-късата история сред тях. Резултатът е при стрес " +
    "(с по-високите разходи); на 15 минути и 1 час — само сигналите в часовете ти.\n\n" +
    "Най-големият спад е от най-високата точка до най-ниската след нея. Но редът на седмиците е можел да бъде друг, затова 1000 пъти седмиците " +
    "на периода се теглят в случаен ред: при 95 от 100 такива пътя спадът е до показаното число. По него се смята разумният риск.\n\n" +
    "Разумният риск на сделка: спадът при 95 от 100 разбърквания да остане под общия лимит на основната prop сметка, а най-лошият ден от теста — под " +
    "дневния (и двете с резерва на сметката). При лична сметка приемам спад до 10%. Никога над 2% на сделка.\n\n" +
    "Не е прогноза: бъдещият спад може да е по-голям."

/** Пример с числата на набора. */
private fun example(r: Portfolio.Risk, a: Portfolio.Advice): String =
    "Спадът при 95 от 100 разбърквания е ${Portfolio.r(r.dd95)}R. При риск ${Prop.pct(a.riskPct)} на сделка това е ${Prop.pct(a.dd95Pct)} от сметката. " +
        "Лимитът${if (a.limits.prop) " с резерва" else ""} е ${Prop.pct(a.limits.maxUsable)} — значи до ${Prop.pct(a.limits.maxUsable)} ÷ ${Portfolio.r(r.dd95)}R ≈ " +
        "${Prop.pct(a.limits.maxUsable / r.dd95.coerceAtLeast(0.01))} на сделка" + (if (a.by == "day") ", но дневният лимит дава по-малко" else "") + "."
