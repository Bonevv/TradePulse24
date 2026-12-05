package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** Последната проверка на един източник на календара. */
@Serializable
data class SourceStatus(val at: Long = 0, val ok: Long = 0, val count: Int = 0, val error: String? = null)

/**
 * Източниците на икономическия календар. ForexFactory дава само текущата седмица (неделя – събота) —
 * следващата се появява в неделя. За дните след нея: официалният календар на ONS, датите на централните банки
 * и (с платен ключ) FMP, Finnhub и Trading Economics.
 *
 * Повторения: в дните, които ForexFactory покрива, се показва само неговото (то има прогнози и е най-пълно).
 * След това при две еднакви събития остава това от по-горния източник в PRIORITY.
 */
object CalendarSources {
    const val FF = "forexfactory"
    const val ONS = "ons"
    const val BANKS = "banks"
    const val FMP = "fmp"
    const val FINNHUB = "finnhub"
    const val TE = "tradingeconomics"

    val ALL = listOf(FF, ONS, BANKS, FMP, FINNHUB, TE)
    val FREE = setOf(FF, ONS, BANKS)
    val DEFAULT_ON = setOf(FF, ONS, BANKS)
    /** Кое събитие остава при повторение (по-напред = по-добре): платените имат прогнози, официалните — само дата и час. */
    val PRIORITY = listOf(FF, FMP, FINNHUB, TE, ONS, BANKS)
    val NAMES = mapOf(
        FF to "ForexFactory", ONS to "ONS (статистика на Великобритания)", BANKS to "Централни банки (вградени дати)",
        FMP to "FMP", FINNHUB to "Finnhub", TE to "Trading Economics",
    )
    /** Ключът, без който източникът се пропуска. */
    val KEY = mapOf(FMP to DataKeys.FMP, FINNHUB to DataKeys.FINNHUB, TE to DataKeys.TRADING_ECONOMICS)
    /** На колко секунди се пита всеки източник. ForexFactory — на час; другите се менят рядко. */
    val EVERY = mapOf(FF to 3600L, ONS to 6 * 3600L, BANKS to 6 * 3600L, FMP to 6 * 3600L, FINNHUB to 6 * 3600L, TE to 6 * 3600L)
    /** Колко дни напред се теглят източниците за следващите седмици. */
    const val AHEAD_DAYS = 21L

    fun name(id: String) = NAMES[id] ?: id

    /** Кои източници е време да се питат. Новоизбран източник — веднага; при „Обнови“ — ако са минали 5 минути. */
    fun due(state: CalendarState, on: List<String>, now: Long, force: Boolean): List<String> = on.filter { id ->
        val last = state.sources[id]?.at ?: (if (id == FF) state.attempt else 0L)
        now - last >= (EVERY[id] ?: 3600L) || (force && now - last >= 300)
    }

    fun fetch(http: Http, id: String, keys: Keys, now: Long): List<CalendarEvent> = when (id) {
        FF -> http.get(Calendar.URL, emptyMap(), 20_000).let { r ->
            if (r.code != 200) throw IllegalStateException("отговор ${r.code}")
            Calendar.parse(r.body, now)
        }
        ONS -> http.get(onsUrl(now), mapOf("Accept" to "application/rss+xml, application/xml"), 25_000).let { r ->
            if (r.code != 200) throw IllegalStateException("отговор ${r.code}")
            ons(r.body, now)
        }
        BANKS -> banks(now)
        FMP -> http.get(fmpUrl(keys.get(DataKeys.FMP), now), emptyMap(), 25_000).let { r ->
            if (r.code != 200) throw IllegalStateException("отговор ${r.code}: ${shortDetail(r.body, 120)}")
            fmp(r.body, now)
        }
        FINNHUB -> http.get(finnhubUrl(now), NewsApi.finnhubHeaders(keys.get(DataKeys.FINNHUB)), 25_000).let { r ->
            if (r.code == 401 || r.code == 403) throw IllegalStateException("календарът на Finnhub е само в платения план (${r.code}): ${shortDetail(r.body, 100)}")
            if (r.code != 200) throw IllegalStateException("отговор ${r.code}: ${shortDetail(r.body, 120)}")
            finnhub(r.body, now)
        }
        TE -> http.get(teUrl(keys.get(DataKeys.TRADING_ECONOMICS), now), emptyMap(), 25_000).let { r ->
            if (r.code != 200) throw IllegalStateException("отговор ${r.code}: ${shortDetail(r.body, 120)}")
            tradingEconomics(r.body, now)
        }
        else -> emptyList()
    }

