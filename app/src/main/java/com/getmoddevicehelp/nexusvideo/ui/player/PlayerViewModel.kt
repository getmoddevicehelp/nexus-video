package com.getmoddevicehelp.nexusvideo.ui.player

import androidx.lifecycle.ViewModel
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.model.VideoResizeMode
import com.getmoddevicehelp.nexusvideo.domain.util.StreamUrlValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PlayerUiState(
    val url: String = "",
    val title: String = "",
    val format: StreamFormat = StreamFormat.STREAM,
    val isOffline: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val resizeMode: VideoResizeMode = VideoResizeMode.FIT,
    val isLooping: Boolean = false,
    val isControlsVisible: Boolean = true,
    val isLocked: Boolean = false,
    val errorMessage: String? = null
)

class PlayerViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var initialized = false

    fun initializeStream(url: String, title: String, format: StreamFormat, isOffline: Boolean) {
        if (initialized && _uiState.value.url == url) return
        initialized = true
        _uiState.update {
            it.copy(
                url = url,
                title = title,
                format = format,
                isOffline = isOffline,
                isBuffering = true,
                errorMessage = null
            )
        }
    }

    fun updateOfflineStatus(isOffline: Boolean) {
        _uiState.update { it.copy(isOffline = isOffline) }
    }

    fun updatePlaybackState(isPlaying: Boolean, isBuffering: Boolean) {
        _uiState.update {
            it.copy(
                isPlaying = isPlaying,
                isBuffering = isBuffering
            )
        }
    }

    fun updateProgress(positionMs: Long, durationMs: Long, bufferedMs: Long) {
        _uiState.update {
            it.copy(
                currentPositionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                bufferedPositionMs = bufferedMs.coerceAtLeast(0L)
            )
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = StreamUrlValidator.clampPlaybackSpeed(speed)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun toggleLoop() {
        _uiState.update { it.copy(isLooping = !it.isLooping) }
    }

    fun cycleResizeMode() {
        _uiState.update { state ->
            val next = when (state.resizeMode) {
                VideoResizeMode.FIT -> VideoResizeMode.FILL
                VideoResizeMode.FILL -> VideoResizeMode.ZOOM
                VideoResizeMode.ZOOM -> VideoResizeMode.FIT
            }
            state.copy(resizeMode = next)
        }
    }

    fun setControlsVisible(visible: Boolean) {
        _uiState.update { it.copy(isControlsVisible = visible) }
    }

    fun toggleControlsVisible() {
        _uiState.update { it.copy(isControlsVisible = !it.isControlsVisible) }
    }

    fun toggleLock() {
        _uiState.update { state ->
            val nowLocked = !state.isLocked
            state.copy(
                isLocked = nowLocked,
                isControlsVisible = !nowLocked
            )
        }
    }

    fun setError(message: String?) {
        _uiState.update { it.copy(errorMessage = message, isBuffering = false) }
    }
}
