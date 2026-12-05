package bg.tradepulse24.engine

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** Ключовете за данни (пазят се криптирани в телефона като другите). */
object DataKeys {
    const val JBLANKED = "jblanked"
    const val FMP = "fmp"
    const val FINNHUB = "finnhub"
    const val ALPHA_VANTAGE = "alphavantage"
    const val TRADING_ECONOMICS = "tradingeconomics"
    /** Цени: OANDA (демо сметка — безплатно) и Polygon / Massive (платено). */
    const val OANDA = "oanda"
    const val POLYGON = "polygon"
}

/** Помощни функции за търпеливо четене на JSON от различни услуги: ключовете се сравняват без значение от главни и малки букви. */
internal object J {
    fun field(o: JsonObject, vararg names: String): JsonElement? {
        for (n in names) { o[n]?.let { return it }; o.entries.firstOrNull { it.key.equals(n, true) }?.let { return it.value } }
        return null
    }

    fun str(o: JsonObject, vararg names: String): String? =
        (field(o, *names) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }

    /** Първият масив от обекти: самият отговор или поле в него ("data", "events", "results"…). */
    fun rows(body: String): List<JsonObject> {
        val root = JSON.parseToJsonElement(body)
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> root.values.firstOrNull { v -> v is JsonArray && v.any { it is JsonObject } } as? JsonArray
            else -> null
        } ?: return emptyList()
        return array.mapNotNull { it as? JsonObject }
    }

    /** Съобщение за грешка в JSON отговор с код 200 (Alpha Vantage, Finnhub, FMP го правят). */
    fun error(body: String): String? = runCatching {
        val o = JSON.parseToJsonElement(body) as? JsonObject ?: return null
        str(o, "Error Message", "error", "Information", "Note", "message")?.takeIf { o.keys.none { k -> k.equals("feed", true) || k.equals("data", true) } }
    }.getOrNull()
}

/** Новини от услуги с ключ: Finnhub (категория forex) и Alpha Vantage (новини и настроение). */
object NewsApi {
    const val FINNHUB_URL = "https://finnhub.io/api/v1/news?category=forex"
    const val ALPHA_URL = "https://www.alphavantage.co/query?function=NEWS_SENTIMENT&sort=LATEST&limit=50"
    /** Alpha Vantage: 25 заявки на ден безплатно — проверка най-много на 2 часа, с редуване на темите. */
    const val ALPHA_EVERY = 2 * 3600L
    val ALPHA_TOPICS = listOf("economy_macro", "economy_monetary")

    /** Finnhub приема ключа в заглавка — така не остава в адреса. */
    fun finnhubHeaders(key: String) = mapOf("X-Finnhub-Token" to key.trim())

    /** Alpha Vantage приема ключа само в адреса. */
    fun alphaUrl(key: String, now: Long): String = ALPHA_URL + "&topics=" + ALPHA_TOPICS[((now / ALPHA_EVERY) % ALPHA_TOPICS.size).toInt()] + "&apikey=" + java.net.URLEncoder.encode(key.trim(), "UTF-8")

    private fun headline(feed: Feed, source: String, title: String, link: String, time: Long, summary: String, tone: Map<String, Int>, now: Long): Headline {
        val currencies = (Feeds.tag("$title $summary") + tone.keys).distinct()
        return Headline(Calendar.id(title.lowercase(), feed.id, 0), feed.id, source, title, link, minOf(time, now), summary.take(400), currencies,
            tone = tone, release = Releases.fromTitle(title))
    }

    /** [{category, datetime, headline, id, image, related, source, summary, url}] */
    fun finnhub(body: String, feed: Feed, now: Long): List<Headline> {
        J.error(body)?.let { throw IllegalStateException(shortDetail(it, 160)) }
        return J.rows(body).mapNotNull { o ->
            val title = J.str(o, "headline", "title") ?: return@mapNotNull null
            val t = J.str(o, "datetime")?.toDoubleOrNull()?.toLong() ?: now
            headline(feed, (J.str(o, "source")?.let { "$it · Finnhub" } ?: "Finnhub"), Rss.clean(title), J.str(o, "url") ?: "", t, Rss.clean(J.str(o, "summary") ?: ""), emptyMap(), now)
        }
    }