    private fun day(t: Long): LocalDate = Instant.ofEpochSecond(t).atZone(ZoneOffset.UTC).toLocalDate()
    private fun enc(v: String) = URLEncoder.encode(v.trim(), "UTF-8")

    private fun event(src: String, title: String, currency: String, time: Long, impact: String, forecast: String = "", previous: String = "", actual: String? = null, label: String = name(src), tentative: Boolean = false): CalendarEvent {
        val a = actual?.takeIf { it.isNotBlank() }
        return CalendarEvent(Calendar.id(title, currency, time), time, currency, title, impact, forecast, previous, a,
            source = a?.let { label }, via = a?.let { Results.API }, src = src, tentative = tentative)
    }

    // ------------------------------------------------------------------ ONS

    /** Важните (highlight) предстоящи публикации на ONS за следващите 3 седмици, като RSS. */
    fun onsUrl(now: Long): String {
        val a = day(now); val b = day(now + AHEAD_DAYS * 86400)
        return "https://www.ons.gov.uk/releasecalendar?rss&release-type=type-upcoming&highlight=true&limit=100" +
            "&after-day=%02d&after-month=%02d&after-year=%d&before-day=%02d&before-month=%02d&before-year=%d".format(a.dayOfMonth, a.monthValue, a.year, b.dayOfMonth, b.monthValue, b.year)
    }

    /** Заглавието на публикацията → името като в ForexFactory (за превода и съпоставянето) и важност. */
    private val ONS_MAP = listOf(
        "Consumer price inflation, UK" to ("CPI y/y" to "high"),
        "GDP monthly estimate, UK" to ("GDP m/m" to "high"),
        "GDP first quarterly estimate" to ("Prelim GDP q/q" to "high"),
        "UK Labour Market" to ("Claimant Count Change" to "high"),
        "Labour market overview, UK" to ("Claimant Count Change" to "high"),
        "Retail sales, Great Britain" to ("Retail Sales m/m" to "high"),
        "GDP quarterly national accounts" to ("Final GDP q/q" to "medium"),
        "Producer price inflation" to ("PPI Input m/m" to "medium"),
        "Index of Production" to ("Manufacturing Production m/m" to "medium"),
        "UK trade" to ("Goods Trade Balance" to "low"),
        "Public sector finances" to ("Public Sector Net Borrowing" to "low"),
        "Construction output" to ("Construction Output m/m" to "low"),
    )

