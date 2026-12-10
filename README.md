<div align="center">

<img src="docs/assets/logo.png" alt="CurlyPlay Logo" width="96" height="96" />

# CurlyPlay

**A 60fps native Android TV IPTV & Media Hub engineered for 1 GB RAM AOSP hardware, paired with an installable PWA Phone Remote (mDNS) and self-healing GitHub CI/CD pipeline.**

[![Latest Release](https://img.shields.io/badge/release-v4.2.0-111827?style=for-the-badge&logo=github)](https://github.com/gmepar/CurlyPlay/releases/latest)
[![Release APK Build](https://img.shields.io/github/actions/workflow/status/gmepar/CurlyPlay/build.yml?branch=main&style=for-the-badge&label=signed%20apk&logo=githubactions)](https://github.com/gmepar/CurlyPlay/actions/workflows/build.yml)
[![CI Validator](https://img.shields.io/github/actions/workflow/status/gmepar/CurlyPlay/ci-validate.yml?branch=main&style=for-the-badge&label=ci%20validate&logo=githubactions)](https://github.com/gmepar/CurlyPlay/actions/workflows/ci-validate.yml)
[![Live Status Dashboard](https://img.shields.io/badge/status_dashboard-live-10b981?style=for-the-badge&logo=githubpages)](https://gmepar.github.io/CurlyPlay/)

[![Kotlin + XML Views](https://img.shields.io/badge/Kotlin-XML%20Views-7f52ff?style=flat-square&logo=kotlin&logoColor=white)](#engineering-highlights--1-gb-ram-architecture)
[![Android API 24-34](https://img.shields.io/badge/Android%20TV-API%2024%E2%80%9334-3ddc84?style=flat-square&logo=android&logoColor=white)](#local-build--release-signing)
[![Media3 ExoPlayer](https://img.shields.io/badge/Media3-1.4.1-2563eb?style=flat-square)](#system-architecture)
[![MIT License](https://img.shields.io/badge/License-MIT-64748b?style=flat-square)](LICENSE)

[**Download Signed APK (v4.2.0)**](https://gmepar.github.io/CurlyPlay/dl.html) · [**Quick TV Install & Status Dashboard**](https://gmepar.github.io/CurlyPlay/) · [**Security Model**](SECURITY.md) · [**Changelog**](CHANGELOG.md)

</div>

---

## Engineering Highlights & 1 GB RAM Architecture

CurlyPlay (`io.github.gmepar.curlyplay`) is a universal Android TV, Google TV, Fire TV, and AOSP IPTV & media hub (`API 24–34`), dynamically scaling from resource-constrained **1 GB RAM AOSP Android 9 TVs** up to 4K flagship boxes and touch Android phones/tablets via `DeviceProfile`. Rather than shipping heavy cross-platform or UI frameworks, the entire application is written in **61 modular Kotlin files + native XML Views** (backed by **5 automated JUnit4 unit test suites** in CI) with only **7 runtime dependencies** (no Jetpack Compose, Glide, Coil, Retrofit, or Lottie) and R8 resource shrinking enabled in Release builds.

- **Zero-Stutter IPTV Playback Engine (`player/`)**: Locks HLS `MediaItem.LiveConfiguration` playback speed at `1.0f` (`6s–8s` target offset) and disables HDMI refresh-rate flicker (`C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF`); uses 3 time-prioritized `DefaultLoadControl` profiles backed by a shared `DefaultAllocator`, smooth mixed-MIME/non-seamless ABR (with a `6.5 Mbps` Low-RAM Auto cap), exponential transient retry backoff (`800ms → 1600ms → 2800ms`, failing fast on permanent 4xx), `HlsMediaSource` (`allowChunklessPreparation = false`), resilient HTTP timeouts (`10s` connect / `15s` read), and automatic `LogoLoader` remote-fetch deferral while `STATE_BUFFERING`.
- **Zero-Overhead Audio Bypass & Hardware-Safe DSP (`AvSyncAudioProcessor`, `NightAudioController`)**: At default `0 ms` A/V sync offset, `AvSyncAudioProcessor.onConfigure()` returns `AudioFormat.NOT_SET` for pure passthrough with zero per-frame PCM copying; `NightAudioController` (`DynamicsProcessing` on API 28+ with `LoudnessEnhancer` fallback) is never instantiated when OFF.
- **Anti-Reload, Zero-Touch Failover & Animated Offline Recovery (`FreezeWatchdog`, `AutoStallGuard`, `FailoverManager`, `NetworkWatchdog`, `SignalPulseView`)**: Replaces aggressive black-screen reloads with calm recovery — `TopSlimLoaderView` is debounced by `750 ms` during active playback, `AutoStallGuard` ignores micro-blips (`< 2s`) and applies a session-only 720p cap in-place after 3 sustained stalls within 120 s, `FailoverManager` performs 100% automatic Zero-Touch source failover with a Session Working-URL Cache, `NetworkWatchdog` debounces transient drops (`1.2 s`) into an animated glass offline overlay (`SignalPulseView`) with 1-click retry and automatic stream resume, and `FreezeWatchdog` recovers frozen decoders after `10 s`.
- **Cinema-Grade Minimalist Cold Start & TV-Verified UI Audio (`Theme.CurlyPlay.Splash`, `UiSoundEngine`)**: Cold launches render a pixel-locked `#07090E` + unobstructed `104 dp` vector icon handing off seamlessly to a radial obsidian splash with spaced typography and a `136 dp` gliding light beam held until `onRenderedFirstFrame()` (`4.5 s` ceiling). Native 48 kHz stereo 16-bit PCM WAV cues cached on disk route strictly via `USAGE_MEDIA` + `CONTENT_TYPE_MUSIC` (`MediaPlayer` for the 900 ms HDMI-wake startup chime and `SoundPool` for tactile focus/select/back clicks, both with `AudioTrack.MODE_STREAM` fallback).
- **60fps Zero-Flicker RecyclerView, Animated Switches & Bounded Overlays (`SettingsHubController`, `SmoothToggleSwitch`, `SafeLinearLayoutManager`, `LogoLoader`, `MemoryHygieneManager`)**: Every `RecyclerView` enforces `SafeLinearLayoutManager`, `itemAnimator = null`, `setHasFixedSize(true)`, stable IDs + partial payload updates (driving pure-Canvas `SmoothToggleSwitch` `220 ms` sliding toggles with zero neighboring-row flicker), and strict `clipToOutline = true` bounded cards across 720p/1080p/4K and overscan modes. `LogoLoader` serves memory, bundled Georgian PNG assets, and disk caches at 0 ms while deferring remote HTTP fetches during video buffering.
- **Enterprise Defense-in-Depth Security & 1-Click Updates (`SecureCredentialStore`, `UpdateManager`, `WebRemoteServer`, `PreferencesManager`)**: Xtream passwords are encrypted at rest with Android Keystore `AES/GCM/NoPadding`; 1-click in-app updates enforce trusted GitHub HTTPS hosts on every redirect hop, ZIP `PK` magic, constant-time SHA-256, and **APK signing certificate SHA-256 fingerprint match** (with automatic `onResume()` installer continuation after Unknown Sources permission); `network_security_config.xml` locks all GitHub endpoints to HTTPS; `WebRemoteServer` enforces LAN-only peer checks, DNS Rebinding & CSRF `Host`/`Origin` guards (`403`), 256-bit `24 h` sessions (max `10`, instant revoke/PIN rotate), `60 s` PIN lockout (`429`), strict CSP/SSRF guards, and zero `innerHTML`; and Backup/Restore enforces a `256 KB` cap with allow-listed keys.

---

## System Architecture

```mermaid
flowchart TB
    subgraph TV["Android TV Client — io.github.gmepar.curlyplay (61 Kotlin Files, XML Views, API 24–34)"]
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
        EPG_JOB["update-epg.yml — Twice-Daily Personal XMLTV Builder (epg.xml.gz + Pages Mirror, 158/196 ch)"]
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
| **Live Playback & Stability** | **196** curated live-verified channels across **12** categories (`channels.json` — Georgian including Silk Universal, English & Russian, 100% verified raster logos), 3 RAM-safe buffer profiles, `1.0f` locked live-edge engine, `FailoverManager` multi-source failover, `AutoStallGuard` in-place 720p protection, `FreezeWatchdog` 10 s silent freeze recovery, `NetworkWatchdog` offline/recovery handling, per-channel aspect ratio (`Fit / Fill / Zoom / 16:9`), audio track, volume boost/trim, and `±500 ms` real-time A/V lip-sync. |
| **TV, Mini-Remote & Touch UX** | Full 1–2 click support for minimalist 5-button remotes (`OK` Drawer, `↑` Recent Strip, `↓` Quick Controls Bar, optional `←`/`→` D-Pad zapping, `Escape` alias), in-app Remote Controls Guide with live Color Keys display, clean phone/tablet touchscreen gestures (`TouchGestureHelper` tap/edge-swipe/double-tap-seek/brightness/volume), categorized 2-pane Settings Hub (5 sections + System Health card), 3 live dark Surface Themes + 5 Accent Themes, 350 ms Smart Zapping, 1-button Recall (`0` / `LAST_CHANNEL`), Auto Top 15 `"ხშირად ნანახი"`, Hidden Channels & Categories Manager, configurable Startup Channel, Overscan calibration (`0% / 2% / 4%`), Night Dimmer + Warm Eye-Care filter, Idle Pause Screensaver (`5 / 10 / 15 min`), and universal same-key toggle behavior. |
| **EPG, Catch-Up & VOD** | Always-on auto-updating personal XMLTV feed (**158 / 196** channels matched, `628 KB` gzipped, 60 h window, 3-mirror HTTPS failover, local `epg_cache.xml.gz`, `20s→60s→3m` retry backoff & `6 h` auto-refresh), Full EPG Grid, 1-press `→` 48-hour schedule, Program Detail Card, Global Channel + Program Search, `"რა გადის ახლა?"` Discovery Hub, Catch-Up archive playback + progressive `±10s / ±1m / ±5m` Timeshift Seek UI, VOD Continue Watching (auto-resume + restart), Multi-Playlist M3U & Xtream Codes profiles, VOD Queue (up to 20 URLs), and contextual `.srt` subtitle upload + `±0.5 s` live sync offset (`-10s..+10s`). |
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
│       │   └── ui/                       # SettingsHubController, SmoothToggleSwitch, DrawerController, KeyInputHandler,
│       │                                 # TouchGestureHelper, MenuDialogs, UiSoundEngine, MonogramDrawable, TvFocusAnimator,
│       │                                 # SurfaceTheme, AccentTheme, SafeLinearLayoutManager, TopSlimLoaderView & adapters
│       └── res/                          # XML Views, splash launch theme, monochrome vectors & Georgian strings
│   └── src/test/java/io/github/gmepar/curlyplay/
│                                         # M3uParserTest, ChannelNumberingTest, SubtitleSyncHelperTest, SecurityValidationTest, EpgParserTest
├── scripts/
│   ├── validate_project.py               # Unified CI validator (channels, version, EPG XML, Android XML, Python, secrets)
│   ├── health_check.py                   # Weekly stream health checker + 2-sample stub/promo-loop detector + PR proposer
│   ├── build_personal_epg.py             # Lightweight personal XMLTV EPG aggregator (epg.xml.gz)
│   └── generate_status_page.py           # Static GitHub Pages status dashboard generator (docs/index.html)
├── docs/
│   ├── index.html                        # Quick TV Install Hub (QR + 3 methods) & Live Status Dashboard
│   ├── dl.html                           # Zero-click direct APK download redirector
│   ├── assets/logo.png                   # Brand logo asset for README & GitHub Pages
│   └── screenshots/                      # TV & Phone Remote screenshot gallery
├── .github/
│   ├── workflows/                        # build.yml, ci-validate.yml, health-check.yml, update-epg.yml
│   ├── ISSUE_TEMPLATE/                   # Structured bug report & feature request forms
│   └── pull_request_template.md          # Standardized PR checklist
├── channels.json                         # Curated live channel catalog (196 channels, 12 categories)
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
**CurlyPlay** is engineered and maintained by **Gigi Meparishvili** (`gmepar`).
