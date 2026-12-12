package com.example.data.pdf

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

object BanglaPdfConversionBridge {
    @Volatile
    var onCancelRequested: (() -> Unit)? = null
}

/**
 * Google Play-compliant Foreground `dataSync` Service keeping long-running (up to 500-page)
 * English-to-Bangla PDF conversions alive when the user locks the screen or switches apps,
 * with a live progress bar notification and one-tap Stop action.
 */
class BanglaPdfConversionService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            BanglaPdfConversionBridge.onCancelRequested?.invoke()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "বাংলা PDF তৈরি হচ্ছে" }
        val detail = intent?.getStringExtra(EXTRA_DETAIL).orEmpty().ifBlank { "পেজ অনুবাদ চলছে..." }
        val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
        val max = intent?.getIntExtra(EXTRA_MAX, 100) ?: 100
        val indeterminate = intent?.getBooleanExtra(EXTRA_INDETERMINATE, false) ?: false

        ensureChannel()
        val notification = buildNotification(title, detail, progress, max, indeterminate)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Throwable) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Bangla PDF Converter",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Progress notifications while converting English PDFs into Bangla PDFs"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(
        title: String,
        detail: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            510,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelPi = PendingIntent.getService(
            this,
            511,
            Intent(this, BanglaPdfConversionService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_boipoka_notify)
            .setContentTitle(title)
            .setContentText(detail)
            .setContentIntent(contentPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max.coerceAtLeast(1), progress.coerceIn(0, max.coerceAtLeast(1)), indeterminate)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "থামান (Pause)", cancelPi)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "boipoka_bangla_pdf_converter"
        const val NOTIFICATION_ID = 4301
        const val ACTION_CANCEL = "com.example.action.CANCEL_BANGLA_PDF_CONVERT"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_DETAIL = "extra_detail"
        const val EXTRA_PROGRESS = "extra_progress"
        const val EXTRA_MAX = "extra_max"
        const val EXTRA_INDETERMINATE = "extra_indeterminate"

        fun startOrUpdate(
            context: Context,
            title: String,
            detail: String,
            progress: Int,
            max: Int,
            indeterminate: Boolean = false
        ) {
            runCatching {
                val intent = Intent(context, BanglaPdfConversionService::class.java).apply {
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_DETAIL, detail)
                    putExtra(EXTRA_PROGRESS, progress)
                    putExtra(EXTRA_MAX, max)
                    putExtra(EXTRA_INDETERMINATE, indeterminate)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, BanglaPdfConversionService::class.java))
            }
        }
    }
}
