package bg.tradepulse24.engine

import kotlinx.serialization.Serializable

/**
 * „Моите правила“ — едни за всички сметки. При prop сметка важи по-строгото от тях и от правилата на фирмата.
 * Процентите са от размера (prop) или от баланса (лична и на хартия). 0 — правилото е изключено.
 */
@Serializable
data class MyRules(
    /** Риск на сделка. Сметка може да има свой (Сметки → Още). */
    val riskPct: Double = 0.5,
    /** Спри за деня след толкова губещи сделки (във всички сметки; един сигнал в няколко сметки е една загуба). */
    val dayLosses: Int = 2,
    /** Спри за деня при загуба от толкова % (с отворените сделки). */
    val dayPct: Double = 1.5,
    /** Спри до понеделник при загуба от толкова % за седмицата. */
    val weekPct: Double = 4.0,
    /** Най-много риск в отворени сделки — общо и в една валута (ако всички стопове ударят). */
    val openPct: Double = 2.0,
    val currencyPct: Double = 1.5,
    /** При спад от върха на сметката с толкова % рискът става наполовина, докато спадът не падне до половината. */
    val drawdownPct: Double = 5.0,
    /** Сделка без стоп: true — не позволява, false — само предупреждава. */
    val needStop: Boolean = true,
) {
    companion object {
        val BEGINNER = MyRules()
        val EXPERIENCED = MyRules(riskPct = 1.0, dayLosses = 3, dayPct = 3.0, weekPct = 6.0, openPct = 4.0, currencyPct = 3.0, drawdownPct = 5.0, needStop = false)

        /** Името на правилата: „Начинаещ“, „Опитен“ или „Свои“ (ако е сменено нещо). */
        fun name(r: MyRules): String = when (r) { BEGINNER -> "Начинаещ"; EXPERIENCED -> "Опитен"; else -> "Свои" }
    }
}

/** Достигнат стоп по „Моите правила“: losses — губещи сделки днес, day — % за деня, week — % за седмицата. */
data class MyStop(val kind: String, val text: String) {
    val week: Boolean get() = kind == "week"
    /** За изречението при сигнала. */
    val short: String get() = if (week) "Не тази седмица — седмичният ти стоп е достигнат" else "Не днес — дневният ти стоп е достигнат"
}
