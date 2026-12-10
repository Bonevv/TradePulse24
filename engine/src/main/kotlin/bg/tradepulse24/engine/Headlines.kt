package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Източник на заглавия. kind: news — новинарски сайт; bank — централна банка; official — официална статистика
 * (резултатите в текста са първоизточник); api — услуга с ключ (Finnhub, Alpha Vantage).
 * edited — потребителят е сменил адреса; custom — добавен от потребителя; checked — адресът е проверен при писането на приложението.
 */
@Serializable
data class Feed(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val currencies: List<String> = emptyList(),
    val kind: String = "news",
    val edited: Boolean = false,
    val custom: Boolean = false,
    val checked: Boolean = true,
)

/** Обявен резултат на икономически показател, разпознат в заглавие или в текст. by = "ai" — извлечен от AI. */
@Serializable
data class Release(val currency: String, val indicator: String, val actual: String, val forecast: String? = null, val by: String? = null)

@Serializable
data class Headline(
    val id: String,
    val feed: String,
    val source: String,
    val title: String,
    val link: String = "",
    val time: Long,
    val summary: String = "",
    val currencies: List<String> = emptyList(),
    /** Попълва се от AI: превод, важност (high/medium/low), тон по валута (+1/-1/0), кратко защо. */
    val titleBg: String? = null,
    val impact: String? = null,
    val tone: Map<String, Int> = emptyMap(),
    val why: String? = null,
    val release: Release? = null,
    /** Още резултати от текста на официалните статистики (един бюлетин съобщава няколко показателя). */
    val extra: List<Release> = emptyList(),
)

@Serializable
data class FeedStatus(val ok: Boolean, val at: Long, val count: Int = 0, val error: String? = null,
    /** Пауза след „твърде много заявки“ (429): до този момент източникът не се пита. */
    val until: Long = 0)

@Serializable
data class HeadlineState(val items: List<Headline> = emptyList(), val updated: Long = 0, val status: Map<String, FeedStatus> = emptyMap())

object Feeds {
    const val FINNHUB = "finnhub"
    const val ALPHA_VANTAGE = "alphavantage"
    val KINDS = linkedMapOf("news" to "Новини", "bank" to "Централни банки", "official" to "Официална статистика", "api" to "Услуги с ключ")

    /**
     * Безплатни източници. Централните банки и статистиките са първоизточник; FXStreet, investingLive и Google News дават пазарния фон.
     * Адресите с checked = false не са проверени от приложението — включи ги и виж дали отговарят (адресът може да се смени).
     */
    val DEFAULT = listOf(
        Feed("fxstreet", "FXStreet", "https://www.fxstreet.com/rss/news"),
        Feed("investinglive_cb", "investingLive: централни банки", "https://investinglive.com/feed/centralbank"),
        Feed("investinglive", "investingLive (бивш ForexLive): всички", "https://investinglive.com/feed", false, checked = false),
        // Едно търсене за валутите и златото: Google ограничава неофициалния си RSS (429), затова се пита рядко.
        Feed("google", "Google News: Forex и злато", "https://news.google.com/rss/search?q=forex+OR+%22central+bank%22+OR+%22dollar%22+OR+%22gold+price%22+when:1d&hl=en-US&gl=US&ceid=US:en"),
        Feed("gold", "Google News: само злато (вече влиза в горното)", "https://news.google.com/rss/search?q=gold+price+when:1d&hl=en-US&gl=US&ceid=US:en", false, listOf("XAU")),
        Feed("fed", "Федерален резерв (САЩ)", "https://www.federalreserve.gov/feeds/press_all.xml", true, listOf("USD"), "bank"),
        Feed("ecb", "ЕЦБ", "https://www.ecb.europa.eu/rss/press.html", true, listOf("EUR"), "bank"),
        Feed("boe", "Английска централна банка", "https://www.bankofengland.co.uk/rss/news", true, listOf("GBP"), "bank"),
        Feed("snb", "Швейцарска национална банка", "https://www.snb.ch/public/rss/en/news", true, listOf("CHF"), "bank"),
        Feed("rbnz", "Резервна банка на Нова Зеландия", "https://www.rbnz.govt.nz/feeds/news", true, listOf("NZD"), "bank"),
        Feed("boj", "Японска централна банка", "https://www.boj.or.jp/en/rss/whatsnew.xml", false, listOf("JPY"), "bank"),
        Feed("rba", "Резервна банка на Австралия", "https://www.rba.gov.au/rss/rss-cb-media-releases.xml", false, listOf("AUD"), "bank"),
        Feed("boc", "Канадска централна банка", "https://www.bankofcanada.ca/content_type/press-releases/feed/", false, listOf("CAD"), "bank"),
        Feed("statcan", "Статистика Канада (The Daily)", "https://www150.statcan.gc.ca/n1/rss/dai-quo/0-eng.atom", true, listOf("CAD"), "official"),
        Feed("bls", "Бюро по трудова статистика на САЩ (BLS)", "https://www.bls.gov/feed/bls_latest.rss", false, listOf("USD"), "official", checked = false),
        Feed(FINNHUB, "Finnhub: Forex новини", "", true, kind = "api"),
        Feed(ALPHA_VANTAGE, "Alpha Vantage: новини и настроение", "", true, kind = "api"),
    )

