package com.getmoddevicehelp.nexusvideo.domain.util

import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import java.net.URI
import java.util.Locale
import kotlin.math.roundToInt

sealed class StreamValidationResult {
    data class Valid(
        val url: String,
        val format: StreamFormat,
        val title: String
    ) : StreamValidationResult()

    data class Invalid(val reason: ValidationError) : StreamValidationResult()
}

enum class ValidationError {
    EMPTY,
    INVALID_SCHEME,
    MALFORMED_URL
}

object StreamUrlValidator {

    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 3.0f
    const val MIN_BRIGHTNESS = 0.01f
    const val MAX_BRIGHTNESS = 1.0f

    fun normalizeAndValidate(rawInput: String): StreamValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return StreamValidationResult.Invalid(ValidationError.EMPTY)
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return StreamValidationResult.Invalid(ValidationError.MALFORMED_URL)
        }

        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme != "https" && scheme != "content" && scheme != "file") {
            return StreamValidationResult.Invalid(ValidationError.INVALID_SCHEME)
        }

        if (scheme == "https" && uri.host.isNullOrBlank()) {
            return StreamValidationResult.Invalid(ValidationError.MALFORMED_URL)
        }

        val format = detectFormat(trimmed, uri.path)
        val title = extractTitle(uri, format)
        return StreamValidationResult.Valid(
            url = trimmed,
            format = format,
            title = title
        )
    }

    fun detectFormat(url: String, path: String? = null): StreamFormat {
        val lowerUrl = url.lowercase(Locale.US)
        val lowerPath = (path ?: runCatching { URI(url).path }.getOrNull().orEmpty())
            .lowercase(Locale.US)

        return when {
            lowerPath.endsWith(".m3u8") ||
                lowerUrl.contains(".m3u8?") ||
                lowerUrl.contains(".m3u8&") ||
                lowerUrl.contains("format=m3u8") ||
                lowerUrl.contains("/m3u8") -> StreamFormat.HLS_M3U8

            lowerPath.endsWith(".mpd") || lowerUrl.contains(".mpd?") || lowerUrl.contains(".mpd&") -> StreamFormat.DASH_MPD

            lowerPath.endsWith(".webm") ||
                lowerUrl.contains(".webm?") ||
                lowerUrl.contains(".webm&") -> StreamFormat.WEBM

            lowerPath.endsWith(".mp4") ||
                lowerUrl.contains(".mp4?") ||
                lowerUrl.contains(".mp4&") ||
                lowerUrl.contains("mime=video/mp4") -> StreamFormat.MP4

            else -> StreamFormat.STREAM
        }
    }

    fun extractTitle(uri: URI, format: StreamFormat): String {
        val segment = uri.path
            ?.split('/')
            ?.lastOrNull { it.isNotBlank() }
            ?.substringBefore('?')
            ?.trim()

        if (!segment.isNullOrBlank()) {
            return segment
        }

        val host = uri.host?.takeIf { it.isNotBlank() } ?: "Video Stream"
        return when (format) {
            StreamFormat.HLS_M3U8 -> "$host (HLS)"
            StreamFormat.MP4 -> "$host (MP4)"
            StreamFormat.WEBM -> "$host (WebM)"
            StreamFormat.DASH_MPD -> "$host (DASH)"
            StreamFormat.STREAM -> host
        }
    }

    fun formatDurationMs(durationMs: Long): String {
        if (durationMs <= 0L) return "00:00"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun clampPlaybackSpeed(speed: Float): Float {
        val clamped = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        return (clamped * 20f).roundToInt() / 20f
    }

    fun formatSpeedLabel(speed: Float): String {
        val clamped = clampPlaybackSpeed(speed)
        return if ((clamped * 100f).roundToInt() % 10 == 0) {
            String.format(Locale.US, "%.1fx", clamped)
        } else {
            String.format(Locale.US, "%.2fx", clamped)
        }
    }

    fun computeAdjustedBrightness(
        startBrightness: Float,
        deltaY: Float,
        surfaceHeightPx: Float
    ): Float {
        if (surfaceHeightPx <= 0f) return startBrightness.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
        val normalizedDelta = -deltaY / (surfaceHeightPx * 0.65f)
        return (startBrightness + normalizedDelta).coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
    }

    fun computeAdjustedVolume(
        startFraction: Float,
        deltaY: Float,
        surfaceHeightPx: Float
    ): Float {
        if (surfaceHeightPx <= 0f) return startFraction.coerceIn(0f, 1f)
        val normalizedDelta = -deltaY / (surfaceHeightPx * 0.65f)
        return (startFraction + normalizedDelta).coerceIn(0f, 1f)
    }
}
