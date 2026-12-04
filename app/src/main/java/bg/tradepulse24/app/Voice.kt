package bg.tradepulse24.app

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Четене на глас на български с гласа на телефона (Google или Samsung). Без интернет, ако гласът е изтеглен. */
class Voice(private val context: Context) {
    enum class Status { STARTING, READY, NO_BULGARIAN, UNAVAILABLE }

    private val _status = MutableStateFlow(Status.STARTING)
    val status: StateFlow<Status> = _status
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking

    private var tts: TextToSpeech? = null
    private var ready = CompletableDeferred<Boolean>()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    @Synchronized
    private fun start(): CompletableDeferred<Boolean> {
        if (tts != null) return ready
        ready = CompletableDeferred()
        val done = ready
        tts = TextToSpeech(context.applicationContext) { code ->
            val engine = tts
            if (code != TextToSpeech.SUCCESS || engine == null) { _status.value = Status.UNAVAILABLE; done.complete(false); return@TextToSpeech }
            val bg = Locale.forLanguageTag("bg-BG")
            val result = engine.setLanguage(bg)
            _status.value = if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) Status.NO_BULGARIAN else Status.READY
            engine.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { _speaking.value = true }
                override fun onDone(id: String?) { finish(id) }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) { finish(id) }
                override fun onError(id: String?, errorCode: Int) { finish(id) }
                override fun onStop(id: String?, interrupted: Boolean) { finish(id) }
            })
            done.complete(true)
        }
        return done
    }

    private fun finish(id: String?) {
        id?.let { waiting.remove(it)?.complete(Unit) }
        if (waiting.isEmpty()) _speaking.value = false
    }

    fun warmUp() { start() }

    /** Добавя текста в опашката и изчаква да бъде изречен (до 3 минути). */
    suspend fun say(text: String, rate: Float = 1f, flush: Boolean = false): Boolean {
        val clean = text.replace(Regex("[*#_`>|]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return false
        if (withTimeoutOrNull(8_000) { start().await() } != true) return false
        val engine = tts ?: return false
        engine.setSpeechRate(rate.coerceIn(0.5f, 2f))
        val parts = split(clean)
        var last: CompletableDeferred<Unit>? = null
        parts.forEachIndexed { i, part ->
            val id = UUID.randomUUID().toString()
            val wait = CompletableDeferred<Unit>().also { waiting[id] = it }
            val mode = if (flush && i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (engine.speak(part, mode, null, id) != TextToSpeech.SUCCESS) { waiting.remove(id); wait.complete(Unit) }
            last = wait
        }
        withTimeoutOrNull(180_000) { last?.await() }
        return true
    }

    /** Гласовите машини имат лимит за дължина — режем по изречения. */
    private fun split(text: String): List<String> {
        val max = (TextToSpeech.getMaxSpeechInputLength() - 50).coerceAtLeast(500).coerceAtMost(3000)
        if (text.length <= max) return listOf(text)
        val out = ArrayList<String>(); val sb = StringBuilder()
        for (sentence in text.split(Regex("(?<=[.!?])\\s+"))) {
            if (sb.length + sentence.length + 1 > max && sb.isNotEmpty()) { out.add(sb.toString()); sb.clear() }
            sb.append(sentence.take(max)).append(' ')
        }
        if (sb.isNotBlank()) out.add(sb.toString().trim())
        return out
    }

    /** Расте при всяко „Спри“ — така опашката от съобщения разбира, че трябва да спре изцяло. */
    @Volatile var stops = 0
        private set

    fun stop() {
        stops++
        tts?.stop()
        waiting.values.forEach { it.complete(Unit) }
        waiting.clear()
        _speaking.value = false
    }

    fun shutdown() { stop(); tts?.shutdown(); tts = null; _status.value = Status.STARTING }
}
