package bg.tradepulse24.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode

/** Свещ [време, отваряне, връх, дъно, затваряне]; времето е началото на свещта (Unix секунди, UTC). */
typealias Bar = DoubleArray

fun bar(t: Long, o: Double, h: Double, l: Double, c: Double): Bar = doubleArrayOf(t.toDouble(), o, h, l, c)
val Bar.time: Long get() = this[0].toLong()

object Bars {
    const val M15 = "M15"
    const val H1 = "H1"
    const val D1 = "D1"
    val TIMEFRAMES = listOf(M15, H1, D1)

    /** Колко свещи пазим на телефона: достатъчно за индикаторите и текущите сделки. */
    val KEEP = mapOf(M15 to 6000, H1 to 4000, D1 to 1500)

    /**
     * Слива нови свещи със старите. Дневните се изравняват към полунощ на търговския ден (както в сайта).
     * keep — колко последни свещи да останат (по подразбиране KEEP; за старата история от проверката назад — всички).
     */
    fun merge(old: List<Bar>, fresh: List<Bar>, tf: String, digits: Int, keep: Int = KEEP[tf] ?: Int.MAX_VALUE): List<Bar> {
        val map = java.util.TreeMap<Long, Bar>()
        for (b in old) map[b.time] = b
        val scale = digits + 1
        for (b in fresh) {
            var t = b.time
            if (tf == D1) t = Math.floorDiv(t + 7200, 86400L) * 86400L
            map[t] = doubleArrayOf(t.toDouble(), round(b[1], scale), round(b[2], scale), round(b[3], scale), round(b[4], scale))
        }
        val out = map.values.toList()
        return if (out.size > keep) out.subList(out.size - keep, out.size).toList() else out
    }

    fun round(v: Double, scale: Int): Double = BigDecimal(v).setScale(scale, RoundingMode.HALF_UP).toDouble()

    /** Часовите свещи от 15-минутните: само завършени часове; последният час — само с четирите си свещи. */
    fun hoursFromM15(bars: List<Bar>, now: Long): List<Bar> {
        val hours = LinkedHashMap<Long, Bar>()
        val count = HashMap<Long, Int>()
        for (b in bars) {
            val t = b.time
            val k = t - Math.floorMod(t, 3600L)
            val h = hours[k]
            if (h == null) {
                if (t != k) continue
                hours[k] = b.copyOf().also { it[0] = k.toDouble() }
                count[k] = 1
            } else {
                h[2] = maxOf(h[2], b[2]); h[3] = minOf(h[3], b[3]); h[4] = b[4]
                count[k] = (count[k] ?: 0) + 1
            }
        }
        val last = hours.keys.maxOrNull()
        return hours.filter { (k, _) -> !(k + 3600 > now || (k == last && (count[k] ?: 0) < 4)) }.values.toList()
    }

    /** Дневни свещи по UTC ден от часовите, само завършени дни след after. */
    fun daysFromH1(hours: List<Bar>, now: Long, after: Long): List<Bar> {
        val days = java.util.TreeMap<Long, Bar>()
        for (b in hours) {
            val d = Math.floorDiv(b.time, 86400L) * 86400L
            if (d <= after || d + 86400 > now) continue
            val day = days[d]
            if (day == null) days[d] = doubleArrayOf(d.toDouble(), b[1], b[2], b[3], b[4])
            else { day[2] = maxOf(day[2], b[2]); day[3] = minOf(day[3], b[3]); day[4] = b[4] }
        }
        return days.values.toList()
    }

    /** {"bars":[[t,o,h,l,c],...]} — същият формат като data/prices в сайта. */
    fun toJson(bars: List<Bar>, digits: Int): String {
        val sb = StringBuilder(bars.size * 48 + 16)
        sb.append("{\"bars\":[")
        bars.forEachIndexed { i, b ->
            if (i > 0) sb.append(',')
            sb.append('[').append(b.time)
            for (k in 1..4) sb.append(',').append(BigDecimal(b[k]).setScale(digits + 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString())
            sb.append(']')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun fromJson(text: String): List<Bar> {
        val root = Json.parseToJsonElement(text)
        val list = (if (root is JsonObject) root["bars"] else root) as? JsonArray ?: return emptyList()
        return list.mapNotNull { row ->
            val a = row.jsonArray
            if (a.size < 5) null else doubleArrayOf(a[0].jsonPrimitive.double, a[1].jsonPrimitive.double, a[2].jsonPrimitive.double, a[3].jsonPrimitive.double, a[4].jsonPrimitive.double)
        }
    }

    /** Само масива от текста на файла — за директно подаване към двигателя без повторно сериализиране. */
    fun arrayText(fileText: String): String {
        val start = fileText.indexOf('[')
        val end = fileText.lastIndexOf(']')
        return if (start < 0 || end < start) "[]" else fileText.substring(start, end + 1)
    }
}