    /** Нов собствен източник от адрес; id зависи от адреса. */
    fun custom(name: String, url: String, kind: String = "news", currencies: List<String> = emptyList()) =
        Feed("custom-" + Calendar.id(url.trim(), "feed", 0), name.trim().ifEmpty { url.trim().substringAfter("//").substringBefore("/") }, url.trim(), true, currencies, kind, custom = true, checked = false)

    /** Запазените настройки + новите източници от приложението. Смененият от потребителя адрес се пази. */
    /** Google News: най-често на 30 минути (без проверките на 5 минути около новини) и пауза 2 часа след 429. */
    const val GOOGLE_EVERY = 1800L
    const val LIMIT_PAUSE = 2 * 3600L
    fun google(feed: Feed) = feed.url.contains("news.google.")

    fun merge(saved: List<Feed>): List<Feed> =
        DEFAULT.map { d ->
            saved.firstOrNull { it.id == d.id }?.let { u ->
                val edited = u.edited && u.url.isNotBlank() && u.url != d.url
                d.copy(enabled = u.enabled, url = if (edited) u.url else d.url, edited = edited)
            } ?: d
        } + saved.filter { f -> DEFAULT.none { it.id == f.id } }

    private val TAGS: List<Pair<String, Regex>> = listOf(
        "USD" to """\b(Fed|FOMC|Powell|U\.S\.|US|USD|dollar|Treasur\w*|payrolls?|NFP|Wall Street|White House|Trump)\b""",
        "EUR" to """\b(ECB|Lagarde|euro|eurozone|euro area|EUR|German\w*|Bundesbank|France|French|Italy)\b""",
        "GBP" to """\b(BoE|Bank of England|Bailey|sterling|pound|GBP|UK|U\.K\.|Brit\w*|Reeves)\b""",
        "JPY" to """\b(BoJ|BOJ|Bank of Japan|Ueda|yen|JPY|Japan\w*|Takaichi)\b""",
        "CHF" to """\b(SNB|Swiss|franc|CHF|Switzerland)\b""",
        "CAD" to """\b(BoC|Bank of Canada|Macklem|loonie|CAD|Canad\w*|oil|crude)\b""",
        "AUD" to """\b(RBA|Bullock|Aussie|AUD|Australia\w*|China|Chinese)\b""",
        "NZD" to """\b(RBNZ|kiwi|NZD|New Zealand)\b""",
        "XAU" to """\b(gold|XAU|bullion|precious metals?)\b""",
    ).map { (c, p) -> c to Regex(p, RegexOption.IGNORE_CASE) }

    fun tag(text: String, base: List<String> = emptyList()): List<String> =
        (base + TAGS.filter { it.second.containsMatchIn(text) }.map { it.first }).distinct()

