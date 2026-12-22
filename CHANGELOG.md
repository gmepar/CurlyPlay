# Changelog

All notable changes to **CurlyPlay** (`io.github.gmepar.curlyplay`, formerly `com.mytv.hyundai` prior to the universal platform milestone) are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

> **Version Re-Baseline Note (`v1.5.0`, `versionCode = 28`):** Starting with `v1.5.0`, CurlyPlay adopts clean public `1.x.y` semantic versioning while strictly incrementing Android `versionCode` (`27 → 28`) so existing devices on `v4.2.0` update seamlessly in one click with zero uninstall. Historical internal milestones below map cleanly onto the `1.0 → 1.5` evolution:
> - **`1.0` Era (`v1.0–v2.9`)**: Core 1 GB RAM Android TV player, EPG, Catch-Up, Phone PWA Remote, and SHA-256 self-updater.
> - **`1.1–1.2` Era (`v3.0–v3.3`)**: 2-Pane Settings Hub, PWA 4.0 + mDNS (`curlyplay.local`), Multi-Playlist/Xtream, `.srt` upload, zero-stutter IPTV playback overhaul, universal `io.github.gmepar.curlyplay` package, Leanback banner, `DeviceProfile`, and Android 7–14 compatibility.
> - **`1.3–1.4` Era (`v4.0–v4.2`)**: 5-button mini-remote & touchscreen adaptation, 5 JUnit4 CI test suites, 196 live-verified channels (including Silk Universal) with 100% raster logos, cinema splash + 48 kHz TV audio engine, `SmoothToggleSwitch`, `SignalPulseView` offline overlay, cross-API signing certificate verification, and always-on auto-updating 3-mirror EPG.

---

## [1.7.1] — 2026-12-22 (`versionCode = 33`)

### Changed
- **Centralized Build & HTTP User-Agent Configuration (`AppConfig.kt`)**:
  - Added `AppConfig` deriving `VERSION_NAME`, `VERSION_CODE`, `GITHUB_USER_AGENT`, and `XTREAM_USER_AGENT` directly from `BuildConfig` alongside `IPTV_STREAM_USER_AGENT` (referenced by `PlayerConfigHelper.IPTV_USER_AGENT`).
  - Replaced all hardcoded `CurlyPlay/1.x.x` User-Agent strings across `UpdateManager`, `EpgManager`, `HealthStatusManager`, `LogoLoader`, `PlaylistRepository`, and `XtreamClient` so future releases only bump `app/build.gradle.kts` and `version.json`.
- **Modular Controller Extractions from `MainActivity.kt` (Zero UI or Behavioral Changes)**:
  - **`ui/UpdateFlowController.kt`**: Extracted manifest checking, post-splash deferred update banner presentation & D-pad focus routing, verified APK download/install via `UpdateManager`, AOSP 9 installer bounce-back recovery (`handlePendingResumeIfNeeded`), Downloads export, and WebRemote update status/trigger payloads behind an explicit `Host` interface.
  - **`ui/OverlayCoordinator.kt`**: Extracted Quick Controls / DVR Bar show/hide/auto-hide, animated offline/reconnecting overlay (`SignalPulseView` + shimmer), unavailable-channel overlay, conflicting-overlay dismissal, unified `isAnyOverlayOpen()` / `isAnyInteractiveOverlayOpen()` queries, and `onPause()` / `onDestroy()` animator cleanup.
  - **`player/PlaybackController.kt`**: Extracted Media3 ExoPlayer creation/release, `MediaItem` / `MediaSource` construction via `PlayerConfigHelper`, `BandwidthMeter` + `AutoQualityController` adaptation, `FailoverManager` rollover hooks, `isRecoverableLiveError()`, silent live self-healing reconnects (`trySilentLiveSelfHeal()`), and stall/recovery timers using `applicationContext` only.

### Added
- **Centralized Config & Upgrade Unit Tests (`SecurityValidationTest.kt`)**: Added JUnit4 tests verifying `AppConfig` User-Agent formatting against `BuildConfig.VERSION_NAME`, `PlayerConfigHelper.IPTV_USER_AGENT` alignment, and `1.7.0 (32) → 1.7.1 (33)` numeric `versionCode` detection.

---

## [1.7.0] — 2026-12-22 (`versionCode = 32`)

### Security
- **Unified SSRF & Scheme Validator (`UrlSecurityValidator.kt`, `PlaylistRepository.kt`, `XtreamClient.kt`, `LogoLoader.kt`, `EpgManager.kt`, `WebRemoteServer.kt`)**:
  - Consolidated URL validation into pure-Kotlin `UrlSecurityValidator.isSafeExternalPlaylistUrl()` allowing only `http://`/`https://` and intentionally preserving RFC1918 LAN proxies (`192.168.x.x`, `10.x.x.x`, `172.16–31.x.x`), while rejecting `file://`, `content://`, `javascript:`, `data:`, `gopher:`, `ftp:`, `localhost`, `*.localhost`, `127.0.0.0/8`, `0.0.0.0/8`, `169.254.0.0/16`, `::1`, `::`, `fe80::/10`, IPv4-mapped IPv6 (`::ffff:127.0.0.1`, `::ffff:7f00:1`), and obfuscated integer/hex/octal loopback/metadata hosts.
  - Closed redirect-based SSRF in `PlaylistRepository` and `XtreamClient` by replacing automatic `instanceFollowRedirects = true` with a manual 4-hop redirect loop that re-validates every hop through `UrlSecurityValidator`.
- **LAN Phone PWA Remote Hardening (`WebRemoteServer.kt`)**:
  - Added dedicated per-IP state-changing mutation rate limiting (`25` `POST`/`PUT`/`DELETE` requests per `10 s` → `429` + `Retry-After`) with bounded IP tracker eviction (`MAX_TRACKED_RATE_IPS = 64`), extracted testable constant-time PIN verification (`verifyPinConstantTime` via `MessageDigest.isEqual`), extended DNS Rebinding/CSRF `Host`/`Origin` enforcement to `PUT`, rejected `Transfer-Encoding: chunked` on `POST`/`PUT` with `413 Payload Too Large` prior to memory buffering, tightened `Content-Security-Policy` (`img-src 'self' data: blob: https:`), added defensive `escapeHtml()` (maintaining zero `innerHTML` usage), and fixed `URL.revokeObjectURL()` cleanup in backup downloads.
- **Android Manifest & CI Least-Privilege Hardening (`AndroidManifest.xml`, `res/xml/data_extraction_rules.xml`, `.github/workflows/*.yml`)**:
  - Added Android 12–14 `data_extraction_rules.xml` disabling cloud backup & device transfer across all storage domains, and required `android.permission.RECEIVE_BOOT_COMPLETED` on `BootReceiver` to prevent unprivileged `QUICKBOOT_POWERON` spoofing.
  - Restricted top-level GitHub Actions workflow permissions to `contents: read` (scoping write permissions strictly to individual publishing jobs) and added explicit job timeouts (`timeout-minutes: 20` on `health-check.yml`, `15` on `update-epg.yml`).

