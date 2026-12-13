package com.ghaniram.zoya

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build

/** Application bootstrap for Anu runtime services. */
class AnuApplication : Application() {
    private lateinit var settingsObserver: AnuSettingsRuntimeObserver

    override fun onCreate() {
        super.onCreate()
        ZoyaSessionManager.initialize(this)
        settingsObserver = AnuSettingsRuntimeObserver(this)

        // Event Triggers are independent of Proactive Anu/screen awareness. Register the
        // process receiver and the modern network callback as soon as the app process exists.
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(Intent.ACTION_BATTERY_LOW)
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
                addAction(Intent.ACTION_HEADSET_PLUG)
                addAction("android.bluetooth.device.action.ACL_CONNECTED")
                addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
                addAction("android.net.conn.CONNECTIVITY_CHANGE")
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            val packageFilter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
            val receiver = ZoyaSystemEventReceiver()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, RECEIVER_EXPORTED)
                registerReceiver(receiver, packageFilter, RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(receiver, filter)
                @Suppress("DEPRECATION")
                registerReceiver(receiver, packageFilter)
            }
        }
        ProactiveEventEngine.startSystemEventMonitoring(this)
        // Do not start LiveConnectionWatchdog here. It is session-owned and is started
        // only when the user explicitly turns Anu ON/restores an active session.
    }
}