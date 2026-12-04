package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class Feed(val id: String, val name: String, val url: String, val enabled: Boolean = true, val currencies: List<String> = emptyList())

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
)

@Serializable
data class FeedStatus(val ok: Boolean, val at: Long, val count: Int = 0, val error: String? = null)

@Serializable
data class HeadlineState(val items: List<Headline> = emptyList(), val updated: Long = 0, val status: Map<String, FeedStatus> = emptyMap())

object Feeds {
    /** Безплатни източници. Централните банки са първоизточник; FXStreet и Google News дават пазарния фон. */
    val DEFAULT = listOf(
        Feed("fxstreet", "FXStreet", "https://www.fxstreet.com/rss/news"),
        Feed("fed", "Федерален резерв (САЩ)", "https://www.federalreserve.gov/feeds/press_all.xml", true, listOf("USD")),
        Feed("ecb", "ЕЦБ", "https://www.ecb.europa.eu/rss/press.html", true, listOf("EUR")),
        Feed("boe", "Английска централна банка", "https://www.bankofengland.co.uk/rss/news", true, listOf("GBP")),
        Feed("google", "Google News: Forex", "https://news.google.com/rss/search?q=forex+OR+%22central+bank%22+OR+%22dollar%22+when:1d&hl=en-US&gl=US&ceid=US:en"),
        Feed("boj", "Японска централна банка", "https://www.boj.or.jp/en/rss/whatsnew.xml", false, listOf("JPY")),
        Feed("rba", "Резервна банка на Австралия", "https://www.rba.gov.au/rss/rss-cb-media-releases.xml", false, listOf("AUD")),
        Feed("boc", "Канадска централна банка", "https://www.bankofcanada.ca/content_type/press-releases/feed/", false, listOf("CAD")),
        Feed("gold", "Google News: злато", "https://news.google.com/rss/search?q=gold+price+when:1d&hl=en-US&gl=US&ceid=US:en", false, listOf("XAU")),
    )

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

    /** Свързаните инструменти: двойките с валутата; златото — при XAU и USD. */
    fun pairsFor(currencies: Collection<String>): List<String> = Instruments.ALL.filter { inst ->
        inst.currencies.any { it in currencies } || (inst.key == "XAUUSD" && "XAU" in currencies)
    }.map { it.key }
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
            val summary = clean(tag(b, "description", "summary", "content") ?: "").take(400)
            val id = Calendar.id(title.lowercase(), feed.id, 0)
            Headline(id, feed.id, source, title, link, minOf(t, now), summary, Feeds.tag("$title $summary", feed.currencies))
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
