package com.jarvisassistant.data.companion

import com.jarvisassistant.domain.companion.CompanionCredentials
import com.jarvisassistant.domain.security.HmacSigner
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class WebSocketStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
}

/**
 * Authenticated WebSocket client for /api/v1/ws/events with bounded exponential-backoff reconnect.
 */
class JarvisWebSocketClient(
    private val onStatusChanged: (WebSocketStatus, String) -> Unit = { _, _ -> },
    private val onEventMessage: (String) -> Unit = {},
) {
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val shouldStayConnected = AtomicBoolean(false)
    private val retryAttempt = AtomicInteger(0)
    @Volatile
    private var activeSocket: WebSocket? = null
    @Volatile
    private var activeCreds: CompanionCredentials? = null

    fun connect(credentials: CompanionCredentials) {
        activeCreds = credentials
        shouldStayConnected.set(true)
        retryAttempt.set(0)
        openSocket(credentials)
    }

    fun disconnect() {
        shouldStayConnected.set(false)
        activeCreds = null
        activeSocket?.close(1000, "Client disconnect")
        activeSocket = null
        onStatusChanged(WebSocketStatus.DISCONNECTED, "WebSocket disconnected.")
    }

    fun shutdown() {
        disconnect()
        scheduler.shutdownNow()
    }

    private fun openSocket(credentials: CompanionCredentials) {
        activeSocket?.cancel()
        onStatusChanged(WebSocketStatus.CONNECTING, "Connecting event stream...")

        val httpClient = TlsPinningFactory.buildClient(credentials.pinnedCertSha256)
        val wsBase = credentials.baseUrl.trim().trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val path = "/api/v1/ws/events"
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val sig = HmacSigner.signRequest(
            credentials.sharedSecret.toByteArray(Charsets.UTF_8),
            "GET",
            path,
            ts,
            nonce,
            ByteArray(0),
        )

        val request = Request.Builder()
            .url("$wsBase$path")
            .header("X-Jarvis-Device-Id", credentials.deviceId)
            .header("X-Jarvis-Timestamp", ts)
            .header("X-Jarvis-Nonce", nonce)
            .header("X-Jarvis-Signature", sig)
            .build()

        activeSocket = httpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    retryAttempt.set(0)
                    onStatusChanged(WebSocketStatus.CONNECTED, "Live PC WebSocket connected.")
                    webSocket.send("ping")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    onEventMessage(text)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onStatusChanged(WebSocketStatus.DISCONNECTED, "WebSocket closed ($code).")
                    scheduleReconnectIfWanted()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onStatusChanged(WebSocketStatus.RECONNECTING, "WebSocket disconnected: ${t.message ?: "error"}")
                    scheduleReconnectIfWanted()
                }
            },
        )
    }

    private fun scheduleReconnectIfWanted() {
        val creds = activeCreds
        if (!shouldStayConnected.get() || creds == null || scheduler.isShutdown) return
        val attempt = retryAttempt.getAndIncrement().coerceAtMost(4)
        val delaySeconds = (2L shl attempt).coerceAtMost(30L)
        runCatching {
            scheduler.schedule({
                if (shouldStayConnected.get() && activeCreds != null) {
                    openSocket(creds)
                }
            }, delaySeconds, TimeUnit.SECONDS)
        }
    }
}
