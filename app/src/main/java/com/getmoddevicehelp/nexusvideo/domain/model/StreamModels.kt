package com.getmoddevicehelp.nexusvideo.domain.model

enum class StreamFormat {
    MP4,
    WEBM,
    HLS_M3U8,
    DASH_MPD,
    STREAM
}

data class StreamMedia(
    val url: String,
    val title: String,
    val format: StreamFormat,
    val lastPlayedAt: Long,
    val isOfflineAvailable: Boolean = false
)

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    REMOVING
}

data class DownloadItemUi(
    val id: String,
    val url: String,
    val title: String,
    val format: StreamFormat,
    val status: DownloadStatus,
    val progressPercent: Int,
    val bytesDownloaded: Long
)

data class LocalFolderItem(
    val id: String,
    val name: String,
    val treeUri: String = "",
    val videoCount: Int = 0,
    val parentFolderId: String? = null
)

data class LocalVideoItem(
    val uri: String,
    val title: String,
    val folderId: String,
    val folderName: String,
    val sizeBytes: Long
)

data class SavedLinkItem(
    val id: String,
    val folderId: String,
    val url: String,
    val title: String,
    val format: StreamFormat,
    val savedAt: Long
)

enum class MainTab {
    RECENT,
    LOCAL,
    DOWNLOADS
}

enum class VideoResizeMode {
    FIT,
    FILL,
    ZOOM
}
