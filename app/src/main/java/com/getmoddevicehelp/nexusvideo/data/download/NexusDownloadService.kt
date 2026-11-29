package com.getmoddevicehelp.nexusvideo.data.download

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Scheduler
import com.getmoddevicehelp.nexusvideo.R
import com.getmoddevicehelp.nexusvideo.ui.main.MainActivity

@OptIn(UnstableApi::class)
class NexusDownloadService : DownloadService(
    FOREGROUND_NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    NexusMediaEngine.DOWNLOAD_NOTIFICATION_CHANNEL_ID,
    R.string.notification_channel_downloads_name,
    R.string.notification_channel_downloads_desc
) {

    override fun getDownloadManager(): DownloadManager {
        return NexusMediaEngine.getDownloadManager(this)
    }

    override fun getScheduler(): Scheduler {
        return PlatformScheduler(this, JOB_ID)
    }

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int
    ): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NexusMediaEngine.getDownloadNotificationHelper(this)
            .buildProgressNotification(
                this,
                R.drawable.ic_download,
                contentIntent,
                getString(R.string.notification_download_title),
                downloads,
                notMetRequirements
            )
    }

    companion object {
        private const val FOREGROUND_NOTIFICATION_ID = 4101
        private const val JOB_ID = 4102
    }
}
