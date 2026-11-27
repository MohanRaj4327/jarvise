package com.jarvisassistant.app

import com.jarvisassistant.features.dashboard.JarvisUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class MainStateSmokeTest {
    @Test
    fun `initial dashboard state uses JARVIS 2 branding`() {
        val state = JarvisUiState()
        assertEquals("J.A.R.V.I.S. 2.0", state.assistantName)
    }
}
