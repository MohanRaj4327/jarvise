package com.jarvisassistant.core.security

import org.junit.Assert.assertEquals
import org.junit.Test

class HmacSignerTest {
    @Test
    fun `sign produces deterministic 64-char hex digest`() {
        val sig = HmacSigner.sign(
            secret = "test-shared-secret".toByteArray(),
            method = "POST",
            path = "/api/v1/commands/execute",
            timestamp = "1700000000",
            nonce = "abc",
            body = "{}".toByteArray(),
        )
        assertEquals(64, sig.length)
        val sigAgain = HmacSigner.sign(
            secret = "test-shared-secret".toByteArray(),
            method = "POST",
            path = "/api/v1/commands/execute",
            timestamp = "1700000000",
            nonce = "abc",
            body = "{}".toByteArray(),
        )
        assertEquals(sig, sigAgain)
    }
}
