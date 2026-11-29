package com.getmoddevicehelp.nexusvideo.data.repository

import com.getmoddevicehelp.nexusvideo.data.download.NexusDownloadTracker
import com.getmoddevicehelp.nexusvideo.data.local.LibraryDao
import com.getmoddevicehelp.nexusvideo.data.local.SavedFolderEntity
import com.getmoddevicehelp.nexusvideo.data.local.SavedLinkEntity
import com.getmoddevicehelp.nexusvideo.data.local.StreamHistoryDao
import com.getmoddevicehelp.nexusvideo.data.local.StreamHistoryEntity
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadItemUi
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadStatus
import com.getmoddevicehelp.nexusvideo.domain.model.LocalFolderItem
import com.getmoddevicehelp.nexusvideo.domain.model.SavedLinkItem
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.model.StreamMedia
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID

interface VideoRepository {
    val recentStreams: Flow<List<StreamMedia>>
    val savedFolders: Flow<List<LocalFolderItem>>
    val savedLinks: Flow<List<SavedLinkItem>>
    val downloads: StateFlow<List<DownloadItemUi>>
    val downloadEvents: SharedFlow<String>

    suspend fun recordStreamPlayback(url: String, title: String, format: StreamFormat)
    suspend fun deleteStreamHistory(url: String)
    suspend fun createFolder(
        name: String,
        parentFolderId: String? = null,
        treeUri: String = "",
        explicitId: String? = null
    ): LocalFolderItem
    suspend fun deleteFolder(folderId: String)
    suspend fun saveLinkToFolder(
        folderId: String,
        url: String,
        title: String,
        format: StreamFormat
    )
    suspend fun deleteSavedLink(linkId: String)
    fun startDownload(url: String, title: String, format: StreamFormat)
    fun toggleDownloadPauseResume(id: String)
    fun removeDownload(id: String)
}

class DefaultVideoRepository(
    private val streamHistoryDao: StreamHistoryDao,
    private val libraryDao: LibraryDao,
    private val downloadTracker: NexusDownloadTracker
) : VideoRepository {

    override val downloads: StateFlow<List<DownloadItemUi>> = downloadTracker.downloads
    override val downloadEvents: SharedFlow<String> = downloadTracker.events

    override val recentStreams: Flow<List<StreamMedia>> = combine(
        streamHistoryDao.observeAll(),
        downloadTracker.downloads
    ) { historyList, downloadList ->
        val completedUrls = downloadList
            .filter { it.status == DownloadStatus.COMPLETED }
            .map { it.url }
            .toSet()

        historyList.map { entity ->
            val parsedFormat = runCatching { StreamFormat.valueOf(entity.formatName) }
                .getOrDefault(StreamFormat.STREAM)
            StreamMedia(
                url = entity.url,
                title = entity.title,
                format = parsedFormat,
                lastPlayedAt = entity.lastPlayedAt,
                isOfflineAvailable = entity.url in completedUrls
            )
        }
    }

    override val savedFolders: Flow<List<LocalFolderItem>> = libraryDao.observeFolders().map { list ->
        list.map { entity ->
            LocalFolderItem(
                id = entity.id,
                name = entity.name,
                treeUri = entity.treeUri,
                videoCount = 0,
                parentFolderId = entity.parentFolderId
            )
        }
    }

    override val savedLinks: Flow<List<SavedLinkItem>> = libraryDao.observeSavedLinks().map { list ->
        list.map { entity ->
            val parsedFormat = runCatching { StreamFormat.valueOf(entity.formatName) }
                .getOrDefault(StreamFormat.STREAM)
            SavedLinkItem(
                id = entity.id,
                folderId = entity.folderId,
                url = entity.url,
                title = entity.title,
                format = parsedFormat,
                savedAt = entity.savedAt
            )
        }
    }

    override suspend fun recordStreamPlayback(url: String, title: String, format: StreamFormat) {
        streamHistoryDao.upsert(
            StreamHistoryEntity(
                url = url,
                title = title,
                formatName = format.name,
                lastPlayedAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun deleteStreamHistory(url: String) {
        streamHistoryDao.deleteByUrl(url)
    }

    override suspend fun createFolder(
        name: String,
        parentFolderId: String?,
        treeUri: String,
        explicitId: String?
    ): LocalFolderItem {
        val cleanName = name.trim().ifBlank { "Untitled Folder" }
        val folderId = explicitId ?: "folder_${UUID.randomUUID()}"
        val entity = SavedFolderEntity(
            id = folderId,
            name = cleanName,
            parentFolderId = parentFolderId,
            treeUri = treeUri,
            createdAt = System.currentTimeMillis()
        )
        libraryDao.upsertFolder(entity)
        return LocalFolderItem(
            id = entity.id,
            name = entity.name,
            treeUri = entity.treeUri,
            videoCount = 0,
            parentFolderId = entity.parentFolderId
        )
    }

    override suspend fun deleteFolder(folderId: String) {
        libraryDao.deleteLinksInFolder(folderId)
        libraryDao.deleteFolderAndChildren(folderId)
    }

    override suspend fun saveLinkToFolder(
        folderId: String,
        url: String,
        title: String,
        format: StreamFormat
    ) {
        val id = "${folderId}_${url.hashCode()}"
        libraryDao.upsertSavedLink(
            SavedLinkEntity(
                id = id,
                folderId = folderId,
                url = url,
                title = title,
                formatName = format.name,
                savedAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun deleteSavedLink(linkId: String) {
        libraryDao.deleteSavedLink(linkId)
    }

    override fun startDownload(url: String, title: String, format: StreamFormat) {
        downloadTracker.enqueueDownload(url, title, format)
    }

    override fun toggleDownloadPauseResume(id: String) {
        downloadTracker.togglePauseResume(id)
    }

    override fun removeDownload(id: String) {
        downloadTracker.removeDownload(id)
    }
}
