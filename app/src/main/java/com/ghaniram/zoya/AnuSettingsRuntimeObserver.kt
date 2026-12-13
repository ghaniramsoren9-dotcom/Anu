package com.ghaniram.zoya

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Bridges persistent settings changes to the process-wide runtime without restarting the UI/live session. */
class AnuSettingsRuntimeObserver(context: Context) : SharedPreferences.OnSharedPreferenceChangeListener {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("anu_settings_preferences", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val syncRunnable = Runnable {
        CapabilityRegistry.refresh(appContext)
    }
    private val wakeWordManager = WakeWordManager(appContext) { ZoyaSessionManager.connect() }

    init {
        prefs.registerOnSharedPreferenceChangeListener(this)
        CapabilityRegistry.refresh(appContext)
        TouchGuardRuntime.syncMotionGuard(appContext)
        CoroutineScope(Dispatchers.Main.immediate).launch {
            ZoyaSessionManager.state
                .map { it.connectionState }
                .distinctUntilChanged()
                .collect {
                    syncWakeWord()
                    CapabilityRegistry.refresh(appContext)
                }
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        if (key == null) return
        handler.removeCallbacks(syncRunnable)
        handler.postDelayed(syncRunnable, 350L)
        if (key == "bring_wake_word_back" || key == "voice_guardian_on") {
            handler.post { syncWakeWord() }
        }
        if (key == "voice_guardian_on" || key == "away_guard_mode_lock" ||
            key == "voice_listen_mode" || key == "voice_match_strictness" ||
            key == "enrolled_voices_json"
        ) {
            AnuVoiceGuardianManager.resetTransientState()
        }
        if (key == "touch_guard_enabled" || key == "touch_guard_armed" || key == "touch_movement_sensitivity") {
            handler.post { TouchGuardRuntime.syncMotionGuard(appContext) }
        }
        if (key == "screen_recording_mode") {
            handler.post { ZoyaSessionManager.syncScreenVision() }
        }
        // Settings that change the live system prompt / voice must reconnect
        if (key == "custom_gemini_key" || key == "voice_speaker" ||
            key == "persona" || key == "girlfriend_mode" ||
            key == "assistant_name" || key == "user_name" || key == "user_gender"
        ) {
            handler.postDelayed({
                if (key == "assistant_name" && ZoyaSessionManager.state.value.connectionState != ConnectionState.DISCONNECTED) {
                    runCatching {
                        ContextCompat.startForegroundService(
                            appContext,
                            android.content.Intent(appContext, ZoyaForegroundService::class.java).setAction(ZoyaForegroundService.ACTION_REFRESH)
                        )
                    }
                }
                if (ZoyaSessionManager.state.value.connectionState != ConnectionState.DISCONNECTED) {
                    ZoyaSessionManager.reconnectForCriticalSettings()
                }
            }, 500L)
        }
    }

    private fun syncWakeWord() {
        val store = AnuSettingsStore.getInstance(appContext)
        val disconnected = ZoyaSessionManager.state.value.connectionState == ConnectionState.DISCONNECTED
        if (store.bringWakeWordBack && disconnected) {
            ensureWakeForegroundService()
            wakeWordManager.start()
        } else {
            wakeWordManager.stop()
        }
    }

    private fun ensureWakeForegroundService() {
        runCatching {
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                ContextCompat.startForegroundService(
                    appContext,
                    android.content.Intent(appContext, ZoyaForegroundService::class.java).setAction(ZoyaForegroundService.ACTION_WAKE_WORD)
                )
            }
        }
    }
}
