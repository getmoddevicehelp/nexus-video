package com.getmoddevicehelp.nexusvideo.data.download

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadItemUi
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadStatus
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.util.StreamUrlValidator
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class NexusDownloadTracker(private val context: Context) {

    private val appContext = context.applicationContext
    private val downloadManager: DownloadManager = NexusMediaEngine.getDownloadManager(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _downloads = MutableStateFlow<List<DownloadItemUi>>(emptyList())
    val downloads: StateFlow<List<DownloadItemUi>> = _downloads.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var pollingJob: Job? = null
    private val exportingIds = ConcurrentHashMap.newKeySet<String>()

    private val listener = object : DownloadManager.Listener {
        override fun onInitialized(downloadManager: DownloadManager) {
            refreshDownloads()
        }

        override fun onDownloadChanged(
            downloadManager: DownloadManager,
            download: Download,
            finalException: Exception?
        ) {
            refreshDownloads()
            ensureProgressPolling()
            if (download.state == Download.STATE_COMPLETED) {
                exportCompletedMp4(download)
            }
            if (download.state == Download.STATE_FAILED && finalException != null) {
                _events.tryEmit(finalException.message ?: "Download failed")
            }
        }

        override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
            refreshDownloads()
        }
    }

    init {
        downloadManager.addListener(listener)
        refreshDownloads()
        ensureProgressPolling()
    }

    fun enqueueDownload(url: String, title: String, format: StreamFormat) {
        val existing = runCatching { downloadManager.downloadIndex.getDownload(url) }.getOrNull()
        if (existing != null && existing.state == Download.STATE_COMPLETED) {
            _events.tryEmit("Already downloaded for offline playback")
            return
        }

        if (format == StreamFormat.HLS_M3U8) {
            enqueueHlsDownload(url, title)
        } else {
            val mimeType = if (format == StreamFormat.MP4) MimeTypes.VIDEO_MP4 else null
            val requestBuilder = DownloadRequest.Builder(url, Uri.parse(url))
                .setData(title.toByteArray(Charsets.UTF_8))
            if (mimeType != null) {
                requestBuilder.setMimeType(mimeType)
            }
            sendAddDownload(requestBuilder.build())
        }
    }

    private fun enqueueHlsDownload(url: String, title: String) {
        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()

        val helper = DownloadHelper.Factory()
            .setRenderersFactory(DefaultRenderersFactory(appContext))
            .setDataSourceFactory(NexusMediaEngine.getHttpDataSourceFactory())
            .create(mediaItem)

        helper.prepare(object : DownloadHelper.Callback {
            override fun onPrepared(helper: DownloadHelper, tracksInfoNotUsed: Boolean) {
                val request = helper.getDownloadRequest(
                    url,
                    title.toByteArray(Charsets.UTF_8)
                )
                helper.release()
                sendAddDownload(request)
            }

            override fun onPrepareError(helper: DownloadHelper, e: IOException) {
                helper.release()
                _events.tryEmit(e.message ?: "Failed to parse M3U8 playlist for download")
            }
        })
    }

    private fun sendAddDownload(request: DownloadRequest) {
        DownloadService.sendAddDownload(
            appContext,
            NexusDownloadService::class.java,
            request,
            /* foreground = */ false
        )
        refreshDownloads()
        ensureProgressPolling()
    }

    fun togglePauseResume(id: String) {
        val current = runCatching { downloadManager.downloadIndex.getDownload(id) }.getOrNull()
            ?: return
        when (current.state) {
            Download.STATE_STOPPED -> {
                DownloadService.sendSetStopReason(
                    appContext,
                    NexusDownloadService::class.java,
                    id,
                    Download.STOP_REASON_NONE,
                    false
                )
            }

            Download.STATE_QUEUED,
            Download.STATE_DOWNLOADING -> {
                DownloadService.sendSetStopReason(
                    appContext,
                    NexusDownloadService::class.java,
                    id,
                    STOP_REASON_USER_PAUSED,
                    false
                )
            }

            Download.STATE_FAILED -> {
                DownloadService.sendAddDownload(
                    appContext,
                    NexusDownloadService::class.java,
                    current.request,
                    false
                )
            }

            else -> Unit
        }
        refreshDownloads()
    }

    fun removeDownload(id: String) {
        DownloadService.sendRemoveDownload(
            appContext,
            NexusDownloadService::class.java,
            id,
            false
        )
        refreshDownloads()
    }

    fun getPlayableMediaItem(url: String, title: String? = null): Pair<MediaItem, Boolean> {
        val download = runCatching { downloadManager.downloadIndex.getDownload(url) }.getOrNull()
        if (download != null && download.state == Download.STATE_COMPLETED) {
            return download.request.toMediaItem() to true
        }

        val format = StreamUrlValidator.detectFormat(url)
        val builder = MediaItem.Builder()
            .setUri(url)
        if (format == StreamFormat.HLS_M3U8) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        } else if (format == StreamFormat.MP4) {
            builder.setMimeType(MimeTypes.VIDEO_MP4)
        }
        if (!title.isNullOrBlank()) {
            builder.setMediaId(url)
        }
        return builder.build() to false
    }

    fun isDownloaded(url: String): Boolean {
        val download = runCatching { downloadManager.downloadIndex.getDownload(url) }.getOrNull()
        return download?.state == Download.STATE_COMPLETED
    }

    fun refreshDownloads() {
        val list = mutableListOf<DownloadItemUi>()
        runCatching {
            downloadManager.downloadIndex.getDownloads().use { cursor ->
                while (cursor.moveToNext()) {
                    list.add(cursor.download.toUiModel())
                }
            }
        }
        _downloads.value = list.sortedByDescending { it.status == DownloadStatus.DOWNLOADING }
    }

    private fun exportCompletedMp4(download: Download) {
        if (download.request.mimeType != MimeTypes.VIDEO_MP4 &&
            StreamUrlValidator.detectFormat(download.request.uri.toString()) != StreamFormat.MP4
        ) return
        val treeText = appContext.getSharedPreferences("nexus_download_settings", Context.MODE_PRIVATE)
            .getString("download_tree_uri", null) ?: return
        val prefs = appContext.getSharedPreferences("nexus_download_exports", Context.MODE_PRIVATE)
        if (prefs.getBoolean(download.request.id, false)) return
        if (!exportingIds.add(download.request.id)) return

        scope.launch(Dispatchers.IO) {
            try {
                val treeUri = Uri.parse(treeText)
                val rootId = DocumentsContract.getTreeDocumentId(treeUri)
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
                val safeName = download.request.data.takeIf { it.isNotEmpty() }
                    ?.toString(Charsets.UTF_8)?.trim().orEmpty()
                    .ifBlank { "NEXUS_VIDEO_${download.request.id.take(8)}" }
                    .replace("/", "_").replace("\\", "_")
                    .take(90)
                    .let { if (it.endsWith(".mp4", true)) it else "$it.mp4" }
                val target = DocumentsContract.createDocument(
                    appContext.contentResolver, parentUri, "video/mp4", safeName
                ) ?: throw IOException("Could not create destination file")
                try {
                    val source = CacheDataSource.Factory()
                        .setCache(NexusMediaEngine.getDownloadCache(appContext))
                        .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE)
                        .createDataSource()
                    appContext.contentResolver.openOutputStream(target, "w")?.use { output ->
                        source.open(DataSpec(download.request.uri))
                        try {
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = source.read(buffer, 0, buffer.size)
                                if (count == -1) break
                                output.write(buffer, 0, count)
                            }
                            output.flush()
                        } finally {
                            source.close()
                        }
                    } ?: throw IOException("Could not open destination file")
                    prefs.edit().putBoolean(download.request.id, true).apply()
                    _events.emit("Saved to selected storage folder: $safeName")
                } catch (error: Exception) {
                    runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, target) }
                    throw error
                }
            } catch (error: Exception) {
                _events.emit("Download completed in app storage; export failed: ${error.message ?: "unknown error"}")
            } finally {
                exportingIds.remove(download.request.id)
            }
        }
    }

    private fun ensureProgressPolling() {
        val hasActive = downloadManager.currentDownloads.isNotEmpty()
        if (!hasActive) {
            pollingJob?.cancel()
            pollingJob = null
            return
        }
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            while (isActive && downloadManager.currentDownloads.isNotEmpty()) {
                refreshDownloads()
                delay(500L)
            }
            refreshDownloads()
        }
    }

    private fun Download.toUiModel(): DownloadItemUi {
        val url = request.uri.toString()
        val decodedTitle = request.data.takeIf { it.isNotEmpty() }
            ?.toString(Charsets.UTF_8)
            ?.takeIf { it.isNotBlank() }
            ?: run {
                val parsed = StreamUrlValidator.normalizeAndValidate(url)
                if (parsed is com.getmoddevicehelp.nexusvideo.domain.util.StreamValidationResult.Valid) {
                    parsed.title
                } else {
                    url
                }
            }

        val format = when (request.mimeType) {
            MimeTypes.APPLICATION_M3U8 -> StreamFormat.HLS_M3U8
            MimeTypes.VIDEO_MP4 -> StreamFormat.MP4
            else -> StreamUrlValidator.detectFormat(url)
        }

        val status = when (state) {
            Download.STATE_QUEUED -> DownloadStatus.QUEUED
            Download.STATE_STOPPED -> DownloadStatus.PAUSED
            Download.STATE_DOWNLOADING -> DownloadStatus.DOWNLOADING
            Download.STATE_COMPLETED -> DownloadStatus.COMPLETED
            Download.STATE_FAILED -> DownloadStatus.FAILED
            Download.STATE_REMOVING,
            Download.STATE_RESTARTING -> DownloadStatus.REMOVING
            else -> DownloadStatus.QUEUED
        }

        val pct = if (percentDownloaded >= 0f) percentDownloaded.roundToInt().coerceIn(0, 100) else 0

        return DownloadItemUi(
            id = request.id,
            url = url,
            title = decodedTitle,
            format = format,
            status = status,
            progressPercent = pct,
            bytesDownloaded = bytesDownloaded
        )
    }

    companion object {
        private const val STOP_REASON_USER_PAUSED = 1
    }
}
