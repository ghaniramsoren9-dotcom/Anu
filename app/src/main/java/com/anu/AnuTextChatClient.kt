package com.anu

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Text-only Gemini REST client for Chat & Home text prompts.
 * Uses current Gemini 3.8 Flash + resilient model fallback and dynamic `/v1beta/models` discovery
 * without opening microphone capture.
 */
object AnuTextChatClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val primaryTextModels = listOf(
        "gemini-3.8-flash",
        "gemini-3-flash-preview",
        "gemini-flash-latest",
        "gemini-3.1-flash-lite-preview",
        "gemini-2.5-flash"
    )

    @Volatile
    private var cachedDiscoveredModels: List<String> = emptyList()

    @Volatile
    private var lastWorkingModel: String? = null

    /** Fast lightweight text generation without chat history or tool schemas (used by Live Translator & Study Studio). */
    fun translateQuick(
        apiKey: String,
        sourceLang: String,
        targetLang: String,
        text: String,
        scriptHint: String = ""
    ): Result<String> = generateRawPrompt(
        apiKey = apiKey,
        systemInstruction = buildString {
            append("You are an expert, fast real-time bilingual interpreter. ")
            if (sourceLang.equals("Auto", ignoreCase = true)) {
                append("Automatically detect the input language and translate accurately, naturally, and expressively into $targetLang. ")
            } else {
                append("Translate accurately and naturally from $sourceLang into $targetLang. ")
            }
            if (targetLang.equals("Santali", ignoreCase = true)) {
                append(if (scriptHint == "Roman") "Write Santali cleanly in Roman/Latin script. " else "Write Santali cleanly in Ol Chiki (ᱥᱟᱱᱛᱟᱲᱤ) script, or if unclear include clear natural phrasing. ")
            }
            append("Preserve tone and meaning. Output ONLY the translated text with no quotes or preamble.")
        },
        userPrompt = text.trim(),
        maxOutputTokens = 2048,
        temperature = 0.25
    )

    fun generateRawPrompt(
        apiKey: String,
        systemInstruction: String,
        userPrompt: String,
        maxOutputTokens: Int = 8192,
        temperature: Double = 0.72,
        responseMimeType: String? = null
    ): Result<String> = runCatching {
        if (apiKey.isBlank()) error("Gemini API key is missing. Add it in Settings -> Personal.")
        val clean = userPrompt.trim()
        if (clean.isBlank()) error("Input text is empty.")
        val contents = JSONArray().put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", clean)))
        )
        val responseJson = callWithFallbackModel(
            apiKey = apiKey,
            systemInstruction = systemInstruction,
            contents = contents,
            tools = null,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            responseMimeType = responseMimeType
        )
        val parts = responseJson.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: error("Gemini returned an empty response.")
        val out = buildString {
            for (i in 0 until parts.length()) {
                val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                if (t.isNotBlank()) {
                    if (isNotEmpty()) append("\n\n")
                    append(t)
                }
            }
        }.trim()
        if (out.isBlank()) error("Gemini returned empty output.")
        out
    }

    fun generateReply(
        apiKey: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        latestUserPrompt: String,
        tools: JSONArray,
        executeTool: (name: String, args: JSONObject) -> String
    ): Result<String> = runCatching {
        if (apiKey.isBlank()) error("Gemini API key is missing. Please add your key in Settings -> Personal.")

        val liveClockInstruction = buildString {
            append("LIVE SYSTEM CLOCK (India Standard Time — Asia/Kolkata, UTC+05:30): ")
            append(AnuTimeHelper.nowIstFormatted())
            append("\nAlways state current time and date strictly in Indian Standard Time (IST / Asia/Kolkata, 12-hour AM/PM), matching this clock. Never report UTC time.\n\n")
            append(systemInstruction)
        }
        val contents = buildNormalizedContents(history, latestUserPrompt)
        val restTools = if (tools.length() > 0) {
            JSONArray().put(JSONObject().put("functionDeclarations", tools))
        } else {
            null
        }

        var toolSteps = 0
        while (toolSteps < 4) {
            val responseJson = callWithFallbackModel(apiKey, liveClockInstruction, contents, restTools)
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
                val finalReply = textParts.joinToString("\n\n").trim()
                if (finalReply.isBlank()) error("Gemini returned no text response.")
                return@runCatching finalReply
            }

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

    private fun buildNormalizedContents(history: List<ChatMessage>, latestUserPrompt: String): JSONArray {
        val merged = mutableListOf<Pair<String, String>>()
        for (msg in history.takeLast(24)) {
            val text = msg.text.trim()
            if (text.isBlank()) continue
            if (msg.role == ChatRole.ANU && text.startsWith("Could not reply right now: HTTP")) continue
            val role = if (msg.role == ChatRole.USER) "user" else "model"
            if (merged.isEmpty() && role == "model") continue
            if (merged.isNotEmpty() && merged.last().first == role) {
                val prev = merged.removeAt(merged.lastIndex)
                merged.add(role to "${prev.second}\n\n$text")
            } else {
                merged.add(role to text)
            }
        }
        val cleanPrompt = latestUserPrompt.trim()
        if (cleanPrompt.isNotBlank()) {
            val last = merged.lastOrNull()
            if (last == null || last.first != "user") {
                merged.add("user" to cleanPrompt)
            } else if (!last.second.endsWith(cleanPrompt)) {
                merged[merged.lastIndex] = "user" to "${last.second}\n\n$cleanPrompt"
            }
        }
        val contents = JSONArray()
        for ((role, text) in merged) {
            contents.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", text)))
            )
        }
        return contents
    }

    private fun callWithFallbackModel(
        apiKey: String,
        systemInstruction: String,
        contents: JSONArray,
        tools: JSONArray?,
        maxOutputTokens: Int = 8192,
        temperature: Double = 0.72,
        responseMimeType: String? = null
    ): JSONObject {
        val candidatePool = buildList {
            lastWorkingModel?.let { add(it) }
            addAll(cachedDiscoveredModels)
            addAll(primaryTextModels)
        }.distinct()
        var lastError: Throwable? = null

        for (model in candidatePool) {
            val result = callGenerateContent(model, apiKey, systemInstruction, contents, tools, maxOutputTokens, temperature, responseMimeType)
            if (result.isSuccess) {
                lastWorkingModel = model
                return result.getOrThrow()
            }
            lastError = result.exceptionOrNull()

            // If tool schema causes HTTP 400 on a fallback model, retry cleanly without tools.
            val msg = lastError?.message.orEmpty()
            if (tools != null && msg.startsWith("HTTP 400:") && (msg.contains("function", true) || msg.contains("tool", true) || msg.contains("schema", true))) {
                val noToolRes = callGenerateContent(model, apiKey, systemInstruction, contents, null, maxOutputTokens, temperature, responseMimeType)
                if (noToolRes.isSuccess) {
                    lastWorkingModel = model
                    return noToolRes.getOrThrow()
                }
            }
        }

        // If static candidates failed (e.g. 404 retired IDs), dynamically query `/v1beta/models`.
        val discovered = discoverGenerateContentModels(apiKey).filterNot { it in candidatePool }
        if (discovered.isNotEmpty()) {
            cachedDiscoveredModels = discovered
            for (model in discovered.take(4)) {
                val result = callGenerateContent(model, apiKey, systemInstruction, contents, tools, maxOutputTokens, temperature, responseMimeType)
                if (result.isSuccess) {
                    lastWorkingModel = model
                    return result.getOrThrow()
                }
                lastError = result.exceptionOrNull()
            }
        }

        throw lastError ?: IllegalStateException("All Gemini text models failed.")
    }

    private fun callGenerateContent(
        model: String,
        apiKey: String,
        systemInstruction: String,
        contents: JSONArray,
        tools: JSONArray?,
        maxOutputTokens: Int = 8192,
        temperature: Double = 0.72,
        responseMimeType: String? = null
    ): Result<JSONObject> = runCatching {
        val body = JSONObject().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                )
            }
            put("contents", contents)
            if (tools != null) put("tools", tools)
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", temperature)
                    put("maxOutputTokens", maxOutputTokens)
                    if (!responseMimeType.isNullOrBlank()) {
                        put("responseMimeType", responseMimeType)
                    }
                }
            )
        }
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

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

    private fun discoverGenerateContentModels(apiKey: String): List<String> = runCatching {
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching emptyList()
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("models") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val fullName = m.optString("name") // e.g. "models/gemini-3.8-flash"
                    val id = fullName.removePrefix("models/").trim()
                    if (!id.startsWith("gemini-")) continue
                    if (id.contains("tts") || id.contains("image") || id.contains("embedding") || id.contains("aqa") || id.contains("live")) continue
                    val methods = m.optJSONArray("supportedGenerationMethods") ?: continue
                    val supportsGenerate = (0 until methods.length()).any { methods.optString(it) == "generateContent" }
                    if (supportsGenerate) add(id)
                }
            }.sortedByDescending { id ->
                when {
                    id == "gemini-3.8-flash" -> 100
                    id.startsWith("gemini-3.8") -> 95
                    id.startsWith("gemini-3") && id.contains("flash") -> 90
                    id.startsWith("gemini-3") -> 80
                    id.contains("flash-latest") -> 75
                    id.contains("flash") -> 70
                    else -> 50
                }
            }
        }
    }.getOrDefault(emptyList())
}
