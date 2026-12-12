package bg.tradepulse24.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class RateLimited(message: String) : RuntimeException(message)
class KeyRejected(message: String) : RuntimeException(message)

/** Свещи, последна цена и време на цената. */
data class Fetched(val bars: List<Bar>, val price: Double?, val priceTime: Long?)

private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")

private fun checkHttp(source: String, response: HttpResponse) {
    val detail = shortDetail(response.body)
    if (response.code == 429) throw RateLimited("$source: твърде много заявки (429) $detail".trim())
    if (response.code == 401 || response.code == 403) throw KeyRejected("$source не приема ключа ($detail)")
    if (response.code >= 400) throw RuntimeException("$source: HTTP ${response.code} $detail".trim())
}

/** Tiingo: 15-минутни свещи. Безплатният план е 50 заявки на час и 1000 на ден — за лично ползване. */
class Tiingo(private val http: Http, private val key: String) {
    fun m15(instrument: Instrument, from: Long, to: Long? = null, now: Long): Fetched {
        val day = DateTimeFormatter.ISO_LOCAL_DATE
        var url = "https://api.tiingo.com/tiingo/fx/${instrument.tiingoTicker}/prices?startDate=" +
            LocalDate.ofEpochDay(Math.floorDiv(from, 86400L)).format(day) + "&resampleFreq=15min"
        if (to != null) url += "&endDate=" + LocalDate.ofEpochDay(Math.floorDiv(to, 86400L) + 1).format(day)
        val response = http.get(url, mapOf("Authorization" to "Token $key", "Content-Type" to "application/json"))
        checkHttp("Tiingo", response)
        return parse(response.body, now)
    }

    /** Часови свещи за дните from..to (за проверката назад). Историята им по часове може да е само от няколко години. */
    fun hours(instrument: Instrument, from: Long, to: Long, now: Long): Fetched {
        val day = DateTimeFormatter.ISO_LOCAL_DATE
        val url = "https://api.tiingo.com/tiingo/fx/${instrument.tiingoTicker}/prices?startDate=" +
            LocalDate.ofEpochDay(Math.floorDiv(from, 86400L)).format(day) + "&endDate=" + LocalDate.ofEpochDay(Math.floorDiv(to, 86400L)).format(day) + "&resampleFreq=1hour"
        val response = http.get(url, mapOf("Authorization" to "Token $key", "Content-Type" to "application/json"))
        checkHttp("Tiingo", response)
        return parse(response.body, now)
    }

    companion object {
        fun parse(body: String, now: Long): Fetched {
            val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: throw RuntimeException("Непонятен отговор от Tiingo")
            if (root is JsonObject) {
                val detail = root["detail"]?.jsonPrimitive?.contentOrNull ?: "непознат отговор"
                if (Regex("allocation|limit|too many", RegexOption.IGNORE_CASE).containsMatchIn(detail)) throw RateLimited("Tiingo: $detail")
                throw RuntimeException("Tiingo: $detail")
            }
            val bars = ArrayList<Bar>()
            var last: Pair<Long, Double>? = null
            for (row in root as JsonArray) {
                val o = row as? JsonObject ?: continue
                val date = o["date"]?.jsonPrimitive?.contentOrNull ?: continue
                val t = runCatching { Instant.parse(date).epochSecond }.getOrNull() ?: continue
                val op = o["open"]?.jsonPrimitive?.doubleOrNull ?: continue
                val hi = o["high"]?.jsonPrimitive?.doubleOrNull ?: continue
                val lo = o["low"]?.jsonPrimitive?.doubleOrNull ?: continue
                val cl = o["close"]?.jsonPrimitive?.doubleOrNull ?: continue
                if (last == null || t >= last.first) last = t to cl
                if (t + 900 > now) continue // текущата, незавършена свещ
                bars.add(bar(t, op, maxOf(hi, op, cl), minOf(lo, op, cl), cl))
            }
            bars.sortBy { it[0] }
            return Fetched(bars, last?.second, last?.first)
        }
    }
}

