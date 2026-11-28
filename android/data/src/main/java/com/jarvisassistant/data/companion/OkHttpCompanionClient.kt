package com.jarvisassistant.data.companion

import com.jarvisassistant.domain.ai.AssistantQueryRequest
import com.jarvisassistant.domain.ai.AssistantQueryResponse
import com.jarvisassistant.domain.ai.BrainMode
import com.jarvisassistant.domain.ai.PendingConfirmationItem
import com.jarvisassistant.domain.ai.PlannedStep
import com.jarvisassistant.domain.ai.StepExecutionState
import com.jarvisassistant.domain.companion.CompanionClient
import com.jarvisassistant.domain.companion.CompanionCredentials
import com.jarvisassistant.domain.companion.CompanionHealthStatus
import com.jarvisassistant.domain.companion.ConnectionDiagnosticsReport
import com.jarvisassistant.domain.companion.CrossDeviceRoutineResult
import com.jarvisassistant.domain.companion.PairingInitResult
import com.jarvisassistant.domain.companion.RemoteTtsAudio
import com.jarvisassistant.domain.model.CommandRequest
import com.jarvisassistant.domain.model.CommandResult
import com.jarvisassistant.domain.model.ExecutionStatus
import com.jarvisassistant.domain.model.TargetDevice
import com.jarvisassistant.domain.security.HmacSigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.util.Base64
import java.util.UUID
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/**
 * Production OkHttp client communicating with the JARVIS 2.0 Windows companion over /api/v1
 * using HMAC-SHA256 + anti-replay headers and optional leaf-certificate SHA-256 pinning.
 */
