package com.jarvisassistant.domain.actions

/**
 * Pure-Kotlin Study Mode policy evaluating app restrictions and timer expiration.
 */
class StudyModePolicy(
    restrictedEntries: List<String> = listOf("YouTube", "Instagram", "Discord"),
) {
    private val knownPackages = mapOf(
        "youtube" to setOf("com.google.android.youtube"),
        "instagram" to setOf("com.instagram.android"),
        "discord" to setOf("com.discord"),
        "tiktok" to setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "reddit" to setOf("com.reddit.frontpage"),
        "netflix" to setOf("com.netflix.mediaclient"),
        "whatsapp" to setOf("com.whatsapp"),
        "facebook" to setOf("com.facebook.katana"),
        "x" to setOf("com.twitter.android"),
        "twitter" to setOf("com.twitter.android"),
        "snapchat" to setOf("com.snapchat.android"),
        "chrome" to setOf("com.android.chrome"),
    )

    private val normalizedEntries = restrictedEntries
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }

    fun isStudyActiveNow(
        studyModeEnabled: Boolean,
        endEpochMs: Long,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!studyModeEnabled) return false
        if (endEpochMs > 0L && nowEpochMs >= endEpochMs) return false
        return true
    }

    fun isPackageBlocked(packageName: String, studyModeActive: Boolean): Boolean {
        if (!studyModeActive) return false
        val pkg = packageName.trim().lowercase()
        if (pkg.isEmpty() ||
            pkg == "com.jarvisassistant.app" ||
            pkg.startsWith("com.android.systemui") ||
            pkg == "com.android.settings"
        ) {
            return false
        }
        return normalizedEntries.any { entry ->
            if (pkg == entry) return@any true
            val mapped = knownPackages[entry].orEmpty()
            pkg in mapped || (entry.length >= 4 && pkg.contains(entry.replace(" ", "")))
        }
    }
}
