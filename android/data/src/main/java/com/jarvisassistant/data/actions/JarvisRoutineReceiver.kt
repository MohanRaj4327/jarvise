package com.jarvisassistant.data.actions

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/**
 * Receives scheduled routine alarms and posts a local JARVIS notification.
 */
class JarvisRoutineReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val routineName = intent.getStringExtra(EXTRA_ROUTINE_NAME) ?: "Scheduled JARVIS Routine"
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "JARVIS Routines",
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("J.A.R.V.I.S. 2.0 Routine")
            .setContentText("Triggered: $routineName")
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setAutoCancel(true)
            .build()
        manager.notify(routineName.hashCode(), notification)
    }

    companion object {
        const val CHANNEL_ID = "jarvis_routines"
        const val EXTRA_ROUTINE_NAME = "extra_routine_name"
    }
}
