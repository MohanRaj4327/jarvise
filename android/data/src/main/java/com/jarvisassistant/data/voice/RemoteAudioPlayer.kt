package com.jarvisassistant.data.voice

import android.content.Context
import android.media.MediaPlayer
import java.io.File

/**
 * Plays WAV audio bytes synthesized remotely by Gemini TTS or Piper TTS with AudioFocus management.
 */
class RemoteAudioPlayer(
    context: Context,
    private val onStateChanged: (Boolean) -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private val cacheDir = context.applicationContext.cacheDir
    private val audioFocus = AudioFocusHelper(context.applicationContext)
    private var player: MediaPlayer? = null
    private var activeCompletion: ((Boolean) -> Unit)? = null

    fun playWavBytes(wavBytes: ByteArray, onFinished: (Boolean) -> Unit = {}): Boolean {
        return runCatching {
            stop()
            audioFocus.requestSpeechFocus()
            val tempFile = File(cacheDir, "jarvis-tts-${System.currentTimeMillis()}.wav")
            tempFile.writeBytes(wavBytes)
            activeCompletion = onFinished
            player = MediaPlayer().apply {
                setDataSource(tempFile.absolutePath)
                setOnCompletionListener {
                    audioFocus.abandonFocus()
                    onStateChanged(false)
                    tempFile.delete()
                    activeCompletion?.invoke(true)
                    activeCompletion = null
                }
                setOnErrorListener { _, what, extra ->
                    audioFocus.abandonFocus()
                    onStateChanged(false)
                    tempFile.delete()
                    onError("Remote audio playback failed ($what/$extra).")
                    activeCompletion?.invoke(false)
                    activeCompletion = null
                    true
                }
                prepare()
                onStateChanged(true)
                start()
            }
            true
        }.getOrElse { err ->
            audioFocus.abandonFocus()
            onStateChanged(false)
            activeCompletion = null
            onError("Unable to play synthesized audio: ${err.message}")
            onFinished(false)
            false
        }
    }

    fun stop() {
        player?.runCatching {
            if (isPlaying) stop()
            release()
        }
        player = null
        audioFocus.abandonFocus()
        activeCompletion?.invoke(false)
        activeCompletion = null
    }
}
