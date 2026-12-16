package com.getmoddevicehelp.nexusvideo.ui.main

import com.getmoddevicehelp.nexusvideo.data.repository.VideoRepository
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadItemUi
import com.getmoddevicehelp.nexusvideo.domain.model.DownloadStatus
import com.getmoddevicehelp.nexusvideo.domain.model.LocalFolderItem
import com.getmoddevicehelp.nexusvideo.domain.model.LocalVideoItem
import com.getmoddevicehelp.nexusvideo.domain.model.MainTab
import com.getmoddevicehelp.nexusvideo.domain.model.SavedLinkItem
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.model.StreamMedia
import com.getmoddevicehelp.nexusvideo.domain.util.ValidationError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeVideoRepository
    private lateinit var viewModel: MainViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeVideoRepository()
        viewModel = MainViewModel(repository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `paste and play uses clipboard when input is blank and opens player`() = runTest {
        val effects = mutableListOf<MainEffect>()
        val collectJob = launch { viewModel.effects.collect { effects.add(it) } }
        val stateJob = launch { viewModel.uiState.collect {} }

        viewModel.onPasteAndPlayClicked("https://cdn.example.com/live/stream.m3u8")
        advanceUntilIdle()

        assertEquals(1, repository.recordedStreams.size)
        assertEquals(StreamFormat.HLS_M3U8, repository.recordedStreams.first().format)
        assertTrue(effects.any {
            it is MainEffect.OpenPlayer &&
                it.url == "https://cdn.example.com/live/stream.m3u8" &&
                it.format == StreamFormat.HLS_M3U8
        })

        collectJob.cancel()
        stateJob.cancel()
    }

    @Test
    fun `completed offline download opens directly without page resolution`() = runTest {
        val effects = mutableListOf<MainEffect>()
        val collectJob = launch { viewModel.effects.collect { effects.add(it) } }

        val item = DownloadItemUi(
            id = "https://example.com/watch/opaque",
            url = "https://example.com/watch/opaque",
            title = "Offline video",
            format = StreamFormat.MP4,
            status = DownloadStatus.COMPLETED,
            progressPercent = 100,
            bytesDownloaded = 4096L
        )
        viewModel.onPlayDownload(item)
        advanceUntilIdle()

        assertTrue(effects.any {
            it is MainEffect.OpenPlayer &&
                it.url == item.url &&
                it.title == item.title &&
                it.format == item.format
        })
        assertTrue(repository.recordedStreams.isEmpty())
        collectJob.cancel()
    }

    @Test
    fun `content uri playback bypasses web page resolver`() = runTest {
        val effects = mutableListOf<MainEffect>()
        val collectJob = launch { viewModel.effects.collect { effects.add(it) } }

        viewModel.onUrlInputChanged("content://media/external/video/123.mp4")
        viewModel.onPasteAndPlayClicked(null)
        advanceUntilIdle()

        assertTrue(effects.any {
            it is MainEffect.OpenPlayer &&
                it.url == "content://media/external/video/123.mp4" &&
                it.format == StreamFormat.MP4
        })
        assertTrue(repository.recordedStreams.isEmpty())
        collectJob.cancel()
    }

    @Test
    fun `invalid url sets validation error without opening player`() = runTest {
        val stateJob = launch { viewModel.uiState.collect {} }
        viewModel.onUrlInputChanged("not_a_valid_url")
        viewModel.onPasteAndPlayClicked(null)
        advanceUntilIdle()

        assertEquals(ValidationError.INVALID_SCHEME, viewModel.uiState.value.inputError)
        assertTrue(repository.recordedStreams.isEmpty())
        stateJob.cancel()
    }

    @Test
    fun `download input switches to downloads tab and emits RequestDownload`() = runTest {
        val effects = mutableListOf<MainEffect>()
        val collectJob = launch { viewModel.effects.collect { effects.add(it) } }
        val stateJob = launch { viewModel.uiState.collect {} }

        viewModel.onUrlInputChanged("https://cdn.example.com/sample.mp4")
        viewModel.onDownloadInputClicked()
        advanceUntilIdle()

        assertEquals(MainTab.DOWNLOADS, viewModel.uiState.value.activeTab)
        assertTrue(effects.any {
            it is MainEffect.RequestDownload &&
                it.url == "https://cdn.example.com/sample.mp4" &&
                it.format == StreamFormat.MP4
        })

        collectJob.cancel()
        stateJob.cancel()
    }

    @Test
    fun `local tab and folder selection filters visible local videos`() = runTest {
        val stateJob = launch { viewModel.uiState.collect {} }

        val folderA = LocalFolderItem(id = "f1", name = "Movies", treeUri = "content://a", videoCount = 1)
        val folderB = LocalFolderItem(id = "f2", name = "Clips", treeUri = "content://b", videoCount = 1)
        val vidA = LocalVideoItem("content://a/1.mp4", "movie.mp4", "f1", "Movies", 1024L)
        val vidB = LocalVideoItem("content://b/2.mp4", "clip.mp4", "f2", "Clips", 512L)

        viewModel.addLocalFolder(folderA, listOf(vidA))
        viewModel.addLocalFolder(folderB, listOf(vidB))
        advanceUntilIdle()

        assertEquals(MainTab.LOCAL, viewModel.uiState.value.activeTab)
        assertEquals("f2", viewModel.uiState.value.selectedFolderId)
        assertEquals(listOf(vidB), viewModel.uiState.value.localVideos)

        viewModel.selectLocalFolder(null)
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.localVideos.size)

        stateJob.cancel()
    }

    @Test
    fun `MediaStore refresh replaces stale results and clears removed videos`() = runTest {
        val stateJob = launch { viewModel.uiState.collect {} }
        val first = LocalVideoItem(
            uri = "content://media/external/video/1",
            title = "first.mp4",
            folderId = "camera_bucket",
            folderName = "Camera",
            sizeBytes = 100L
        )
        val refreshed = LocalVideoItem(
            uri = "content://media/external/video/2",
            title = "second.mp4",
            folderId = "camera_bucket",
            folderName = "Camera",
            sizeBytes = 200L
        )

        viewModel.setMediaStoreVideos(listOf(first))
        advanceUntilIdle()
        assertEquals(listOf(first), viewModel.uiState.value.localVideos)

        viewModel.setMediaStoreVideos(listOf(refreshed))
        advanceUntilIdle()
        assertEquals(listOf(refreshed), viewModel.uiState.value.localVideos)

        viewModel.setMediaStoreVideos(emptyList())
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.localVideos.isEmpty())
        assertTrue(viewModel.uiState.value.localFolders.none { it.id == "camera_bucket" })

        stateJob.cancel()
    }

    @Test
    fun `creating folder, subfolder and saving link persists and filters hierarchically`() = runTest {
        val stateJob = launch { viewModel.uiState.collect {} }

        viewModel.createCustomFolder("Action")
        advanceUntilIdle()
        val parentId = viewModel.uiState.value.localFolders.first { it.name == "Action" }.id

        viewModel.createCustomFolder("Trailers", parentFolderId = parentId)
        advanceUntilIdle()
        val subId = viewModel.uiState.value.localFolders.first { it.name == "Trailers" }.id

        viewModel.saveLinkToFolder(subId, "https://cdn.example.com/trailer.m3u8")
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.savedLinks.size)
        assertEquals(subId, viewModel.uiState.value.savedLinks.first().folderId)

        viewModel.selectLocalFolder(parentId)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.savedLinks.size)

        stateJob.cancel()
    }

    private class FakeVideoRepository : VideoRepository {
        private val _recent = MutableStateFlow<List<StreamMedia>>(emptyList())
        private val _folders = MutableStateFlow<List<LocalFolderItem>>(emptyList())
        private val _links = MutableStateFlow<List<SavedLinkItem>>(emptyList())
        private val _downloads = MutableStateFlow<List<DownloadItemUi>>(emptyList())
        private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
        private var folderSeq = 0

        val recordedStreams = mutableListOf<StreamMedia>()

        override val recentStreams: Flow<List<StreamMedia>> = _recent
        override val savedFolders: Flow<List<LocalFolderItem>> = _folders
        override val savedLinks: Flow<List<SavedLinkItem>> = _links
        override val downloads: StateFlow<List<DownloadItemUi>> = _downloads
        override val downloadEvents: SharedFlow<String> = _events

        override suspend fun recordStreamPlayback(url: String, title: String, format: StreamFormat) {
            val item = StreamMedia(url, title, format, 1000L)
            recordedStreams.add(item)
            _recent.value = recordedStreams.toList()
        }

        override suspend fun deleteStreamHistory(url: String) {
            recordedStreams.removeAll { it.url == url }
            _recent.value = recordedStreams.toList()
        }

        override suspend fun createFolder(
            name: String,
            parentFolderId: String?,
            treeUri: String,
            explicitId: String?
        ): LocalFolderItem {
            folderSeq += 1
            val folder = LocalFolderItem(
                id = explicitId ?: "fake_folder_$folderSeq",
                name = name,
                treeUri = treeUri,
                videoCount = 0,
                parentFolderId = parentFolderId
            )
            _folders.value = _folders.value.filterNot { it.id == folder.id } + folder
            return folder
        }

        override suspend fun deleteFolder(folderId: String) {
            _folders.value = _folders.value.filterNot { it.id == folderId || it.parentFolderId == folderId }
            _links.value = _links.value.filterNot { it.folderId == folderId }
        }

        override suspend fun saveLinkToFolder(
            folderId: String,
            url: String,
            title: String,
            format: StreamFormat
        ) {
            val link = SavedLinkItem(
                id = "${folderId}_${url.hashCode()}",
                folderId = folderId,
                url = url,
                title = title,
                format = format,
                savedAt = 2000L
            )
            _links.value = _links.value.filterNot { it.id == link.id } + link
        }

        override suspend fun deleteSavedLink(linkId: String) {
            _links.value = _links.value.filterNot { it.id == linkId }
        }

        override fun startDownload(url: String, title: String, format: StreamFormat) = Unit
        override fun toggleDownloadPauseResume(id: String) = Unit
        override fun removeDownload(id: String) = Unit
    }
}
