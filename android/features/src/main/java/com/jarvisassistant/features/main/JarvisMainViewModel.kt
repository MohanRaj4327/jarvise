package com.jarvisassistant.features.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jarvisassistant.domain.actions.AndroidCommandExecutor
import com.jarvisassistant.domain.ai.AssistantQueryRequest
import com.jarvisassistant.domain.ai.LocalIntentPlanner
import com.jarvisassistant.domain.ai.PlannedStep
import com.jarvisassistant.domain.ai.StepExecutionState
import com.jarvisassistant.domain.companion.CompanionClient
import com.jarvisassistant.domain.companion.CompanionCredentials
import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.ExecutionStatus
import com.jarvisassistant.domain.model.TargetDevice
import com.jarvisassistant.domain.voice.VoiceEffect
import com.jarvisassistant.domain.voice.VoiceSessionStateMachine
import com.jarvisassistant.domain.voice.VoiceState
import com.jarvisassistant.features.dashboard.AssistantMode
import com.jarvisassistant.features.dashboard.ChatEntry
import com.jarvisassistant.features.dashboard.ConnectionTransport
import com.jarvisassistant.features.dashboard.JarvisUiState
import com.jarvisassistant.features.dashboard.PendingConfirmation
import com.jarvisassistant.features.dashboard.TtsBackend
import com.jarvisassistant.features.navigation.JarvisDestination
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

interface VoiceBridge {
    fun hasMicrophonePermission(): Boolean
    fun requestMicrophonePermission()
    fun startDictation()
    fun stopDictation()
    fun startWakeWordService()
    fun pauseWakeWordMic()
    fun resumeWakeWordMic()
    fun stopWakeWordService()
    fun stopSpeech()
    fun speak(text: String, backend: TtsBackend, onFinished: (Boolean) -> Unit = {})
    fun playRemoteAudio(wavBytes: ByteArray, onFinished: (Boolean) -> Unit = {}): Boolean = false
}

interface CredentialStorageBridge {
    fun getOrCreateDeviceId(): String
    fun loadCredentials(): CompanionCredentials?
    fun saveCredentials(credentials: CompanionCredentials)
    fun clearCredentials()
}

interface WebSocketBridge {
    fun connect(credentials: CompanionCredentials)
    fun disconnect()
}

interface StudyModeBridge {
    fun isStudyModeActive(): Boolean
    fun getRemainingMinutes(): Int?
    fun getBlockedAttempts(): Int
    fun getRestrictedApps(): List<String>
    fun setRestrictedApps(apps: List<String>)
    fun setDurationMinutes(minutes: Int)
    fun isAccessibilityGuardEnabled(): Boolean
    fun isUsageAccessGranted(): Boolean
    fun openAccessibilitySettings()
    fun openUsageAccessSettings()
}

interface ConversationStorageBridge {
    fun loadConversationId(): String?
    fun saveConversationId(id: String)
    fun loadHistory(): List<ChatEntry>
    fun saveHistory(entries: List<ChatEntry>)
}

