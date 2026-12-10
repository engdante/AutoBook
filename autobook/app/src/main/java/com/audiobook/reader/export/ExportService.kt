package com.audiobook.reader.export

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.audiobook.reader.R
import com.audiobook.reader.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the process and CPU alive while books are being turned into MP3 files. */
class ExportService : Service() {
    companion object {
        const val CHANNEL_ID = "export"
        private const val NOTIFICATION_ID = 2

        fun createChannel(ctx: Context) {
            val ch = NotificationChannel(CHANNEL_ID, "MP3 export", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress of audiobook MP3 exports"
                setShowBadge(false)
            }
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var running = false

    override fun onCreate() {
        super.onCreate()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(null), type)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoBook:export")
            .apply { setReferenceCounted(false); acquire(24 * 60 * 60 * 1000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            scope.launch {
                var last = 0L
                ExportManager.runQueue { job ->
                    val now = System.currentTimeMillis()
                    if (now - last > 2000 || job.state != ExportState.RUNNING) {
                        last = now
                        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(job))
                    }
                }
                finished()
            }
        }
        return START_NOT_STICKY
    }

    private fun finished() {
        val done = ExportManager.jobs.value.count { it.state == ExportState.DONE && System.currentTimeMillis() - it.finishedAt < 60_000 }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (done > 0) {
            // A separate, dismissible "finished" notification.
            val n = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Audiobook ready")
                .setContentText("MP3 files are in Audiobooks/${ExportManager.OUTPUT_ROOT}")
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, n)
        }
        stopSelf()
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notification(job: ExportJob?): Notification {
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(job?.let { "Creating MP3: ${it.title}" } ?: "Preparing MP3 export")
        if (job != null) {
            val eta = if (job.etaSeconds > 0) " · about ${formatDuration(job.etaSeconds)} left" else ""
            b.setContentText((job.status ?: "") + eta)
            b.setProgress(1000, (job.progress * 1000).toInt(), job.segmentsDone == 0)
        } else {
            b.setProgress(0, 0, true)
        }
        return b.build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.release()
        super.onDestroy()
    }
}

fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return when {
        h > 0 -> "${h} h ${m} min"
        m > 0 -> "$m min"
        else -> "<1 min"
    }
}