    /** Свързаните инструменти от осемте със сигнали: двойките с валутата; златото — при XAU и USD. */
    fun pairsFor(currencies: Collection<String>): List<String> = Instruments.CORE.filter { inst ->
        inst.currencies.any { it in currencies } || (inst.key == "XAUUSD" && "XAU" in currencies)
    }.map { it.key }
}

/** Разпознава заглавия с обявени данни и без AI, напр. "Canada Unemployment Rate rose to 6.9% in November vs. 6.8% expected". */
object Releases {
    private val COUNTRY = listOf(
        "USD" to "US|U\\.S\\.|United States|American", "CAD" to "Canada|Canadian", "GBP" to "UK|U\\.K\\.|United Kingdom|Britain|British",
        "EUR" to "Eurozone|Euro area|Euro Zone|EMU|Germany|German|France|French|Italy|Italian|Spain|Spanish", "JPY" to "Japan|Japanese|Tokyo",
        "AUD" to "Australia|Australian", "NZD" to "New Zealand|NZ", "CHF" to "Switzerland|Swiss",
    ).map { (c, p) -> c to Regex("^(?:$p)\\b\\s*'?s?\\s*", RegexOption.IGNORE_CASE) }
    private const val VERBS = "rise|rises|rose|fall|falls|fell|increase|increased|increases|decrease|decreased|decreases|climb|climbed|climbs|drop|dropped|drops|" +
        "decline|declined|declines|ease|eased|eases|come in|came in|comes in|arrive|arrived|arrives|remain|remained|remains|stand|stood|stands|" +
        "tick up|ticked up|ticks up|tick down|ticked down|ticks down|jump|jumped|jumps|plunge|plunged|plunges|surge|surged|surges|" +
        "edge up|edged up|edges up|edge down|edged down|edges down|grow|grew|grows|expand|expanded|expands|contract|contracted|contracts|" +
        "improve|improved|improves|slow|slowed|slows|accelerate|accelerated|accelerates|register|registered|registers|print|printed|prints|" +
        "hold steady|held steady|holds steady|steady|unchanged|beat|beats|miss|misses|missed|hit|hits|reach|reached|reaches"
    /** Глагол („rises to“, „came in at“) или двоеточие („Employment Change: 25.3K“) между показателя и стойността. */
    private val VERB = Regex("\\s*:\\s+|\\s+($VERBS)\\b(?:\\s+(by|to|at|on))?\\s+", RegexOption.IGNORE_CASE)
    private val VALUE = Regex("^([+-]?\\d+(?:[.,]\\d+)?)\\s*(%|K|M|B|T|million|billion|thousand)?", RegexOption.IGNORE_CASE)
    private const val V = "([+-]?\\d+(?:[.,]\\d+)?\\s*(?:%|K|M|B|T)?)"
    private const val EXPECTED = "(?:expectations|forecasts?|consensus|estimates?)"
    private val EXPECT = listOf(
        "(?:vs\\.?|versus|against|than)\\s+(?:the\\s+)?(?:expected|expectations|forecast|consensus|estimates?)?\\s*(?:of\\s+)?\\(?$V",
        "(?:above|below|beating|missing|matching|in line with|meeting|short of)\\s+(?:the\\s+)?(?:market\\s+)?$EXPECTED\\s*(?:of\\s+)?\\(?$V",
        "$V\\)?\\s+(?:expected|forecast|consensus)",
        "(?:expected|forecast|consensus|estimates?)\\s*(?:of|at|:)?\\s*\\(?$V",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }
    /** FXStreet: „X below expectations (0.3%) in March: Actual (0.2%)“, „X meets forecasts (0.3%) in August“. */
    private val COMPARE = Regex("\\s+(above|below|beats?|misses|missed|meets?|matches|in line with|exceeds?|tops?)\\s+(?:the\\s+)?(?:market\\s+)?$EXPECTED\\s*\\(?$V\\)?", RegexOption.IGNORE_CASE)
    private val ACTUAL = Regex("actual\\s*[:(]?\\s*$V", RegexOption.IGNORE_CASE)
    private val PREFIX = Regex("^(?:breaking|flash|update|alert|live|just in|data)\\s*[:\\-–|]\\s*", RegexOption.IGNORE_CASE)
    private val DOWN = Regex("^(?:fall|falls|fell|decrease|decreased|decreases|drop|dropped|drops|decline|declined|declines|contract|contracted|contracts|plunge|plunged|plunges)$", RegexOption.IGNORE_CASE)

