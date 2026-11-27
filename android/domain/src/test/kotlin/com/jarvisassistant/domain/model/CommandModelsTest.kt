package com.jarvisassistant.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandModelsTest {
    @Test
    fun `command request defaults to unconfirmed`() {
        val req = CommandRequest(
            requestId = "req-1",
            targetDevice = TargetDevice.WINDOWS,
            action = "lock_workstation",
        )
        assertEquals(false, req.confirmed)
        assertEquals(TargetDevice.WINDOWS, req.targetDevice)
    }
}
