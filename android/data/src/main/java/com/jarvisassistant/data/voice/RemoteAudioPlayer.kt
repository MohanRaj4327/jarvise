package com.jarvisassistant.data.voice

import android.content.Context
import android.media.MediaPlayer
import java.io.File

/**
 * Plays WAV audio bytes synthesized remotely by Gemini TTS or Piper TTS.
 */
class RemoteAudioPlayer(
    context: Context,
    private val onStateChanged: (Boolean) -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private val cacheDir = context.applicationContext.cacheDir
    private var player: MediaPlayer? = null

    fun playWavBytes(wavBytes: ByteArray): Boolean {
        return runCatching {
            stop()
            val tempFile = File(cacheDir, "jarvis-tts-${System.currentTimeMillis()}.wav")
            tempFile.writeBytes(wavBytes)
            player = MediaPlayer().apply {
                setDataSource(tempFile.absolutePath)
                setOnCompletionListener {
                    onStateChanged(false)
                    tempFile.delete()
                }
                setOnErrorListener { _, what, extra ->
                    onStateChanged(false)
                    tempFile.delete()
                    onError("Remote audio playback failed ($what/$extra).")
                    true
                }
                prepare()
                onStateChanged(true)
                start()
            }
            true
        }.getOrElse { err ->
            onStateChanged(false)
            onError("Unable to play synthesized audio: ${err.message}")
            false
        }
    }

    fun stop() {
        player?.runCatching {
            if (isPlaying) stop()
            release()
        }
        player = null
    }
}