### Fixed
- **1 GB RAM & 8 GB Storage Stability (`UpdateManager.kt`, `LogoLoader.kt`, `EpgManager.kt`, `MemoryHygieneManager.kt`, `MainActivity.kt`)**:
  - Added automatic startup cleanup (`UpdateManager.cleanupStaleApks()`) deleting leftover `.tmp`/`.part` files, corrupt downloads, already-installed APKs (`versionCode <= installed`), and abandoned updates older than 7 days from `cacheDir/updates` and `filesDir/updates`.
  - Enforced a strict `<= 25 MB` LRU disk cache cap in `LogoLoader` (trimming oldest cached logos down to `20 MB` and touching accessed files hourly) and fixed `LogoLoader.shutdown()` to remove pending `mainHandler` callbacks.
  - Added `EpgManager.pruneExpiredPrograms()` wired into `MemoryHygieneManager` (`TRIM_MEMORY_BACKGROUND` / moderate / critical trims) to keep in-memory EPG heap flat across multi-hour viewing sessions.
  - Fixed `MainActivity.onPause()` to cancel background EPG retry/periodic refresh, Stage-3 init, VOD pill, and switch-fade runnables (re-arming periodic EPG refresh cleanly in `onResume()`), and cancelled banner/overlay view animators in `onDestroy()`.

### Added
- **Privacy-First Local Crash Diagnostics (`CrashLogManager.kt`, `WebRemoteServer.kt`, `MainActivity.kt`)**:
  - Added zero-telemetry local crash recording to `filesDir/last_crash.txt` (single latest crash, hard-capped at `<= 32 KB` with UTF-8-safe truncation) storing UTC timestamp, app version, Android API level, device model, JVM heap stats, thread name, and stack trace after stripping URL userinfo/queries, Xtream path credentials, auth headers, and PINs.
  - Added authenticated `GET /api/crash-log` (`200 OK` `.txt` attachment or `204 No Content`) and a subtle `"ბოლო ქრაშ-ლოგი (.txt)"` download button strictly inside the Phone PWA Remote (`მედია და მართვა` tab) — zero TV UI changes.
- **v1.7.0 JUnit4 Unit Tests (`SecurityValidationTest.kt`, `EpgParserTest.kt`)**:
  - Added pure-JVM unit tests covering `UrlSecurityValidator` allow/block matrices & `redactUrl()`, `CrashLogManager.sanitize()`, `WebRemoteServer.verifyPinConstantTime()`, `EpgManager.pruneExpiredPrograms()`, and `1.6.2 (31) → 1.7.0 (32)` numeric `versionCode` progression.

---

## [1.6.2] — 2026-12-16 (`versionCode = 31`)

### Fixed
- **`სილქ უნივერსალი` SMPTE Color Bars & Visual Stream Audit (`channels.json`, `scripts/health_check.py`, `.github/workflows/health-check.yml`)**:
  - Permanently removed `http://dvrfl05.bozztv.com/gin-silkuniversal/index.m3u8` (which broadcast static SMPTE vertical rainbow color bars) and promoted the visually verified live 1080p broadcast `http://85.117.61.84/silkuniversal/index.m3u8` to Primary.
  - Added automated `ffmpeg` raw-RGB SMPTE vertical color-bar & solid blank-screen detection (`detect_visual_test_pattern`) to `scripts/health_check.py` (with `ffmpeg` installed in `.github/workflows/health-check.yml`) so test patterns are caught and demoted automatically every 6 hours.
  - Visually verified all **16/16** live Georgian + Setanta channels (`#1 .. #16` in `ქართული`) with 2-frame motion checks.
- **Unreachable Startup Update Banner on TV Remote (`activity_main.xml`, `KeyInputHandler.kt`, `MainActivity.kt`)**:
  - Deferred `layoutUpdateBanner` display until after the cinema launch splash dissolves, elevated & focused `btnUpdateBannerNow` (`"განახლება"`) automatically on show, and added high-priority D-pad routing in `KeyInputHandler` (`←`/`→` switches between `"განახლება"` and `"მოგვიანებით"`, `OK` clicks the focused banner button without leaking to the Channel Drawer, `BACK` dismisses cleanly, and `↑`/`↓` dismisses & zaps seamlessly).
- **Smoother Direct In-App Update Flow on AOSP 9 TVs (`MenuDialogs.kt`, `UpdateManager.kt`, `dialog_permission_helper.xml`, `MainActivity.kt`)**:
  - Stopped prematurely revealing/focusing `"Download-ში შენახვა"` when the Android Package Installer launches cleanly (`InstallResult.LAUNCHED`); kept direct installation as the primary path and prioritized `ACTION_MANAGE_UNKNOWN_APP_SOURCES → ACTION_SECURITY_SETTINGS → ACTION_APPLICATION_DETAILS_SETTINGS → ACTION_SETTINGS` in `UpdateManager.openHiddenInstallSettings()`, surfacing `dialog_permission_helper.xml` (primary `"ნებართვის გახსნა"` + optional `"Download-ში შენახვა"`) only if AOSP actually blocks or bounces back.

### Changed
- **Classic TV Remote Arrow Keys on Live Video (`KeyInputHandler.kt`, `MainActivity.kt`, `strings.xml`, `dialog_remote_guide.xml`, `README.md`)**:
  - Mapped unobstructed live TV arrows to classic TV ergonomics: **`↑` / `↓`** = Channel Up / Channel Down, **`←` / `→`** = Volume Down / Volume Up (`STREAM_MUSIC` with system volume UI; seekable VOD/Catch-Up still seeks `-10s` / `+10s`), short **`OK`** = Channel Drawer, and **Long-press `OK` (500 ms) / `MENU`** = Quick Controls Bar.
  - Removed the now-redundant `"ისრებით არხების გადართვა (მინი პულტი)"` toggle from Settings Hub and updated the in-app Remote Guide.

### Added
- **Classic Arrow & Update Banner Unit Tests (`SecurityValidationTest.kt`)**: Added JUnit4 tests covering `KeyInputHandler.resolveLiveKeyAction(...)` across live TV, seekable VOD, and visible Update Banner states, plus `v1.6.1 (30) → v1.6.2 (31)` numeric upgrade detection.

---

## [1.6.1] — 2026-12-16 (`versionCode = 30`)

### Fixed
- **Broken Chunkless HLS Starts (`სილქ უნივერსალი`) & Mid-Stream Drops (`GDS`, `Setanta`) (`PlayerConfigHelper.kt`, `MainActivity.kt`, `FailoverManager.kt`)**:
  - Disabled `setAllowChunklessPreparation(false)` on `HlsMediaSource.Factory` so regional IPTV streams with quirky `CODECS` attributes (e.g., `avc1.64081f` on `bozztv.com`) decode cleanly on AOSP 9 MediaCodec instead of hanging black.
  - Added clean persistent HTTP headers (`Accept: */*`, `Connection: keep-alive`) and tightened `LiveConfiguration` (`6 s` target / `3–15 s` window) to stay safely inside 4-segment (`20 s`) regional Flussonic sliding windows.
  - Implemented **silent mid-stream self-healing reconnect**: automatically recovers invisibly (zero error popups, zero black fade veil) from `BehindLiveWindowException`, transient network/container IO errors, unexpected live `STATE_ENDED`, and `>= 6 s` mid-playback stalls via up to 2 silent in-place `seekToDefaultPosition() + prepare()` reconnects (`600 ms` backoff), automatic backup rollover in `FailoverManager`, and automatic retry-counter reset after `>= 20 s` of smooth playback.