    private val AV_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    /** {"feed":[{title, url, time_published, summary, source, ticker_sentiment:[{ticker:"FOREX:USD", ticker_sentiment_score}]}]}; при грешка — {"Information": …}. */
    fun alphaVantage(body: String, feed: Feed, now: Long): List<Headline> {
        val root = JSON.parseToJsonElement(body) as? JsonObject ?: throw IllegalStateException("непонятен отговор")
        val items = J.field(root, "feed") as? JsonArray ?: throw IllegalStateException(shortDetail(J.error(body) ?: body, 160))
        return items.mapNotNull { row ->
            val o = row as? JsonObject ?: return@mapNotNull null
            val title = J.str(o, "title") ?: return@mapNotNull null
            val t = J.str(o, "time_published")?.let { runCatching { LocalDateTime.parse(it.take(15), AV_TIME).toEpochSecond(ZoneOffset.UTC) }.getOrNull() } ?: now
            val tone = (J.field(o, "ticker_sentiment") as? JsonArray).orEmpty().mapNotNull { x ->
                val s = x as? JsonObject ?: return@mapNotNull null
                val cur = J.str(s, "ticker")?.takeIf { it.startsWith("FOREX:") }?.removePrefix("FOREX:")?.uppercase() ?: return@mapNotNull null
                val score = J.str(s, "ticker_sentiment_score")?.toDoubleOrNull() ?: return@mapNotNull null
                if (cur in Instruments.CURRENCIES && abs(score) >= 0.15) cur to (if (score > 0) 1 else -1) else null
            }.toMap()
            headline(feed, (J.str(o, "source")?.let { "$it · Alpha Vantage" } ?: "Alpha Vantage"), Rss.clean(title), J.str(o, "url") ?: "", t, Rss.clean(J.str(o, "summary") ?: ""), tone, now)
        }
    }
}

/** Кандидат за резултат на събитие от календара — от заглавие, официална статистика, услуга или AI. time = null: часът не е надежден. */
data class ResultCandidate(
    val currency: String,
    val indicator: String,
    val actual: String,
    val forecast: String?,
    val time: Long?,
    val source: String,
    /** official, api, headlines, ai */
    val kind: String,
)

/**
 * Откъде идват резултатите в календара. Безплатният календар (ForexFactory) не ги дава, затова се търсят по реда, избран в Настройки:
 * официални статистики → JBlanked / FMP (с ключ) → новинарски заглавия → AI от заглавията. По-горният източник заменя по-долния.
 */
object Results {
    const val OFFICIAL = "official"
    const val API = "api"
    const val HEADLINES = "headlines"
    const val AI = "ai"
    /** Резултатът е дошъл със самия календар — винаги е най-сигурен. */
    const val CALENDAR = "calendar"
    val DEFAULT_ORDER = listOf(OFFICIAL, API, HEADLINES, AI)
    val NAMES = mapOf(OFFICIAL to "Официални статистики", API to "JBlanked / FMP (с ключ)", HEADLINES to "Новинарски заглавия", AI to "AI от заглавията", CALENDAR to "Календарът")
    val HINTS = mapOf(
        OFFICIAL to "StatCan, BLS и др. — първоизточник, но само за някои показатели и държави.",
        API to "Готови резултати по заглавието на събитието. Нужен е ключ за JBlanked или FMP.",
        HEADLINES to "„… rose to 6.9% vs 6.8% expected“ от FXStreet и др. Без ключ.",
        AI to "AI чете заглавията и вади числото. Най-несигурно — последно.",
    )

    fun normalize(order: List<String>): List<String> = (order.filter { it in DEFAULT_ORDER } + DEFAULT_ORDER).distinct()

    /** Името на източника за показване: „от StatCan (официална статистика)“. */
    fun label(e: CalendarEvent): String? {
        val src = e.source ?: return null
        return when (e.via) {
            OFFICIAL -> "$src (официална статистика)"
            API -> "$src (услуга с ключ)"
            AI -> "AI от заглавие на $src"
            CALENDAR -> src
            else -> "заглавие на $src"
        }
    }

    private val MULT = mapOf("K" to 1e3, "M" to 1e6, "B" to 1e9, "T" to 1e12)
    private val NUM = Regex("^([+-]?\\d+(?:\\.\\d+)?)\\s*([KMBT%])?", RegexOption.IGNORE_CASE)

    private fun unit(text: String) = Regex("([KMBT%])\\s*$", RegexOption.IGNORE_CASE).find(text.trim())?.groupValues?.get(1)?.uppercase() ?: ""
    /** Знаците след точката в стойностите на календара: „150K“ → 0, „0.25%“ → 2. */
    private fun decimals(text: String): Int = Regex("\\d+(?:\\.(\\d+))?").find(text)?.groupValues?.get(1)?.length ?: 1

