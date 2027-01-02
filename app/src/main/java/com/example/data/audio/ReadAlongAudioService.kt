package com.example.data.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.example.MainActivity
import com.example.R

private const val TAG = "ReadAlongAudioService"

/**
 * Bridge connecting the foreground media notification, Bluetooth MediaSession hardware keys,
 * and becoming-noisy headphone disconnect events directly to ReaderViewModel's Read-Along controller.
 */
object ReadAlongAudioBridge {
    @Volatile
    var ownerToken: Any? = null

    @Volatile
    var onPlayOnly: (() -> Unit)? = null

    @Volatile
    var onTogglePlayPause: (() -> Unit)? = null

    @Volatile
    var onPauseOnly: (() -> Unit)? = null

    @Volatile
    var onPrevSentence: (() -> Unit)? = null

    @Volatile
    var onNextSentence: (() -> Unit)? = null

    @Volatile
    var onStop: (() -> Unit)? = null
}

/**
 * Google Play-compliant Foreground Media Playback Service for Bangla Read-Along Audiobooks.
 * Integrates MediaSessionCompat + MediaStyle lock-screen controls, Bluetooth earbud transport keys
 * (Play/Pause/Next/Prev), and automatic pause when headphones disconnect (AUDIO_BECOMING_NOISY).
 */
class ReadAlongAudioService : Service() {

