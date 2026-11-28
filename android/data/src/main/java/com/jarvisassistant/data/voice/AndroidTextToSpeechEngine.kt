package com.jarvisassistant.data.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Local Android TextToSpeech engine with AudioFocus and truthful playback completion callbacks.
 */
class AndroidTextToSpeechEngine(
    context: Context,
    private val onSpeakingStateChanged: (Boolean) -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val audioFocus = AudioFocusHelper(appContext)
    @Volatile
    private var ready = false
    private var engine: TextToSpeech? = null
    private val completionCallbacks = ConcurrentHashMap<String, (Boolean) -> Unit>()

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
                    audioFocus.abandonFocus()
                    onSpeakingStateChanged(false)
                    utteranceId?.let { completionCallbacks.remove(it)?.invoke(true) }
                }

                @Deprecated("Deprecated in API 21")
                override fun onError(utteranceId: String?) {
                    audioFocus.abandonFocus()
                    onSpeakingStateChanged(false)
                    this@AndroidTextToSpeechEngine.onError("TTS utterance playback failed.")
                    utteranceId?.let { completionCallbacks.remove(it)?.invoke(false) }
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    audioFocus.abandonFocus()
                    onSpeakingStateChanged(false)
                    utteranceId?.let { completionCallbacks.remove(it)?.invoke(false) }
                }
            }
        )
    }

    fun speak(text: String, onFinished: (Boolean) -> Unit = {}): Boolean {
        val message = text.trim()
        if (message.isEmpty()) {
            onFinished(false)
            return false
        }
        val active = engine
        if (!ready || active == null) {
            onError("Android TextToSpeech is unavailable or still initializing.")
            onFinished(false)
            return false
        }
        audioFocus.requestSpeechFocus()
        val id = "jarvis-tts-${UUID.randomUUID()}"
        completionCallbacks[id] = onFinished
        val queued = active.speak(message, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
        if (!queued) {
            completionCallbacks.remove(id)
            audioFocus.abandonFocus()
            onError("Failed to queue Android TextToSpeech utterance.")
            onFinished(false)
        }
        return queued
    }

    fun stop() {
        engine?.stop()
        audioFocus.abandonFocus()
        completionCallbacks.values.forEach { it(false) }
        completionCallbacks.clear()
        onSpeakingStateChanged(false)
    }

    fun release() {
        stop()
        engine?.shutdown()
        engine = null
        ready = false
    }
}
