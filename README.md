# CurlyPlay (`com.mytv.hyundai`) — v2.2.0

Lightweight, minimalist Android TV IPTV & Radio player built in Kotlin + XML Views and tuned for low-RAM (1–1.5 GB) 4K TVs such as the **Hyundai 50HY8800SMUHD** running AOSP Android 9.0.

## Direct APK Download & In-App Updates

Every push to `main` automatically builds a persistently signed APK (`app/curlyplay-signing.p12`) via GitHub Actions:

`https://github.com/gmepar/my_personal_tv/releases/download/latest/app-debug.apk`

CurlyPlay checks `version.json` on launch and from **`პარამეტრები → განახლების შემოწმება`** to validate (`PK` magic check), download, and install updates directly on the TV.

## Highlights in v2.2.0
- **AOSP Android 9 TV Launcher Polish**: High-resolution raster PNG launcher icons (`mdpi` through `xxxhdpi`, square & round) + `320×180` `drawable-xhdpi/tv_banner.png` alongside adaptive `mipmap-anydpi-v26` icons and explicit `CurlyPlay` labels across the manifest.
- **Unified Minimalist Line-Art Iconography**: Replaced all system emojis with custom 24dp pure-white rounded-stroke vector icons harmonized with the charcoal `#181818`/`#1E1E1E` CurlyPlay logo palette and crisp white D-pad focus rings.
- **Credits / About Dialog**: Dedicated `შესახებ / კრედიტები` screen in Settings (`აპლიკაცია შექმნილია გიგი მეფარიშვილის მიერ`).
- **Hardened In-App Updater**: Validates downloaded APK integrity (`PK` header) and surfaces clear Georgian error/permission guidance directly inside the update dialog.
- **Expanded Live-Verified Channel Library (9 Categories)**: `ქართული`, `დოკუმენტური`, `კინო და სერიალები`, `სიახლეები`, `სპორტი`, `გასართობი`, `მუსიკა`, `ანიმაცია`, and `რადიო`.
- **Full Comfort Suite**: Timeshift DVR & Catch-up Archive, Phone Wi-Fi Web Remote + offline QR code (`:8787`), Audio Boost (`LoudnessEnhancer`), Night Dimmer, Ambient Audio-Only Mode, Hide Channels/Categories, Stats for Nerds, Streaming XMLTV EPG, Direct M3U Playlists, and Weekly Automated Health Check.
