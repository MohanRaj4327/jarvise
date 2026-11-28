package com.jarvisassistant.domain.actions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyModePolicyTest {

    @Test
    fun `blocks restricted apps by friendly name or exact package and expires with timer`() {
        val policy = StudyModePolicy(listOf("YouTube", "Instagram", "com.example.distractinggame"))
        assertFalse(policy.isPackageBlocked("com.google.android.youtube", studyModeActive = false))
        assertTrue(policy.isPackageBlocked("com.google.android.youtube", studyModeActive = true))
        assertTrue(policy.isPackageBlocked("com.instagram.android", studyModeActive = true))
        assertTrue(policy.isPackageBlocked("com.example.distractinggame", studyModeActive = true))
        assertFalse(policy.isPackageBlocked("com.jarvisassistant.app", studyModeActive = true))
        assertFalse(policy.isPackageBlocked("com.android.settings", studyModeActive = true))

        assertTrue(policy.isStudyActiveNow(studyModeEnabled = true, endEpochMs = 2000L, nowEpochMs = 1000L))
        assertFalse(policy.isStudyActiveNow(studyModeEnabled = true, endEpochMs = 2000L, nowEpochMs = 2000L))
    }
}
