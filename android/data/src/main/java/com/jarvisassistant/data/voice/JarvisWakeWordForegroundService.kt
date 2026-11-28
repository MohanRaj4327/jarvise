package com.jarvisassistant.data.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Foreground microphone service for explicit user-enabled "Jarvis" wake-word listening.
 * Stops cleanly if RECORD_AUDIO permission is missing rather than bypassing OS restrictions.
 */
class JarvisWakeWordForegroundService : Service() {

    private var wakeEngine: VoskWakeWordEngine? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            sendBroadcast(Intent(ACTION_STATUS_BROADCAST).setPackage(packageName).putExtra(EXTRA_STATUS, "Microphone permission required for wake word."))
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val notification = buildNotification("Wake-word listening armed for 'Jarvis'")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        wakeEngine?.release()
        wakeEngine = VoskWakeWordEngine(
            context = this,
            wakePhrase = "jarvis",
            onWakeDetected = { trailing ->
                val detectedIntent = Intent(ACTION_WAKE_DETECTED)
                    .setPackage(packageName)
                    .putExtra(EXTRA_TRAILING_COMMAND, trailing)
                sendBroadcast(detectedIntent)
            },
            onStatusMessage = { availability, msg ->
                val statusIntent = Intent(ACTION_STATUS_BROADCAST)
                    .setPackage(packageName)
                    .putExtra(EXTRA_STATUS, msg)
                sendBroadcast(statusIntent)
                if (availability != VoskAvailability.READY) {
                    stopSelf()
                }
            },
        ).also { it.start() }

        return START_STICKY
    }

    override fun onDestroy() {
        wakeEngine?.release()
        wakeEngine = null
        super.onDestroy()
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "JARVIS Wake Word",
                NotificationManager.IMPORTANCE_LOW,
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("J.A.R.V.I.S. 2.0")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "jarvis_wake_word"
        const val NOTIFICATION_ID = 2001
        const val ACTION_START = "com.jarvisassistant.action.WAKE_START"
        const val ACTION_STOP = "com.jarvisassistant.action.WAKE_STOP"
        const val ACTION_WAKE_DETECTED = "com.jarvisassistant.action.WAKE_DETECTED"
        const val ACTION_STATUS_BROADCAST = "com.jarvisassistant.action.WAKE_STATUS"
        const val EXTRA_TRAILING_COMMAND = "extra_trailing_command"
        const val EXTRA_STATUS = "extra_status"
    }
}
