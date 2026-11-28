package com.jarvisassistant.features.main

import com.jarvisassistant.features.dashboard.AssistantMode
import com.jarvisassistant.features.dashboard.ConnectionTransport
import com.jarvisassistant.features.dashboard.TtsBackend
import com.jarvisassistant.features.navigation.JarvisDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisMainViewModelTest {

    @Test
    fun `navigation updates current destination`() {
        val vm = JarvisMainViewModel()
        vm.navigateTo(JarvisDestination.DEVICES)
        assertEquals("devices", vm.uiState.value.currentDestination)
    }

    @Test
    fun `sensitive command raises confirmation dialog and resolves cleanly`() {
        val vm = JarvisMainViewModel()
        vm.submitQuery("Jarvis, lock my computer")
        val pending = vm.uiState.value.pendingConfirmation
        assertNotNull(pending)
        assertEquals("lock_workstation", pending?.action)

        vm.resolveConfirmation(approved = false)
        assertNull(vm.uiState.value.pendingConfirmation)
        assertEquals("CANCELLED", vm.uiState.value.chatEntries.last().statusBadge)
    }

    @Test
    fun `voice listening, study mode, and tts backend toggles update state`() {
        val vm = JarvisMainViewModel()
        vm.toggleVoiceListening()
        assertEquals(AssistantMode.LISTENING, vm.uiState.value.assistantMode)
        vm.toggleVoiceListening()
        assertEquals(AssistantMode.IDLE, vm.uiState.value.assistantMode)

        vm.toggleStudyMode(true)
        assertTrue(vm.uiState.value.studyModeActive)

        vm.selectTtsBackend(TtsBackend.PIPER_OFFLINE)
        assertEquals(TtsBackend.PIPER_OFFLINE, vm.uiState.value.selectedTtsBackend)

        vm.updateTransportStatus(ConnectionTransport.USB_ADB, paired = true)
        assertTrue(vm.uiState.value.pcPaired)
        assertFalse(vm.uiState.value.statusHeadline.isBlank())
    }

    @Test
    fun `clarification and multi-step queries produce accurate status badges`() {
        val vm = JarvisMainViewModel()
        vm.submitQuery("Jarvis, call someone")
        assertEquals("CLARIFY", vm.uiState.value.chatEntries.last().statusBadge)

        vm.updateTransportStatus(ConnectionTransport.LAN_WIFI, paired = true)
        vm.submitQuery("Jarvis, open YouTube and search for Hukum by Anirudh")
        assertEquals("PLANNED", vm.uiState.value.chatEntries.last().statusBadge)
    }

    @Test
    fun `voice bridge enforces mic permission and speaks final transcripts`() {
        var micGranted = false
        var permissionRequested = false
        var dictationStarted = false
        var spokenText: String? = null

        val vm = JarvisMainViewModel()
        vm.attachVoiceBridge(
            object : VoiceBridge {
                override fun hasMicrophonePermission(): Boolean = micGranted
                override fun requestMicrophonePermission() { permissionRequested = true }
                override fun startDictation() { dictationStarted = true }
                override fun stopDictation() { dictationStarted = false }
                override fun startWakeWordService() {}
                override fun stopWakeWordService() {}
                override fun speak(text: String, backend: TtsBackend) { spokenText = text }
            }
        )

        vm.toggleVoiceListening()
        assertTrue(permissionRequested)
        assertFalse(dictationStarted)

        micGranted = true
        vm.updatePermissionStatus("Microphone", true)
        assertTrue(dictationStarted)

        vm.onSpeechTranscript("Jarvis, turn on my phone flashlight", isFinal = true)
        assertNotNull(spokenText)
        assertEquals("PLANNED", vm.uiState.value.chatEntries.last().statusBadge)

        vm.onVoiceError("Microphone audio capture failed.")
        assertEquals(AssistantMode.ERROR, vm.uiState.value.assistantMode)
    }
}
