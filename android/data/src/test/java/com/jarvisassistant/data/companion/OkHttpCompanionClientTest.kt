package com.jarvisassistant.data.companion

import com.jarvisassistant.domain.ai.AssistantQueryRequest
import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.ExecutionStatus
import com.jarvisassistant.domain.model.TargetDevice
import com.jarvisassistant.domain.security.HmacSigner
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class OkHttpCompanionClientTest {

    @Test
    fun `pairing, hmac signing, assistant query, and network error handling`() = runTest {
        val secret = "0123456789abcdef0123456789abcdef"
        val seenNonces = mutableSetOf<String>()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/health") { ex ->
            respond(ex, 200, """{"status":"ok","service":"JARVIS","version":"2.0.0","gemini_configured":true,"paired_devices_count":1}""")
        }
        server.createContext("/api/v1/pair/init") { ex ->
            respond(ex, 200, """{"pairing_id":"pair-1","challenge":"ch-1","expires_at":9999999999,"pin_required":true}""")
        }
        server.createContext("/api/v1/pair/complete") { ex ->
            respond(ex, 200, """{"paired":true,"device_id":"dev-1","device_name":"Pixel 9","shared_secret":"$secret"}""")
        }
        server.createContext("/api/v1/system/info") { ex ->
            if (!verifyHmac(ex, secret, ByteArray(0), seenNonces)) {
                respond(ex, 401, """{"detail":"Invalid signature"}""")
                return@createContext
            }
            respond(ex, 200, """{"status":"ok","telemetry":{"hostname":"WIN11","cpu_percent":"10","memory_used_percent":"40"}}""")
        }
        server.createContext("/api/v1/commands/execute") { ex ->
            val rawBody = ex.requestBody.readBytes()
            if (!verifyHmac(ex, secret, rawBody, seenNonces)) {
                respond(ex, 401, """{"detail":"Invalid signature"}""")
                return@createContext
            }
            respond(
                ex,
                200,
                """{"request_id":"r1","status":"success","target_device":"windows","action":"get_system_info","message":"OK","data":{"cpu_percent":"12"}}""",
            )
        }
        server.createContext("/api/v1/assistant/query") { ex ->
            val rawBody = ex.requestBody.readBytes()
            if (!verifyHmac(ex, secret, rawBody, seenNonces)) {
                respond(ex, 401, """{"detail":"Invalid signature"}""")
                return@createContext
            }
            respond(
                ex,
                200,
                """{"conversation_id":"conv-1","reply":"Opened YouTube search results.","intent":"youtube_search","brain_mode":"gemini","needs_clarification":false,"steps":[{"step_id":"s1","target_device":"windows","action":"youtube_search","parameters":{"query":"Hukum"},"requires_confirmation":false,"status":"success"}],"pending_confirmations":[],"pending_client_steps":[{"request_id":"s2","target_device":"android","action":"toggle_flashlight","parameters":{"state":"on"},"confirmed":true}]}""",
            )
        }
        server.start()

        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = OkHttpCompanionClient()

            val health = client.checkHealth(baseUrl)
            assertTrue(health.isSuccess)
            assertEquals(true, health.getOrNull()?.geminiConfigured)

            val init = client.initiatePairing(baseUrl, "Pixel 9").getOrThrow()
            assertEquals("pair-1", init.pairingId)

            val creds = client.completePairing(baseUrl, init.pairingId, "dev-1", "Pixel 9", "123456").getOrThrow()
            assertEquals(secret, creds.sharedSecret)

            val cmdRes = client.executeCommand(
                creds,
                CommandRequest("r1", TargetDevice.WINDOWS, "get_system_info"),
            ).getOrThrow()
            assertEquals(ExecutionStatus.SUCCESS, cmdRes.status)
            assertEquals("12", cmdRes.data["cpu_percent"])

            val queryRes = client.queryAssistant(
                creds,
                AssistantQueryRequest("Open YouTube and search Hukum"),
            ).getOrThrow()
            assertEquals("conv-1", queryRes.conversationId)
            assertEquals(1, queryRes.pendingClientSteps.size)
            assertEquals("toggle_flashlight", queryRes.pendingClientSteps.first().action)

            // Unreachable port returns Result.failure rather than throwing
            val offline = client.checkHealth("http://127.0.0.1:1")
            assertTrue(offline.isFailure)
            assertNotNull(offline.exceptionOrNull())

            // Diagnostics report surfaces clear failure reason when unreachable
            val diagFail = client.diagnoseConnection("http://127.0.0.1:1", creds)
            assertEquals(false, diagFail.reachable)
            assertNotNull(diagFail.failureReason)
            assertTrue(diagFail.failureReason!!.contains("Connection refused", ignoreCase = true) || diagFail.failureReason!!.isNotBlank())

            // Diagnostics report confirms live health + HMAC auth when reachable
            val diagOk = client.diagnoseConnection(baseUrl, creds)
            assertEquals(true, diagOk.reachable)
            assertEquals(true, diagOk.healthOk)
            assertEquals(true, diagOk.authOk)

            // TLS fingerprint normalizer accepts colon-separated uppercase SHA-256 and rejects malformed strings
            val normalized = TlsPinningFactory.normalizeSha256("AA:BB:" + "CC".repeat(30))
            assertEquals(64, normalized?.length)
            assertEquals(null, TlsPinningFactory.normalizeSha256("not-a-sha256"))
        } finally {
            server.stop(0)
        }
    }

    private fun verifyHmac(
        ex: HttpExchange,
        secret: String,
        body: ByteArray,
        nonces: MutableSet<String>,
    ): Boolean {
        val ts = ex.requestHeaders.getFirst("X-Jarvis-Timestamp") ?: return false
        val nonce = ex.requestHeaders.getFirst("X-Jarvis-Nonce") ?: return false
        val sig = ex.requestHeaders.getFirst("X-Jarvis-Signature") ?: return false
        if (!nonces.add(nonce)) return false
        val expected = HmacSigner.signRequest(
            secret.toByteArray(Charsets.UTF_8),
            ex.requestMethod,
            ex.requestURI.path,
            ts,
            nonce,
            body,
        )
        return expected.equals(sig, ignoreCase = true)
    }

    private fun respond(ex: HttpExchange, code: Int, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
}
