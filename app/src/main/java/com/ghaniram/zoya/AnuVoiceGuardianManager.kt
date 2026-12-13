package com.ghaniram.zoya

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lightweight on-device voiceprint enrollment and verification engine using 16kHz PCM features
 * (fundamental pitch estimate, 3-band spectral energy ratios, ZCR, and crest factor).
 */
object AnuVoiceGuardianManager {
    private const val SAMPLE_RATE = 16000

    data class VoiceFeatures(
        val rms: Float,
        val zcr: Float,
        val pitchHz: Float,
        val lowRatio: Float,
        val midRatio: Float,
        val highRatio: Float,
        val crestFactor: Float
    )

    data class VoiceProfile(
        val id: String,
        val name: String,
        val role: String, // "owner" or "family"
        val features: VoiceFeatures,
        val createdAtMs: Long
    )

    data class VerificationOutcome(
        val authorized: Boolean,
        val matchedName: String?,
        val matchedRole: String?,
        val confidence: Float,
        val threshold: Float,
        val enrolledCount: Int
    )

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val analyzingChunk = AtomicBoolean(false)
    private val liveBufferLock = Any()
    private val liveSamples = ArrayList<Short>(24000)

    @Volatile private var lastLiveAudioAtMs: Long = 0L
    @Volatile private var lastVerifiedAtMs: Long = 0L
    @Volatile private var lastOutcome: VerificationOutcome? = null
    @Volatile private var consecutiveRejects: Int = 0
    @Volatile private var lastAwayLockAtMs: Long = 0L

