package com.jarvisassistant.data.actions

import android.content.Context
import android.provider.Settings
import android.text.TextUtils

/**
 * Shared state for Study Mode restrictions and Accessibility guard availability.
 */
class StudyModePreferences(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isStudyModeActive(): Boolean = prefs.getBoolean(KEY_ACTIVE, false)

    fun setStudyModeActive(active: Boolean) {
        prefs.edit().putBoolean(KEY_ACTIVE, active).apply()
    }

    fun getRestrictedApps(): List<String> {
        val raw = prefs.getString(KEY_RESTRICTED_APPS, null)
        return raw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: listOf("YouTube", "Instagram", "Discord")
    }

    fun setRestrictedApps(apps: List<String>) {
        prefs.edit().putString(KEY_RESTRICTED_APPS, apps.joinToString(",")).apply()
    }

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

    companion object {
        private const val PREFS_NAME = "jarvis_study_mode"
        private const val KEY_ACTIVE = "study_mode_active"
        private const val KEY_RESTRICTED_APPS = "restricted_apps"
    }
}
