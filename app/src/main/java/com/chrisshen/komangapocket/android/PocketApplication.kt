package com.chrisshen.komangapocket.android

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal class PocketApplication : Application() {
    private val transfers = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val downloads by lazy { PocketDownloads(this, transfers) }
}

internal data class PocketTransferProgress(val pages: Int = 0, val totalPages: Int = 0)

internal class PocketDownloadService : Service() {
    private val downloads get() = (application as PocketApplication).downloads
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private var observer: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        notifications.createNotificationChannel(NotificationChannel(Channel, "漫画下载", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(
            this, NotificationId, notification(downloads.foregroundProgress() ?: PocketTransferProgress()),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        observer?.cancel()
        observer = CoroutineScope(Dispatchers.Main).launch {
            snapshotFlow(downloads::foregroundProgress).collect { progress ->
                if (progress == null) stopSelf(startId)
                else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                    notifications.notify(NotificationId, notification(progress))
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        downloads.onServiceTimeout()
        stopSelf()
    }

    override fun onDestroy() {
        observer?.cancel()
        downloads.onServiceStopped()
        super.onDestroy()
    }

    private fun notification(progress: PocketTransferProgress): Notification {
        val openApp = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(this, 0, openApp, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, Channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("正在下载漫画")
            .setContentText(if (progress.totalPages > 0) "${progress.pages} / ${progress.totalPages} 页" else "正在准备章节")
            .setProgress(progress.totalPages, progress.pages, progress.totalPages == 0)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(pending)
            .build()
    }

    private companion object {
        const val Channel = "manga_downloads"
        const val NotificationId = 1
    }
}