- **Zero-Nagging Live TV Experience (`MainActivity.kt`)**:
  - Suppressed all non-essential live banners/toasts (backup-source badge, auto-quality downgrade toast, video-freeze recovery toast, redundant reconnect toast) and removed focus-stealing from the minimal unavailable notice so `CH+`/`CH-`, `DPAD_UP/DOWN`, `OK`, and `0–9` channel switching remain 100% instantaneous.

### Added
- **100% Automatic Bandwidth & Rebuffer Adaptation (`AutoQualityController.kt`, `PlayerConfigHelper.kt`, `MainActivity.kt`)**:
  - Continuously monitors ExoPlayer's `DefaultBandwidthMeter` estimate and mid-playback rebuffer frequency: silently steps down to `1.8 Mbps / 540p` on `< 2.2 Mbps` bandwidth or `>= 2` rebuffers in `35 s`, steps down to `1.0 Mbps / 480p` on `>= 2` further rebuffers (always with `exceedVideoConstraintsIfNecessary = true`), and automatically restores normal quality after `90 s` of smooth playback at `>= 4.5 Mbps`.
- **Sustained Multi-Refresh Stream Health Check & Unit Tests (`scripts/health_check.py`, `SecurityValidationTest.kt`, `ChannelNumberingTest.kt`)**:
  - Upgraded `scripts/health_check.py` to flag streams that drop or stall on consecutive playlist refreshes (`Poll #2` / `Poll #3`) and added JUnit4 unit tests covering `AutoQualityController` downgrade/recovery state transitions and strict Georgian-first contiguous catalog numbering.

### Changed
- **Setanta Inside `ქართული` & Strict `#1 .. #16` Georgian-First Numbering (`channels.json`, `DrawerController.kt`)**:
  - Moved all live Setanta channels (`Setanta Sports 2 Georgia`, `Setanta Sports 3`) into `ქართული` right after the Georgian TV block (`#1 .. #16`), followed immediately by all foreign TV channels (`#17 .. #173`) and `რადიო` (`#174 .. #182`), with explicit `"ქართული"`-first category ordering in `DrawerController`.

---

## [1.6.0] — 2026-12-16 (`versionCode = 29`)

### Fixed
- **Zero-Black-Screen Playback & MPEG-TS/HLS Resilience (`PlayerConfigHelper.kt`, `FailoverManager.kt`, `MainActivity.kt`)**:
  - Switched third-party IPTV playback to a standard Android TV Chrome `User-Agent` (keeping `CurlyPlay/1.6.0` strictly for GitHub infrastructure calls) with cross-protocol redirects and `8 s` connect / `12 s` read timeouts.
  - Added explicit `MimeTypes.VIDEO_MP2T` detection for extensionless `/mpegts` & `.ts` streams, `FLAG_ALLOW_NON_IDR_KEYFRAMES | FLAG_DETECT_ACCESS_UNITS` on `DefaultExtractorsFactory` / `DefaultHlsExtractorFactory`, and `setAllowChunklessPreparation(true)` for faster HLS startup.
  - Added a **7.5-second black-screen / buffering tune watchdog** that silently fails over to `backupUrls` or shows a sleek non-blocking recovery card (`"არხი დროებით მიუწვდომელია"` with 1-click `"შემდეგი არხი"` / `"თავიდან ცდა"`) instead of spinning indefinitely.
- **Anti-Stutter 1 GB RAM Streaming Profile (`PlayerConfigHelper.kt`, `MainActivity.kt`)**:
  - Tuned `DefaultLoadControl` (`15 s` min / `22 s` Low-RAM or `30 s` standard max / `2.5 s` start / `5.0 s` rebuffer / `0 s` back-buffer) with gentle `LiveConfiguration` (`7 s` target, `3.5–18 s` window, `0.97×–1.03×` drift correction) and Low-RAM Auto ABR guard (`1280×720`, `30 fps`, `3.8 Mbps` soft cap with `exceedVideoConstraintsIfNecessary = true`).
  - Deferred background EPG, health, and playlist syncs until live playback has been stable for `>= 4 s` after first video frame.
- **Live-Verified Channel Catalog Cleanup (`channels.json`, `LogoLoader.kt`)**:
  - Promoted smooth 720p Flussonic primary (`~1.2 Mbps`) for **`სილქ უნივერსალი`** (demoting 10 Mbps source to backup so 1 GB RAM TVs never choke), replaced dead streams for **`TV 25`**, **`СТС`**, **`LiveNOW from FOX`**, **`Scares by Shudder`**, and **`ToonGoggles`** with two-pass live-verified streams, added 4 newly verified live Georgian channels (**`GDS`**, **`ობიექტივი`**, **`თრიალეთი TV`**, **`რიონი TV 2`**) with bundled `<= 15 KB` PNG logos (`28` bundled Georgian PNGs), and removed 18 persistently dead/DRM streams (including the downed `nue01-edge01.itdc.ge` endpoints) for a spotless **182-channel** live catalog.

### Changed
- **24/7 Self-Healing Channel Health & 3-Mirror Silent Sync (`.github/workflows/health-check.yml`, `scripts/health_check.py`, `PlaylistRepository.kt`, `HealthStatusManager.kt`)**:
  - Upgraded GitHub Actions health monitoring from weekly to **every 6 hours** (`20 */6 * * *`), using standard Android TV Chrome `User-Agent`, sustained MPEG-TS checks, DRM rejection, conflict-safe `git pull --rebase` push retries, and synced GitHub Pages mirrors (`docs/channels.json`, `docs/health-status.json`, `docs/epg.xml.gz`).
  - Added 3-mirror HTTPS failover (`raw.githubusercontent.com` → `cdn.jsdelivr.net` → `gmepar.github.io`) + silent 3-hour background playlist/health refresh in-app, with automatic hiding of offline channels (`DEFAULT_WORKING_CHANNELS_ONLY`) enabled by default.
- **Streamlined Minimalist TV Menus (`DrawerController.kt`, `SettingsHubController.kt`, `activity_main.xml`, `MainActivity.kt`)**:
  - Decluttered Channel Drawer left rail to 3 crisp utility entries (`EPG ცხრილი`, `ძებნა`, `პარამეტრები`) and auto-hidden empty categories.
  - Simplified Quick Controls Bar (`DPAD_DOWN`) to 5 everyday essentials (`წინა არხი`, `EPG ცხრილი`, `ხარისხი / ხმა`, `მასშტაბი`, `პარამეტრები`) while moving power-user tools cleanly into a **4-tab Settings Hub** (`არხები და EPG`, `ეკრანი და ხმა`, `პულტი და განახლება` with a prominent accent-highlighted `"აპის განახლება"` status row, and `დამატებითი`).

