package com.anu

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/**
 * Speaks Anu's chat replies aloud cleanly without opening continuous microphone capture.
 * Uses Gemini TTS (matching Anu's selected voice) and falls back to Android TextToSpeech on failure.
 */
object AnuSpeechHelper {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var speechJob: Job? = null

    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking

    fun speak(context: Context, rawText: String, forceSpeak: Boolean = false) {
        val appCtx = context.applicationContext
        val store = AnuSettingsStore.getInstance(appCtx)
        if (!forceSpeak && !store.chatVoiceReplyEnabled) return

        val clean = cleanSpeechText(rawText)
        if (clean.isBlank()) return

        stop()

        val apiKey = store.customGeminiKey.trim()
        val voice = store.selectedVoiceSpeaker.takeIf { it.isNotBlank() } ?: "Kore"
        val rate = store.ttsSpeechRate
        val pitch = store.ttsSpeechPitch
        val chunks = chunkSpeechText(clean, maxChunkLen = 320).take(20)
        val hasOlChiki = clean.any { it in '\u1C50'..'\u1C7F' }

        speechJob = scope.launch {
            var delegatedToSystemTts = false
            _isSpeaking.value = true
            try {
                if (apiKey.isNotBlank() && !hasOlChiki) {
                    var failed = false
                    for (chunk in chunks) {
                        if (!isActive) return@launch
                        val err = GeminiVoicePreview.speakAndAwait(
                            apiKey = apiKey,
                            voiceName = voice,
                            phrase = chunk,
                            context = appCtx,
                            speed = rate,
                            pitch = pitch
                        )
                        if (err != null) {
                            failed = true
                            break
                        }
                    }
                    if (!failed) return@launch
                }

                if (isActive) {
                    delegatedToSystemTts = speakWithAndroidTts(appCtx, chunks.joinToString(" "))
                }
            } finally {
                if (!delegatedToSystemTts) {
                    _isSpeaking.value = false
                }
            }
        }
    }

    fun stop() {
        speechJob?.cancel()
        speechJob = null
        GeminiVoicePreview.stop()
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    private fun speakWithAndroidTts(context: Context, text: String): Boolean {
        val clean = text.take(1200).trim()
        if (clean.isBlank()) return false
        ensureTtsInitialized(context)
        val engine = tts ?: return false
        if (!ttsReady) return false

        val targetLocale = when {
            clean.any { it in '\u0B00'..'\u0B7F' } -> Locale("or", "IN")
            clean.any { it in '\u0900'..'\u097F' } -> Locale("hi", "IN")
            else -> Locale("en", "IN")
        }
        runCatching {
            val store = AnuSettingsStore.getInstance(context)
            engine.setSpeechRate(store.ttsSpeechRate.coerceIn(0.6f, 2.0f))
            engine.setPitch(store.ttsSpeechPitch.coerceIn(0.6f, 1.6f))
            val langRes = engine.isLanguageAvailable(targetLocale)
            if (langRes >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = targetLocale
            } else {
                engine.language = Locale.ENGLISH
            }
        }
        val params = Bundle()
        val res = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, "anu_${UUID.randomUUID()}")
        return res == TextToSpeech.SUCCESS
    }

    private fun ensureTtsInitialized(context: Context) {
        if (tts != null) return
        synchronized(this) {
            if (tts != null) return
            val latch = java.util.concurrent.CountDownLatch(1)
            tts = TextToSpeech(context) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                latch.countDown()
            }.apply {
                setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { _isSpeaking.value = false }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { _isSpeaking.value = false }
                })
            }
            runCatching { latch.await(2, java.util.concurrent.TimeUnit.SECONDS) }
        }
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