    private fun fmt(v: Double, digits: Int): String = java.math.BigDecimal(v).setScale(digits, java.math.RoundingMode.HALF_UP).toPlainString()

    /**
     * Стойността във вида на календара: 50000 при прогноза „5.0K“ → „50.0K“; 0.3 при „0.2%“ → „0.3%“.
     * Числа без мярка, по-малки от мярката (199 при „150K“), се приемат за вече в нея.
     */
    fun like(raw: String, like: String): String {
        val clean = raw.trim().replace(" ", "").replace(",", "").removePrefix("+")
        val ref = unit(like)
        val m = NUM.find(clean) ?: return clean
        val v = m.groupValues[1].toDoubleOrNull() ?: return clean
        val u = m.groupValues[2].uppercase()
        if (like.isBlank() || u == ref) return clean
        if (ref == "%") return if (u.isEmpty()) fmt(v, decimals(like)) + "%" else clean
        if (ref.isEmpty()) return if (u == "%") clean else fmt(v * (MULT[u] ?: 1.0), decimals(like))
        if (u == "%") return clean
        val target = MULT[ref] ?: return clean
        val absolute = if (u.isEmpty()) (if (abs(v) >= target) v else v * target) else v * (MULT[u] ?: 1.0)
        return fmt(absolute / target, decimals(like))  + ref
    }

    /** Грубо сито срещу грешно прочетено число: резултатът не може да е десетки пъти извън прогнозата и предишната стойност. */
    fun plausible(actual: String, e: CalendarEvent): Boolean {
        val a = Calendar.number(actual) ?: return false
        val refs = listOfNotNull(Calendar.number(e.forecast), Calendar.number(e.previous))
        if (refs.isEmpty()) return true
        val scale = refs.maxOf { abs(it) }
        val slack = if (e.forecast.contains('%') || e.previous.contains('%')) 2.0 else 0.0
        return abs(a - refs.first()) <= 10 * scale + slack
    }

    private val COUNTRY = mapOf("US" to "USD", "USA" to "USD", "EU" to "EUR", "EMU" to "EUR", "EZ" to "EUR", "DE" to "EUR", "FR" to "EUR", "IT" to "EUR", "ES" to "EUR",
        "GB" to "GBP", "UK" to "GBP", "JP" to "JPY", "CH" to "CHF", "CA" to "CAD", "AU" to "AUD", "NZ" to "NZD")

    private fun value(o: JsonObject, vararg names: String): String? = (J.field(o, *names) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }

    /**
     * JBlanked (ForexFactory през API): заглавията са като в календара, а часът е в часовата зона на услугата —
     * затова се съпоставя по валута и заглавие в последните 12 часа, без час.
     */
    fun jblanked(body: String): List<ResultCandidate> {
        J.error(body)?.let { throw IllegalStateException(shortDetail(it, 160)) }
        return J.rows(body).mapNotNull { o ->
            val name = J.str(o, "Name", "Title", "Event") ?: return@mapNotNull null
            val cur = J.str(o, "Currency", "Country")?.uppercase()?.let { COUNTRY[it] ?: it } ?: return@mapNotNull null
            val actual = value(o, "Actual") ?: return@mapNotNull null
            if (!Regex("\\d").containsMatchIn(actual)) return@mapNotNull null
            ResultCandidate(cur, name, actual, value(o, "Forecast"), null, "JBlanked", API)
        }
    }

    private val FMP_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** FMP: [{date "2026-12-04 13:30:00" (UTC), country, event, currency, previous, estimate, actual, unit}]. */
    fun fmp(body: String): List<ResultCandidate> {
        J.error(body)?.let { throw IllegalStateException(shortDetail(it, 160)) }
        return J.rows(body).mapNotNull { o ->
            val name = J.str(o, "event", "name") ?: return@mapNotNull null
            val cur = (J.str(o, "currency")?.uppercase() ?: J.str(o, "country")?.uppercase()?.let { COUNTRY[it] }) ?: return@mapNotNull null
            val raw = value(o, "actual") ?: return@mapNotNull null
            val unit = J.str(o, "unit")?.takeIf { it in setOf("%", "K", "M", "B", "T") && !raw.endsWith(it) }.orEmpty()
            val t = J.str(o, "date")?.let { d -> runCatching { LocalDateTime.parse(d.take(19).replace('T', ' '), FMP_TIME).toEpochSecond(ZoneOffset.UTC) }.getOrNull() }
            ResultCandidate(cur, name, raw + unit, value(o, "estimate")?.let { it + unit }, t, "FMP", API)
        }
    }

