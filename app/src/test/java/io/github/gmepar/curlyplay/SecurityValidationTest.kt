package io.github.gmepar.curlyplay

import androidx.media3.common.C
import io.github.gmepar.curlyplay.data.PreferencesManager
import io.github.gmepar.curlyplay.data.UpdateManager
import io.github.gmepar.curlyplay.player.PlayerConfigHelper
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

    @Test
    fun lanAndDnsRebindingGuards_acceptPrivateLanAndRejectPublicOrigins() {
        assertTrue(WebRemoteServer.isPrivateLanAddress("192.168.1.42"))
        assertTrue(WebRemoteServer.isPrivateLanAddress("10.0.0.5"))
        assertTrue(WebRemoteServer.isPrivateLanAddress("172.16.4.9"))
        assertTrue(WebRemoteServer.isPrivateLanAddress("127.0.0.1"))
        assertTrue(WebRemoteServer.isPrivateLanAddress("::1"))
        assertTrue(WebRemoteServer.isPrivateLanAddress("fe80::1234%wlan0"))

        assertFalse(WebRemoteServer.isPrivateLanAddress("8.8.8.8"))
        assertFalse(WebRemoteServer.isPrivateLanAddress("1.1.1.1"))
        assertFalse(WebRemoteServer.isPrivateLanAddress("172.32.0.1"))
        assertFalse(WebRemoteServer.isPrivateLanAddress("evil.com"))

        assertTrue(WebRemoteServer.isAllowedHostHeader("192.168.1.50:8787"))
        assertTrue(WebRemoteServer.isAllowedHostHeader("curlyplay.local:8787"))
        assertTrue(WebRemoteServer.isAllowedHostHeader("localhost:8787"))
        assertTrue(WebRemoteServer.isAllowedHostHeader("[::1]:8787"))
        assertFalse(WebRemoteServer.isAllowedHostHeader(null))
        assertFalse(WebRemoteServer.isAllowedHostHeader(""))
        assertFalse(WebRemoteServer.isAllowedHostHeader("evil.example.com:8787"))
        assertFalse(WebRemoteServer.isAllowedHostHeader("192.168.1.50.evil.com:8787"))

        assertTrue(WebRemoteServer.isAllowedOriginHeader(null))
        assertTrue(WebRemoteServer.isAllowedOriginHeader(""))
        assertTrue(WebRemoteServer.isAllowedOriginHeader("http://192.168.1.50:8787"))
        assertTrue(WebRemoteServer.isAllowedOriginHeader("http://curlyplay.local:8787"))
        assertTrue(WebRemoteServer.isAllowedOriginHeader("http://localhost:8787"))
        assertFalse(WebRemoteServer.isAllowedOriginHeader("https://attacker.example"))
        assertFalse(WebRemoteServer.isAllowedOriginHeader("null"))
        assertFalse(WebRemoteServer.isAllowedOriginHeader("javascript:alert(1)"))
    }

    @Test
    fun updateUrlAllowList_enforcesHttpsAndTrustedGithubHosts() {
        assertTrue(
            UpdateManager.isAllowedUpdateUrl(
                "https://github.com/gmepar/CurlyPlay/releases/download/latest/CurlyPlay-release.apk"
            )
        )
        assertTrue(
            UpdateManager.isAllowedUpdateUrl(
                "https://objects.githubusercontent.com/github-production-release-asset-123/CurlyPlay-release.apk"
            )
        )
        assertTrue(
            UpdateManager.isAllowedUpdateUrl(
                "https://release-assets.githubusercontent.com/github-production-release-asset-123/CurlyPlay-release.apk"
            )
        )

        val blocked = listOf(
            "http://github.com/gmepar/CurlyPlay/releases/download/latest/CurlyPlay-release.apk",
            "https://github.com/otheruser/evil/releases/download/v1/app.apk",
            "https://evil.github.com.attacker.net/gmepar/CurlyPlay/app.apk",
            "https://evil.example/CurlyPlay-release.apk",
            "https://user:pass@github.com/gmepar/CurlyPlay/app.apk",
            "https://github.com:8443/gmepar/CurlyPlay/app.apk"
        )
        for (url in blocked) {
            assertFalse("Expected update URL to be blocked: $url", UpdateManager.isAllowedUpdateUrl(url))
        }
    }

    @Test
    fun backupPayloadValidation_enforcesSizeCapAndAllowedKeys() {
        assertTrue(PreferencesManager.isBackupPayloadSizeValid("""{"schemaVersion":2,"app":"CurlyPlay"}"""))
        assertFalse(PreferencesManager.isBackupPayloadSizeValid(""))
        assertFalse(PreferencesManager.isBackupPayloadSizeValid("a".repeat(PreferencesManager.MAX_BACKUP_JSON_BYTES + 1)))

        assertTrue(
            PreferencesManager.areBackupKeysAllowed(
                topKeys = listOf("schemaVersion", "app", "favorites", "preferences"),
                prefKeys = listOf("surfaceThemeId", "autoStallGuardEnabled", "miniRemoteDpadZap")
            )
        )
        assertFalse(
            PreferencesManager.areBackupKeysAllowed(
                topKeys = listOf("schemaVersion", "app", "__proto__"),
                prefKeys = emptyList()
            )
        )
        assertFalse(
            PreferencesManager.areBackupKeysAllowed(
                topKeys = listOf("schemaVersion", "app", "preferences"),
                prefKeys = listOf("aspectRatioMode", "injectedSecretKey")
            )
        )
    }

    @Test
    fun transientRetryPolicy_usesSmoothBackoffAndFailsFastOnPermanent4xx() {
        assertEquals(800L, PlayerConfigHelper.computeTransientRetryDelayMs(1, 503))
        assertEquals(1_600L, PlayerConfigHelper.computeTransientRetryDelayMs(2, 504))
        assertEquals(2_800L, PlayerConfigHelper.computeTransientRetryDelayMs(3, null))
        assertEquals(2_800L, PlayerConfigHelper.computeTransientRetryDelayMs(4, 502))
        assertEquals(C.TIME_UNSET, PlayerConfigHelper.computeTransientRetryDelayMs(5, 503))
        assertEquals(C.TIME_UNSET, PlayerConfigHelper.computeTransientRetryDelayMs(1, 404))
        assertEquals(C.TIME_UNSET, PlayerConfigHelper.computeTransientRetryDelayMs(1, 403))
    }
}