    private fun clean(v: String) = v.replace(" ", "").replace(',', '.').removePrefix("+")

    fun fromTitle(raw: String): Release? {
        val title = raw.trim().replace(PREFIX, "")
        val (currency, prefix) = COUNTRY.firstNotNullOfOrNull { (c, r) -> r.find(title)?.let { c to it } } ?: return null
        val rest = title.substring(prefix.range.last + 1).trimStart(':', '-', '–', ' ')
        val verb = VERB.find(rest)
        val cmp = COMPARE.find(rest)
        // 1) Без глагол: сравнение с очакванията, а резултатът е в „Actual (…)“ или е равен на прогнозата.
        if (cmp != null && (verb == null || cmp.range.first < verb.range.first)) {
            val indicator = rest.substring(0, cmp.range.first).trim().trimEnd(':', ',')
            if (indicator.isEmpty() || indicator.length > 80) return null
            val forecast = clean(cmp.groupValues[2])
            val word = cmp.groupValues[1].lowercase()
            val actual = ACTUAL.find(rest.substring(cmp.range.last + 1))?.groupValues?.get(1)?.let(::clean)
                ?: if (word.startsWith("meet") || word.startsWith("match") || word == "in line with") forecast else return null
            return Release(currency, indicator, actual, forecast)
        }
        // 2) С глагол или двоеточие: „X came in at 0.2%, below expectations (0.3%)“, „X rises to 6.8% vs 6.6% expected“.
        if (verb == null) return null
        val colon = verb.groupValues[1].isEmpty()
        val indicator = rest.substring(0, verb.range.first).trim().trimEnd(':', ',')
        if (indicator.isEmpty() || indicator.length > 80) return null
        val v = VALUE.find(rest.substring(verb.range.last + 1)) ?: return null
        val unit = when (v.groupValues[2].lowercase()) { "thousand" -> "K"; "million" -> "M"; "billion" -> "B"; else -> v.groupValues[2].uppercase() }
        var actual = clean(v.groupValues[1]) + unit
        // „Employment decreased by 71.2K“ → −71.2K.
        if (DOWN.matches(verb.groupValues[1].trim()) && verb.groupValues[2].let { it.isEmpty() || it.equals("by", true) } && !v.groupValues[1].startsWith("-")) actual = "-$actual"
        val after = rest.substring(verb.range.last + 1 + v.range.last + 1)
        val expected = EXPECT.firstNotNullOfOrNull { it.find(after)?.groupValues?.get(1) }?.let(::clean)
        // Само двоеточие без очаквания е твърде неясно („EUR/USD: 1.0850“).
        if (colon && expected == null) return null
        return Release(currency, indicator, actual, expected)
    }
}

/**
 * Резултати от текста на официалните статистики: „Employment rose by 50,000 (+0.2%) in November, and the unemployment rate fell
 * 0.1 percentage points to 6.5%.“ Валутата е известна от източника. Всяко изречение и част с „and“ се проверява поотделно.
 */
