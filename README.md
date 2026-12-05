# CurlyPlay (`com.mytv.hyundai`) — v2.1.0

Lightweight, minimalist Android TV IPTV & Radio player built in Kotlin + XML Views and tuned for low-RAM (1–1.5 GB) 4K TVs such as the **Hyundai 50HY8800SMUHD** running AOSP Android 9.0.

## Direct APK Download & In-App Updates

Every push to `main` automatically builds a persistently signed APK (`app/curlyplay-signing.p12`) via GitHub Actions:

`https://github.com/gmepar/my_personal_tv/releases/download/latest/app-debug.apk`

CurlyPlay checks `version.json` on launch and from **`⚙ პარამეტრები → განახლების შემოწმება`** to download and install updates directly on the TV.

## Highlights in v2.1.0
- **Timeshift DVR & Catch-up Archive**: Pause/resume live TV, `-1 წთ`, `-10 წმ`, `+10 წმ`, red `● LIVE`, plus M3U/JSON catch-up archive playback from the channel EPG program guide.
- **Phone Wi-Fi Web Remote with QR Code**: Embedded pure-Java HTTP server on port `8787` with offline ZXing QR code in Settings (`📱 ტელეფონიდან მართვა (Wi-Fi)`) — control channels, volume, audio-only mode, search, and add custom channels or M3U playlists directly from your phone keyboard.
- **Audio Boost, Night Dimmer & Ambient Audio-Only Mode**: `LoudnessEnhancer` (`0/+3/+6/+9 dB`), full-screen Night Dimmer (`0%/20%/40%/60%`), and anti-burn-in pure-black Audio-Only mode (`🌙 ეკრანის ჩაქრობა (მხოლოდ ხმა)`).
- **Hide Categories & Stats for Nerds**: Toggle category visibility and live 1s stream diagnostics (resolution, FPS, codecs, bitrates, buffer ahead, host).
- **47 Verified Live Channels Across 8 Categories**: `ქართული`, `სიახლეები`, `სპორტი`, `დოკუმენტური`, `კინო და სერიალები`, `მუსიკა`, `ანიმაცია`, and `რადიო` (HLS, live MPEG-TS, and MP3/AAC/Icecast online radio).
- **Weekly Automated Health Check**: `.github/workflows/health-check.yml` tests every primary & backup stream weekly and posts a Markdown status summary.

## TV Remote Controls

### Playback (Drawer Closed)
- **UP / CH+ / PAGE UP**: Next channel
- **DOWN / CH- / PAGE DOWN**: Previous channel
- **OK / ENTER / LEFT**: Open 2-pane channel drawer
- **RIGHT**: Instant recall (previously watched channel)
- **0–9**: Direct channel number entry (1–3 digits, jumps after 1.5s)
- **PLAY/PAUSE / REW / FF**: Open Timeshift / DVR overlay bar
- **MENU / SETTINGS**: Open Settings menu
- **INFO**: Show channel, stream badges & EPG banner
- **BACK**: Double-press within 2 seconds to exit

### Drawer Open
- **LEFT / RIGHT**: Move focus between Categories and Channels
- **Short OK / ENTER**: Play channel and close drawer
- **Long OK / ENTER**: Channel context menu (Favorite, EPG/Archive, Hide channel)
- **Bottom Actions**: `🔍 ძებნა`, `↻ განახლება`, `⚙ პარამეტრები`
- **BACK**: Close drawer