    fun jblankedUrl() = "https://www.jblanked.com/news/api/forex-factory/calendar/today/"
    fun jblankedHeaders(key: String) = mapOf("Authorization" to "Api-Key " + key.trim(), "Content-Type" to "application/json")
    fun fmpUrl(key: String, now: Long): String {
        val day = { t: Long -> java.time.Instant.ofEpochSecond(t).atZone(ZoneOffset.UTC).toLocalDate().toString() }
        return "https://financialmodelingprep.com/stable/economic-calendar?from=${day(now - 86400)}&to=${day(now)}&apikey=" + java.net.URLEncoder.encode(key.trim(), "UTF-8")
    }
}

/** Бутонът „Провери“ за ключовете за данни: една истинска кратка заявка до услугата. */
object DataCheck {
    fun check(http: Http, name: String, key: String, now: Long, oandaLive: Boolean = false): String {
        if (key.isBlank()) return "Няма запазен ключ."
        return runCatching {
            when (name) {
                DataKeys.JBLANKED -> http.get(Results.jblankedUrl(), Results.jblankedHeaders(key), 20_000).let { r ->
                    if (r.code != 200) "JBlanked отказа (${r.code}): ${shortDetail(r.body, 120)}"
                    else "JBlanked приема ключа. Днес в отговора има ${J.rows(r.body).size} събития, от тях с резултат: ${Results.jblanked(r.body).size}."
                }
                DataKeys.FMP -> http.get(Results.fmpUrl(key, now), emptyMap(), 20_000).let { r ->
                    if (r.code != 200) "FMP отказа (${r.code}): ${shortDetail(r.body, 120)}"
                    else "FMP приема ключа. Резултати от вчера и днес: ${Results.fmp(r.body).size}. " + calendarCheck(http, CalendarSources.FMP, key, now)
                }
                DataKeys.FINNHUB -> http.get(NewsApi.FINNHUB_URL, NewsApi.finnhubHeaders(key), 20_000).let { r ->
                    if (r.code != 200) "Finnhub отказа (${r.code}): ${shortDetail(r.body, 120)}"
                    else "Finnhub приема ключа. Заглавия: ${NewsApi.finnhub(r.body, Feeds.DEFAULT.first { it.id == Feeds.FINNHUB }, now).size}. " + calendarCheck(http, CalendarSources.FINNHUB, key, now)
                }
                DataKeys.ALPHA_VANTAGE -> http.get(NewsApi.alphaUrl(key, now), emptyMap(), 20_000).let { r ->
                    if (r.code != 200) "Alpha Vantage отказа (${r.code}): ${shortDetail(r.body, 120)}"
                    else "Alpha Vantage приема ключа. Заглавия: ${NewsApi.alphaVantage(r.body, Feeds.DEFAULT.first { it.id == Feeds.ALPHA_VANTAGE }, now).size}. " +
                        "(Безплатният ключ дава около 25 заявки на ден — приложението пита най-много веднъж на 2 часа.)"
                }
                DataKeys.TRADING_ECONOMICS -> "Trading Economics: " + calendarCheck(http, CalendarSources.TE, key, now)
                DataKeys.OANDA -> {
                    val f = Oanda(http, key, oandaLive).m15(Instruments.ALL.first(), null, now)
                    "OANDA (${if (oandaLive) "истинска сметка" else "демо сметка"}) приема токена. EUR/USD: ${f.bars.size} свещи, последна цена ${f.price ?: "—"}."
                }
                DataKeys.POLYGON -> {
                    val f = Polygon(http, key).m15(Instruments.ALL.first(), now - 3 * 86400, now)
                    "Polygon приема ключа. EUR/USD: ${f.bars.size} свещи за 3 дни, последна цена ${f.price ?: "—"}."
                }
                else -> "Непознат ключ."
            }
        }.getOrElse { it.message ?: it.javaClass.simpleName }
    }

    /** Календарът на услугата: колко събития дава за следващите 3 седмици. */
    private fun calendarCheck(http: Http, id: String, key: String, now: Long): String = runCatching {
        val list = CalendarSources.fetch(http, id, Keys(extra = mapOf(CalendarSources.KEY[id]!! to key)), now)
        val later = list.count { it.time > now + 7 * 86400 }
        "Календар: ${list.size} събития за 3 седмици (след 7 дни: $later)."
    }.getOrElse { "Календар: не е достъпен — ${it.message ?: it.javaClass.simpleName}" }
}
