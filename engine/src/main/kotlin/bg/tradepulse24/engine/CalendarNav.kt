package bg.tradepulse24.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Прелистване на календара като в обичайните икономически календари: „Следващи“ (предстоящи + последните 18 ч.),
 * „Ден“ и „Седмица“ (понеделник–неделя) с ◀ ▶ и „Днес“. Дните са по София.
 */
object CalendarNav {
    enum class Mode { NEXT, DAY, WEEK }

    private val WEEKDAYS = listOf("", "понеделник", "вторник", "сряда", "четвъртък", "петък", "събота", "неделя")
    private val SHORT = listOf("", "пн", "вт", "ср", "чт", "пт", "сб", "нд")

    private fun date(t: Long): LocalDate = MarketTime.sofia(t).toLocalDate()
    private fun start(d: LocalDate): Long = d.atStartOfDay(MarketTime.SOFIA).toEpochSecond()

    /** Обхватът [от, до) на прозореца: offset дни или седмици от днес. */
    fun range(mode: Mode, now: Long, offset: Int): LongRange = when (mode) {
        Mode.NEXT -> (now - 18 * 3600) until Long.MAX_VALUE
        Mode.DAY -> date(now).plusDays(offset.toLong()).let { start(it) until start(it.plusDays(1)) }
        Mode.WEEK -> date(now).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(offset.toLong()).let { start(it) until start(it.plusDays(7)) }
    }

    fun label(mode: Mode, now: Long, offset: Int): String {
        val today = date(now)
        return when (mode) {
            Mode.NEXT -> "Предстоящи и последните 18 часа"
            Mode.DAY -> {
                val d = today.plusDays(offset.toLong())
                val word = when (offset) { 0 -> "Днес, "; 1 -> "Утре, "; -1 -> "Вчера, "; else -> "" }
                word + WEEKDAYS[d.dayOfWeek.value] + " " + "%02d.%02d".format(d.dayOfMonth, d.monthValue)
            }
            Mode.WEEK -> {
                val a = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(offset.toLong()); val b = a.plusDays(6)
                val word = when (offset) { 0 -> "Тази седмица"; 1 -> "Следващата седмица"; -1 -> "Миналата седмица"; else -> "Седмица" }
                "$word · %02d.%02d – %02d.%02d".format(a.dayOfMonth, a.monthValue, b.dayOfMonth, b.monthValue)
            }
        }
    }

    /** Заглавие на ден в списъка: „Днес · петък 04.12“. */
    fun dayTitle(t: Long, now: Long): String {
        val d = date(t); val diff = d.toEpochDay() - date(now).toEpochDay()
        val word = when (diff) { 0L -> "Днес · "; 1L -> "Утре · "; -1L -> "Вчера · "; else -> "" }
        return word + WEEKDAYS[d.dayOfWeek.value] + " " + "%02d.%02d".format(d.dayOfMonth, d.monthValue)
    }

    fun shortDay(t: Long): String = date(t).let { SHORT[it.dayOfWeek.value] + " " + "%02d.%02d".format(it.dayOfMonth, it.monthValue) }

    /** level: 0 — важни, 1 — средни и важни, 2 — всички. currencies: null — всички валути. */
    fun filter(events: List<CalendarEvent>, mode: Mode, now: Long, offset: Int, level: Int, currencies: Set<String>?): List<CalendarEvent> {
        val r = range(mode, now, offset)
        return events.filter { e ->
            e.time in r && e.currency in Instruments.CURRENCIES && (currencies == null || e.currency in currencies) &&
                when (level) { 0 -> e.impact == "high"; 1 -> e.impact == "high" || e.impact == "medium"; else -> true }
        }.sortedBy { it.time }
    }

    /** Докъде стига изтегленият календар (за подсказката, че по-нататък още няма данни). */
    fun coverage(events: List<CalendarEvent>): Pair<Long, Long>? =
        if (events.isEmpty()) null else events.minOf { it.time } to events.maxOf { it.time }
}
