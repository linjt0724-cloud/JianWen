package com.ljt.news.ui.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import com.ljt.news.data.repo.ErrorMarkers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

internal fun clampParagraphTarget(current: Int, delta: Int, size: Int): Int? =
    if (size <= 0) null else (current + delta).coerceIn(0, size - 1)

internal enum class TtsErrorAction { SKIP_NEXT, STOP_END, FAIL_ERROR }

internal const val TTS_MAX_CONSECUTIVE_ERRORS = 3

internal fun decideTtsErrorAction(
    consecutiveErrors: Int,
    currentIndex: Int,
    totalSize: Int,
    maxConsecutiveErrors: Int = TTS_MAX_CONSECUTIVE_ERRORS,
): TtsErrorAction = when {
    consecutiveErrors >= maxConsecutiveErrors -> TtsErrorAction.FAIL_ERROR
    currentIndex + 1 < totalSize -> TtsErrorAction.SKIP_NEXT
    else -> TtsErrorAction.STOP_END
}

/**
 * Android system TTS wrapper for news reading.
 * Lifecycle: init lazily on first use; shutdown() must be called when leaving the reader.
 */
class TtsManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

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
    private var consecutiveErrors = 0
    /** set while the engine is still initializing; auto-starts speech once ready */
    private var pendingStart = false

    private var audioFocusRequest: AudioFocusRequest? = null

    private val listener = object : TextToSpeech.OnInitListener {
        override fun onInit(status: Int) {
            val engine = tts ?: return
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                engine.language = Locale.CHINA
                _state.value = _state.value.copy(state = State.IDLE, message = null)
                if (pendingStart) {
                    pendingStart = false
                    speakCurrent()
                }
            } else {
                pendingStart = false
                abandonFocus()
                _state.value = _state.value.copy(state = State.ERROR, message = ErrorMarkers.TTS_INIT_FAILED)
            }
        }
    }

    fun prepare(paragraphs: List<String>) {
        if (paragraphs.isEmpty()) return
        this.paragraphs = paragraphs
        _state.value = TtsState(state = State.PREPARING, totalParagraphs = paragraphs.size)
        if (tts == null) {
            val engine = TextToSpeech(appContext, listener)
            engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post { consecutiveErrors = 0 }
                }
                override fun onDone(utteranceId: String?) {
                    mainHandler.post { onUtteranceDone(utteranceId) }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post { onUtteranceError(utteranceId) }
                }
            })
            tts = engine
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
        consecutiveErrors = 0
        _state.value = _state.value.copy(state = State.IDLE, currentParagraph = -1)
    }

    fun jump(delta: Int) {
        val target = clampParagraphTarget(_state.value.currentParagraph, delta, paragraphs.size) ?: return
        cursor = target
        consecutiveErrors = 0
        tts?.stop()
        if (audioFocusRequest == null) requestFocus()
        _state.value = _state.value.copy(state = State.SPEAKING, currentParagraph = cursor)
        speakFromCursor()
    }

    private fun speakCurrent() {
        if (paragraphs.isEmpty()) return
        if (audioFocusRequest == null) requestFocus()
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
        if (_state.value.state != State.SPEAKING) return
        val idx = utteranceId?.removePrefix("para_")?.toIntOrNull() ?: return
        if (idx != cursor) return
        consecutiveErrors = 0
        if (idx + 1 < paragraphs.size) {
            cursor = idx + 1
            _state.value = _state.value.copy(currentParagraph = cursor)
            speakFromCursor()
        } else {
            stop()
        }
    }

    private fun onUtteranceError(utteranceId: String?) {
        if (_state.value.state != State.SPEAKING) return
        val idx = utteranceId?.removePrefix("para_")?.toIntOrNull() ?: return
        if (idx != cursor) return
        consecutiveErrors += 1
        when (decideTtsErrorAction(consecutiveErrors, idx, paragraphs.size)) {
            TtsErrorAction.SKIP_NEXT -> {
                cursor = idx + 1
                _state.value = _state.value.copy(currentParagraph = cursor)
                speakFromCursor()
            }
            TtsErrorAction.STOP_END -> stop()
            TtsErrorAction.FAIL_ERROR -> {
                tts?.stop()
                abandonFocus()
                consecutiveErrors = 0
                _state.value = _state.value.copy(state = State.ERROR, message = ErrorMarkers.TTS_INIT_FAILED)
            }
        }
    }

    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null
        ready = false
        pendingStart = false
        cursor = 0
        consecutiveErrors = 0
        _state.value = TtsState()
        abandonFocus()
    }

    private fun requestFocus() {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .build()
        audioFocusRequest = request
        am.requestAudioFocus(request)
    }

    private fun abandonFocus() {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        audioFocusRequest = null
    }
}