### Added
- **v1.6.0 JUnit4 Unit Tests (`SecurityValidationTest.kt`)**: Added tests for `PlayerConfigHelper.resolveExplicitMimeType` (`.m3u8`, `/mpegts`, `.ts`, `.mpd`, `.mp4`), `PreferencesManager.DEFAULT_WORKING_CHANNELS_ONLY == true`, and `1.5.0 (28) → 1.6.0 (29)` numeric `versionCode` upgrade detection.

---

## [1.5.0] — 2026-12-15 (`versionCode = 28`)

### Changed
- **Public Semantic Version Re-Baseline (`4.2.0 → 1.5.0`, `versionCode 27 → 28`)**: Aligned public release numbering to clean `1.x.y` SemVer while strictly incrementing Android `versionCode` to `28`, preserving seamless 1-click in-app updates from `v4.2.0` (`versionCode = 27`) with zero uninstall.
- **Open-Source Showcase Documentation & Community Standards**: Overhauled `README.md` with comparison matrix, 30-second TV/Downloader/ADB install guide, full controls reference, build-from-source instructions, roadmap, and IPTV disclaimer; refreshed `SECURITY.md`, GitHub issue forms, `User-Agent` headers (`CurlyPlay/1.5.0`), and the GitHub Pages Install & Status Hub (`docs/index.html`).

### Added
- **Numeric `versionCode` Upgrade Unit Test (`SecurityValidationTest.kt`)**: Extracted `UpdateManager.isUpdateNewer(remoteVersionCode, currentVersionCode)` and added a JUnit4 unit test verifying that `v1.5.0` (`versionCode = 28`) is detected as strictly newer than `v4.2.0` (`versionCode = 27`).

---

## [4.2.0] — 2026-12-10

### Fixed
- **Permanent Fix for "EPG Unavailable" & Always-On Auto-Updating EPG (`EpgManager.kt`, `MainActivity.kt`, `network_security_config.xml`)**:
  - Added atomic local disk caching (`cacheDir/epg_cache.xml.gz`, protected in `MemoryHygieneManager`) so EPG loads instantaneously on startup without overwriting valid cached data unless fresh network XMLTV parses with `> 0` active/future programmes.
  - Added 3-mirror HTTPS failover (`raw.githubusercontent.com` → `cdn.jsdelivr.net` → `gmepar.github.io`, all enforced HTTPS in `network_security_config.xml`, `15 s` connect / `25 s` read timeouts, strict `<= 4 MB` cap).
  - Hardened XMLTV parsing on AOSP Android 9 (`KXmlParser`): wrapped every `parser.setFeature(...)` call individually in `try/catch (Throwable)`, added an initial header pre-scan rejecting `<!DOCTYPE` / `<!ENTITY` before parser invocation, added a zero-dependency `SAXParser` fallback, expanded `Locale.US` timestamp parsing (`+0400`, `+04:00`, `+0000`, `Z`, no-offset, 12-digit), and added normalized channel-name fallback matching across all TV/remote surfaces.
  - Wired automatic startup freshness checks (`4 h` TTL), exponential failure retry backoff (`20 s → 60 s → 3 min`), continuous `6 h` periodic background refresh, automatic `NetworkWatchdog` reconnect EPG refresh, live UI updates across Info Pill / Drawer / EPG Grid / On Now Hub / Settings Health Card, and diagnostic EPG status in Settings → `სისტემა`.
- **Twice-Daily Conflict-Safe GitHub Actions EPG Pipeline (`scripts/build_personal_epg.py`, `.github/workflows/update-epg.yml`)**:
  - Upgraded schedule to twice daily (`15 2,14 * * *` UTC) with a generous **60-hour** forward window (`TARGET_GZIP_BYTES = 780 KB`), resilient future-programme retention if any upstream feed temporarily fails, a non-empty safety floor (`>= 500` active/future programmes), automatic `docs/epg.xml.gz` GitHub Pages mirror sync, and conflict-safe `git pull --rebase` push retries.

### Added
- **New Open Georgian Channel — `სილქ უნივერსალი` (`SilkUniversal.ge`, `196` Total Channels)**: Added 6-gate two-pass live-verified **Silk Universal** (`ქართული`) with dual automatic failover streams (HD primary + international Flussonic backup), verified raster PNG logo + bundled `128×128` offline PNG (`app/src/main/assets/logos/silk_universal.png`, `25` bundled Georgian PNGs), and full Georgian XMLTV EPG matching (`158` channels / `16,989` programmes).
- **EPG Parser JUnit4 Unit Tests (`EpgParserTest.kt`)**: Added pure-JVM JUnit4 tests verifying all XMLTV timestamp offset formats, plain + GZIP XMLTV parsing with Georgian channel-name fallback, `<!DOCTYPE`/`<!ENTITY` XXE rejection, 4-hour cache staleness logic, and multi-mirror ordering.

---

## [4.1.2] — 2026-12-09

### Fixed
- **AOSP Android 9.0 (API 28) In-App Update `SIGNATURE_MISMATCH` False Positive (`UpdateManager.kt`)**: Fixed a known AOSP 9.0 `PackageManager.getPackageArchiveInfo(..., GET_SIGNING_CERTIFICATES)` bug where `signingInfo` returns `null` for APKs on disk. `UpdateManager` now requests `GET_SIGNING_CERTIFICATES or GET_SIGNATURES` on API 28+, aggregates SHA-256 certificate fingerprints across `apkContentsSigners`, `signingCertificateHistory`, and legacy `signatures`, falls back to direct `JarFile(apkFile, true)` X.509 certificate extraction, still strictly blocks wrong-package or disjoint-certificate APKs as `SIGNATURE_MISMATCH`, and delegates cleanly to Android's native `PackageInstaller` if a stripped OEM `PackageManager` still cannot expose archive digests (after mandatory HTTPS GitHub host allow-list + constant-time SHA-256 verification).

### Added
- **Signing Certificate Verification Unit Tests (`SecurityValidationTest.kt`)**: Added pure-JVM JUnit4 tests covering exact cert matching + case normalization, mismatched cert rejection (`SIGNATURE_MISMATCH`), multi-signer / key-rotation history matching, and stripped-OEM empty-digest fallback behavior.

---

## [4.1.1] — 2026-12-09

