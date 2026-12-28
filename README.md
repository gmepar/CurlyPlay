<div align="center">

<img src="app/src/main/res/drawable-xhdpi/tv_banner.png" alt="CurlyPlay Android TV Banner" width="320" />

# CurlyPlay

**Open-source, 60fps native Android TV IPTV & Media Hub engineered to fly on 1GB RAM hardware, paired with an install-free PWA phone remote and automated CI/CD.**

[![Latest Release](https://img.shields.io/badge/release-v1.7.1-111827?style=for-the-badge&logo=github)](https://github.com/gmepar/CurlyPlay/releases/latest)
[![MIT License](https://img.shields.io/badge/license-MIT-64748b?style=for-the-badge)](LICENSE)
[![Signed APK Build](https://img.shields.io/github/actions/workflow/status/gmepar/CurlyPlay/build.yml?branch=main&style=for-the-badge&label=build%20%26%20tests&logo=githubactions)](https://github.com/gmepar/CurlyPlay/actions/workflows/build.yml)
[![CI Validator](https://img.shields.io/github/actions/workflow/status/gmepar/CurlyPlay/ci-validate.yml?branch=main&style=for-the-badge&label=ci%20validate&logo=githubactions)](https://github.com/gmepar/CurlyPlay/actions/workflows/ci-validate.yml)

[![Android API 24–34](https://img.shields.io/badge/Android%20TV-API%2024%E2%80%9334-3ddc84?style=flat-square&logo=android&logoColor=white)](#30-second-installation)
[![Kotlin + XML Views](https://img.shields.io/badge/Kotlin-XML%20Views-7f52ff?style=flat-square&logo=kotlin&logoColor=white)](#architecture--build-from-source)
[![Media3 ExoPlayer](https://img.shields.io/badge/Media3-1.4.1-2563eb?style=flat-square)](#core-highlights)
[![Live Channel Hub](https://img.shields.io/badge/Live%20Channel%20Hub-gmepar.github.io%2FCurlyPlay-10b981?style=flat-square&logo=githubpages)](https://gmepar.github.io/CurlyPlay/)

[**Download APK**](https://gmepar.github.io/CurlyPlay/dl.html) · [**Live Install & Status Hub**](https://gmepar.github.io/CurlyPlay/) · [**Report Bug / Feature**](https://github.com/gmepar/CurlyPlay/issues)

</div>

---

## Why CurlyPlay?

Most Android TV IPTV apps either hide basic controls behind paywalls, flood low-end TVs with ads and tracking SDKs, or stutter heavily on 1GB RAM hardware because they ship bloated cross-platform UI stacks. CurlyPlay is built from scratch in native Kotlin + XML Views to run smoothly on real budget TVs and flagship boxes alike.

| Capability | CurlyPlay | Typical TV IPTV Apps |
| :--- | :---: | :---: |
| **100% Free & Open-Source (MIT)** | Yes | Closed-source / freemium |
| **Zero Ads, Trackers, or Paywalls** | Yes | Ads or paid Pro unlock |
| **Smooth 60fps on 1GB RAM AOSP TVs** | Yes (`DeviceProfile` RAM scaling) | Heavy memory overhead / frame drops |
| **Install-Free Phone PWA Remote (`curlyplay.local` mDNS)** | Yes (built-in `:8787` web app) | None or separate paid companion app |
| **1-Click Self-Updater with SHA-256 + Cert Check** | Yes (GitHub Releases verified) | Manual sideloading / Play Store only |
| **Works with 5-Button Mini Remotes + Touchscreens** | Yes (Mi Box, Google TV, Fire TV, phones) | Often requires full numpad remote |
| **Automated EPG & Stream Health Pipeline** | Yes (GitHub Actions CI/CD) | Manual playlist/EPG maintenance |

<p align="center"><img src="docs/architecture.svg" alt="Architecture" width="800" /></p>

---

## Core Highlights

### Zero-Bloat Native Performance
- **Pure Kotlin + XML Views + Media3 ExoPlayer `1.4.1`**: Entire client in **68 modular Kotlin files** with only **7 runtime dependencies** — zero Jetpack Compose, Glide, Coil, Retrofit, or Lottie, plus R8 minification & resource shrinking in Release builds.
- **Dynamic Hardware Scaling (`DeviceProfile`)**: Automatically tunes `LogoLoader` bitmap cache (`3 MB → 12 MB`), `RecyclerView` view-cache pools (`8 → 14`), and stream ABR headroom (`1280×720 / 30 fps / 3.8 Mbps` soft Low-RAM Auto cap with fallback) from 1GB RAM AOSP 9 TVs up to 4K boxes.
- **Zero-Stutter & Self-Healing IPTV Playback (`player/`)**: `SurfaceView` video pipeline, `setAllowChunklessPreparation(false)` for regional IPTV codec compatibility, gentle `MediaItem.LiveConfiguration` (`6 s` cushion inside 20 s Flussonic windows), anti-jitter `DefaultLoadControl` (`15 s` min / `22–30 s` max / `2.5 s` start / `5 s` rebuffer / `0 s` back-buffer), **100% automatic bandwidth & rebuffer ABR adaptation (`AutoQualityController`: `720p → 540p → 480p` + auto-recovery)**, **silent mid-stream self-healing reconnect** (`BehindLiveWindow`, IO drops, unexpected live `STATE_ENDED`, `>= 6 s` stalls), explicit MPEG-TS MIME & non-IDR keyframe handling, **7.5 s tune watchdog**, zero-copy `AvSyncAudioProcessor` bypass at `0 ms`, and 100% invisible Zero-Touch source failover (`FailoverManager` + `FreezeWatchdog`).

### TV-First Ergonomics & Cinema Polish
- **Instant Branded Launch & TV-Verified Audio**: Pixel-matched `#07090E` obsidian launch splash handing off to a hardware-accelerated gliding light beam held until `onRenderedFirstFrame()`, paired with native **48 kHz stereo PCM WAV** synthesized startup & navigation audio cues (`UiSoundEngine`) routed via `USAGE_MEDIA` + `CONTENT_TYPE_MUSIC`.
- **Crisp, Bounded 60fps UI**: Pure-Canvas `SmoothToggleSwitch` (`220 ms` sliding toggles with zero neighbor flicker via `RecyclerView` partial payloads), animated glass offline/reconnect overlay (`SignalPulseView`), bounded `1.0f` inset focus frames, continuous non-looping `VerticalFocusStepper` scrolling, and universal same-key toggle behavior across every dialog and overlay.
- **Channel & Schedule Mastery**: Permanent unique global channel numbers (`#1..#16` Georgian TV + Setanta first, `#17..#173` foreign TV, `#174..#182` radio) across all categories/search/EPG/keypad entry, streamlined 3-utility Channel Drawer & 5-control Quick Bar, organized 4-tab Settings Hub with prominent 1-click update status, 1-press `→` 48-hour schedule with Catch-Up & `±10s / ±1m / ±5m` Timeshift seek, Global Channel + Program Search, 3 dark Surface Themes + 5 Accent Themes, Night Dimmer + Warm Eye-Care filter, and Overscan calibration (`0% / 2% / 4%`).

### Install-Free Phone PWA Remote (`:8787`)
- Hosted directly on your TV over LAN — open **`http://curlyplay.local:8787`** (via mDNS) or scan the TV's QR code in any mobile browser (installable as a standalone PWA, zero Play Store app required).
- **4-Tab Mobile App**: D-Pad + Touch Swipe Trackpad + Live TV Keyboard + Voice Search, drag-and-drop Channel Manager, full 48-hour Phone EPG browser (browse schedules without interrupting TV playback), VOD Cast + `.srt` subtitle upload/live `±0.5 s` sync, Multi-Playlist (M3U & Xtream Codes) management, JSON Backup/Restore v2, and remote **1-click TV update trigger**.

### Self-Healing Automation & Security
- **Always-On Auto-Updating EPG & 6-Hourly 24/7 Health Monitoring**: Twice-daily GitHub Actions XMLTV pipeline (`15 2,14 * * *` UTC, 60-hour window, 26 feeds, resilient cache merge) AND **every-6-hour** live stream, stub-loop & `ffmpeg` SMPTE color-bar verifier (`20 */6 * * *` UTC, auto-promoting live backups, syncing `docs/channels.json`, `docs/health-status.json`, and `docs/epg.xml.gz`) paired with 3-mirror HTTPS failover + silent 3-hour playlist/health refresh and automatic offline-channel hiding in-app.
- **Defense-in-Depth Security & 8 GB Storage Hygiene**: Strict HTTPS enforcement in `network_security_config.xml`, shared per-hop SSRF validator (`UrlSecurityValidator`), Android Keystore `AES/GCM/NoPadding` for Xtream passwords, Android 12–14 `data_extraction_rules.xml`, LAN-only peer checks + DNS Rebinding/CSRF `Host`/`Origin` guards (`403`) + 256-bit `24 h` sessions + mutation rate limiting & `60 s` PIN lockout (`429`) + zero `innerHTML` on `:8787`, XXE-safe XMLTV parsing, mandatory HTTPS + constant-time SHA-256 + cross-API signing certificate verification on self-updates, automatic stale APK cleanup + `<= 25 MB` LRU logo disk cache cap + EPG memory pruning, and privacy-first `<= 32 KB` local sanitized crash logs (`GET /api/crash-log`). See [`SECURITY.md`](SECURITY.md).

---

## 30-Second Installation

Works on **Android TV, Google TV, Fire TV, Nvidia Shield, Xiaomi Mi Box, and AOSP TVs/phones** (`Android 7.0–14 / API 24–34`, package `io.github.gmepar.curlyplay`).

1. **Direct Link or QR Code (Easiest):**
   - Open **[https://gmepar.github.io/CurlyPlay/dl.html](https://gmepar.github.io/CurlyPlay/dl.html)** on your TV/phone browser to download the signed `CurlyPlay-release.apk` immediately, or scan the QR code on the **[Live Install & Status Hub](https://gmepar.github.io/CurlyPlay/)**.
2. **Using the Downloader App (Android TV / Google TV / Fire TV):**
   - Open **Downloader** on your TV, enter **`gmepar.github.io/CurlyPlay/dl.html`**, and click **Install**.
3. **Via ADB (1-Liner):**
   ```bash
   curl -L -o CurlyPlay-release.apk https://github.com/gmepar/CurlyPlay/releases/download/latest/CurlyPlay-release.apk
   adb install -r CurlyPlay-release.apk
   ```
4. **Bring Your Own Playlist (M3U / Xtream Codes):**
   - Open the Phone PWA Remote (**Settings → Remote → QR** or `http://curlyplay.local:8787`) and paste any M3U URL or Xtream Codes server/credentials from your phone — no tedious TV-remote typing required.

---

## Controls Reference

| Action | Standard TV Remote | 5-Button Mini Remote (Mi Box / Google TV / Fire Stick) | Phone / Tablet Touch |
| :--- | :--- | :--- | :--- |
| **Channel / Category Drawer** | `OK` / `Enter` | `OK` / `Select` | Swipe from left edge or tap `მენიუ` |
| **Channel Up / Channel Down** | `↑` / `↓` or `CH+` / `CH-` | `↑` / `↓` (Up / Down) | Swipe / tap channel list |
| **Volume Up / Volume Down** | `→` / `←` or `VOL+` / `VOL-` | `→` / `←` (Right / Left on live TV) | Vertical swipe on right half |
| **Quick Controls Bar** | Long-press `OK` (500 ms) or `MENU` | Long-press `OK` (500 ms) or `MENU` | Single tap on video |
| **48-Hour Channel Schedule** | `→` on any channel in Drawer or EPG Grid (`←` returns) | `→` on any channel (`←` returns) | Tap channel schedule / EPG tab |
| **Channel Context Menu** | Long-press `OK` on channel row | Long-press `OK` on channel row | Long-press channel row |
| **Direct Number / Recall** | `1–999` global channel #, `0` / `LAST` recall | Quick Bar → Recall | Phone PWA Remote keypad |
| **Close Active Overlay** | `Back` / `Exit` or press same shortcut key again | `Back` or press same shortcut key again | Tap outside dialog / scrim |
| **VOD / Catch-Up Seek & Adjust** | `←` / `→` (`±10s / ±1m / ±5m`) | `←` / `→` progressive seek | Double-tap left/right (`±10s`); vertical swipe left (brightness) / right (volume) |

---

## Architecture & Build From Source

```text
CurlyPlay/
├── app/
│   ├── build.gradle.kts                  # Android TV app (API 24–34, Media3 1.4.1, R8 minify/shrink)
│   └── src/
│       ├── main/java/io/github/gmepar/curlyplay/
│       │   ├── AppConfig.kt              # Centralized BuildConfig version & HTTP User-Agent constants
│       │   ├── MainActivity.kt           # 3-stage async startup & live playback coordinator
│       │   ├── data/                     # EpgManager, PlaylistRepository, UpdateManager, LogoLoader,
│       │   │                             # DeviceProfile, SecureCredentialStore, UrlSecurityValidator,
│       │   │                             # XtreamClient, CrashLogManager, CrashGuard, MemoryHygieneManager
│       │   ├── model/                    # Channel, ChannelNumbering, EpgProgram, AppUpdateInfo
│       │   ├── player/                   # PlaybackController, PlayerConfigHelper, FailoverManager,
│       │   │                             # AutoQualityController, AutoStallGuard, FreezeWatchdog,
│       │   │                             # NetworkWatchdog, AvSync, NightAudio, SubtitleSync
│       │   ├── remote/                   # WebRemoteServer (:8787 PWA), MdnsAdvertiser, QrCodeGenerator
│       │   └── ui/                       # OverlayCoordinator, UpdateFlowController, SettingsHubController,
│       │                                 # SmoothToggleSwitch, DrawerController, KeyInputHandler,
│       │                                 # TouchGestureHelper, UiSoundEngine, SignalPulseView
│       └── test/java/io/github/gmepar/curlyplay/
│                                         # 5 JUnit4 suites: M3uParser, ChannelNumbering, SubtitleSync,
│                                         # SecurityValidation, EpgParser
├── scripts/                              # Python 3 stdlib CI tools: validate_project.py, build_personal_epg.py,
│                                         # health_check.py, generate_status_page.py
├── docs/                                 # GitHub Pages Install & Live Status Hub (index.html, dl.html, epg.xml.gz)
└── .github/workflows/                    # build.yml, ci-validate.yml, update-epg.yml, health-check.yml
```

### Build Locally (JDK 17 + Gradle 8.7 + Android SDK 34)

```bash
# 1. Clone & run repository integrity checks (Python 3.10+ stdlib only)
git clone https://github.com/gmepar/CurlyPlay.git
cd CurlyPlay
python3 scripts/validate_project.py

# 2. Run all 5 Kotlin JUnit4 unit test suites
gradle testDebugUnitTest          # or ./gradlew testDebugUnitTest after `gradle wrapper`

# 3. Build a debug APK
gradle assembleDebug

# 4. Build a minified, signed release APK (optional — set your own keystore env vars)
export KEYSTORE_FILE="/path/to/release.p12"
export KEYSTORE_PASSWORD="<store-password>"
export KEY_ALIAS="<key-alias>"
export KEY_PASSWORD="<key-password>"
gradle assembleRelease            # or ./gradlew assembleRelease
```

---

## Roadmap

- [ ] **Full English Localization (`values/` + `values-ka/`)** with instant in-app language switch
- [ ] **First-Run Onboarding Flow** (quick language, playlist source, and remote-type setup)
- [ ] **Dedicated VOD & Movie Poster Grid** for Xtream VOD and custom M3U movie libraries
- [ ] **Simple / Family Mode** (streamlined large-print channel grid for non-technical TV viewers)
- [ ] **F-Droid / IzzyOnDroid Distribution** for reproducible open-source Android TV installs

---

## Contributing & Community

Contributions, bug reports, and device compatibility reports are welcome! Read [`CONTRIBUTING.md`](CONTRIBUTING.md) for the low-RAM coding guardrails and PR checklist, [`SECURITY.md`](SECURITY.md) for our threat model and responsible disclosure process, and [`CHANGELOG.md`](CHANGELOG.md) for the full release history.

## Disclaimer

CurlyPlay is an open-source IPTV and media player application. It does not host, sell, or provide paid television subscriptions or copyrighted media streams. Users can load any legal M3U playlist or Xtream Codes portal they own; the bundled demo catalog in `channels.json` points exclusively to publicly accessible free-to-air broadcasts and open FAST streams.

## License & Author

Released under the **[MIT License](LICENSE)** — Copyright © 2026 **Gigi Meparishvili** ([@gmepar](https://github.com/gmepar)).

If CurlyPlay made an old 1GB RAM TV feel snappy again — or helped your own Android TV project — consider giving the repository a **Star**, opening an issue with your TV model, or submitting a pull request!
