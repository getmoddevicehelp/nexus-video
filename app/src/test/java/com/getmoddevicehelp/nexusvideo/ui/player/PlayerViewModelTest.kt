package com.getmoddevicehelp.nexusvideo.ui.player

import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.model.VideoResizeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerViewModelTest {

    @Test
    fun `initializes stream and updates speed within valid bounds`() {
        val viewModel = PlayerViewModel()
        viewModel.initializeStream(
            url = "https://example.com/video.mp4",
            title = "video.mp4",
            format = StreamFormat.MP4,
            isOffline = false
        )

        assertEquals("video.mp4", viewModel.uiState.value.title)
        assertEquals(1.0f, viewModel.uiState.value.playbackSpeed, 0.001f)

        viewModel.setPlaybackSpeed(1.5f)
        assertEquals(1.5f, viewModel.uiState.value.playbackSpeed, 0.001f)

        viewModel.setPlaybackSpeed(10.0f)
        assertEquals(3.0f, viewModel.uiState.value.playbackSpeed, 0.001f)
    }

    @Test
    fun `cycles video resize modes and lock toggles controls visibility`() {
        val viewModel = PlayerViewModel()

        assertEquals(VideoResizeMode.FIT, viewModel.uiState.value.resizeMode)
        viewModel.cycleResizeMode()
        assertEquals(VideoResizeMode.FILL, viewModel.uiState.value.resizeMode)
        viewModel.cycleResizeMode()
        assertEquals(VideoResizeMode.ZOOM, viewModel.uiState.value.resizeMode)
        viewModel.cycleResizeMode()
        assertEquals(VideoResizeMode.FIT, viewModel.uiState.value.resizeMode)

        assertTrue(viewModel.uiState.value.isControlsVisible)
        viewModel.toggleLock()
        assertTrue(viewModel.uiState.value.isLocked)
        assertFalse(viewModel.uiState.value.isControlsVisible)

        viewModel.toggleLock()
        assertFalse(viewModel.uiState.value.isLocked)
        assertTrue(viewModel.uiState.value.isControlsVisible)
    }

    @Test
    fun `toggleLoop flips isLooping between false and true`() {
        val viewModel = PlayerViewModel()
        assertFalse(viewModel.uiState.value.isLooping)

        viewModel.toggleLoop()
        assertTrue(viewModel.uiState.value.isLooping)

        viewModel.toggleLoop()
        assertFalse(viewModel.uiState.value.isLooping)
    }
}
