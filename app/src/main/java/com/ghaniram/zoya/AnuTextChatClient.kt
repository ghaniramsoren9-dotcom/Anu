package com.ghaniram.zoya

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Text-only Gemini client for the silent Chat tab.
 * Never activates the microphone or audio playback while still supporting tool execution and context.
 */
object AnuTextChatClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val textModels = listOf("gemini-2.5-flash", "gemini-flash-latest", "gemini-2.5-pro")

    fun generateReply(
        apiKey: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        latestUserPrompt: String,
        tools: JSONArray,
        executeTool: (name: String, args: JSONObject) -> String
    ): Result<String> = runCatching {
        if (apiKey.isBlank()) error("Gemini API key is missing. Please add your key in Settings -> Personal.")

        val contents = JSONArray()
        history.takeLast(24).forEach { msg ->
            val role = if (msg.role == ChatRole.USER) "user" else "model"
            val text = msg.text.trim()
            if (text.isNotBlank()) {
                contents.put(
                    JSONObject()
                        .put("role", role)
                        .put("parts", JSONArray().put(JSONObject().put("text", text)))
                )
            }
        }
        // Ensure latest user prompt is the final user turn
        val lastIsSamePrompt = history.lastOrNull()?.let {
            it.role == ChatRole.USER && it.text.trim() == latestUserPrompt.trim()
        } == true
        if (!lastIsSamePrompt) {
            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", latestUserPrompt)))
            )
        }

        val restTools = if (tools.length() > 0) {
            JSONArray().put(JSONObject().put("functionDeclarations", tools))
        } else {
            null
        }

        var toolSteps = 0
        while (toolSteps < 4) {
            val responseJson = callWithFallbackModel(apiKey, systemInstruction, contents, restTools)
            val candidateContent = responseJson.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?: error("Gemini returned an empty response.")
            val parts = candidateContent.optJSONArray("parts") ?: JSONArray()

            val functionCalls = mutableListOf<JSONObject>()
            val textParts = mutableListOf<String>()
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                p.optJSONObject("functionCall")?.let { functionCalls.add(it) }
                p.optString("text").takeIf { it.isNotBlank() }?.let { textParts.add(it) }
            }

            if (functionCalls.isEmpty()) {
                val finalReply = textParts.joinToString("").trim()
                if (finalReply.isBlank()) error("Gemini returned no text response.")
                return@runCatching finalReply
            }

            // Append model functionCall turn and user functionResponse turn
            contents.put(candidateContent)
            val responseParts = JSONArray()
            for (fc in functionCalls) {
                val name = fc.optString("name")
                val args = fc.optJSONObject("args") ?: JSONObject()
                val resultStr = runCatching { executeTool(name, args) }
                    .getOrElse { "Tool $name failed: ${it.message ?: "unknown error"}" }
                responseParts.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject()
                            .put("name", name)
                            .put("response", JSONObject().put("result", resultStr))
                    )
                )
            }
            contents.put(JSONObject().put("role", "user").put("parts", responseParts))
            toolSteps++
        }

        error("Reached tool call limit without a final response.")
    }

    private fun callWithFallbackModel(
        apiKey: String,
        systemInstruction: String,
        contents: JSONArray,
        tools: JSONArray?
    ): JSONObject {
        var lastError: Throwable? = null
        for (model in textModels) {
            val body = JSONObject().apply {
                if (systemInstruction.isNotBlank()) {
                    put(
                        "systemInstruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                    )
                }
                put("contents", contents)
                if (tools != null) put("tools", tools)
                put("generationConfig", JSONObject().put("temperature", 0.5))
            }
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .addHeader("x-goog-api-key", apiKey)
                .addHeader("Content-Type", "application/json")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val result = runCatching {
                http.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val msg = runCatching {
                            JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
                        }.getOrNull()?.ifBlank { raw.take(180) } ?: "HTTP ${response.code}"
                        error("HTTP ${response.code}: $msg")
                    }
                    JSONObject(raw)
                }
            }
            if (result.isSuccess) return result.getOrThrow()
            lastError = result.exceptionOrNull()
        }
        throw lastError ?: IllegalStateException("All Gemini text models failed.")
    }
}
