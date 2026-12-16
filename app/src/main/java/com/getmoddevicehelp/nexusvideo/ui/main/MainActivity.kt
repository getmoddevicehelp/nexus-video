package com.getmoddevicehelp.nexusvideo.ui.main

import android.Manifest
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.view.inputmethod.InputMethodManager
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
import kotlinx.coroutines.flow.first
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
    private var searchQuery = ""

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
                val permissionSaved = runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }.isSuccess
                if (permissionSaved) {
                    val prefs = getSharedPreferences("nexus_local_library", MODE_PRIVATE)
                    val saved = prefs.getStringSet("picked_video_uris", emptySet()).orEmpty().toMutableSet()
                    saved.add(uri.toString())
                    prefs.edit().putStringSet("picked_video_uris", saved).apply()
                } else {
                    showMessage("This provider did not allow persistent access. The picked video may not return after restart.")
                }
                val item = resolvePickedVideo(uri)
                viewModel.addPickedLocalVideo(item)
            }
        }
    }

    private val downloadFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }.onSuccess {
                getSharedPreferences("nexus_download_settings", MODE_PRIVATE)
                    .edit().putString("download_tree_uri", treeUri.toString()).apply()
                showMessage(getString(R.string.msg_download_folder_saved))
            }.onFailure {
                showMessage(getString(R.string.msg_download_folder_permission_failed))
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
        setupVerticalRail()
        observeViewModel()
        restorePersistedLocalContent()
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
        val railInset = (78 * resources.displayMetrics.density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.scrollMain.updatePadding(
                left = railInset + sysBars.left,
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

    private fun setupVerticalRail() {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        var expanded = false
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(6), dp(10), dp(6), dp(10))
            background = GradientDrawable().apply {
                setColor(0xE61A2438.toInt())
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), 0x6658DDF5)
            }
            elevation = dp(12).toFloat()
        }
        val header = TextView(this).apply {
            text = "☰"
            gravity = Gravity.CENTER
            textSize = 20f
            setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener {
                expanded = !expanded
                rail.layoutParams = (rail.layoutParams as FrameLayout.LayoutParams).apply {
                    width = dp(if (expanded) 142 else 58)
                }
                text = if (expanded) "NEXUS" else "☰"
                rail.tag = expanded
                for (index in 1 until rail.childCount) {
                    val item = rail.getChildAt(index) as? TextView ?: continue
                    val labels = item.tag as? Pair<*, *> ?: continue
                    val icon = labels.first as? String ?: continue
                    val label = labels.second as? String ?: continue
                    item.text = if (expanded) "$icon  $label" else icon
                    item.gravity = if (expanded) Gravity.CENTER_VERTICAL else Gravity.CENTER
                }
            }
        }
        rail.addView(header, LinearLayout.LayoutParams(-1, dp(46)))
        val actions = listOf(
            Triple("⌂", "Home", { viewModel.selectTab(MainTab.RECENT) }),
            Triple("⌕", "Search", {
                binding.etLibrarySearch.requestFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.showSoftInput(binding.etLibrarySearch, InputMethodManager.SHOW_IMPLICIT)
            }),
            Triple("▣", "Local", {
                viewModel.selectTab(MainTab.LOCAL)
                loadMediaStoreVideos()
            }),
            Triple("⇩", "Downloads", { viewModel.selectTab(MainTab.DOWNLOADS) }),
            Triple("⚙", "About", { AboutLegalDialog.show(this) })
        )
        actions.forEach { (icon, label, action) ->
            val item = TextView(this).apply {
                text = icon
                gravity = Gravity.CENTER
                textSize = 18f
                setTextColor(0xFFF3F7FF.toInt())
                setPadding(dp(4), 0, dp(4), 0)
                setBackground(GradientDrawable().apply {
                    setColor(0x332D9CB8)
                    cornerRadius = dp(14).toFloat()
                })
                tag = icon to label
                contentDescription = label
                setOnClickListener { action() }
            }
            val params = LinearLayout.LayoutParams(-1, dp(48)).apply {
                topMargin = dp(6)
            }
            rail.addView(item, params)
        }
        binding.rootContainer.addView(
            rail,
            FrameLayout.LayoutParams(dp(58), -2, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = dp(6)
            }
        )
    }

    private fun restorePersistedLocalContent() {
        lifecycleScope.launch {
            val repository = (application as NexusApplication).container.videoRepository
            val savedFolders = runCatching { repository.savedFolders.first() }.getOrDefault(emptyList())
            savedFolders.filter { it.treeUri.isNotBlank() }.forEach { saved ->
                runCatching {
                    val (scannedFolder, videos) = scanFolderTree(Uri.parse(saved.treeUri))
                    viewModel.restoreLocalFolder(
                        scannedFolder.copy(
                            id = saved.id,
                            name = saved.name,
                            parentFolderId = saved.parentFolderId,
                            treeUri = saved.treeUri
                        ),
                        videos.map { it.copy(folderId = saved.id, folderName = saved.name) }
                    )
                }
            }

            val prefs = getSharedPreferences("nexus_local_library", MODE_PRIVATE)
            val savedUris = prefs.getStringSet("picked_video_uris", emptySet()).orEmpty().toList()
            val invalidUris = mutableSetOf<String>()
            savedUris.forEach { raw ->
                val restored = runCatching { resolvePickedVideo(Uri.parse(raw)) }.getOrNull()
                if (restored != null) {
                    viewModel.addPickedLocalVideo(restored)
                } else {
                    invalidUris.add(raw)
                }
            }
            if (invalidUris.isNotEmpty()) {
                val remaining = savedUris.toMutableSet().apply { removeAll(invalidUris) }
                prefs.edit().putStringSet("picked_video_uris", remaining).apply()
            }
            if (savedFolders.any { it.treeUri.isNotBlank() } || savedUris.isNotEmpty()) {
                viewModel.selectTab(MainTab.LOCAL)
            }
        }
    }

    private fun setupInteractions() {
        binding.etLibrarySearch.doAfterTextChanged { editable ->
            searchQuery = editable?.toString().orEmpty()
            renderState(viewModel.uiState.value)
        }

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

        binding.btnChooseDownloadFolder.setOnClickListener {
            downloadFolderLauncher.launch(null)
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

        val query = searchQuery.trim().lowercase()
        val recent = state.recentStreams.filter {
            query.isBlank() || it.title.lowercase().contains(query) || it.url.lowercase().contains(query)
        }
        val links = state.savedLinks.filter {
            query.isBlank() || it.title.lowercase().contains(query) || it.url.lowercase().contains(query)
        }
        val videos = state.localVideos.filter {
            query.isBlank() || it.title.lowercase().contains(query) || it.folderName.lowercase().contains(query)
        }
        val downloads = state.downloads.filter {
            query.isBlank() || it.title.lowercase().contains(query) || it.url.lowercase().contains(query)
        }

        recentAdapter.submitList(recent)
        binding.layoutEmptyRecent.visibility =
            if (recent.isEmpty()) View.VISIBLE else View.GONE

        binding.expandableSidebar.submitFolders(state.localFolders, state.selectedFolderId)

        savedLinksAdapter.submitList(links)
        binding.tvSavedLinksHeader.visibility =
            if (links.isNotEmpty()) View.VISIBLE else View.GONE
        binding.rvSavedLinks.visibility =
            if (links.isNotEmpty()) View.VISIBLE else View.GONE

        localVideosAdapter.submitList(videos)
        binding.tvLocalVideosHeader.visibility =
            if (videos.isNotEmpty()) View.VISIBLE else View.GONE
        binding.rvLocalVideos.visibility =
            if (videos.isNotEmpty()) View.VISIBLE else View.GONE

        binding.layoutEmptyLocal.visibility =
            if (videos.isEmpty() && links.isEmpty()) View.VISIBLE else View.GONE

        downloadsAdapter.submitList(downloads)
        binding.layoutEmptyDownloads.visibility =
            if (downloads.isEmpty()) View.VISIBLE else View.GONE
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