### Fixed
- **Audible Startup Chime & Menu Navigation Sounds on Android TV / AOSP 9 (`UiSoundEngine.kt`)**: Replaced silent `AudioTrack.MODE_STATIC` + `CONTENT_TYPE_SONIFICATION` playback with native **48 kHz stereo 16-bit PCM `.wav`** assets synthesized once into `cacheDir/ui_sounds/v2/` (protected in `MemoryHygieneManager`) and routed strictly through `AudioAttributes.USAGE_MEDIA` + `AudioAttributes.CONTENT_TYPE_MUSIC` (identical mixer path to ExoPlayer). Plays the 900 ms cinema startup chime (with 110 ms HDMI wake lead-in and `0.78f` peak) via auto-releasing **`MediaPlayer`** (without audio-focus listeners so ExoPlayer never silences it) and preloaded menu cues (`focus`, `select`, `back`, zero-padded to `110–140 ms` so TV HAL buffers never drop short bursts) via **`SoundPool`** (`maxStreams = 4`), both backed by an `AudioTrack.MODE_STREAM` fallback.
- **Complete Navigation Sound Coverage**: Wired debounced `playFocusTick()`, `playSelect()`, and `playBack()` consistently across D-Pad, touch/mouse selections, and same-key toggle dismissals in `MainActivity`, `KeyInputHandler`, `SettingsHubController`, `CategoryAdapter`, `ChannelAdapter`, `EpgGridAdapter`, `ChannelScheduleAdapter`, `OnNowAdapter`, `RecentStripAdapter`, and `MenuDialogs`, with instant live audio preview when toggling `"ჩართვის ხმა"` or `"მენიუს ხმები"` ON in Settings.

### Added
- **Silky-Smooth Animated Toggle Switches in Settings Hub (`SmoothToggleSwitch.kt`, `item_settings_option.xml`, `SettingsHubController.kt`)**: Built a lightweight zero-dependency pure-Canvas `48dp × 26dp` sliding switch (`220 ms` `PathInterpolator(0.22f, 1f, 0.36f, 1f)`, `ArgbEvaluator` track color blending `#2B3040` ↔ active `AccentTheme` with pearl-platinum high-contrast fallback for Classic White, `20dp` white thumb with drop shadow, ambient glow, and subtle `+3dp` mid-slide capsule stretch). Animates smoothly ONLY on `PAYLOAD_VALUE_UPDATE` (snapping instantly during scroll/bind with zero flicker on neighboring rows), syncs live on Accent changes (`PAYLOAD_THEME_UPDATE`), and pairs with a crisp `140 ms` micro-transition on multi-choice cycling value badges.

---

## [4.1.0] — 2026-12-09

### Fixed
- **Zero UI Boundary Overflows Across All Overlays & Settings**: Rebuilt the bottom Channel-Switch Info Pill (`channelBanner`) with strict `clipChildren="true"`, `clipToPadding="true"`, `clipToOutline="true"`, `outlineProvider="background"`, dynamic width clamping in `applyOverscanMargins()`, and bounded `0dp`/`weight="1"` text columns with `singleLine`/`ellipsize="end"`, plus matching outline clipping across `drawerEpgPreviewCard`, `dvrOverlay`, `recentStripOverlay`, `timeshiftOverlay`, `avSyncOverlay`, `tvNumberEntry`, and `item_settings_option.xml` (`maxWidth="188dp"` value badges).
- **Eliminated Settings Hub Flickering (`SettingsHubController.kt`)**: Added stable adapter IDs (`setHasStableIds(true)`), `PAYLOAD_VALUE_UPDATE` / `PAYLOAD_SELECTION_ONLY` partial payloads, and `updateOptionsInPlace()` diffing so toggling switches or changing options updates only the changed row without calling `notifyDataSetChanged()` or dropping focus.
- **Guaranteed Audible Startup Chime on AOSP TV HDMI (`UiSoundEngine.kt`)**: Rewrote synthesis to run synchronously on demand (`< 8 ms`, eliminating cold-start background race conditions) using 44.1 kHz stereo 16-bit PCM (`0.55f` peak major-9th cinema chord `C4+G4+D5+E5`, ~650 ms shimmer decay) routed via `AudioAttributes.USAGE_MEDIA` + `CONTENT_TYPE_SONIFICATION` on `MODE_STATIC` `AudioTrack`, triggered before ExoPlayer audio initialization.

### Added
- **Cinema-Grade Minimalist Startup Splash**: Replaced the ringed splash with a radial obsidian backdrop (`bg_splash_backdrop.xml`), an unobstructed `104dp` vector icon (`bg_launch_splash.xml` pixel-locked), spaced typography (`"CurlyPlay"`, `letterSpacing="0.14"`), and a `136dp × 2.5dp` gliding light beam (`bg_splash_track.xml` + `bg_splash_beam.xml`), dissolving cleanly (`alpha 1→0`, `scale 1.0→1.03`) on `onRenderedFirstFrame()`.
- **Animated Offline / Reconnecting Glass Overlay (`SignalPulseView.kt` & `NetworkWatchdog.kt`)**: Replaced the plain offline pill with a centered glass-dark card featuring a pure-Canvas pulsing signal arc (`SignalPulseView`), sweeping shimmer track, `1.2 s` loss debounce, focusable `"ხელახლა ცდა"` button (`checkNowAndRecoverIfOnline()`), and an emerald `#34D399` checkmark + `"კავშირი აღდგა"` recovery transition before auto-resuming playback (0% CPU while online).
- **Effortless 1-Click Updates & Ultra-Easy TV Install Hub**:
  - Smart background pre-check displaying a non-intrusive floating 1-click update banner (`layoutUpdateBanner`, shown at most once per `versionCode`) and a single-button Georgian permission helper (`dialog_permission_helper.xml`) with automatic `onResume()` installer continuation after returning from Unknown App Sources settings (preserving the v2.5.2 AOSP 9 direct-launch safeguard).
  - Phone PWA Remote 1-click TV update support (`GET /api/update/status`, `POST /api/update/install`) with live download progress bar in Tab 1.
  - Instant redirect landing page (`docs/dl.html`), offline pure-Python ISO/IEC 18004 inline SVG QR code + **"სწრაფი დაყენება ტელევიზორზე"** 3-method install hero in `docs/index.html`, and in-app **"აპის გაზიარება (QR)"** inside Settings → `სისტემა`.
- **Enterprise Security Hardening & Expanded Unit Tests**:
  - Added `api.github.com` to `network_security_config.xml` HTTPS enforcement; restricted `UpdateManager` downloads and every redirect hop to `github.com/gmepar/CurlyPlay/`, `objects.githubusercontent.com`, and `release-assets.githubusercontent.com`; added APK signing certificate SHA-256 fingerprint verification against the installed package (`SIGNATURE_MISMATCH`).
  - Hardened `WebRemoteServer` with LAN-only peer IP validation, DNS Rebinding & CSRF `Host`/`Origin` guards (`403`), 256-bit `SecureRandom` session tokens (`24 h` TTL, max `10` active sessions), `60 s` PIN brute-force cooldown (`429`), and **"ყველა პულტის გათიშვა"** (`revokeAllSessionsAndRotatePin()`) inside Settings → `პულტი და მართვა`.
  - Enforced strict `256 KB` payload cap and top-level/preference key allow-list on Backup/Restore JSON imports (`PreferencesManager`), backed by expanded JUnit4 tests in `SecurityValidationTest.kt`.

