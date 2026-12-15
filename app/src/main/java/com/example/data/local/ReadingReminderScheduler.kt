package com.example.data.local

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

private const val REMINDER_TAG = "ReadingReminder"

/**
 * Schedules a gentle daily reading habit reminder using AlarmManager.setInexactRepeating
 * (zero restricted SCHEDULE_EXACT_ALARM permission required).
 */
object ReadingReminderScheduler {
    const val CHANNEL_ID = "boipoka_daily_reminder"
    const val NOTIFICATION_ID = 4401
    private const val REQUEST_CODE = 4401

    fun scheduleDailyReminder(context: Context, hourOfDay: Int, minute: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = buildPendingIntent(context)
        val triggerCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hourOfDay.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        try {
            alarmManager.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                triggerCal.timeInMillis,
                AlarmManager.INTERVAL_DAY,
                pi
            )
        } catch (t: Throwable) {
            Log.w(REMINDER_TAG, "Failed to schedule daily reading reminder alarm: ${t.message}", t)
        }
    }

    fun cancelDailyReminder(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            alarmManager.cancel(buildPendingIntent(context))
        } catch (t: Throwable) {
            Log.w(REMINDER_TAG, "Failed to cancel daily reading reminder alarm: ${t.message}", t)
        }
    }

    /**
     * Reads saved reminder preferences from DataStore and reschedules the repeating alarm
     * if daily reading reminders are enabled (used after device reboot or app update).
     */
    suspend fun rescheduleIfEnabled(context: Context): Boolean {
        val prefs = try {
            UserPreferencesRepository(context.applicationContext).preferences.first()
        } catch (t: Throwable) {
            Log.w(REMINDER_TAG, "Failed to read reminder prefs during reschedule: ${t.message}", t)
            return false
        }
        return if (prefs.dailyReminderEnabled) {
            scheduleDailyReminder(context.applicationContext, prefs.dailyReminderHour, prefs.dailyReminderMinute)
            true
        } else {
            cancelDailyReminder(context.applicationContext)
            false
        }
    }

    fun formatTime12Hour(hourOfDay: Int, minute: Int): String {
        val h = hourOfDay.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val amPm = if (h >= 12) "PM" else "AM"
        val h12 = when {
            h == 0 -> 12
            h > 12 -> h - 12
            else -> h
        }
        return String.format(Locale.US, "%d:%02d %s", h12, m, amPm)
    }

    internal fun buildPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ReadingReminderReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class ReadingReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ReadingReminderScheduler.rescheduleIfEnabled(context.applicationContext)
            } catch (t: Throwable) {
                Log.w(REMINDER_TAG, "Failed to reschedule daily reminder on $action: ${t.message}", t)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class ReadingReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            nm.getNotificationChannel(ReadingReminderScheduler.CHANNEL_ID) == null
        ) {
            val channel = NotificationChannel(
                ReadingReminderScheduler.CHANNEL_ID,
                "Daily Reading Reminder",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Gentle daily reading habit reminder from BoiPoka Studio"
            }
            nm.createNotificationChannel(channel)
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            4302,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, ReadingReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_boipoka_notify)
            .setContentTitle("বই পড়ার সময় হয়েছে — BoiPoka Studio")
            .setContentText("আজকের পড়ার স্ট্রিক ধরে রাখতে কয়েক পাতা পড়ে নিন!")
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .build()

        runCatching {
            nm.notify(ReadingReminderScheduler.NOTIFICATION_ID, notification)
        }.onFailure { err ->
            Log.w(REMINDER_TAG, "Failed to post daily reading reminder notification: ${err.message}", err)
        }
    }
}
