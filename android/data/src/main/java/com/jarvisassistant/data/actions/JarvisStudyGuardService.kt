package com.jarvisassistant.data.actions

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.jarvisassistant.domain.actions.StudyModePolicy

/**
 * User-enabled AccessibilityService enforcing Study Mode app restrictions.
 * Detects foreground transitions into restricted apps, tracks attempts, and opens JARVIS's
 * Study Focus blocking screen (with timer expiry and emergency exit).
 */
class JarvisStudyGuardService : AccessibilityService() {

    private lateinit var prefs: StudyModePreferences
    private var lastRedirectedPkg: String? = null
    private var lastRedirectEpochMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = StudyModePreferences(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }
        val pkg = event.packageName?.toString() ?: return
        if (!::prefs.isInitialized) {
            prefs = StudyModePreferences(this)
        }
        if (!prefs.checkAndExpireIfNeeded()) return

        val policy = StudyModePolicy(prefs.getRestrictedApps())
        if (!policy.isPackageBlocked(pkg, studyModeActive = true)) return

        val now = System.currentTimeMillis()
        // Debounce repeated window events within 1.5s for the same launch attempt.
        if (pkg == lastRedirectedPkg && now - lastRedirectEpochMs < 1500L) {
            return
        }
        lastRedirectedPkg = pkg
        lastRedirectEpochMs = now
        val attempts = prefs.incrementBlockedAttempt(pkg)

        val blockIntent = Intent().apply {
            setClassName(packageName, "com.jarvisassistant.app.StudyModeBlockActivity")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_BLOCKED_PACKAGE, pkg)
            putExtra(EXTRA_ATTEMPTS, attempts)
            putExtra(EXTRA_REMAINING_MINUTES, prefs.getRemainingMinutes(now) ?: 0)
        }
        runCatching { startActivity(blockIntent) }.onFailure {
            val fallback = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_BLOCKED_PACKAGE, pkg)
            }
            if (fallback != null) {
                startActivity(fallback)
            } else {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }
    }

    override fun onInterrupt() = Unit

    companion object {
        const val EXTRA_BLOCKED_PACKAGE = "study_blocked_package"
        const val EXTRA_ATTEMPTS = "study_blocked_attempts"
        const val EXTRA_REMAINING_MINUTES = "study_remaining_minutes"
    }
}
