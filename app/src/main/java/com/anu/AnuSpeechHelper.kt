package com.anu

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Speaks Anu's Chat, Translator, and Study Whiteboard explanations aloud strictly via
 * Gemini's native neural TTS voice (selected by user in Voice Settings), with pipelined
 * sentence pre-fetching so multi-sentence speech plays smoothly with zero Android TTS fallback.
 */
object AnuSpeechHelper {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var speechJob: Job? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking

    fun speak(context: Context, rawText: String, forceSpeak: Boolean = false) {
        val appCtx = context.applicationContext
        val store = AnuSettingsStore.getInstance(appCtx)
        if (!forceSpeak && !store.chatVoiceReplyEnabled) return

        val clean = cleanSpeechText(rawText)
        if (clean.isBlank()) return

        val apiKey = store.customGeminiKey.trim()
        if (apiKey.isBlank()) return

        stop()

        val voice = store.selectedVoiceSpeaker.takeIf { it.isNotBlank() } ?: "Kore"
        val rate = store.ttsSpeechRate
        val pitch = store.ttsSpeechPitch
        val chunks = chunkSpeechText(clean, maxChunkLen = 300).take(24)

        speechJob = scope.launch {
            _isSpeaking.value = true
            try {
                // Pre-synthesize the next chunk in parallel while current chunk plays
                var nextPrefetch = if (chunks.size > 1) {
                    async { GeminiVoicePreview.ensureSynthesized(appCtx, apiKey, voice, chunks[1]) }
                } else null

                for (i in chunks.indices) {
                    if (!isActive) return@launch
                    val chunk = chunks[i]
                    if (i + 1 < chunks.size && nextPrefetch == null) {
                        nextPrefetch = async { GeminiVoicePreview.ensureSynthesized(appCtx, apiKey, voice, chunks[i + 1]) }
                    }
                    val err = GeminiVoicePreview.speakAndAwait(
                        apiKey = apiKey,
                        voiceName = voice,
                        phrase = chunk,
                        context = appCtx,
                        speed = rate,
                        pitch = pitch
                    )
                    if (err != null) break
                    if (i + 2 < chunks.size) {
                        val lookahead = chunks[i + 2]
                        nextPrefetch = async { GeminiVoicePreview.ensureSynthesized(appCtx, apiKey, voice, lookahead) }
                    } else {
                        nextPrefetch = null
                    }
                }
            } finally {
                _isSpeaking.value = false
            }
        }
    }

    fun stop() {
        speechJob?.cancel()
        speechJob = null
        GeminiVoicePreview.stop()
        _isSpeaking.value = false
    }

    private fun cleanSpeechText(raw: String): String {
        return raw
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[*_`#>~]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun chunkSpeechText(text: String, maxChunkLen: Int): List<String> {
        if (text.length <= maxChunkLen) return listOf(text)
        val sentences = text.split(Regex("(?<=[।.!?\\n])\\s+"))
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (sentence in sentences) {
            val trimmed = sentence.trim()
            if (trimmed.isBlank()) continue
            if (current.isNotEmpty() && current.length + trimmed.length + 1 > maxChunkLen) {
                chunks.add(current.toString().trim())
                current.clear()
            }
            if (trimmed.length > maxChunkLen) {
                if (current.isNotEmpty()) {
                    chunks.add(current.toString().trim())
                    current.clear()
                }
                var idx = 0
                while (idx < trimmed.length) {
                    val end = (idx + maxChunkLen).coerceAtMost(trimmed.length)
                    chunks.add(trimmed.substring(idx, end).trim())
                    idx = end
                }
            } else {
                if (current.isNotEmpty()) current.append(' ')
                current.append(trimmed)
            }
        }
        if (current.isNotEmpty()) chunks.add(current.toString().trim())
        return chunks.ifEmpty { listOf(text.take(maxChunkLen)) }
    }
}
