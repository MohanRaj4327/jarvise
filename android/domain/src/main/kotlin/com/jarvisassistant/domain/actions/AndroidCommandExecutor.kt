package com.jarvisassistant.domain.actions

import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.CommandResult

/**
 * Executes validated Android-targeted commands and returns truthful ExecutionStatus results.
 */
interface AndroidCommandExecutor {
    suspend fun execute(request: CommandRequest): CommandResult
}
