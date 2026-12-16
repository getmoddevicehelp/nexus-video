package com.getmoddevicehelp.nexusvideo.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getmoddevicehelp.nexusvideo.data.repository.VideoRepository
import com.getmoddevicehelp.nexusvideo.data.stream.PublicPageResolver
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadItemUi
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadStatus
import com.getmoddevicehelp.nexusvideo.domain.model.LocalFolderItem
import com.getmoddevicehelp.nexusvideo.domain.model.LocalVideoItem
import com.getmoddevicehelp.nexusvideo.domain.model.MainTab
import com.getmoddevicehelp.nexusvideo.domain.model.SavedLinkItem
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.model.StreamMedia
import com.getmoddevicehelp.nexusvideo.domain.util.StreamUrlValidator
import com.getmoddevicehelp.nexusvideo.domain.util.StreamValidationResult
import com.getmoddevicehelp.nexusvideo.domain.util.ValidationError
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI

data class LocalLibraryState(
    val folders: List<LocalFolderItem> = emptyList(),
    val allVideos: List<LocalVideoItem> = emptyList(),
    val selectedFolderId: String? = null,
    val mediaStoreVideoUris: Set<String> = emptySet(),
    val mediaStoreFolderIds: Set<String> = emptySet()
) {
    val visibleVideos: List<LocalVideoItem>
        get() = if (selectedFolderId == null) {
            allVideos
        } else {
            allVideos.filter { it.folderId == selectedFolderId }
        }
}

data class MainUiState(
    val urlInput: String = "",
    val activeTab: MainTab = MainTab.RECENT,
    val recentStreams: List<StreamMedia> = emptyList(),
    val downloads: List<DownloadItemUi> = emptyList(),
    val localFolders: List<LocalFolderItem> = emptyList(),
    val localVideos: List<LocalVideoItem> = emptyList(),
    val savedLinks: List<SavedLinkItem> = emptyList(),
    val selectedFolderId: String? = null,
    val inputError: ValidationError? = null
)

sealed interface MainEffect {
    data class OpenPlayer(
        val url: String,
        val title: String,
        val format: StreamFormat
    ) : MainEffect

    data class ShowMessage(val message: String) : MainEffect
    data class RequestDownload(
        val url: String,
        val title: String,
        val format: StreamFormat
    ) : MainEffect
}

