package com.getmoddevicehelp.nexusvideo.data.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicPageResolverTest {

    @Test
    fun `rejects TeraBox, Flezen, and Diskwala hosts`() {
        assertTrue(PublicPageResolver.isExcludedProviderUrl("https://www.terabox.com/s/abc"))
        assertTrue(PublicPageResolver.isExcludedProviderUrl("https://1024terabox.com/s/abc"))
        assertTrue(PublicPageResolver.isExcludedProviderUrl("https://share.flezen.com/video/1"))
        assertTrue(PublicPageResolver.isExcludedProviderUrl("https://diskwala.com/file/1"))
        assertTrue(PublicPageResolver.isExcludedProviderUrl("https://cdn.example.test/video.mp4").not())
    }

    @Test
    fun `uses the source page origin as its referer`() {
        assertEquals(
            "https://m.facebook.com/",
            PublicPageResolver.pageOrigin("https://m.facebook.com/watch/?v=123")
        )
        assertEquals(
            "https://videos.example.test/",
            PublicPageResolver.pageOrigin("https://videos.example.test/watch/123")
        )
    }

    @Test
    fun `extracts OpenGraph video when content attribute comes first`() {
        val html = """<meta content="https://cdn.example.test/movie.mp4?token=1&amp;x=2" property="og:video:secure_url">"""
        val result = PublicPageResolver.extractCandidates(html)
        assertEquals(1, result.size)
        assertEquals("https://cdn.example.test/movie.mp4?token=1&x=2", result.first())
    }

    @Test
    fun `extracts video and source data attributes`() {
        val html = """<video><source data-src="https://cdn.example.test/master.m3u8"></video>"""
        val result = PublicPageResolver.extractCandidates(html)
        assertTrue(result.contains("https://cdn.example.test/master.m3u8"))
    }

    @Test
    fun `uses Facebook mobile fallbacks for fb watch short links`() {
        val urls = PublicPageResolver.pageRequestUrls("https://fb.watch/abc123/")
        assertEquals("https://fb.watch/abc123/", urls.first())
        assertTrue(urls.contains("https://m.facebook.com/abc123/"))
        assertTrue(urls.contains("https://mbasic.facebook.com/abc123/"))
    }

    @Test
    fun `extracts Facebook quality-specific playable URLs`() {
        val html = """{"playable_url_quality_hd":"https:\\/\\/cdn.example.test\\/hd.mp4?sig=hd","playable_url_quality_sd":"https:\\/\\/cdn.example.test\\/sd.mp4"}"""
        val result = PublicPageResolver.extractCandidates(html)
        assertTrue(result.any { it.contains("hd.mp4") })
        assertTrue(result.any { it.contains("sd.mp4") })
    }

    @Test
    fun `extracts escaped Facebook style JSON video URL`() {
        val html = """{"playable_url":"https:\/\/cdn.example.test\/clip.mp4?sig=abc"}"""
        val result = PublicPageResolver.extractCandidates(html)
        assertTrue(result.any { it.contains("cdn.example.test") && it.contains("clip.mp4") })
    }
}