object Official {
    private val VERBS = Regex("\\b(rose|rises|rise|increased|increases|fell|falls|fall|decreased|decreases|declined|declines|edged up|edged down|edges up|edges down|" +
        "was up|were up|was down|were down|grew|grows|contracted|contracts|was unchanged|remained|remains|was|were|came in|stood|ticked up|ticked down|advanced|dropped|gained|lost)\\b", RegexOption.IGNORE_CASE)
    private val DOWN = Regex("fell|falls|fall|decreased|decreases|declined|declines|edged down|edges down|was down|were down|contracted|contracts|ticked down|dropped|lost", RegexOption.IGNORE_CASE)
    private const val NUM = "([+-]?\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*(%|K|M|B|thousand|million|billion)?"
    private val TO = Regex("\\bto\\s+(?:a\\s+(?:seasonally adjusted\\s+)?(?:annual rate of\\s+)?)?$NUM", RegexOption.IGNORE_CASE)
    private val BY = Regex("^\\s*(?:by\\s+|at\\s+|of\\s+)?(?:an?\\s+)?$NUM", RegexOption.IGNORE_CASE)
    private val YY = Regex("year over year|year-over-year|12 months|12-month|from a year earlier|annual|y/y", RegexOption.IGNORE_CASE)
    private val MM = Regex("month over month|month-over-month|from the previous month|monthly|m/m|seasonally adjusted basis in", RegexOption.IGNORE_CASE)
    private val QQ = Regex("quarter over quarter|quarter-over-quarter|from the previous quarter|quarterly|q/q", RegexOption.IGNORE_CASE)
    private val LEAD = Regex("^(?:over|in|for|during) the (?:last|past|previous) \\d+ months,?\\s*", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex(NUM, RegexOption.IGNORE_CASE)
    private val COLON = Regex("^([A-Za-z][A-Za-z0-9 ()'/&-]{2,70}?):\\s*$NUM", RegexOption.IGNORE_CASE)

    private fun value(m: MatchResult): String {
        val unit = when (m.groupValues[2].lowercase()) { "thousand" -> "K"; "million" -> "M"; "billion" -> "B"; else -> m.groupValues[2].uppercase() }
        return m.groupValues[1].replace(",", "").removePrefix("+") + unit
    }

    fun fromText(text: String, currency: String): List<Release> {
        if (currency !in Instruments.CURRENCIES) return emptyList()
        val clean = text.replace(Regex("\\bper ?cent\\b", RegexOption.IGNORE_CASE), "%").replace(Regex("(\\d)\\s+%"), "$1%").replace(Regex("\\s+"), " ")
        val out = ArrayList<Release>()
        for (raw in clean.split(Regex("(?<=[.;])\\s+|,\\s+(?:and|while|whereas)\\s+|;\\s*"))) {
            var clause = raw.trim().trimEnd('.')
            val lead = LEAD.find(clause)
            var period = if (lead != null) "y/y" else ""
            if (lead != null) clause = clause.substring(lead.range.last + 1)
            // „Consumer Price Index: 0.3% in Oct 2026“
            val colon = COLON.find(clause)
            if (colon != null) {
                NUMBER.find(clause, colon.groupValues[1].length + 1)?.let { out.add(Release(currency, colon.groupValues[1].trim(), value(it))) }
                continue
            }
            val verb = VERBS.find(clause) ?: continue
            var indicator = clause.substring(0, verb.range.first).trim().removePrefix("The ").removePrefix("the ").trim().trimEnd(',')
            if (indicator.length < 3 || indicator.length > 70 || !indicator.first().isLetter()) continue
            val rest = clause.substring(verb.range.last + 1)
            val to = TO.find(rest)
            val by = BY.find(rest)
            val v = when { to != null -> value(to); by != null -> value(by); else -> continue }
            val signed = if (to == null && DOWN.matches(verb.value) && !v.startsWith("-") && v.trimEnd('%', 'K', 'M', 'B') != "0") "-$v" else v
            if (period.isEmpty()) period = when { YY.containsMatchIn(rest) -> "y/y"; QQ.containsMatchIn(rest) -> "q/q"; MM.containsMatchIn(rest) -> "m/m"; else -> "" }
            if (period.isNotEmpty() && !Regex("[ym]/[ym]|q/q", RegexOption.IGNORE_CASE).containsMatchIn(indicator)) indicator = "$indicator $period"
            out.add(Release(currency, indicator, signed))
        }
        return out.distinctBy { it.indicator.lowercase() to it.actual }.take(6)
    }
}

/** Прост и търпелив четец на RSS 2.0 и Atom — без зависимост от платформата. */
object Rss {
    private val ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "#39" to "'")

