package com.getmoddevicehelp.nexusvideo.data.stream

import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.util.StreamUrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class ResolvedStream(val url: String, val format: StreamFormat, val title: String)

object PublicPageResolver {
    /**
     * Resolves publicly exposed HTML video metadata only. It does not sign in, defeat
     * anti-bot checks, decrypt protected links, or bypass DRM.
     */
    suspend fun resolve(pageUrl: String): ResolvedStream? = withContext(Dispatchers.IO) {
        val initialFormat = StreamUrlValidator.detectFormat(pageUrl)
        if (initialFormat != StreamFormat.STREAM) {
            return@withContext ResolvedStream(pageUrl, initialFormat, titleFrom(pageUrl))
        }
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(pageUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 12_000
                readTimeout = 15_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                setRequestProperty("Accept", "text/html,application/xhtml+xml,video/*,*/*;q=0.8")
            }
            connection.connect()
            val finalUrl = connection.url.toString()
            val type = connection.contentType.orEmpty().lowercase()
            if (type.startsWith("video/") || type.contains("application/vnd.apple.mpegurl") ||
                type.contains("application/x-mpegurl") || type.contains("application/dash+xml")) {
                val format = StreamUrlValidator.detectFormat(finalUrl)
                    .takeIf { it != StreamFormat.STREAM } ?: when {
                        type.contains("dash") -> StreamFormat.DASH_MPD
                        type.contains("mpegurl") -> StreamFormat.HLS_M3U8
                        type.contains("mp4") -> StreamFormat.MP4
                        else -> StreamFormat.STREAM
                    }
                if (format != StreamFormat.STREAM) return@withContext ResolvedStream(finalUrl, format, titleFrom(finalUrl))
            }
            if (!type.contains("html") && !type.contains("xml") && !type.contains("text/")) return@withContext ResolvedStream(finalUrl, StreamFormat.STREAM, titleFrom(finalUrl))
            val html = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().take(2_500_000) }
            val candidates = listOf(
                Regex("""(?is)<meta[^>]+(?:property|name)=["'](?:og:video:secure_url|og:video:url|og:video|twitter:player:stream)["'][^>]+content=["']([^"']+)["']"""),
                Regex("""(?is)<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["'](?:og:video:secure_url|og:video:url|og:video|twitter:player:stream)["']"""),
                Regex("""(?is)<(?:video|source)[^>]+src=["']([^"']+)["']"""),
                Regex("""(?is)["'](?:video_url|play_url|download_url|src|file)["']\s*:\s*["'](https?:\\?/\\?/[^"']+)["']""")
            ).flatMap { regex -> regex.findAll(html).map { it.groupValues[1] }.toList() }
            for (raw in candidates) {
                val candidate = clean(raw, finalUrl) ?: continue
                var format = StreamUrlValidator.detectFormat(candidate)
                if (format == StreamFormat.STREAM) format = probeMediaType(candidate)
                if (format != StreamFormat.STREAM) return@withContext ResolvedStream(candidate, format, titleFrom(candidate))
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun probeMediaType(candidate: String): StreamFormat {
        var probe: HttpURLConnection? = null
        return try {
            probe = (URL(candidate).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 5_000
                readTimeout = 5_000
                requestMethod = "HEAD"
                setRequestProperty("User-Agent", "NexusVideo/1.0 (Android)")
            }
            probe.connect()
            val type = probe.contentType.orEmpty().lowercase()
            when {
                type.contains("dash+xml") -> StreamFormat.DASH_MPD
                type.contains("mpegurl") -> StreamFormat.HLS_M3U8
                type.startsWith("video/") && type.contains("mp4") -> StreamFormat.MP4
                else -> StreamFormat.STREAM
            }
        } catch (_: Exception) {
            StreamFormat.STREAM
        } finally {
            probe?.disconnect()
        }
    }

    private fun clean(raw: String, base: String): String? = runCatching {
        var value = raw.trim().replace("\\/", "/").replace("&amp;", "&")
            .replace("\\u0026", "&").replace("\\u003d", "=")
        val resolved = URL(URL(base), value).toString()
        if (resolved.startsWith("https://") || resolved.startsWith("http://")) resolved else null
    }.getOrNull()

    private fun titleFrom(url: String): String = runCatching {
        URL(url).path.substringAfterLast('/').ifBlank { URL(url).host }
    }.getOrDefault("Video")
}
