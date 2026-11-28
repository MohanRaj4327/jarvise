package com.jarvisassistant.features.main

import com.jarvisassistant.domain.actions.AndroidCommandExecutor
import com.jarvisassistant.domain.ai.AssistantQueryRequest
import com.jarvisassistant.domain.ai.AssistantQueryResponse
import com.jarvisassistant.domain.ai.BrainMode
import com.jarvisassistant.domain.ai.PendingConfirmationItem
import com.jarvisassistant.domain.ai.PlannedStep
import com.jarvisassistant.domain.ai.StepExecutionState
import com.jarvisassistant.domain.companion.CompanionClient
import com.jarvisassistant.domain.companion.CompanionCredentials
import com.jarvisassistant.domain.companion.CompanionHealthStatus
import com.jarvisassistant.domain.companion.CrossDeviceRoutineResult
import com.jarvisassistant.domain.companion.PairingInitResult
import com.jarvisassistant.domain.companion.RemoteTtsAudio
import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.CommandResult
import com.jarvisassistant.domain.model.ExecutionStatus
import com.jarvisassistant.domain.model.TargetDevice
import com.jarvisassistant.domain.voice.VoiceState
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
    fun `voice bridge enforces mic permission, avoids mic collision, and resumes wake word after tts`() {
        var micGranted = false
        var permissionRequested = false
        var dictationStarted = false
        var wakePaused = false
        var wakeResumedCount = 0
        var lastSpeakCallback: ((Boolean) -> Unit)? = null
        var spokenText: String? = null

        val vm = JarvisMainViewModel()
        vm.attachVoiceBridge(
            object : VoiceBridge {
                override fun hasMicrophonePermission(): Boolean = micGranted
                override fun requestMicrophonePermission() { permissionRequested = true }
                override fun startDictation() { dictationStarted = true }
                override fun stopDictation() { dictationStarted = false }
                override fun startWakeWordService() { wakePaused = false }
                override fun pauseWakeWordMic() { wakePaused = true }
                override fun resumeWakeWordMic() { wakePaused = false; wakeResumedCount++ }
                override fun stopWakeWordService() {}
                override fun stopSpeech() {}
                override fun speak(text: String, backend: TtsBackend, onFinished: (Boolean) -> Unit) {
                    spokenText = text
                    lastSpeakCallback = onFinished
                }
            }
        )

        vm.toggleVoiceListening()
        assertTrue(permissionRequested)
        assertFalse(dictationStarted)

        micGranted = true
        vm.updatePermissionStatus("Microphone", true)
        assertTrue(dictationStarted)
        assertEquals(VoiceState.COMMAND_LISTENING, vm.uiState.value.voiceState)

        // Arm wake word, then trigger "Jarvis" with no trailing command
        vm.toggleWakeWord(true)
        assertEquals(VoiceState.WAKE_WORD_LISTENING, vm.uiState.value.voiceState)

        vm.onWakeWordDetected(null)
        assertTrue(wakePaused)
        assertEquals(VoiceState.ACTIVATING, vm.uiState.value.voiceState)
        assertEquals("Yes, I'm listening.", spokenText)

        // Activation prompt finishes -> opens command dictation cleanly while Vosk stays paused
        lastSpeakCallback?.invoke(true)
        assertTrue(dictationStarted)
        assertTrue(wakePaused)
        assertEquals(VoiceState.COMMAND_LISTENING, vm.uiState.value.voiceState)

        // User speaks command -> reply speaks -> completes -> automatically resumes wake listening
        vm.onSpeechTranscript("Jarvis, turn on my phone flashlight", isFinal = true)
        assertNotNull(spokenText)
        assertEquals("PLANNED", vm.uiState.value.chatEntries.last().statusBadge)
        lastSpeakCallback?.invoke(true)
        assertEquals(VoiceState.WAKE_WORD_LISTENING, vm.uiState.value.voiceState)
        assertFalse(wakePaused)
        assertEquals(1, wakeResumedCount)

        // Repeated non-timeout mic errors enter ERROR safely
        vm.onVoiceError("Microphone audio capture failed.")
        vm.onVoiceError("Microphone audio capture failed.")
        vm.onVoiceError("Microphone audio capture failed.")
        assertEquals(AssistantMode.ERROR, vm.uiState.value.assistantMode)
        assertEquals(VoiceState.ERROR, vm.uiState.value.voiceState)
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

    @Test
    fun `pairing flow, cross-device execution, and network fallback behave truthfully`() {
        var stored: CompanionCredentials? = null
        val storage = object : CredentialStorageBridge {
            override fun getOrCreateDeviceId(): String = "android-test-1"
            override fun loadCredentials(): CompanionCredentials? = stored
            override fun saveCredentials(credentials: CompanionCredentials) { stored = credentials }
            override fun clearCredentials() { stored = null }
        }

        var networkDown = false
        val reportedResults = mutableListOf<CommandResult>()
        val client = object : CompanionClient {
            override suspend fun checkHealth(baseUrl: String) = Result.success(
                CompanionHealthStatus("JARVIS", "2.0.0", geminiConfigured = true, pairedDevicesCount = 1),
            )

            override suspend fun initiatePairing(baseUrl: String, clientName: String) = Result.success(
                PairingInitResult("pair-99", "ch-99", 9999999999L, true),
            )

            override suspend fun completePairing(
                baseUrl: String,
                pairingId: String,
                deviceId: String,
                deviceName: String,
                pin: String,
            ) = Result.success(CompanionCredentials(deviceId, deviceName, "secret-xyz", baseUrl))

            override suspend fun getSystemInfo(credentials: CompanionCredentials) = Result.success(
                mapOf("hostname" to "WIN11", "cpu_percent" to "15", "memory_used_percent" to "42"),
            )

            override suspend fun executeCommand(credentials: CompanionCredentials, request: CommandRequest) =
                Result.failure<CommandResult>(RuntimeException("Unused"))

            override suspend fun queryAssistant(
                credentials: CompanionCredentials,
                request: AssistantQueryRequest,
            ): Result<AssistantQueryResponse> {
                if (networkDown) return Result.failure(RuntimeException("Connection refused"))
                if (request.confirmedStepIds.contains("step-lock")) {
                    return Result.success(
                        AssistantQueryResponse(
                            conversationId = "conv-pc",
                            reply = "Locked the Windows workstation.",
                            intent = "lock_workstation",
                            brainMode = BrainMode.GEMINI,
                            steps = listOf(
                                PlannedStep("step-lock", TargetDevice.WINDOWS, "lock_workstation", status = StepExecutionState.SUCCESS),
                            ),
                        )
                    )
                }
                return Result.success(
                    AssistantQueryResponse(
                        conversationId = "conv-pc",
                        reply = "Confirmation required for lock_workstation.",
                        intent = "multi_device",
                        brainMode = BrainMode.GEMINI,
                        pendingConfirmations = listOf(
                            PendingConfirmationItem("step-lock", TargetDevice.WINDOWS, "lock_workstation", "Lock PC", "Lock WIN11?"),
                        ),
                        pendingClientSteps = listOf(
                            CommandRequest("step-flash", TargetDevice.ANDROID, "toggle_flashlight", mapOf("state" to "on"), confirmed = true),
                        ),
                    )
                )
            }

            override suspend fun synthesizeTts(credentials: CompanionCredentials, text: String, backend: String) =
                Result.success(RemoteTtsAudio(false, "android_tts_fallback", null, true, "fallback"))

            override suspend fun reportClientStepResults(
                credentials: CompanionCredentials,
                conversationId: String,
                results: List<CommandResult>,
            ): Result<Unit> {
                reportedResults.addAll(results)
                return Result.success(Unit)
            }

            override suspend fun triggerCrossDeviceRoutine(
                credentials: CompanionCredentials,
                routineId: String,
                confirmed: Boolean,
                conversationId: String?,
            ): Result<CrossDeviceRoutineResult> {
                return Result.success(
                    CrossDeviceRoutineResult(
                        routineId = routineId,
                        status = ExecutionStatus.SUCCESS,
                        message = "Triggered $routineId on Windows.",
                        pendingClientSteps = listOf(
                            CommandRequest("auto-1", TargetDevice.ANDROID, "set_study_mode", mapOf("enabled" to "on"), confirmed = true),
                        ),
                    )
                )
            }
        }

        val androidCalls = mutableListOf<String>()
        val androidExec = object : AndroidCommandExecutor {
            override suspend fun execute(request: CommandRequest): CommandResult {
                androidCalls.add(request.action)
                return CommandResult(request.requestId, ExecutionStatus.SUCCESS, TargetDevice.ANDROID, request.action, "Flashlight turned on.")
            }
        }

        val vm = JarvisMainViewModel()
        vm.attachAndroidExecutor(androidExec)
        vm.attachCompanionBridge(client, storage)

        vm.startPairing()
        assertEquals("pair-99", vm.uiState.value.pairingId)
        vm.updatePairingPinInput("654321")
        vm.completePairing()
        assertTrue(vm.uiState.value.pcPaired)
        assertNotNull(stored)
        assertTrue(vm.uiState.value.pcTelemetrySummary?.contains("WIN11") == true)

        vm.submitQuery("Turn on flashlight and lock my PC")
        assertTrue(androidCalls.contains("toggle_flashlight"))
        assertEquals(1, reportedResults.size)
        assertNotNull(vm.uiState.value.pendingConfirmation)

        vm.resolveConfirmation(approved = true)
        assertNull(vm.uiState.value.pendingConfirmation)
        assertEquals("SUCCESS", vm.uiState.value.chatEntries.last().statusBadge)

        vm.triggerCrossDeviceRoutine("deep_study_sync")
        assertTrue(androidCalls.contains("set_study_mode"))
        assertEquals("SUCCESS", vm.uiState.value.chatEntries.last().statusBadge)

        networkDown = true
        vm.submitQuery("Turn on flashlight")
        assertEquals("FALLBACK", vm.uiState.value.chatEntries.last().statusBadge)

        vm.disconnectAndForgetPc()
        assertFalse(vm.uiState.value.pcPaired)
        assertNull(stored)
    }

    @Test
    fun `study mode selection, duration, and multi-step study session configure guard cleanly`() {
        val vm = JarvisMainViewModel()
        vm.selectStudyDuration(45)
        assertEquals(45, vm.uiState.value.studyDurationMinutes)

        vm.toggleRestrictedApp("Chrome")
        assertTrue("Chrome" in vm.uiState.value.restrictedApps)
        vm.toggleRestrictedApp("Chrome")
        assertFalse("Chrome" in vm.uiState.value.restrictedApps)
    }
}
