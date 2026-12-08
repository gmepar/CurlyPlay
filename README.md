<div align="center">

<img src="docs/assets/logo.png" alt="CurlyPlay Logo" width="96" height="96" />

# CurlyPlay

**A 60fps native Android TV IPTV & Media Hub engineered for 1 GB RAM AOSP hardware, paired with an installable PWA Phone Remote (mDNS) and self-healing GitHub CI/CD pipeline.**

[![Latest Release](https://img.shields.io/badge/release-v4.0.1-111827?style=for-the-badge&logo=github)](https://github.com/gmepar/CurlyPlay/releases/latest)
[![Release APK Build](https://img.shields.io/github/actions/workflow/status/gmepar/CurlyPlay/build.yml?branch=main&style=for-the-badge&label=signed%20apk&logo=githubactions)](https://github.com/gmepar/CurlyPlay/actions/workflows/build.yml)
[![CI Validator](https://img.shields.io/github/actions/workflow/status/gmepar/CurlyPlay/ci-validate.yml?branch=main&style=for-the-badge&label=ci%20validate&logo=githubactions)](https://github.com/gmepar/CurlyPlay/actions/workflows/ci-validate.yml)
[![Live Status Dashboard](https://img.shields.io/badge/status_dashboard-live-10b981?style=for-the-badge&logo=githubpages)](https://gmepar.github.io/CurlyPlay/)

[![Kotlin + XML Views](https://img.shields.io/badge/Kotlin-XML%20Views-7f52ff?style=flat-square&logo=kotlin&logoColor=white)](#engineering-highlights--1-gb-ram-architecture)
[![Android API 24-34](https://img.shields.io/badge/Android%20TV-API%2024%E2%80%9334-3ddc84?style=flat-square&logo=android&logoColor=white)](#local-build--release-signing)
[![Media3 ExoPlayer](https://img.shields.io/badge/Media3-1.4.1-2563eb?style=flat-square)](#system-architecture)
[![MIT License](https://img.shields.io/badge/License-MIT-64748b?style=flat-square)](LICENSE)

[**Download Signed APK (v4.0.1)**](https://github.com/gmepar/CurlyPlay/releases/download/latest/CurlyPlay-release.apk) · [**Live Channel Status Dashboard**](https://gmepar.github.io/CurlyPlay/) · [**Security Model**](SECURITY.md) · [**Changelog**](CHANGELOG.md)

</div>

---

## Engineering Highlights & 1 GB RAM Architecture

CurlyPlay (`io.github.gmepar.curlyplay`) is a universal Android TV, Google TV, Fire TV, and AOSP IPTV & media hub (`API 24–34`), dynamically scaling from resource-constrained **1 GB RAM AOSP Android 9 TVs** up to 4K flagship boxes and touch Android phones/tablets via `DeviceProfile`. Rather than shipping heavy cross-platform or UI frameworks, the entire application is written in **59 modular Kotlin files + native XML Views** (backed by **4 automated JUnit4 unit test suites** in CI) with only **7 runtime dependencies** (no Jetpack Compose, Glide, Coil, Retrofit, or Lottie) and R8 resource shrinking enabled in Release builds.

- **Zero-Stutter IPTV Playback Engine (`player/`)**: Locks HLS `MediaItem.LiveConfiguration` playback speed at `1.0f` (`6s–8s` target offset) to eliminate live-edge buffer starvation; uses 3 time-prioritized `DefaultLoadControl` profiles (`prioritizeTimeOverSizeThresholds = true`), `HlsMediaSource` with `allowChunklessPreparation = false` and `DefaultLoadErrorHandlingPolicy(4)`, resilient HTTP timeouts (`10s` connect / `15s` read, cross-protocol & 302 redirects), and a single reused `ExoPlayer` instance across channel switches.
- **Zero-Overhead Audio Bypass & Hardware-Safe DSP (`AvSyncAudioProcessor`, `NightAudioController`)**: At default `0 ms` A/V sync offset, `AvSyncAudioProcessor.onConfigure()` returns `AudioFormat.NOT_SET` for pure passthrough with zero per-frame PCM copying; `NightAudioController` (`DynamicsProcessing` on API 28+ with `LoudnessEnhancer` fallback) is never instantiated when OFF.
- **Anti-Reload, Zero-Touch Failover & OEM Audio Resilience (`FreezeWatchdog`, `AutoStallGuard`, `FailoverManager`, `PlayerConfigHelper`)**: Replaces aggressive black-screen reloads with calm recovery — `TopSlimLoaderView` is debounced by `750 ms` during active playback, `AutoStallGuard` ignores micro-blips (`< 2s`) and applies a session-only 720p cap in-place after 3 sustained stalls within 120 s (zero `player.prepare()`), `FailoverManager` performs 100% automatic Zero-Touch source failover after fatal errors or `10 s` stalls with an in-memory Session Working-URL Cache and per-tune loop prevention, `PlayerConfigHelper` configures `USAGE_MEDIA` `AudioAttributes`, `handleAudioBecomingNoisy`, OEM-safe `AudioTrack` playback params, and automatic stereo downmix fallback on surround decoder/sink failures, and `FreezeWatchdog` detects stuck video decoder frame counters after `10 s` for silent soft recovery.
- **Zero-Black-Screen Cold Start & 3-Stage Async Pipeline (`Theme.CurlyPlay.Splash`, `UiSoundEngine`)**: Cold launches render a pixel-aligned `#101218` + `112 dp` vector splash theme immediately from frame zero, handing off seamlessly to an animated accent-ring splash held until `onRenderedFirstFrame()` (`4.5 s` ceiling). A pure-Kotlin `< 100 KB` `AudioTrack` (`MODE_STATIC`, `USAGE_ASSISTANCE_SONIFICATION`) synthesizer plays a startup triad chime and debounced D-Pad cues without stealing ExoPlayer audio focus. Heavy background work (EPG XMLTV streaming, Web Remote + mDNS, health-status fetch, update check) is deferred `1.2 s` post-first-frame.
- **60fps Low-RAM RecyclerView & Bitmap Hygiene (`SafeLinearLayoutManager`, `LogoLoader`, `MonogramDrawable`, `MemoryHygieneManager`)**: Every `RecyclerView` enforces `SafeLinearLayoutManager`, `itemAnimator = null`, `setHasFixedSize(true)`, `setItemViewCacheSize(8)`, strict `clipChildren`/`clipToPadding`, and non-scaling `1.0f` inset focus borders (`clipToOutline = true`) with zero allocations inside `onBindViewHolder()`. `LogoLoader` runs two-pass `BitmapFactory.Options` downsampling capped at `128×128 px` inside a `3 MB` `LruCache` with zero-bitmap accent-tinted `MonogramDrawable` fallbacks and `onTrimMemory()` eviction.
- **Defense-in-Depth Security (`SecureCredentialStore`, `UpdateManager`, `WebRemoteServer`, `CrashGuard`)**: Xtream passwords are encrypted at rest with Android Keystore `AES/GCM/NoPadding`; in-app APK updates enforce strict GitHub HTTPS + ZIP `PK` magic + constant-time SHA-256 verification (launching the installer directly without dead-ending on stripped AOSP 9 TVs that hide `canRequestPackageInstalls`); XMLTV parsing disables `DOCTYPE`/XXE and enforces strict gzip/uncompressed caps; and the LAN Web Remote enforces PIN/token auth, brute-force rate limiting, `8 s` socket timeouts, an 8-socket thread cap, strict CSP/SSRF guards, and zero `innerHTML`.

---

## System Architecture

```mermaid
flowchart TB
    subgraph TV["Android TV Client — io.github.gmepar.curlyplay (59 Kotlin Files, XML Views, API 24–34)"]
        UI["ui/ — 2-Pane Settings Hub, Drawer, EPG Grid, Quick Bar, TouchGestureHelper, Remote Guide, UiSoundEngine"]
        PLAYER["player/ — Media3 ExoPlayer, PlayerConfigHelper, FreezeWatchdog, AutoStallGuard, FailoverManager, AvSync, SubtitleSync"]
        DATA["data/ — PlaylistRepository, EpgManager, SecureCredentialStore (AES-GCM), LogoLoader, UpdateManager (SHA-256), CrashGuard"]
        REMOTE["remote/ — WebRemoteServer (:8787) + MdnsAdvertiser (curlyplay.local)"]

        UI --> PLAYER
        UI --> DATA
        REMOTE --> UI
        REMOTE --> PLAYER
        DATA --> PLAYER
    end

    subgraph PHONE["LAN Phone PWA Remote 4.0 (Zero-Install Standalone Web App)"]
        PWA["http://curlyplay.local:8787 — D-Pad & Touch Trackpad, Live TV Keyboard, Voice Search, 48h EPG, VOD Queue + .srt Upload/Sync, Backup v2"]
    end

    subgraph DEVOPS["Self-Healing GitHub Actions CI/CD & Static Feeds"]
        BUILD["build.yml — JUnit4 Tests + Signed Release APK + SHA-256 update-manifest.json"]
        EPG_JOB["update-epg.yml — Daily Personal XMLTV Builder (epg.xml.gz, 159/195 ch)"]
        HEALTH["health-check.yml — Weekly Stream & Stub-Loop Detector + Auto-Heal + Replacement PRs"]
        CI["ci-validate.yml — Unified Repo Integrity, Secret Scan & JUnit4 Unit Tests"]
        PAGES["GitHub Pages — Live Status Dashboard (docs/index.html)"]

        HEALTH --> PAGES
        EPG_JOB --> PAGES
    end

    PWA <-->|"PIN / Session Token + REST JSON over LAN"| REMOTE
    BUILD -->|"HTTPS + Constant-Time SHA-256"| DATA
    EPG_JOB -->|"HTTPS Streaming GZIP XMLTV"| DATA
    HEALTH -->|"channels.json + health-status.json"| DATA
```

---

## Feature Matrix

| Domain | Capabilities |
| :--- | :--- |
| **Live Playback & Stability** | **195** curated live-verified channels across **12** categories (`channels.json` — Georgian, English & Russian, 100% verified raster logos), 3 RAM-safe buffer profiles, `1.0f` locked live-edge engine, `FailoverManager` multi-source failover, `AutoStallGuard` in-place 720p protection, `FreezeWatchdog` 10 s silent freeze recovery, `NetworkWatchdog` offline/recovery handling, per-channel aspect ratio (`Fit / Fill / Zoom / 16:9`), audio track, volume boost/trim, and `±500 ms` real-time A/V lip-sync. |
| **TV, Mini-Remote & Touch UX** | Full 1–2 click support for minimalist 5-button remotes (`OK` Drawer, `↑` Recent Strip, `↓` Quick Controls Bar, optional `←`/`→` D-Pad zapping, `Escape` alias), in-app Remote Controls Guide with live Color Keys display, clean phone/tablet touchscreen gestures (`TouchGestureHelper` tap/edge-swipe/double-tap-seek/brightness/volume), categorized 2-pane Settings Hub (5 sections + System Health card), 3 live dark Surface Themes + 5 Accent Themes, 350 ms Smart Zapping, 1-button Recall (`0` / `LAST_CHANNEL`), Auto Top 15 `"ხშირად ნანახი"`, Hidden Channels & Categories Manager, configurable Startup Channel, Overscan calibration (`0% / 2% / 4%`), Night Dimmer + Warm Eye-Care filter, Idle Pause Screensaver (`5 / 10 / 15 min`), and universal same-key toggle behavior. |
| **EPG, Catch-Up & VOD** | Personal lightweight XMLTV feed (**159 / 195** channels matched, `442 KB` gzipped), Full EPG Grid, 1-press `→` 48-hour schedule, Program Detail Card, Global Channel + Program Search, `"რა გადის ახლა?"` Discovery Hub, Catch-Up archive playback + progressive `±10s / ±1m / ±5m` Timeshift Seek UI, VOD Continue Watching (auto-resume + restart), Multi-Playlist M3U & Xtream Codes profiles, VOD Queue (up to 20 URLs), and contextual `.srt` subtitle upload + `±0.5 s` live sync offset (`-10s..+10s`). |
| **Phone PWA Remote 4.0** | Installable standalone mobile web app served directly from TV on `:8787` with permanent `http://curlyplay.local:8787` mDNS zero-IP discovery, QR auto-login & 4-digit PIN auth, 4-tab mobile UX (`პულტი / არხები / EPG / მედია`), D-Pad + Touch Swipe Trackpad, Live TV Keyboard typing, browser Voice Search (`ka / ru / en`), full 48h Phone EPG, drag-and-drop channel ordering, VOD Cast + `.srt` sync, and JSON Backup/Restore v2. |
| **Security & DevOps** | Android Keystore `AES/GCM/NoPadding` for Xtream secrets, SHA-256 verified self-updater, XXE-safe EPG streaming, CSP + SSRF + bounded-socket Web Remote, `CrashGuard` log redaction, daily personal EPG workflow, weekly health check with 2-sample static-ad/stub-loop ("заглушка") detection & automated replacement PRs, PR/push CI validator, and live GitHub Pages Status Dashboard. |

---

## Repository Structure

```text
CurlyPlay/
├── app/
│   ├── build.gradle.kts                  # Android TV app config (minSdk 24, targetSdk 34, R8 minify/shrink)
│   ├── proguard-rules.pro                # Keep rules + release android.util.Log.v/d/i stripping
│   └── src/main/
│       ├── AndroidManifest.xml           # Theme.CurlyPlay.Splash, allowBackup=false, FileProvider, BootReceiver
│       ├── java/io/github/gmepar/curlyplay/
│       │   ├── MainActivity.kt           # 3-stage async lifecycle & TV playback coordinator
│       │   ├── BootReceiver.kt           # Opt-in auto-start on TV boot
│       │   ├── data/                     # DeviceProfile, PlaylistRepository, EpgManager, SecureCredentialStore,
│       │   │                             # UpdateManager, PreferencesManager, PlaylistProfileManager, XtreamClient,
│       │   │                             # LogoLoader, HealthStatusManager, MemoryHygieneManager, CrashGuard, Stats
│       │   ├── model/                    # Channel, ChannelNumbering, CategoryItem, EpgProgram, AppUpdateInfo, VodProgressItem
│       │   ├── player/                   # PlayerConfigHelper, AvSyncAudioProcessor, NightAudioController,
│       │   │                             # FailoverManager, AutoStallGuard, FreezeWatchdog, NetworkWatchdog,
│       │   │                             # CatchUpHelper, RecallManager, VodResumeManager, VodQueueManager, SubtitleSyncHelper
│       │   ├── remote/                   # WebRemoteServer (:8787 PWA 4.0), MdnsAdvertiser, QrCodeGenerator
│       │   └── ui/                       # SettingsHubController, DrawerController, KeyInputHandler, TouchGestureHelper,
│       │                                 # MenuDialogs, UiSoundEngine, MonogramDrawable, TvFocusAnimator, SurfaceTheme,
│       │                                 # AccentTheme, SafeLinearLayoutManager, TopSlimLoaderView & adapters
│       └── res/                          # XML Views, splash launch theme, monochrome vectors & Georgian strings
│   └── src/test/java/io/github/gmepar/curlyplay/
│                                         # M3uParserTest, ChannelNumberingTest, SubtitleSyncHelperTest, SecurityValidationTest
├── scripts/
│   ├── validate_project.py               # Unified CI validator (channels, version, EPG XML, Android XML, Python, secrets)
│   ├── health_check.py                   # Weekly stream health checker + 2-sample stub/promo-loop detector + PR proposer
│   ├── build_personal_epg.py             # Lightweight personal XMLTV EPG aggregator (epg.xml.gz)
│   └── generate_status_page.py           # Static GitHub Pages status dashboard generator (docs/index.html)
├── docs/
│   ├── index.html                        # Live GitHub Pages Status & Download Dashboard
│   ├── assets/logo.png                   # Brand logo asset for README & GitHub Pages
│   └── screenshots/                      # TV & Phone Remote screenshot gallery
├── .github/
│   ├── workflows/                        # build.yml, ci-validate.yml, health-check.yml, update-epg.yml
│   ├── ISSUE_TEMPLATE/                   # Structured bug report & feature request forms
│   └── pull_request_template.md          # Standardized PR checklist
├── channels.json                         # Curated live channel catalog (195 channels, 12 categories)
├── epg.xml.gz                            # Personal lightweight gzipped XMLTV schedule
├── version.json                          # Release metadata synced with app/build.gradle.kts
├── CHANGELOG.md                          # Version history (Keep a Changelog)
├── CONTRIBUTING.md                       # Local dev, validation & PR guidelines
├── SECURITY.md                           # Security architecture & vulnerability disclosure policy
└── LICENSE                               # MIT License
```

---

## Local Build & Release Signing

### Prerequisites
- **JDK 17** (Temurin / OpenJDK 17)
- **Gradle 8.7+** and **Android SDK Platform 34**
- **Python 3.10+** (standard library only — used for repository validation and automation scripts)

### Build & Validate Locally
```bash
# 1. Run unified repository integrity, XML, EPG, and secret checks
python3 scripts/validate_project.py

# 2. Build a debug APK
gradle assembleDebug

# 3. Build a minified, signed release APK (using environment variables — never commit keystores)
export KEYSTORE_FILE="/path/to/curlyplay-release.p12"
export KEYSTORE_PASSWORD="<your-store-password>"
export KEY_ALIAS="<your-key-alias>"
export KEY_PASSWORD="<your-key-password>"
gradle assembleRelease
```

### GitHub Actions Automated Release Secrets
Pushes to `main` automatically run `.github/workflows/build.yml` to build, sign, hash (SHA-256), and publish `CurlyPlay-release.apk` + `update-manifest.json` under the `latest` release tag. Configure these 4 secrets in **Repository Settings → Secrets and variables → Actions**:

| Secret Name | Purpose |
| :--- | :--- |
| `KEYSTORE_BASE64` | Base64-encoded PKCS#12 (`.p12`) release signing keystore |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Signing key alias inside the keystore |
| `KEY_PASSWORD` | Private key password |

---

## Screenshots

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/tv-live-drawer.png" alt="CurlyPlay TV Live Drawer & EPG Preview" width="100%" /><br />
      <sub><b>Main TV Drawer &amp; Live EPG Preview</b> — Bounded focus borders, 10-channel page jump &amp; monogram fallbacks</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/tv-epg-grid.png" alt="CurlyPlay Full EPG Grid & 48h Schedule" width="100%" /><br />
      <sub><b>Full EPG Grid &amp; 1-Press 48-Hour Schedule</b> — Press <code>→</code> on any channel for full 48h listings &amp; Catch-Up</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/tv-settings-hub.png" alt="CurlyPlay 2-Pane Settings Hub & System Health" width="100%" /><br />
      <sub><b>Categorized 2-Pane Settings Hub</b> — Surface/Accent Themes, Buffer Profiles, Sounds &amp; System Health card</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/phone-pwa-remote.png" alt="CurlyPlay Phone PWA Remote 4.0" width="100%" /><br />
      <sub><b>Phone PWA Remote 4.0 (<code>curlyplay.local:8787</code>)</b> — Trackpad, Voice, Live Keyboard, 48h EPG &amp; VOD/SRT Cast</sub>
    </td>
  </tr>
</table>

> *Tip: Capture and drop updated TV/phone screenshots into [`docs/screenshots/`](docs/screenshots/README.md) using the filenames above to populate the gallery automatically.*

---

## License & Credits

Licensed under the [MIT License](LICENSE).  
**CurlyPlay** is engineered and maintained by **Giorgi Meparishvili** (`gmepar`).