### Changed
- **Next-Level Anti-Stutter & Low-RAM Optimization (`PlayerConfigHelper.kt`, `LogoLoader.kt`, `MainActivity.kt`)**: Shared `DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)` across buffer profiles, disabled HDMI refresh-rate switching (`C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF`), enabled smooth mixed-MIME/non-seamless ABR with a `6.5 Mbps` Low-RAM Auto bitrate cap, added exponential transient retry backoff (`800ms → 1600ms → 2800ms`, failing fast on permanent 4xx), and paused new remote HTTP logo fetches in `LogoLoader` during `STATE_BUFFERING` while keeping 0 ms memory/asset/disk cache hits instant.
- **Author Attribution Standardized**: Unified all repository credits and license attribution to **Gigi Meparishvili** (`gmepar`).

---

## [4.0.1] — 2026-12-08

### Added
- **Expanded Curated Live Channel Catalog (`131 → 195` Channels, `+64` Six-Gate Live-Verified Additions)**:
  - **Georgian (`+6` live channels):** `მაესტრო`, `მარაო`, `POS TV`, `TV 25`, `Comedy TV` (in `ქართული`, expanding Georgian TV from 11 → 16) and `Setanta Sports 2 Georgia` (`1080p`, in `სპორტი`).
  - **English (`+39` live channels):** Movies & Series (`Dark Matter TV`, `Doctor Who Classic`, `Midnight Pulp`, `RetroCrush`, `AsianCrush`, `My Cinema Europe`), Documentaries (`True Crime`, `Unsolved Mysteries`, `Outdoor Channel HD`, `CGTN Documentary`), Sports (`NHL Network`, `NBA TV`, `PGA Tour`, `Motorvision`, `Stadium`, `SportsGrid`, `Outdoor America`), World News (`BBC News`, `Bloomberg TV`, `GB News`, `TRT World`, `Arirang TV`), Entertainment (`FailArmy`, `Dry Bar Comedy`, `Deal or No Deal`, `Fear Factor`, `Just for Laughs Gags`, `SNL Vault`), Music (`Now 70s`, `Now 80s`, `Now Rock`, `Stingray Classica`, `Movie Music by Stingray`), and Kids & Animation (`PBS Kids`, `Kartoon Channel!`, `Baby Shark TV`, `Super Simple Songs`, `ToonGoggles`, `Teletubbies`).
  - **Russian (`+19` live channels):** Movies & Series (`Хорошее Кино`, `Смотрим 100% Комедия`, `Смотрим 100% Детектив`, `НТВ Сериал`, `A2`), Documentaries & Culture (`Министерство идей`, `Home 4K`, `НТВ Стиль`, `Кулинар ТВ`), Kids (`Карусель`, `Смотрим 100% Мультики`, `Baby Time`), Music (`BRIDGE TV`, `BRIDGE Rock`, `Hit FM`), Sports (`Матч! Премьер`), and General/News (`НТВ`, `Москва. Доверие`, `Мир 24`).
  - Every single addition passed an ultra-strict 6-gate two-pass live verification pipeline (zero duplicates, HTTP 200 non-DRM live HLS/MPEG-TS, anti-stub/anti-promo filter, 7-second two-pass live sequence + distinct segment SHA-256 motion check, real `>= 250 kbps` bitrate + Video/Audio PMT verification, and zero short-TTL expiring tokens) and confirmed `64/64` online in `scripts/health_check.py`.
- **100% Verified Raster Logo Coverage (`195 / 195`) & Bundled Offline Georgian Icons (`24` PNGs)**: Verified every channel logo (`HTTP 200`, `<= 512 KB`, PNG/JPEG/WebP magic bytes, zero `.svg`, zero Wikimedia 429) and bundled 6 new `128×128` (`<= 9 KB`) offline Georgian PNG logos under `app/src/main/assets/logos/` (`maestro.png`, `marao.png`, `postv.png`, `tv25.png`, `comedy_tv.png`, `setanta_sports_2.png`) registered in `LogoLoader.kt`.

### Changed
- **Expanded EPG Coverage (`159 / 195` Channels, `8,492` Programmes)**: Added Georgian, English, and Russian aliases in `scripts/build_personal_epg.py` and rebuilt `epg.xml.gz` (`442.2 KB` gzipped, `26/26` feeds OK, `7,799` programme descriptions), updated `health-status.json`, and regenerated the GitHub Pages Live Status Dashboard (`docs/index.html`).

---

## [4.0.0] — 2026-12-08

### Added
- **First-Class 5-Button Mini-Remote Ergonomics**: Complete 1–2 click TV control using only `D-Pad`, `OK`, `Back`, `Home`, and `Volume` — `DPAD_DOWN` on live video now cleanly toggles the Quick Controls Bar (while `CH-`/`PAGE_DOWN` retain channel zapping), `KEYCODE_ESCAPE` is mapped universally alongside `KEYCODE_BACK` across `KeyInputHandler`, `MainActivity`, and `MenuDialogs`, and an optional **"ისრებით არხების გადართვა (მინი პულტი)"** toggle (OFF by default, synced in Backup/Restore v2) lets minimalist remotes zap channels with `←` / `→` on live video.
- **Clean Touchscreen Adaptation for Phones & Tablets (`TouchGestureHelper.kt`)**: Added `DeviceProfile.hasTouchscreen` detection and a touch-only gesture controller on `playerView` with zero interference on TV D-Pad navigation: single tap toggles the Quick Controls Bar with a touch-only `"მენიუ"` pill (invisible on TV), left-edge horizontal swipe opens the Channel Drawer, double tap left/right seeks `±10 s` on seekable VOD/Catch-Up, vertical swipes on left/right halves (strictly gated to `hasTouchscreen && !isTelevision`) adjust screen brightness / media volume with a minimal transient indicator pill, and tapping outside dialogs or `drawerScrim` dismisses overlays cleanly.
- **In-App Remote Controls Guide (`dialog_remote_guide.xml`)**: Added **"პულტის გზამკვლევი"** inside Settings → `პულტი და მართვა` displaying a scrollable, overscan-safe visual reference card for universal 5-button controls, full TV remote shortcuts with **live dynamic display of the 4 colored keys' configured actions**, and the live Phone Wi-Fi Remote address (`http://curlyplay.local:8787` + LAN IP).
- **Automated Kotlin JUnit4 Unit Test Suite in CI**: Extracted pure-Kotlin `ChannelNumbering` helper and added 4 JVM JUnit4 test suites (`M3uParserTest`, `ChannelNumberingTest`, `SubtitleSyncHelperTest`, `SecurityValidationTest`) running automatically via `gradle testDebugUnitTest` in both `.github/workflows/ci-validate.yml` and before release APK signing in `.github/workflows/build.yml`.

### Changed
- **100% Automatic Zero-Touch Source Failover (`FailoverManager.kt`)**: Added an in-memory **Session Working-URL Cache** (`ConcurrentHashMap`) so re-tuning a channel whose primary stream failed immediately starts on its last known working URL, tracked `triedUrls` per tune attempt so every distinct source is tried at most once (zero infinite loops), lowered unrecovered stall failover to `10 s`, and kept zero manual source switcher UI.
- **Broad OEM Audio-Codec Resilience (`PlayerConfigHelper.kt` & `MainActivity.kt`)**: Configured ExoPlayer with explicit movie/media `AudioAttributes` (`USAGE_MEDIA`, `AUDIO_CONTENT_TYPE_MOVIE`) and `setHandleAudioBecomingNoisy(true)`, disabled hardware `enableAudioTrackPlaybackParams` on Low-RAM and Android 7–9 boxes (`Build.VERSION_CODES.Q` threshold) to prevent OEM AudioTrack crackling/silence, and added single-shot automatic stereo downmix fallback (`setMaxAudioChannelCount(2)` + `setExceedAudioConstraintsIfNecessary(true)`) on surround audio decoder/AudioSink errors.

