package com.getmoddevicehelp.nexusvideo.data.stream

import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.domain.util.StreamUrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ResolvedStream(val url: String, val format: StreamFormat, val title: String)

object PublicPageResolver {
    private const val MAX_PAGE_BYTES = 2_500_000
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"

    // These providers are intentionally excluded: NEXUS has no dedicated,
    // verified resolver for their share pages or hosted media URLs.
    private val excludedProviderDomains = setOf(
        "terabox.com", "1024terabox.com", "1024tera.com", "terabox.app",
        "terabox.fun", "teraboxlink.com", "teraboxshare.com", "terasharelink.com",
        "teraboxapp.com", "terafileshare.com", "freeterabox.com", "4funbox.com",
        "mirrobox.com", "nephobox.com", "momerybox.com", "tibibox.com",
        "flezen.com", "diskwala.com", "diskwaala.com"
    )

    internal fun isExcludedProviderUrl(rawUrl: String): Boolean {
        val host = runCatching { URL(rawUrl).host.lowercase().removePrefix("www.") }
            .getOrNull() ?: return false
        return excludedProviderDomains.any { host == it || host.endsWith(".$it") }
    }

    /**
     * Extracts media URLs that the provider publicly exposes in redirects, response
     * content types, OpenGraph metadata, video/source tags, or page JSON.
     *
     * It deliberately does not log in, defeat CAPTCHA/anti-bot checks, call private
     * undocumented endpoints, or bypass DRM. Some providers require their own app
     * or an authorized resolver service and therefore cannot be resolved on-device.
     */
    suspend fun resolve(pageUrl: String): ResolvedStream? = withContext(Dispatchers.IO) {
        if (isExcludedProviderUrl(pageUrl)) return@withContext null

        val initialFormat = StreamUrlValidator.detectFormat(pageUrl)
        if (initialFormat != StreamFormat.STREAM) {
            return@withContext ResolvedStream(pageUrl, initialFormat, titleFrom(pageUrl))
        }

        for (requestUrl in pageRequestUrls(pageUrl)) {
            val resolved = fetchAndResolve(requestUrl)
            if (resolved != null) return@withContext resolved
        }
        null
    }

    /**
     * Facebook share/watch links may expose different public HTML on their mobile
     * endpoints. Try the original URL first, then public mobile page variants.
     * No cookies, account login, private GraphQL endpoints, or protection bypass.
     */
    internal fun pageRequestUrls(rawUrl: String): List<String> {
        val original = runCatching { URL(rawUrl) }.getOrNull() ?: return listOf(rawUrl)
        val host = original.host.lowercase().removePrefix("www.")
        val isFacebook = host == "facebook.com" || host.endsWith(".facebook.com") ||
            host == "fb.watch" || host.endsWith(".fb.watch")
        if (!isFacebook) return listOf(rawUrl)

        val urls = linkedSetOf(rawUrl)
        val pathAndQuery = original.file.ifBlank { "/" }
        urls += "https://m.facebook.com$pathAndQuery"
        urls += "https://mbasic.facebook.com$pathAndQuery"
        return urls.toList()
    }