    private var mediaSession: MediaSessionCompat? = null
    private var noisyReceiverRegistered = false

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                ReadAlongAudioBridge.onPauseOnly?.invoke()
                    ?: ReadAlongAudioBridge.onTogglePlayPause?.invoke()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        initMediaSession()
        registerBecomingNoisyReceiver()
    }

    override fun onDestroy() {
        isRunningForeground = false
        unregisterBecomingNoisyReceiver()
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }.onFailure { t ->
            Log.w(TAG, "Failed to release MediaSession during onDestroy: ${t.message}", t)
        }
        mediaSession = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun initMediaSession() {
        runCatching {
            val session = MediaSessionCompat(this, "BoiPokaReadAlongSession")
            session.setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    ReadAlongAudioBridge.onPlayOnly?.invoke()
                        ?: ReadAlongAudioBridge.onTogglePlayPause?.invoke()
                }

                override fun onPause() {
                    ReadAlongAudioBridge.onPauseOnly?.invoke()
                        ?: ReadAlongAudioBridge.onTogglePlayPause?.invoke()
                }

                override fun onSkipToNext() {
                    ReadAlongAudioBridge.onNextSentence?.invoke()
                }

                override fun onSkipToPrevious() {
                    ReadAlongAudioBridge.onPrevSentence?.invoke()
                }

                override fun onStop() {
                    ReadAlongAudioBridge.onStop?.invoke()
                    stopForegroundCompat()
                    stopSelf()
                }
            })
            session.isActive = true
            mediaSession = session
        }.onFailure { t ->
            Log.w(TAG, "Failed to initialize MediaSessionCompat: ${t.message}", t)
        }
    }

    private fun registerBecomingNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        }.onFailure { t ->
            Log.w(TAG, "Failed to register AUDIO_BECOMING_NOISY receiver: ${t.message}", t)
        }
    }

    private fun unregisterBecomingNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
            .onFailure { t -> Log.w(TAG, "Failed to unregister AUDIO_BECOMING_NOISY receiver: ${t.message}", t) }
        noisyReceiverRegistered = false
    }

    private fun updateMediaSessionState(bookTitle: String, subtitle: String, isPaused: Boolean) {
        val session = mediaSession ?: return
        runCatching {
            val actions = PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_STOP
            val state = PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(
                    if (isPaused) PlaybackStateCompat.STATE_PAUSED else PlaybackStateCompat.STATE_PLAYING,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                    1.0f
                )
                .build()
            session.setPlaybackState(state)

            val metadata = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, bookTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, subtitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "BoiPoka Studio Audiobook")
                .build()
            session.setMetadata(metadata)
        }.onFailure { t ->
            Log.w(TAG, "Failed to update MediaSession playback state/metadata: ${t.message}", t)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PLAY_PAUSE -> {
                val cb = ReadAlongAudioBridge.onTogglePlayPause
                if (cb != null) cb.invoke() else {
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_PREV_SENTENCE -> {
                val cb = ReadAlongAudioBridge.onPrevSentence
                if (cb != null) cb.invoke() else {
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_NEXT_SENTENCE -> {
                val cb = ReadAlongAudioBridge.onNextSentence
                if (cb != null) cb.invoke() else {
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                ReadAlongAudioBridge.onStop?.invoke()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val bookTitle = intent?.getStringExtra(EXTRA_BOOK_TITLE).orEmpty().ifBlank { "BoiPoka Studio" }
        val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty().ifBlank { "বাংলা Read-Along অডিওবুক চলছে" }
        val isPaused = intent?.getBooleanExtra(EXTRA_IS_PAUSED, false) ?: false

        ensureChannel()
        updateMediaSessionState(bookTitle, subtitle, isPaused)
        val notification = buildNotification(bookTitle, subtitle, isPaused)

        try {
            if (isRunningForeground) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(NOTIFICATION_ID, notification)
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                isRunningForeground = true
            }
        } catch (t: Throwable) {
            isRunningForeground = false
            Log.w(TAG, "Failed to enter foreground mediaPlayback state: ${t.message}", t)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun stopForegroundCompat() {
        isRunningForeground = false
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Read-Along Audiobook",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Lock-screen & Bluetooth controls for BoiPoka Bangla Read-Along"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(bookTitle: String, subtitle: String, isPaused: Boolean): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevPi = PendingIntent.getService(
            this,
            104,
            Intent(this, ReadAlongAudioService::class.java).setAction(ACTION_PREV_SENTENCE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val togglePi = PendingIntent.getService(
            this,
            101,
            Intent(this, ReadAlongAudioService::class.java).setAction(ACTION_TOGGLE_PLAY_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nextPi = PendingIntent.getService(
            this,
            102,
            Intent(this, ReadAlongAudioService::class.java).setAction(ACTION_NEXT_SENTENCE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this,
            103,
            Intent(this, ReadAlongAudioService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_boipoka_notify)
            .setContentTitle(bookTitle)
            .setContentText(subtitle)
            .setContentIntent(contentPi)
            .setOngoing(!isPaused)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Prev", prevPi)
            .addAction(
                if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (isPaused) "Play" else "Pause",
                togglePi
            )
            .addAction(android.R.drawable.ic_media_next, "Next", nextPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPi)

        mediaSession?.sessionToken?.let { token ->
            builder.setStyle(
                MediaStyle()
                    .setMediaSession(token)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        }

        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "boipoka_read_along_audio"
        const val NOTIFICATION_ID = 4201
        const val EXTRA_BOOK_TITLE = "extra_book_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"
        const val EXTRA_IS_PAUSED = "extra_is_paused"
        const val ACTION_PREV_SENTENCE = "com.example.action.READ_ALONG_PREV"
        const val ACTION_TOGGLE_PLAY_PAUSE = "com.example.action.READ_ALONG_TOGGLE"
        const val ACTION_NEXT_SENTENCE = "com.example.action.READ_ALONG_NEXT"
        const val ACTION_STOP = "com.example.action.READ_ALONG_STOP"

        @Volatile
        private var isRunningForeground: Boolean = false

        fun startOrUpdate(
            context: Context,
            bookTitle: String,
            subtitle: String,
            isPaused: Boolean
        ) {
            runCatching {
                val intent = Intent(context, ReadAlongAudioService::class.java).apply {
                    putExtra(EXTRA_BOOK_TITLE, bookTitle)
                    putExtra(EXTRA_SUBTITLE, subtitle)
                    putExtra(EXTRA_IS_PAUSED, isPaused)
                }
                if (isRunningForeground || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    context.startService(intent)
                } else {
                    context.startForegroundService(intent)
                }
            }.onFailure { t ->
                Log.w(TAG, "Failed to start/update ReadAlongAudioService: ${t.message}", t)
            }
        }

        fun stop(context: Context) {
            isRunningForeground = false
            runCatching {
                context.stopService(Intent(context, ReadAlongAudioService::class.java))
            }.onFailure { t ->
                Log.w(TAG, "Failed to stop ReadAlongAudioService: ${t.message}", t)
            }
        }
    }
}
