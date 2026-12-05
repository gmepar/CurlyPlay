# CurlyPlay (`com.mytv.hyundai`)

Lightweight, minimalist Android TV IPTV player built in Kotlin + XML Views and tuned for low-RAM (1–1.5 GB) 4K TVs such as the **Hyundai 50HY8800SMUHD** running AOSP Android 9.0.

## Direct APK Download

Every push to `main` automatically builds and publishes the APK via GitHub Actions:

`https://github.com/gmepar/my_personal_tv/releases/download/latest/app-debug.apk`

## TV Remote Controls

### Drawer Closed (Playback)
- **UP / CH+ / PAGE UP**: Next channel in current list
- **DOWN / CH- / PAGE DOWN**: Previous channel in current list
- **OK / ENTER / LEFT**: Open 2-pane channel drawer focused on current channel
- **RIGHT**: Instant recall (swap to previously watched channel)
- **0–9**: Direct channel number entry (up to 3 digits, switches after 1.5s)
- **BACK**: Double-press within 2 seconds to exit

### Drawer Open
- **LEFT / RIGHT**: Switch focus between Categories and Channels columns
- **Short OK / ENTER on channel**: Play channel and close drawer
- **Long OK / ENTER on channel**: Toggle favorite (`★`), persisted in `SharedPreferences`
- **Select `↻ განახლება`**: Reload `channels.json` from GitHub with cache-busting
- **BACK**: Close drawer

## Dynamic Playlist (`channels.json`)

The app loads channels from:

`https://raw.githubusercontent.com/gmepar/my_personal_tv/main/channels.json?t=<timestamp>`

Each entry supports:
- `name` (required): Display name
- `category` (required): Category name
- `url` (required): Stream URL (HTTP/HTTPS, HLS `.m3u8`, etc.)
- `userAgent` (optional): Custom `User-Agent` header
- `referer` (optional): Custom `Referer` header
