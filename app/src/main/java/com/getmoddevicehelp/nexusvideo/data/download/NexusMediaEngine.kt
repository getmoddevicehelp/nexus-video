package com.getmoddevicehelp.nexusvideo.data.download

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import java.io.File
import java.util.concurrent.Executors

@OptIn(UnstableApi::class)
object NexusMediaEngine {

    const val DOWNLOAD_NOTIFICATION_CHANNEL_ID = "nexus_video_downloads"
    private const val DOWNLOAD_CONTENT_DIRECTORY = "nexus_downloads"
    private const val MAX_PARALLEL_DOWNLOADS = 3

    @Volatile
    private var databaseProvider: DatabaseProvider? = null

    @Volatile
    private var downloadCache: Cache? = null

    @Volatile
    private var downloadManager: DownloadManager? = null

    @Volatile
    private var notificationHelper: DownloadNotificationHelper? = null

    private val httpFactory: DefaultHttpDataSource.Factory by lazy {
        DefaultHttpDataSource.Factory()
            // Keep the same broadly compatible Android browser UA used by the public resolver.
            .setUserAgent("Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
    }

    fun getHttpDataSourceFactory(): DefaultHttpDataSource.Factory = httpFactory

    fun getDatabaseProvider(context: Context): DatabaseProvider {
        return databaseProvider ?: synchronized(this) {
            databaseProvider ?: StandaloneDatabaseProvider(context.applicationContext).also {
                databaseProvider = it
            }
        }
    }

    fun getDownloadCache(context: Context): Cache {
        return downloadCache ?: synchronized(this) {
            downloadCache ?: run {
                val appContext = context.applicationContext
                val downloadDirectory = File(appContext.filesDir, DOWNLOAD_CONTENT_DIRECTORY)
                if (!downloadDirectory.exists()) {
                    downloadDirectory.mkdirs()
                }
                SimpleCache(
                    downloadDirectory,
                    NoOpCacheEvictor(),
                    getDatabaseProvider(appContext)
                ).also { downloadCache = it }
            }
        }
    }

    fun getDownloadManager(context: Context): DownloadManager {
        return downloadManager ?: synchronized(this) {
            downloadManager ?: run {
                val appContext = context.applicationContext
                DownloadManager(
                    appContext,
                    getDatabaseProvider(appContext),
                    getDownloadCache(appContext),
                    httpFactory,
                    Executors.newFixedThreadPool(MAX_PARALLEL_DOWNLOADS)
                ).apply {
                    maxParallelDownloads = MAX_PARALLEL_DOWNLOADS
                }.also { downloadManager = it }
            }
        }
    }

    fun getDownloadNotificationHelper(context: Context): DownloadNotificationHelper {
        return notificationHelper ?: synchronized(this) {
            notificationHelper ?: DownloadNotificationHelper(
                context.applicationContext,
                DOWNLOAD_NOTIFICATION_CHANNEL_ID
            ).also { notificationHelper = it }
        }
    }

    fun createPlaybackDataSourceFactory(context: Context): DataSource.Factory {
        val appContext = context.applicationContext
        val upstreamFactory = DefaultDataSource.Factory(appContext, httpFactory)
        return CacheDataSource.Factory()
            .setCache(getDownloadCache(appContext))
            .setUpstreamDataSourceFactory(upstreamFactory)
            // Keep transient online playback out of the persistent offline-download vault.
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }
}