    private fun fetchAndResolve(pageUrl: String): ResolvedStream? {
        if (isExcludedProviderUrl(pageUrl)) return null
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(pageUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 12_000
                readTimeout = 15_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,video/*,application/dash+xml,application/vnd.apple.mpegurl,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                // Send the actual page origin; never leak a Facebook referrer to unrelated hosts.
                setRequestProperty("Referer", pageOrigin(pageUrl))
            }
            connection.connect()
            if (connection.responseCode !in 200..299) return null

            val finalUrl = connection.url.toString()
            if (isExcludedProviderUrl(finalUrl)) return null
            val type = connection.contentType.orEmpty().lowercase()
            val responseFormat = formatFromContentType(type)
            if (responseFormat != StreamFormat.STREAM) {
                return ResolvedStream(finalUrl, responseFormat, titleFrom(finalUrl))
            }
            if (!type.contains("html") && !type.contains("xml") && !type.contains("text/")) {
                return null
            }

            val html = readLimited(connection.inputStream, MAX_PAGE_BYTES)
            for (raw in extractCandidates(html)) {
                val candidate = clean(raw, finalUrl) ?: continue
                if (isExcludedProviderUrl(candidate)) continue
                var format = StreamUrlValidator.detectFormat(candidate)
                if (format == StreamFormat.STREAM) format = probeMediaType(candidate, finalUrl)
                if (format != StreamFormat.STREAM) {
                    return ResolvedStream(candidate, format, titleFrom(candidate))
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    internal fun extractCandidates(html: String): List<String> {
        val found = linkedSetOf<String>()
        val videoMetaKeys = setOf(
            "og:video", "og:video:url", "og:video:secure_url",
            "twitter:player:stream"
        )
        val tagRegex = Regex("""(?is)<meta\b[^>]*>""")
        val attrRegex = Regex("""(?is)([a-z_:][-a-z0-9_:.]*)\s*=\s*(['"])(.*?)\2""")
        tagRegex.findAll(html).forEach { match ->
            val attrs = attrRegex.findAll(match.value).associate {
                it.groupValues[1].lowercase() to decodeHtml(it.groupValues[3])
            }
            val key = (attrs["property"] ?: attrs["name"] ?: "").lowercase()
            if (key in videoMetaKeys) attrs["content"]?.let(found::add)
        }

        val mediaTagRegex = Regex("""(?is)<(?:video|source)\b[^>]*>""")
        mediaTagRegex.findAll(html).forEach { match ->
            val attrs = attrRegex.findAll(match.value).associate {
                it.groupValues[1].lowercase() to decodeHtml(it.groupValues[3])
            }
            listOf("src", "data-src", "data-video-src").forEach { key ->
                attrs[key]?.let(found::add)
            }
        }

        // Facebook serializes media URLs with plain, escaped, or double-escaped slashes.
        val jsonKeys = Regex(
            """(?is)["'](?:playable_url|playable_url_quality_hd|playable_url_quality_sd|browser_native_hd_url|browser_native_sd_url|video_url|video_src|hd_src|sd_src|play_url|download_url|durl|file|src)["']\s*:\s*["']((?:https?:)?(?:\\*/){2}[^"']+)["']"""
        )
        jsonKeys.findAll(html).forEach { found.add(decodeHtml(it.groupValues[1])) }

        // Facebook sometimes embeds CDN URLs outside the known JSON keys
        // (including escaped slashes in serialized page state). Inspect only
        // public fbcdn media candidates; never treat arbitrary page links as streams.
        val embeddedUrls = Regex("""(?is)https?[^"'\s<>]{12,}""")
        embeddedUrls.findAll(html).forEach { match ->
            val candidate = decodeHtml(match.value)
            val lower = candidate.lowercase()
            if (lower.contains("fbcdn.net") &&
                (lower.contains(".mp4") || lower.contains("video") || lower.contains("scontent"))
            ) {
                found.add(candidate)
            }
        }
        return found.filter { it.isNotBlank() }
    }

    private fun formatFromContentType(type: String): StreamFormat = when {
        type.contains("dash+xml") -> StreamFormat.DASH_MPD
        type.contains("mpegurl") -> StreamFormat.HLS_M3U8
        type.startsWith("video/") && type.contains("mp4") -> StreamFormat.MP4
        type.startsWith("video/webm") -> StreamFormat.WEBM
        else -> StreamFormat.STREAM
    }

    internal fun pageOrigin(pageUrl: String): String = runCatching {
        URL(pageUrl).let { "${it.protocol}://${it.host}/" }
    }.getOrDefault(pageUrl)

    private fun probeMediaType(candidate: String, referer: String): StreamFormat {
        var probe: HttpURLConnection? = null
        try {
            probe = (URL(candidate).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 5_000
                readTimeout = 5_000
                requestMethod = "HEAD"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Referer", referer)
            }
            probe.connect()
            val headFormat = formatFromContentType(probe.contentType.orEmpty().lowercase())
            if (headFormat != StreamFormat.STREAM) return headFormat
            // CDNs often reject HEAD with 403/405 or omit Content-Type.
            // Always retry with a bounded one-byte Range GET when HEAD is inconclusive.
        } catch (_: Exception) {
            // Some CDNs reject HEAD. Retry with a one-byte range request below.
        } finally {
            probe?.disconnect()
        }

        probe = null
        return try {
            probe = (URL(candidate).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 5_000
                readTimeout = 5_000
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=0-0")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Referer", referer)
            }
            probe.connect()
            formatFromContentType(probe.contentType.orEmpty().lowercase())
        } catch (_: Exception) {
            StreamFormat.STREAM
        } finally {
            probe?.disconnect()
        }
    }

    private fun readLimited(input: java.io.InputStream, limit: Int): String {
        input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var remaining = limit
            while (remaining > 0) {
                val count = stream.read(buffer, 0, minOf(buffer.size, remaining))
                if (count <= 0) break
                output.write(buffer, 0, count)
                remaining -= count
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }

    private fun clean(raw: String, base: String): String? = runCatching {
        val value = decodeHtml(raw.trim())
            .replace("\\\\/", "/")
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("\\u003d", "=")
        val resolved = URL(URL(base), value).toString()
        if (resolved.startsWith("https://") || resolved.startsWith("http://")) resolved else null
    }.getOrNull()

    private fun decodeHtml(value: String): String = value
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    private fun titleFrom(url: String): String = runCatching {
        URL(url).path.substringAfterLast('/').ifBlank { URL(url).host }
    }.getOrDefault("Video")
}