    fun clean(text: String): String {
        var s = text.replace(Regex("<!\\[CDATA\\[(.*?)]]>", RegexOption.DOT_MATCHES_ALL), "$1")
        s = s.replace(Regex("<[^>]*>"), " ")
        s = s.replace(Regex("&(#x[0-9a-fA-F]+|#\\d+|\\w+);")) { m ->
            val k = m.groupValues[1]
            when {
                k.startsWith("#x") -> k.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
                k.startsWith("#") -> ENTITIES[k] ?: k.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
                else -> ENTITIES[k] ?: m.value
            }
        }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun tag(block: String, vararg names: String): String? {
        for (name in names) {
            val m = Regex("<$name(?:\\s[^>]*)?>(.*?)</$name>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(block)
            if (m != null) return m.groupValues[1]
        }
        return null
    }

    fun time(text: String?): Long? {
        val s = text?.let { clean(it) }?.takeIf { it.isNotEmpty() } ?: return null
        runCatching { return OffsetDateTime.parse(s).toEpochSecond() }
        runCatching { return ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond() }
        for (p in listOf("EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, d MMM yyyy HH:mm:ss zzz", "EEE, dd MMM yyyy HH:mm zzz", "dd MMM yyyy HH:mm:ss Z")) {
            runCatching { return ZonedDateTime.parse(s, DateTimeFormatter.ofPattern(p, Locale.ENGLISH)).toEpochSecond() }
        }
        return null
    }

    fun parse(body: String, feed: Feed, now: Long): List<Headline> {
        val blocks = Regex("<(item|entry)(?:\\s[^>]*)?>(.*?)</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(body).map { it.groupValues[2] }.toList()
        return blocks.mapNotNull { b ->
            var title = clean(tag(b, "title") ?: return@mapNotNull null)
            if (title.isEmpty()) return@mapNotNull null
            var source = feed.name
            // Google News добавя " - Издание" в края на заглавието.
            if (feed.url.contains("news.google.")) {
                val src = tag(b, "source")?.let { clean(it) }
                if (!src.isNullOrEmpty()) { source = src; title = title.removeSuffix(" - $src").trim() }
            }
            val link = tag(b, "link")?.let { clean(it) }?.takeIf { it.isNotEmpty() }
                ?: Regex("<link[^>]*href=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(b)?.groupValues?.get(1) ?: ""
            val t = time(tag(b, "pubDate", "published", "updated", "dc:date")) ?: now
            val full = clean(tag(b, "description", "summary", "content") ?: "")
            val summary = full.take(400)
            val id = Calendar.id(title.lowercase(), feed.id, 0)
            // Официалните статистики: резултатите са в текста, а валутата е на държавата на източника.
            val official = if (feed.kind == "official" && feed.currencies.size == 1) Official.fromText("$title. ${full.take(1500)}", feed.currencies[0]) else emptyList()
            Headline(id, feed.id, source, title, link, minOf(t, now), summary, Feeds.tag("$title $summary", feed.currencies), release = Releases.fromTitle(title), extra = official)
        }
    }

    /** Нови заглавия отпред; повторения (едно и също заглавие от две места) се махат; пази се 3 дни. */
    fun merge(old: List<Headline>, fresh: List<Headline>, now: Long): List<Headline> {
        val byId = LinkedHashMap<String, Headline>()
        for (h in old) byId[h.id] = h
        for (h in fresh) { val o = byId[h.id]; byId[h.id] = if (o == null) h else o.copy(time = minOf(o.time, h.time)) }
        val seen = HashSet<String>()
        return byId.values.filter { it.time >= now - 3 * 86400 }.sortedByDescending { it.time }
            .filter { seen.add(it.title.lowercase().replace(Regex("[^a-z0-9]"), "").take(80)) }.take(300)
    }

    fun load(file: File): HeadlineState = runCatching { JSON.decodeFromString(HeadlineState.serializer(), file.readText()) }.getOrDefault(HeadlineState())
    fun save(file: File, state: HeadlineState) = writeAtomic(file, JSON.encodeToString(HeadlineState.serializer(), state))
}
