package bg.tradepulse24.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.BrokerCost
import bg.tradepulse24.engine.BrokerCosts
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.Settings
import bg.tradepulse24.engine.TradeHours

/** „0,8“ или „0.8“ → 0.8; празно → 0 (не е въведено); иначе null. */
private fun decimal(text: String): Double? = if (text.isBlank()) 0.0 else text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it < 1000 }

private fun shown(v: Double) = if (v <= 0) "" else num(v, 2).trimEnd('0').trimEnd(',')

/** Обобщението в Настройки: „твоите разходи за 2 инструмента · 09:00–18:00“. */
internal fun brokerSummary(s: Settings): String {
    val n = s.broker.count { it.value.set }
    return (if (n == 0) "Разходи както в теста" else "Твоите разходи за $n ${if (n == 1) "инструмент" else "инструмента"}") + " · часове: ${s.hours.label}"
}

/**
 * „Моят брокер и часове“: в кои часове мога да търгувам и спредът и комисионата при брокера ми. И двете менят шанса или
 * очаквания резултат в „Стратегии“ — само към по-строго: по-ниските разходи не го вдигат, тестът вече е с двоен спред.
 */
@Composable
internal fun BrokerSection(state: UiState, vm: MainViewModel) {
    val s = state.settings
    fun set(change: (Settings) -> Settings) = vm.updateSettings(change)
    val catalog = vm.catalog
    Panel {
        Text("Часове за търговия", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Hint("Кога можеш да влизаш в сделки (софийско време). Сигналите на 15 минути и 1 час извън тези часове ги изпускаш — затова очакваното на месец " +
            "и препоръката са по тях: стратегия, от която в часовете ти идват под ${(TradeHours.MIN_SHARE * 100).toInt()}% от сигналите, не се препоръчва. " +
            "Суинг (4 часа и дневни) не се режат: поръчката им чака поне 12 часа. Известията и гласът следват тихите часове в Настройки → Глас.")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
            FilterChip(s.hours.all, { set { it.copy(hours = TradeHours()) } }, label = { Text("По всяко време") })
            FilterChip(!s.hours.all, { if (s.hours.all) set { it.copy(hours = TradeHours(9, 18)) } }, label = { Text("Само в определени часове") })
        }
        if (!s.hours.all) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Hint("от"); Stepper(s.hours.from, 0..23) { v -> set { it.copy(hours = it.hours.copy(from = v)) } }
                Hint("до"); Stepper(s.hours.to, 0..23) { v -> set { it.copy(hours = it.hours.copy(to = v)) } }
            }
            if (s.hours.all) Hint("„От“ и „до“ са еднакви — значи по всяко време.", Warn)
            // Колко от сигналите на препоръчаните дневни идват в тези часове (по теста).
            val day = catalog.recommended("day").mapNotNull { k -> catalog.share(k)?.let { it to (catalog.perMonth(k) ?: 0.0) } }
            val all = day.sumOf { it.second }
            if (all > 0) Hint("От сигналите на дневните стратегии, които са в препоръката, в тези часове идват ${(day.sumOf { it.first * it.second } / all * 100).toInt()}% (по теста).")
        }
    }
    Panel(Modifier.padding(top = 8.dp)) {
        Text("Разходи при брокера", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Hint("Спредът — в пипсове, както е при брокера в нормален час (при златото 1 пипс = 0,10 $). Комисионата — в долари на 1 лот за отваряне и затваряне заедно " +
            "(напр. 7). Тестът смята с двоен спред от модела. Ако твоите спред + комисиона са над него, разликата се маха от всяка сделка и шансът пада; " +
            "ако са под — нищо не се мени. Празно — както в теста.")
        val quotes = state.prices.quotes
        for (inst in Instruments.SIGNALS) {
            val cost = s.broker[inst.key] ?: BrokerCost()
            BrokerRow(inst.name, cost, BrokerCosts.line(inst.key, cost) { quotes[it]?.price }, BrokerCosts.MODEL[inst.key]) { c ->
                set { it.copy(broker = if (c.set) it.broker + (inst.key to c) else it.broker - inst.key) }
            }
        }
    }
}

@Composable
private fun BrokerRow(name: String, cost: BrokerCost, line: String?, model: Double?, save: (BrokerCost) -> Unit) {
    var spread by rememberSaveable(name, cost.spread) { mutableStateOf(shown(cost.spread)) }
    var commission by rememberSaveable(name, cost.commission) { mutableStateOf(shown(cost.commission)) }
    val a = decimal(spread)
    val b = decimal(commission)
    val changed = a != null && b != null && (a != cost.spread || b != cost.commission)
    Column(Modifier.padding(top = 8.dp)) {
        Text(name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(spread, { spread = it }, Modifier.weight(1f), singleLine = true, isError = a == null,
                label = { Text("Спред, пипса", fontSize = 12.sp) }, placeholder = { Text(model?.let { "тест: " + num(it, 1) } ?: "", fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(commission, { commission = it }, Modifier.weight(1f), singleLine = true, isError = b == null,
                label = { Text("Комисиона, $/лот", fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            TextButton(onClick = { save(BrokerCost(a ?: 0.0, b ?: 0.0)) }, enabled = changed) { Text("OK") }
        }
        line?.let { Hint(it, if ("повече" in it) Warn else Muted) }
    }
}
