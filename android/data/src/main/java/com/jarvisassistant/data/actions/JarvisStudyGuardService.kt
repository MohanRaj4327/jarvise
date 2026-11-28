package com.jarvisassistant.data.actions

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.jarvisassistant.domain.actions.StudyModePolicy

/**
 * Optional user-enabled AccessibilityService enforcing Study Mode app restrictions.
 * Only active when explicitly enabled by the user in Android Accessibility settings.
 */
class JarvisStudyGuardService : AccessibilityService() {

    private lateinit var prefs: StudyModePreferences

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = StudyModePreferences(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (!::prefs.isInitialized) {
            prefs = StudyModePreferences(this)
        }
        if (!prefs.isStudyModeActive()) return

        val policy = StudyModePolicy(prefs.getRestrictedApps())
        if (policy.isPackageBlocked(pkg, studyModeActive = true)) {
            // Return gently to the launcher / JARVIS focus screen without bypassing system security.
            val launch = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("study_blocked_package", pkg)
            }
            if (launch != null) {
                startActivity(launch)
            } else {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }
    }

    override fun onInterrupt() = Unit
}