---

## [3.3.0] — 2026-12-08

### Changed
- **Branded Universal Package & Namespace (`io.github.gmepar.curlyplay`)**: Migrated `namespace`, `applicationId`, all 57 Kotlin source files, XML custom view declarations, ProGuard rules, CI release notes, and repository validation from `com.mytv.hyundai` to `io.github.gmepar.curlyplay` (dynamic `${applicationId}.fileprovider` preserved).
- **Universal Android TV / Google TV / Fire TV Launcher Assets**: Upgraded `drawable-xhdpi/tv_banner.png` to a cinema-grade `640×360 px` (`320×180 dp`) `#101218` Leanback banner, refined `mipmap-anydpi-v26` adaptive icons with `#101218` background, safe-zone inset foreground, Android 13–14 `<monochrome>` layer, and matching legacy `mipmap-*` PNGs, and added `<uses-feature android:name="android.hardware.wifi" android:required="false" />` for Ethernet-only TV boxes.

### Added
- **Dynamic Device-Tier Optimization (`DeviceProfile.kt`)**: Automatically detects `ActivityManager.isLowRamDevice`, total device RAM, `UiModeManager` TV mode, and screen density to tune `LogoLoader` `LruCache` (`3 MB` Low-RAM / `8 MB` Standard / `12 MB` High-RAM), `RecyclerView` view caches (`8` / `14` / `16`), and `PlayerConfigHelper` ExoPlayer buffer headroom (`prioritizeTimeOverSizeThresholds = true`), surfacing the active tier (`Low-RAM ოპტიმიზაცია` / `სტანდარტული რეჟიმი` / `მაღალი წარმადობა`) in Settings → `სისტემა`.
- **Full Android 7–14 (`API 24–34`) & Ethernet Compatibility Hardening**: Upgraded `UpdateManager.exportVerifiedApkToDownloads()` on Android 10–14 (`API 29+`) to atomic `MediaStore.Downloads` with `IS_PENDING` (zero `WRITE_EXTERNAL_STORAGE` required), enhanced `WebRemoteServer` and `MdnsAdvertiser` to detect wired Ethernet (`eth*`, `en*`, `usb*`, `rndis*`) alongside Wi-Fi and join mDNS multicast across all active LAN interfaces, guarded `MainActivity.hideSystemBars()` across API 30–34 `WindowInsetsController` and API 24–29 immersive sticky flags, and hardened `BootReceiver`, `NightAudioController`, and `UiSoundEngine` across diverse OEM ROMs.

---

## [3.2.1] — 2026-12-07

### Fixed
- **Permanent Unique Global Channel Numbering (`1..N` Everywhere)**: Added a persistent global `number: Int` on `Channel` derived from the ordered master channel list (`DrawerController.masterNumberedChannels`), preserved across all filtered categories, Favorites, Top 15, Recent, Hidden/Working filters, EPG Grid, On Now Hub, Global Search, Recent Channels Strip, Bottom Info Pill, Ambient overlay, 48h Schedule / Program Detail headers, and Phone PWA Remote (`/api/state`, `/api/now-playing`, `/api/epg/now`). TV numeric keypad (`1..999`) and Phone voice/keyboard number entry now always tune by unique global channel number with a clean `"არხი #N ვერ მოიძებნა"` fallback pill.
- **100% Working Raster Channel Logo Coverage & Offline Georgian Assets**: Audited and upgraded `channels.json` logo coverage from `102/131` to `131/131` (`100%`) and Georgian channels from `3/18` (`0/11` `ქართული` TV) to `18/18` (`100%`), replacing all missing, 404, >512 KB, and Wikimedia HTTP 429 URLs with live-verified non-Wikimedia PNG/JPG/WebP assets. Bundled `128×128 px` (`3–13 KB`) local PNG fallbacks for all 18 Georgian channels under `app/src/main/assets/logos/` and hardened `LogoLoader.kt` with `asset://logos/...` offline loading, 4-hop manual HTTP↔HTTPS redirect following with per-hop SSRF validation, `Accept: image/webp,image/png,image/jpeg,*/*`, and raster magic-byte verification.
- **Continuous Non-Looping Fast Vertical Scrolling in EPG Grid & Lists**: Added `VerticalFocusStepper` + `SafeLinearLayoutManager.onFocusSearchFailed()` fallback + explicit `android:focusable="false"` across all vertical `RecyclerView`s (`rvEpgGrid`, `rvOnNow`, `rvChannelSchedule`, `rvChannels`, `rvCategories`, `rvSearchResults`, `rvMenuOptions`, Settings Hub) and removed competing `smoothScrollBy` calls on focus change so holding `DPAD_DOWN` / `DPAD_UP` glides continuously from the first item to the last without looping among visible rows.

---

## [3.2.0] — 2026-12-07

### Fixed
- **Zero-Stutter IPTV Playback Engine**: Locked HLS `MediaItem.LiveConfiguration` speed to `1.0f` (`6s–8s` target offset), re-tuned all 3 `DefaultLoadControl` profiles with `prioritizeTimeOverSizeThresholds = true`, switched to `HlsMediaSource` (`allowChunklessPreparation = false`, `DefaultLoadErrorHandlingPolicy(4)`), and widened HTTP timeouts (`10s/15s`) with cross-protocol & 302 redirect support.
- **Eliminated Black-Screen Reload Loops & Flashing Loader**: Restricted `vSwitchFadeVeil` strictly to explicit user channel switches, added a `750 ms` debounce to `TopSlimLoaderView` during active playback, raised `FailoverManager` stall threshold to `12 s` (triggering only when a distinct `backupUrl` exists), and tightened `AutoStallGuard` to count only `> 2 s` sustained stalls (`3` in `120 s`, in-place 720p cap).
- **Zero-Overhead Audio Bypass**: `AvSyncAudioProcessor` returns `AudioFormat.NOT_SET` when `offsetMs == 0` (reconfiguring on demand when non-zero), and `NightAudioController` avoids instantiating `DynamicsProcessing` when disabled.
- **Purged Dead & Static-Ad ("Заглушка") Russian Channels**: Permanently removed 24 Russian channels redirecting to `cinerama.uz/blocked` or stuck in frozen static loops, rescued 3 channels via verified live backups (`155 → 131` channels), and upgraded `scripts/health_check.py` with automatic 2-sample static-ad/stub-loop detection.

