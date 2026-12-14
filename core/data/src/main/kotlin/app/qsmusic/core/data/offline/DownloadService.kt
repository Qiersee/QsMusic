package app.qsmusic.core.data.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import app.qsmusic.core.model.DownloadStatus
import app.qsmusic.core.model.UiText
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class DownloadService : Service() {
    @Inject lateinit var downloads: OfflineDownloads

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, UiText.Downloads(), NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTIFICATION_ID, build(0, 0, 0f), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (!started) {
            started = true
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            scope.launch {
                downloads.items.debounce(300).collect { items ->
                    val active = items.filter { it.status == DownloadStatus.Queued || it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Converting }
                    if (active.isEmpty()) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@collect
                    }
                    val progress = active.sumOf { it.progress.toDouble() }.toFloat() / active.size
                    val done = items.count { it.status == DownloadStatus.Done && it.createdAt >= (active.minOf { a -> a.createdAt }) }
                    manager.notify(NOTIFICATION_ID, build(active.size, done, progress))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun build(active: Int, done: Int, progress: Float): Notification {
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (active > 0) UiText.DownloadingCount(active) else UiText.Downloads())
            .apply { if (done > 0) setContentText(UiText.DownloadedCount(done)) }
            .setProgress(1000, (progress * 1000).toInt(), active > 0 && progress <= 0f)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 4002

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, DownloadService::class.java)) }
        }
    }
}
