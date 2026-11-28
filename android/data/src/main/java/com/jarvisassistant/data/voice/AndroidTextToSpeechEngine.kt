package com.jarvisassistant.data.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/**
 * Local Android TextToSpeech fallback engine with lifecycle and error handling.
 */
class AndroidTextToSpeechEngine(
    context: Context,
    private val onSpeakingStateChanged: (Boolean) -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private val appContext = context.applicationContext
    @Volatile
    private var ready = false
    private var engine: TextToSpeech? = null

    init {
        engine = TextToSpeech(appContext) { initCode ->
            if (initCode == TextToSpeech.SUCCESS) {
                val active = engine
                val langCheck = active?.setLanguage(Locale.US)
                if (langCheck == TextToSpeech.LANG_MISSING_DATA || langCheck == TextToSpeech.LANG_NOT_SUPPORTED) {
                    ready = false
                    onError("TTS English language pack missing on device.")
                } else {
                    active?.setSpeechRate(1.03f)
                    active?.setPitch(0.96f)
                    ready = true
                }
            } else {
                ready = false
                onError("TTS engine failed to initialize ($initCode).")
            }
        }
        engine?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    onSpeakingStateChanged(true)
                }

                override fun onDone(utteranceId: String?) {
                    onSpeakingStateChanged(false)
                }

                @Deprecated("Deprecated in API 21")
                override fun onError(utteranceId: String?) {
                    onSpeakingStateChanged(false)
                    this@AndroidTextToSpeechEngine.onError("TTS utterance playback failed.")
                }
            }
        )
    }

    fun speak(text: String): Boolean {
        val message = text.trim()
        if (message.isEmpty()) return false
        val active = engine
        if (!ready || active == null) {
            onError("Android TextToSpeech is unavailable or still initializing.")
            return false
        }
        val id = "jarvis-tts-${UUID.randomUUID()}"
        return active.speak(message, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
    }

    fun stop() {
        engine?.stop()
        onSpeakingStateChanged(false)
    }

    fun release() {
        engine?.stop()
        engine?.shutdown()
        engine = null
        ready = false
    }
}
