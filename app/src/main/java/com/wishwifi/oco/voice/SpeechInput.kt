package com.wishwifi.oco.voice

/**
 * Voice input wrapper around Android's SpeechRecognizer (push once to listen, tap again to stop).
 * Adapted from tokenarc/open-jarvis's `STTEngine` / `AndroidSTTEngine` (MIT, see NOTICE.md),
 * simplified to Android's system recognizer — no bundled model, no extra permissions beyond RECORD_AUDIO.
 */

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

class SpeechInput(context: Context) {

    private val appContext = context.applicationContext

    private var recognizer: SpeechRecognizer? = null
    private var onResult: ((String) -> Unit)? = null
    private var onError: ((String) -> Unit)? = null
    var onPartial: ((String) -> Unit)? = null

    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _listening.value = true
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _listening.value = false
        }

        override fun onError(error: Int) {
            _listening.value = false
            onError?.invoke(errorCode(error))
        }

        override fun onResults(results: Bundle?) {
            _listening.value = false
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            if (text.isNotEmpty()) onResult?.invoke(text)
            else onError?.invoke(ERROR_NO_SPEECH)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            if (text.isNotEmpty()) onPartial?.invoke(text)
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    fun isAvailable(): Boolean = runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

    /** Tap once to start listening; tap again while listening to stop. Main thread only. */
    fun toggle(onResult: (String) -> Unit, onError: (String) -> Unit) {
        if (_listening.value) {
            stop()
            return
        }
        start(onResult, onError)
    }

    fun start(onResult: (String) -> Unit, onError: (String) -> Unit) {
        if (!isAvailable()) {
            onError(ERROR_UNAVAILABLE)
            return
        }
        this.onResult = onResult
        this.onError = onError
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(appContext).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        _listening.value = true
        try {
            r.startListening(intent)
        } catch (_: Throwable) {
            _listening.value = false
            onError(ERROR_UNAVAILABLE)
        }
    }

    fun stop() {
        _listening.value = false
        runCatching { recognizer?.stopListening() }
    }

    fun release() {
        stop()
        runCatching { recognizer?.destroy() }
        recognizer = null
        onResult = null
        onError = null
        onPartial = null
    }

    private fun errorCode(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> ERROR_PERMISSION
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> ERROR_NO_SPEECH
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "busy"
        SpeechRecognizer.ERROR_AUDIO -> "audio"
        SpeechRecognizer.ERROR_CLIENT -> "client"
        else -> "error $code"
    }

    companion object {
        const val ERROR_UNAVAILABLE = "unavailable"
        const val ERROR_PERMISSION = "permission"
        const val ERROR_NO_SPEECH = "no_speech"
    }
}
