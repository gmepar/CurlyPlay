# Changelog

All notable changes to **CurlyPlay** (`io.github.gmepar.curlyplay`, formerly `com.mytv.hyundai` prior to v3.3.0) are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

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
