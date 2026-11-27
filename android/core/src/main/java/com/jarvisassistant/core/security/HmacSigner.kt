package com.jarvisassistant.core.security

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Shared v1 HMAC-SHA256 request signer matching the Windows companion protocol.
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
    ): ByteArray {
        val bodyHash = sha256Hex(body)
        return "${method.uppercase()}\n$path\n$timestamp\n$nonce\n$bodyHash"
            .toByteArray(StandardCharsets.UTF_8)
    }

    fun sign(
        secret: ByteArray,
        method: String,
        path: String,
        timestamp: String,
        nonce: String,
        body: ByteArray = ByteArray(0),
    ): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        val signature = mac.doFinal(canonicalPayload(method, path, timestamp, nonce, body))
        return signature.joinToString("") { "%02x".format(it) }
    }
}
