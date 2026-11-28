package com.jarvisassistant.domain.ai

import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.TargetDevice

enum class BrainMode {
    GEMINI,
    OFFLINE_FALLBACK,
}

enum class StepExecutionState {
    PLANNED,
    PENDING_CLIENT,
    SUCCESS,
    FAILED,
    CLARIFICATION_REQUIRED,
    CONFIRMATION_REQUIRED,
    BLOCKED,
    UNSUPPORTED,
}

data class PlannedStep(
    val stepId: String,
    val targetDevice: TargetDevice,
    val action: String,
    val parameters: Map<String, String> = emptyMap(),
    val requiresConfirmation: Boolean = false,
    val reason: String = "",
    val dependsOn: List<String> = emptyList(),
    val status: StepExecutionState = StepExecutionState.PLANNED,
)

data class PendingConfirmationItem(
    val stepId: String,
    val targetDevice: TargetDevice,
    val action: String,
    val title: String,
    val description: String,
)

data class AssistantQueryRequest(
    val text: String,
    val conversationId: String? = null,
    val sourceDevice: TargetDevice = TargetDevice.ANDROID,
    val confirmedStepIds: List<String> = emptyList(),
)

data class AssistantQueryResponse(
    val conversationId: String,
    val reply: String,
    val intent: String,
    val brainMode: BrainMode = BrainMode.OFFLINE_FALLBACK,
    val needsClarification: Boolean = false,
    val clarificationQuestion: String? = null,
    val diagnosticDetail: String? = null,
    val steps: List<PlannedStep> = emptyList(),
    val pendingConfirmations: List<PendingConfirmationItem> = emptyList(),
    val pendingClientSteps: List<CommandRequest> = emptyList(),
)

data class ConversationTurn(
    val role: String,
    val text: String,
    val timestampEpochSec: Long,
    val intent: String? = null,
)
