package com.jarvisassistant.data.companion

import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Builds OkHttpClient instances with strict system CA trust or explicit leaf-certificate SHA-256 pinning.
 * Never disables certificate validation globally.
 */
object TlsPinningFactory {

    fun normalizeSha256(raw: String?): String? {
        val cleaned = raw?.trim()?.replace(":", "")?.lowercase().orEmpty()
        return cleaned.takeIf { it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' } }
    }

    fun buildClient(pinnedSha256Hex: String? = null): OkHttpClient {
        val baseBuilder = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)

        val pinHex = normalizeSha256(pinnedSha256Hex) ?: return baseBuilder.build()
        val expectedBytes = pinHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        val pinnedTrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull()
                    ?: throw CertificateException("Server presented an empty certificate chain.")
                leaf.checkValidity()
                val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
                if (!MessageDigest.isEqual(actual, expectedBytes)) {
                    val actualHex = actual.joinToString("") { "%02x".format(it) }
                    throw CertificateException(
                        "TLS certificate fingerprint mismatch (expected $pinHex, got $actualHex)."
                    )
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(pinnedTrustManager), SecureRandom())
        }
        return baseBuilder
            .sslSocketFactory(sslContext.socketFactory, pinnedTrustManager)
            .build()
    }
}
