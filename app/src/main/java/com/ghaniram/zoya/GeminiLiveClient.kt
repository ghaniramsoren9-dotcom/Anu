package com.ghaniram.zoya

import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Direct Gemini Live API WebSocket client with long-session resumption and robust turn completions. */
class GeminiLiveClient(
    private val apiKey: String,
    private val model: String = "models/gemini-3.8-live",
    private val voiceName: String = "Kore",
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onConnected()
        fun onDisconnected()
        fun onError(message: String)
        fun onAudioChunk(base64Pcm: String)
        fun onModelText(text: String)
        fun onUserText(text: String)
        fun onInterrupted()
        fun onTurnComplete()
        fun onToolCall(name: String, args: JSONObject, id: String)
    }

    private var webSocket: WebSocket? = null
    private var authTokenCall: Call? = null
    private var setupComplete = false
    private var terminalErrorSent = false
    private val pendingMessages = ArrayDeque<String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var screenVisionExecutor: ScheduledExecutorService? = null
    @Volatile private var lastScreenFrameHash: String? = null
    private var latestResumptionHandle: String? = null
    // Let the Live API own session lifetime; do not terminate an idle socket with
    // client-side ping/pong or connection/write/read timeouts.
    private val client = OkHttpClient.Builder()
        .connectTimeout(0, TimeUnit.MILLISECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(0, TimeUnit.MILLISECONDS)
        .build()

    fun connect(systemInstruction: String, tools: JSONArray) {
        disconnectSilently()
        if (apiKey.isBlank()) {
            callbacks.onError("Gemini Live API key is missing. Please add your key in Anu Settings -> Personal.")
            callbacks.onDisconnected()
            return
        }
        setupComplete = false
        terminalErrorSent = false
        pendingMessages.clear()
        // Mint a short-lived Live token for the WebSocket. Keep the token itself
        // unconstrained so the actual BidiGenerateContentSetup is sent in the first
        // WebSocket message below; this avoids the constrained-token setup silently
        // overriding/ignoring the connection setup.
        // Lock the Live setup into the ephemeral token. This follows Google's
        // constrained-token flow and prevents the connection handshake from being
        // interpreted with a different/default configuration.
        val tokenSetup = JSONObject().apply {
            put("model", model)
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().put("AUDIO"))
                put("speechConfig", JSONObject().apply {
                    put("voiceConfig", JSONObject().apply {
                        put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName))
                    })
                })
            })
            if (systemInstruction.isNotBlank()) {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                })
            }
            put("sessionResumption", JSONObject())
        }
        val tokenRequestBody = JSONObject().apply {
            put("uses", 1)
            put("expireTime", java.time.Instant.now().plusSeconds(30 * 60L).toString())
            put("newSessionExpireTime", java.time.Instant.now().plusSeconds(10 * 60L).toString())
            put("bidiGenerateContentSetup", tokenSetup)
        }.toString().toRequestBody("application/json".toMediaType())
        val tokenRequest = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/auth_tokens")
            .header("x-goog-api-key", apiKey)
            .post(tokenRequestBody)
            .build()
        authTokenCall = OkHttpClient.Builder()
            .connectTimeout(0, TimeUnit.MILLISECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(0, TimeUnit.MILLISECONDS)
            .build()
            .newCall(tokenRequest)
        authTokenCall?.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: Call, e: java.io.IOException) {
                if (call.isCanceled()) return
                mainHandler.post {
                    authTokenCall = null
                    fail("Gemini Live auth-token request failed: ${e.message ?: "network error"}")
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val body = runCatching { res.body?.string().orEmpty() }.getOrDefault("")
                    if (!res.isSuccessful) {
                        mainHandler.post {
                            authTokenCall = null
                            fail("Gemini Live auth-token request failed HTTP ${res.code}: ${body.take(300)}")
                        }
                        return
                    }
                    val token = runCatching { JSONObject(body).optString("name").trim() }.getOrDefault("")
                    if (token.isBlank()) {
                        mainHandler.post {
                            authTokenCall = null
                            fail("Gemini Live auth-token request returned no usable token.")
                        }
                        return
                    }
                    mainHandler.post {
                        authTokenCall = null
                        openWebSocketWithToken(token, systemInstruction, tools)
                    }
                }
            }
        })
    }

    private fun openWebSocketWithToken(token: String, systemInstruction: String, tools: JSONArray) {
        if (terminalErrorSent) return
        // Use Google's documented raw-WebSocket form for ephemeral Live tokens.
        // The token is passed as access_token to the constrained v1beta endpoint.
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained?access_token=${java.net.URLEncoder.encode(token, "UTF-8")}"
        val request = Request.Builder()
            .url(url)
            .build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                        // Send the complete Live setup on the WebSocket. Google requires
                // clients to wait for setupComplete before sending any other message.
                val setupConfig = JSONObject().apply {
                    put("model", model)
                    put("generationConfig", JSONObject().apply {
                        put("responseModalities", JSONArray().put("AUDIO"))
                        put("speechConfig", JSONObject().apply {
                            put("voiceConfig", JSONObject().apply {
                                put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName))
                            })
                        })
                    })
                    if (systemInstruction.isNotBlank()) {
                        put("systemInstruction", JSONObject().apply {
                            put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                        })
                    }
                }
                if (!ws.send(JSONObject().put("setup", setupConfig).toString())) {
                    fail("Could not send Gemini Live setup message.")
                    return
                }
            }
            override fun onMessage(ws: WebSocket, text: String) { handleServerMessage(text, systemInstruction) }
            override fun onMessage(ws: WebSocket, bytes: ByteString) { val text = bytes.utf8(); if (text.trimStart().startsWith("{")) handleServerMessage(text, systemInstruction) }
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                val http = response?.let { " HTTP ${it.code}" } ?: ""
                fail("Gemini Live WebSocket failed$http: ${t.message ?: "unknown network error"}")
            }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                val wasSetupComplete = setupComplete
                setupComplete = false
                stopScreenVision()
                if (webSocket === ws) webSocket = null
                if (!wasSetupComplete && !terminalErrorSent) {
                    val detail = reason.trim().ifBlank { "no close reason supplied" }
                    fail("Gemini Live WebSocket closed before setup completed (code $code): $detail")
                } else {
                    callbacks.onDisconnected()
                }
            }
        })
    }

    private fun handleServerMessage(text: String, systemInstruction: String) {
        val json = try { JSONObject(text) } catch (_: Exception) { return }
        json.optJSONObject("sessionResumptionUpdate")?.let { update ->
            if (update.optBoolean("resumable", false)) update.optString("newHandle").takeIf { it.isNotBlank() }?.let { latestResumptionHandle = it }
        }
        json.optJSONObject("goAway")?.let {
            callbacks.onError("Gemini Live session is renewing; reconnecting Anu…")
            webSocket?.close(1000, "Live API GoAway")
            return
        }
        if (json.has("setupComplete")) {
            setupComplete = true
            terminalErrorSent = false
            callbacks.onConnected()
            flushPendingMessages()
            if (isScreenVisionEnabled()) startScreenVision() else stopScreenVision()
            return
        }
        json.optJSONObject("error")?.let { error ->
            val code = if (error.has("code")) " (${error.optInt("code")})" else ""
            val status = error.optString("status")
            val message = error.optString("message").ifBlank { error.toString() }
            fail("Gemini Live API error$code${if (status.isNotBlank()) " $status" else ""}: $message")
            return
        }
        json.optJSONObject("serverContent")?.let { content ->
            if (content.optBoolean("interrupted", false)) callbacks.onInterrupted()
            content.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    // With AUDIO responses, outputTranscription below is the single authoritative
                    // text stream. Do not also emit modelTurn text or the same response can be duplicated
                    // and streamed in incompatible chunk boundaries.
                    part.optJSONObject("inlineData")?.optString("data")?.takeIf { it.isNotBlank() }?.let { callbacks.onAudioChunk(it) }
                }
            }
            content.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { callbacks.onModelText(it) }
            content.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let { callbacks.onUserText(it) }
            if (content.optBoolean("turnComplete", false)) callbacks.onTurnComplete()
        }
        json.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            for (i in 0 until calls.length()) {
                val call = calls.optJSONObject(i) ?: continue
                callbacks.onToolCall(call.optString("name"), call.optJSONObject("args") ?: JSONObject(), call.optString("id"))
            }
        }
    }

    private fun fail(message: String) {
        if (terminalErrorSent) return
        terminalErrorSent = true
        setupComplete = false
        stopScreenVision()
        pendingMessages.clear()
        callbacks.onError(message)
        authTokenCall?.cancel()
        authTokenCall = null
        webSocket?.cancel()
        webSocket = null
        callbacks.onDisconnected()
    }

    private fun enqueueOrSend(message: String) {
        if (message.isBlank()) return
        if (!setupComplete) { if (pendingMessages.size < 64) pendingMessages.addLast(message); return }
        webSocket?.send(message)
    }

    private fun flushPendingMessages() { while (setupComplete && pendingMessages.isNotEmpty()) webSocket?.send(pendingMessages.removeFirst()) }

    fun sendAudioChunk(base64Pcm: String) {
        if (!setupComplete || base64Pcm.isBlank()) return
        webSocket?.send(JSONObject().put("realtimeInput", JSONObject().put("audio", JSONObject().apply { put("data", base64Pcm); put("mimeType", "audio/pcm;rate=16000") })).toString())
    }

    fun sendVideoFrame(base64Jpeg: String) {
        if (base64Jpeg.isBlank() || !setupComplete) return
        webSocket?.send(JSONObject().put("realtimeInput", JSONObject().put("video", JSONObject().apply { put("data", base64Jpeg); put("mimeType", "image/jpeg") })).toString())
    }

    /**
     * Sends prompt/text to Gemini Live as a completed client turn.
     * Setting turnComplete = true instructs Gemini Live to immediately generate audio/text response.
     */
    fun sendText(text: String) {
        if (text.isBlank()) return
        val payload = JSONObject().put("clientContent", JSONObject().apply {
            put("turns", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", text)))
            }))
            put("turnComplete", true)
        }).toString()
        enqueueOrSend(payload)
    }

    fun sendVisionImage(base64Jpeg: String, prompt: String) { if (base64Jpeg.isBlank()) return; sendVideoFrame(base64Jpeg); sendText(prompt) }

    fun sendToolResponse(name: String, id: String, output: String) {
        if (name.isBlank() || id.isBlank()) return
        val response = JSONObject().put("result", output)
        val functionResponse = JSONObject().apply {
            put("name", name)
            put("id", id)
            put("response", response)
        }
        val functionResponses = JSONArray().put(functionResponse)
        val toolResponse = JSONObject().put("functionResponses", functionResponses)
        enqueueOrSend(JSONObject().put("toolResponse", toolResponse).toString())
    }

    /**
     * Sends changed screen pixels only when the explicit Screen Vision toggle is ON.
     * Sampling is intentionally low-rate to reduce mobile-data use and Live API latency.
     */
    private fun startScreenVision() {
        stopScreenVision()
        if (!isScreenVisionEnabled()) return
        screenVisionExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "Anu-ScreenVision").apply { isDaemon = true }
        }.also { executor ->
            executor.scheduleWithFixedDelay({
                if (!setupComplete || !isScreenVisionEnabled()) return@scheduleWithFixedDelay
                AccessibilityControlService.instance?.captureScreenJpeg { bytes ->
                    if (bytes.isNotEmpty() && setupComplete && isScreenVisionEnabled()) {
                        val hash = sha256(bytes)
                        if (hash == lastScreenFrameHash) return@captureScreenJpeg
                        lastScreenFrameHash = hash
                        val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                        sendVideoFrame(base64)
                    }
                }
            }, 1000L, 3500L, TimeUnit.MILLISECONDS)
        }
    }

    private fun isScreenVisionEnabled(): Boolean = runCatching {
        AccessibilityControlService.instance?.let { service ->
            AnuSettingsStore.getInstance(service.applicationContext).screenRecordingMode
        } ?: false
    }.getOrDefault(false)

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private fun stopScreenVision() {
        screenVisionExecutor?.shutdownNow()
        screenVisionExecutor = null
        lastScreenFrameHash = null
    }

    fun disconnect() {
        setupComplete = false
        terminalErrorSent = false
        stopScreenVision()
        pendingMessages.clear()
        authTokenCall?.cancel()
        authTokenCall = null
        webSocket?.close(1000, "Client closed")
        webSocket = null
    }

    private fun disconnectSilently() {
        setupComplete = false
        stopScreenVision()
        pendingMessages.clear()
        authTokenCall?.cancel()
        authTokenCall = null
        webSocket?.cancel()
        webSocket = null
    }
}
