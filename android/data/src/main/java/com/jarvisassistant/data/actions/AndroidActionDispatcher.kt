package com.jarvisassistant.data.actions

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.jarvisassistant.domain.actions.AndroidCommandExecutor
import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.CommandResult
import com.jarvisassistant.domain.model.ExecutionStatus
import com.jarvisassistant.domain.model.TargetDevice
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Executes all supported Android phone-control features while honoring OS permissions and consent.
 */
class AndroidActionDispatcher(
    context: Context,
    private val screenshotManager: AndroidScreenshotManager,
    private val studyPrefs: StudyModePreferences = StudyModePreferences(context),
    private val onRequestScreenCaptureConsent: () -> Unit = {},
    private val onRequestCallPermissions: () -> Unit = {},
    private val onStudyModeChanged: (Boolean) -> Unit = {},
) : AndroidCommandExecutor {

    private val appContext = context.applicationContext

    override suspend fun execute(request: CommandRequest): CommandResult {
        if (request.targetDevice != TargetDevice.ANDROID) {
            return result(request, ExecutionStatus.UNSUPPORTED, "Android dispatcher only executes android commands.", errorCode = "WRONG_TARGET_DEVICE")
        }
        return when (request.action) {
            "open_app" -> openApp(request)
            "call_contact" -> callContact(request)
            "toggle_flashlight" -> toggleFlashlight(request)
            "capture_screenshot" -> captureScreenshot(request)
            "get_battery_info" -> getBatteryInfo(request)
            "get_device_info" -> getDeviceInfo(request)
            "media_control" -> mediaControl(request)
            "get_app_usage" -> getAppUsage(request)
            "set_study_mode" -> setStudyMode(request)
            "schedule_routine" -> scheduleRoutine(request)
            "set_dnd" -> setDnd(request)
            "set_timer" -> setTimer(request)
            "open_calendar" -> openCalendar(request)
            "get_schedule" -> getSchedule(request)
            else -> result(request, ExecutionStatus.BLOCKED, "Action '${request.action}' is not in the Android allowlist.", errorCode = "ACTION_NOT_ALLOWLISTED")
        }
    }

    private fun openApp(request: CommandRequest): CommandResult {
        val appName = request.parameters["app_name"]?.trim().orEmpty()
        if (appName.isEmpty()) {
            return result(request, ExecutionStatus.CLARIFICATION_REQUIRED, "Please specify which app to open.", errorCode = "MISSING_APP_NAME")
        }
        val pm = appContext.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = pm.queryIntentActivities(launcherIntent, 0)
        val resolved = matches.firstOrNull { info ->
            val label = info.loadLabel(pm).toString()
            label.equals(appName, ignoreCase = true) ||
                label.contains(appName, ignoreCase = true) ||
                info.activityInfo.packageName.equals(appName, ignoreCase = true)
        } ?: return result(request, ExecutionStatus.FAILED, "Could not find an installed app matching '$appName'.", errorCode = "APP_NOT_FOUND")

        val pkg = resolved.activityInfo.packageName
        val launch = pm.getLaunchIntentForPackage(pkg)?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?: return result(request, ExecutionStatus.FAILED, "App '$appName' does not expose a launchable activity.", errorCode = "NO_LAUNCH_INTENT")
        appContext.startActivity(launch)
        return result(
            request,
            ExecutionStatus.SUCCESS,
            "Opened ${resolved.loadLabel(pm)}.",
            data = mapOf("package_name" to pkg),
        )
    }

    private fun callContact(request: CommandRequest): CommandResult {
        if (!request.confirmed) {
            return result(request, ExecutionStatus.CONFIRMATION_REQUIRED, "Confirmation is required before placing a phone call.", errorCode = "CONFIRMATION_REQUIRED")
        }
        val contactQuery = request.parameters["contact"]?.trim().orEmpty()
        if (contactQuery.isEmpty()) {
            return result(request, ExecutionStatus.CLARIFICATION_REQUIRED, "Specify a contact name or phone number.", errorCode = "MISSING_CONTACT")
        }

        val hasReadContacts = ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val hasCallPhone = ContextCompat.checkSelfPermission(appContext, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

        val resolvedNumber = if (contactQuery.all { it.isDigit() || it in "+- ()" } && contactQuery.any { it.isDigit() }) {
            contactQuery
        } else {
            if (!hasReadContacts) {
                onRequestCallPermissions()
                return result(request, ExecutionStatus.BLOCKED, "Contacts permission is required to look up '$contactQuery'.", errorCode = "MISSING_CONTACTS_PERMISSION")
            }
            lookupPhoneNumber(contactQuery)
                ?: return result(request, ExecutionStatus.FAILED, "No contact phone number found matching '$contactQuery'.", errorCode = "CONTACT_NOT_FOUND")
        }

        return if (hasCallPhone) {
            val callIntent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$resolvedNumber")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(callIntent)
            result(request, ExecutionStatus.SUCCESS, "Initiated phone call to $contactQuery.", data = mapOf("number" to resolvedNumber))
        } else {
            onRequestCallPermissions()
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$resolvedNumber")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(dialIntent)
            result(request, ExecutionStatus.SUCCESS, "Opened phone dialer for $contactQuery (grant Phone permission for direct calling).", data = mapOf("number" to resolvedNumber, "mode" to "dialer_fallback"))
        }
    }

    private fun lookupPhoneNumber(query: String): String? {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        appContext.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$query%"),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getString(1)
            }
        }
        return null
    }

    private fun toggleFlashlight(request: CommandRequest): CommandResult {
        val turnOn = request.parameters["state"]?.lowercase() != "off"
        val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
            val chars = cameraManager.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return result(request, ExecutionStatus.UNSUPPORTED, "No camera flashlight hardware found on this device.", errorCode = "NO_FLASHLIGHT")

        return runCatching {
            cameraManager.setTorchMode(cameraId, turnOn)
            result(request, ExecutionStatus.SUCCESS, "Flashlight turned ${if (turnOn) "on" else "off"}.", data = mapOf("state" to if (turnOn) "on" else "off"))
        }.getOrElse { err ->
            result(request, ExecutionStatus.FAILED, "Unable to toggle flashlight: ${err.message}", errorCode = "FLASHLIGHT_ERROR")
        }
    }

    private suspend fun captureScreenshot(request: CommandRequest): CommandResult {
        if (!screenshotManager.hasConsent()) {
            onRequestScreenCaptureConsent()
            return result(request, ExecutionStatus.CONFIRMATION_REQUIRED, "Grant Android screen-capture consent in the system dialog, then retry.", errorCode = "SCREEN_CAPTURE_CONSENT_REQUIRED")
        }
        val outcome = suspendCancellableCoroutine { cont ->
            screenshotManager.captureToFile { res ->
                if (cont.isActive) cont.resume(res)
            }
        }
        return outcome.fold(
            onSuccess = { file ->
                result(request, ExecutionStatus.SUCCESS, "Screenshot saved to ${file.name}.", data = mapOf("path" to file.absolutePath))
            },
            onFailure = { err ->
                result(request, ExecutionStatus.FAILED, "Screenshot capture failed: ${err.message}", errorCode = "SCREENSHOT_FAILED")
            },
        )
    }

    private fun getBatteryInfo(request: CommandRequest): CommandResult {
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return result(
            request,
            ExecutionStatus.SUCCESS,
            if (pct >= 0) "Phone battery is $pct% (${if (charging) "charging" else "on battery"})." else "Battery telemetry unavailable.",
            data = mapOf("battery_percent" to pct.toString(), "charging" to charging.toString()),
        )
    }

    private fun getDeviceInfo(request: CommandRequest): CommandResult {
        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = stat.availableBytes / (1024L * 1024L * 1024L)
        val totalGb = stat.totalBytes / (1024L * 1024L * 1024L)
        val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        return result(
            request,
            ExecutionStatus.SUCCESS,
            "$model running Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${freeGb}GB/${totalGb}GB storage free.",
            data = mapOf(
                "model" to model,
                "android_version" to Build.VERSION.RELEASE,
                "sdk_int" to Build.VERSION.SDK_INT.toString(),
                "storage_free_gb" to freeGb.toString(),
                "storage_total_gb" to totalGb.toString(),
            ),
        )
    }

    private fun mediaControl(request: CommandRequest): CommandResult {
        val op = request.parameters["command"]?.lowercase() ?: "play_pause"
        val keyCode = when (op) {
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return result(request, ExecutionStatus.SUCCESS, "Sent Android media command '$op'.")
    }

    private fun getAppUsage(request: CommandRequest): CommandResult {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), appContext.packageName)
        if (mode != AppOpsManager.MODE_ALLOWED) {
            return result(
                request,
                ExecutionStatus.BLOCKED,
                "Usage Access permission is not granted. Enable JARVIS under Settings > Usage Access to inspect app usage.",
                errorCode = "USAGE_ACCESS_REQUIRED",
            )
        }
        val usageStats = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val start = end - 24L * 60L * 60L * 1000L
        val stats = usageStats.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
            .filter { it.totalTimeInForeground > 0 }
            .sortedByDescending { it.totalTimeInForeground }
            .take(5)
        val summary = if (stats.isEmpty()) {
            "No foreground app usage recorded in the last 24 hours."
        } else {
            "Top apps (24h): " + stats.joinToString(", ") { "${it.packageName.substringAfterLast('.')} (${it.totalTimeInForeground / 60000}m)" }
        }
        return result(request, ExecutionStatus.SUCCESS, summary)
    }

    private fun setStudyMode(request: CommandRequest): CommandResult {
        val enable = request.parameters["enabled"]?.lowercase() != "off"
        val duration = request.parameters["duration_minutes"]?.toIntOrNull() ?: studyPrefs.getDurationMinutes()
        val customApps = request.parameters["restricted_apps"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
        if (!customApps.isNullOrEmpty()) {
            studyPrefs.setRestrictedApps(customApps)
        }
        studyPrefs.setStudySession(active = enable, durationMinutes = duration)
        onStudyModeChanged(enable)
        val guardActive = studyPrefs.isAccessibilityGuardEnabled()
        val usageActive = studyPrefs.isUsageAccessGranted()
        val detail = when {
            enable && guardActive ->
                "Study Mode enabled for $duration minutes with active Accessibility app guard."
            enable && usageActive ->
                "Study Mode enabled for $duration minutes (UsageStats monitoring active; enable JARVIS Accessibility Guard for instant redirection)."
            enable ->
                "Study Mode timer started ($duration min). Enable JARVIS Accessibility Guard in Android Settings to block apps automatically."
            else -> "Study Mode deactivated."
        }
        return result(
            request,
            ExecutionStatus.SUCCESS,
            detail,
            data = mapOf(
                "enabled" to enable.toString(),
                "duration_minutes" to duration.toString(),
                "accessibility_guard" to guardActive.toString(),
            ),
        )
    }

    private fun setDnd(request: CommandRequest): CommandResult {
        val enable = request.parameters["enabled"]?.lowercase() != "off"
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            val settingsIntent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(settingsIntent) }
            return result(
                request,
                ExecutionStatus.BLOCKED,
                "Notification Policy Access is required for Do Not Disturb. Opened Android DND access settings.",
                errorCode = "DND_PERMISSION_REQUIRED",
            )
        }
        val filter = if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
        nm.setInterruptionFilter(filter)
        return result(
            request,
            ExecutionStatus.SUCCESS,
            "Do Not Disturb turned ${if (enable) "on" else "off"}.",
            data = mapOf("enabled" to enable.toString()),
        )
    }

    private fun setTimer(request: CommandRequest): CommandResult {
        val seconds = request.parameters["duration_seconds"]?.toIntOrNull()
            ?: ((request.parameters["duration_minutes"]?.toIntOrNull() ?: 0) * 60)
        if (seconds <= 0) {
            return result(request, ExecutionStatus.CLARIFICATION_REQUIRED, "Specify a positive timer duration.", errorCode = "INVALID_TIMER")
        }
        val label = request.parameters["label"]?.takeIf { it.isNotBlank() } ?: "JARVIS Timer"
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(appContext.packageManager) == null) {
            return result(request, ExecutionStatus.UNSUPPORTED, "No Clock app found to handle timer intents.", errorCode = "NO_CLOCK_APP")
        }
        appContext.startActivity(intent)
        val desc = if (seconds >= 60 && seconds % 60 == 0) "${seconds / 60} minute(s)" else "$seconds second(s)"
        return result(request, ExecutionStatus.SUCCESS, "Started $desc timer '$label'.", data = mapOf("seconds" to seconds.toString()))
    }

    private fun openCalendar(request: CommandRequest): CommandResult {
        val calIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_CALENDAR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallbackUri = Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chosen = when {
            calIntent.resolveActivity(appContext.packageManager) != null -> calIntent
            fallbackUri.resolveActivity(appContext.packageManager) != null -> fallbackUri
            else -> null
        } ?: return result(request, ExecutionStatus.UNSUPPORTED, "No calendar application found on this device.", errorCode = "NO_CALENDAR_APP")
        appContext.startActivity(chosen)
        return result(request, ExecutionStatus.SUCCESS, "Opened Calendar on Android.")
    }

    private fun getSchedule(request: CommandRequest): CommandResult {
        val granted = ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            return result(
                request,
                ExecutionStatus.BLOCKED,
                "Calendar permission (READ_CALENDAR) is required to read your schedule.",
                errorCode = "CALENDAR_PERMISSION_REQUIRED",
            )
        }
        val start = System.currentTimeMillis()
        val end = start + 24L * 60L * 60L * 1000L
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(start.toString())
            .appendPath(end.toString())
            .build()
        val titles = mutableListOf<String>()
        appContext.contentResolver.query(
            uri,
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
            null,
            null,
            "${CalendarContract.Instances.BEGIN} ASC",
        )?.use { cursor ->
            while (cursor.moveToNext() && titles.size < 5) {
                val title = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: "Untitled event"
                titles.add(title)
            }
        }
        val msg = if (titles.isEmpty()) {
            "No calendar events scheduled in the next 24 hours."
        } else {
            "Upcoming events: ${titles.joinToString("; ")}."
        }
        return result(request, ExecutionStatus.SUCCESS, msg, data = mapOf("count" to titles.size.toString()))
    }

    private fun scheduleRoutine(request: CommandRequest): CommandResult {
        val name = request.parameters["name"]?.trim().takeIf { !it.isNullOrEmpty() } ?: "Focus Check-in"
        val delayMinutes = request.parameters["delay_minutes"]?.toLongOrNull()?.coerceIn(1L, 1440L) ?: 15L
        val triggerAt = System.currentTimeMillis() + delayMinutes * 60_000L
        val alarm = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, JarvisRoutineReceiver::class.java).putExtra(JarvisRoutineReceiver.EXTRA_ROUTINE_NAME, name)
        val pending = PendingIntent.getBroadcast(
            appContext,
            name.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        return result(request, ExecutionStatus.SUCCESS, "Scheduled routine '$name' in $delayMinutes minute(s).", data = mapOf("delay_minutes" to delayMinutes.toString()))
    }

    private fun result(
        request: CommandRequest,
        status: ExecutionStatus,
        message: String,
        data: Map<String, String> = emptyMap(),
        errorCode: String? = null,
    ) = CommandResult(
        requestId = request.requestId,
        status = status,
        targetDevice = TargetDevice.ANDROID,
        action = request.action,
        message = message,
        data = data,
        errorCode = errorCode,
    )
}
