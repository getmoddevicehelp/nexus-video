package com.getmoddevicehelp.nexusvideo.domain.util

import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamUrlValidatorTest {

    @Test
    fun `validates mp4 url and extracts filename title`() {
        val result = StreamUrlValidator.normalizeAndValidate(
            "https://cdn.example.com/movies/cyberpunk_trailer.mp4?token=abc"
        )
        assertTrue(result is StreamValidationResult.Valid)
        val valid = result as StreamValidationResult.Valid
        assertEquals(StreamFormat.MP4, valid.format)
        assertEquals("cyberpunk_trailer.mp4", valid.title)
    }

    @Test
    fun `validates m3u8 hls url and detects HLS_M3U8 format`() {
        val result = StreamUrlValidator.normalizeAndValidate(
            "  https://live.example.com/hls/master.m3u8?hdnea=exp=123  "
        )
        assertTrue(result is StreamValidationResult.Valid)
        val valid = result as StreamValidationResult.Valid
        assertEquals(StreamFormat.HLS_M3U8, valid.format)
        assertEquals("master.m3u8", valid.title)
        assertEquals("https://live.example.com/hls/master.m3u8?hdnea=exp=123", valid.url)
    }

    @Test
    fun `detects direct WebM URLs`() {
        val result = StreamUrlValidator.normalizeAndValidate(
            "https://cdn.example.com/videos/sample.webm?token=abc"
        )
        assertTrue(result is StreamValidationResult.Valid)
        assertEquals(StreamFormat.WEBM, (result as StreamValidationResult.Valid).format)
    }

    @Test
    fun `detects DASH MPD manifest URLs`() {
        val result = StreamUrlValidator.normalizeAndValidate(
            "https://cdn.example.com/adaptive/manifest.mpd?token=abc"
        )
        assertTrue(result is StreamValidationResult.Valid)
        assertEquals(StreamFormat.DASH_MPD, (result as StreamValidationResult.Valid).format)
    }

    @Test
    fun `rejects empty and unsupported scheme urls`() {
        val empty = StreamUrlValidator.normalizeAndValidate("   ")
        assertEquals(StreamValidationResult.Invalid(ValidationError.EMPTY), empty)

        val ftp = StreamUrlValidator.normalizeAndValidate("ftp://files.example.com/video.mp4")
        assertEquals(StreamValidationResult.Invalid(ValidationError.INVALID_SCHEME), ftp)

        val cleartext = StreamUrlValidator.normalizeAndValidate("http://files.example.com/video.mp4")
        assertEquals(StreamValidationResult.Invalid(ValidationError.INVALID_SCHEME), cleartext)
    }

    @Test
    fun `formats duration in mm_ss and hh_mm_ss`() {
        assertEquals("00:00", StreamUrlValidator.formatDurationMs(-50L))
        assertEquals("01:24", StreamUrlValidator.formatDurationMs(84_000L))
        assertEquals("1:02:05", StreamUrlValidator.formatDurationMs(3_725_000L))
    }

    @Test
    fun `clamps and formats playback speed accurately`() {
        assertEquals(0.25f, StreamUrlValidator.clampPlaybackSpeed(0.1f), 0.001f)
        assertEquals(3.0f, StreamUrlValidator.clampPlaybackSpeed(4.5f), 0.001f)
        assertEquals("1.0x", StreamUrlValidator.formatSpeedLabel(1.0f))
        assertEquals("1.25x", StreamUrlValidator.formatSpeedLabel(1.25f))
    }

    @Test
    fun `adjusts brightness and volume with vertical drag`() {
        val brighter = StreamUrlValidator.computeAdjustedBrightness(
            startBrightness = 0.5f,
            deltaY = -325f,
            surfaceHeightPx = 1000f
        )
        assertEquals(1.0f, brighter, 0.001f)

        val dimmer = StreamUrlValidator.computeAdjustedBrightness(
            startBrightness = 0.2f,
            deltaY = 500f,
            surfaceHeightPx = 1000f
        )
        assertEquals(StreamUrlValidator.MIN_BRIGHTNESS, dimmer, 0.001f)

        val louder = StreamUrlValidator.computeAdjustedVolume(
            startFraction = 0.4f,
            deltaY = -130f,
            surfaceHeightPx = 1000f
        )
        assertEquals(0.6f, louder, 0.001f)
    }
}
