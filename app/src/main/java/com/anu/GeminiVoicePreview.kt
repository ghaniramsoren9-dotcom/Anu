package com.anu

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Build
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Pure Gemini Native Audio TTS engine with zero Android TTS fallback.
 * - Persistent disk + RAM cache so prefetched voices play instantly
 * - Concurrent pre-synthesis for smooth multi-chunk speech
 * - PlaybackParams speed & pitch adjustment on AudioTrack
 */
object GeminiVoicePreview {
    private const val TAG = "GeminiVoicePreview"
    private val MODELS = listOf(
        "gemini-2.5-flash-preview-tts",
        "gemini-3.1-flash-tts-preview"
    )
    private const val DEFAULT_PHRASE = "Hi, I'm Anu."

    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val cache = ConcurrentHashMap<String, ByteArray>()
    private val prefetchScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val prefetchSemaphore = Semaphore(3)
    private var prefetchJob: Job? = null

    @Volatile private var currentTrack: AudioTrack? = null
    @Volatile private var activeCall: Call? = null
    @Volatile private var diskCacheDir: File? = null

    fun init(context: Context) {
        if (diskCacheDir == null) {
            diskCacheDir = File(context.applicationContext.cacheDir, "voice_previews").apply { mkdirs() }
        }
    }

    fun stop() {
        runCatching { activeCall?.cancel() }
        activeCall = null
        runCatching {
            currentTrack?.pause()
            currentTrack?.stop()
            currentTrack?.release()
        }
        currentTrack = null
    }

    fun clearCache() {
        cache.clear()
        runCatching { diskCacheDir?.listFiles()?.forEach { it.delete() } }
    }

    private fun cacheFile(key: String): File? {
        val dir = diskCacheDir ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(28)
        return File(dir, "$digest.pcm")
    }

    private fun getCachedPcm(key: String): ByteArray? {
        cache[key]?.takeIf { it.isNotEmpty() }?.let { return it }
        val disk = runCatching { cacheFile(key)?.takeIf { it.exists() && it.length() > 100 }?.readBytes() }.getOrNull()
        if (disk != null && disk.isNotEmpty()) {
            cache[key] = disk
            return disk
        }
        return null
    }

    private fun putCachedPcm(key: String, pcm: ByteArray) {
        if (pcm.isEmpty()) return
        cache[key] = pcm
        if (cache.size > 60) {
            val first = cache.keys.firstOrNull()
            if (first != null) cache.remove(first)
        }
        runCatching { cacheFile(key)?.writeBytes(pcm) }
    }

    /** Synthesizes and caches a phrase ahead of time without playing it yet (used for zero-gap next sentence). */
    suspend fun ensureSynthesized(
        context: Context?,
        apiKey: String,
        voiceName: String,
        phrase: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalStateException("Missing API key."))
        context?.let { init(it) }
        val key = "$voiceName|$phrase"
        getCachedPcm(key)?.let { return@withContext Result.success(it) }

