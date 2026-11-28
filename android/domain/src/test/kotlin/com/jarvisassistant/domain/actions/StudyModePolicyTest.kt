package com.jarvisassistant.domain.actions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyModePolicyTest {

    @Test
    fun `blocks restricted social and video apps only when study mode is active`() {
        val policy = StudyModePolicy(listOf("YouTube", "Instagram", "Discord"))
        assertFalse(policy.isPackageBlocked("com.google.android.youtube", studyModeActive = false))
        assertTrue(policy.isPackageBlocked("com.google.android.youtube", studyModeActive = true))
        assertTrue(policy.isPackageBlocked("com.instagram.android", studyModeActive = true))
        assertFalse(policy.isPackageBlocked("com.jarvisassistant.app", studyModeActive = true))
        assertFalse(policy.isPackageBlocked("com.android.calculator2", studyModeActive = true))
    }
}