class MainViewModel(
    private val repository: VideoRepository
) : ViewModel() {

    private val urlInput = MutableStateFlow("")
    private val activeTab = MutableStateFlow(MainTab.RECENT)
    private val inputError = MutableStateFlow<ValidationError?>(null)
    private val localLibrary = MutableStateFlow(LocalLibraryState())

    private val _effects = MutableSharedFlow<MainEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<MainEffect> = _effects.asSharedFlow()

    private val savedLibraryFlow = combine(
        repository.savedFolders,
        repository.savedLinks
    ) { dbFolders, dbLinks -> dbFolders to dbLinks }

    val uiState: StateFlow<MainUiState> = combine(
        combine(urlInput, activeTab, inputError) { input, tab, error ->
            Triple(input, tab, error)
        },
        repository.recentStreams,
        repository.downloads,
        localLibrary,
        savedLibraryFlow
    ) { (input, tab, error), recent, downloads, local, (dbFolders, dbLinks) ->
        val selectedId = local.selectedFolderId
        val mergedFoldersMap = linkedMapOf<String, LocalFolderItem>()

        dbFolders.forEach { folder ->
            val videoCount = local.allVideos.count { it.folderId == folder.id }
            val linkCount = dbLinks.count { it.folderId == folder.id }
            mergedFoldersMap[folder.id] = folder.copy(videoCount = videoCount + linkCount)
        }
        local.folders.forEach { folder ->
            val videoCount = local.allVideos.count { it.folderId == folder.id }
            val linkCount = dbLinks.count { it.folderId == folder.id }
            val existing = mergedFoldersMap[folder.id]
            mergedFoldersMap[folder.id] = (existing ?: folder).copy(
                videoCount = videoCount + linkCount,
                treeUri = folder.treeUri.ifBlank { existing?.treeUri.orEmpty() }
            )
        }

        val visibleLinks = if (selectedId == null) {
            dbLinks
        } else {
            val childFolderIds = mergedFoldersMap.values
                .filter { it.parentFolderId == selectedId }
                .map { it.id }
                .toSet()
            dbLinks.filter { it.folderId == selectedId || it.folderId in childFolderIds }
        }

        val visibleVideos = if (selectedId == null) {
            local.allVideos
        } else {
            val childFolderIds = mergedFoldersMap.values
                .filter { it.parentFolderId == selectedId }
                .map { it.id }
                .toSet()
            local.allVideos.filter { it.folderId == selectedId || it.folderId in childFolderIds }
        }

        MainUiState(
            urlInput = input,
            activeTab = tab,
            recentStreams = recent,
            downloads = downloads,
            localFolders = mergedFoldersMap.values.toList(),
            localVideos = visibleVideos,
            savedLinks = visibleLinks,
            selectedFolderId = selectedId,
            inputError = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState()
    )

    init {
        viewModelScope.launch {
            repository.downloadEvents.collect { msg ->
                _effects.emit(MainEffect.ShowMessage(msg))
            }
        }
    }

    fun onUrlInputChanged(text: String) {
        if (urlInput.value != text) {
            urlInput.value = text
        }
        if (inputError.value != null) {
            inputError.value = null
        }
    }

    fun clearUrlInput() {
        urlInput.value = ""
        inputError.value = null
    }

    fun selectTab(tab: MainTab) {
        activeTab.value = tab
    }

    fun setMediaStoreVideos(videos: List<LocalVideoItem>) {
        localLibrary.update { state ->
            // Replace the previous MediaStore snapshot, including when the new scan is empty.
            // Keep videos and folders added through the picker or Storage Access Framework.
            val retainedVideos = state.allVideos.filterNot { it.uri in state.mediaStoreVideoUris }
            val mergedVideos = (retainedVideos + videos).distinctBy { it.uri }
            val mediaBuckets = videos.groupBy { it.folderId }.map { (bucketId, bucketVideos) ->
                LocalFolderItem(
                    id = bucketId,
                    name = bucketVideos.first().folderName,
                    treeUri = "",
                    videoCount = bucketVideos.size
                )
            }
            val retainedFolders = state.folders.filterNot { it.id in state.mediaStoreFolderIds }
            val mergedFolders = (retainedFolders + mediaBuckets).distinctBy { it.id }
            val newFolderIds = mediaBuckets.map { it.id }.toSet()
            state.copy(
                folders = mergedFolders,
                allVideos = mergedVideos,
                selectedFolderId = state.selectedFolderId?.takeUnless {
                    it in state.mediaStoreFolderIds && it !in newFolderIds
                },
                mediaStoreVideoUris = videos.map { it.uri }.toSet(),
                mediaStoreFolderIds = newFolderIds
            )
        }
    }

    fun createCustomFolder(name: String, parentFolderId: String? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val created = repository.createFolder(
                name = trimmed,
                parentFolderId = parentFolderId
            )
            localLibrary.update { it.copy(selectedFolderId = created.id) }
            activeTab.value = MainTab.LOCAL
        }
    }

    fun saveLinkToFolder(folderId: String, rawUrl: String, customTitle: String? = null) {
        when (val result = StreamUrlValidator.normalizeAndValidate(rawUrl)) {
            is StreamValidationResult.Valid -> {
                inputError.value = null
                val title = customTitle?.trim()?.ifBlank { result.title } ?: result.title
                viewModelScope.launch {
                    repository.saveLinkToFolder(
                        folderId = folderId,
                        url = result.url,
                        title = title,
                        format = result.format
                    )
                    localLibrary.update { it.copy(selectedFolderId = folderId) }
                    activeTab.value = MainTab.LOCAL
                }
            }

            is StreamValidationResult.Invalid -> {
                inputError.value = result.reason
            }
        }
    }

    fun onPlaySavedLink(link: SavedLinkItem) {
        playValidatedStream(link.url, link.title, link.format)
    }

    fun onDeleteSavedLink(link: SavedLinkItem) {
        viewModelScope.launch {
            repository.deleteSavedLink(link.id)
        }
    }

    fun restoreLocalFolder(folder: LocalFolderItem, videos: List<LocalVideoItem>) {
        localLibrary.update { state ->
            val folders = (state.folders.filterNot { it.id == folder.id } + folder)
                .sortedBy { it.name.lowercase() }
            val restoredVideos = (state.allVideos.filterNot { it.folderId == folder.id } + videos)
                .distinctBy { it.uri }
            state.copy(folders = folders, allVideos = restoredVideos)
        }
    }

    fun addLocalFolder(folder: LocalFolderItem, videos: List<LocalVideoItem>) {
        localLibrary.update { state ->
            val mergedFolders = (state.folders.filterNot { it.id == folder.id } + folder)
                .sortedBy { it.name.lowercase() }
            val mergedVideos = (state.allVideos.filterNot { it.folderId == folder.id } + videos)
                .distinctBy { it.uri }
            state.copy(
                folders = mergedFolders,
                allVideos = mergedVideos,
                selectedFolderId = folder.id
            )
        }
        viewModelScope.launch {
            repository.createFolder(
                name = folder.name,
                parentFolderId = folder.parentFolderId,
                treeUri = folder.treeUri,
                explicitId = folder.id
            )
        }
        activeTab.value = MainTab.LOCAL
    }

    fun addPickedLocalVideo(video: LocalVideoItem) {
        localLibrary.update { state ->
            val updatedVideos = (listOf(video) + state.allVideos).distinctBy { it.uri }
            val existingFolder = state.folders.find { it.id == video.folderId }
            val folderCount = updatedVideos.count { it.folderId == video.folderId }
            val updatedFolder = (existingFolder ?: LocalFolderItem(
                id = video.folderId,
                name = video.folderName,
                treeUri = "",
                videoCount = folderCount
            )).copy(videoCount = folderCount)
            val updatedFolders = state.folders.filterNot { it.id == video.folderId } + updatedFolder
            state.copy(
                folders = updatedFolders,
                allVideos = updatedVideos
            )
        }
        activeTab.value = MainTab.LOCAL
    }

    fun selectLocalFolder(folderId: String?) {
        localLibrary.update { it.copy(selectedFolderId = folderId) }
    }

    fun onPlayLocalVideo(video: LocalVideoItem) {
        viewModelScope.launch {
            // Detect the media type from the actual content URI/path, never from its display title.
            val format = StreamUrlValidator.detectFormat(video.uri)
            _effects.emit(
                MainEffect.OpenPlayer(
                    url = video.uri,
                    title = video.title,
                    format = format
                )
            )
        }
    }

    fun pasteUrlFromClipboard(clipboardText: String?) {
        val trimmed = clipboardText?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            inputError.value = ValidationError.EMPTY
            return
        }
        urlInput.value = trimmed
        inputError.value = null
    }

    fun autoDetectClipboardUrl(clipboardText: String?) {
        if (urlInput.value.isNotBlank()) return
        val candidate = clipboardText?.trim().orEmpty()
        if (candidate.isEmpty()) return
        if (StreamUrlValidator.normalizeAndValidate(candidate) is StreamValidationResult.Valid) {
            urlInput.value = candidate
            inputError.value = null
        }
    }

    fun onPasteAndPlayClicked(clipboardText: String?) {
        val current = urlInput.value.trim()
        val candidate = if (current.isEmpty()) {
            val clipped = clipboardText?.trim().orEmpty()
            if (clipped.isNotEmpty()) {
                urlInput.value = clipped
            }
            clipped
        } else {
            current
        }

        when (val result = StreamUrlValidator.normalizeAndValidate(candidate)) {
            is StreamValidationResult.Valid -> {
                inputError.value = null
                playValidatedStream(result.url, result.title, result.format)
            }

            is StreamValidationResult.Invalid -> {
                inputError.value = result.reason
            }
        }
    }

    fun onDownloadInputClicked() {
        when (val result = StreamUrlValidator.normalizeAndValidate(urlInput.value)) {
            is StreamValidationResult.Valid -> {
                inputError.value = null
                viewModelScope.launch {
                    val resolved = PublicPageResolver.resolve(result.url)
                    if (resolved == null) {
                        _effects.emit(MainEffect.ShowMessage("এই পেজে সরাসরি পাওয়া যায় এমন MP4/HLS/DASH ভিডিও নেই। লগইন, DRM বা anti-bot সুরক্ষা NEXUS বাইপাস করবে না।"))
                        return@launch
                    }
                    val resolvedTitle = resolved.title.ifBlank { result.title }
                    repository.recordStreamPlayback(resolved.url, resolvedTitle, resolved.format)
                    _effects.emit(MainEffect.RequestDownload(resolved.url, resolvedTitle, resolved.format))
                }
                activeTab.value = MainTab.DOWNLOADS
            }

            is StreamValidationResult.Invalid -> {
                inputError.value = result.reason
            }
        }
    }

    fun enqueueValidatedDownload(url: String, title: String, format: StreamFormat) {
        repository.startDownload(url, title, format)
    }

    fun onPlayStream(stream: StreamMedia) {
        playValidatedStream(stream.url, stream.title, stream.format)
    }

    fun onDownloadStream(stream: StreamMedia) {
        viewModelScope.launch {
            // History can contain links saved by older builds before page resolution.
            // Resolve them through the same path as the main Download action.
            val resolved = PublicPageResolver.resolve(stream.url)
            if (resolved == null) {
                _effects.emit(MainEffect.ShowMessage("এই লিংক থেকে সরাসরি ডাউনলোডযোগ্য MP4/HLS/DASH পাওয়া যায়নি।"))
                return@launch
            }
            val resolvedTitle = resolved.title.ifBlank { stream.title }
            repository.recordStreamPlayback(resolved.url, resolvedTitle, resolved.format)
            _effects.emit(MainEffect.RequestDownload(resolved.url, resolvedTitle, resolved.format))
            activeTab.value = MainTab.DOWNLOADS
        }
    }

    fun onDeleteStream(stream: StreamMedia) {
        viewModelScope.launch {
            repository.deleteStreamHistory(stream.url)
        }
    }

    fun onPlayDownload(item: DownloadItemUi) {
        if (item.status == DownloadStatus.COMPLETED) {
            // A completed DownloadManager entry is already a verified offline resource.
            // Do not send it through a public-page resolver or require network access.
            viewModelScope.launch {
                _effects.emit(MainEffect.OpenPlayer(item.url, item.title, item.format))
            }
        } else {
            playValidatedStream(item.url, item.title, item.format)
        }
    }

    fun onTogglePauseResumeDownload(item: DownloadItemUi) {
        repository.toggleDownloadPauseResume(item.id)
    }

    fun onRemoveDownload(item: DownloadItemUi) {
        repository.removeDownload(item.id)
    }

    private fun playValidatedStream(url: String, title: String, format: StreamFormat) {
        viewModelScope.launch {
            // Android content/file URIs are local media, not web pages. Keep them on
            // Media3's content/file DataSource path instead of invoking URL resolvers.
            if (url.startsWith("content://", ignoreCase = true) ||
                url.startsWith("file://", ignoreCase = true)
            ) {
                _effects.emit(MainEffect.OpenPlayer(url, title, format))
                return@launch
            }

            val resolved = PublicPageResolver.resolve(url)
            if (resolved == null) {
                _effects.emit(MainEffect.ShowMessage("সরাসরি playable MP4/HLS/DASH stream পাওয়া যায়নি। Public page resolver শুধু প্রকাশ্য media URL ধরতে পারে; login/DRM/anti-bot সুরক্ষা bypass করে না।"))
                return@launch
            }
            val resolvedTitle = resolved.title.ifBlank { title }
            repository.recordStreamPlayback(resolved.url, resolvedTitle, resolved.format)
            _effects.emit(MainEffect.OpenPlayer(resolved.url, resolvedTitle, resolved.format))
        }
    }

    private fun isFacebookVideoPage(rawUrl: String): Boolean {
        val host = runCatching { URI(rawUrl).host?.lowercase() }.getOrNull() ?: return false
        return host == "facebook.com" || host.endsWith(".facebook.com") ||
            host == "fb.watch" || host.endsWith(".fb.watch")
    }

    class Factory(private val repository: VideoRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                return MainViewModel(repository) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
