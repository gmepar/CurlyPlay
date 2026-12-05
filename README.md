# CurlyPlay (`com.mytv.hyundai`) — v2.0.0

Lightweight, minimalist Android TV IPTV player built in Kotlin + XML Views and tuned for low-RAM (1–1.5 GB) 4K TVs such as the **Hyundai 50HY8800SMUHD** running AOSP Android 9.0.

## Direct APK Download & In-App Updates

Every push to `main` automatically builds a persistently signed APK (`app/curlyplay-signing.p12`) via GitHub Actions:

`https://github.com/gmepar/my_personal_tv/releases/download/latest/app-debug.apk`

CurlyPlay also checks `version.json` on launch and from **`⚙ პარამეტრები → განახლების შემოწმება`** to download and install updates directly on the TV.

## Highlights in v2.0.0
- Custom **CurlyPlay** vector app icon (adaptive + legacy fallback) and 320×180 TV banner.
- **Persistent PKCS12 signing** for seamless in-place upgrades.
- **Aspect Ratio** (`Fit`, `Fill`, `Zoom`, `16:9`), **Video Quality** (`Auto`, `1080p`, `720p`, `480p`, `360p`), **Audio & Subtitle Track Selector**, **Buffer Mode** (`სწრაფი გადართვა` / `მაქსიმალური სტაბილურობა`), and **Backup URL failover**.
- Enhanced info banner with live clock (`HH:mm`), stream resolution & audio badges, and **low-RAM streaming XMLTV EPG** (`.xml` / `.xml.gz`).
- **Recent Channels** (`ბოლოს ნანახი`), memory-safe **LogoLoader** (4 MB LRU + disk cache, max 64×64px), **Channel Search** (`🔍 ძებნა`), **Hide/Restore Channels**, **Direct M3U Playlists**, and optional **Launch on Boot**.

## TV Remote Controls

### Drawer Closed (Playback)
- **UP / CH+ / PAGE UP**: Next channel in current list
- **DOWN / CH- / PAGE DOWN**: Previous channel in current list
- **OK / ENTER / LEFT**: Open 2-pane channel drawer focused on current channel
- **RIGHT**: Instant recall (swap to previously watched channel)
- **0–9**: Direct channel number entry (up to 3 digits, switches after 1.5s)
- **MENU / SETTINGS**: Open Settings menu
- **INFO**: Show channel & EPG banner
- **BACK**: Double-press within 2 seconds to exit

### Drawer Open
- **LEFT / RIGHT**: Switch focus between Categories and Channels columns
- **Short OK / ENTER on channel**: Play channel and close drawer
- **Long OK / ENTER on channel**: Open quick action menu (Favorite / Hide channel)
- **Actions**: `🔍 ძებნა`, `↻ განახლება`, `⚙ პარამეტრები`
- **BACK**: Close drawer

## Dynamic Playlist (`channels.json`)

Supports both legacy JSON arrays (`[...]`) and the enhanced v2 object format (`{ "epgUrls": [...], "m3uUrls": [...], "channels": [...] }`). Each channel supports `name`, `category`, `url`, plus optional `userAgent`, `referer`, `logo`, `epgId`, and `backupUrls`.
