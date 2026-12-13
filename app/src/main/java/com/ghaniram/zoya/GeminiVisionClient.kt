package com.ghaniram.zoya

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** One-shot multimodal client used by whiteboard, image and attachment analysis. */
class GeminiVisionClient(private val apiKey: String) {
    interface Callback {
        fun onSuccess(text: String)
        fun onError(message: String)
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val visionModels = listOf(
        "gemini-3.8-flash",
        "gemini-3-flash-preview",
        "gemini-flash-latest",
        "gemini-3.1-flash-lite-preview",
        "gemini-2.5-flash"
    )

    fun analyze(jpegBytes: ByteArray, instruction: String, callback: Callback) = analyze(jpegBytes, "image/jpeg", instruction, callback)

    fun analyze(bytes: ByteArray, mimeType: String, instruction: String, callback: Callback) {
        if (apiKey.isBlank()) { callback.onError("Gemini API key is missing. Please add your key in Anu Settings -> Personal."); return }
        if (bytes.isEmpty()) { callback.onError("Attachment data is empty."); return }
        executeWithModel(bytes, mimeType.ifBlank { "application/octet-stream" }, instruction, 0, callback)
    }

    private fun executeWithModel(bytes: ByteArray, mimeType: String, instruction: String, modelIndex: Int, callback: Callback) {
        if (modelIndex >= visionModels.size) { callback.onError("All Gemini multimodal models failed to respond."); return }
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", instruction)).put(JSONObject().put("inlineData", JSONObject().apply {
                    put("mimeType", mimeType); put("data", encoded)
                })))
            }))
            put("generationConfig", JSONObject().apply { put("temperature", 0.2) })
        }
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/${visionModels[modelIndex]}:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                if (modelIndex + 1 < visionModels.size) executeWithModel(bytes, mimeType, instruction, modelIndex + 1, callback)
                else callback.onError("Multimodal network error: ${e.message ?: "unknown error"}")
            }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use {
                    val raw = it.body?.string().orEmpty()
                    if (!it.isSuccessful) {
                        if ((it.code == 400 || it.code == 404 || it.code == 429 || it.code == 503) && modelIndex + 1 < visionModels.size) { executeWithModel(bytes, mimeType, instruction, modelIndex + 1, callback); return }
                        callback.onError("Gemini API error HTTP ${it.code}: ${extractError(raw)}"); return
                    }
                    runCatching {
                        val parts = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                        buildString { if (parts != null) for (i in 0 until parts.length()) parts.optJSONObject(i)?.optString("text")?.takeIf { it.isNotBlank() }?.let(::append) }.trim()
                    }.onSuccess { text -> if (text.isBlank()) callback.onError("Gemini returned no text result.") else callback.onSuccess(text) }
                        .onFailure { callback.onError("Invalid Gemini response: ${it.message ?: "parse error"}") }
                }
            }
        })
    }

    private fun extractError(raw: String): String = runCatching { JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty() }.getOrNull()?.takeIf { it.isNotBlank() } ?: "unknown error"
}
