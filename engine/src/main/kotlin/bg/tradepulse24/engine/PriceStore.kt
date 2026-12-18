package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Quote(val price: Double, val time: Long, val source: String = "")

@Serializable
data class Block(val until: Long, val reason: String = "")

@Serializable
data class PriceState(
    val quotes: Map<String, Quote> = emptyMap(),
    val blocked: Map<String, Block> = emptyMap(),
    val d1Updated: Map<String, Long> = emptyMap(),
    val attempt: Long = 0,
    val updated: Long = 0,
    val source: String = "",
    val errors: List<String> = emptyList(),
    /** До кое затваряне на 15-минутна свещ са изтеглени валутите и металите (най-старото сред тях) — виж Timing. */
    val covered: Long = 0,
    /** Последните закъснения: [затваряне на свещта, секунди до проверката с нея] — за „Състояние“. */
    val lags: List<List<Long>> = emptyList(),
)

val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

/** Файлово хранилище за свещите. Първото пускане взима началната история от приложението (seed). */
class PriceStore(private val root: File, private val seed: (String) -> String? = { name -> PriceStore::class.java.getResource("/seed/$name")?.readText() }) {
    private val dir = File(root, "prices").apply { mkdirs() }
    private val stateFile = File(dir, "state.json")

    private fun file(pair: String, tf: String) = File(dir, "${pair}_$tf.json")

    fun text(pair: String, tf: String): String {
        val f = file(pair, tf)
        if (!f.exists()) {
            val initial = seed("${pair}_$tf.json") ?: "{\"bars\":[]}"
            writeAtomic(f, initial)
        }
        return f.readText()
    }

    /** Свещите, както са записани (за обновяването им). */
    fun raw(pair: String, tf: String): List<Bar> = Bars.fromJson(text(pair, tf))

    /**
     * Свещите за следене и графики. Кръстосана двойка със сигнали — сметната от основните (Crosses); истинските ѝ свещи (теглят се,
     * докато имаш своя сделка с нея) — ако стигат поне до същото време.
     */
    fun bars(pair: String, tf: String): List<Bar> {
        val legs = Crosses.LEGS[pair] ?: return raw(pair, tf)
        val synth = Crosses.bars(pair, raw(legs[0].first, tf), raw(legs[1].first, tf))
        val f = file(pair, tf)
        val own = if (f.exists()) Bars.fromJson(f.readText()) else emptyList()
        return if (own.isNotEmpty() && (synth.isEmpty() || own.last().time >= synth.last().time)) own else synth
    }

    /** Има ли вече свещи за инструмента (без да се създава празен файл) — за кръстосаните двойки, теглени само при нужда. */
    fun has(pair: String, tf: String): Boolean = file(pair, tf).exists() || Instruments.get(pair)?.core == true || Crosses.isCross(pair)

    fun save(pair: String, tf: String, bars: List<Bar>) {
        val digits = Instruments.get(pair)?.digits ?: 5
        writeAtomic(file(pair, tf), Bars.toJson(bars, digits))
    }

    fun state(): PriceState = runCatching { JSON.decodeFromString<PriceState>(stateFile.readText()) }.getOrDefault(PriceState())
    fun saveState(state: PriceState) = writeAtomic(stateFile, JSON.encodeToString(PriceState.serializer(), state))

    /** Последното време на свещ за всеки инструмент и графика — за екрана „Данни“. */
    fun coverage(): Map<String, Map<String, Long?>> = Instruments.KEYS.filter { has(it, Bars.M15) }.associateWith { pair ->
        Bars.TIMEFRAMES.associateWith { tf -> bars(pair, tf).lastOrNull()?.time }
    }
}

fun writeAtomic(file: File, text: String) {
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(file)) { file.delete(); if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() } }
}
