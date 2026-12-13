package com.ghaniram.zoya

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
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

    data class GuardianAlert(
        val id: Long,
        val message: String,
        val isLock: Boolean
    )

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val analyzingChunk = AtomicBoolean(false)
    private val liveBufferLock = Any()
    private val liveSamples = ArrayList<Short>(24000)
    private val rollingRecentSamples = ArrayList<Short>(32000)

    private val _lastOutcomeState = MutableStateFlow<VerificationOutcome?>(null)
    val lastOutcomeState: StateFlow<VerificationOutcome?> = _lastOutcomeState

    private val _guardianAlert = MutableStateFlow<GuardianAlert?>(null)
    val guardianAlert: StateFlow<GuardianAlert?> = _guardianAlert

    @Volatile private var pcmSeq: Long = 0L
    @Volatile private var lastAnalyzedPcmSeq: Long = 0L
    @Volatile private var lastLiveAudioAtMs: Long = 0L
    @Volatile private var lastSpeechAudioAtMs: Long = 0L
    @Volatile private var lastTypedPromptAtMs: Long = 0L
    @Volatile private var lastVerifiedAtMs: Long = 0L
    @Volatile private var lastOutcome: VerificationOutcome? = null
    @Volatile private var consecutiveRejects: Int = 0
    @Volatile private var awayWarningIssuedAtMs: Long = 0L
    @Volatile private var lastAwayLockAtMs: Long = 0L
    @Volatile private var ignoreChunksUntilElapsedMs: Long = 0L

    private val guestBlockedTools = setOf(
        "phoneAction", "modifySystem", "systemAction", "controlPhone",
        "accessibilityAction", "openApp", "openWebsite", "openBrowser",
        "lookupContact", "findContact", "placeCall", "callContact",
        "readScreen", "saveMemory", "rememberFact",
        "createTaskReminder", "setReminder", "addTask",
        "githubAction", "github", "githubCommit", "githubRepo",
        "emergencySos", "sos", "getDeviceInfo"
    )

    private val ownerOnlyTools = setOf(
        "githubAction", "github", "githubCommit", "githubRepo",
        "readScreen", "saveMemory", "rememberFact"
    )

    private val ownerOnlyPhoneSubActions = setOf(
        "unlockphone", "unlockdevice",
        "touchguardoff", "disarmtouchguard",
        "touchguardlogs", "whotouchedmyphone", "whotouchedit",
        "lock", "lockscreen", "lockphone", "power", "powerdialog",
        "accessibilitysettings", "openaccessibility", "enableaccessibility",
        "modifysystemsettings", "writesettings", "systemsettingspermission", "brightnesspermission",
        "overlaypermission", "drawoverapps", "displayoverapps",
        "notificationaccess", "notificationpermission",
        "dndaccess", "notificationpolicy",
        "exactalarms", "alarmspermission",
        "allfiles", "manageallfiles", "storagepermission",
        "devicesadmin", "deviceadmin"
    )

    fun hasOwnerProfile(store: AnuSettingsStore): Boolean =
        getEnrolledProfiles(store).any { it.role.equals("owner", ignoreCase = true) }

    fun resetTransientState() {
        synchronized(liveBufferLock) {
            liveSamples.clear()
            rollingRecentSamples.clear()
            pcmSeq = 0L
            lastAnalyzedPcmSeq = 0L
        }
        lastLiveAudioAtMs = 0L
        lastSpeechAudioAtMs = 0L
        lastTypedPromptAtMs = 0L
        lastVerifiedAtMs = 0L
        lastOutcome = null
        _lastOutcomeState.value = null
        consecutiveRejects = 0
        awayWarningIssuedAtMs = 0L
    }

    fun noteTypedPrompt() {
        lastTypedPromptAtMs = SystemClock.elapsedRealtime()
    }

    fun suppressChunksForMs(durationMs: Long) {
        val target = SystemClock.elapsedRealtime() + durationMs.coerceAtLeast(0L)
        if (target > ignoreChunksUntilElapsedMs) {
            ignoreChunksUntilElapsedMs = target
        }
    }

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
        resetTransientState()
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

        // Use VOICE_COMMUNICATION first so enrolled prints match AudioEngine's live DSP path;
        // fall back to MIC on devices that restrict simultaneous VOICE_COMMUNICATION.
        var recorder = createInitializedRecorder(MediaRecorder.AudioSource.VOICE_COMMUNICATION, minBuf * 2)
        if (recorder == null) {
            recorder = createInitializedRecorder(MediaRecorder.AudioSource.MIC, minBuf * 2)
        }
        if (recorder == null) return null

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
            if (offset < SAMPLE_RATE / 3) null
            else {
                // Trim initial 80ms startup pop/AGC transient when enough audio was captured.
                val trimStart = if (offset > SAMPLE_RATE / 2) 1280 else 0
                extractFeatures(captured.copyOfRange(trimStart, offset))
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    private fun createInitializedRecorder(audioSource: Int, bufferBytes: Int): AudioRecord? {
        val recorder = runCatching {
            AudioRecord(
                audioSource,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
        }.getOrNull() ?: return null
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return null
        }
        return recorder
    }

    fun extractFeatures(pcm16: ShortArray, minVoicedFrames: Int = 10): VoiceFeatures? {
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
            var frameLowE = 0.0
            var frameMidE = 0.0
            var frameHighE = 0.0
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
                frameLowE += (lpLow * lpLow)
                frameMidE += (bandMid * bandMid)
                frameHighE += (bandHigh * bandHigh)
            }
            val rms = sqrt(sumSq / frameSize).toFloat()
            if (rms >= 0.009f) {
                voicedRms.add(rms)
                voicedZcr.add(crossings.toFloat() / frameSize)
                voicedCrest.add((peak / (rms + 1e-5f)).coerceIn(1f, 15f))
                sumLowE += frameLowE
                sumMidE += frameMidE
                sumHighE += frameHighE
                estimatePitchHz(pcm16, start, frameSize)?.let { voicedPitches.add(it) }
            }
            start += frameSize / 2
        }

        if (voicedRms.size < minVoicedFrames) return null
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
        val minLag = SAMPLE_RATE / 360 // ~44 (~360 Hz max)
        val maxLag = SAMPLE_RATE / 70  // ~228 (~70 Hz min)
        val window = len / 2           // 256 samples; maxLag (228) + 256 <= 512 (len)
        if (offset + len > pcm.size || maxLag + window > len) return null

        var mean = 0.0
        for (i in 0 until len) mean += pcm[offset + i].toDouble()
        mean /= len

        var zeroLag = 0.0
        for (i in 0 until window) {
            val s = pcm[offset + i].toDouble() - mean
            zeroLag += s * s
        }
        if (zeroLag < 1e4) return null

        val correlations = DoubleArray(maxLag - minLag + 1)
        var bestCorr = 0.0
        for (lag in minLag..maxLag) {
            var num = 0.0
            var denomB = 0.0
            for (i in 0 until window) {
                val a = pcm[offset + i].toDouble() - mean
                val b = pcm[offset + i + lag].toDouble() - mean
                num += a * b
                denomB += b * b
            }
            val norm = (num / sqrt(zeroLag * denomB + 1.0)).coerceIn(-1.0, 1.0)
            correlations[lag - minLag] = norm
            if (norm > bestCorr) bestCorr = norm
        }
        if (bestCorr < 0.36) return null

        // Prefer the earliest fundamental peak >= 90% of global max to reduce octave-halving errors.
        val minPeakThresh = bestCorr * 0.90
        var chosenLag = -1
        for (idx in 1 until correlations.size - 1) {
            val cur = correlations[idx]
            if (cur >= minPeakThresh && cur >= correlations[idx - 1] && cur >= correlations[idx + 1]) {
                chosenLag = minLag + idx
                break
            }
        }
        if (chosenLag < 0) {
            var maxIdx = 0
            for (idx in correlations.indices) {
                if (correlations[idx] > correlations[maxIdx]) maxIdx = idx
            }
            chosenLag = minLag + maxIdx
        }
        return if (chosenLag > 0) SAMPLE_RATE.toFloat() / chosenLag else null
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

    fun verifyFeatures(
        context: Context,
        sample: VoiceFeatures,
        enforceStrictVerification: Boolean = false
    ): VerificationOutcome {
        val store = AnuSettingsStore.getInstance(context)
        val profiles = getEnrolledProfiles(store)
        val threshold = strictnessThreshold(store.voiceMatchStrictness)
        if (profiles.isEmpty()) {
            return VerificationOutcome(!enforceStrictVerification, null, null, if (enforceStrictVerification) 0f else 1f, threshold, 0)
        }
        val listenMode = store.voiceListenMode
        val eligible = when {
            listenMode.equals("Owner only", ignoreCase = true) ->
                profiles.filter { it.role.equals("owner", ignoreCase = true) }
            else -> profiles
        }
        if (eligible.isEmpty()) {
            return VerificationOutcome(
                authorized = false,
                matchedName = null,
                matchedRole = null,
                confidence = 0f,
                threshold = threshold,
                enrolledCount = profiles.size
            )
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
        val everyonePassthrough = !enforceStrictVerification && listenMode.equals("Everyone", ignoreCase = true)
        val authorized = everyonePassthrough || bestScore >= threshold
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
            awayWarningIssuedAtMs = 0L
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now < ignoreChunksUntilElapsedMs) return

        val profiles = getEnrolledProfiles(store)
        if (profiles.isEmpty() || store.voiceListenMode.equals("Everyone", ignoreCase = true)) {
            consecutiveRejects = 0
            awayWarningIssuedAtMs = 0L
            return
        }
        val pcmBytes = runCatching { android.util.Base64.decode(base64Pcm, android.util.Base64.DEFAULT) }.getOrNull()
        if (pcmBytes == null || pcmBytes.size < 2) return
        lastLiveAudioAtMs = now

        val sampleCount = pcmBytes.size / 2
        var chunkPeakAbs = 0
        val readySamples = synchronized(liveBufferLock) {
            for (i in 0 until sampleCount) {
                val lo = pcmBytes[i * 2].toInt() and 0xFF
                val hi = pcmBytes[i * 2 + 1].toInt()
                val s = ((hi shl 8) or lo).toShort()
                val a = abs(s.toInt())
                if (a > chunkPeakAbs) chunkPeakAbs = a
                liveSamples.add(s)
                rollingRecentSamples.add(s)
            }
            pcmSeq += sampleCount
            if (liveSamples.size > 24000) {
                liveSamples.subList(0, liveSamples.size - 24000).clear()
            }
            if (rollingRecentSamples.size > 32000) {
                rollingRecentSamples.subList(0, rollingRecentSamples.size - 32000).clear()
            }
            if (liveSamples.size >= 16000 && analyzingChunk.compareAndSet(false, true)) {
                val snap = ShortArray(liveSamples.size) { liveSamples[it] }
                val snapSeq = pcmSeq
                if (liveSamples.size > 4800) {
                    liveSamples.subList(0, liveSamples.size - 4800).clear()
                }
                snap to snapSeq
            } else {
                null
            }
        }
        if (chunkPeakAbs >= 950) {
            lastSpeechAudioAtMs = now
        }
        val (snapSamples, snapSeq) = readySamples ?: return

        scope.launch {
            try {
                val features = extractFeatures(snapSamples) ?: return@launch
                applyVerifiedFeatures(context, store, features, snapSeq, fromLiveChunk = true)
            } finally {
                analyzingChunk.set(false)
            }
        }
    }

    private fun applyVerifiedFeatures(
        context: Context,
        store: AnuSettingsStore,
        features: VoiceFeatures,
        sampleSeq: Long,
        fromLiveChunk: Boolean
    ): VerificationOutcome {
        val outcome = verifyFeatures(context, features)
        val now = SystemClock.elapsedRealtime()
        lastOutcome = outcome
        _lastOutcomeState.value = outcome
        lastVerifiedAtMs = now
        lastSpeechAudioAtMs = now
        if (sampleSeq > lastAnalyzedPcmSeq) lastAnalyzedPcmSeq = sampleSeq

        if (outcome.authorized) {
            consecutiveRejects = 0
            awayWarningIssuedAtMs = 0L
        } else {
            consecutiveRejects++
            if (fromLiveChunk && store.awayGuardModeLock) {
                handleAwayGuardViolation(context, outcome)
            }
        }
        return outcome
    }

    private fun handleAwayGuardViolation(context: Context, outcome: VerificationOutcome?) {
        val now = SystemClock.elapsedRealtime()
        val pct = ((outcome?.confidence ?: 0f) * 100f).toInt()
        val req = ((outcome?.threshold ?: 0.59f) * 100f).toInt()
        val warningAge = now - awayWarningIssuedAtMs

        if (awayWarningIssuedAtMs == 0L || warningAge > 25_000L) {
            if (consecutiveRejects >= 2) {
                awayWarningIssuedAtMs = now
                playToneAsync(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 550, 85)
                suppressChunksForMs(1100L)
                _guardianAlert.value = GuardianAlert(
                    id = now,
                    message = "Voice Guardian warning ($pct% < $req%): unrecognized voice. Next attempt locks the phone.",
                    isLock = false
                )
            }
            return
        }

        // Second strike after warning has played (>= 2.5s): lock phone.
        if (warningAge >= 2_500L && consecutiveRejects >= 3) {
            awayWarningIssuedAtMs = 0L
            consecutiveRejects = 0
            triggerAwayGuardLock(context, outcome)
        }
    }

    private fun triggerAwayGuardLock(context: Context, outcome: VerificationOutcome? = null) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAwayLockAtMs < 15_000L) return
        lastAwayLockAtMs = now
        playToneAsync(ToneGenerator.TONE_SUP_ERROR, 450, 90)
        suppressChunksForMs(1000L)

        var locked = AccessibilityControlService.instance?.globalAction("lock") == true
        if (!locked) {
            val dpm = context.getSystemService(DevicePolicyManager::class.java)
            val admin = ComponentName(context, ZoyaDeviceAdminReceiver::class.java)
            if (dpm != null && dpm.isAdminActive(admin)) {
                runCatching {
                    dpm.lockNow()
                    locked = true
                }
            }
        }
        val pct = ((outcome?.confidence ?: 0f) * 100f).toInt()
        _guardianAlert.value = GuardianAlert(
            id = now,
            message = if (locked) {
                "Voice Guardian locked the phone after unrecognized voice ($pct% match)."
            } else {
                "Voice Guardian blocked unrecognized voice ($pct%), but Accessibility/Device Admin is needed to lock the screen."
            },
            isLock = locked
        )
    }

    private fun playToneAsync(toneType: Int, durationMs: Int, volume: Int) {
        scope.launch {
            runCatching {
                val generator = ToneGenerator(AudioManager.STREAM_ALARM, volume)
                try {
                    generator.startTone(toneType, durationMs)
                    delay(durationMs + 160L)
                } finally {
                    generator.release()
                }
            }
        }
    }

    fun checkToolAuthorization(
        context: Context,
        toolName: String,
        toolAction: String = "",
        fromLiveVoice: Boolean = false,
        isLiveMicMuted: Boolean = false
    ): String? {
        val store = runCatching { AnuSettingsStore.getInstance(context) }.getOrNull() ?: return null
        if (!store.voiceGuardianOn) return null
        if (store.voiceListenMode.equals("Everyone", ignoreCase = true)) return null
        val profiles = getEnrolledProfiles(store)
        if (profiles.isEmpty()) return null

        val ownerOnlyMode = store.voiceListenMode.equals("Owner only", ignoreCase = true)
        if (ownerOnlyMode && !hasOwnerProfile(store)) {
            return "Voice Guardian blocked '$toolName': 'Owner only' mode is active, but no Owner voiceprint is enrolled in Settings -> Voice Guardian."
        }

        val now = SystemClock.elapsedRealtime()

        // Synchronously evaluate any recent unanalyzed buffered speech so short voice commands
        // cannot beat the async chunk analyzer.
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val pendingSnap: Pair<ShortArray, Long>? = synchronized(liveBufferLock) {
                if (pcmSeq > lastAnalyzedPcmSeq && rollingRecentSamples.size >= 4800) {
                    val takeCount = min(rollingRecentSamples.size, 24000)
                    val startIdx = rollingRecentSamples.size - takeCount
                    ShortArray(takeCount) { rollingRecentSamples[startIdx + it] } to pcmSeq
                } else {
                    null
                }
            }
            if (pendingSnap != null) {
                extractFeatures(pendingSnap.first, minVoicedFrames = 6)?.let { features ->
                    applyVerifiedFeatures(context, store, features, pendingSnap.second, fromLiveChunk = false)
                }
            }
        }

        val outcome = lastOutcome
        val liveSpeechWindowActive = (now - lastSpeechAudioAtMs) < 12_000L
        val verifiedFresh = outcome != null && (now - lastVerifiedAtMs) < 15_000L
        val recentTypedPrompt = (now - lastTypedPromptAtMs) < 8_000L

        // If invoked from typed text while Live Mic is off/silent (or recently typed with no failed voice),
        // do not block the user's unlocked typed request unless an unauthorized voice was just detected.
        val recentUnauthorizedVoice = liveSpeechWindowActive && verifiedFresh && outcome?.authorized == false
        if ((!fromLiveVoice || (recentTypedPrompt && !liveSpeechWindowActive)) && !recentUnauthorizedVoice) {
            return null
        }

        // Fail closed when unmuted Live Voice spoke recently or is active but no valid voice match exists.
        if (fromLiveVoice && !isLiveMicMuted && liveSpeechWindowActive && !recentTypedPrompt && (!verifiedFresh || outcome == null)) {
            val requiresAuth = ownerOnlyMode || toolName in guestBlockedTools
            if (requiresAuth) {
                return "Voice Guardian blocked '$toolName': voice could not be verified yet. Please speak clearly as Owner."
            }
        }

        if (outcome == null || !verifiedFresh) {
            return null
        }

        if (!outcome.authorized) {
            val blockedForGuest = ownerOnlyMode || toolName in guestBlockedTools
            if (!blockedForGuest) return null

            val pct = (outcome.confidence * 100f).toInt()
            val req = (outcome.threshold * 100f).toInt()
            if (store.awayGuardModeLock) {
                val warnAge = now - awayWarningIssuedAtMs
                if (awayWarningIssuedAtMs == 0L || warnAge > 25_000L) {
                    awayWarningIssuedAtMs = now
                    playToneAsync(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 550, 85)
                    suppressChunksForMs(1100L)
                    _guardianAlert.value = GuardianAlert(
                        id = now,
                        message = "Voice Guardian WARNING ($pct% < $req%): unrecognized voice attempted '$toolName'.",
                        isLock = false
                    )
                    return "Voice Guardian WARNING: Blocked '$toolName' ($pct% < $req% required under ${store.voiceListenMode}). Tell the speaker their voice is not recognized and another control attempt will lock the phone."
                } else if (warnAge >= 2_500L) {
                    awayWarningIssuedAtMs = 0L
                    consecutiveRejects = 0
                    triggerAwayGuardLock(context, outcome)
                }
            }
            return "Voice Guardian blocked '$toolName': unrecognized voice ($pct% match < $req% required under ${store.voiceListenMode} mode)."
        }

        // Authorized Family voice in "Owner + family" mode: allow general tasks/calls/apps,
        // while keeping high-security owner controls restricted to Owner only.
        if (outcome.matchedRole.equals("family", ignoreCase = true)) {
            val normalizedSub = toolAction.lowercase().replace(Regex("[^a-z0-9]"), "")
            val isTouchGuardUnlockExempt = normalizedSub in setOf("touchguardoff", "disarmtouchguard") && store.letAnyoneDisarmByVoice
            val isOwnerOnlySub = !isTouchGuardUnlockExempt && normalizedSub in ownerOnlyPhoneSubActions
            if (toolName in ownerOnlyTools || (toolName in setOf("phoneAction", "modifySystem", "systemAction", "controlPhone", "accessibilityAction") && isOwnerOnlySub)) {
                return "Voice Guardian blocked '$toolName': only Owner can run '${toolAction.ifBlank { toolName }}' (matched Family voice '${outcome.matchedName}')."
            }
        }
        return null
    }
}
