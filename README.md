# CurlyPlay (`com.mytv.hyundai`) — v2.4.0

Lightweight, secure, minimalist Android TV IPTV & Radio player built strictly in Kotlin + XML Views and tuned for low-RAM (1–1.5 GB) 4K TVs such as the **Hyundai 50HY8800SMUHD** running AOSP Android 9.0.

## Signed Release APK & Verified In-App Updates

Every push to `main` builds a minified, privately signed Release APK (`gradle assembleRelease`) via GitHub Actions and atomically publishes both the APK and its SHA-256 verified update manifest:

- **Direct Signed Release APK:** `https://github.com/gmepar/CurlyPlay/releases/download/latest/CurlyPlay-release.apk`
- **SHA-256 Update Manifest:** `https://github.com/gmepar/CurlyPlay/releases/download/latest/update-manifest.json`

### Required GitHub Actions Secrets
Configure these 4 secrets in **Repository Settings → Secrets and variables → Actions** (never commit keystores to Git):
- `KEYSTORE_BASE64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

## Highlights in v2.4.0
- **Cinema-Grade Minimalist Floating UI & 60fps Hardware Animations**:
  - Translucent obsidian surfaces (`#EB111115`, `#E018181E`, `#CC202028`), subtle `#22FFFFFF` hairline borders, crisp `#FFFFFF` focus rings, soft gradient video scrims, and generous `20dp` / `14dp` / `999dp` radii.
  - Reusable `TvFocusAnimator` (`ViewPropertyAnimator` only — zero layout thrashing) for 120ms focus micro-scaling (`1.035f`), 220ms/180ms drawer slide-in/out, 220ms/280ms floating info pill glide, and 170ms dialog open fade+scale.
  - Redesigned floating 2-pane drawer with top quick section (`ძებნა`, `ფავორიტები`, `ბოლოს ნანახი`, `ყველა`), category channel count pills, pinned bottom `განახლება`/`პარამეტრები`, spacious `64dp` channel rows with EPG progress bars, and an animated 3-bar white `EqualizerIndicatorView` on the playing channel.
- **One-Click Quick Controls Bar & Modern Pill-Toggle Dialogs**:
  - Unified floating bottom Quick Controls + Timeshift/DVR bar (`MENU` / `INFO` / media keys / long-press shortcut) with instant 1-click chips for Aspect Ratio, Quality, Per-Channel Volume Boost, Night Dimmer, Audio-Only Ambient Mode, Audio/Subtitles, and Phone Wi-Fi Remote QR.
  - Unified `20dp` dark dialogs with custom minimalist pill ON/OFF toggle indicators and persisted living-room `"ტექსტის ზომა"` (`სტანდარტული` / `დიდი`) scaling.
- **Ergonomic Speed & Comfort**:
  - **450ms Instant Zapping Debounce**: rapid `CH+`/`CH-` or `DPAD_UP`/`DOWN` immediately updates the floating OSD while debouncing ExoPlayer loads to prevent low-RAM decoder thrashing.
  - **Per-Channel Audio Boost & Trim Memory**: remembers per-channel `LoudnessEnhancer` boost (`0 / +3 / +6 / +9 dB`) and `player.volume` trim (`70% / 85% / 100%`) keyed by channel URL.
  - **Phone Wi-Fi Web Remote 2.0**: refreshed obsidian rounded glass mobile web UI with bottom navigation (`პულტი`, `არხები`, `Cast / დამატება`) and instant **Cast URL** (`POST /api/cast`) with full token/PIN auth and SSRF validation.
- **All v2.3.0 Hardening, Anti-Freeze Engine, Motion Intro & 155 Live Channels Intact**:
  - Private Release signing, SHA-256 verified updates, HTTPS `network_security_config.xml`, RAM-capped `DefaultLoadControl` + stall watchdog + network recovery, 60fps `CurlyPlayIntroView` + synthesized intro sound, raster PNG launcher icons/banner, Credits dialog (`აპლიკაცია შექმნილია გიგი მეფარიშვილის მიერ`), and all 155 live-verified channels in `channels.json` untouched.
