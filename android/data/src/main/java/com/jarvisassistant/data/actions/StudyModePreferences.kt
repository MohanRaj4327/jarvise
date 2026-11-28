package com.jarvisassistant.data.actions

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import com.jarvisassistant.domain.actions.StudyModePolicy

/**
 * Persistent Study Mode configuration, timer state, blocked-attempt telemetry, and OS capability checks.
 */
class StudyModePreferences(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isStudyModeActive(): Boolean {
        return checkAndExpireIfNeeded()
    }

    fun checkAndExpireIfNeeded(nowMs: Long = System.currentTimeMillis()): Boolean {
        val active = prefs.getBoolean(KEY_ACTIVE, false)
        if (!active) return false
        val endMs = prefs.getLong(KEY_END_EPOCH_MS, 0L)
        val policy = StudyModePolicy(getRestrictedApps())
        if (!policy.isStudyActiveNow(studyModeEnabled = true, endEpochMs = endMs, nowEpochMs = nowMs)) {
            prefs.edit()
                .putBoolean(KEY_ACTIVE, false)
                .putLong(KEY_END_EPOCH_MS, 0L)
                .apply()
            return false
        }
        return true
    }

    fun setStudySession(active: Boolean, durationMinutes: Int = 45) {
        val now = System.currentTimeMillis()
        val endMs = if (active && durationMinutes > 0) now + durationMinutes * 60_000L else 0L
        prefs.edit()
            .putBoolean(KEY_ACTIVE, active)
            .putLong(KEY_END_EPOCH_MS, endMs)
            .apply {
                if (active) {
                    putInt(KEY_BLOCKED_ATTEMPTS, 0)
                    remove(KEY_LAST_BLOCKED_PKG)
                }
            }
            .apply()
    }

    fun setStudyModeActive(active: Boolean) {
        setStudySession(active = active, durationMinutes = if (active) getDurationMinutes() else 0)
    }

    fun getDurationMinutes(): Int = prefs.getInt(KEY_DURATION_MINUTES, 45).coerceIn(5, 240)

    fun setDurationMinutes(minutes: Int) {
        prefs.edit().putInt(KEY_DURATION_MINUTES, minutes.coerceIn(5, 240)).apply()
    }

    fun getEndEpochMs(): Long = prefs.getLong(KEY_END_EPOCH_MS, 0L)

    fun getRemainingMinutes(nowMs: Long = System.currentTimeMillis()): Int? {
        if (!checkAndExpireIfNeeded(nowMs)) return null
        val endMs = getEndEpochMs()
        if (endMs <= 0L) return null
        return (((endMs - nowMs).coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()
    }

    fun getRestrictedApps(): List<String> {
        val raw = prefs.getString(KEY_RESTRICTED_APPS, null)
        return raw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: listOf("YouTube", "Instagram", "Discord", "TikTok", "Reddit")
    }

    fun setRestrictedApps(apps: List<String>) {
        prefs.edit().putString(KEY_RESTRICTED_APPS, apps.joinToString(",")).apply()
    }

    fun incrementBlockedAttempt(pkg: String): Int {
        val next = prefs.getInt(KEY_BLOCKED_ATTEMPTS, 0) + 1
        prefs.edit()
            .putInt(KEY_BLOCKED_ATTEMPTS, next)
            .putString(KEY_LAST_BLOCKED_PKG, pkg)
            .apply()
        return next
    }

    fun getBlockedAttemptsCount(): Int = prefs.getInt(KEY_BLOCKED_ATTEMPTS, 0)

    fun getLastBlockedPackage(): String? = prefs.getString(KEY_LAST_BLOCKED_PKG, null)

    fun isAccessibilityGuardEnabled(): Boolean {
        val enabledServices = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val component = splitter.next()
            if (component.contains("JarvisStudyGuardService", ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    @Suppress("DEPRECATION")
    fun isUsageAccessGranted(): Boolean {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), appContext.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun detectCurrentForegroundPackageViaUsageStats(): String? {
        if (!isUsageAccessGranted()) return null
        val usm = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val start = end - 10_000L
        val events = usm.queryEvents(start, end)
        val event = UsageEvents.Event()
        var latestPkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                latestPkg = event.packageName
            }
        }
        return latestPkg
    }

    companion object {
        private const val PREFS_NAME = "jarvis_study_mode"
        private const val KEY_ACTIVE = "study_mode_active"
        private const val KEY_END_EPOCH_MS = "study_end_epoch_ms"
        private const val KEY_DURATION_MINUTES = "study_duration_minutes"
        private const val KEY_RESTRICTED_APPS = "restricted_apps"
        private const val KEY_BLOCKED_ATTEMPTS = "blocked_attempts"
        private const val KEY_LAST_BLOCKED_PKG = "last_blocked_pkg"
    }
}
