package com.ghaniram.zoya

import android.app.Application
import android.content.Context
import android.os.PowerManager
import android.util.Log

/**
 * Proactive speech uses ONLY Gemini Live audio — never Android system TTS.
 * If the session is off, connects in playback-only mode so Anu speaks her reminder/event
 * without enabling or opening the microphone.
 */
object ProactiveVoiceBridge {
    private const val TAG = "ProactiveVoiceBridge"

    fun dispatch(context: Context, prompt: String) {
        if (prompt.isBlank()) return
        val app = context.applicationContext as? Application ?: return
        val key = runCatching { AnuSettingsStore.getInstance(app).customGeminiKey.trim() }.getOrDefault("")
        if (key.isBlank()) return
        runCatching {
            val pm = app.getSystemService(PowerManager::class.java)
            val wl = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "anu:ProactiveVoice")
            wl?.acquire(12_000L)
            ZoyaSessionManager.initialize(app)
            if (ZoyaSessionManager.state.value.connectionState == ConnectionState.DISCONNECTED) {
                Log.i(TAG, "Connecting Live session for proactive playback only (mic off)")
                ZoyaSessionManager.connectForProactive(prompt)
            } else {
                ZoyaSessionManager.sendText(prompt)
            }
        }.onFailure {
            Log.w(TAG, "Proactive Gemini dispatch failed: ${it.message}")
        }
    }
}
