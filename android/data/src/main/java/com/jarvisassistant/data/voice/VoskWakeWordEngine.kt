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
 * Offline Vosk wake-word engine with mic pause/resume to prevent AudioRecord conflicts
 * and bounded error recovery to avoid infinite restart loops.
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
    private var paused = false
    private var consecutiveErrors = 0

    fun modelDirectory(): File = File(appContext.filesDir, "vosk-model")

    fun start(): Boolean {
        paused = false
        consecutiveErrors = 0
        val dir = modelDirectory()
        if (!dir.exists() || !dir.isDirectory) {
            onStatusMessage(
                VoskAvailability.MODEL_NOT_INSTALLED,
                "Offline Vosk model not found at ${dir.absolutePath}. Push vosk-model-small-en-us to enable wake word.",
            )
            return false
        }
        return runCatching {
            val loaded = model ?: Model(dir.absolutePath).also { model = it }
            startServiceWithModel(loaded)
            onStatusMessage(VoskAvailability.READY, "Vosk wake-word engine active.")
            true
        }.getOrElse { err ->
            onStatusMessage(VoskAvailability.ERROR, "Vosk initialization failed: ${err.message}")
            false
        }
    }

    fun pause() {
        paused = true
        speechService?.stop()
        speechService?.shutdown()
        speechService = null
    }

    fun resume(): Boolean {
        if (!paused && speechService != null) return true
        val loaded = model ?: return start()
        paused = false
        return runCatching {
            startServiceWithModel(loaded)
            true
        }.getOrElse { err ->
            onStatusMessage(VoskAvailability.ERROR, "Vosk resume failed: ${err.message}")
            false
        }
    }

    private fun startServiceWithModel(loaded: Model) {
        speechService?.stop()
        speechService?.shutdown()
        val recognizer = Recognizer(loaded, 16000.0f)
        speechService = SpeechService(recognizer, 16000.0f).apply {
            startListening(this@VoskWakeWordEngine)
        }
    }

    fun stop() {
        paused = true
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
        if (paused) return
        val raw = hypothesis ?: return
        val detection = matcher.evaluate(raw)
        if (detection.detected) {
            consecutiveErrors = 0
            onWakeDetected(detection.trailingCommand)
        }
    }

    override fun onResult(hypothesis: String?) {
        if (paused) return
        val raw = hypothesis ?: return
        val detection = matcher.evaluate(raw)
        if (detection.detected) {
            consecutiveErrors = 0
            onWakeDetected(detection.trailingCommand)
        }
    }

    override fun onFinalResult(hypothesis: String?) {
        onResult(hypothesis)
    }

    override fun onError(exception: Exception?) {
        if (paused) return
        consecutiveErrors += 1
        if (consecutiveErrors >= 3) {
            stop()
            onStatusMessage(
                VoskAvailability.ERROR,
                "Vosk microphone stopped after repeated errors: ${exception?.message ?: "unknown"}",
            )
        } else {
            onStatusMessage(VoskAvailability.ERROR, "Vosk microphone error: ${exception?.message ?: "unknown"}")
        }
    }

    override fun onTimeout() {
        if (!paused) {
            speechService?.startListening(this)
        }
    }
}