    fun ons(body: String, now: Long): List<CalendarEvent> {
        val items = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL).findAll(body).map { it.groupValues[1] }.toList()
        if (items.isEmpty() && !body.contains("<rss")) throw IllegalStateException("непонятен отговор от ONS")
        return items.mapNotNull { item ->
            val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(item)?.groupValues?.get(1)?.trim() ?: return@mapNotNull null
            if (title.contains("time series", true) || title.contains("timeseries", true)) return@mapNotNull null
            val (name, impact) = ONS_MAP.firstOrNull { title.startsWith(it.first, true) }?.second ?: return@mapNotNull null
            val date = Regex("<pubDate>(.*?)</pubDate>").find(item)?.groupValues?.get(1)?.trim() ?: return@mapNotNull null
            val t = runCatching { ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond() }.getOrNull() ?: return@mapNotNull null
            if (t < now - 86400) return@mapNotNull null
            event(ONS, name, "GBP", t, impact, label = "ONS")
        }.distinctBy { it.id }.sortedBy { it.time }
    }

    // ------------------------------------------------------------------ централни банки

    /** Ден на решението, час и часова зона. Взети от официалните страници (декември 2026); след 2027 — нужно е обновление на приложението. */
    private data class Bank(val currency: String, val title: String, val zone: String, val time: String, val days: List<String>, val tentative: Boolean = false)

    private val BANK_DATES = listOf(
        // federalreserve.gov/monetarypolicy/fomccalendars.htm — изявлението е в 14:00 Ню Йорк във втория ден.
        Bank("USD", "Federal Funds Rate", "America/New_York", "14:00",
            listOf("2026-12-09", "2027-01-27", "2027-03-17", "2027-04-28", "2027-06-09", "2027-07-28", "2027-09-15", "2027-10-27", "2027-11-17")),
        // ecb.europa.eu — решението в 14:15 Франкфурт, във втория ден на заседанието.
        Bank("EUR", "Main Refinancing Rate", "Europe/Berlin", "14:15",
            listOf("2026-12-17", "2027-02-04", "2027-03-18", "2027-04-29", "2027-06-10", "2027-07-22", "2027-09-09", "2027-10-28", "2027-12-16")),
        // bankofengland.co.uk/monetary-policy/upcoming-mpc-dates — 12:00 Лондон.
        Bank("GBP", "Official Bank Rate", "Europe/London", "12:00",
            listOf("2026-12-17", "2027-02-04", "2027-03-18", "2027-04-29", "2027-06-17", "2027-07-29", "2027-09-16", "2027-11-04", "2027-12-16")),
        // boj.or.jp — последният ден на заседанието; часът не е фиксиран (обикновено около обяд в Токио).
        Bank("JPY", "BOJ Policy Rate", "Asia/Tokyo", "12:00",
            listOf("2026-12-18", "2027-01-22", "2027-03-18", "2027-04-28", "2027-06-11", "2027-07-22", "2027-09-22", "2027-10-29", "2027-12-17"), tentative = true),
        // rba.gov.au/schedules-events/board-meeting-schedules.html — 14:30 Сидни, във втория ден.
        Bank("AUD", "Cash Rate", "Australia/Sydney", "14:30",
            listOf("2026-12-08", "2027-02-09", "2027-03-23", "2027-05-04", "2027-06-22", "2027-08-10", "2027-09-28", "2027-11-02", "2027-12-14")),
        // snb.ch — график на събитията, 09:30 Цюрих.
        Bank("CHF", "SNB Policy Rate", "Europe/Zurich", "09:30",
            listOf("2026-12-10", "2027-03-18", "2027-06-24", "2027-09-23", "2027-12-16")),
    )

    /** Последният вграден ден — след него източникът не дава нищо и предупреждава. */
    val BANKS_UNTIL: LocalDate = BANK_DATES.flatMap { it.days }.maxOf { LocalDate.parse(it) }

    /** Решенията за лихвите от днес до 3 седмици напред (и от вчера — за резултата). */
    fun banks(now: Long): List<CalendarEvent> = BANK_DATES.flatMap { b ->
        b.days.map { d -> LocalDate.parse(d).atTime(LocalTime.parse(b.time)).atZone(ZoneId.of(b.zone)).toEpochSecond() }
            .filter { it >= now - 86400 && it <= now + AHEAD_DAYS * 86400 }
            .map { t -> event(BANKS, b.title, b.currency, t, "high", label = "официален график", tentative = b.tentative) }
    }.sortedBy { it.time }

    // ------------------------------------------------------------------ платени услуги

    private val CURRENCY_OF = mapOf(
        "US" to "USD", "USA" to "USD", "UNITED STATES" to "USD",
        "EU" to "EUR", "EMU" to "EUR", "EZ" to "EUR", "EURO AREA" to "EUR", "EUROZONE" to "EUR", "DE" to "EUR", "GERMANY" to "EUR", "FR" to "EUR", "FRANCE" to "EUR",
        "IT" to "EUR", "ITALY" to "EUR", "ES" to "EUR", "SPAIN" to "EUR",
        "GB" to "GBP", "UK" to "GBP", "UNITED KINGDOM" to "GBP", "JP" to "JPY", "JAPAN" to "JPY", "AU" to "AUD", "AUSTRALIA" to "AUD",
        "NZ" to "NZD", "NEW ZEALAND" to "NZD", "CA" to "CAD", "CANADA" to "CAD", "CH" to "CHF", "SWITZERLAND" to "CHF",
    )

    private fun currency(o: JsonObject, vararg countryFields: String): String? {
        J.str(o, "currency")?.uppercase()?.takeIf { it in Instruments.CURRENCIES }?.let { return it }
        for (f in countryFields) J.str(o, f)?.uppercase()?.let { c -> CURRENCY_OF[c]?.let { return it } }
        return null
    }

    private fun value(o: JsonObject, vararg names: String): String =
        (J.field(o, *names) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }.orEmpty()

    private fun impact(text: String?): String = when (text?.trim()?.lowercase()) {
        "high", "3" -> "high"; "medium", "2" -> "medium"; else -> "low"
    }

    private val SPACE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private fun utc(text: String?): Long? {
        val s = text?.trim()?.takeIf { it.length >= 16 } ?: return null
        runCatching { return Instant.parse(s).epochSecond }
        val norm = s.replace('T', ' ').take(19)
        return runCatching { LocalDateTime.parse(if (norm.length == 16) "$norm:00" else norm, SPACE_TIME).toEpochSecond(ZoneOffset.UTC) }.getOrNull()
    }

    private fun withUnit(v: String, unit: String): String = if (v.isEmpty() || unit !in setOf("%", "K", "M", "B", "T") || v.endsWith(unit)) v else v + unit

    fun fmpUrl(key: String, now: Long) =
        "https://financialmodelingprep.com/stable/economic-calendar?from=${day(now - 86400)}&to=${day(now + AHEAD_DAYS * 86400)}&apikey=" + enc(key)

    /** FMP: [{date "2026-12-09 19:00:00" (UTC), country, currency, event, previous, estimate, actual, impact, unit}]. */
    fun fmp(body: String, now: Long): List<CalendarEvent> {
        J.error(body)?.let { throw IllegalStateException(shortDetail(it, 160)) }
        return J.rows(body).mapNotNull { o ->
            val title = J.str(o, "event", "name") ?: return@mapNotNull null
            val cur = currency(o, "country") ?: return@mapNotNull null
            val t = utc(J.str(o, "date")) ?: return@mapNotNull null
            val unit = J.str(o, "unit").orEmpty()
            event(FMP, title, cur, t, impact(J.str(o, "impact")), withUnit(value(o, "estimate"), unit), withUnit(value(o, "previous"), unit),
                withUnit(value(o, "actual"), unit).takeIf { it.isNotEmpty() && t <= now })
        }.distinctBy { it.id }.sortedBy { it.time }
    }

    fun finnhubUrl(now: Long) = "https://finnhub.io/api/v1/calendar/economic?from=${day(now - 86400)}&to=${day(now + AHEAD_DAYS * 86400)}"

    /** Finnhub: {"economicCalendar":[{time "2026-12-09 19:00:00" (UTC), country "US", event, impact, estimate, prev, actual, unit}]}. */
    fun finnhub(body: String, now: Long): List<CalendarEvent> {
        J.error(body)?.let { throw IllegalStateException(shortDetail(it, 160)) }
        return J.rows(body).mapNotNull { o ->
            val title = J.str(o, "event") ?: return@mapNotNull null
            val cur = currency(o, "country") ?: return@mapNotNull null
            val t = utc(J.str(o, "time")) ?: return@mapNotNull null
            val unit = J.str(o, "unit").orEmpty()
            event(FINNHUB, title, cur, t, impact(J.str(o, "impact")), withUnit(value(o, "estimate"), unit), withUnit(value(o, "prev", "previous"), unit),
                withUnit(value(o, "actual"), unit).takeIf { it.isNotEmpty() && t <= now })
        }.distinctBy { it.id }.sortedBy { it.time }
    }

    fun teUrl(key: String, now: Long) =
        "https://api.tradingeconomics.com/calendar/country/united%20states,euro%20area,germany,united%20kingdom,japan,australia,new%20zealand,canada,switzerland/" +
            "${day(now - 86400)}/${day(now + AHEAD_DAYS * 86400)}?c=" + enc(key) + "&f=json"

    /** Trading Economics: [{Date "2026-12-09T19:00:00" (UTC), Country "United States", Event, Importance 1–3, Actual, Forecast, TEForecast, Previous}]. */
    fun tradingEconomics(body: String, now: Long): List<CalendarEvent> {
        if (!body.trimStart().startsWith("[") && !body.trimStart().startsWith("{")) throw IllegalStateException(shortDetail(body.replace(Regex("<[^>]+>"), " "), 160))
        J.error(body)?.let { throw IllegalStateException(shortDetail(it, 160)) }
        return J.rows(body).mapNotNull { o ->
            val title = J.str(o, "Event", "Category") ?: return@mapNotNull null
            val cur = currency(o, "Country") ?: return@mapNotNull null
            val t = utc(J.str(o, "Date")) ?: return@mapNotNull null
            event(TE, title, cur, t, impact(J.str(o, "Importance")), value(o, "Forecast").ifEmpty { value(o, "TEForecast") }, value(o, "Previous"),
                value(o, "Actual").takeIf { it.isNotEmpty() && t <= now })
        }.distinctBy { it.id }.sortedBy { it.time }
    }

    // ------------------------------------------------------------------ повторения

    private fun policy(title: String) = Calendar.words(title).contains("policy")

    /**
     * Маха повторенията. Дните, в които има събития от ForexFactory (последните 8 дни и напред), са негови — другите източници там не се показват.
     * Извън тях: същата валута, до 1 час разлика и сходно заглавие (или двете са решение за лихвата) → остава по-горният в PRIORITY.
     */
    fun dedupe(events: List<CalendarEvent>, now: Long): List<CalendarEvent> {
        val ffDays = events.filter { (it.src ?: FF) == FF && it.time >= now - 8 * 86400 }.map { day(it.time) }.toSet()
        val ffFrom = ffDays.minOrNull(); val ffTo = ffDays.maxOrNull()
        fun covered(e: CalendarEvent): Boolean {
            if (ffFrom == null || ffTo == null) return false
            val d = day(e.time)
            return !d.isBefore(ffFrom) && !d.isAfter(ffTo)
        }
        val kept = ArrayList<CalendarEvent>()
        val ranked = events.sortedBy { PRIORITY.indexOf(it.src ?: FF).let { i -> if (i < 0) PRIORITY.size else i } }
        for (e in ranked) {
            val src = e.src ?: FF
            if (src != FF && covered(e) && e.time >= now - 8 * 86400) continue
            val twin = kept.any { k ->
                (k.src ?: FF) != src && k.currency == e.currency && abs(k.time - e.time) <= 3600 &&
                    ((policy(k.title) && policy(e.title)) || Calendar.similarity(k.title, e.title) >= 0.5 || Calendar.similarity(e.title, k.title) >= 0.5)
            }
            if (!twin) kept.add(e)
        }
        return kept.sortedBy { it.time }
    }
}
