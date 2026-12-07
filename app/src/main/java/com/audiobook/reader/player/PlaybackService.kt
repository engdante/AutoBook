package com.audiobook.reader.player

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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.audiobook.reader.R
import com.audiobook.reader.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class PlaybackService : Service() {
    companion object {
        const val CHANNEL_ID = "playback"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_TOGGLE = "toggle"
        private const val ACTION_NEXT = "next"
        private const val ACTION_PREV = "prev"
        private const val ACTION_STOP = "stop"

        fun createChannel(ctx: Context) {
            val ch = NotificationChannel(CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Audiobook playback controls"
                setShowBadge(false)
            }
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSessionCompat
    private var noisyRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) PlayerController.pause()
        }
    }

    override fun onCreate() {
        super.onCreate()
        session = MediaSessionCompat(this, "Audiobook").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = PlayerController.play()
                override fun onPause() = PlayerController.pause()
                override fun onSkipToNext() = PlayerController.next()
                override fun onSkipToPrevious() = PlayerController.previous()
                override fun onFastForward() = PlayerController.nextChapter()
                override fun onRewind() = PlayerController.previousChapter()
                override fun onStop() = PlayerController.stop()
            })
            isActive = true
        }
        // Must go foreground right away after startForegroundService().
        startInForeground(buildNotification(PlayerController.state.value))

        scope.launch {
            PlayerController.state
                .map { Triple(it.book?.meta?.id, it.playing, it.book?.segments?.getOrNull(it.current)?.chapter) }
                .distinctUntilChanged()
                .collect {
                    val st = PlayerController.state.value
                    if (st.book == null) {
                        stopSelf()
                        return@collect
                    }
                    updateSession(st)
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(st))
                    setNoisyReceiver(st.playing)
                }
        }
    }

    private fun startInForeground(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> PlayerController.toggle()
            ACTION_NEXT -> PlayerController.next()
            ACTION_PREV -> PlayerController.previous()
            ACTION_STOP -> PlayerController.stop()
        }
        return START_NOT_STICKY
    }

    private fun setNoisyReceiver(on: Boolean) {
        if (on && !noisyRegistered) {
            ContextCompat.registerReceiver(
                this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyRegistered = true
        } else if (!on && noisyRegistered) {
            unregisterReceiver(noisyReceiver)
            noisyRegistered = false
        }
    }

    private fun updateSession(st: PlayerState) {
        val book = st.book ?: return
        val chapter = book.segments.getOrNull(st.current)?.let { book.content.chapters[it.chapter].title } ?: ""
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, chapter)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, book.meta.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, book.meta.author.ifEmpty { book.meta.title })
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_FAST_FORWARD or
                        PlaybackStateCompat.ACTION_REWIND or PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (st.playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f,
                )
                .build()
        )
    }

    private fun action(action: String, req: Int): PendingIntent = PendingIntent.getService(
        this, req, Intent(this, PlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buildNotification(st: PlayerState): Notification {
        val book = st.book
        val chapter = book?.segments?.getOrNull(st.current)?.let { book.content.chapters[it.chapter].title } ?: ""
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(book?.meta?.title ?: "Audiobook")
            .setContentText(chapter)
            .setContentIntent(open)
            .setDeleteIntent(action(ACTION_STOP, 4))
            .setOnlyAlertOnce(true)
            .setOngoing(st.playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(R.drawable.ic_prev, "Previous", action(ACTION_PREV, 1))
            .addAction(
                if (st.playing) R.drawable.ic_pause else R.drawable.ic_play,
                if (st.playing) "Pause" else "Play",
                action(ACTION_TOGGLE, 2),
            )
            .addAction(R.drawable.ic_next, "Next", action(ACTION_NEXT, 3))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        setNoisyReceiver(false)
        scope.cancel()
        session.isActive = false
        session.release()
        super.onDestroy()
    }
}
