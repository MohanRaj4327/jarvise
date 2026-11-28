package com.jarvisassistant.domain.security

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Computes JARVIS v1 HMAC-SHA256 request signatures matching windows/jarvis/security/hmac_auth.py.
 */
object HmacSigner {

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun canonicalPayload(
        method: String,
        path: String,
        timestamp: String,
        nonce: String,
        body: ByteArray,
    ): String {
        val bodyHash = sha256Hex(body)
        return "${method.uppercase()}\n$path\n$timestamp\n$nonce\n$bodyHash"
    }

    fun signRequest(
        secretUtf8: ByteArray,
        method: String,
        path: String,
        timestamp: String,
        nonce: String,
        body: ByteArray = ByteArray(0),
    ): String {
        val canonical = canonicalPayload(method, path, timestamp, nonce, body)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secretUtf8, "HmacSHA256"))
        return mac.doFinal(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
