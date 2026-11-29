package com.getmoddevicehelp.nexusvideo

import android.app.Application
import com.getmoddevicehelp.nexusvideo.data.download.NexusDownloadTracker
import com.getmoddevicehelp.nexusvideo.data.local.NexusDatabase
import com.getmoddevicehelp.nexusvideo.data.repository.DefaultVideoRepository
import com.getmoddevicehelp.nexusvideo.data.repository.VideoRepository

class NexusApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

class AppContainer(application: Application) {
    val database: NexusDatabase by lazy {
        NexusDatabase.getInstance(application)
    }

    val downloadTracker: NexusDownloadTracker by lazy {
        NexusDownloadTracker(application)
    }

    val videoRepository: VideoRepository by lazy {
        DefaultVideoRepository(
            streamHistoryDao = database.streamHistoryDao(),
            libraryDao = database.libraryDao(),
            downloadTracker = downloadTracker
        )
    }
}
