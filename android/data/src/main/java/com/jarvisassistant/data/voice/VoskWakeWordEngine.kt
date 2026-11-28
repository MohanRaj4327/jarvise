package com.jarvisassistant.data.voice

import android.content.Context
import com.jarvisassistant.domain.voice.WakeWordMatcher
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File

enum class VoskAvailability {
    READY,
    MODEL_NOT_INSTALLED,
    ERROR,
}

/**
 * Offline Vosk wake-word engine listening for the "Jarvis" keyword.
 * Looks for an unpacked Vosk model directory at filesDir/vosk-model.
 */
class VoskWakeWordEngine(
    context: Context,
    wakePhrase: String = "jarvis",
    private val onWakeDetected: (trailingCommand: String?) -> Unit,
    private val onStatusMessage: (VoskAvailability, String) -> Unit,
) : RecognitionListener {

    private val appContext = context.applicationContext
    private val matcher = WakeWordMatcher(wakePhrase)
    private var model: Model? = null
    private var speechService: SpeechService? = null

    fun modelDirectory(): File = File(appContext.filesDir, "vosk-model")

    fun start(): Boolean {
        val dir = modelDirectory()
        if (!dir.exists() || !dir.isDirectory) {
            onStatusMessage(
                VoskAvailability.MODEL_NOT_INSTALLED,
                "Offline Vosk model not found at ${dir.absolutePath}. Download vosk-model-small-en-us to enable always-on wake word.",
            )
            return false
        }
        return runCatching {
            val loaded = model ?: Model(dir.absolutePath).also { model = it }
            val recognizer = Recognizer(loaded, 16000.0f)
            speechService?.stop()
            speechService?.shutdown()
            speechService = SpeechService(recognizer, 16000.0f).apply {
                startListening(this@VoskWakeWordEngine)
            }
            onStatusMessage(VoskAvailability.READY, "Vosk wake-word engine active.")
            true
        }.getOrElse { err ->
            onStatusMessage(VoskAvailability.ERROR, "Vosk initialization failed: ${err.message}")
            false
        }
    }

    fun stop() {
        speechService?.stop()
        speechService?.shutdown()
        speechService = null
    }

    fun release() {
        stop()
        model?.close()
        model = null
    }

    override fun onPartialResult(hypothesis: String?) {
        val raw = hypothesis ?: return
        val detection = matcher.evaluate(raw)
        if (detection.detected) {
            onWakeDetected(detection.trailingCommand)
        }
    }

    override fun onResult(hypothesis: String?) {
        val raw = hypothesis ?: return
        val detection = matcher.evaluate(raw)
        if (detection.detected) {
            onWakeDetected(detection.trailingCommand)
        }
    }

    override fun onFinalResult(hypothesis: String?) {
        onResult(hypothesis)
    }

    override fun onError(exception: Exception?) {
        onStatusMessage(VoskAvailability.ERROR, "Vosk microphone error: ${exception?.message ?: "unknown"}")
    }

    override fun onTimeout() {
        // Restart continuous wake-word listening cleanly after recognizer timeout.
        speechService?.startListening(this)
    }
}
