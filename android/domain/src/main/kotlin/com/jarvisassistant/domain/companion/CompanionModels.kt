package com.jarvisassistant.domain.companion

import com.jarvisassistant.domain.ai.AssistantQueryRequest
import com.jarvisassistant.domain.ai.AssistantQueryResponse
import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.CommandResult
import com.jarvisassistant.domain.model.ExecutionStatus

data class PairingInitResult(
    val pairingId: String,
    val challenge: String,
    val expiresAt: Long,
    val pinRequired: Boolean,
)

data class CompanionCredentials(
    val deviceId: String,
    val deviceName: String,
    val sharedSecret: String,
    val baseUrl: String,
    val pinnedCertSha256: String? = null,
)

data class ConnectionDiagnosticsReport(
    val reachable: Boolean,
    val healthOk: Boolean,
    val authOk: Boolean,
    val geminiConfigured: Boolean,
    val summary: String,
    val failureReason: String? = null,
)

data class CompanionHealthStatus(
    val service: String,
    val version: String,
    val geminiConfigured: Boolean,
    val pairedDevicesCount: Int,
)

data class RemoteTtsAudio(
    val success: Boolean,
    val backendUsed: String,
    val audioBytes: ByteArray?,
    val fallbackToClientTts: Boolean,
    val detail: String,
)

data class CrossDeviceRoutineResult(
    val routineId: String,
    val status: ExecutionStatus,
    val message: String,
    val pendingClientSteps: List<CommandRequest> = emptyList(),
)

interface CompanionClient {
    fun setPinnedCertificateSha256(sha256: String?) {}

    suspend fun diagnoseConnection(
        baseUrl: String,
        credentials: CompanionCredentials? = null,
        pinnedCertSha256: String? = null,
    ): ConnectionDiagnosticsReport {
        val health = checkHealth(baseUrl)
        if (health.isFailure) {
            val msg = health.exceptionOrNull()?.message ?: "Unreachable"
            return ConnectionDiagnosticsReport(false, false, false, false, "Health check failed: $msg", msg)
        }
        val h = health.getOrThrow()
        if (credentials == null) {
            return ConnectionDiagnosticsReport(true, true, false, h.geminiConfigured, "Reachable (not paired yet).")
        }
        val sys = getSystemInfo(credentials)
        return if (sys.isSuccess) {
            ConnectionDiagnosticsReport(true, true, true, h.geminiConfigured, "Reachable and HMAC-authenticated.")
        } else {
            val msg = sys.exceptionOrNull()?.message ?: "Auth failed"
            ConnectionDiagnosticsReport(true, true, false, h.geminiConfigured, "Health OK, auth failed: $msg", msg)
        }
    }

    suspend fun checkHealth(baseUrl: String): Result<CompanionHealthStatus>
    suspend fun initiatePairing(baseUrl: String, clientName: String): Result<PairingInitResult>
    suspend fun completePairing(
        baseUrl: String,
        pairingId: String,
        deviceId: String,
        deviceName: String,
        pin: String,
    ): Result<CompanionCredentials>

    suspend fun getSystemInfo(credentials: CompanionCredentials): Result<Map<String, String>>
    suspend fun executeCommand(credentials: CompanionCredentials, request: CommandRequest): Result<CommandResult>
    suspend fun queryAssistant(
        credentials: CompanionCredentials,
        request: AssistantQueryRequest,
    ): Result<AssistantQueryResponse>

    suspend fun reportClientStepResults(
        credentials: CompanionCredentials,
        conversationId: String,
        results: List<CommandResult>,
    ): Result<Unit> = Result.success(Unit)

    suspend fun triggerCrossDeviceRoutine(
        credentials: CompanionCredentials,
        routineId: String,
        confirmed: Boolean = false,
        conversationId: String? = null,
    ): Result<CrossDeviceRoutineResult> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun synthesizeTts(
        credentials: CompanionCredentials,
        text: String,
        backend: String = "auto",
    ): Result<RemoteTtsAudio>
}
