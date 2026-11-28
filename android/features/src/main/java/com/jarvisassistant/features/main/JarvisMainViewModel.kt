package com.jarvisassistant.features.main

import androidx.lifecycle.ViewModel
import com.jarvisassistant.domain.ai.LocalIntentPlanner
import com.jarvisassistant.domain.model.TargetDevice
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
import java.util.UUID

interface VoiceBridge {
    fun hasMicrophonePermission(): Boolean
    fun requestMicrophonePermission()
    fun startDictation()
    fun stopDictation()
    fun startWakeWordService()
    fun stopWakeWordService()
    fun speak(text: String, backend: TtsBackend)
}

class JarvisMainViewModel(
    private val localPlanner: LocalIntentPlanner = LocalIntentPlanner(),
) : ViewModel() {

    private var voiceBridge: VoiceBridge? = null
    private var pendingVoiceAfterPermission = false
    private var pendingWakeAfterPermission = false
    private val conversationId: String = "conv-${UUID.randomUUID().toString().take(12)}"
    private val _uiState = MutableStateFlow(JarvisUiState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    fun attachVoiceBridge(bridge: VoiceBridge) {
        voiceBridge = bridge
        updatePermissionStatus("Microphone", bridge.hasMicrophonePermission())
    }

    fun detachVoiceBridge() {
        voiceBridge = null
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

    fun toggleVoiceListening() {
        val bridge = voiceBridge
        if (bridge != null && _uiState.value.assistantMode != AssistantMode.LISTENING && !bridge.hasMicrophonePermission()) {
            pendingVoiceAfterPermission = true
            bridge.requestMicrophonePermission()
            _uiState.update { it.copy(statusHeadline = "Microphone permission required for voice input") }
            return
        }

        var startedListening = false
        _uiState.update { state ->
            val nextMode = if (state.assistantMode == AssistantMode.LISTENING) {
                AssistantMode.IDLE
            } else {
                startedListening = true
                AssistantMode.LISTENING
            }
            val headline = if (nextMode == AssistantMode.LISTENING) {
                "Listening for command..."
            } else {
                "Systems Nominal"
            }
            state.copy(assistantMode = nextMode, statusHeadline = headline)
        }
        if (startedListening) {
            bridge?.startDictation()
        } else {
            bridge?.stopDictation()
        }
    }

    fun toggleWakeWord(enabled: Boolean) {
        val bridge = voiceBridge
        if (enabled && bridge != null && !bridge.hasMicrophonePermission()) {
            pendingWakeAfterPermission = true
            bridge.requestMicrophonePermission()
            _uiState.update { it.copy(statusHeadline = "Microphone permission required for wake word") }
            return
        }

        _uiState.update {
            it.copy(
                wakeWordEnabled = enabled,
                statusHeadline = if (enabled) "Wake-word '${it.wakeWordPhrase}' armed" else "Wake-word disarmed",
            )
        }
        if (enabled) {
            bridge?.startWakeWordService()
        } else {
            bridge?.stopWakeWordService()
        }
    }

    fun onSpeechTranscript(transcript: String, isFinal: Boolean) {
        if (!isFinal) {
            _uiState.update { it.copy(draftInput = transcript, statusHeadline = "Hearing: \"$transcript\"") }
            return
        }
        _uiState.update { it.copy(assistantMode = AssistantMode.THINKING, statusHeadline = "Processing command...") }
        submitQuery(transcript, speakReply = true)
    }

    fun onWakeWordDetected(trailingCommand: String?) {
        if (!trailingCommand.isNullOrBlank()) {
            submitQuery(trailingCommand, speakReply = true)
        } else {
            _uiState.update {
                it.copy(assistantMode = AssistantMode.LISTENING, statusHeadline = "Wake word detected — listening...")
            }
            voiceBridge?.startDictation()
        }
    }

    fun onVoiceError(message: String) {
        _uiState.update {
            it.copy(
                assistantMode = AssistantMode.ERROR,
                statusHeadline = message,
            )
        }
    }

    fun onSpeakingChanged(speaking: Boolean) {
        _uiState.update { state ->
            state.copy(
                assistantMode = if (speaking) AssistantMode.SPEAKING else AssistantMode.IDLE,
                statusHeadline = if (speaking) "Speaking response..." else "Systems Nominal",
            )
        }
    }

    fun toggleStudyMode(enabled: Boolean) {
        _uiState.update {
            it.copy(
                studyModeActive = enabled,
                statusHeadline = if (enabled) "Study Mode active" else "Study Mode deactivated",
            )
        }
    }

    fun toggleRoutine(routineId: String) {
        _uiState.update { state ->
            state.copy(
                routines = state.routines.map { routine ->
                    if (routine.id == routineId) routine.copy(enabled = !routine.enabled) else routine
                },
            )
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

        val userEntry = ChatEntry(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = text,
            timestampLabel = "Now",
        )

        val plan = localPlanner.plan(
            rawText = text,
            conversationId = conversationId,
            sourceDevice = TargetDevice.ANDROID,
        )

        val firstConfirmation = plan.pendingConfirmations.firstOrNull()
        val sensitiveConfirmation = firstConfirmation?.let {
            PendingConfirmation(
                id = it.stepId,
                title = it.title,
                description = it.description,
                targetDevice = it.targetDevice.name.lowercase(),
                action = it.action,
            )
        }

        val needsPcPair = !_uiState.value.pcPaired &&
            plan.steps.any { it.targetDevice == TargetDevice.WINDOWS } &&
            sensitiveConfirmation == null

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

        _uiState.update { state ->
            state.copy(
                draftInput = "",
                assistantMode = AssistantMode.IDLE,
                chatEntries = state.chatEntries + userEntry + assistantEntry,
                pendingConfirmation = sensitiveConfirmation,
            )
        }
        if (speakReply) {
            voiceBridge?.speak(replyText, _uiState.value.selectedTtsBackend)
        }
    }

    fun resolveConfirmation(approved: Boolean) {
        _uiState.update { state ->
            val pending = state.pendingConfirmation ?: return@update state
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
