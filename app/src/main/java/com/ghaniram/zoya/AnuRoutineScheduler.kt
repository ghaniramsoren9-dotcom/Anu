package com.ghaniram.zoya

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Schedules and fires daily Morning Briefing and Evening Recap routines in IST. */
object AnuRoutineScheduler {
    const val ACTION_DAILY_ROUTINE = "com.ghaniram.zoya.ACTION_DAILY_ROUTINE"
    private const val EXTRA_ROUTINE_TYPE = "routine_type"
    private const val TYPE_MORNING = "morning"
    private const val TYPE_EVENING = "evening"
    private const val REQ_MORNING = 41001
    private const val REQ_EVENING = 41002
    private const val CHANNEL_ID = "anu_daily_routines"

    fun syncSchedules(context: Context) {
        val app = context.applicationContext
        val store = AnuSettingsStore.getInstance(app)
        if (store.morningBriefingEnabled) {
            scheduleDaily(app, TYPE_MORNING, REQ_MORNING, store.morningBriefingTime)
        } else {
            cancelDaily(app, TYPE_MORNING, REQ_MORNING)
        }
        if (store.eveningRecapEnabled) {
            scheduleDaily(app, TYPE_EVENING, REQ_EVENING, store.eveningRecapTime)
        } else {
            cancelDaily(app, TYPE_EVENING, REQ_EVENING)
        }
    }

    private fun scheduleDaily(context: Context, type: String, requestCode: Int, timeStr: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAt = nextTriggerMillisIST(timeStr)
        val pending = pendingIntentFor(context, type, requestCode)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        }
    }

    private fun cancelDaily(context: Context, type: String, requestCode: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { alarmManager.cancel(pendingIntentFor(context, type, requestCode)) }
    }

    private fun pendingIntentFor(context: Context, type: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, AnuTaskAlarmReceiver::class.java).apply {
            action = ACTION_DAILY_ROUTINE
            putExtra(EXTRA_ROUTINE_TYPE, type)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun nextTriggerMillisIST(timeStr: String): Long {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        val parsed = runCatching {
            SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = ist }.parse(timeStr.trim())
        }.getOrNull() ?: runCatching {
            SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = ist }.parse(timeStr.trim())
        }.getOrNull()

        val cal = Calendar.getInstance(ist)
        val parsedCal = Calendar.getInstance(ist)
        if (parsed != null) {
            parsedCal.time = parsed
            cal.set(Calendar.HOUR_OF_DAY, parsedCal.get(Calendar.HOUR_OF_DAY))
            cal.set(Calendar.MINUTE, parsedCal.get(Calendar.MINUTE))
        } else {
            cal.set(Calendar.HOUR_OF_DAY, 8)
            cal.set(Calendar.MINUTE, 0)
        }
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= System.currentTimeMillis() + 5_000L) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return cal.timeInMillis
    }

    fun handleRoutineAlarm(context: Context, intent: Intent) {
        val app = context.applicationContext
        val store = AnuSettingsStore.getInstance(app)
        val type = intent.getStringExtra(EXTRA_ROUTINE_TYPE) ?: TYPE_MORNING

        // Re-schedule next occurrence cleanly
        syncSchedules(app)

        if (type == TYPE_MORNING && !store.morningBriefingEnabled) return
        if (type == TYPE_EVENING && !store.eveningRecapEnabled) return

        val assistantName = store.resolvedAssistantName()
        val userName = store.userName.ifBlank { "there" }
        val pendingTasks = ZoyaSessionManager.state.value.tasks.filter { !it.isCompleted }
        val completedCount = ZoyaSessionManager.state.value.tasks.count { it.isCompleted }
        val weatherSummary = if (store.cachedWeatherTemp != "—") "${store.cachedWeatherTemp}, ${store.cachedWeatherDesc}" else "not fetched yet"
        val topTasks = pendingTasks.take(3).joinToString("; ") { "${it.title} (${it.timeLabel})" }.ifBlank { "no pending tasks" }

        val title = if (type == TYPE_MORNING) "$assistantName Morning Briefing" else "$assistantName Evening Recap"
        val body = if (type == TYPE_MORNING) {
            "Good Morning $userName! Weather: $weatherSummary • Pending tasks: ${pendingTasks.size} ($topTasks)"
        } else {
            "Good Evening $userName! Done today: $completedCount • Pending: ${pendingTasks.size}"
        }

        showRoutineNotification(app, title, body, if (type == TYPE_MORNING) REQ_MORNING else REQ_EVENING)

        if (store.customGeminiKey.isNotBlank()) {
            val speechPrompt = if (type == TYPE_MORNING) {
                "[PROACTIVE DAILY ROUTINE] MORNING BRIEFING for $userName: " +
                    "Weather is $weatherSummary. Pending tasks (${pendingTasks.size}): $topTasks. " +
                    "Give a warm 2-sentence Good Morning briefing in the user's selected language."
            } else {
                "[PROACTIVE DAILY ROUTINE] EVENING RECAP for $userName: " +
                    "$completedCount tasks completed today, ${pendingTasks.size} pending ($topTasks). " +
                    "Give a calm 2-sentence evening recap and well-wish in the user's selected language."
            }
            ProactiveVoiceBridge.dispatch(app, speechPrompt)
        }
    }

    private fun showRoutineNotification(context: Context, title: String, content: String, notifyId: Int) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Daily Routines", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val launch = PendingIntent.getActivity(
                context,
                notifyId,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(content)
                .setStyle(NotificationCompat.BigTextStyle().bigText(content))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(launch)
                .build()
            nm.notify(notifyId, notification)
        }
    }
}
