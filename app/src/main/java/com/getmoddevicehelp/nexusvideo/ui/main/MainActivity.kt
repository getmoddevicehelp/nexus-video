package com.getmoddevicehelp.nexusvideo.ui.main

import android.Manifest
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.getmoddevicehelp.nexusvideo.NexusApplication
import com.getmoddevicehelp.nexusvideo.R
import com.getmoddevicehelp.nexusvideo.databinding.ActivityMainBinding
import com.getmoddevicehelp.nexusvideo.domain.model.LocalFolderItem
import com.getmoddevicehelp.nexusvideo.domain.model.LocalVideoItem
import com.getmoddevicehelp.nexusvideo.domain.model.MainTab
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.util.StreamUrlValidator
import com.getmoddevicehelp.nexusvideo.domain.util.StreamValidationResult
import com.getmoddevicehelp.nexusvideo.domain.util.ValidationError
import com.getmoddevicehelp.nexusvideo.ui.legal.AboutLegalDialog
import com.getmoddevicehelp.nexusvideo.ui.player.PlayerActivity
import com.getmoddevicehelp.nexusvideo.ui.player.WebPageActivity
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val viewModel: MainViewModel by viewModels {
        val app = application as NexusApplication
        MainViewModel.Factory(app.container.videoRepository)
    }

    private lateinit var recentAdapter: StreamHistoryAdapter
    private lateinit var savedLinksAdapter: SavedLinksAdapter
    private lateinit var localVideosAdapter: LocalVideosAdapter
    private lateinit var downloadsAdapter: DownloadsAdapter

    private var pendingDownload: Triple<String, String, StreamFormat>? = null
    private var mediaPermissionRequestInFlight = false

    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        mediaPermissionRequestInFlight = false
        if (hasMediaReadPermission()) {
            loadMediaStoreVideos()
        } else {
            showMessage("Allow video access to scan your library, or pick a video/folder manually.")
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingDownload?.let { (url, title, format) ->
            pendingDownload = null
            dispatchDownload(url, title, format)
        }
    }

    private val pickLocalVideoLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val item = resolvePickedVideo(uri)
                viewModel.addPickedLocalVideo(item)
            }
        }
    }

    private val pickLocalFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            lifecycleScope.launch {
                val (folder, videos) = scanFolderTree(treeUri)
                viewModel.addLocalFolder(folder, videos)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyEdgeToEdgeInsets()
        setupLists()
        setupInteractions()
        observeViewModel()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            viewModel.autoDetectClipboardUrl(readClipboardText())
        }
    }

    private fun applyEdgeToEdgeInsets() {
        val basePaddingTop = resources.getDimensionPixelSize(R.dimen.main_scroll_padding_top)
        val basePaddingBottom = resources.getDimensionPixelSize(R.dimen.main_scroll_padding_bottom)
        val basePaddingHorizontal =
            resources.getDimensionPixelSize(R.dimen.main_scroll_padding_horizontal)

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.scrollMain.updatePadding(
                left = basePaddingHorizontal + sysBars.left,
                top = basePaddingTop + sysBars.top,
                right = basePaddingHorizontal + sysBars.right,
                bottom = basePaddingBottom + sysBars.bottom
            )
            binding.curvedBottomNav.updatePadding(
                left = sysBars.left,
                right = sysBars.right,
                bottom = sysBars.bottom
            )
            insets
        }
    }

    private fun setupLists() {
        recentAdapter = StreamHistoryAdapter(
            onPlayClicked = { viewModel.onPlayStream(it) },
            onDownloadClicked = { viewModel.onDownloadStream(it) },
            onDeleteClicked = { viewModel.onDeleteStream(it) }
        )
        savedLinksAdapter = SavedLinksAdapter(
            onPlayClicked = { viewModel.onPlaySavedLink(it) },
            onDeleteClicked = { viewModel.onDeleteSavedLink(it) }
        )
        localVideosAdapter = LocalVideosAdapter(
            onPlayClicked = { viewModel.onPlayLocalVideo(it) }
        )
        downloadsAdapter = DownloadsAdapter(
            onPlayClicked = { viewModel.onPlayDownload(it) },
            onPauseResumeClicked = { viewModel.onTogglePauseResumeDownload(it) },
            onRemoveClicked = { viewModel.onRemoveDownload(it) }
        )

        binding.rvRecentStreams.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = recentAdapter
        }
        binding.rvSavedLinks.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = savedLinksAdapter
        }
        binding.rvLocalVideos.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = localVideosAdapter
        }
        binding.rvDownloads.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = downloadsAdapter
        }
    }

    private fun setupInteractions() {
        binding.etStreamUrl.doAfterTextChanged { editable ->
            val value = editable?.toString().orEmpty()
            viewModel.onUrlInputChanged(value)
        }

        binding.etStreamUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                viewModel.onPasteAndPlayClicked(readClipboardText())
                true
            } else {
                false
            }
        }

        binding.btnClearUrl.setOnClickListener {
            binding.etStreamUrl.setText("")
            viewModel.clearUrlInput()
        }

        binding.btnPaste.setOnClickListener {
            val clipped = readClipboardText()
            if (clipped.isNullOrBlank()) {
                showMessage(getString(R.string.error_empty_clipboard))
            } else {
                binding.etStreamUrl.setText(clipped)
                binding.etStreamUrl.setSelection(clipped.length)
                viewModel.pasteUrlFromClipboard(clipped)
            }
        }

        binding.btnPasteAndPlay.setOnClickListener {
            viewModel.onPasteAndPlayClicked(readClipboardText())
        }

        binding.btnDownloadUrl.setOnClickListener {
            viewModel.onDownloadInputClicked()
        }

        binding.curvedBottomNav.setOnTabSelectedListener { tab ->
            viewModel.selectTab(tab)
            if (tab == MainTab.LOCAL) {
                loadMediaStoreVideos()
            }
        }

        binding.expandableSidebar.setOnFolderSelectedListener { folder ->
            viewModel.selectLocalFolder(folder?.id)
        }

        binding.expandableSidebar.setOnAddFolderListener {
            pickLocalFolderLauncher.launch(null)
        }

        binding.expandableSidebar.setOnCreateFolderListener {
            showCreateFolderDialog(parentFolder = null)
        }

        binding.expandableSidebar.setOnCreateSubfolderListener {
            showSubfolderParentPickerDialog()
        }

        binding.expandableSidebar.setOnAboutLegalListener {
            AboutLegalDialog.show(this)
        }

        binding.btnPickLocalVideo.setOnClickListener {
            pickLocalVideoLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
            )
        }

        binding.btnSaveLinkToFolder.setOnClickListener {
            showSaveLinkDialog()
        }
    }

    private fun showCreateFolderDialog(parentFolder: LocalFolderItem?) {
        val input = EditText(this).apply {
            hint = getString(R.string.hint_folder_name)
            setSingleLine()
        }
        val titleRes = if (parentFolder == null) {
            R.string.dialog_create_folder_title
        } else {
            R.string.dialog_create_subfolder_title
        }
        AlertDialog.Builder(this)
            .setTitle(titleRes)
            .setView(wrapDialogPadding(input))
            .setPositiveButton(R.string.action_create) { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty()
                if (name.isNotEmpty()) {
                    viewModel.createCustomFolder(name = name, parentFolderId = parentFolder?.id)
                    showMessage(getString(R.string.msg_folder_created))
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun showSubfolderParentPickerDialog() {
        val rootFolders = viewModel.uiState.value.localFolders.filter { it.parentFolderId == null }
        if (rootFolders.isEmpty()) {
            showMessage(getString(R.string.msg_create_folder_first))
            showCreateFolderDialog(parentFolder = null)
            return
        }
        val names = rootFolders.map { it.name }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_create_subfolder_title)
            .setItems(names) { _, which ->
                showCreateFolderDialog(parentFolder = rootFolders[which])
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun showSaveLinkDialog() {
        val folders = viewModel.uiState.value.localFolders
        if (folders.isEmpty()) {
            showMessage(getString(R.string.msg_create_folder_first))
            showCreateFolderDialog(parentFolder = null)
            return
        }

        val initialUrl = viewModel.uiState.value.urlInput.trim()
            .ifBlank { readClipboardText()?.trim().orEmpty() }
        val urlInput = EditText(this).apply {
            hint = getString(R.string.url_input_hint)
            setText(initialUrl)
            setSingleLine()
        }

        val folderNames = folders.map {
            if (it.parentFolderId != null) "↳ ${it.name}" else it.name
        }.toTypedArray()

        var selectedIdx = folders.indexOfFirst { it.id == viewModel.uiState.value.selectedFolderId }
            .takeIf { it >= 0 } ?: 0

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_save_link_title)
            .setView(wrapDialogPadding(urlInput))
            .setSingleChoiceItems(folderNames, selectedIdx) { _, which ->
                selectedIdx = which
            }
            .setPositiveButton(R.string.action_save) { _, _ ->
                val rawUrl = urlInput.text?.toString().orEmpty()
                if (StreamUrlValidator.normalizeAndValidate(rawUrl) is StreamValidationResult.Valid) {
                    viewModel.saveLinkToFolder(folders[selectedIdx].id, rawUrl)
                    showMessage(getString(R.string.msg_link_saved))
                } else {
                    showMessage(getString(R.string.error_invalid_url))
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun wrapDialogPadding(view: View): LinearLayout {
        val pad = (20 * resources.displayMetrics.density).toInt()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(view)
        }
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        renderState(state)
                    }
                }
                launch {
                    viewModel.effects.collect { effect ->
                        when (effect) {
                            is MainEffect.OpenPlayer -> {
                                startActivity(
                                    PlayerActivity.createIntent(
                                        context = this@MainActivity,
                                        url = effect.url,
                                        title = effect.title,
                                        format = effect.format
                                    )
                                )
                            }

                            is MainEffect.OpenWebPage -> {
                                startActivity(WebPageActivity.createIntent(this@MainActivity, effect.url, effect.title))
                            }

                            is MainEffect.ShowMessage -> {
                                showMessage(effect.message)
                            }

                            is MainEffect.RequestDownload -> {
                                handleDownloadPermissionAndEnqueue(
                                    url = effect.url,
                                    title = effect.title,
                                    format = effect.format
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun renderState(state: MainUiState) {
        if (binding.etStreamUrl.text?.toString() != state.urlInput) {
            binding.etStreamUrl.setText(state.urlInput)
            binding.etStreamUrl.setSelection(state.urlInput.length)
        }

        val hasInput = state.urlInput.isNotBlank()
        binding.btnClearUrl.visibility = if (hasInput) View.VISIBLE else View.GONE
        binding.tvPrimaryActionLabel.text = getString(
            if (hasInput) R.string.action_play_stream else R.string.action_paste_and_play
        )

        if (state.inputError != null) {
            binding.tvInputFeedback.visibility = View.VISIBLE
            binding.tvInputFeedback.text = when (state.inputError) {
                ValidationError.EMPTY -> getString(R.string.error_empty_clipboard)
                ValidationError.INVALID_SCHEME,
                ValidationError.MALFORMED_URL -> getString(R.string.error_invalid_url)
            }
        } else {
            binding.tvInputFeedback.visibility = View.GONE
        }

        binding.curvedBottomNav.setSelectedTab(state.activeTab)
        binding.curvedBottomNav.setDownloadsCount(state.downloads.size)

        binding.sectionRecent.visibility =
            if (state.activeTab == MainTab.RECENT) View.VISIBLE else View.GONE
        binding.sectionLocal.visibility =
            if (state.activeTab == MainTab.LOCAL) View.VISIBLE else View.GONE
        binding.sectionDownloads.visibility =
            if (state.activeTab == MainTab.DOWNLOADS) View.VISIBLE else View.GONE

        recentAdapter.submitList(state.recentStreams)
        binding.layoutEmptyRecent.visibility =
            if (state.recentStreams.isEmpty()) View.VISIBLE else View.GONE

        binding.expandableSidebar.submitFolders(state.localFolders, state.selectedFolderId)

        savedLinksAdapter.submitList(state.savedLinks)
        binding.tvSavedLinksHeader.visibility =
            if (state.savedLinks.isNotEmpty()) View.VISIBLE else View.GONE
        binding.rvSavedLinks.visibility =
            if (state.savedLinks.isNotEmpty()) View.VISIBLE else View.GONE

        localVideosAdapter.submitList(state.localVideos)
        binding.tvLocalVideosHeader.visibility =
            if (state.localVideos.isNotEmpty()) View.VISIBLE else View.GONE
        binding.rvLocalVideos.visibility =
            if (state.localVideos.isNotEmpty()) View.VISIBLE else View.GONE

        binding.layoutEmptyLocal.visibility =
            if (state.localVideos.isEmpty() && state.savedLinks.isEmpty()) View.VISIBLE else View.GONE

        downloadsAdapter.submitList(state.downloads)
        binding.layoutEmptyDownloads.visibility =
            if (state.downloads.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadMediaStoreVideos() {
        if (!hasMediaReadPermission()) {
            if (mediaPermissionRequestInFlight) return
            mediaPermissionRequestInFlight = true
            val permissions = when {
                Build.VERSION.SDK_INT >= 34 -> arrayOf(
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                )
                Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
                else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            mediaPermissionLauncher.launch(permissions)
            return
        }
        lifecycleScope.launch {
            val discovered = queryMediaStoreVideos()
            viewModel.setMediaStoreVideos(discovered)
        }
    }

    private fun hasMediaReadPermission(): Boolean {
        fun granted(permission: String): Boolean =
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

        return when {
            Build.VERSION.SDK_INT >= 34 ->
                granted(Manifest.permission.READ_MEDIA_VIDEO) ||
                    granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> granted(Manifest.permission.READ_MEDIA_VIDEO)
            else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private suspend fun queryMediaStoreVideos(): List<LocalVideoItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<LocalVideoItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.BUCKET_ID,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        )
        runCatching {
            contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val bucketIdCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_ID)
                val bucketNameCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    if (idCol < 0) continue
                    val id = cursor.getLong(idCol)
                    val title = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    val bucketId = if (bucketIdCol >= 0) cursor.getString(bucketIdCol) else null
                    val bucketName = if (bucketNameCol >= 0) cursor.getString(bucketNameCol) else null
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    items.add(
                        LocalVideoItem(
                            uri = contentUri.toString(),
                            title = title.ifBlank { "Video_$id.mp4" },
                            folderId = bucketId ?: "mediastore_videos",
                            folderName = bucketName ?: "Device Media",
                            sizeBytes = size
                        )
                    )
                }
            }
        }
        items
    }

    private suspend fun resolvePickedVideo(uri: Uri): LocalVideoItem = withContext(Dispatchers.IO) {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Local Video"
        var size = 0L
        runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
        }
        LocalVideoItem(
            uri = uri.toString(),
            title = name,
            folderId = "picked_videos",
            folderName = "Picked Videos",
            sizeBytes = size
        )
    }

    private suspend fun scanFolderTree(treeUri: Uri): Pair<LocalFolderItem, List<LocalVideoItem>> =
        withContext(Dispatchers.IO) {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val folderName = docId.substringAfterLast(':').substringAfterLast('/').ifBlank {
                "Device Folder"
            }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val videos = mutableListOf<LocalVideoItem>()

            runCatching {
                contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        val childId = if (idCol >= 0) cursor.getString(idCol) else continue
                        val displayName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val isVideo = mime.startsWith("video/") ||
                            displayName.endsWith(".mp4", ignoreCase = true) ||
                            displayName.endsWith(".mkv", ignoreCase = true) ||
                            displayName.endsWith(".webm", ignoreCase = true) ||
                            displayName.endsWith(".m3u8", ignoreCase = true)
                        if (isVideo) {
                            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                            videos.add(
                                LocalVideoItem(
                                    uri = fileUri.toString(),
                                    title = displayName.ifBlank { "Video" },
                                    folderId = docId,
                                    folderName = folderName,
                                    sizeBytes = size
                                )
                            )
                        }
                    }
                }
            }

            val folderItem = LocalFolderItem(
                id = docId,
                name = folderName,
                treeUri = treeUri.toString(),
                videoCount = videos.size
            )
            folderItem to videos
        }

    private fun handleDownloadPermissionAndEnqueue(
        url: String,
        title: String,
        format: StreamFormat
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = Triple(url, title, format)
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            dispatchDownload(url, title, format)
        }
    }

    private fun dispatchDownload(url: String, title: String, format: StreamFormat) {
        viewModel.enqueueValidatedDownload(url, title, format)
        val msg = if (format == StreamFormat.HLS_M3U8) {
            getString(R.string.msg_preparing_hls)
        } else {
            getString(R.string.msg_download_started)
        }
        showMessage(msg)
    }

    private fun readClipboardText(): String? {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(this)?.toString()
    }

    private fun showMessage(message: String) {
        Snackbar.make(binding.rootContainer, message, Snackbar.LENGTH_SHORT).show()
    }
}
