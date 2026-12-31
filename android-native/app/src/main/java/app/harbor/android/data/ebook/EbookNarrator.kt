package app.harbor.android.data.ebook

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** Android equivalent of PC src-tauri/src/ebook_tts.rs and lib/ebook/narration.ts. */
class EbookNarrator(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val _ready = MutableStateFlow(false)
    val ready = _ready.asStateFlow()
    private val _speaking = MutableStateFlow(false)
    val speaking = _speaking.asStateFlow()
    private val _voices = MutableStateFlow<List<String>>(emptyList())
    val voices = _voices.asStateFlow()
    private val _offset = MutableStateFlow(0)
    val offset = _offset.asStateFlow()
    private var chunks = emptyList<Pair<Int, String>>()
    private var current = 0
    private var generation = 0
    private var closed = false
    private val engine: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        main.post {
            if (!closed && status == TextToSpeech.SUCCESS) {
                _voices.value = engineVoices()
                _ready.value = true
            }
        }
    }

    init {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { main.post {
                if (utteranceId == "$generation:$current" && _speaking.value) {
                    current++
                    if (current < chunks.size) speakCurrent() else _speaking.value = false
                }
            } }
            @Deprecated("Required by TextToSpeech")
            override fun onError(utteranceId: String?) { main.post { if (utteranceId?.startsWith("$generation:") == true) _speaking.value = false } }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) { main.post {
                if (utteranceId == "$generation:$current") _offset.value = (chunks.getOrNull(current)?.first ?: 0) + start
            } }
        })
    }

    private fun engineVoices(): List<String> = engine.voices.orEmpty().sortedWith(compareBy({ it.locale.displayLanguage }, { it.name })).map { it.name }

    fun play(text: String, prefs: EbookReaderSettings, language: String, start: Int = 0) {
        if (!_ready.value || closed) return
        stop()
        engine.language = Locale.forLanguageTag(language.ifBlank { Locale.getDefault().toLanguageTag() })
        engine.voices?.firstOrNull { it.name == prefs.narrationVoice }?.let { engine.voice = it }
        engine.setSpeechRate(prefs.narrationRate.coerceIn(.5f, 2f))
        val max = TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3500)
        val list = mutableListOf<Pair<Int, String>>()
        var offset = start.coerceIn(0, text.length)
        while (offset < text.length) {
            var end = (offset + max).coerceAtMost(text.length)
            if (end < text.length) {
                val boundary = text.lastIndexOfAny(charArrayOf('.', '!', '?', '\n', ' '), end - 1)
                if (boundary > offset + max / 2) end = boundary + 1
            }
            list.add(offset to text.substring(offset, end))
            offset = end
        }
        chunks = list
        current = 0
        if (chunks.isNotEmpty()) { _speaking.value = true; speakCurrent() }
    }

    private fun speakCurrent() {
        val chunk = chunks.getOrNull(current) ?: return
        _offset.value = chunk.first
        if (engine.speak(chunk.second, TextToSpeech.QUEUE_FLUSH, null, "$generation:$current") == TextToSpeech.ERROR) _speaking.value = false
    }

    fun stop() { generation++; engine.stop(); _speaking.value = false }
    fun close() { closed = true; stop(); engine.shutdown(); _ready.value = false }
}
