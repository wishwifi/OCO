package com.wishwifi.oco.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Text-to-speech for OCO's replies — adapted from tokenarc/open-jarvis's `AndroidTTSEngine`
 * (MIT, see NOTICE.md). Uses the device's system TTS engine and the device's language.
 */
class TtsEngine(context: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                val current = tts ?: return@TextToSpeech
                runCatching {
                    val lang = current.setLanguage(Locale.getDefault())
                    if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                        current.language = Locale.US
                    }
                    current.setSpeechRate(1.05f)
                }
            }
        }
    }

    fun speak(text: String) {
        val clean = text
            .replace(Regex("\\[\\{.*?\\}]"), "")
            .replace(Regex("[\\[\\]{}\":]"), " ")
            .trim()
        if (!ready || clean.isEmpty()) return
        runCatching {
            tts?.speak(clean.take(500), TextToSpeech.QUEUE_FLUSH, null, "oco_${System.currentTimeMillis()}")
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
    }

    fun release() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ready = false
    }
}
