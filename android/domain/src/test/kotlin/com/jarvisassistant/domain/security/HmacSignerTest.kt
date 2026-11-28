package com.jarvisassistant.domain.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class HmacSignerTest {

    @Test
    fun `canonical payload and signature are deterministic and body-sensitive`() {
        val secret = "test-secret-key".toByteArray(Charsets.UTF_8)
        val body = """{"action":"get_system_info"}""".toByteArray(Charsets.UTF_8)

        val sig1 = HmacSigner.signRequest(secret, "post", "/api/v1/commands/execute", "1700000000", "nonce-1", body)
        val sig2 = HmacSigner.signRequest(secret, "POST", "/api/v1/commands/execute", "1700000000", "nonce-1", body)
        assertEquals(64, sig1.length)
        assertEquals(sig1, sig2)

        val tampered = HmacSigner.signRequest(
            secret,
            "POST",
            "/api/v1/commands/execute",
            "1700000000",
            "nonce-1",
            """{"action":"lock_workstation"}""".toByteArray(Charsets.UTF_8),
        )
        assertNotEquals(sig1, tampered)
    }
}
