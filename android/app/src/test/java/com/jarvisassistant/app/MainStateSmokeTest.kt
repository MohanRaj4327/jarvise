package com.jarvisassistant.app

import com.jarvisassistant.features.dashboard.DashboardUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class MainStateSmokeTest {
    @Test
    fun `initial dashboard state uses JARVIS branding`() {
        val state = DashboardUiState()
        assertEquals("J.A.R.V.I.S.", state.assistantName)
    }
}