class OkHttpCompanionClient(
    private val customClient: OkHttpClient? = null,
) : CompanionClient {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    @Volatile
    private var pinnedSha256: String? = null
    @Volatile
    private var activeClient: OkHttpClient = customClient ?: TlsPinningFactory.buildClient(null)

    override fun setPinnedCertificateSha256(sha256: String?) {
        pinnedSha256 = TlsPinningFactory.normalizeSha256(sha256)
        if (customClient == null) {
            activeClient = TlsPinningFactory.buildClient(pinnedSha256)
        }
    }

    override suspend fun diagnoseConnection(
        baseUrl: String,
        credentials: CompanionCredentials?,
        pinnedCertSha256: String?,
    ): ConnectionDiagnosticsReport {
        val normalized = normalizeUrl(baseUrl)
        setPinnedCertificateSha256(pinnedCertSha256 ?: credentials?.pinnedCertSha256)

        val health = checkHealth(normalized)
        if (health.isFailure) {
            val reason = health.exceptionOrNull()?.message ?: "Unable to reach $normalized"
            return ConnectionDiagnosticsReport(
                reachable = false,
                healthOk = false,
                authOk = false,
                geminiConfigured = false,
                summary = "PC unreachable at $normalized: $reason",
                failureReason = reason,
            )
        }
        val h = health.getOrThrow()
        if (credentials == null) {
            val gemNote = if (h.geminiConfigured) "Gemini key configured" else "Gemini key NOT set"
            return ConnectionDiagnosticsReport(
                reachable = true,
                healthOk = true,
                authOk = false,
                geminiConfigured = h.geminiConfigured,
                summary = "Companion reachable ($gemNote). Tap Start Pairing to exchange HMAC secret.",
            )
        }
        val sys = getSystemInfo(credentials.copy(baseUrl = normalized, pinnedCertSha256 = pinnedSha256))
        return if (sys.isSuccess) {
            val data = sys.getOrThrow()
            val gemNote = if (h.geminiConfigured) "Gemini active" else "Gemini offline"
            ConnectionDiagnosticsReport(
                reachable = true,
                healthOk = true,
                authOk = true,
                geminiConfigured = h.geminiConfigured,
                summary = "Connected to ${data["hostname"] ?: "PC"} ($gemNote, CPU ${data["cpu_percent"] ?: "?"}%).",
            )
        } else {
            val reason = sys.exceptionOrNull()?.message ?: "Authentication rejected"
            ConnectionDiagnosticsReport(
                reachable = true,
                healthOk = true,
                authOk = false,
                geminiConfigured = h.geminiConfigured,
                summary = "Companion reachable, but HMAC auth failed: $reason",
                failureReason = reason,
            )
        }
    }

    override suspend fun checkHealth(baseUrl: String): Result<CompanionHealthStatus> =
        executeUnauthenticated("GET", normalizeUrl(baseUrl), "/api/v1/health", null) { body ->
            val obj = JSONObject(body)
            CompanionHealthStatus(
                service = obj.optString("service", "JARVIS Windows Companion"),
                version = obj.optString("version", "2.0.0"),
                geminiConfigured = obj.optBoolean("gemini_configured", false),
                pairedDevicesCount = obj.optInt("paired_devices_count", 0),
            )
        }

    override suspend fun initiatePairing(baseUrl: String, clientName: String): Result<PairingInitResult> {
        val payload = JSONObject().put("client_name", clientName).toString()
        return executeUnauthenticated("POST", normalizeUrl(baseUrl), "/api/v1/pair/init", payload) { body ->
            val obj = JSONObject(body)
            PairingInitResult(
                pairingId = obj.getString("pairing_id"),
                challenge = obj.getString("challenge"),
                expiresAt = obj.getLong("expires_at"),
                pinRequired = obj.optBoolean("pin_required", true),
            )
        }
    }

    override suspend fun completePairing(
        baseUrl: String,
        pairingId: String,
        deviceId: String,
        deviceName: String,
        pin: String,
    ): Result<CompanionCredentials> {
        val normalized = normalizeUrl(baseUrl)
        val payload = JSONObject()
            .put("pairing_id", pairingId)
            .put("device_id", deviceId)
            .put("device_name", deviceName)
            .put("pin", pin.trim())
            .put("client_public_hint", "android-keystore-hmac")
            .toString()
        return executeUnauthenticated("POST", normalized, "/api/v1/pair/complete", payload) { body ->
            val obj = JSONObject(body)
            CompanionCredentials(
                deviceId = obj.getString("device_id"),
                deviceName = obj.getString("device_name"),
                sharedSecret = obj.getString("shared_secret"),
                baseUrl = normalized,
                pinnedCertSha256 = pinnedSha256,
            )
        }
    }

    override suspend fun getSystemInfo(credentials: CompanionCredentials): Result<Map<String, String>> =
        executeSigned("GET", credentials, "/api/v1/system/info", null) { body ->
            val obj = JSONObject(body).getJSONObject("telemetry")
            buildMap {
                obj.keys().forEach { key -> put(key, obj.opt(key)?.toString().orEmpty()) }
            }
        }

    override suspend fun executeCommand(
        credentials: CompanionCredentials,
        request: CommandRequest,
    ): Result<CommandResult> {
        val params = JSONObject().apply {
            request.parameters.forEach { (k, v) -> put(k, v) }
        }
        val payload = JSONObject()
            .put("request_id", request.requestId)
            .put("target_device", request.targetDevice.name.lowercase())
            .put("action", request.action)
            .put("parameters", params)
            .put("confirmed", request.confirmed)
            .apply { if (request.conversationId != null) put("conversation_id", request.conversationId) }
            .toString()

        return executeSigned("POST", credentials, "/api/v1/commands/execute", payload) { body ->
            parseCommandResult(JSONObject(body))
        }
    }

    override suspend fun queryAssistant(
        credentials: CompanionCredentials,
        request: AssistantQueryRequest,
    ): Result<AssistantQueryResponse> {
        val confirmedArr = JSONArray().apply {
            request.confirmedStepIds.forEach { put(it) }
        }
        val payload = JSONObject()
            .put("text", request.text)
            .put("source_device", request.sourceDevice.name.lowercase())
            .put("confirmed_step_ids", confirmedArr)
            .apply { if (request.conversationId != null) put("conversation_id", request.conversationId) }
            .toString()

        return executeSigned("POST", credentials, "/api/v1/assistant/query", payload) { body ->
            parseAssistantResponse(JSONObject(body))
        }
    }

    override suspend fun reportClientStepResults(
        credentials: CompanionCredentials,
        conversationId: String,
        results: List<CommandResult>,
    ): Result<Unit> {
        val arr = JSONArray().apply {
            results.forEach { res ->
                val dataObj = JSONObject().apply {
                    res.data.forEach { (k, v) -> put(k, v) }
                }
                put(
                    JSONObject()
                        .put("request_id", res.requestId)
                        .put("status", res.status.name.lowercase())
                        .put("target_device", res.targetDevice.name.lowercase())
                        .put("action", res.action)
                        .put("message", res.message)
                        .put("data", dataObj)
                        .apply { if (res.errorCode != null) put("error_code", res.errorCode) }
                )
            }
        }
        val payload = JSONObject()
            .put("conversation_id", conversationId)
            .put("results", arr)
            .toString()
        return executeSigned("POST", credentials, "/api/v1/assistant/step-results", payload) { Unit }
    }

    override suspend fun triggerCrossDeviceRoutine(
        credentials: CompanionCredentials,
        routineId: String,
        confirmed: Boolean,
        conversationId: String?,
    ): Result<CrossDeviceRoutineResult> {
        val payload = JSONObject()
            .put("routine_id", routineId)
            .put("confirmed", confirmed)
            .apply { if (conversationId != null) put("conversation_id", conversationId) }
            .toString()
        return executeSigned("POST", credentials, "/api/v1/automation/trigger", payload) { body ->
            val obj = JSONObject(body)
            val statusStr = obj.optString("status", "failed").uppercase()
            val status = runCatching { ExecutionStatus.valueOf(statusStr) }.getOrDefault(ExecutionStatus.FAILED)
            val clientArr = obj.optJSONArray("pending_client_steps") ?: JSONArray()
            val steps = parseClientSteps(clientArr)
            CrossDeviceRoutineResult(
                routineId = obj.getString("routine_id"),
                status = status,
                message = obj.getString("message"),
                pendingClientSteps = steps,
            )
        }
    }

    override suspend fun synthesizeTts(
        credentials: CompanionCredentials,
        text: String,
        backend: String,
    ): Result<RemoteTtsAudio> {
        val payload = JSONObject()
            .put("text", text)
            .put("backend", backend)
            .toString()
        return executeSigned("POST", credentials, "/api/v1/voice/tts", payload) { body ->
            val obj = JSONObject(body)
            val b64 = if (obj.isNull("audio_base64")) null else obj.optString("audio_base64", "")
            val bytes = if (!b64.isNullOrBlank()) Base64.getDecoder().decode(b64) else null
            RemoteTtsAudio(
                success = obj.optBoolean("success", false),
                backendUsed = obj.optString("backend_used", "android_tts_fallback"),
                audioBytes = bytes,
                fallbackToClientTts = obj.optBoolean("fallback_to_client_tts", true),
                detail = obj.optString("detail", ""),
            )
        }
    }

    private suspend fun <T> executeUnauthenticated(
        method: String,
        baseUrl: String,
        path: String,
        jsonBody: String?,
        parser: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url("$baseUrl$path")
        if (method == "POST") {
            builder.post((jsonBody ?: "{}").toRequestBody(jsonMedia))
        } else {
            builder.get()
        }
        runRequest(builder.build(), parser)
    }

    private suspend fun <T> executeSigned(
        method: String,
        credentials: CompanionCredentials,
        path: String,
        jsonBody: String?,
        parser: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        if (credentials.pinnedCertSha256 != null && credentials.pinnedCertSha256 != pinnedSha256) {
            setPinnedCertificateSha256(credentials.pinnedCertSha256)
        }
        val rawBytes = jsonBody?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val signature = HmacSigner.signRequest(
            secretUtf8 = credentials.sharedSecret.toByteArray(Charsets.UTF_8),
            method = method,
            path = path,
            timestamp = ts,
            nonce = nonce,
            body = rawBytes,
        )
        val baseUrl = normalizeUrl(credentials.baseUrl)
        val builder = Request.Builder()
            .url("$baseUrl$path")
            .header("X-Jarvis-Device-Id", credentials.deviceId)
            .header("X-Jarvis-Timestamp", ts)
            .header("X-Jarvis-Nonce", nonce)
            .header("X-Jarvis-Signature", signature)

        if (method == "POST") {
            builder.post(rawBytes.toRequestBody(jsonMedia))
        } else {
            builder.get()
        }
        runRequest(builder.build(), parser)
    }

    private fun <T> runRequest(request: Request, parser: (String) -> T): Result<T> {
        return try {
            activeClient.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = runCatching { JSONObject(text).optString("detail") }.getOrNull()
                    val msg = if (!detail.isNullOrBlank()) detail else "HTTP ${response.code}"
                    return Result.failure(IOException("Server rejected request (${response.code}): $msg"))
                }
                Result.success(parser(text))
            }
        } catch (exc: Exception) {
            Result.failure(IOException(describeConnectionFailure(request.url.toString(), exc), exc))
        }
    }

    private fun describeConnectionFailure(url: String, exc: Exception): String = when (exc) {
        is UnknownServiceException ->
            "Plain HTTP over Wi-Fi is blocked by Android network security policy. Use USB ADB (http://127.0.0.1:8765) or LAN HTTPS (https://<pc-ip>:8765) with SHA-256 cert pinning."
        is UnknownHostException ->
            "Host not found for $url. Verify PC IP address and Wi-Fi connection."
        is ConnectException ->
            "Connection refused at $url. Confirm Windows companion is running on the interface/port and Windows Firewall allows TCP 8765 (Private profile)."
        is SocketTimeoutException ->
            "Timed out reaching $url. Check PC Wi-Fi, Windows Firewall, or run scripts\\adb-forward.ps1 for USB ADB."
        is SSLHandshakeException ->
            "TLS certificate verification failed (${exc.message}). Enter the exact SHA-256 fingerprint printed by scripts\\dev-windows-lan.ps1."
        is SSLException ->
            "TLS connection failed (${exc.message}). Verify the URL uses https:// when Windows TLS is enabled."
        else -> exc.message ?: exc.javaClass.simpleName
    }

    private fun normalizeUrl(raw: String): String = raw.trim().trimEnd('/')

    private fun parseCommandResult(obj: JSONObject): CommandResult {
        val statusStr = obj.optString("status", "failed").uppercase()
        val status = runCatching { ExecutionStatus.valueOf(statusStr) }.getOrDefault(ExecutionStatus.FAILED)
        val targetStr = obj.optString("target_device", "windows").uppercase()
        val target = runCatching { TargetDevice.valueOf(targetStr) }.getOrDefault(TargetDevice.WINDOWS)
        val dataObj = obj.optJSONObject("data")
        val dataMap = buildMap {
            dataObj?.keys()?.forEach { k -> put(k, dataObj.opt(k)?.toString().orEmpty()) }
        }
        return CommandResult(
            requestId = obj.getString("request_id"),
            status = status,
            targetDevice = target,
            action = obj.getString("action"),
            message = obj.getString("message"),
            data = dataMap,
            errorCode = if (obj.isNull("error_code")) null else obj.optString("error_code", ""),
        )
    }

    private fun parseAssistantResponse(obj: JSONObject): AssistantQueryResponse {
        val brainMode = if (obj.optString("brain_mode") == "gemini") {
            BrainMode.GEMINI
        } else {
            BrainMode.OFFLINE_FALLBACK
        }
        val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
        val steps = buildList {
            for (i in 0 until stepsArr.length()) {
                val s = stepsArr.getJSONObject(i)
                val target = runCatching { TargetDevice.valueOf(s.optString("target_device", "windows").uppercase()) }
                    .getOrDefault(TargetDevice.WINDOWS)
                val state = runCatching { StepExecutionState.valueOf(s.optString("status", "planned").uppercase()) }
                    .getOrDefault(StepExecutionState.PLANNED)
                val paramsObj = s.optJSONObject("parameters")
                val params = buildMap {
                    paramsObj?.keys()?.forEach { k -> put(k, paramsObj.opt(k)?.toString().orEmpty()) }
                }
                val depsArr = s.optJSONArray("depends_on")
                val deps = buildList {
                    if (depsArr != null) {
                        for (j in 0 until depsArr.length()) add(depsArr.getString(j))
                    }
                }
                add(
                    PlannedStep(
                        stepId = s.getString("step_id"),
                        targetDevice = target,
                        action = s.getString("action"),
                        parameters = params,
                        requiresConfirmation = s.optBoolean("requires_confirmation", false),
                        reason = s.optString("reason", ""),
                        dependsOn = deps,
                        status = state,
                    )
                )
            }
        }

        val confArr = obj.optJSONArray("pending_confirmations") ?: JSONArray()
        val confirmations = buildList {
            for (i in 0 until confArr.length()) {
                val c = confArr.getJSONObject(i)
                val target = runCatching { TargetDevice.valueOf(c.optString("target_device", "windows").uppercase()) }
                    .getOrDefault(TargetDevice.WINDOWS)
                add(
                    PendingConfirmationItem(
                        stepId = c.getString("step_id"),
                        targetDevice = target,
                        action = c.getString("action"),
                        title = c.getString("title"),
                        description = c.getString("description"),
                    )
                )
            }
        }

        val clientArr = obj.optJSONArray("pending_client_steps") ?: JSONArray()
        val clientSteps = parseClientSteps(clientArr)

        return AssistantQueryResponse(
            conversationId = obj.getString("conversation_id"),
            reply = obj.getString("reply"),
            intent = obj.optString("intent", "unknown"),
            brainMode = brainMode,
            needsClarification = obj.optBoolean("needs_clarification", false),
            clarificationQuestion = if (obj.isNull("clarification_question")) null else obj.optString("clarification_question"),
            diagnosticDetail = if (obj.isNull("diagnostic_detail")) null else obj.optString("diagnostic_detail"),
            steps = steps,
            pendingConfirmations = confirmations,
            pendingClientSteps = clientSteps,
        )
    }

    private fun parseClientSteps(clientArr: JSONArray): List<CommandRequest> = buildList {
        for (i in 0 until clientArr.length()) {
            val cs = clientArr.getJSONObject(i)
            val paramsObj = cs.optJSONObject("parameters")
            val params = buildMap {
                paramsObj?.keys()?.forEach { k -> put(k, paramsObj.opt(k)?.toString().orEmpty()) }
            }
            add(
                CommandRequest(
                    requestId = cs.getString("request_id"),
                    targetDevice = TargetDevice.ANDROID,
                    action = cs.getString("action"),
                    parameters = params,
                    confirmed = cs.optBoolean("confirmed", false),
                    conversationId = if (cs.isNull("conversation_id")) null else cs.optString("conversation_id"),
                )
            )
        }
    }
}
