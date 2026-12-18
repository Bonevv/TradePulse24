package bg.tradepulse24.engine

/**
 * Кога върви проверката на цените и сигналите — точно след затварянето на свещта, а не когато Android реши.
 * Делнично от 07:00 до 22:45 (София) — при всяка 15-минутна свещ; иначе — при всяка часова; при затворен пазар — не
 * (последната свещ преди затварянето се взима веднъж). Ако източникът още не дава току-що затворената свещ, опитва
 * отново след RETRY само за инструментите без нея — до RETRY_WINDOW след затварянето.
 */
object Timing {
    /** Секунди след затварянето на свещта: източниците на цени вече я дават. */
    const val SETTLE = 75L
    /** Нов опит за закъсняла свещ след толкова секунди… */
    const val RETRY = 150L
    /** …и само до толкова секунди след затварянето; после — при следващата свещ. */
    const val RETRY_WINDOW = 600L
    /** Колко закъснения пази „Състояние“. */
    const val KEEP_LAGS = 96
    private const val M15 = 900L

    /** Проверява ли се при затварянето на свещ в close (секунди): при 15-минутните — делнично 07–22 ч., иначе на час. */
    fun checks(close: Long): Boolean {
        if (Math.floorMod(close, M15) != 0L || !MarketTime.marketOpenAt(close - M15)) return false
        return Math.floorMod(close, 3600L) == 0L || MarketTime.sofia(close).hour in 7..22
    }

    /** Последното затваряне с проверка до now включително (null — няма в последните 4 дни). */
    fun lastClose(now: Long): Long? {
        var c = Math.floorDiv(now, M15) * M15
        repeat(4 * 96) {
            if (checks(c)) return c
            c -= M15
        }
        return null
    }

    /** Следващото затваряне с проверка след t. */
    fun nextClose(t: Long): Long {
        var c = (Math.floorDiv(t, M15) + 1) * M15
        repeat(4 * 96) {
            if (checks(c)) return c
            c += M15
        }
        return c
    }

    /** Чака ли се още закъсняла свещ (опитва отново след RETRY). */
    fun waiting(state: PriceState, now: Long): Boolean {
        val close = lastClose(now) ?: return false
        return state.attempt >= close && state.covered < close && now < close + RETRY_WINDOW
    }

    /** Кога да се събуди приложението: при закъсняла свещ — след RETRY, иначе — SETTLE след следващото затваряне. */
    fun wake(state: PriceState, now: Long): Long = if (waiting(state, now)) now + RETRY else nextClose(now - SETTLE) + SETTLE

    /** За 15-минутните свещи (делнично 07–22 ч.) — тогава се мери закъснението. */
    fun measured(close: Long): Boolean = checks(close) && MarketTime.sofia(close).hour in 7..22

    /** Закъснението в секунди: медиана, 90% и колко са над 5 минути (null — още няма). */
    data class Lags(val n: Int, val median: Long, val p90: Long, val late: Int)

    fun lags(state: PriceState): Lags? {
        val v = state.lags.mapNotNull { it.getOrNull(1) }.sorted()
        if (v.isEmpty()) return null
        fun q(x: Double) = v[minOf(v.size - 1, (x * v.size).toInt())]
        return Lags(v.size, q(0.5), q(0.9), v.count { it > 300 })
    }
}
