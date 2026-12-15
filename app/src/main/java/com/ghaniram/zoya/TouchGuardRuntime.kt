package com.ghaniram.zoya

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.sqrt

/** Runtime monitor and responder for Touch Guard (screen touch, accelerometer motion, and charger pull). */
object TouchGuardRuntime {
    private val lastTripElapsed = AtomicLong(0L)
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile private var appContext: Context? = null
    @Volatile private var armedGraceUntilElapsed: Long = 0L
    @Volatile private var sensorRegistered: Boolean = false
    @Volatile private var accelRegisteredAtElapsed: Long = 0L
    @Volatile private var gravityBaseline: Float = SensorManager.GRAVITY_EARTH

    private val motionListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val ctx = appContext ?: return
            val values = event?.values ?: return
            if (values.size < 3) return
            val now = SystemClock.elapsedRealtime()
            val mag = sqrt(values[0] * values[0] + values[1] * values[1] + values[2] * values[2])
            if (now - accelRegisteredAtElapsed < 1400L) {
                gravityBaseline = 0.7f * gravityBaseline + 0.3f * mag
                return
            }
            val delta = abs(mag - gravityBaseline)
            gravityBaseline = 0.9f * gravityBaseline + 0.1f * mag

            val store = runCatching { AnuSettingsStore.getInstance(ctx) }.getOrNull() ?: return
            if (!store.touchGuardEnabled || !store.touchGuardArmed) {
                syncMotionGuard(ctx)
                return
            }
            if (now < armedGraceUntilElapsed) return

            val threshold = when {
                store.touchMovementSensitivity.equals("High", ignoreCase = true) -> 0.9f
                store.touchMovementSensitivity.equals("Low", ignoreCase = true) -> 3.8f
                else -> 2.0f
            }
            if (delta >= threshold) {
                triggerTrip(ctx, "Phone moved (${store.touchMovementSensitivity} sensitivity)")
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun armNow(context: Context) {
        armedGraceUntilElapsed = SystemClock.elapsedRealtime() + 12_000L
        syncMotionGuard(context)
    }

    fun syncMotionGuard(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val store = runCatching { AnuSettingsStore.getInstance(ctx) }.getOrNull() ?: return
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val shouldWatch = store.touchGuardEnabled && store.touchGuardArmed
        synchronized(this) {
            if (shouldWatch && !sensorRegistered) {
                val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
                gravityBaseline = SensorManager.GRAVITY_EARTH
                accelRegisteredAtElapsed = SystemClock.elapsedRealtime()
                sensorRegistered = sm.registerListener(motionListener, accel, SensorManager.SENSOR_DELAY_NORMAL)
            } else if (!shouldWatch && sensorRegistered) {
                runCatching { sm.unregisterListener(motionListener) }
                sensorRegistered = false
            }
        }
    }

    fun onAccessibilityEvent(service: AccessibilityControlService, event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) return
        val store = AnuSettingsStore.getInstance(service)
        if (!store.touchGuardEnabled || !store.touchGuardArmed) return
        val foregroundPkg = service.currentPackageName()
        if (foregroundPkg == service.packageName) return
        triggerTrip(service, "Screen touched (${foregroundPkg ?: "device"})", service)
    }

    fun onExternalTrip(context: Context, reason: String) {
        val ctx = context.applicationContext
        val store = AnuSettingsStore.getInstance(ctx)
        if (!store.touchGuardEnabled || !store.touchGuardArmed) return
        triggerTrip(ctx, reason)
    }

    private fun triggerTrip(
        context: Context,
        sourceLabel: String,
        accessibilityService: AccessibilityControlService? = AccessibilityControlService.instance
    ) {
        val now = SystemClock.elapsedRealtime()
        if (now < armedGraceUntilElapsed) return
        val prev = lastTripElapsed.get()
        if (now - prev < 2500L || !lastTripElapsed.compareAndSet(prev, now)) return

        val ctx = context.applicationContext
        val store = AnuSettingsStore.getInstance(ctx)
        val newCount = store.touchGuardTripCount + 1
        store.touchGuardTripCount = newCount

        val stamp = SimpleDateFormat("hh:mm a, dd MMM", Locale.getDefault()).format(Date())
        store.addTouchGuardLog("$stamp • $sourceLabel (Trip #$newCount)")

        // Stealth front-camera intruder photo capture (gracefully skips if permission missing or restricted)
        AnuStealthCameraHelper.captureIntruderPhotoAsync(ctx, "$sourceLabel (Trip #$newCount)")

        if (!store.stealthRecordOnlyNoSound) {
            if (store.warnFirstSirenSecond) {
                playAlertTone(isSiren = newCount >= 2)
            }
            if (store.blinkTorchWithSiren) {
                blinkFlashlightBurst(ctx)
            }
        }

        if (store.lockScreenImmediatelyOnTouch) {
            accessibilityService?.globalAction("lock")
        }

        if (store.textSosAfter3Touches && newCount >= 3) {
            ioScope.launch {
                EmergencySosManager.sendSosAlert(
                    ctx,
                    reason = "Touch Guard triggered $newCount times ($sourceLabel)",
                    placeCall = false
                )
            }
        }
    }

    private fun playAlertTone(isSiren: Boolean) {
        ioScope.launch {
            runCatching {
                val tone = if (isSiren) ToneGenerator.TONE_SUP_ERROR else ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
                val duration = if (isSiren) 1400 else 650
                val volume = if (isSiren) 95 else 75
                ToneGenerator(AudioManager.STREAM_ALARM, volume).apply {
                    startTone(tone, duration)
                    delay(duration + 120L)
                    release()
                }
            }
        }
    }

    private fun blinkFlashlightBurst(context: Context) {
        ioScope.launch {
            runCatching {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return@runCatching
                val camId = cm.cameraIdList.firstOrNull { id ->
                    cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return@runCatching
                repeat(3) {
                    cm.setTorchMode(camId, true)
                    delay(140L)
                    cm.setTorchMode(camId, false)
                    delay(140L)
                }
            }
        }
    }

    fun disarmFromVoice(context: Context): String {
        val ctx = context.applicationContext
        val store = AnuSettingsStore.getInstance(ctx)
        if (!store.letAnyoneDisarmByVoice) {
            val fromLive = ZoyaSessionManager.state.value.connectionState != ConnectionState.DISCONNECTED
            AnuVoiceGuardianManager.checkToolAuthorization(
                context = ctx,
                toolName = "phoneAction",
                toolAction = "touchguardoff",
                fromLiveVoice = fromLive,
                isLiveMicMuted = ZoyaSessionManager.liveMicMuted.value
            )?.let { blocked ->
                return "Cannot disarm Touch Guard: $blocked"
            }
        }
        store.touchGuardArmed = false
        store.touchGuardTripCount = 0
        syncMotionGuard(ctx)
        return "Touch Guard disarmed."
    }

    fun armFromVoice(context: Context): String {
        val ctx = context.applicationContext
        val store = AnuSettingsStore.getInstance(ctx)
        store.touchGuardEnabled = true
        store.touchGuardArmed = true
        store.touchGuardTripCount = 0
        armNow(ctx)
        return "Touch Guard armed. You have 12 seconds to put the phone down."
    }
}
