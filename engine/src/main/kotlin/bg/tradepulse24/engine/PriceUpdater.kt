package bg.tradepulse24.engine

data class UpdateReport(val due: Boolean, val ok: Int, val total: Int, val errors: List<String>, val source: String)

/**
 * Обновява цените: първият източник по реда в Настройки е основен, следващите — резерв (Tiingo, Twelve Data, OANDA, Polygon).
 * 15-минутните свещи идват от източника, часовите се сглобяват от тях, дневните — от Twelve Data (на 3 часа)
 * или от часовите. Ключовете са само в телефона.
 */
class PriceUpdater(
    private val store: PriceStore,
    private val http: Http,
    /** Ключ по източник, в реда на ползване. */
    private val keys: Map<String, String>,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val oandaLive: Boolean = false,
) {
    constructor(store: PriceStore, http: Http, tiingoKey: String, twelveKey: String, sleep: (Long) -> Unit = { Thread.sleep(it) }) :
        this(store, http, linkedMapOf("tiingo" to tiingoKey, "twelve" to twelveKey), sleep)

    private val names = PriceSources.NAMES

    /**
     * Време е, когато след последния опит е затворена нова свещ с проверка (Timing: делнично 07–23 ч. на 15 минути, иначе на час;
     * при затворен пазар — веднъж след затварянето). Или когато източникът още не е дал току-що затворената свещ — нов опит
     * след Timing.RETRY, до Timing.RETRY_WINDOW след затварянето.
     */
    fun due(now: Long, state: PriceState): Boolean {
        val close = Timing.lastClose(now) ?: return state.attempt == 0L
        if (state.attempt < close) return true
        return Timing.waiting(state, now) && now - state.attempt >= Timing.RETRY - 15
    }

    fun update(now: Long, force: Boolean = false, pairs: Collection<String> = Instruments.KEYS): UpdateReport {
        val all = Instruments.ALL.filter { it.key in pairs }
        var state = store.state()
        if (!force && !due(now, state)) return UpdateReport(false, 0, 0, state.errors, state.source)
        // Нов опит за закъсняла свещ: само инструментите, които още я нямат.
        val close = Timing.lastClose(now)
        val retry = !force && close != null && state.attempt >= close
        val keys = this.keys.mapValues { it.value.trim() }
        val blocked = state.blocked.filterValues { it.until > now }.toMutableMap()
        val sources = keys.filterValues { it.isNotEmpty() }.keys.filter { it in PriceSources.ALL }
        if (sources.isEmpty()) {
            val errors = listOf("Липсва ключ за цени. Въведи ключ за Tiingo, Twelve Data или OANDA в Настройки.")
            store.saveState(state.copy(attempt = now, errors = errors))
            return UpdateReport(true, 0, all.size, errors, "")
        }
        // Само инструментите, за които има източник (индекс без ключ за OANDA не се брои като неуспех).
        val list = all.filter { inst -> sources.any { PriceSources.supports(it, inst) } }
        val quotes = state.quotes.toMutableMap()
        val d1 = state.d1Updated.toMutableMap()
        val errors = ArrayList<String>()
        val refused = HashSet<String>()
        val used = LinkedHashSet<String>()
        var ok = 0
        var lastTwelve = 0L
        // Докъде стига историята на 15 минути при всеки инструмент (краят на последната затворена свещ).
        val reached = HashMap<String, Long>()
        fun twelvePause() {
            val wait = 10_000 - (System.currentTimeMillis() - lastTwelve)
            if (lastTwelve > 0 && wait > 0) sleep(wait)
            lastTwelve = System.currentTimeMillis()
        }
        for (instrument in list) {
            val pair = instrument.key
            val oldM15 = store.raw(pair, Bars.M15)
            val lastT = oldM15.lastOrNull()?.time
            lastT?.let { reached[pair] = it + 900 }
            if (retry && lastT != null && lastT + 900 >= close!!) { ok += 1; continue }
            var done = false
            // Индексите и петролът — само от OANDA (PriceSources.supports); без такъв ключ се пропускат без грешка.
            val able = sources.filter { PriceSources.supports(it, instrument) }
            if (able.isEmpty()) continue
            for (source in able) {
                if (source in refused || (blocked[source]?.until ?: 0) > now) continue
                try {
                    val fetched = when (source) {
                        PriceSources.TIINGO -> Tiingo(http, keys[source]!!).m15(instrument, lastT ?: (now - 30 * 86400), null, now)
                        PriceSources.TWELVE -> {
                            twelvePause()
                            TwelveData(http, keys[source]!!).series(instrument, "15min", fetchSize(lastT, now, 900, 120), now)
                        }
                        PriceSources.OANDA -> Oanda(http, keys[source]!!, oandaLive).m15(instrument, lastT, now)
                        else -> Polygon(http, keys[source]!!).m15(instrument, lastT ?: (now - 30 * 86400), now)
                    }
                    val merged = Bars.merge(oldM15, fetched.bars, Bars.M15, instrument.digits)
                    store.save(pair, Bars.M15, merged)
                    merged.lastOrNull()?.let { reached[pair] = it.time + 900 }
                    store.save(pair, Bars.H1, Bars.merge(store.raw(pair, Bars.H1), Bars.hoursFromM15(fetched.bars, now), Bars.H1, instrument.digits))
                    if (fetched.price != null && fetched.priceTime != null) quotes[pair] = Quote(fetched.price, fetched.priceTime, names[source] ?: source)
                    used.add(source)
                    done = true
                    ok += 1
                    break
                } catch (e: RateLimited) {
                    blocked[source] = Block(limitUntil(source, e.message ?: "", now), e.message ?: "")
                } catch (e: KeyRejected) {
                    refused.add(source)
                    errors.add(e.message ?: "Ключът е отказан.")
                } catch (e: Exception) {
                    errors.add("${instrument.name}: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            if (!done) {
                if (sources.all { it in refused || (blocked[it]?.until ?: 0) > now }) break
                continue
            }
            try {
                val oldDays = store.raw(pair, Bars.D1)
                if (keys["twelve"].orEmpty().isNotEmpty() && PriceSources.supports(PriceSources.TWELVE, instrument) && "twelve" !in refused && (blocked["twelve"]?.until ?: 0) <= now) {
                    if (now - (d1[pair] ?: 0) >= 3 * 3600) {
                        twelvePause()
                        val days = TwelveData(http, keys["twelve"]!!).series(instrument, "1day", fetchSize(oldDays.lastOrNull()?.time, now, 86400, 15), now)
                        store.save(pair, Bars.D1, Bars.merge(oldDays, days.bars, Bars.D1, instrument.digits))
                        d1[pair] = now
                    }
                } else {
                    val hours = store.raw(pair, Bars.H1).takeLast(400)
                    val days = Bars.daysFromH1(hours, now, oldDays.lastOrNull()?.time ?: 0)
                    if (days.isNotEmpty()) store.save(pair, Bars.D1, Bars.merge(oldDays, days, Bars.D1, instrument.digits))
                }
            } catch (e: RateLimited) {
                blocked["twelve"] = Block(limitUntil("twelve", e.message ?: "", now), e.message ?: "")
            } catch (e: Exception) {
                errors.add("${instrument.name} (дневни): ${e.message ?: e.javaClass.simpleName}")
            }
        }
        val limited = blocked.filterValues { it.until > now }
        if (limited.isNotEmpty()) errors.add("Временно ограничен: " + limited.entries.joinToString { (names[it.key] ?: it.key) + " до " + MarketTime.label(it.value.until, now) })
        val source = used.joinToString(" + ") { names[it] ?: it }
        // Докъде са валутите и металите (индексите и петролът имат почивки в денонощието — не се броят) и закъснението на първата
        // нова свещ с проверка след предишното (само делнично 07–22 ч., до 3 часа — по-голямото е празнина в данните, не закъснение).
        val covered = list.filter { it.kind == AssetKind.FX || it.kind == AssetKind.METAL }.mapNotNull { reached[it.key] }.minOrNull() ?: state.covered
        var lags = state.lags
        if (state.covered > 0 && covered > state.covered) {
            val first = Timing.nextClose(state.covered)
            if (first <= covered && Timing.measured(first) && now - first in 0..3 * 3600) lags = (lags + listOf(listOf(first, now - first))).takeLast(Timing.KEEP_LAGS)
        }
        // Кръстосаните със сигнали — от цените на основните (истинската им цена остава, ако е поне толкова нова).
        state = state.copy(quotes = Crosses.withQuotes(quotes), blocked = limited, d1Updated = d1, attempt = now,
            updated = if (ok > 0) now else state.updated, source = if (ok > 0) source else state.source, errors = errors.distinct().take(6),
            covered = maxOf(covered, state.covered), lags = lags)
        store.saveState(state)
        return UpdateReport(true, ok, list.size, state.errors, state.source)
    }
}
