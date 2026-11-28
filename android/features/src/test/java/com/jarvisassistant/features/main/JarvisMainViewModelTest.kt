package com.jarvisassistant.features.main

import com.jarvisassistant.domain.actions.AndroidCommandExecutor
import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.CommandResult
import com.jarvisassistant.domain.model.ExecutionStatus
import com.jarvisassistant.domain.model.TargetDevice
import com.jarvisassistant.features.dashboard.AssistantMode
import com.jarvisassistant.features.dashboard.ConnectionTransport
import com.jarvisassistant.features.dashboard.TtsBackend
import com.jarvisassistant.features.navigation.JarvisDestination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class JarvisMainViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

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

    @Test
    fun `android executor executes battery telemetry, flashlight, and confirmed phone call`() {
        val executed = mutableListOf<CommandRequest>()
        val executor = object : AndroidCommandExecutor {
            override suspend fun execute(request: CommandRequest): CommandResult {
                executed.add(request)
                return when (request.action) {
                    "get_battery_info" -> CommandResult(
                        requestId = request.requestId,
                        status = ExecutionStatus.SUCCESS,
                        targetDevice = TargetDevice.ANDROID,
                        action = request.action,
                        message = "Phone battery is 84% (charging).",
                        data = mapOf("battery_percent" to "84"),
                    )
                    "call_contact" -> CommandResult(
                        requestId = request.requestId,
                        status = ExecutionStatus.SUCCESS,
                        targetDevice = TargetDevice.ANDROID,
                        action = request.action,
                        message = "Initiated phone call to father.",
                    )
                    else -> CommandResult(
                        requestId = request.requestId,
                        status = ExecutionStatus.SUCCESS,
                        targetDevice = TargetDevice.ANDROID,
                        action = request.action,
                        message = "Executed ${request.action}.",
                    )
                }
            }
        }

        val vm = JarvisMainViewModel()
        vm.attachAndroidExecutor(executor)
        assertEquals(84, vm.uiState.value.batteryPercent)

        vm.submitQuery("Jarvis, turn on my phone flashlight")
        assertEquals("SUCCESS", vm.uiState.value.chatEntries.last().statusBadge)

        vm.submitQuery("Jarvis, call father")
        assertNotNull(vm.uiState.value.pendingConfirmation)
        vm.resolveConfirmation(approved = true)
        assertNull(vm.uiState.value.pendingConfirmation)
        assertEquals("SUCCESS", vm.uiState.value.chatEntries.last().statusBadge)
        assertTrue(executed.any { it.action == "call_contact" && it.confirmed && it.parameters["contact"] == "father" })
    }
}
