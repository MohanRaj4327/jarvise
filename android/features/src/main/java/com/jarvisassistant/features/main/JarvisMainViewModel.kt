package com.jarvisassistant.features.main

import androidx.lifecycle.ViewModel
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

class JarvisMainViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(JarvisUiState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    fun navigateTo(destination: JarvisDestination) {
        _uiState.update { it.copy(currentDestination = destination.route) }
    }

    fun updateDraftInput(value: String) {
        _uiState.update { it.copy(draftInput = value) }
    }

    fun toggleVoiceListening() {
        _uiState.update { state ->
            val nextMode = if (state.assistantMode == AssistantMode.LISTENING) {
                AssistantMode.IDLE
            } else {
                AssistantMode.LISTENING
            }
            val headline = if (nextMode == AssistantMode.LISTENING) {
                "Listening for command..."
            } else {
                "Systems Nominal"
            }
            state.copy(assistantMode = nextMode, statusHeadline = headline)
        }
    }

    fun toggleWakeWord(enabled: Boolean) {
        _uiState.update {
            it.copy(
                wakeWordEnabled = enabled,
                statusHeadline = if (enabled) "Wake-word '${it.wakeWordPhrase}' armed" else "Wake-word disarmed",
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

    fun submitQuery(rawText: String = _uiState.value.draftInput) {
        val text = rawText.trim()
        if (text.isEmpty()) return

        val userEntry = ChatEntry(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = text,
            timestampLabel = "Now",
        )

        val lower = text.lowercase()
        val sensitiveConfirmation = when {
            "lock my computer" in lower || "lock pc" in lower -> PendingConfirmation(
                id = UUID.randomUUID().toString(),
                title = "Confirm Workstation Lock",
                description = "Lock ${uiState.value.pcDeviceName}? You will need your Windows credentials to unlock.",
                targetDevice = "windows",
                action = "lock_workstation",
            )
            lower.startsWith("call ") || " call " in lower -> PendingConfirmation(
                id = UUID.randomUUID().toString(),
                title = "Confirm Phone Call",
                description = "Place a phone call requested by: \"$text\"?",
                targetDevice = "android",
                action = "call_contact",
            )
            else -> null
        }

        val replyText = when {
            sensitiveConfirmation != null ->
                "Confirmation required before executing ${sensitiveConfirmation.action}."
            !_uiState.value.pcPaired && ("pc" in lower || "computer" in lower || "chrome" in lower || "windows" in lower) ->
                "Windows companion is not paired yet. Connect via Devices > Phone-to-PC Link first."
            else ->
                "Queued intent locally (AI & hardware execution bridge activates in upcoming milestones)."
        }

        val assistantEntry = ChatEntry(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = replyText,
            timestampLabel = "Now",
            statusBadge = if (sensitiveConfirmation != null) "CONFIRM" else "QUEUED",
        )

        _uiState.update { state ->
            state.copy(
                draftInput = "",
                chatEntries = state.chatEntries + userEntry + assistantEntry,
                pendingConfirmation = sensitiveConfirmation,
            )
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