/** Twelve Data: 8 заявки в минута и 800 на ден в безплатния план. */
class TwelveData(private val http: Http, private val key: String) {
    fun series(instrument: Instrument, interval: String, size: Int, now: Long, endDate: String? = null): Fetched {
        var url = "https://api.twelvedata.com/time_series?symbol=" + enc(instrument.twelveSymbol) +
            "&interval=" + enc(interval) + "&outputsize=" + size + "&timezone=UTC"
        if (endDate != null) url += "&end_date=" + enc(endDate)
        val response = http.get(url, mapOf("Authorization" to "apikey $key"))
        checkHttp("Twelve Data", response)
        return parse(response.body, interval, now)
    }

    companion object {
        private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        fun parse(body: String, interval: String, now: Long): Fetched {
            val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: throw RuntimeException("Непонятен отговор от Twelve Data")
            if (root["status"]?.jsonPrimitive?.contentOrNull == "error") {
                val code = root["code"]?.jsonPrimitive?.intOrNull ?: 0
                val message = root["message"]?.jsonPrimitive?.contentOrNull ?: "грешка"
                if (code == 429) throw RateLimited("Twelve Data: $message")
                if (code == 401 || code == 403) throw KeyRejected("Twelve Data не приема ключа ($message)")
                throw RuntimeException("Twelve Data: $message")
            }
            val step = when (interval) { "15min" -> 900L; "1h" -> 3600L; else -> 86400L }
            val bars = ArrayList<Bar>()
            var last: Pair<Long, Double>? = null
            for (row in (root["values"] as? JsonArray) ?: JsonArray(emptyList())) {
                val o = row as? JsonObject ?: continue
                val text = o["datetime"]?.jsonPrimitive?.contentOrNull ?: continue
                val t = runCatching {
                    if (text.length == 10) LocalDate.parse(text).atStartOfDay().toEpochSecond(ZoneOffset.UTC)
                    else LocalDateTime.parse(text, DATE_TIME).toEpochSecond(ZoneOffset.UTC)
                }.getOrNull() ?: continue
                val op = o["open"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: continue
                val hi = o["high"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: continue
                val lo = o["low"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: continue
                val cl = o["close"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: continue
                if (last == null || t >= last.first) last = t to cl
                if (t + step > now) continue
                bars.add(bar(t, op, maxOf(hi, op, cl), minOf(lo, op, cl), cl))
            }
            bars.sortBy { it[0] }
            return Fetched(bars, last?.second, last?.first)
        }
    }
}

/**
 * Източниците на цени. Безплатни: Tiingo, Twelve Data, OANDA (демо сметка). Платен: Polygon / Massive.
 * Първият включен с ключ е основен, другите — резерв при отказ или лимит.
 */
object PriceSources {
    const val TIINGO = "tiingo"
    const val TWELVE = "twelve"
    const val OANDA = DataKeys.OANDA
    const val POLYGON = DataKeys.POLYGON
    val ALL = listOf(TIINGO, TWELVE, OANDA, POLYGON)
    val DEFAULT_ORDER = ALL
    val FREE = setOf(TIINGO, TWELVE, OANDA)
    val NAMES = mapOf(TIINGO to "Tiingo", TWELVE to "Twelve Data", OANDA to "OANDA", POLYGON to "Polygon / Massive")

    fun normalize(order: List<String>): List<String> = (order.filter { it in ALL } + ALL).distinct()

    /**
     * Източникът дава цени за инструмента. Индексите и петролът (CFD) — само OANDA: цената ѝ е CFD като при брокерите
     * (другите дават паричния индекс или нямат CFD в безплатния план).
     */
    fun supports(source: String, inst: Instrument): Boolean = !inst.cfd || source == OANDA
}

/**
 * OANDA v20: 15-минутни свещи (средна цена). Демо сметката е безплатна; ключът е „Personal Access Token“ от сметката.
 * Демо и истинска сметка са на различни адреси — токенът на едната не работи на другата.
 */
class Oanda(private val http: Http, private val key: String, private val live: Boolean = false) {
    val host: String get() = if (live) "https://api-fxtrade.oanda.com" else "https://api-fxpractice.oanda.com"

    /**
     * Индекс или петрол: имената при OANDA се пробват по ред (DE30_EUR, после DE40_EUR) — първото прието се помни.
     * Инструмент, който сметката не дава (400/403/404), е грешка само за него — ключът не се смята за отказан.
     */
    fun m15(instrument: Instrument, last: Long?, now: Long): Fetched {
        val names = symbols(instrument).sortedByDescending { it == working[instrument.key] }
        for ((i, name) in names.withIndex()) {
            var url = "$host/v3/instruments/$name/candles?granularity=M15&price=M"
            url += if (last == null) "&count=5000" else "&from=" + enc(Instant.ofEpochSecond(last).toString()) + "&count=" + fetchSize(last, now, 900, 120)
            val response = http.get(url, mapOf("Authorization" to "Bearer ${key.trim()}", "Accept-Datetime-Format" to "RFC3339"))
            if (instrument.cfd && response.code in setOf(400, 403, 404)) {
                if (i < names.lastIndex) continue
                throw RuntimeException("OANDA не дава ${instrument.name} за тази сметка (${names.joinToString()}: HTTP ${response.code}) — въвеждай цените от брокера")
            }
            checkHttp("OANDA", response)
            if (instrument.cfd) working[instrument.key] = name
            return parse(response.body, now)
        }
        throw RuntimeException("OANDA: няма име за ${instrument.name}")
    }

    /** До 5000 часови свещи, завършващи преди to (за проверката назад). Само валути и метали. */
    fun hours(instrument: Instrument, to: Long, now: Long): Fetched {
        val url = "$host/v3/instruments/${symbol(instrument)}/candles?granularity=H1&price=M&to=" + enc(Instant.ofEpochSecond(to).toString()) + "&count=5000"
        val response = http.get(url, mapOf("Authorization" to "Bearer ${key.trim()}", "Accept-Datetime-Format" to "RFC3339"))
        checkHttp("OANDA", response)
        return parse(response.body, now)
    }

    companion object {
        /** Името на CFD, което OANDA прие (докато приложението работи). */
        private val working = java.util.concurrent.ConcurrentHashMap<String, String>()

        /** Имената при OANDA за пробване: за CFD — от списъка на инструмента, иначе двойката (EUR_USD). */
        fun symbols(instrument: Instrument): List<String> = instrument.oanda.ifEmpty { listOf(symbol(instrument)) }

        fun symbol(instrument: Instrument) = instrument.oanda.firstOrNull() ?: (instrument.key.take(3) + "_" + instrument.key.drop(3))

        fun parse(body: String, now: Long): Fetched {
            val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: throw RuntimeException("Непонятен отговор от OANDA")
            root["errorMessage"]?.jsonPrimitive?.contentOrNull?.let { throw RuntimeException("OANDA: $it") }
            val bars = ArrayList<Bar>()
            var last: Pair<Long, Double>? = null
            for (row in (root["candles"] as? JsonArray) ?: JsonArray(emptyList())) {
                val o = row as? JsonObject ?: continue
                val t = o["time"]?.jsonPrimitive?.contentOrNull?.let { runCatching { Instant.parse(it).epochSecond }.getOrNull() } ?: continue
                val mid = o["mid"] as? JsonObject ?: continue
                fun v(n: String) = mid[n]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                val op = v("o") ?: continue; val hi = v("h") ?: continue; val lo = v("l") ?: continue; val cl = v("c") ?: continue
                if (last == null || t >= last.first) last = t to cl
                val complete = o["complete"]?.jsonPrimitive?.contentOrNull != "false"
                if (!complete || t + 900 > now) continue
                bars.add(bar(t, op, maxOf(hi, op, cl), minOf(lo, op, cl), cl))
            }
            bars.sortBy { it[0] }
            return Fetched(bars, last?.second, last?.first)
        }
    }
}

/**
 * Polygon.io (вече и Massive): агрегати по 15 минути за C:EURUSD и т.н. Платен план за валутите в реално време.
 * Форматът е по документацията им — не е проверен с истински ключ.
 */
class Polygon(private val http: Http, private val key: String) {
    fun m15(instrument: Instrument, from: Long, now: Long): Fetched {
        val day = DateTimeFormatter.ISO_LOCAL_DATE
        val url = "https://api.polygon.io/v2/aggs/ticker/C:${instrument.key}/range/15/minute/" +
            LocalDate.ofEpochDay(Math.floorDiv(from, 86400L)).format(day) + "/" + LocalDate.ofEpochDay(Math.floorDiv(now, 86400L)).format(day) +
            "?adjusted=true&sort=asc&limit=50000"
        val response = http.get(url, mapOf("Authorization" to "Bearer ${key.trim()}"))
        checkHttp("Polygon", response)
        return parse(response.body, now)
    }

    /** Часови свещи за дните from..to (за проверката назад). */
    fun hours(instrument: Instrument, from: Long, to: Long, now: Long): Fetched {
        val day = DateTimeFormatter.ISO_LOCAL_DATE
        val url = "https://api.polygon.io/v2/aggs/ticker/C:${instrument.key}/range/1/hour/" +
            LocalDate.ofEpochDay(Math.floorDiv(from, 86400L)).format(day) + "/" + LocalDate.ofEpochDay(Math.floorDiv(to, 86400L)).format(day) +
            "?adjusted=true&sort=asc&limit=50000"
        val response = http.get(url, mapOf("Authorization" to "Bearer ${key.trim()}"))
        checkHttp("Polygon", response)
        return parse(response.body, now)
    }

    companion object {
        fun parse(body: String, now: Long): Fetched {
            val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: throw RuntimeException("Непонятен отговор от Polygon")
            val status = root["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (status.equals("ERROR", true) || status.equals("NOT_AUTHORIZED", true)) {
                val message = (root["error"] ?: root["message"])?.jsonPrimitive?.contentOrNull ?: status
                if (Regex("exceeded|too many|limit", RegexOption.IGNORE_CASE).containsMatchIn(message)) throw RateLimited("Polygon: $message")
                if (status.equals("NOT_AUTHORIZED", true)) throw KeyRejected("Polygon не дава тези данни с този план ($message)")
                throw RuntimeException("Polygon: $message")
            }
            val bars = ArrayList<Bar>()
            var last: Pair<Long, Double>? = null
            for (row in (root["results"] as? JsonArray) ?: JsonArray(emptyList())) {
                val o = row as? JsonObject ?: continue
                val t = (o["t"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: continue).toLong() / 1000
                fun v(n: String) = o[n]?.jsonPrimitive?.doubleOrNull
                val op = v("o") ?: continue; val hi = v("h") ?: continue; val lo = v("l") ?: continue; val cl = v("c") ?: continue
                if (last == null || t >= last.first) last = t to cl
                if (t + 900 > now) continue
                bars.add(bar(t, op, maxOf(hi, op, cl), minOf(lo, op, cl), cl))
            }
            bars.sortBy { it[0] }
            return Fetched(bars, last?.second, last?.first)
        }
    }
}

/** До кога да не се пита източникът след отказ: дневен лимит — до полунощ UTC, часов — до следващия час, минутен — около минута. */
fun limitUntil(source: String, message: String, now: Long): Long {
    val m = message.lowercase()
    return when {
        "for the day" in m || "daily" in m || "per day" in m -> Math.floorDiv(now, 86400L) * 86400 + 86400 + 60
        "hour" in m -> Math.floorDiv(now, 3600L) * 3600 + 3600 + 30
        "minute" in m -> now + 70
        source == "tiingo" -> Math.floorDiv(now, 3600L) * 3600 + 3600 + 30
        else -> now + 900
    }
}

fun fetchSize(last: Long?, now: Long, step: Long, minimum: Int): Int =
    if (last == null) 5000 else maxOf(minimum, minOf(5000, ((maxOf(0L, now - last)) / step).toInt() + 8))
