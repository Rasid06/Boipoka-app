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

    @Volatile
    var onTimeoutRequested: (() -> Unit)? = null
}

/**
 * Google Play-compliant Foreground `dataSync` Service keeping long-running (up to 500-page)
 * English-to-Bangla PDF conversions alive when the user locks the screen or switches apps,
 * with a live progress bar notification, one-tap Stop action, and API 35+/36 `onTimeout()` handling.
 */
class BanglaPdfConversionService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            BanglaPdfConversionBridge.onCancelRequested?.invoke()
            isRunningForeground = false
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }

        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "AI PDF তৈরি হচ্ছে" }
        val detail = intent?.getStringExtra(EXTRA_DETAIL).orEmpty().ifBlank { "পেজ অনুবাদ চলছে..." }
        val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
        val max = intent?.getIntExtra(EXTRA_MAX, 100) ?: 100
        val indeterminate = intent?.getBooleanExtra(EXTRA_INDETERMINATE, false) ?: false

        ensureChannel(this)
        val notification = buildNotification(this, title, detail, progress, max, indeterminate)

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
            isRunningForeground = true
        } catch (t: Throwable) {
            isRunningForeground = false
            android.util.Log.w(TAG, "Failed to enter foreground dataSync state: ${t.message}", t)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunningForeground = false
        super.onDestroy()
    }

    /**
     * Android 15+ (API 35+, targetSdk 36) mandatory `dataSync` foreground service timeout handler.
     * Saves the conversion checkpoint, stops the foreground service promptly, and posts a
     * non-ongoing notification prompting the user to reopen and resume conversion.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleServiceTimeout(startId, fgsType)
    }

    override fun onTimeout(startId: Int) {
        handleServiceTimeout(startId, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    internal fun handleServiceTimeout(startId: Int, fgsType: Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) {
        android.util.Log.w(TAG, "dataSync foreground service timed out (startId=$startId, fgsType=$fgsType); saving checkpoint and stopping.")
        try {
            val timeoutHandler = BanglaPdfConversionBridge.onTimeoutRequested
            if (timeoutHandler != null) {
                timeoutHandler.invoke()
            } else {
                BanglaPdfConversionBridge.onCancelRequested?.invoke()
            }
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "Error invoking timeout checkpoint callback: ${t.message}", t)
        }
        postTimeoutResumeNotification()
        isRunningForeground = false
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "stopForeground failed during onTimeout: ${t.message}", t)
        }
        stopSelf(startId)
    }

    private fun postTimeoutResumeNotification() {
        try {
            ensureChannel(this)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val openIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPi = PendingIntent.getActivity(
                this,
                512,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val resumeNotification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_boipoka_notify)
                .setContentTitle("AI PDF রূপান্তর বিরতিতে আছে")
                .setContentText("ব্যাকগ্রাউন্ড সময়সীমা শেষ হয়েছে। অগ্রগতি সংরক্ষিত আছে — অ্যাপ খুলে আবার চালু (Resume) করুন।")
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        "অ্যান্ড্রয়েড ব্যাকগ্রাউন্ড সময়সীমা শেষ হওয়ায় PDF রূপান্তর নিরাপদে থামানো হয়েছে। সম্পন্ন হওয়া সব পাতা সংরক্ষিত আছে — BoiPoka Studio খুলে এক ট্যাপেই আবার চালু (Resume) করুন।"
                    )
                )
                .setContentIntent(contentPi)
                .setAutoCancel(true)
                .setOngoing(false)
                .build()
            nm.notify(NOTIFICATION_ID_TIMEOUT, resumeNotification)
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "Failed to post timeout resume notification: ${t.message}", t)
        }
    }

    companion object {
        private const val TAG = "BanglaPdfConvService"
        const val CHANNEL_ID = "boipoka_bangla_pdf_converter"
        const val NOTIFICATION_ID = 4301
        const val NOTIFICATION_ID_TIMEOUT = 4305
        const val ACTION_CANCEL = "com.example.action.CANCEL_BANGLA_PDF_CONVERT"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_DETAIL = "extra_detail"
        const val EXTRA_PROGRESS = "extra_progress"
        const val EXTRA_MAX = "extra_max"
        const val EXTRA_INDETERMINATE = "extra_indeterminate"

        @Volatile
        private var isRunningForeground: Boolean = false

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "AI PDF Converter",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Progress notifications while converting PDFs across 24 languages"
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        private fun buildNotification(
            context: Context,
            title: String,
            detail: String,
            progress: Int,
            max: Int,
            indeterminate: Boolean
        ): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPi = PendingIntent.getActivity(
                context,
                510,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val cancelPi = PendingIntent.getService(
                context,
                511,
                Intent(context, BanglaPdfConversionService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            return NotificationCompat.Builder(context, CHANNEL_ID)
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

        fun startOrUpdate(
            context: Context,
            title: String,
            detail: String,
            progress: Int,
            max: Int,
            indeterminate: Boolean = false
        ) {
            runCatching {
                if (isRunningForeground) {
                    ensureChannel(context)
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    if (nm != null) {
                        nm.notify(
                            NOTIFICATION_ID,
                            buildNotification(context, title, detail, progress, max, indeterminate)
                        )
                        return@runCatching
                    }
                }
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
            }.onFailure { t ->
                android.util.Log.w(TAG, "Failed to start/update BanglaPdfConversionService: ${t.message}", t)
            }
        }

        fun stop(context: Context) {
            isRunningForeground = false
            runCatching {
                context.stopService(Intent(context, BanglaPdfConversionService::class.java))
            }.onFailure { t ->
                android.util.Log.w(TAG, "Failed to stop BanglaPdfConversionService: ${t.message}", t)
            }
        }
    }
}