    fun getEnrolledProfiles(store: AnuSettingsStore): List<VoiceProfile> {
        val raw = store.enrolledVoicesJson
        if (raw.isBlank() || raw == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { "vp_$i" }
                    val name = obj.optString("name").ifBlank { "Owner" }
                    val role = obj.optString("role").ifBlank { "owner" }
                    val features = VoiceFeatures(
                        rms = obj.optDouble("rms", 0.05).toFloat(),
                        zcr = obj.optDouble("zcr", 0.08).toFloat(),
                        pitchHz = obj.optDouble("pitchHz", 145.0).toFloat(),
                        lowRatio = obj.optDouble("lowRatio", 0.45).toFloat(),
                        midRatio = obj.optDouble("midRatio", 0.40).toFloat(),
                        highRatio = obj.optDouble("highRatio", 0.15).toFloat(),
                        crestFactor = obj.optDouble("crestFactor", 4.0).toFloat()
                    )
                    add(VoiceProfile(id, name, role, features, obj.optLong("createdAtMs", 0L)))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveProfile(store: AnuSettingsStore, name: String, role: String, features: VoiceFeatures): VoiceProfile {
        val cleanRole = if (role.equals("family", ignoreCase = true)) "family" else "owner"
        val cleanName = name.trim().ifBlank { if (cleanRole == "owner") store.resolvedUserNameOr("Owner") else "Family member" }
        val profile = VoiceProfile(
            id = "${cleanRole}_${System.currentTimeMillis()}",
            name = cleanName,
            role = cleanRole,
            features = features,
            createdAtMs = System.currentTimeMillis()
        )
        val existing = getEnrolledProfiles(store).filterNot {
            it.role == cleanRole && it.name.equals(cleanName, ignoreCase = true)
        }
        val updated = listOf(profile) + existing
        persistProfiles(store, updated)
        return profile
    }

    fun removeProfile(store: AnuSettingsStore, id: String) {
        val updated = getEnrolledProfiles(store).filterNot { it.id == id }
        persistProfiles(store, updated)
    }

    private fun persistProfiles(store: AnuSettingsStore, profiles: List<VoiceProfile>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("role", p.role)
                put("rms", p.features.rms.toDouble())
                put("zcr", p.features.zcr.toDouble())
                put("pitchHz", p.features.pitchHz.toDouble())
                put("lowRatio", p.features.lowRatio.toDouble())
                put("midRatio", p.features.midRatio.toDouble())
                put("highRatio", p.features.highRatio.toDouble())
                put("crestFactor", p.features.crestFactor.toDouble())
                put("createdAtMs", p.createdAtMs)
            })
        }
        store.enrolledVoicesJson = arr.toString()
    }

    fun recordSampleFeatures(context: Context, durationMs: Long = 2800L): VoiceFeatures? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull() ?: return null

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return null
        }

        val targetSamples = ((durationMs.coerceIn(1200L, 6000L) * SAMPLE_RATE) / 1000L).toInt()
        val captured = ShortArray(targetSamples)
        var offset = 0
        val temp = ShortArray(1024)
        return try {
            recorder.startRecording()
            val deadline = SystemClock.elapsedRealtime() + durationMs + 700L
            while (offset < targetSamples && SystemClock.elapsedRealtime() < deadline) {
                val read = recorder.read(temp, 0, min(temp.size, targetSamples - offset))
                if (read > 0) {
                    System.arraycopy(temp, 0, captured, offset, read)
                    offset += read
                } else {
                    Thread.sleep(15L)
                }
            }
            if (offset < SAMPLE_RATE / 3) null else extractFeatures(captured.copyOf(offset))
        } catch (_: Exception) {
            null
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    fun extractFeatures(pcm16: ShortArray): VoiceFeatures? {
        if (pcm16.size < 1600) return null
        val frameSize = 512 // ~32ms at 16kHz
        val alphaLow = exp(-2.0 * Math.PI * 600.0 / SAMPLE_RATE).toFloat()
        val alphaMid = exp(-2.0 * Math.PI * 2400.0 / SAMPLE_RATE).toFloat()

        var lpLow = 0f
        var lpMid = 0f
        val voicedRms = ArrayList<Float>()
        val voicedZcr = ArrayList<Float>()
        val voicedCrest = ArrayList<Float>()
        val voicedPitches = ArrayList<Float>()
        var sumLowE = 0.0
        var sumMidE = 0.0
        var sumHighE = 0.0

        var start = 0
        while (start + frameSize <= pcm16.size) {
            var sumSq = 0.0
            var peak = 0f
            var crossings = 0
            var prevSign = 0
            for (i in start until start + frameSize) {
                val x = pcm16[i] / 32768f
                sumSq += (x * x)
                val ax = abs(x)
                if (ax > peak) peak = ax
                val sign = if (x >= 0f) 1 else -1
                if (prevSign != 0 && sign != prevSign) crossings++
                prevSign = sign

                lpLow = alphaLow * lpLow + (1f - alphaLow) * x
                lpMid = alphaMid * lpMid + (1f - alphaMid) * x
                val bandMid = lpMid - lpLow
                val bandHigh = x - lpMid
                if (abs(x) > 0.01f) {
                    sumLowE += (lpLow * lpLow)
                    sumMidE += (bandMid * bandMid)
                    sumHighE += (bandHigh * bandHigh)
                }
            }
            val rms = sqrt(sumSq / frameSize).toFloat()
            if (rms >= 0.012f) {
                voicedRms.add(rms)
                voicedZcr.add(crossings.toFloat() / frameSize)
                voicedCrest.add((peak / (rms + 1e-5f)).coerceIn(1f, 15f))
                estimatePitchHz(pcm16, start, frameSize)?.let { voicedPitches.add(it) }
            }
            start += frameSize / 2
        }

        // Require at least ~0.25s of voiced frames so background hum does not pass as a voiceprint
        if (voicedRms.size < 10) return null
        val totalE = (sumLowE + sumMidE + sumHighE).coerceAtLeast(1e-6)
        val sortedPitches = voicedPitches.sorted()
        val medianPitch = if (sortedPitches.isNotEmpty()) sortedPitches[sortedPitches.size / 2] else 145f

        return VoiceFeatures(
            rms = voicedRms.average().toFloat(),
            zcr = voicedZcr.average().toFloat(),
            pitchHz = medianPitch,
            lowRatio = (sumLowE / totalE).toFloat().coerceIn(0f, 1f),
            midRatio = (sumMidE / totalE).toFloat().coerceIn(0f, 1f),
            highRatio = (sumHighE / totalE).toFloat().coerceIn(0f, 1f),
            crestFactor = voicedCrest.average().toFloat()
        )
    }

    private fun estimatePitchHz(pcm: ShortArray, offset: Int, len: Int): Float? {
        val minLag = SAMPLE_RATE / 360 // ~44
        val maxLag = SAMPLE_RATE / 70  // ~228
        if (offset + len > pcm.size || maxLag >= len / 2) return null

        var zeroLag = 0.0
        for (i in 0 until len / 2) {
            val s = pcm[offset + i].toDouble()
            zeroLag += s * s
        }
        if (zeroLag < 1e4) return null

        var bestLag = -1
        var bestCorr = 0.0
        for (lag in minLag..maxLag) {
            var num = 0.0
            var denomB = 0.0
            val count = len - lag
            for (i in 0 until count) {
                val a = pcm[offset + i].toDouble()
                val b = pcm[offset + i + lag].toDouble()
                num += a * b
                denomB += b * b
            }
            val norm = num / sqrt(zeroLag * denomB + 1.0)
            if (norm > bestCorr) {
                bestCorr = norm
                bestLag = lag
            }
        }
        return if (bestLag > 0 && bestCorr >= 0.38) SAMPLE_RATE.toFloat() / bestLag else null
    }

    fun matchScore(sample: VoiceFeatures, target: VoiceProfile): Float {
        val ref = target.features
        val pitchSemitoneDiff = abs(12.0 * ln((sample.pitchHz / ref.pitchHz.coerceAtLeast(40f)).toDouble().coerceIn(0.2, 5.0)) / ln(2.0)).toFloat()
        val pitchSim = exp(-(pitchSemitoneDiff * pitchSemitoneDiff) / 28f)
        val spectralDist = abs(sample.lowRatio - ref.lowRatio) +
            abs(sample.midRatio - ref.midRatio) +
            abs(sample.highRatio - ref.highRatio)
        val spectralSim = (1f - spectralDist * 0.9f).coerceIn(0f, 1f)
        val zcrSim = (1f - abs(sample.zcr - ref.zcr) * 5.5f).coerceIn(0f, 1f)
        val crestSim = (1f - abs(sample.crestFactor - ref.crestFactor) / 6f).coerceIn(0f, 1f)
        return (pitchSim * 0.42f + spectralSim * 0.34f + zcrSim * 0.14f + crestSim * 0.10f).coerceIn(0f, 1f)
    }

    fun strictnessThreshold(strictness: Float): Float =
        (0.42f + strictness.coerceIn(0.10f, 0.90f) * 0.44f).coerceIn(0.46f, 0.84f)

    fun verifyFeatures(context: Context, sample: VoiceFeatures): VerificationOutcome {
        val store = AnuSettingsStore.getInstance(context)
        val profiles = getEnrolledProfiles(store)
        val threshold = strictnessThreshold(store.voiceMatchStrictness)
        if (profiles.isEmpty()) {
            return VerificationOutcome(true, null, null, 1f, threshold, 0)
        }
        val listenMode = store.voiceListenMode
        val eligible = when {
            listenMode.equals("Owner only", ignoreCase = true) ->
                profiles.filter { it.role == "owner" }.ifEmpty { profiles.take(1) }
            else -> profiles
        }
        var bestProfile: VoiceProfile? = null
        var bestScore = 0f
        for (p in eligible) {
            val score = matchScore(sample, p)
            if (score > bestScore) {
                bestScore = score
                bestProfile = p
            }
        }
        val authorized = listenMode.equals("Everyone", ignoreCase = true) || bestScore >= threshold
        return VerificationOutcome(
            authorized = authorized,
            matchedName = bestProfile?.name,
            matchedRole = bestProfile?.role,
            confidence = bestScore,
            threshold = threshold,
            enrolledCount = profiles.size
        )
    }

    fun noteLiveAudioChunk(context: Context, base64Pcm: String) {
        val store = runCatching { AnuSettingsStore.getInstance(context) }.getOrNull() ?: return
        if (!store.voiceGuardianOn) {
            consecutiveRejects = 0
            return
        }
        val profiles = getEnrolledProfiles(store)
        if (profiles.isEmpty() || store.voiceListenMode.equals("Everyone", ignoreCase = true)) {
            consecutiveRejects = 0
            return
        }
        val pcmBytes = runCatching { android.util.Base64.decode(base64Pcm, android.util.Base64.DEFAULT) }.getOrNull()
        if (pcmBytes == null || pcmBytes.size < 2) return
        lastLiveAudioAtMs = SystemClock.elapsedRealtime()

        val readySamples = synchronized(liveBufferLock) {
            val sampleCount = pcmBytes.size / 2
            for (i in 0 until sampleCount) {
                val lo = pcmBytes[i * 2].toInt() and 0xFF
                val hi = pcmBytes[i * 2 + 1].toInt()
                liveSamples.add(((hi shl 8) or lo).toShort())
            }
            if (liveSamples.size > 24000) {
                liveSamples.subList(0, liveSamples.size - 24000).clear()
            }
            if (liveSamples.size >= 16000 && analyzingChunk.compareAndSet(false, true)) {
                val snap = ShortArray(liveSamples.size) { liveSamples[it] }
                if (liveSamples.size > 4800) {
                    liveSamples.subList(0, liveSamples.size - 4800).clear()
                }
                snap
            } else {
                null
            }
        } ?: return

        scope.launch {
            try {
                val features = extractFeatures(readySamples) ?: return@launch
                val outcome = verifyFeatures(context, features)
                lastOutcome = outcome
                lastVerifiedAtMs = SystemClock.elapsedRealtime()
                if (outcome.authorized) {
                    consecutiveRejects = 0
                } else {
                    consecutiveRejects++
                    if (store.awayGuardModeLock && consecutiveRejects >= 2) {
                        triggerAwayGuardLock(context)
                    }
                }
            } finally {
                analyzingChunk.set(false)
            }
        }
    }

    private fun triggerAwayGuardLock(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAwayLockAtMs < 15_000L) return
        lastAwayLockAtMs = now
        runCatching {
            ToneGenerator(AudioManager.STREAM_ALARM, 75).apply {
                startTone(ToneGenerator.TONE_SUP_ERROR, 450)
                release()
            }
        }
        AccessibilityControlService.instance?.globalAction("lock")
    }

    fun checkToolAuthorization(context: Context, toolName: String): String? {
        val store = runCatching { AnuSettingsStore.getInstance(context) }.getOrNull() ?: return null
        if (!store.voiceGuardianOn) return null
        if (store.voiceListenMode.equals("Everyone", ignoreCase = true)) return null
        val profiles = getEnrolledProfiles(store)
        if (profiles.isEmpty()) return null

        val sensitiveTool = toolName in setOf(
            "phoneAction", "modifySystem", "systemAction", "controlPhone",
            "accessibilityAction", "openApp", "openWebsite",
            "githubAction", "github", "githubCommit", "githubRepo"
        )
        if (!sensitiveTool && !store.voiceListenMode.equals("Owner only", ignoreCase = true)) {
            return null
        }

        val now = SystemClock.elapsedRealtime()
        val spokenRecently = (now - lastLiveAudioAtMs) < 12_000L
        val outcome = lastOutcome
        if (spokenRecently && outcome != null && (now - lastVerifiedAtMs) < 15_000L && !outcome.authorized) {
            if (store.awayGuardModeLock) triggerAwayGuardLock(context)
            val pct = (outcome.confidence * 100f).toInt()
            val req = (outcome.threshold * 100f).toInt()
            return "Voice Guardian blocked '$toolName': unrecognized voice ($pct% match < $req% required under ${store.voiceListenMode} mode)."
        }
        return null
    }
}
