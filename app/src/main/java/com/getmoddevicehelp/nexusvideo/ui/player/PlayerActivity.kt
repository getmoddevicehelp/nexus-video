package com.getmoddevicehelp.nexusvideo.ui.player

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import com.getmoddevicehelp.nexusvideo.NexusApplication
import com.getmoddevicehelp.nexusvideo.R
import com.getmoddevicehelp.nexusvideo.data.download.NexusMediaEngine
import com.getmoddevicehelp.nexusvideo.databinding.ActivityPlayerBinding
import com.getmoddevicehelp.nexusvideo.databinding.DialogPlaybackSpeedBinding
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.model.VideoResizeMode
import com.getmoddevicehelp.nexusvideo.domain.util.StreamUrlValidator
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private val viewModel: PlayerViewModel by viewModels()

    private var exoPlayer: ExoPlayer? = null
    private lateinit var audioManager: AudioManager
    private var maxMusicVolume: Int = 15

    private var isUserSeeking = false
    private var resumePlayWhenReady = true

    private val uiHandler = Handler(Looper.getMainLooper())

    private val progressRunnable = object : Runnable {
        override fun run() {
            val player = exoPlayer
            if (player != null && !isUserSeeking) {
                viewModel.updateProgress(
                    positionMs = player.currentPosition,
                    durationMs = player.duration.takeIf { it > 0L } ?: 0L,
                    bufferedMs = player.bufferedPosition
                )
            }
            uiHandler.postDelayed(this, PROGRESS_POLL_MS)
        }
    }

    private val autoHideControlsRunnable = Runnable {
        if (viewModel.uiState.value.isPlaying && !viewModel.uiState.value.isLocked) {
            viewModel.setControlsVisible(false)
        }
    }

    private val hideGestureHudRunnable = Runnable {
        binding.hudBrightness.visibility = View.GONE
        binding.hudVolume.visibility = View.GONE
        binding.hudSeekFeedback.visibility = View.GONE
    }

    private val hideUnlockButtonRunnable = Runnable {
        if (viewModel.uiState.value.isLocked) {
            binding.btnUnlockFloating.visibility = View.GONE
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        enqueueCurrentStreamDownload()
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = exoPlayer
            val buffering = player?.playbackState == Player.STATE_BUFFERING
            viewModel.updatePlaybackState(isPlaying = isPlaying, isBuffering = buffering)
            if (isPlaying) {
                scheduleControlsAutoHide()
            } else {
                uiHandler.removeCallbacks(autoHideControlsRunnable)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer
            val isBuffering = playbackState == Player.STATE_BUFFERING
            val isPlaying = player?.isPlaying == true
            viewModel.updatePlaybackState(isPlaying = isPlaying, isBuffering = isBuffering)
            if (playbackState == Player.STATE_READY && player != null) {
                viewModel.updateProgress(
                    positionMs = player.currentPosition,
                    durationMs = player.duration.takeIf { it > 0L } ?: 0L,
                    bufferedMs = player.bufferedPosition
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val cause = generateSequence(error.cause) { it.cause }.firstOrNull()
            val detail = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                    "Server rejected the URL (HTTP error). The link may require sign-in or headers."
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "Video URL was not found (404)."
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                    "Network connection failed or timed out."
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                    "The server response is not a supported video stream."
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                    "The HLS playlist is invalid or unavailable."
                else -> error.localizedMessage ?: error.errorCodeName
            }
            val msg = "$detail [${error.errorCodeName}${cause?.let { ", ${it.javaClass.simpleName}" } ?: ""}]"
            viewModel.setError(msg)
            Snackbar.make(
                binding.playerRoot,
                getString(R.string.error_playback_failed, msg),
                Snackbar.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        maxMusicVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

        val streamUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val streamTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { streamUrl }
        val formatName = intent.getStringExtra(EXTRA_FORMAT).orEmpty()
        val format = runCatching { StreamFormat.valueOf(formatName) }
            .getOrElse { StreamUrlValidator.detectFormat(streamUrl) }

        val app = application as NexusApplication
        val isOffline = app.container.downloadTracker.isDownloaded(streamUrl)
        viewModel.initializeStream(
            url = streamUrl,
            title = streamTitle,
            format = format,
            isOffline = isOffline
        )

        hideSystemBars()
        applyHudCutoutInsets()
        setupControls()
        setupGestureOverlay()
        observeState()
    }

    override fun onStart() {
        super.onStart()
        initializePlayer()
        uiHandler.post(progressRunnable)
    }

    override fun onStop() {
        super.onStop()
        uiHandler.removeCallbacks(progressRunnable)
        uiHandler.removeCallbacks(autoHideControlsRunnable)
        uiHandler.removeCallbacks(hideGestureHudRunnable)
        uiHandler.removeCallbacks(hideUnlockButtonRunnable)
        releasePlayer()
    }

    override fun onDestroy() {
        releasePlayer()
        super.onDestroy()
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, binding.playerRoot)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applyHudCutoutInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.playerControlsContainer) { _, insets ->
            val safeInsets = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            binding.layoutTopHud.updatePadding(
                left = dpToPx(16) + safeInsets.left,
                top = dpToPx(18) + safeInsets.top,
                right = dpToPx(16) + safeInsets.right
            )
            binding.layoutBottomHud.updatePadding(
                left = dpToPx(16) + safeInsets.left,
                right = dpToPx(16) + safeInsets.right,
                bottom = dpToPx(18) + safeInsets.bottom
            )
            insets
        }
    }

    private fun initializePlayer() {
        if (exoPlayer != null) return
        val state = viewModel.uiState.value
        if (state.url.isBlank()) return

        val app = application as NexusApplication
        val (mediaItem, isOffline) = app.container.downloadTracker.getPlayableMediaItem(
            url = state.url,
            title = state.title
        )
        viewModel.updateOfflineStatus(isOffline)

        val dataSourceFactory = NexusMediaEngine.createPlaybackDataSourceFactory(this)
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,
                30_000,
                2_500,
                5_000
            )
            .build()

        val player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .build()

        player.addListener(playerListener)
        player.setPlaybackSpeed(state.playbackSpeed)
        player.repeatMode =
            if (state.isLooping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        val typedMediaItem = when (state.format) {
            StreamFormat.HLS_M3U8 -> mediaItem.buildUpon().setMimeType(MimeTypes.APPLICATION_M3U8).build()
            StreamFormat.MP4 -> mediaItem.buildUpon().setMimeType(MimeTypes.VIDEO_MP4).build()
            StreamFormat.WEBM -> mediaItem.buildUpon().setMimeType(MimeTypes.VIDEO_WEBM).build()
            StreamFormat.DASH_MPD -> mediaItem.buildUpon().setMimeType(MimeTypes.APPLICATION_MPD).build()
            StreamFormat.STREAM -> mediaItem
        }
        player.setMediaItem(typedMediaItem)
        if (state.currentPositionMs > 0L) {
            player.seekTo(state.currentPositionMs)
        }
        player.playWhenReady = resumePlayWhenReady
        player.prepare()

        exoPlayer = player
        binding.playerView.player = player
        scheduleControlsAutoHide()
    }

    private fun releasePlayer() {
        exoPlayer?.let { player ->
            resumePlayWhenReady = player.playWhenReady
            viewModel.updateProgress(
                positionMs = player.currentPosition,
                durationMs = player.duration.takeIf { it > 0L } ?: 0L,
                bufferedMs = player.bufferedPosition
            )
            player.removeListener(playerListener)
            player.release()
        }
        binding.playerView.player = null
        exoPlayer = null
    }

    private fun setupControls() {
        binding.btnPlayerBack.setOnClickListener {
            finish()
        }

        binding.btnPlayPause.setOnClickListener {
            val player = exoPlayer ?: return@setOnClickListener
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                }
                player.play()
            }
            scheduleControlsAutoHide()
        }

        binding.btnReplay10.setOnClickListener {
            seekRelative(-SEEK_STEP_MS)
            scheduleControlsAutoHide()
        }

        binding.btnForward10.setOnClickListener {
            seekRelative(SEEK_STEP_MS)
            scheduleControlsAutoHide()
        }

        binding.btnSpeed.setOnClickListener {
            showSpeedBottomSheet()
            scheduleControlsAutoHide()
        }

        binding.btnResizeMode.setOnClickListener {
            viewModel.cycleResizeMode()
            scheduleControlsAutoHide()
        }

        binding.btnLoopToggle.setOnClickListener {
            viewModel.toggleLoop()
            scheduleControlsAutoHide()
        }

        binding.btnPlayerLock.setOnClickListener {
            viewModel.toggleLock()
            binding.btnUnlockFloating.visibility = View.VISIBLE
            uiHandler.removeCallbacks(hideUnlockButtonRunnable)
            uiHandler.postDelayed(hideUnlockButtonRunnable, 2500L)
        }

        binding.btnUnlockFloating.setOnClickListener {
            viewModel.toggleLock()
            binding.btnUnlockFloating.visibility = View.GONE
            scheduleControlsAutoHide()
        }

        binding.btnPlayerDownload.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                enqueueCurrentStreamDownload()
            }
            scheduleControlsAutoHide()
        }

        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val duration = viewModel.uiState.value.durationMs
                if (duration > 0L) {
                    val targetMs = (duration * (progress / 1000.0)).toLong()
                    binding.tvPosition.text = StreamUrlValidator.formatDurationMs(targetMs)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = true
                uiHandler.removeCallbacks(autoHideControlsRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = false
                val duration = viewModel.uiState.value.durationMs
                val progress = seekBar?.progress ?: 0
                if (duration > 0L) {
                    val targetMs = (duration * (progress / 1000.0)).toLong()
                    exoPlayer?.seekTo(targetMs)
                }
                scheduleControlsAutoHide()
            }
        })
    }

    private fun setupGestureOverlay() {
        val gestureController = PlayerGestureController(
            context = this,
            targetView = binding.gestureOverlay,
            isLockedProvider = { viewModel.uiState.value.isLocked },
            currentBrightnessProvider = { getCurrentWindowBrightness() },
            currentVolumeFractionProvider = {
                val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                current.toFloat() / maxMusicVolume.toFloat()
            },
            onSingleTap = {
                if (viewModel.uiState.value.isLocked) {
                    binding.btnUnlockFloating.visibility = View.VISIBLE
                    uiHandler.removeCallbacks(hideUnlockButtonRunnable)
                    uiHandler.postDelayed(hideUnlockButtonRunnable, 2500L)
                } else {
                    viewModel.toggleControlsVisible()
                    if (viewModel.uiState.value.isControlsVisible) {
                        scheduleControlsAutoHide()
                    }
                }
            },
            onDoubleTapSeek = { forward ->
                seekRelative(if (forward) SEEK_STEP_MS else -SEEK_STEP_MS)
                showSeekFeedback(forward)
            },
            onBrightnessChanged = { newBrightness ->
                applyWindowBrightness(newBrightness)
                showBrightnessHud(newBrightness)
            },
            onVolumeChanged = { newVolumeFraction ->
                applySystemVolume(newVolumeFraction)
                showVolumeHud(newVolumeFraction)
            },
            onGestureEnd = {
                uiHandler.removeCallbacks(hideGestureHudRunnable)
                uiHandler.postDelayed(hideGestureHudRunnable, 900L)
            }
        )
        binding.gestureOverlay.setOnTouchListener(gestureController)
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    binding.tvPlayerTitle.text = state.title
                    binding.layoutBuffering.visibility =
                        if (state.isBuffering) View.VISIBLE else View.GONE

                    when (state.format) {
                        StreamFormat.HLS_M3U8 -> {
                            binding.tvPlayerFormatBadge.text = getString(R.string.badge_hls)
                            binding.tvPlayerFormatBadge.setBackgroundResource(R.drawable.bg_badge_hls)
                            binding.tvPlayerFormatBadge.setTextColor(
                                ContextCompat.getColor(this@PlayerActivity, R.color.nexus_violet)
                            )
                        }

                        StreamFormat.DASH_MPD -> {
                            binding.tvPlayerFormatBadge.text = "DASH"
                            binding.tvPlayerFormatBadge.setBackgroundResource(R.drawable.bg_badge_hls)
                            binding.tvPlayerFormatBadge.setTextColor(ContextCompat.getColor(this@PlayerActivity, R.color.nexus_violet))
                        }

                        StreamFormat.WEBM -> {
                            binding.tvPlayerFormatBadge.text = "WEBM"
                            binding.tvPlayerFormatBadge.setBackgroundResource(R.drawable.bg_badge_mp4)
                            binding.tvPlayerFormatBadge.setTextColor(
                                ContextCompat.getColor(this@PlayerActivity, R.color.nexus_cyan)
                            )
                        }

                        StreamFormat.MP4 -> {
                            binding.tvPlayerFormatBadge.text = getString(R.string.badge_mp4)
                            binding.tvPlayerFormatBadge.setBackgroundResource(R.drawable.bg_badge_mp4)
                            binding.tvPlayerFormatBadge.setTextColor(
                                ContextCompat.getColor(this@PlayerActivity, R.color.nexus_cyan)
                            )
                        }

                        StreamFormat.STREAM -> {
                            binding.tvPlayerFormatBadge.text = getString(R.string.badge_stream)
                            binding.tvPlayerFormatBadge.setBackgroundResource(R.drawable.bg_badge_mp4)
                            binding.tvPlayerFormatBadge.setTextColor(
                                ContextCompat.getColor(this@PlayerActivity, R.color.nexus_cyan)
                            )
                        }
                    }

                    binding.tvPlayerOfflineIndicator.visibility =
                        if (state.isOffline) View.VISIBLE else View.GONE

                    binding.btnPlayerDownload.setImageResource(
                        if (state.isOffline) R.drawable.ic_download_done else R.drawable.ic_download
                    )
                    binding.btnPlayerDownload.isEnabled = !state.isOffline

                    binding.btnPlayPause.setImageResource(
                        if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow
                    )

                    binding.tvSpeedChip.text =
                        StreamUrlValidator.formatSpeedLabel(state.playbackSpeed)

                    val targetRepeatMode =
                        if (state.isLooping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    if (exoPlayer != null && exoPlayer?.repeatMode != targetRepeatMode) {
                        exoPlayer?.repeatMode = targetRepeatMode
                    }
                    binding.btnLoopToggle.setBackgroundResource(
                        if (state.isLooping) R.drawable.bg_speed_chip_selected else R.drawable.bg_glass_pill
                    )
                    binding.tvLoopStatus.text = getString(
                        if (state.isLooping) R.string.player_loop_on else R.string.player_loop_off
                    )
                    binding.tvLoopStatus.setTextColor(
                        ContextCompat.getColor(
                            this@PlayerActivity,
                            if (state.isLooping) R.color.nexus_cyan else R.color.text_secondary
                        )
                    )

                    when (state.resizeMode) {
                        VideoResizeMode.FIT -> {
                            binding.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            binding.tvResizeMode.text = getString(R.string.player_resize_fit)
                        }

                        VideoResizeMode.FILL -> {
                            binding.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                            binding.tvResizeMode.text = getString(R.string.player_resize_fill)
                        }

                        VideoResizeMode.ZOOM -> {
                            binding.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            binding.tvResizeMode.text = getString(R.string.player_resize_zoom)
                        }
                    }

                    binding.playerControlsContainer.visibility =
                        if (state.isControlsVisible && !state.isLocked) View.VISIBLE else View.GONE

                    if (!isUserSeeking) {
                        binding.tvPosition.text =
                            StreamUrlValidator.formatDurationMs(state.currentPositionMs)
                        binding.tvDuration.text =
                            StreamUrlValidator.formatDurationMs(state.durationMs)
                        if (state.durationMs > 0L) {
                            val progress = ((state.currentPositionMs.toDouble() / state.durationMs) * 1000.0)
                                .roundToInt()
                                .coerceIn(0, 1000)
                            val secondary = ((state.bufferedPositionMs.toDouble() / state.durationMs) * 1000.0)
                                .roundToInt()
                                .coerceIn(0, 1000)
                            binding.seekBar.progress = progress
                            binding.seekBar.secondaryProgress = secondary
                        } else {
                            binding.seekBar.progress = 0
                            binding.seekBar.secondaryProgress = 0
                        }
                    }
                }
            }
        }
    }

    private fun showSpeedBottomSheet() {
        val dialog = BottomSheetDialog(this, R.style.NexusBottomSheetDialog)
        val sheetBinding = DialogPlaybackSpeedBinding.inflate(layoutInflater)
        dialog.setContentView(sheetBinding.root)

        val presetMap = listOf(
            sheetBinding.chipSpeed050 to 0.5f,
            sheetBinding.chipSpeed075 to 0.75f,
            sheetBinding.chipSpeed100 to 1.0f,
            sheetBinding.chipSpeed125 to 1.25f,
            sheetBinding.chipSpeed150 to 1.5f,
            sheetBinding.chipSpeed175 to 1.75f,
            sheetBinding.chipSpeed200 to 2.0f
        )

        fun applySpeed(speed: Float) {
            val clamped = StreamUrlValidator.clampPlaybackSpeed(speed)
            viewModel.setPlaybackSpeed(clamped)
            exoPlayer?.setPlaybackSpeed(clamped)
            sheetBinding.tvCurrentSpeed.text = StreamUrlValidator.formatSpeedLabel(clamped)
            if (sheetBinding.sliderSpeed.value != clamped) {
                sheetBinding.sliderSpeed.value = clamped
            }
            updatePresetChipHighlight(presetMap, clamped)
        }

        val initialSpeed = viewModel.uiState.value.playbackSpeed
        applySpeed(initialSpeed)

        sheetBinding.sliderSpeed.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                applySpeed(value)
            }
        }

        presetMap.forEach { (chip, presetSpeed) ->
            chip.setOnClickListener {
                applySpeed(presetSpeed)
            }
        }

        sheetBinding.btnSpeedReset.setOnClickListener {
            applySpeed(1.0f)
        }

        dialog.show()
    }

    private fun updatePresetChipHighlight(
        presets: List<Pair<TextView, Float>>,
        activeSpeed: Float
    ) {
        presets.forEach { (chip, speed) ->
            val isSelected = kotlin.math.abs(speed - activeSpeed) < 0.01f
            chip.setBackgroundResource(
                if (isSelected) R.drawable.bg_speed_chip_selected else R.drawable.bg_glass_pill
            )
            chip.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (isSelected) R.color.nexus_cyan else R.color.text_primary
                )
            )
        }
    }

    private fun enqueueCurrentStreamDownload() {
        val state = viewModel.uiState.value
        val app = application as NexusApplication
        app.container.videoRepository.startDownload(state.url, state.title, state.format)
        val msg = if (state.format == StreamFormat.HLS_M3U8 || state.format == StreamFormat.DASH_MPD) {
            getString(R.string.msg_preparing_hls)
        } else {
            getString(R.string.msg_download_started)
        }
        Snackbar.make(binding.playerRoot, msg, Snackbar.LENGTH_SHORT).show()
    }

    private fun seekRelative(deltaMs: Long) {
        val player = exoPlayer ?: return
        val duration = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, duration)
        player.seekTo(target)
    }

    private fun getCurrentWindowBrightness(): Float {
        val current = window.attributes.screenBrightness
        if (current in StreamUrlValidator.MIN_BRIGHTNESS..StreamUrlValidator.MAX_BRIGHTNESS) {
            return current
        }
        val sysBrightness = runCatching {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128)
        return (sysBrightness / 255f).coerceIn(
            StreamUrlValidator.MIN_BRIGHTNESS,
            StreamUrlValidator.MAX_BRIGHTNESS
        )
    }

    private fun applyWindowBrightness(brightness: Float) {
        val params = window.attributes
        params.screenBrightness = brightness.coerceIn(
            StreamUrlValidator.MIN_BRIGHTNESS,
            StreamUrlValidator.MAX_BRIGHTNESS
        )
        window.attributes = params
    }

    private fun applySystemVolume(fraction: Float) {
        val targetVolume = (fraction * maxMusicVolume).roundToInt().coerceIn(0, maxMusicVolume)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVolume, 0)
    }

    private fun showBrightnessHud(brightness: Float) {
        val pct = (brightness * 100f).roundToInt().coerceIn(1, 100)
        uiHandler.removeCallbacks(hideGestureHudRunnable)
        binding.hudVolume.visibility = View.GONE
        binding.hudSeekFeedback.visibility = View.GONE
        binding.hudBrightness.visibility = View.VISIBLE
        binding.tvBrightnessValue.text = getString(R.string.player_brightness_value, pct)
        binding.progressBrightness.progress = pct
    }

    private fun showVolumeHud(volumeFraction: Float) {
        val pct = (volumeFraction * 100f).roundToInt().coerceIn(0, 100)
        uiHandler.removeCallbacks(hideGestureHudRunnable)
        binding.hudBrightness.visibility = View.GONE
        binding.hudSeekFeedback.visibility = View.GONE
        binding.hudVolume.visibility = View.VISIBLE
        binding.tvVolumeValue.text = getString(R.string.player_volume_value, pct)
        binding.progressVolume.progress = pct
        binding.ivVolumeHudIcon.setImageResource(
            if (pct == 0) R.drawable.ic_volume_off else R.drawable.ic_volume_up
        )
    }

    private fun showSeekFeedback(forward: Boolean) {
        uiHandler.removeCallbacks(hideGestureHudRunnable)
        binding.hudBrightness.visibility = View.GONE
        binding.hudVolume.visibility = View.GONE
        binding.hudSeekFeedback.visibility = View.VISIBLE
        binding.hudSeekFeedback.text = getString(
            if (forward) R.string.player_seek_forward else R.string.player_seek_backward
        )
        uiHandler.postDelayed(hideGestureHudRunnable, 750L)
    }

    private fun scheduleControlsAutoHide() {
        uiHandler.removeCallbacks(autoHideControlsRunnable)
        if (viewModel.uiState.value.isPlaying && !viewModel.uiState.value.isLocked) {
            uiHandler.postDelayed(autoHideControlsRunnable, CONTROLS_AUTO_HIDE_MS)
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_FORMAT = "extra_format"
        private const val PROGRESS_POLL_MS = 350L
        private const val CONTROLS_AUTO_HIDE_MS = 3500L
        private const val SEEK_STEP_MS = 10_000L

        fun createIntent(
            context: Context,
            url: String,
            title: String,
            format: StreamFormat
        ): Intent = Intent(context, PlayerActivity::class.java).apply {
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_FORMAT, format.name)
        }
    }
}
