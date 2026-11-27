package com.jarvisassistant.data.companion

import com.jarvisassistant.domain.model.TargetDevice

/**
 * Placeholder client interface for Windows companion communication (expanded in Phase 8).
 */
interface CompanionGateway {
    suspend fun checkHealth(baseUrl: String): Result<String>
    fun target(): TargetDevice = TargetDevice.WINDOWS
}
