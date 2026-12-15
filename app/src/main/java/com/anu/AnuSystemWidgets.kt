package com.anu

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Shared bridge allowing widgets, QS tile, and overlay mini-menu to open specific Anu tabs or voice. */
object AnuNavigationBridge {
    private val _pendingAction = MutableStateFlow<String?>(null)
    val pendingAction: StateFlow<String?> = _pendingAction

    fun dispatch(action: String?) {
        val clean = action?.trim().orEmpty()
        if (clean.isNotBlank()) _pendingAction.value = clean
    }

    fun consume() {
        _pendingAction.value = null
    }

    fun launchActionIntent(context: Context, action: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            putExtra("anu_action", action)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
}

/** Android Quick Settings Tile ("Ask Anu") accessible from the notification shade on Android 7+. */
class AnuQuickSettingsTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        runCatching {
            val tile = qsTile ?: return
            val assistantName = AnuSettingsStore.getInstance(applicationContext).resolvedAssistantName()
            tile.label = "Ask $assistantName"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val active = AnuSessionManager.state.value.connectionState != ConnectionState.DISCONNECTED
                tile.subtitle = if (active) "Listening..." else "Tap to talk"
                tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            } else {
                tile.state = Tile.STATE_INACTIVE
            }
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = AnuNavigationBridge.launchActionIntent(this, "voice")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                5101,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** Minimal Glass Home Screen Widget with 1-tap Voice, Chat, Vision, and Tasks shortcuts. */
class AnuHomeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        fun refreshAll(context: Context) {
            runCatching {
                val app = context.applicationContext
                val mgr = AppWidgetManager.getInstance(app)
                val ids = mgr.getAppWidgetIds(ComponentName(app, AnuHomeWidgetProvider::class.java))
                if (ids.isNotEmpty()) {
                    for (id in ids) updateSingleWidget(app, mgr, id)
                }
            }
        }

        private fun updateSingleWidget(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            val store = AnuSettingsStore.getInstance(context)
            val assistantName = store.resolvedAssistantName()
            val pendingCount = runCatching {
                AnuSessionManager.state.value.tasks.count { !it.isCompleted }
            }.getOrDefault(0)
            val dateFmt = SimpleDateFormat("EEE, dd MMM", Locale.ENGLISH).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            val meta = "${dateFmt.format(Date())} • $pendingCount pending task${if (pendingCount == 1) "" else "s"}"

            val views = RemoteViews(context.packageName, R.layout.anu_home_widget).apply {
                setTextViewText(R.id.anu_widget_title, assistantName)
                setTextViewText(R.id.anu_widget_subtitle, if (store.customGeminiKey.isNotBlank()) "AI Ready" else "Setup Key")
                setTextViewText(R.id.anu_widget_meta, meta)

                fun bindAction(viewId: Int, action: String, reqCode: Int) {
                    val intent = AnuNavigationBridge.launchActionIntent(context, action)
                    val pi = PendingIntent.getActivity(
                        context,
                        reqCode + widgetId,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    setOnClickPendingIntent(viewId, pi)
                }

                bindAction(R.id.anu_widget_root, "home", 6000)
                bindAction(R.id.anu_widget_btn_voice, "voice", 6100)
                bindAction(R.id.anu_widget_btn_chat, "chat", 6200)
                bindAction(R.id.anu_widget_btn_vision, "vision", 6300)
                bindAction(R.id.anu_widget_btn_tasks, "tasks", 6400)
            }
            mgr.updateAppWidget(widgetId, views)
        }
    }
}
