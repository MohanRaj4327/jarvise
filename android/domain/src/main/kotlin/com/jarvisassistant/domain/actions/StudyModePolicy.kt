package com.jarvisassistant.domain.actions

/**
 * Pure-Kotlin helper deciding whether a launched foreground package is restricted in Study Mode.
 */
class StudyModePolicy(
    restrictedAppNames: List<String> = listOf("YouTube", "Instagram", "Discord"),
) {
    private val knownPackages = mapOf(
        "youtube" to setOf("com.google.android.youtube"),
        "instagram" to setOf("com.instagram.android"),
        "discord" to setOf("com.discord"),
        "tiktok" to setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "reddit" to setOf("com.reddit.frontpage"),
        "netflix" to setOf("com.netflix.mediaclient"),
    )

    private val normalizedNames = restrictedAppNames.map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    fun isPackageBlocked(packageName: String, studyModeActive: Boolean): Boolean {
        if (!studyModeActive) return false
        val pkg = packageName.lowercase()
        if (pkg == "com.jarvisassistant.app" || pkg.startsWith("com.android.systemui")) {
            return false
        }
        return normalizedNames.any { appName ->
            val mapped = knownPackages[appName].orEmpty()
            pkg in mapped || pkg.contains(appName.replace(" ", ""))
        }
    }
}
