package com.jarvisassistant.domain.companion

import com.jarvisassistant.domain.ai.AssistantQueryRequest
import com.jarvisassistant.domain.ai.AssistantQueryResponse
import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.CommandResult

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

interface CompanionClient {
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

    suspend fun synthesizeTts(
        credentials: CompanionCredentials,
        text: String,
        backend: String = "auto",
    ): Result<RemoteTtsAudio>
}