### Added
- **Zero-Black-Screen Animated Splash & Synthesized Chime**: Pixel-aligned `Theme.CurlyPlay.Splash` (`bg_launch_splash.xml`) handing off seamlessly to an animated accent-ring splash held until `onRenderedFirstFrame()` (`4.5 s` ceiling), plus pure-Kotlin `< 100 KB` PCM `UiSoundEngine` (`playStartupChime`, `playFocusTick`, `playSelect`, `playBack`) and 3-stage async cold startup.
- **Security Hardening**: `SecureCredentialStore` (Android Keystore `AES/GCM/NoPadding` for Xtream passwords with legacy auto-migration), `CrashGuard` credential redaction, `WebRemoteServer` `8 s` socket timeout + 8-socket bound + `16 KB` header cap + `CSP`/`Referrer-Policy` headers, `fullBackupContent="false"`, strict HTTP/EPG byte caps + `DOCDECL` rejection, and release `Log.v/d/i` stripping.
- **9 Practical TV & Phone Features**: `FreezeWatchdog` (silent 10 s video freeze recovery), `350 ms` Smart Zapping with offline-channel skip, Hidden Channels & Categories Manager, Configurable Startup Channel, Idle Pause Screensaver (`5 / 10 / 15 min`), contextual VOD `.srt` Subtitle Sync Offset (`±0.5 s`, TV + Phone `POST /api/subtitle/offset`), Subtle UI Navigation Sounds, zero-bitmap `MonogramDrawable` fallback badges, and a compact System Health mini-card inside Settings → `სისტემა`.

### Changed
- Upgraded `LogoLoader` two-pass `BitmapFactory` cap to `128×128 px`, enforced `setHasFixedSize(true)` + `setItemViewCacheSize(8)` across all `RecyclerView`s, and synced all new preferences into Backup/Restore v2.

---

## [3.1.1] — 2026-12-07

### Fixed
- Eliminated focus-border overflow/clipping across menus, channels, settings, EPG, and dialogs by replacing `1.015f`/`1.02f` scale overshoot with strictly inset `1.0f` accent borders, `clipToOutline = true`, and uniform `RecyclerView` padding.
- Implemented universal same-key toggle behavior across all remote shortcuts (`ActiveToggleSurface` + `attachShortcutKeyListener`).
- Enabled 1-press `DPAD_RIGHT` (`→`) to open the 48-hour channel schedule directly from EPG Grid and Channel Drawer (and `DPAD_LEFT` / `BACK` to return with preserved focus).

---

## [3.1.0] — 2026-12-07

### Added
- **Permanent Zero-IP Discovery (`MdnsAdvertiser`)**: Advertises `http://curlyplay.local:8787` over LAN via `NsdManager` + defensive UDP multicast responder.
- **Phone PWA Remote 4.0**: 4-tab mobile layout (`პულტი / არხები / EPG / მედია`), Touch Swipe Trackpad, Live TV Keyboard typing (`POST /api/keyboard`), and Full Phone EPG + 48h schedules (`GET /api/epg/now`, `/api/epg/channel`).
- **Multi-Playlist & Xtream Codes Profiles (`PlaylistProfileManager`, `XtreamClient`)**: Add M3U URLs or Xtream Live/VOD accounts alongside the built-in catalog.
- **VOD Queue & `.srt` Subtitle Upload (`VodQueueManager`)**: Queue up to 20 VOD URLs with auto-advance and upload UTF-8 `.srt` subtitles (`<= 512 KB`).
- **GitHub Pages Live Status Dashboard**: Automated Georgian status dashboard (`scripts/generate_status_page.py` → `docs/index.html`).

---

## [3.0.0] — 2026-12-07

### Added
- Categorized 2-pane floating TV Settings Hub (`SettingsHubController`) replacing the long flat Settings list.
- 3 live dark Surface Themes (`SurfaceTheme`) + fast cold-start splash overlay.
- Recent Channels Quick Strip (`DPAD_UP`), Auto Top 15 `"ხშირად ნანახი"` (`WatchStatsManager`), `AutoStallGuard`, and Catch-Up / progressive Timeshift Seek UI (`±10s / ±1m / ±5m`).

### Changed
- De-cluttered the bottom Quick Controls Bar into a single row of 7 daily chips.

---

## [2.9.0] — 2026-12-07

### Added
- Seamless channel-switch fade veil + `2.5 dp` `TopSlimLoaderView`, TV Overscan calibration (`0% / 2% / 4%`), configurable OSD auto-hide timer (`2s / 4s / 6s`), Ultra-Minimal Banner mode, fast 10-channel page jump, debounced Drawer EPG Preview Card, 48-hour Channel Schedule, and installable standalone PWA Phone Remote with live Now-Playing sync.

---

## [2.8.0] — 2026-12-07

### Added
- Modular refactoring (`KeyInputHandler`, `PlayerConfigHelper`, `DrawerController`), `MemoryHygieneManager` (`onTrimMemory` + one-click cache clear), per-channel Aspect Ratio & Audio Track memory, Preferred Audio/Subtitle Language presets, 3 RAM-safe Buffer Profiles, and `HealthStatusManager` (`health-status.json` badges + `"მხოლოდ მუშა არხები"` filter).

---

## [2.7.1] — 2026-12-07

### Fixed
- Resolved off-main-thread `ExoPlayer` access crash in `/api/state`, added dedicated `POST /api/auth` PIN → token exchange with brute-force lockouts, and switched QR/PIN dialogs to live single-source-of-truth session getters.

---

## [2.7.0] — 2026-12-07

### Added
- Smart EPG Discovery Suite (Program Detail Card with `<desc>`, Global Channel + Program Search, `"რა გადის ახლა?"` Hub), VOD Continue Watching mode, Phone Web Remote 3.0 with browser Voice Search & Backup/Restore v2, expanded personal EPG builder, and automated dead-channel replacement Pull Requests.

---

## [2.6.0] — 2026-12-07

### Added
- 1-button Recall (`RecallManager`), Smart Live Failover (`FailoverManager`), `NetworkWatchdog`, real-time per-channel A/V Sync (`AvSyncAudioProcessor`), `NightAudioController`, Warm Eye-Care filter, Low Internet 720p mode, Subtitle Style customization, minimalist Ambient Clock screensaver, Remote Color Key remapping, and optional Launch on Boot (`BootReceiver`).

---

## [2.5.2] — 2026-12-07

### Fixed
- Removed hard `canRequestPackageInstalls()` pre-block in `UpdateManager` so stripped AOSP Android 9 TVs can launch the verified APK installer directly, plus hidden System Settings launcher and Save-to-Downloads fallback.

---

## [2.5.1] — 2026-12-07

### Fixed
- Eliminated drawer clipping, `RecyclerView` fast-scroll crashes (`SafeLinearLayoutManager` + `itemAnimator = null`), and Georgian typography clipping (`includeFontPadding="true"`).

---

## [2.5.0] and Earlier (`2.1.0` – `2.5.0`)
- Established Full EPG Grid, Pin & Reorder channels, 5 Accent Themes, Web Remote 2.x with QR auth, private release signing + SHA-256 update manifest CI, personal `epg.xml.gz` feed, weekly stream health checks, and DVR/catch-up playback.
