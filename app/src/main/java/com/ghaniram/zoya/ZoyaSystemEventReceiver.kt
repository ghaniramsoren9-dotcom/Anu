package com.ghaniram.zoya

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.os.PowerManager

/** Converts supported Android broadcasts into rate-limited Anu proactive responses. */
class ZoyaSystemEventReceiver : BroadcastReceiver() {
    companion object {
        private const val BATTERY_PREFS = "anu_battery_alert_state"
        private const val LOW_COOLDOWN_MS = 30 * 60 * 1000L
        private const val CRIT_COOLDOWN_MS = 20 * 60 * 1000L
        private const val FULL_COOLDOWN_MS = 30 * 60 * 1000L
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val store = AnuSettingsStore.getInstance(context)
        if (action == Intent.ACTION_POWER_DISCONNECTED &&
            store.touchGuardEnabled &&
            store.touchGuardArmed &&
            store.tripWhenChargerPulled
        ) {
            TouchGuardRuntime.onExternalTrip(context, "Charger unplugged")
        }
        if (action == Intent.ACTION_POWER_DISCONNECTED) {
            context.getSharedPreferences(BATTERY_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("full_latched", false)
                .apply()
        }
        if (!store.eventAnnouncementsMaster) return

        val (event, eventKey) = when (action) {
            Intent.ACTION_POWER_CONNECTED ->
                (if (store.triggerChargerPlugged) "The phone charger was just plugged in." else null) to "power:connected"
            Intent.ACTION_POWER_DISCONNECTED ->
                (if (store.triggerChargerUnplugged) "The phone charger was just unplugged." else null) to "power:disconnected"
            Intent.ACTION_BATTERY_LOW ->
                batteryLowIntentEvent(context, store) to "battery:low"
            Intent.ACTION_BATTERY_CHANGED ->
                batteryChangedEvent(context, store, intent)
            PowerManager.ACTION_POWER_SAVE_MODE_CHANGED ->
                batterySaverEvent(context, store) to "power:saver"
            AudioManager.ACTION_HEADSET_PLUG ->
                headsetEvent(store, intent) to "headset:plug"
            android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED ->
                (if (store.triggerBluetoothConnected) "A Bluetooth device just connected." else null) to "bt:conn"
            android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                (if (store.triggerBluetoothDisconnected) "A Bluetooth device just disconnected." else null) to "bt:disc"
            Intent.ACTION_AIRPLANE_MODE_CHANGED ->
                airplaneEvent(store, intent) to "airplane:mode"
            AudioManager.RINGER_MODE_CHANGED_ACTION ->
                ringerEvent(store, intent) to "ringer:mode"
            Intent.ACTION_PACKAGE_ADDED ->
                packageEvent(context, store, intent, added = true) to "pkg:add:${intent.data?.schemeSpecificPart ?: ""}"
            Intent.ACTION_PACKAGE_REMOVED ->
                packageEvent(context, store, intent, added = false) to "pkg:rem:${intent.data?.schemeSpecificPart ?: ""}"
            else -> null to ""
        }
        if (event.isNullOrBlank()) return

        ProactiveEventEngine.dispatch(context, event, eventKey)
    }

    private fun batteryLowIntentEvent(context: Context, store: AnuSettingsStore): String? {
        if (!store.triggerBatteryLow) return null
        val prefs = context.getSharedPreferences(BATTERY_PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lowLatched = prefs.getBoolean("low_latched", false)
        val lastLowAt = prefs.getLong("low_at", 0L)
        if (lowLatched || now - lastLowAt < LOW_COOLDOWN_MS) return null
        prefs.edit().putBoolean("low_latched", true).putLong("low_at", now).apply()
        return "Android reports that the battery is low."
    }

    private fun batteryChangedEvent(context: Context, store: AnuSettingsStore, intent: Intent): Pair<String?, String> {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val percent = if (level >= 0) (level * 100 / scale) else -1
        if (percent < 0) return null to "battery:ignored"

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL || plugged != 0
        val prefs = context.getSharedPreferences(BATTERY_PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()

        val editor = prefs.edit()
        var dirty = false
        if (isCharging || percent >= 25) {
            if (prefs.getBoolean("low_latched", false)) {
                editor.putBoolean("low_latched", false); dirty = true
            }
        }
        if (isCharging || percent >= 14) {
            if (prefs.getBoolean("crit_latched", false)) {
                editor.putBoolean("crit_latched", false); dirty = true
            }
        }
        if (percent <= 95) {
            if (prefs.getBoolean("full_latched", false)) {
                editor.putBoolean("full_latched", false); dirty = true
            }
        }
        if (dirty) editor.apply()

        if ((status == BatteryManager.BATTERY_STATUS_FULL || (isCharging && percent >= 100)) && store.triggerBatteryFull) {
            val fullLatched = prefs.getBoolean("full_latched", false)
            val lastFullAt = prefs.getLong("full_at", 0L)
            if (!fullLatched && now - lastFullAt >= FULL_COOLDOWN_MS) {
                prefs.edit().putBoolean("full_latched", true).putLong("full_at", now).apply()
                return "The battery is now full ($percent%)." to "battery:full"
            }
            return null to "battery:full"
        }

        if (!isCharging && percent in 1..9 && store.triggerBatteryCritical) {
            val critLatched = prefs.getBoolean("crit_latched", false)
            val lastCritAt = prefs.getLong("crit_at", 0L)
            if (!critLatched && now - lastCritAt >= CRIT_COOLDOWN_MS) {
                prefs.edit().putBoolean("crit_latched", true).putLong("crit_at", now).apply()
                return "The battery is critically low at $percent%." to "battery:critical"
            }
            return null to "battery:critical"
        }

        if (!isCharging && percent in 10..20 && store.triggerBatteryLow) {
            val lowLatched = prefs.getBoolean("low_latched", false)
            val lastLowAt = prefs.getLong("low_at", 0L)
            if (!lowLatched && now - lastLowAt >= LOW_COOLDOWN_MS) {
                prefs.edit().putBoolean("low_latched", true).putLong("low_at", now).apply()
                return "The battery is low at $percent%." to "battery:low"
            }
            return null to "battery:low"
        }

        return null to "battery:normal"
    }

    private fun headsetEvent(store: AnuSettingsStore, intent: Intent): String? = when (intent.getIntExtra("state", -1)) {
        1 -> if (store.triggerHeadphonesPlugged) "Headphones were just connected." else null
        0 -> if (store.triggerHeadphonesUnplugged) "Headphones were just disconnected." else null
        else -> null
    }

    private fun airplaneEvent(store: AnuSettingsStore, intent: Intent): String? {
        val enabled = intent.getBooleanExtra("state", false)
        return if (enabled) {
            if (store.triggerAirplaneModeOn) "Airplane mode was turned on." else null
        } else {
            if (store.triggerAirplaneModeOff) "Airplane mode was turned off." else null
        }
    }

    private fun ringerEvent(store: AnuSettingsStore, intent: Intent): String? {
        val mode = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1)
        return when (mode) {
            AudioManager.RINGER_MODE_SILENT, AudioManager.RINGER_MODE_VIBRATE -> if (store.triggerPhoneOnSilent) "The phone entered silent/vibrate mode." else null
            AudioManager.RINGER_MODE_NORMAL -> if (store.triggerRingerBackOn) "The phone ringer is back on." else null
            else -> null
        }
    }

    private fun batterySaverEvent(context: Context, store: AnuSettingsStore): String? {
        val pm = context.getSystemService(PowerManager::class.java) ?: return null
        return if (pm.isPowerSaveMode) {
            if (store.triggerBatterySaverOn) "Battery Saver mode was turned on." else null
        } else {
            if (store.triggerBatterySaverOff) "Battery Saver mode was turned off." else null
        }
    }

    private fun packageEvent(context: Context, store: AnuSettingsStore, intent: Intent, added: Boolean): String? {
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return null
        val pkg = intent.data?.schemeSpecificPart?.trim().orEmpty()
        if (pkg.isBlank()) return null
        return if (added) {
            if (!store.triggerAppInstalled) return null
            val label = runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
            "New app installed: $label."
        } else {
            if (!store.triggerAppUninstalled) return null
            "App uninstalled: $pkg."
        }
    }
}
