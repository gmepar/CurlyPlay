package io.github.gmepar.curlyplay

import android.view.KeyEvent
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import io.github.gmepar.curlyplay.data.CrashLogManager
import io.github.gmepar.curlyplay.data.PreferencesManager
import io.github.gmepar.curlyplay.data.UpdateManager
import io.github.gmepar.curlyplay.data.UrlSecurityValidator
import io.github.gmepar.curlyplay.player.AutoQualityController
import io.github.gmepar.curlyplay.player.PlayerConfigHelper
import io.github.gmepar.curlyplay.remote.WebRemoteServer
import io.github.gmepar.curlyplay.ui.KeyInputHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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

    @Test
    fun signingCertVerification_matchesIdenticalCertAndNormalizesCase() {
        val certA = UpdateManager.sha256Hex("curlyplay-release-key-v1".toByteArray(Charsets.UTF_8))
        assertEquals(64, certA.length)
        assertTrue(certA.all { it in '0'..'9' || it in 'a'..'f' })

        assertEquals(
            UpdateManager.SignatureCheckOutcome.MATCH,
            UpdateManager.evaluateSigningCertDigests(
                installedDigests = setOf(certA),
                archiveDigests = setOf(certA)
            )
        )
        assertEquals(
            UpdateManager.SignatureCheckOutcome.MATCH,
            UpdateManager.evaluateSigningCertDigests(
                installedDigests = setOf(certA.uppercase()),
                archiveDigests = setOf("  $certA  ")
            )
        )
    }

    @Test
    fun signingCertVerification_rejectsMismatchedCertificates() {
        val trustedCert = UpdateManager.sha256Hex("curlyplay-release-key".toByteArray(Charsets.UTF_8))
        val attackerCert = UpdateManager.sha256Hex("attacker-tampered-key".toByteArray(Charsets.UTF_8))
        val otherCert = UpdateManager.sha256Hex("another-untrusted-key".toByteArray(Charsets.UTF_8))

        assertEquals(
            UpdateManager.SignatureCheckOutcome.MISMATCH,
            UpdateManager.evaluateSigningCertDigests(
                installedDigests = setOf(trustedCert),
                archiveDigests = setOf(attackerCert)
            )
        )
        assertEquals(
            UpdateManager.SignatureCheckOutcome.MISMATCH,
            UpdateManager.evaluateSigningCertDigests(
                installedDigests = setOf(trustedCert),
                archiveDigests = setOf(attackerCert, otherCert)
            )
        )
    }

    @Test
    fun signingCertVerification_supportsMultiSignerAndRotationHistory() {
        val legacyCert = UpdateManager.sha256Hex("curlyplay-legacy-key".toByteArray(Charsets.UTF_8))
        val rotatedCert = UpdateManager.sha256Hex("curlyplay-rotated-key".toByteArray(Charsets.UTF_8))
        val coSignerCert = UpdateManager.sha256Hex("curlyplay-cosigner-key".toByteArray(Charsets.UTF_8))

        assertEquals(
            UpdateManager.SignatureCheckOutcome.MATCH,
            UpdateManager.evaluateSigningCertDigests(
                installedDigests = setOf(legacyCert, rotatedCert),
                archiveDigests = setOf(rotatedCert)
            )
        )
        assertEquals(
            UpdateManager.SignatureCheckOutcome.MATCH,
            UpdateManager.evaluateSigningCertDigests(
                installedDigests = setOf(legacyCert),
                archiveDigests = setOf(coSignerCert, legacyCert)
            )
        )
    }

    @Test
    fun signingCertVerification_emptyOemFallbackDoesNotFalseReject() {
        val trustedCert = UpdateManager.sha256Hex("curlyplay-release-key".toByteArray(Charsets.UTF_8))

        val archiveUnavailable = UpdateManager.evaluateSigningCertDigests(
            installedDigests = setOf(trustedCert),
            archiveDigests = emptySet()
        )
        assertEquals(UpdateManager.SignatureCheckOutcome.UNAVAILABLE_FALLBACK_TO_OS, archiveUnavailable)
        assertNotEquals(UpdateManager.SignatureCheckOutcome.MISMATCH, archiveUnavailable)

        assertEquals(
            UpdateManager.SignatureCheckOutcome.UNAVAILABLE_FALLBACK_TO_OS,
            UpdateManager.evaluateSigningCertDigests(
                installedDigests = emptySet(),
                archiveDigests = setOf(trustedCert)
            )
        )
        assertEquals(
            UpdateManager.SignatureCheckOutcome.UNAVAILABLE_FALLBACK_TO_OS,
            UpdateManager.evaluateSigningCertDigests(
                installedDigests = setOf(trustedCert),
                archiveDigests = setOf("", "   ")
            )
        )
        assertTrue(UpdateManager.extractJarCertDigests(File("nonexistent-curlyplay-update.apk")).isEmpty())
    }

    @Test
    fun updateVersionCheck_comparesStrictlyByNumericVersionCodeAcrossRebaseline() {
        // v1.5.0 (versionCode = 28) MUST be detected as newer than v4.2.0 (versionCode = 27)
        assertTrue(UpdateManager.isUpdateNewer(remoteVersionCode = 28, currentVersionCode = 27))
        // v1.6.0 (versionCode = 29) MUST be detected as newer than v1.5.0 (versionCode = 28)
        assertTrue(UpdateManager.isUpdateNewer(remoteVersionCode = 29, currentVersionCode = 28))
        // v1.6.1 (versionCode = 30) MUST be detected as newer than v1.6.0 (versionCode = 29)
        assertTrue(UpdateManager.isUpdateNewer(remoteVersionCode = 30, currentVersionCode = 29))
        // v1.6.2 (versionCode = 31) MUST be detected as newer than v1.6.1 (versionCode = 30)
        assertTrue(UpdateManager.isUpdateNewer(remoteVersionCode = 31, currentVersionCode = 30))
        // v1.7.0 (versionCode = 32) MUST be detected as newer than v1.6.2 (versionCode = 31)
        assertTrue(UpdateManager.isUpdateNewer(remoteVersionCode = 32, currentVersionCode = 31))
        // v1.7.1 (versionCode = 33) MUST be detected as newer than v1.7.0 (versionCode = 32)
        assertTrue(UpdateManager.isUpdateNewer(remoteVersionCode = 33, currentVersionCode = 32))
        assertFalse(UpdateManager.isUpdateNewer(remoteVersionCode = 33, currentVersionCode = 33))
        assertFalse(UpdateManager.isUpdateNewer(remoteVersionCode = 32, currentVersionCode = 33))
        assertFalse(UpdateManager.isUpdateNewer(remoteVersionCode = 0, currentVersionCode = 33))
    }

    @Test
    fun streamMimeDetection_identifiesHlsDashAndExtensionlessMpegTs() {
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            PlayerConfigHelper.resolveExplicitMimeType("https://tv.cdn.xsg.ge/gpb-1tv/index.m3u8")
        )
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            PlayerConfigHelper.resolveExplicitMimeType("http://85.117.61.84/silkuniversal/index.m3u8?v=1")
        )
        assertEquals(
            MimeTypes.VIDEO_MP2T,
            PlayerConfigHelper.resolveExplicitMimeType("http://example.ge/channel/mpegts")
        )
        assertEquals(
            MimeTypes.VIDEO_MP2T,
            PlayerConfigHelper.resolveExplicitMimeType("http://example.ge/live/stream.ts")
        )
        assertEquals(
            MimeTypes.APPLICATION_MPD,
            PlayerConfigHelper.resolveExplicitMimeType("https://cdn.example.com/live/manifest.mpd")
        )
        assertNull(PlayerConfigHelper.resolveExplicitMimeType("https://cdn.example.com/vod/movie.mp4"))
        assertNull(PlayerConfigHelper.resolveExplicitMimeType(""))
    }

    @Test
    fun offlineChannelAutoHide_defaultsToEnabledForCleanCatalog() {
        assertTrue(PreferencesManager.DEFAULT_WORKING_CHANNELS_ONLY)
    }

    @Test
    fun autoQualityController_downgradesOnRebuffersOrLowBandwidthAndRecoversCleanly() {
        val ctrl = AutoQualityController()
        ctrl.resetForChannel("https://example.com/live.m3u8", nowMs = 1_000L)
        assertEquals(AutoQualityController.Tier.NORMAL, ctrl.currentTier)

        // Initial tune rebuffers before first frame are ignored
        assertFalse(ctrl.onRebufferDetected(2_000L))
        assertFalse(ctrl.onRebufferDetected(3_000L))
        assertEquals(AutoQualityController.Tier.NORMAL, ctrl.currentTier)

        // First frame rendered -> playback smooth
        assertFalse(ctrl.onPlaybackSmooth(5_000L))

        // 2 genuine rebuffers within 35s -> silently step down to SLOW_540P (1.8 Mbps / 540p)
        assertFalse(ctrl.onRebufferDetected(10_000L))
        assertTrue(ctrl.onRebufferDetected(20_000L))
        assertEquals(AutoQualityController.Tier.SLOW_540P, ctrl.currentTier)

        // 2 additional rebuffers within 35s -> silently step down to ULTRA_SLOW_480P (1.0 Mbps / 480p)
        assertFalse(ctrl.onRebufferDetected(28_000L))
        assertTrue(ctrl.onRebufferDetected(36_000L))
        assertEquals(AutoQualityController.Tier.ULTRA_SLOW_480P, ctrl.currentTier)

        // High bandwidth alone before 90s smooth playback does NOT prematurely recover
        assertFalse(ctrl.onPlaybackSmooth(40_000L))
        assertFalse(ctrl.onBandwidthEstimate(6_000_000L, 100_000L))
        assertEquals(AutoQualityController.Tier.ULTRA_SLOW_480P, ctrl.currentTier)

        // Once >= 90s smooth playback AND bandwidth >= 4.5 Mbps -> silently restores NORMAL
        assertTrue(ctrl.onBandwidthEstimate(5_000_000L, 131_000L))
        assertEquals(AutoQualityController.Tier.NORMAL, ctrl.currentTier)

        // Low measured bandwidth (< 2.2 Mbps) immediately triggers SLOW_540P
        assertTrue(ctrl.onBandwidthEstimate(1_500_000L, 140_000L))
        assertEquals(AutoQualityController.Tier.SLOW_540P, ctrl.currentTier)

        // Channel switch resets tier back to NORMAL cleanly
        ctrl.resetForChannel("https://example.com/other.m3u8", nowMs = 150_000L)
        assertEquals(AutoQualityController.Tier.NORMAL, ctrl.currentTier)
    }

    @Test
    fun classicTvArrowKeys_mapUpDownToChannelsLeftRightToVolumeAndVodSeek() {
        // Live non-seekable TV: UP/DOWN = Channel Up/Down, LEFT/RIGHT = Volume Down/Up
        assertEquals(
            KeyInputHandler.LiveKeyAction.CHANNEL_UP,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_UP, isSeekable = false, isUpdateBannerVisible = false)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.CHANNEL_DOWN,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_DOWN, isSeekable = false, isUpdateBannerVisible = false)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.VOLUME_UP,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_RIGHT, isSeekable = false, isUpdateBannerVisible = false)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.VOLUME_DOWN,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_LEFT, isSeekable = false, isUpdateBannerVisible = false)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.OK_LIVE,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_CENTER, isSeekable = false, isUpdateBannerVisible = false)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.QUICK_BAR,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_MENU, isSeekable = false, isUpdateBannerVisible = false)
        )

        // Seekable VOD / Catch-Up: LEFT/RIGHT seek backward/forward instead of volume
        assertEquals(
            KeyInputHandler.LiveKeyAction.SEEK_FORWARD,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_RIGHT, isSeekable = true, isUpdateBannerVisible = false)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.SEEK_BACKWARD,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_LEFT, isSeekable = true, isUpdateBannerVisible = false)
        )
    }

    @Test
    fun updateBannerKeyRouting_handlesFocusAndActivationWithoutLeakingToDrawer() {
        assertEquals(
            KeyInputHandler.LiveKeyAction.UPDATE_BANNER_LEFT,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_LEFT, isSeekable = false, isUpdateBannerVisible = true)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.UPDATE_BANNER_RIGHT,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_RIGHT, isSeekable = false, isUpdateBannerVisible = true)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.UPDATE_BANNER_ACTIVATE,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_CENTER, isSeekable = false, isUpdateBannerVisible = true)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.UPDATE_BANNER_ACTIVATE,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_ENTER, isSeekable = false, isUpdateBannerVisible = true)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.CHANNEL_UP,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_UP, isSeekable = false, isUpdateBannerVisible = true)
        )
        assertEquals(
            KeyInputHandler.LiveKeyAction.CHANNEL_DOWN,
            KeyInputHandler.resolveLiveKeyAction(KeyEvent.KEYCODE_DPAD_DOWN, isSeekable = false, isUpdateBannerVisible = true)
        )
    }

    @Test
    fun urlSecurityValidator_allowsPublicAndLanAndBlocksLoopbackMetadataAndSchemes() {
        val allowed = listOf(
            "https://tv.cdn.xsg.ge/gpb-1tv/index.m3u8",
            "http://example.com:8080/live/playlist.m3u",
            // RFC1918 LAN IPTV proxies (NAS / TVHeadend / xTeVe) are intentionally permitted
            "http://192.168.1.50:9981/playlist/channels",
            "http://10.0.0.12:34400/m3u/xteve.m3u",
            "http://172.16.4.8:8080/live.m3u8"
        )
        for (url in allowed) {
            assertTrue("Expected safe playlist URL: $url", UrlSecurityValidator.isSafeExternalPlaylistUrl(url))
        }

        val blocked = listOf(
            "",
            "   ",
            "file:///etc/passwd",
            "content://com.android.providers/settings",
            "javascript:alert(1)",
            "data:text/plain;base64,SGVsbG8=",
            "gopher://127.0.0.1:6379/_INFO",
            "ftp://example.com/playlist.m3u",
            "http://localhost/playlist.m3u",
            "http://localhost:8787/api/state",
            "https://sub.localhost/secret.m3u",
            "http://127.0.0.1/playlist.m3u",
            "http://127.255.255.254:8080/live",
            "http://0.0.0.0/stream.m3u8",
            "http://0.1.2.3/stream.m3u8",
            "http://169.254.169.254/latest/meta-data/",
            "http://[::1]:8787/api/state",
            "http://[::]/live.m3u8",
            "http://[0:0:0:0:0:0:0:1]/live.m3u8",
            "http://[fe80::1]/live.m3u8",
            "http://[::ffff:127.0.0.1]/live.m3u8",
            "http://[::ffff:7f00:1]/live.m3u8",
            "http://[::ffff:169.254.169.254]/meta",
            "http://2130706433/live.m3u8",
            "http://0x7f000001/live.m3u8",
            "http://0177.0.0.1/live.m3u8",
            "https://example.com/has space.m3u8"
        )
        for (url in blocked) {
            assertFalse("Expected unsafe URL to be blocked: $url", UrlSecurityValidator.isSafeExternalPlaylistUrl(url))
        }
    }

    @Test
    fun urlSecurityValidator_redactUrlStripsCredentialsAndQueries() {
        val redacted = UrlSecurityValidator.redactUrl(
            "https://alice:hunter2@iptv.example.com/live/alice/hunter2/105.ts?token=supersecret&key=99"
        )
        assertFalse(redacted.contains("alice"))
        assertFalse(redacted.contains("hunter2"))
        assertFalse(redacted.contains("supersecret"))
        assertTrue(redacted.startsWith("https://[REDACTED]@iptv.example.com/live/[REDACTED]/[REDACTED]/105.ts?[REDACTED]"))
    }

    @Test
    fun crashLogManager_sanitizeRedactsSecretsAndPreservesStackTrace() {
        val raw = """
            java.lang.IllegalStateException: Fetch failed for https://user1:myPass99@portal.example.org/live/user1/myPass99/42.m3u8?token=tok_abc123&password=pw1
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.secretpayload
            X-Auth-Token: 9f86d081884c7d659a2feaa0c55ad015
            Payload: {"pin":"4829","password":"xtreamSecret"} with PIN 4829 and pin=4829
            	at io.github.gmepar.curlyplay.MainActivity.onCreate(MainActivity.kt:1702)
            	at android.app.Activity.performCreate(Activity.java:7136)
        """.trimIndent()

        val sanitized = CrashLogManager.sanitize(raw)

        // All sensitive values must be stripped
        assertFalse(sanitized.contains("user1"))
        assertFalse(sanitized.contains("myPass99"))
        assertFalse(sanitized.contains("tok_abc123"))
        assertFalse(sanitized.contains("pw1"))
        assertFalse(sanitized.contains("secretpayload"))
        assertFalse(sanitized.contains("9f86d081884c7d659a2feaa0c55ad015"))
        assertFalse(sanitized.contains("xtreamSecret"))
        assertFalse(sanitized.contains("4829"))
        assertFalse(sanitized.contains("[REDACTED]]"))

        // Stack trace lines must remain intact for debugging
        assertTrue(sanitized.contains("java.lang.IllegalStateException"))
        assertTrue(sanitized.contains("at io.github.gmepar.curlyplay.MainActivity.onCreate(MainActivity.kt:1702)"))
        assertTrue(sanitized.contains("at android.app.Activity.performCreate(Activity.java:7136)"))
        assertTrue(sanitized.contains("Authorization: [REDACTED]"))
        assertTrue(sanitized.contains("X-Auth-Token: [REDACTED]"))
    }

    @Test
    fun webRemotePinVerification_usesConstantTimeMatchAndRejectsMismatch() {
        assertTrue(WebRemoteServer.verifyPinConstantTime("4829", "4829"))
        assertTrue(WebRemoteServer.verifyPinConstantTime(" 4829 ", "4829"))
        assertFalse(WebRemoteServer.verifyPinConstantTime("4820", "4829"))
        assertFalse(WebRemoteServer.verifyPinConstantTime("482", "4829"))
        assertFalse(WebRemoteServer.verifyPinConstantTime("48290", "4829"))
        assertFalse(WebRemoteServer.verifyPinConstantTime("", "4829"))
        assertFalse(WebRemoteServer.verifyPinConstantTime(null, "4829"))
        assertFalse(WebRemoteServer.verifyPinConstantTime("4829", ""))
    }

    @Test
    fun appConfig_userAgentsContainBuildVersionAndAreNonBlank() {
        assertTrue(AppConfig.VERSION_NAME.isNotBlank())
        assertTrue(AppConfig.VERSION_CODE > 0)
        assertTrue(AppConfig.GITHUB_USER_AGENT.isNotBlank())
        assertTrue(AppConfig.GITHUB_USER_AGENT.contains(BuildConfig.VERSION_NAME))
        assertTrue(AppConfig.XTREAM_USER_AGENT.isNotBlank())
        assertTrue(AppConfig.XTREAM_USER_AGENT.contains(BuildConfig.VERSION_NAME))
        assertTrue(AppConfig.IPTV_STREAM_USER_AGENT.isNotBlank())
        assertEquals(AppConfig.IPTV_STREAM_USER_AGENT, PlayerConfigHelper.IPTV_USER_AGENT)
    }
}
