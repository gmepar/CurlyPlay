package io.github.gmepar.curlyplay

import io.github.gmepar.curlyplay.remote.WebRemoteServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityValidationTest {

    @Test
    fun isSafeExternalStreamUrl_acceptsPublicHttpAndHttpsStreams() {
        assertTrue(WebRemoteServer.isSafeExternalStreamUrl("https://tv.cdn.xsg.ge/gpb-1tv/index.m3u8"))
        assertTrue(WebRemoteServer.isSafeExternalStreamUrl("http://stream.example.org:8080/live/ch1.m3u8?token=abc"))
    }

    @Test
    fun isSafeExternalStreamUrl_blocksUnsafeSchemesAndSsrfTargets() {
        val blocked = listOf(
            "",
            "   ",
            "file:///etc/passwd",
            "content://com.android.providers/settings",
            "javascript:alert(1)",
            "data:text/html,<h1>x</h1>",
            "ftp://example.com/file.m3u8",
            "http://localhost:8787/api/state",
            "http://sub.localhost/secret",
            "http://127.0.0.1:8787/api/state",
            "http://127.0.1.1/stream.m3u8",
            "http://[::1]:8787/api",
            "http://0.0.0.0/stream",
            "http://169.254.169.254/latest/meta-data/",
            "https://example.com/" + "a".repeat(2050)
        )
        for (url in blocked) {
            assertFalse("Expected URL to be rejected: $url", WebRemoteServer.isSafeExternalStreamUrl(url))
        }
    }

    @Test
    fun sanitizeSafeFileName_blocksPathTraversalAndInvalidCharacters() {
        assertEquals("movie_ka-01.srt", WebRemoteServer.sanitizeSafeFileName("movie_ka-01.srt"))

        assertNull(WebRemoteServer.sanitizeSafeFileName(null))
        assertNull(WebRemoteServer.sanitizeSafeFileName(""))
        assertNull(WebRemoteServer.sanitizeSafeFileName("../secret.srt"))
        assertNull(WebRemoteServer.sanitizeSafeFileName("sub/dir.srt"))
        assertNull(WebRemoteServer.sanitizeSafeFileName("sub\\dir.srt"))
        assertNull(WebRemoteServer.sanitizeSafeFileName("bad name.srt"))
        assertNull(WebRemoteServer.sanitizeSafeFileName("<script>.srt"))
        assertNull(WebRemoteServer.sanitizeSafeFileName("a".repeat(81) + ".srt"))
    }

    @Test
    fun sanitizeText_stripsHtmlAndControlCharsWhilePreservingGeorgian() {
        val dirty = "  <b>ქართული არხი</b> \"1\"\r\n\u0000'test'  "
        assertEquals("bქართული არხი/b 1test", WebRemoteServer.sanitizeText(dirty, 64))
        assertEquals("ქართული", WebRemoteServer.sanitizeText("ქართული არხი", 7))
    }

    @Test
    fun requestHeaderAndBodyCaps_matchHardenedLimits() {
        assertEquals(16 * 1024, WebRemoteServer.MAX_TOTAL_HEADER_BYTES)
        assertEquals(64, WebRemoteServer.MAX_HEADER_COUNT)
        assertEquals(16 * 1024, WebRemoteServer.maxBodyBytesForPath("/api/cmd"))
        assertEquals(64 * 1024, WebRemoteServer.maxBodyBytesForPath("/api/order"))
        assertEquals(128 * 1024, WebRemoteServer.maxBodyBytesForPath("/api/restore"))
        assertEquals(512 * 1024, WebRemoteServer.maxBodyBytesForPath("/api/subtitle/upload"))
    }
}
