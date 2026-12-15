package bg.tradepulse24.engine

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.FunctionBinding
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.Executors

/**
 * Изпълнява JS двигателя на TradePulse24 (fx-*.js) във вграден QuickJS — без браузър и без мрежа.
 * Едни и същи правила и симулация като в сайта и в тестовете с Node.
 */
class SignalEngine private constructor(private val js: QuickJs, private val thread: ExecutorCoroutineDispatcher) : Closeable {
    @Volatile private var input: String = "{}"

    companion object {
        val FILES = listOf("fx-core", "fx-costs", "fx-indicators", "fx-series", "fx-backtest", "fx-strategies", "fx-builder", "fx-library",
            "fx-candidates", "fx-book-candidates", "fx-revisions", "fx-catalog", "fx-new-candidates", "fx-v8-candidates", "fx-evaluation", "fx-entry", "fx-engine", "fx-manage",
            "fx-news", "mobile")

        /** QuickJS работи на собствена нишка с голям стек — така дълбоките изчисления не удрят лимита на стека. */
        suspend fun create(): SignalEngine {
            val thread = Executors.newSingleThreadExecutor { r -> Thread(null, r, "quickjs", 32L * 1024 * 1024).apply { isDaemon = true } }.asCoroutineDispatcher()
            return try { withContext(thread) { setup(thread) } } catch (e: Throwable) { thread.close(); throw e }
        }

        private suspend fun setup(thread: ExecutorCoroutineDispatcher): SignalEngine {
            val js = QuickJs.create(thread)
            js.memoryLimit = 1024L * 1024 * 1024
            js.maxStackSize = 16L * 1024 * 1024
            val engine = SignalEngine(js, thread)
            js.defineBinding("tpInput", object : FunctionBinding<String> {
                override fun invoke(args: Array<Any?>): String = engine.input
            })
            js.evaluate<Any?>("var self = globalThis;", "init.js", false)
            for (name in FILES) {
                val code = SignalEngine::class.java.getResource("/js/$name.js")?.readText() ?: error("Липсва $name.js")
                js.evaluate<Any?>(code, "$name.js", false)
            }
            return engine
        }
    }

    private suspend fun call(function: String, payload: String): String = withContext(thread) {
        input = payload
        try { js.evaluate<String>("$function(tpInput())", "call.js", false) } finally { input = "{}"; js.gc() }
    }

    suspend fun info(): String = withContext(thread) { js.evaluate<String>("TP.info()", "info.js", false) }

    /**
     * {"now":…,"prices":{…},"quotes":{…} — без затварящата скоба; общото начало за run и chart.
     * Кръстосаните със сигнали не се подават: двигателят ги смята от основните им (свещите и цената сега), както в теста.
     */
    private fun prices(now: Long, store: PriceStore, wanted: Set<String>): StringBuilder {
        val pairs = Crosses.sources(wanted)
        val quotes = store.state().quotes
        val sb = StringBuilder(4_000_000)
        sb.append("{\"now\":").append(now).append(",\"prices\":{")
        pairs.forEachIndexed { i, pair ->
            if (i > 0) sb.append(',')
            sb.append('"').append(pair).append("\":{")
            Bars.TIMEFRAMES.forEachIndexed { j, tf ->
                if (j > 0) sb.append(',')
                sb.append('"').append(tf).append("\":").append(Bars.arrayText(store.text(pair, tf)))
            }
            sb.append('}')
        }
        sb.append("},\"quotes\":{")
        quotes.filterKeys { it in pairs }.entries.forEachIndexed { i, (pair, q) ->
            if (i > 0) sb.append(',')
            sb.append('"').append(pair).append("\":{\"price\":").append(q.price).append(",\"time\":").append(q.time).append('}')
        }
        sb.append('}')
        return sb
    }

    private fun str(v: String) = JSON.encodeToString(kotlinx.serialization.serializer<String>(), v)

