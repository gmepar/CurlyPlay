# CurlyPlay (`com.mytv.hyundai`) — v2.3.0

Lightweight, secure, minimalist Android TV IPTV & Radio player built in Kotlin + XML Views and tuned for low-RAM (1–1.5 GB) 4K TVs such as the **Hyundai 50HY8800SMUHD** running AOSP Android 9.0.

## Signed Release APK & Verified In-App Updates

Every push to `main` builds a minified, privately signed Release APK (`gradle assembleRelease`) via GitHub Actions and atomically publishes both the APK and its SHA-256 verified update manifest:

- **Direct Signed Release APK:** `https://github.com/gmepar/my_personal_tv/releases/download/latest/CurlyPlay-release.apk`
- **SHA-256 Update Manifest:** `https://github.com/gmepar/my_personal_tv/releases/download/latest/update-manifest.json`

### Required GitHub Actions Secrets
Configure these 4 secrets in **Repository Settings → Secrets and variables → Actions** (never commit keystores to Git):
- `KEYSTORE_BASE64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

## Highlights in v2.3.0
- **Security & Privacy Hardening**:
  - Private signed `release` builds (`isDebuggable = false`, R8 minification + resource shrinking) with zero keystores in Git.
  - Strict HTTPS + SHA-256 checksum verification (`MessageDigest.isEqual`) on every in-app update before launching the installer.
  - `allowBackup="false"`, `network_security_config.xml` enforcing HTTPS on all GitHub domains while keeping legacy HTTP IPTV streams working, system CAs only.
  - Authenticated Wi-Fi Web Remote (`:8787`) with per-session cryptographic token (embedded in QR code) + 4-digit PIN, rate limiting, 8 KB body cap, XSS sanitization, and SSRF URL filtering.
  - XXE-safe streaming XMLTV EPG parser with strict 25 MB size cap.
- **Anti-Freeze & Ultra-Smooth Playback Engine**:
  - `AdaptiveTrackSelection` (`15s / 5s / 15s / 0.70`), RAM-capped `DefaultLoadControl` (16 MB Fast / 28 MB Stable, `prioritizeTimeOverSizeThresholds = false`), `DefaultRenderersFactory` hardware decoder fallback, live-edge `LiveConfiguration`, 10-second continuous buffering stall watchdog with automatic reconnect & backup URL failover, and `ConnectivityManager.NetworkCallback` Wi-Fi auto-recovery.
- **60fps Motion Design Intro & Synthesized Sonic Logo**:
  - Custom hardware-accelerated Canvas splash (`CurlyPlayIntroView`) sequentially drawing the dashed Play logo with `PathMeasure`, charcoal squircle snap, diagonal specular light sheen, `"CurlyPlay"` reveal, and minimalist loading bar, paired with synthesized stereo `res/raw/curlyplay_intro.wav` (non-blocking parallel boot, toggleable via `პარამეტრები → ინტრო ანიმაცია და ხმა`).
- **All v2.2.0 Polish & 104 Live-Verified Channels Intact**:
  - Crisp raster PNG launcher icons (`mdpi`..`xxxhdpi`) + `320×180` `tv_banner.png`, unified 24dp white line-art vector icons (zero emojis), Credits dialog (`აპლიკაცია შექმნილია გიგი მეფარიშვილის მიერ`), Timeshift DVR / Catch-up, Audio Boost, Night Dimmer, Ambient Mode, Stats for Nerds, and 104 live-verified channels across 9 Georgian categories.
