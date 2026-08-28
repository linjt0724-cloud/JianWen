package com.ljt.news.ui.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import com.ljt.news.data.repo.ErrorMarkers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * Android system TTS wrapper for news reading.
 * Lifecycle: init lazily on first use; shutdown() must be called when leaving the reader.
 */
class TtsManager(private val context: Context) {

    enum class State { IDLE, PREPARING, SPEAKING, PAUSED, ERROR }

    data class TtsState(
        val state: State = State.IDLE,
        val currentParagraph: Int = -1,
        val totalParagraphs: Int = 0,
        val message: String? = null,
    )

    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state

    private var tts: TextToSpeech? = null
    private var ready = false
    private var paragraphs: List<String> = emptyList()
    private var cursor = 0
    /** set while the engine is still initializing; auto-starts speech once ready */
    private var pendingStart = false

    private var audioFocusRequest: AudioFocusRequest? = null

    private val listener = object : TextToSpeech.OnInitListener {
        override fun onInit(status: Int) {
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.CHINA
                _state.value = _state.value.copy(state = State.IDLE, message = null)
                if (pendingStart) {
                    pendingStart = false
                    speakCurrent()
                }
            } else {
                _state.value = _state.value.copy(state = State.ERROR, message = ErrorMarkers.TTS_INIT_FAILED)
            }
        }
    }

    fun prepare(paragraphs: List<String>) {
        if (paragraphs.isEmpty()) return
        this.paragraphs = paragraphs
        _state.value = TtsState(state = State.PREPARING, totalParagraphs = paragraphs.size)
        if (tts == null) {
            val engine = TextToSpeech(context.applicationContext, listener)
            engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { onUtteranceDone(utteranceId) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { onUtteranceDone(utteranceId) }
            })
            tts = engine
            requestFocus()
        }
    }

    /** Start or resume. */
    fun playOrResume(fromParagraph: Int = -1) {
        if (tts == null) { prepare(paragraphs); pendingStart = true; return }
        if (!ready) {
            // engine still initializing; auto-start once onInit succeeds
            pendingStart = true
            if (fromParagraph >= 0) cursor = fromParagraph
            return
        }
        pendingStart = false
        if (fromParagraph >= 0) cursor = fromParagraph
        if (_state.value.state == State.PAUSED && fromParagraph < 0) {
            resumeWithUtteranceId()
            return
        }
        speakCurrent()
    }

    private fun resumeWithUtteranceId() {
        _state.value = _state.value.copy(state = State.SPEAKING)
        speakFromCursor()
    }

    fun pause() {
        // system TTS has no reliable pause; stop here, remember cursor for resume-from-paragraph
        if (_state.value.state == State.SPEAKING) {
            tts?.stop()
            _state.value = _state.value.copy(state = State.PAUSED)
        }
    }

    fun stop() {
        tts?.stop()
        abandonFocus()
        cursor = 0
        _state.value = _state.value.copy(state = State.IDLE, currentParagraph = -1)
    }

    fun jump(delta: Int) {
        val target = (_state.value.currentParagraph + delta).coerceIn(0, paragraphs.size - 1)
        if (paragraphs.isEmpty()) return
        cursor = target
        tts?.stop()
        _state.value = _state.value.copy(state = State.SPEAKING)
        speakFromCursor()
    }

    private fun speakCurrent() {
        if (paragraphs.isEmpty()) return
        cursor = cursor.coerceIn(0, paragraphs.size - 1)
        _state.value = _state.value.copy(state = State.SPEAKING, currentParagraph = cursor)
        speakFromCursor()
    }

    private fun speakFromCursor() {
        val text = paragraphs.getOrNull(cursor)?.take(3500).orEmpty()
        if (text.isBlank()) {
            // empty paragraph: skip forward (or finish when past the end)
            if (cursor + 1 < paragraphs.size) { cursor += 1; speakFromCursor() } else stop()
            return
        }
        tts?.setSpeechRate(1.0f)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "para_$cursor")
    }

    /** Called by utterance progress callback wiring in the screen layer. */
    fun onUtteranceDone(utteranceId: String?) {
        val idx = utteranceId?.removePrefix("para_")?.toIntOrNull() ?: return
        if (idx + 1 < paragraphs.size) {
            cursor = idx + 1
            _state.value = _state.value.copy(currentParagraph = cursor)
            speakFromCursor()
        } else {
            stop()
        }
    }

    fun release() {
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null
        ready = false
        abandonFocus()
    }

    private fun requestFocus() {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .build()
        audioFocusRequest = request
        am.requestAudioFocus(request)
    }

    private fun abandonFocus() {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        audioFocusRequest = null
    }
}
