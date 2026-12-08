package com.kinobox.movie.data.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.kinobox.movie.KinoApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initial = buildNotification(
            DownloadNotificationState(activeTitle = "Preparing vault transfer…", isActive = true)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, initial)
        }

        if (observerJob == null) {
            val manager = (application as KinoApp).downloadManager
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            observerJob = scope.launch {
                manager.notificationState.collect { state ->
                    if (state.isActive) {
                        nm.notify(NOTIFICATION_ID, buildNotification(state))
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observerJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Screenplay Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background media download progress"
            }
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: DownloadNotificationState): Notification {
        val title = state.activeTitle.ifBlank { "Screenplay Downloads" }
        val contentText = when {
            state.isPausedForNetwork -> "Paused · Waiting for network"
            state.totalBytes > 0L -> {
                val pct = ((state.downloadedBytes * 100L) / state.totalBytes).coerceIn(0L, 100L)
                val mbDone = state.downloadedBytes / (1024.0 * 1024.0)
                val mbTotal = state.totalBytes / (1024.0 * 1024.0)
                val speedMb = state.speedBps / (1024.0 * 1024.0)
                String.format("%d%% · %.1f / %.1f MB · %.1f MB/s", pct, mbDone, mbTotal, speedMb)
            }
            else -> {
                val mbDone = state.downloadedBytes / (1024.0 * 1024.0)
                String.format("%.1f MB downloaded", mbDone)
            }
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)

        if (!state.isPausedForNetwork && state.totalBytes > 0L) {
            val pct = ((state.downloadedBytes * 100L) / state.totalBytes).toInt().coerceIn(0, 100)
            builder.setProgress(100, pct, false)
        } else if (!state.isPausedForNetwork) {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "kinobox_downloads"
        const val NOTIFICATION_ID = 3501
    }
}