    /** Графиката на сигнала: последните bars свещи от графиката на стратегията, сделките ѝ по инструмента и линиите на индикаторите. */
    suspend fun chart(now: Long, store: PriceStore, strategyId: String, pair: String, bars: Int = 240, keep: List<String> = emptyList()): ChartData {
        val sb = prices(now, store, setOf(pair))
        sb.append(",\"id\":").append(str(strategyId)).append(",\"pair\":").append(str(pair)).append(",\"bars\":").append(bars)
        sb.append(",\"keep\":[").append(keep.joinToString(",") { str(it) }).append("]}")
        return JSON.decodeFromString(ChartData.serializer(), call("TP.chart", sb.toString()))
    }

    /** Сигналите за избраните стратегии × инструменти. */
    suspend fun run(now: Long, store: PriceStore, items: Map<String, List<String>>, keep: List<String> = emptyList()): SignalRun {
        val pairs = items.values.flatten().toSortedSet()
        val sb = prices(now, store, pairs)
        sb.append(",\"items\":[")
        items.entries.forEachIndexed { i, (id, list) ->
            if (i > 0) sb.append(',')
            sb.append("{\"id\":").append(JSON.encodeToString(kotlinx.serialization.serializer<String>(), id)).append(",\"pairs\":[")
            sb.append(list.joinToString(",") { "\"$it\"" }).append("]}")
        }
        sb.append("],\"keep\":[").append(keep.joinToString(",") { JSON.encodeToString(kotlinx.serialization.serializer<String>(), it) }).append("]}")
        val out = call("TP.run", sb.toString())
        return JSON.decodeFromString(SignalRun.serializer(), out)
    }

    /** Проверка „от теста насам“: приключилите сделки със сигнал след since (без него) за избраните стратегии × инструменти (TP.forward). */
    suspend fun forward(now: Long, store: PriceStore, items: Map<String, List<String>>, since: Long): ForwardRun {
        val pairs = items.values.flatten().toSortedSet()
        val sb = prices(now, store, pairs)
        sb.append(",\"since\":").append(since).append(",\"items\":[")
        items.entries.forEachIndexed { i, (id, list) ->
            if (i > 0) sb.append(',')
            sb.append("{\"id\":").append(str(id)).append(",\"pairs\":[").append(list.joinToString(",") { str(it) }).append("]}")
        }
        sb.append("]}")
        return JSON.decodeFromString(ForwardRun.serializer(), call("TP.forward", sb.toString()))
    }

    /** Проверка назад: обобщение на сделките със сигнал преди until върху старата история от store (TP.backward). */
    suspend fun backward(now: Long, store: PriceStore, items: Map<String, List<String>>, until: Long): BackRun {
        val pairs = items.values.flatten().toSortedSet()
        val sb = prices(now, store, pairs)
        sb.append(",\"until\":").append(until).append(",\"items\":[")
        items.entries.forEachIndexed { i, (id, list) ->
            if (i > 0) sb.append(',')
            sb.append("{\"id\":").append(str(id)).append(",\"pairs\":[").append(list.joinToString(",") { str(it) }).append("]}")
        }
        sb.append("]}")
        return JSON.decodeFromString(BackRun.serializer(), call("TP.backward", sb.toString()))
    }

    /** Превод на заглавия от календара: двойки [на български, обяснение]. */
    suspend fun translate(titles: List<String>): List<Pair<String, String>> {
        if (titles.isEmpty()) return emptyList()
        val payload = JSON.encodeToString(kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.serializer<String>()), titles)
        val out = JSON.decodeFromString(kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.serializer<String>())), call("TP.news", payload))
        return out.map { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
    }

    override fun close() {
        runCatching { runBlocking(thread) { js.close() } }
        thread.close()
    }
}

/** Един двигател за целия процес (работникът и екранът): създава се при нужда и се освобождава след работа. */
class SharedEngine(private val factory: suspend () -> SignalEngine = { SignalEngine.create() }) {
    private val mutex = Mutex()
    private var engine: SignalEngine? = null

    suspend fun <T> use(block: suspend (SignalEngine) -> T): T = mutex.withLock {
        val e = engine ?: factory().also { engine = it }
        try { block(e) } catch (t: Throwable) { runCatching { e.close() }; engine = null; throw t }
    }

    suspend fun release() = mutex.withLock { engine?.close(); engine = null }
}