class JarvisMainViewModel(
    private val localPlanner: LocalIntentPlanner = LocalIntentPlanner(),
) : ViewModel() {

    private val voiceStateMachine = VoiceSessionStateMachine()
    private var voiceBridge: VoiceBridge? = null
    private var androidExecutor: AndroidCommandExecutor? = null
    private var companionClient: CompanionClient? = null
    private var credentialStorage: CredentialStorageBridge? = null
    private var conversationStorage: ConversationStorageBridge? = null
    private var webSocketBridge: WebSocketBridge? = null
    private var studyModeBridge: StudyModeBridge? = null
    private var activeCredentials: CompanionCredentials? = null

    private var pendingStepForConfirmation: PlannedStep? = null
    private var lastSubmittedTextForConfirmation: String = ""
    private var pendingVoiceAfterPermission = false
    private var pendingWakeAfterPermission = false

    private var conversationId: String = "conv-${UUID.randomUUID().toString().take(12)}"
    private val _uiState = MutableStateFlow(JarvisUiState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    fun attachVoiceBridge(bridge: VoiceBridge) {
        voiceBridge = bridge
        updatePermissionStatus("Microphone", bridge.hasMicrophonePermission())
    }

    fun detachVoiceBridge() {
        voiceBridge = null
    }

    fun attachAndroidExecutor(executor: AndroidCommandExecutor) {
        androidExecutor = executor
        refreshBatteryTelemetry()
    }

    fun detachAndroidExecutor() {
        androidExecutor = null
    }

    fun attachConversationStorage(storage: ConversationStorageBridge) {
        conversationStorage = storage
        storage.loadConversationId()?.takeIf { it.isNotBlank() }?.let { savedId ->
            conversationId = savedId
        }
        val savedEntries = storage.loadHistory()
        if (savedEntries.isNotEmpty()) {
            _uiState.update { it.copy(chatEntries = savedEntries) }
        }
    }

    private fun updateChatAndPersist(transform: (JarvisUiState) -> JarvisUiState) {
        _uiState.update(transform)
        conversationStorage?.let { store ->
            store.saveConversationId(conversationId)
            store.saveHistory(_uiState.value.chatEntries)
        }
    }

    fun attachCompanionBridge(
        client: CompanionClient,
        storage: CredentialStorageBridge,
        wsBridge: WebSocketBridge? = null,
    ) {
        companionClient = client
        credentialStorage = storage
        webSocketBridge = wsBridge
        val saved = storage.loadCredentials()
        if (saved != null) {
            activeCredentials = saved
            client.setPinnedCertificateSha256(saved.pinnedCertSha256)
            _uiState.update {
                it.copy(
                    pcPaired = true,
                    pcEndpointUrl = saved.baseUrl,
                    pinnedCertSha256 = saved.pinnedCertSha256.orEmpty(),
                    connectionTransport = if (saved.baseUrl.contains("127.0.0.1") || saved.baseUrl.contains("localhost")) {
                        ConnectionTransport.USB_ADB
                    } else {
                        ConnectionTransport.LAN_WIFI
                    },
                    pairingStatusMessage = "Loaded encrypted pairing credentials for ${saved.deviceId}.",
                )
            }
            wsBridge?.connect(saved)
            checkPcConnection()
        }
    }

    fun onWebSocketStateChanged(connected: Boolean, detail: String) {
        _uiState.update { it.copy(wsConnected = connected, statusHeadline = detail) }
    }

    fun refreshBatteryTelemetry() {
        val executor = androidExecutor ?: return
        viewModelScope.launch {
            val res = executor.execute(
                CommandRequest(
                    requestId = "bat-${UUID.randomUUID().toString().take(8)}",
                    targetDevice = TargetDevice.ANDROID,
                    action = "get_battery_info",
                )
            )
            val pct = res.data["battery_percent"]?.toIntOrNull()
            if (pct != null && pct in 0..100) {
                _uiState.update { it.copy(batteryPercent = pct) }
            }
        }
    }

    fun updatePermissionStatus(name: String, granted: Boolean) {
        _uiState.update { state ->
            state.copy(
                permissions = state.permissions.map { perm ->
                    if (perm.name == name) perm.copy(granted = granted) else perm
                },
            )
        }
        if (name == "Microphone" && granted) {
            if (pendingVoiceAfterPermission) {
                pendingVoiceAfterPermission = false
                toggleVoiceListening()
            }
            if (pendingWakeAfterPermission) {
                pendingWakeAfterPermission = false
                toggleWakeWord(true)
            }
        }
    }

    fun navigateTo(destination: JarvisDestination) {
        _uiState.update { it.copy(currentDestination = destination.route) }
    }

    fun updateDraftInput(value: String) {
        _uiState.update { it.copy(draftInput = value) }
    }

    fun updatePairingPinInput(pin: String) {
        _uiState.update { it.copy(pairingPinInput = pin.filter { ch -> ch.isDigit() }.take(6)) }
    }

    fun updatePinnedCertSha256(sha256: String) {
        val cleaned = sha256.trim().replace(":", "").lowercase().take(64)
        _uiState.update { it.copy(pinnedCertSha256 = cleaned) }
        companionClient?.setPinnedCertificateSha256(cleaned.ifBlank { null })
    }

    fun runConnectionDiagnostics() {
        val client = companionClient ?: return
        val baseUrl = _uiState.value.pcEndpointUrl.trim()
        val pin = _uiState.value.pinnedCertSha256.ifBlank { null }
        _uiState.update { it.copy(diagnosticsReport = "Running diagnostics against $baseUrl...") }
        viewModelScope.launch {
            val report = client.diagnoseConnection(baseUrl, activeCredentials, pin)
            _uiState.update {
                it.copy(
                    diagnosticsReport = report.summary,
                    pairingStatusMessage = report.failureReason ?: report.summary,
                )
            }
        }
    }

    fun startPairing() {
        val client = companionClient ?: return
        val baseUrl = _uiState.value.pcEndpointUrl.trim()
        val pin = _uiState.value.pinnedCertSha256.ifBlank { null }
        client.setPinnedCertificateSha256(pin)
        _uiState.update { it.copy(pairingStatusMessage = "Contacting Windows companion at $baseUrl...") }
        viewModelScope.launch {
            client.initiatePairing(baseUrl, "Lava / Android JARVIS")
                .onSuccess { init ->
                    _uiState.update {
                        it.copy(
                            pairingId = init.pairingId,
                            pairingPinInput = "",
                            pairingStatusMessage = "Pairing started. Enter the 6-digit PIN displayed in the Windows console.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(pairingStatusMessage = "Pairing failed: ${err.message ?: "Companion unreachable"}")
                    }
                }
        }
    }

    fun completePairing() {
        val client = companionClient ?: return
        val storage = credentialStorage ?: return
        val pairingId = _uiState.value.pairingId ?: return
        val pin = _uiState.value.pairingPinInput.trim()
        if (pin.length != 6) {
            _uiState.update { it.copy(pairingStatusMessage = "Enter all 6 digits of the pairing PIN.") }
            return
        }
        val baseUrl = _uiState.value.pcEndpointUrl.trim()
        val deviceId = storage.getOrCreateDeviceId()

        viewModelScope.launch {
            client.completePairing(baseUrl, pairingId, deviceId, "JARVIS Android", pin)
                .onSuccess { creds ->
                    val savedCreds = creds.copy(
                        pinnedCertSha256 = _uiState.value.pinnedCertSha256.ifBlank { creds.pinnedCertSha256 }
                    )
                    storage.saveCredentials(savedCreds)
                    activeCredentials = savedCreds
                    _uiState.update {
                        it.copy(
                            pcPaired = true,
                            pairingId = null,
                            pairingPinInput = "",
                            connectionTransport = if (baseUrl.contains("127.0.0.1") || baseUrl.contains("localhost")) {
                                ConnectionTransport.USB_ADB
                            } else {
                                ConnectionTransport.LAN_WIFI
                            },
                            statusHeadline = "Secure PC Link Active",
                            pairingStatusMessage = "Paired securely with HMAC-SHA256.",
                        )
                    }
                    webSocketBridge?.connect(savedCreds)
                    checkPcConnection()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(pairingStatusMessage = "PIN verification failed: ${err.message ?: "error"}")
                    }
                }
        }
    }

    fun checkPcConnection() {
        val client = companionClient ?: return
        val creds = activeCredentials
        val baseUrl = creds?.baseUrl ?: _uiState.value.pcEndpointUrl.trim()
        viewModelScope.launch {
            val health = client.checkHealth(baseUrl)
            if (health.isFailure) {
                _uiState.update {
                    it.copy(
                        pairingStatusMessage = "Companion offline: ${health.exceptionOrNull()?.message}",
                        statusHeadline = "PC Companion Unreachable",
                    )
                }
                return@launch
            }
            if (creds != null) {
                client.getSystemInfo(creds)
                    .onSuccess { info ->
                        val summary = "Host ${info["hostname"] ?: "PC"} • CPU ${info["cpu_percent"] ?: "?"}% • RAM ${info["memory_used_percent"] ?: "?"}%"
                        _uiState.update {
                            it.copy(
                                pcTelemetrySummary = summary,
                                pairingStatusMessage = "Authenticated HMAC link verified.",
                                statusHeadline = "Systems Nominal",
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(pairingStatusMessage = "Auth check failed: ${err.message}")
                        }
                    }
            }
        }
    }

    fun disconnectAndForgetPc() {
        webSocketBridge?.disconnect()
        credentialStorage?.clearCredentials()
        activeCredentials = null
        _uiState.update {
            it.copy(
                pcPaired = false,
                wsConnected = false,
                pairingId = null,
                pairingPinInput = "",
                pcTelemetrySummary = null,
                diagnosticsReport = null,
                connectionTransport = ConnectionTransport.DISCONNECTED,
                statusHeadline = "PC Companion Unpaired",
                pairingStatusMessage = "Credentials cleared from Android Keystore.",
            )
        }
    }

    private fun applyVoiceState(newState: VoiceState, effects: List<VoiceEffect>, headlineOverride: String? = null) {
        val mode = when (newState) {
            VoiceState.IDLE, VoiceState.WAKE_WORD_LISTENING -> AssistantMode.IDLE
            VoiceState.ACTIVATING, VoiceState.SPEAKING -> AssistantMode.SPEAKING
            VoiceState.COMMAND_LISTENING -> AssistantMode.LISTENING
            VoiceState.PROCESSING, VoiceState.EXECUTING, VoiceState.RESUMING_LISTENING -> AssistantMode.THINKING
            VoiceState.ERROR -> AssistantMode.ERROR
        }
        val defaultHeadline = when (newState) {
            VoiceState.IDLE -> "Systems Nominal"
            VoiceState.WAKE_WORD_LISTENING -> "Wake-word '${_uiState.value.wakeWordPhrase}' listening"
            VoiceState.ACTIVATING -> "Activating voice session..."
            VoiceState.COMMAND_LISTENING -> "Listening for command..."
            VoiceState.PROCESSING -> "Thinking..."
            VoiceState.EXECUTING -> "Executing actions..."
            VoiceState.SPEAKING -> "Speaking response..."
            VoiceState.RESUMING_LISTENING -> "Resuming wake listening..."
            VoiceState.ERROR -> "Voice subsystem error"
        }
        _uiState.update {
            it.copy(
                voiceState = newState,
                assistantMode = mode,
                statusHeadline = headlineOverride ?: defaultHeadline,
            )
        }
        val bridge = voiceBridge ?: return
        for (effect in effects) {
            when (effect) {
                VoiceEffect.START_WAKE_WORD_SERVICE -> bridge.startWakeWordService()
                VoiceEffect.RESUME_WAKE_WORD_MIC -> bridge.resumeWakeWordMic()
                VoiceEffect.PAUSE_WAKE_WORD_MIC -> bridge.pauseWakeWordMic()
                VoiceEffect.STOP_WAKE_WORD_SERVICE -> bridge.stopWakeWordService()
                VoiceEffect.START_COMMAND_DICTATION -> bridge.startDictation()
                VoiceEffect.STOP_COMMAND_DICTATION -> bridge.stopDictation()
                VoiceEffect.STOP_SPEECH -> bridge.stopSpeech()
                VoiceEffect.SPEAK_ACTIVATION_PROMPT -> {
                    bridge.speak("Yes, I'm listening.", _uiState.value.selectedTtsBackend) { _ ->
                        val (nextState, nextEffects) = voiceStateMachine.onActivationPromptFinished()
                        applyVoiceState(nextState, nextEffects)
                    }
                }
                VoiceEffect.NONE -> Unit
            }
        }
    }

    fun toggleVoiceListening() {
        val bridge = voiceBridge
        if (bridge != null &&
            voiceStateMachine.state != VoiceState.COMMAND_LISTENING &&
            !bridge.hasMicrophonePermission()
        ) {
            pendingVoiceAfterPermission = true
            bridge.requestMicrophonePermission()
            _uiState.update { it.copy(statusHeadline = "Microphone permission required for voice input") }
            return
        }
        val (nextState, effects) = voiceStateMachine.onManualMicTapped()
        applyVoiceState(nextState, effects)
    }

    fun toggleWakeWord(enabled: Boolean) {
        val bridge = voiceBridge
        if (enabled && bridge != null && !bridge.hasMicrophonePermission()) {
            pendingWakeAfterPermission = true
            bridge.requestMicrophonePermission()
            _uiState.update { it.copy(statusHeadline = "Microphone permission required for wake word") }
            return
        }

        _uiState.update { it.copy(wakeWordEnabled = enabled) }
        val (nextState, effects) = if (enabled) {
            voiceStateMachine.armWakeWord()
        } else {
            voiceStateMachine.disarmWakeWord()
        }
        applyVoiceState(
            nextState,
            effects,
            headlineOverride = if (enabled) "Arming wake-word '${_uiState.value.wakeWordPhrase}'..." else "Wake-word disarmed",
        )
    }

    fun cancelVoiceSession() {
        val (nextState, effects) = voiceStateMachine.cancelAll()
        applyVoiceState(nextState, effects)
    }

    fun onWakeWordServiceStatus(available: Boolean, message: String) {
        voiceStateMachine.setVoskAvailability(available)
        if (!available && _uiState.value.wakeWordEnabled) {
            val (nextState, effects) = voiceStateMachine.disarmWakeWord()
            _uiState.update { it.copy(wakeWordEnabled = false) }
            applyVoiceState(nextState, effects, headlineOverride = message)
        } else if (available) {
            _uiState.update { it.copy(statusHeadline = message) }
        }
    }

    fun onSpeechTranscript(transcript: String, isFinal: Boolean) {
        if (!isFinal) {
            _uiState.update { it.copy(draftInput = transcript, statusHeadline = "Hearing: \"$transcript\"") }
            return
        }
        val (procState, procEffects) = voiceStateMachine.onTranscriptReceived()
        applyVoiceState(procState, procEffects, headlineOverride = "Processing command...")
        submitQuery(transcript, speakReply = true)
    }

    fun onWakeWordDetected(trailingCommand: String?) {
        val cleanTrailing = trailingCommand?.trim()?.takeIf { it.isNotEmpty() }
        val (nextState, effects) = voiceStateMachine.onWakeWordDetected(hasTrailingCommand = cleanTrailing != null)
        applyVoiceState(nextState, effects)
        if (cleanTrailing != null) {
            submitQuery(cleanTrailing, speakReply = true)
        }
    }

    fun onVoiceError(message: String, isTimeout: Boolean = false) {
        val (nextState, effects) = voiceStateMachine.onDictationTimeoutOrError(isTimeout = isTimeout)
        applyVoiceState(nextState, effects, headlineOverride = message)
    }

    fun onSpeakingChanged(speaking: Boolean) {
        _uiState.update { state ->
            state.copy(
                assistantMode = if (speaking) AssistantMode.SPEAKING else state.assistantMode,
                statusHeadline = if (speaking) "Speaking response..." else state.statusHeadline,
            )
        }
    }

    fun attachStudyModeBridge(bridge: StudyModeBridge) {
        studyModeBridge = bridge
        syncStudyModeState()
    }

    fun syncStudyModeState() {
        val bridge = studyModeBridge ?: return
        _uiState.update {
            it.copy(
                studyModeActive = bridge.isStudyModeActive(),
                studyRemainingMinutes = bridge.getRemainingMinutes(),
                studyBlockedAttempts = bridge.getBlockedAttempts(),
                restrictedApps = bridge.getRestrictedApps(),
                studyAccessibilityEnabled = bridge.isAccessibilityGuardEnabled(),
                studyUsageAccessEnabled = bridge.isUsageAccessGranted(),
            )
        }
    }

    fun toggleRestrictedApp(appName: String) {
        val current = _uiState.value.restrictedApps.toMutableList()
        if (appName in current) {
            current.remove(appName)
        } else {
            current.add(appName)
        }
        studyModeBridge?.setRestrictedApps(current)
        _uiState.update { it.copy(restrictedApps = current) }
    }

    fun selectStudyDuration(minutes: Int) {
        val clamped = minutes.coerceIn(5, 240)
        studyModeBridge?.setDurationMinutes(clamped)
        _uiState.update { it.copy(studyDurationMinutes = clamped) }
    }

    fun openAccessibilityGuardSettings() {
        studyModeBridge?.openAccessibilitySettings()
    }

    fun openUsageAccessGuardSettings() {
        studyModeBridge?.openUsageAccessSettings()
    }

    fun toggleStudyMode(enabled: Boolean) {
        val duration = _uiState.value.studyDurationMinutes
        _uiState.update {
            it.copy(
                studyModeActive = enabled,
                studyRemainingMinutes = if (enabled) duration else null,
                statusHeadline = if (enabled) "Study Mode active ($duration min)" else "Study Mode deactivated",
            )
        }
        val executor = androidExecutor ?: return
        viewModelScope.launch {
            val res = executor.execute(
                CommandRequest(
                    requestId = "study-${UUID.randomUUID().toString().take(8)}",
                    targetDevice = TargetDevice.ANDROID,
                    action = "set_study_mode",
                    parameters = mapOf(
                        "enabled" to if (enabled) "on" else "off",
                        "duration_minutes" to duration.toString(),
                        "restricted_apps" to _uiState.value.restrictedApps.joinToString(","),
                    ),
                )
            )
            _uiState.update { it.copy(statusHeadline = res.message) }
            syncStudyModeState()
        }
    }

    fun toggleRoutine(routineId: String) {
        var toggledRoutineName: String? = null
        var toggledEnabled = false
        _uiState.update { state ->
            state.copy(
                routines = state.routines.map { routine ->
                    if (routine.id == routineId) {
                        toggledEnabled = !routine.enabled
                        toggledRoutineName = routine.name
                        routine.copy(enabled = toggledEnabled)
                    } else {
                        routine
                    }
                },
            )
        }
        val executor = androidExecutor ?: return
        val name = toggledRoutineName ?: return
        if (toggledEnabled) {
            viewModelScope.launch {
                executor.execute(
                    CommandRequest(
                        requestId = "routine-${UUID.randomUUID().toString().take(8)}",
                        targetDevice = TargetDevice.ANDROID,
                        action = "schedule_routine",
                        parameters = mapOf("name" to name, "delay_minutes" to "15"),
                    )
                )
            }
        }
    }

    fun updatePcEndpointUrl(url: String) {
        _uiState.update { it.copy(pcEndpointUrl = url) }
    }

    fun selectTtsBackend(backend: TtsBackend) {
        _uiState.update { it.copy(selectedTtsBackend = backend) }
    }

    fun updateTransportStatus(transport: ConnectionTransport, paired: Boolean) {
        _uiState.update {
            it.copy(
                connectionTransport = transport,
                pcPaired = paired,
                statusHeadline = when (transport) {
                    ConnectionTransport.DISCONNECTED -> "PC Companion Offline"
                    ConnectionTransport.USB_ADB -> "USB ADB Bridge Active"
                    ConnectionTransport.LAN_WIFI -> "Encrypted Wi-Fi Link Active"
                },
            )
        }
    }

    fun submitQuery(rawText: String = _uiState.value.draftInput, speakReply: Boolean = false) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        lastSubmittedTextForConfirmation = text

        val userEntry = ChatEntry(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = text,
            timestampLabel = "Now",
        )

        val client = companionClient
        val creds = activeCredentials
        if (_uiState.value.pcPaired && client != null && creds != null) {
            _uiState.update { state ->
                state.copy(
                    draftInput = "",
                    assistantMode = AssistantMode.THINKING,
                    chatEntries = state.chatEntries + userEntry,
                )
            }
            viewModelScope.launch {
                executeViaCompanion(
                    client = client,
                    creds = creds,
                    request = AssistantQueryRequest(
                        text = text,
                        conversationId = conversationId,
                        sourceDevice = TargetDevice.ANDROID,
                    ),
                    speakReply = speakReply,
                    fallbackRawText = text,
                )
            }
            return
        }

        handleLocalPlan(userEntry = userEntry, rawText = text, speakReply = speakReply)
    }

    private suspend fun executeViaCompanion(
        client: CompanionClient,
        creds: CompanionCredentials,
        request: AssistantQueryRequest,
        speakReply: Boolean,
        fallbackRawText: String?,
    ) {
        val remote = client.queryAssistant(creds, request)
        if (remote.isFailure) {
            val errMsg = remote.exceptionOrNull()?.message ?: "Companion request failed"
            if (fallbackRawText != null) {
                val localPlan = localPlanner.plan(fallbackRawText, conversationId, TargetDevice.ANDROID)
                val androidExec = androidExecutor
                val androidSteps = localPlan.steps.filter { it.targetDevice == TargetDevice.ANDROID && !it.requiresConfirmation }
                val localSummary = if (androidExec != null && androidSteps.isNotEmpty()) {
                    val executedMessages = mutableListOf<String>()
                    for (step in androidSteps) {
                        executedMessages.add(
                            androidExec.execute(
                                CommandRequest(step.stepId, TargetDevice.ANDROID, step.action, step.parameters, true, conversationId)
                            ).message
                        )
                    }
                    executedMessages.joinToString(" ")
                } else {
                    localPlan.reply
                }
                val entry = ChatEntry(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    text = "Windows link unavailable ($errMsg). Local fallback: $localSummary",
                    timestampLabel = "Now",
                    statusBadge = "FALLBACK",
                )
                _uiState.update { it.copy(assistantMode = AssistantMode.IDLE, chatEntries = it.chatEntries + entry) }
            }
            return
        }

        val resp = remote.getOrThrow()
        conversationId = resp.conversationId

        val androidResults = mutableListOf<String>()
        val executedClientOutcomes = mutableListOf<com.jarvisassistant.domain.model.CommandResult>()
        val exec = androidExecutor
        if (exec != null && resp.pendingClientSteps.isNotEmpty()) {
            for (step in resp.pendingClientSteps) {
                val res = exec.execute(step)
                executedClientOutcomes.add(res)
                androidResults.add(res.message)
                res.data["battery_percent"]?.toIntOrNull()?.let { pct ->
                    _uiState.update { it.copy(batteryPercent = pct) }
                }
                if (res.action == "set_study_mode" && res.status == ExecutionStatus.SUCCESS) {
                    val enabled = res.data["enabled"] == "true"
                    _uiState.update { it.copy(studyModeActive = enabled) }
                }
            }
            if (executedClientOutcomes.isNotEmpty()) {
                client.reportClientStepResults(creds, resp.conversationId, executedClientOutcomes)
            }
        }

        val firstConf = resp.pendingConfirmations.firstOrNull()
        val pendingUi = firstConf?.let {
            PendingConfirmation(
                id = it.stepId,
                title = it.title,
                description = it.description,
                targetDevice = it.targetDevice.name.lowercase(),
                action = it.action,
            )
        }

        val combinedText = buildString {
            append(resp.reply)
            if (androidResults.isNotEmpty()) {
                append(" ")
                append(androidResults.joinToString(" "))
            }
        }.trim()

        val badge = when {
            resp.needsClarification -> "CLARIFY"
            pendingUi != null -> "CONFIRM"
            resp.steps.any { it.status == StepExecutionState.SUCCESS } || androidResults.isNotEmpty() -> "SUCCESS"
            resp.steps.any { it.status == StepExecutionState.FAILED || it.status == StepExecutionState.BLOCKED } -> "FAILED"
            else -> resp.brainMode.name
        }

        val entry = ChatEntry(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = combinedText,
            timestampLabel = "Now",
            statusBadge = badge,
        )
        updateChatAndPersist { state ->
            state.copy(
                assistantMode = AssistantMode.IDLE,
                chatEntries = state.chatEntries + entry,
                pendingConfirmation = pendingUi,
            )
        }
        if (speakReply) {
            speakWithSelectedBackend(combinedText, client, creds)
        } else {
            val (nextState, effects) = voiceStateMachine.onSpeakingFinished()
            applyVoiceState(nextState, effects)
        }
    }

    private fun handleLocalPlan(userEntry: ChatEntry?, rawText: String, speakReply: Boolean) {
        val plan = localPlanner.plan(
            rawText = rawText,
            conversationId = conversationId,
            sourceDevice = TargetDevice.ANDROID,
        )

        val firstConfirmation = plan.pendingConfirmations.firstOrNull()
        pendingStepForConfirmation = firstConfirmation?.let { conf ->
            plan.steps.firstOrNull { it.stepId == conf.stepId }
        }
        val sensitiveConfirmation = firstConfirmation?.let {
            PendingConfirmation(
                id = it.stepId,
                title = it.title,
                description = it.description,
                targetDevice = it.targetDevice.name.lowercase(),
                action = it.action,
            )
        }

        val executor = androidExecutor
        val immediateAndroidSteps = if (executor != null && !plan.needsClarification && sensitiveConfirmation == null) {
            plan.steps.filter { it.targetDevice == TargetDevice.ANDROID }
        } else {
            emptyList()
        }

        val needsPcPair = !_uiState.value.pcPaired &&
            plan.steps.any { it.targetDevice == TargetDevice.WINDOWS } &&
            sensitiveConfirmation == null

        if (immediateAndroidSteps.isNotEmpty() && executor != null) {
            _uiState.update { state ->
                state.copy(
                    draftInput = "",
                    assistantMode = AssistantMode.THINKING,
                    chatEntries = if (userEntry != null) state.chatEntries + userEntry else state.chatEntries,
                )
            }
            viewModelScope.launch {
                val results = immediateAndroidSteps.map { step ->
                    executor.execute(
                        CommandRequest(
                            requestId = step.stepId,
                            targetDevice = TargetDevice.ANDROID,
                            action = step.action,
                            parameters = step.parameters,
                            confirmed = !step.requiresConfirmation,
                            conversationId = conversationId,
                        )
                    )
                }
                val combined = results.joinToString(" ") { it.message }
                val finalMessage = if (needsPcPair) {
                    "$combined Windows companion is not paired yet for PC steps."
                } else {
                    combined
                }
                val badge = if (results.all { it.status == ExecutionStatus.SUCCESS }) "SUCCESS" else results.first().status.name
                val entry = ChatEntry(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    text = finalMessage,
                    timestampLabel = "Now",
                    statusBadge = badge,
                )
                val batteryVal = results.firstNotNullOfOrNull { it.data["battery_percent"]?.toIntOrNull() }
                val studyVal = results.firstOrNull { it.action == "set_study_mode" && it.status == ExecutionStatus.SUCCESS }
                    ?.data?.get("enabled")?.let { it == "true" }
                updateChatAndPersist { state ->
                    state.copy(
                        assistantMode = AssistantMode.IDLE,
                        batteryPercent = batteryVal ?: state.batteryPercent,
                        studyModeActive = studyVal ?: state.studyModeActive,
                        chatEntries = state.chatEntries + entry,
                    )
                }
                if (speakReply) {
                    speakLocalAndResume(finalMessage)
                } else {
                    val (nextState, effects) = voiceStateMachine.onSpeakingFinished()
                    applyVoiceState(nextState, effects)
                }
            }
            return
        }

        val replyText = when {
            plan.needsClarification -> plan.clarificationQuestion ?: plan.reply
            sensitiveConfirmation != null -> plan.reply
            needsPcPair ->
                "${plan.reply} Windows companion is not paired yet — connect via Devices > Phone-to-PC Link to execute PC steps."
            else -> plan.reply
        }

        val badge = when {
            plan.needsClarification -> "CLARIFY"
            sensitiveConfirmation != null -> "CONFIRM"
            needsPcPair -> "PAIR PC"
            plan.steps.isNotEmpty() -> "PLANNED"
            else -> "OFFLINE"
        }

        val assistantEntry = ChatEntry(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = replyText,
            timestampLabel = "Now",
            statusBadge = badge,
        )

        updateChatAndPersist { state ->
            state.copy(
                draftInput = "",
                assistantMode = AssistantMode.IDLE,
                chatEntries = if (userEntry != null) state.chatEntries + userEntry + assistantEntry else state.chatEntries + assistantEntry,
                pendingConfirmation = sensitiveConfirmation,
            )
        }
        if (speakReply) {
            speakLocalAndResume(replyText)
        } else {
            val (nextState, effects) = voiceStateMachine.onSpeakingFinished()
            applyVoiceState(nextState, effects)
        }
    }

    private fun speakLocalAndResume(text: String) {
        val bridge = voiceBridge
        if (bridge == null) {
            val (nextState, effects) = voiceStateMachine.onSpeakingFinished()
            applyVoiceState(nextState, effects)
            return
        }
        val (speakState, speakEffects) = voiceStateMachine.onSpeakingStarted()
        applyVoiceState(speakState, speakEffects)
        bridge.speak(text, _uiState.value.selectedTtsBackend) { _ ->
            val (nextState, effects) = voiceStateMachine.onSpeakingFinished()
            applyVoiceState(nextState, effects)
        }
    }

    private suspend fun speakWithSelectedBackend(
        text: String,
        client: CompanionClient,
        creds: CompanionCredentials,
    ) {
        val backend = _uiState.value.selectedTtsBackend
        val bridge = voiceBridge
        if (bridge == null) {
            val (nextState, effects) = voiceStateMachine.onSpeakingFinished()
            applyVoiceState(nextState, effects)
            return
        }
        val (speakState, speakEffects) = voiceStateMachine.onSpeakingStarted()
        applyVoiceState(speakState, speakEffects)
        if (backend != TtsBackend.ANDROID_TTS) {
            val backendChoice = if (backend == TtsBackend.GEMINI_ONLINE) "gemini_online" else "piper_offline"
            val remoteAudio = client.synthesizeTts(creds, text, backendChoice).getOrNull()
            val bytes = remoteAudio?.audioBytes
            if (remoteAudio?.success == true && bytes != null) {
                val played = bridge.playRemoteAudio(bytes) { _ ->
                    val (nextState, effects) = voiceStateMachine.onSpeakingFinished()
                    applyVoiceState(nextState, effects)
                }
                if (played) return
            }
        }
        bridge.speak(text, backend) { _ ->
            val (nextState, effects) = voiceStateMachine.onSpeakingFinished()
            applyVoiceState(nextState, effects)
        }
    }

    fun triggerCrossDeviceRoutine(routineId: String, confirmed: Boolean = false) {
        val client = companionClient
        val creds = activeCredentials
        if (!_uiState.value.pcPaired || client == null || creds == null) {
            val note = ChatEntry(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = "Pair your Windows companion first to run cross-device routine '$routineId'.",
                timestampLabel = "Now",
                statusBadge = "PAIR PC",
            )
            _uiState.update { it.copy(chatEntries = it.chatEntries + note, statusHeadline = "Pair PC for cross-device routines") }
            return
        }

        viewModelScope.launch {
            client.triggerCrossDeviceRoutine(creds, routineId, confirmed, conversationId)
                .onSuccess { res ->
                    if (res.status == ExecutionStatus.CONFIRMATION_REQUIRED) {
                        _uiState.update {
                            it.copy(
                                pendingConfirmation = PendingConfirmation(
                                    id = "routine:$routineId",
                                    title = "Confirm Cross-Device Routine",
                                    description = res.message,
                                    targetDevice = "windows",
                                    action = "routine:$routineId",
                                )
                            )
                        }
                        return@onSuccess
                    }
                    val exec = androidExecutor
                    val clientNotes = mutableListOf<String>()
                    if (exec != null) {
                        for (step in res.pendingClientSteps) {
                            val r = exec.execute(step)
                            clientNotes.add(r.message)
                            if (r.action == "set_study_mode" && r.status == ExecutionStatus.SUCCESS) {
                                _uiState.update { it.copy(studyModeActive = r.data["enabled"] == "true") }
                            }
                        }
                    }
                    val fullMsg = (listOf(res.message) + clientNotes).joinToString(" ").trim()
                    _uiState.update {
                        it.copy(
                            statusHeadline = fullMsg,
                            chatEntries = it.chatEntries + ChatEntry(
                                id = UUID.randomUUID().toString(),
                                isUser = false,
                                text = fullMsg,
                                timestampLabel = "Now",
                                statusBadge = res.status.name,
                            ),
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(statusHeadline = "Routine '$routineId' failed: ${err.message}")
                    }
                }
        }
    }

    fun resolveConfirmation(approved: Boolean) {
        val pending = _uiState.value.pendingConfirmation ?: return
        val step = pendingStepForConfirmation
        pendingStepForConfirmation = null

        if (pending.action.startsWith("routine:")) {
            val routineId = pending.action.removePrefix("routine:")
            _uiState.update { it.copy(pendingConfirmation = null) }
            if (approved) {
                triggerCrossDeviceRoutine(routineId, confirmed = true)
            }
            return
        }

        val client = companionClient
        val creds = activeCredentials
        if (_uiState.value.pcPaired && client != null && creds != null) {
            _uiState.update { it.copy(pendingConfirmation = null, assistantMode = AssistantMode.THINKING) }
            viewModelScope.launch {
                if (approved) {
                    executeViaCompanion(
                        client = client,
                        creds = creds,
                        request = AssistantQueryRequest(
                            text = "yes",
                            conversationId = conversationId,
                            sourceDevice = TargetDevice.ANDROID,
                            confirmedStepIds = listOf(pending.id),
                        ),
                        speakReply = false,
                        fallbackRawText = null,
                    )
                } else {
                    executeViaCompanion(
                        client = client,
                        creds = creds,
                        request = AssistantQueryRequest(
                            text = "cancel",
                            conversationId = conversationId,
                            sourceDevice = TargetDevice.ANDROID,
                        ),
                        speakReply = false,
                        fallbackRawText = null,
                    )
                }
            }
            return
        }

        val executor = androidExecutor
        if (approved && executor != null && pending.targetDevice == "android") {
            _uiState.update { it.copy(pendingConfirmation = null, assistantMode = AssistantMode.THINKING) }
            viewModelScope.launch {
                val res = executor.execute(
                    CommandRequest(
                        requestId = pending.id,
                        targetDevice = TargetDevice.ANDROID,
                        action = pending.action,
                        parameters = step?.parameters.orEmpty(),
                        confirmed = true,
                        conversationId = conversationId,
                    )
                )
                val note = ChatEntry(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    text = res.message,
                    timestampLabel = "Now",
                    statusBadge = res.status.name,
                )
                _uiState.update { state ->
                    state.copy(
                        assistantMode = AssistantMode.IDLE,
                        chatEntries = state.chatEntries + note,
                    )
                }
            }
            return
        }

        _uiState.update { state ->
            val note = ChatEntry(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = if (approved) {
                    "Confirmed ${pending.action} on ${pending.targetDevice} (awaiting paired executor)."
                } else {
                    "Cancelled ${pending.action} on ${pending.targetDevice}."
                },
                timestampLabel = "Now",
                statusBadge = if (approved) "CONFIRMED" else "CANCELLED",
            )
            state.copy(
                pendingConfirmation = null,
                chatEntries = state.chatEntries + note,
            )
        }
    }
}