        var lastError: String? = null
        for (attempt in 0..1) {
            for (model in MODELS) {
                val res = fetchPcm(apiKey, model, voiceName, phrase, registerActiveCall = false)
                if (res.isSuccess) {
                    val pcm = res.getOrNull()!!
                    if (pcm.isNotEmpty()) {
                        putCachedPcm(key, pcm)
                        return@withContext Result.success(pcm)
                    }
                } else {
                    lastError = res.exceptionOrNull()?.message ?: "Unknown error"
                }
            }
            if (attempt == 0) delay(250L)
        }
        Result.failure(IllegalStateException(lastError ?: "Gemini TTS failed."))
    }

    /** Background-warms a batch of voice samples so tapping Play is instantaneous. */
    fun prefetchVoices(
        context: Context,
        apiKey: String,
        voiceNames: List<String>,
        phrase: String = DEFAULT_PHRASE
    ) {
        if (apiKey.isBlank()) return
        init(context)
        prefetchJob?.cancel()
        prefetchJob = prefetchScope.launch {
            voiceNames.distinct().take(12).forEach { voice ->
                launch {
                    prefetchSemaphore.withPermit {
                        val key = "$voice|$phrase"
                        if (getCachedPcm(key) == null) {
                            for (model in MODELS) {
                                val res = fetchPcm(apiKey, model, voice, phrase, registerActiveCall = false)
                                val pcm = res.getOrNull()
                                if (pcm != null && pcm.isNotEmpty()) {
                                    putCachedPcm(key, pcm)
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun playPreview(
        apiKey: String,
        voiceName: String,
        phrase: String = DEFAULT_PHRASE,
        context: Context? = null,
        speed: Float = 1.0f,
        pitch: Float = 1.0f
    ): String? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext "Add your Gemini API key in Settings → Personal first."
        }
        context?.let { init(it) }
        stop()

        val cacheKey = "$voiceName|$phrase"
        val cached = getCachedPcm(cacheKey)
        if (cached != null) {
            playPcm(cached, speed, pitch)
            return@withContext null
        }

        var lastError: String? = null
        for (model in MODELS) {
            val result = fetchPcm(apiKey, model, voiceName, phrase, registerActiveCall = true)
            if (result.isSuccess) {
                val pcm = result.getOrNull()!!
                putCachedPcm(cacheKey, pcm)
                playPcm(pcm, speed, pitch)
                return@withContext null
            }
            lastError = result.exceptionOrNull()?.message ?: "Unknown error"
            Log.w(TAG, "Model $model failed: $lastError")
        }
        lastError ?: "Voice preview failed. Check API key and internet."
    }

    /** Synthesizes [phrase] with Gemini TTS and suspends until PCM playback drains. */
    suspend fun speakAndAwait(
        apiKey: String,
        voiceName: String,
        phrase: String,
        context: Context? = null,
        speed: Float = 1.0f,
        pitch: Float = 1.0f
    ): String? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext "Missing API key."
        context?.let { init(it) }
        stop()

        val cacheKey = "$voiceName|$phrase"
        var pcm = getCachedPcm(cacheKey)
        if (pcm == null || pcm.isEmpty()) {
            var lastError: String? = null
            for (attempt in 0..1) {
                for (model in MODELS) {
                    val result = fetchPcm(apiKey, model, voiceName, phrase, registerActiveCall = true)
                    if (result.isSuccess) {
                        pcm = result.getOrNull()
                        if (pcm != null && pcm.isNotEmpty()) {
                            putCachedPcm(cacheKey, pcm!!)
                            break
                        }
                    } else {
                        lastError = result.exceptionOrNull()?.message ?: "Unknown error"
                        Log.w(TAG, "Model $model failed: $lastError")
                    }
                }
                if (pcm != null && pcm!!.isNotEmpty()) break
                if (attempt == 0) delay(250L)
            }
            if (pcm == null || pcm!!.isEmpty()) {
                return@withContext lastError ?: "Gemini TTS synthesis failed."
            }
        }

        val safeSpeed = speed.coerceIn(0.6f, 2.0f)
        val durationMs = ((pcm!!.size * 1000L) / 48_000L / safeSpeed).toLong()
        playPcm(pcm!!, safeSpeed, pitch)
        delay((durationMs + 100L).coerceAtLeast(220L))
        null
    }

    private fun fetchPcm(
        apiKey: String,
        model: String,
        voiceName: String,
        phrase: String,
        registerActiveCall: Boolean
    ): Result<ByteArray> {
        return runCatching {
            val body = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(
                    JSONObject().put("text", phrase)
                ))))
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))
                    put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put(
                        "prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName)
                    )))
                })
            }

            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .build()

            val call = client.newCall(request)
            if (registerActiveCall) activeCall = call
            try {
                call.execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val detail = runCatching {
                            JSONObject(raw).optJSONObject("error")?.optString("message")
                        }.getOrNull()
                        error("${resp.code}${if (!detail.isNullOrBlank()) ": $detail" else ""}")
                    }
                    extractPcm(raw) ?: error("No audio data in response")
                }
            } finally {
                if (registerActiveCall && activeCall === call) activeCall = null
            }
        }
    }

    private fun extractPcm(json: String): ByteArray? {
        return runCatching {
            val root = JSONObject(json)
            val parts = root
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                val inline = when {
                    part.has("inlineData") -> part.getJSONObject("inlineData")
                    part.has("inline_data") -> part.getJSONObject("inline_data")
                    else -> null
                } ?: continue
                val data = inline.optString("data")
                if (data.isBlank()) continue
                var bytes = Base64.decode(data, Base64.DEFAULT)
                if (bytes.size > 44 &&
                    bytes[0] == 'R'.code.toByte() &&
                    bytes[1] == 'I'.code.toByte() &&
                    bytes[2] == 'F'.code.toByte() &&
                    bytes[3] == 'F'.code.toByte()
                ) {
                    bytes = bytes.copyOfRange(44, bytes.size)
                }
                if (bytes.isNotEmpty()) return@runCatching bytes
            }
            null
        }.getOrNull()
    }

    private fun playPcm(pcm: ByteArray, speed: Float = 1.0f, pitch: Float = 1.0f) {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size.coerceAtLeast(minBuf))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        currentTrack = track
        track.write(pcm, 0, pcm.size)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && (speed != 1.0f || pitch != 1.0f)) {
            runCatching {
                val params = PlaybackParams()
                    .setSpeed(speed.coerceIn(0.6f, 2.0f))
                    .setPitch(pitch.coerceIn(0.6f, 1.6f))
                track.playbackParams = params
            }
        }
        track.play()
    }
}
