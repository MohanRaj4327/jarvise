package com.jarvisassistant.domain.model

enum class TargetDevice {
    ANDROID,
    WINDOWS,
}

enum class ExecutionStatus {
    SUCCESS,
    FAILED,
    CLARIFICATION_REQUIRED,
    CONFIRMATION_REQUIRED,
    BLOCKED,
    UNSUPPORTED,
}

data class CommandRequest(
    val requestId: String,
    val targetDevice: TargetDevice,
    val action: String,
    val parameters: Map<String, String> = emptyMap(),
    val confirmed: Boolean = false,
    val conversationId: String? = null,
)

data class CommandResult(
    val requestId: String,
    val status: ExecutionStatus,
    val targetDevice: TargetDevice,
    val action: String,
    val message: String,
    val data: Map<String, String> = emptyMap(),
    val errorCode: String? = null,
)
