package bg.tradepulse24.engine

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Времена: пазарът е по Ню Йорк, показването — по София. Всички времена са Unix секунди (UTC). */
object MarketTime {
    val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
    val SOFIA: ZoneId = ZoneId.of("Europe/Sofia")

    fun sofia(t: Long): ZonedDateTime = Instant.ofEpochSecond(t).atZone(SOFIA)

    /** Отворен от неделя 17:00 до петък 17:00 нюйоркско време. */
    fun marketOpenAt(t: Long): Boolean {
        val local = Instant.ofEpochSecond(t).atZone(NEW_YORK)
        val day = local.dayOfWeek.value // 1 = понеделник ... 7 = неделя
        val hour = local.hour
        return !(day == 6 || (day == 5 && hour >= 17) || (day == 7 && hour < 17))
    }

    /** Кога отваря пазарът (неделя 17:00 нюйоркско време) — следващото отваряне след t (или t, ако е отворен). */
    fun nextOpen(t: Long): Long {
        if (marketOpenAt(t)) return t
        var at = Instant.ofEpochSecond(t).atZone(NEW_YORK).withMinute(0).withSecond(0).withNano(0)
        while (!(at.dayOfWeek.value == 7 && at.hour == 17)) at = at.plusHours(1)
        return at.toEpochSecond()
    }

    /** Златото има дневна почивка 17:00–18:00 нюйоркско време. */
    fun goldBreakAt(t: Long): Boolean = Instant.ofEpochSecond(t).atZone(NEW_YORK).hour == 17

    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val DAY_HM = DateTimeFormatter.ofPattern("dd.MM HH:mm")
    private val DAYS = listOf("", "пн", "вт", "ср", "чт", "пт", "сб", "нд")

    /** „15:30“ за днес, „пт 15:30“ за друг ден от седмицата, иначе „05.12 15:30“. */
    fun label(t: Long, now: Long): String {
        val at = sofia(t)
        val today = sofia(now)
        if (at.toLocalDate() == today.toLocalDate()) return at.format(HM)
        val diff = kotlin.math.abs(at.toLocalDate().toEpochDay() - today.toLocalDate().toEpochDay())
        return if (diff < 6) DAYS[at.dayOfWeek.value] + " " + at.format(HM) else at.format(DAY_HM)
    }

    fun dayKey(t: Long): String = sofia(t).toLocalDate().toString()

    private val DM = DateTimeFormatter.ofPattern("dd.MM")

    /** „14:30“ по София. */
    fun hm(t: Long): String = sofia(t).format(HM)

    /** Денят преди ago дни: „днес“, „вчера“ или „пт 04.12“. */
    fun dayAgo(now: Long, ago: Int): String = when (ago) {
        0 -> "днес"
        1 -> "вчера"
        else -> sofia(now).toLocalDate().minusDays(ago.toLong()).let { DAYS[it.dayOfWeek.value] + " " + it.format(DM) }
    }

    /** Часът по София („14:30“, „14.30“, „1430“, „9:05“) в деня преди ago дни. null — не е час. */
    fun at(now: Long, ago: Int, text: String): Long? {
        val m = Regex("""(\d{1,2})[:.,]?(\d{2})""").matchEntire(text.trim()) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h > 23 || min > 59) return null
        return sofia(now).toLocalDate().minusDays(ago.toLong()).atTime(h, min).atZone(SOFIA).toEpochSecond()
    }
}
