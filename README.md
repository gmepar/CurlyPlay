# CurlyPlay (`com.mytv.hyundai`) — v2.9.0

Lightweight, secure, minimalist Android TV IPTV & Radio player built strictly in Kotlin + XML Views and tuned for low-RAM (1–1.5 GB) 4K TVs such as the **Hyundai 50HY8800SMUHD** running AOSP Android 9.0.

## Signed Release APK & Verified In-App Updates

Every push to `main` builds a minified, privately signed Release APK (`gradle assembleRelease`) via GitHub Actions and atomically publishes both the APK and its SHA-256 verified update manifest:

- **Direct Signed Release APK:** `https://github.com/gmepar/CurlyPlay/releases/download/latest/CurlyPlay-release.apk`
- **SHA-256 Update Manifest:** `https://github.com/gmepar/CurlyPlay/releases/download/latest/update-manifest.json`
- **Personal Lightweight EPG Feed:** `https://raw.githubusercontent.com/gmepar/CurlyPlay/main/epg.xml.gz`

### Required GitHub Actions Secrets
Configure these 4 secrets in **Repository Settings → Secrets and variables → Actions** (never commit keystores to Git):
- `KEYSTORE_BASE64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

## Highlights in v2.9.0 (Cinema Visual Polish, Overscan, OSD Modes, Fast Page Jump, 48h Schedule & Installable PWA Remote)
- **Seamless Channel Switch Fade & Ultra-Slim Top Progress Loader (`TopSlimLoaderView`)**: Eliminates harsh frozen-frame cuts with a hardware-accelerated dark veil (`0 → 0.88` over `120ms`, dissolving `0.88 → 0` over `180ms` on `onRenderedFirstFrame` / `STATE_READY` with a `1.5s` audio/radio fallback) and replaces the centered spinner with an accent-tinted `2.5dp` top progress bar.
- **TV Overscan / Safe Area Calibration (`ეკრანის კიდეები (Overscan)`)**: Instant zero-restart `0%` / `2%` / `4%` HUD safe-area padding (`hudOverscanContainer`) so every overlay fits cleanly on TVs with non-disableable panel overscan while keeping video full-bleed.
- **OSD Auto-Hide Timer & Ultra-Minimal Banner Mode**: Configurable banner timeout (`2 წმ` / `4 წმ` / `6 წმ`, default `4 წმ`) plus `"სუფთა ბანერი (მინიმალური)"` (OFF by default) hiding clock, category, resolution, audio, boost, and "Next" metadata for a minimalist bottom strip.
- **Fast 10-Channel Page Jump & Debounced Drawer EPG Preview**: `PAGE_UP`/`DOWN`, `CHANNEL_UP`/`DOWN`, and `MEDIA_REWIND`/`FAST_FORWARD` jump 10 rows at a time in the channel drawer and EPG Grid; focusing any channel in the drawer updates a non-focusable `180ms`-debounced bottom-right live EPG Preview Card (hidden on `< 900dp` viewports).
- **Channel Full 48-Hour Schedule (`განრიგი (48 სთ)`)**: Expanded `EpgManager` forward window to 48 hours (`დღეს` / `ხვალ`) with `ChannelScheduleAdapter` and `dialog_channel_schedule.xml` auto-scrolling to the live show and opening the Program Detail Card on `OK` — reachable from the channel context menu, Program Detail Card, and EPG Grid.
- **Installable Standalone PWA Phone Remote + Live Now-Playing Sync (`WebRemoteServer`)**: Adds public `GET /manifest.json` & `GET /icon.png` (cached 192×192 PNG), iOS/Android standalone PWA meta tags + safe-area CSS, authenticated `GET /api/now-playing`, and a 4-second visibility-aware `"ახლა გადის ტელევიზორზე"` live card while preserving all v2.7.1 PIN/QR auth fixes.
- **Backup/Restore v2 Sync**: Persists Overscan, OSD Timer, and Ultra-Minimal Banner in JSON backup export/import (never exporting tokens or PINs).

## Highlights in v2.8.0 (Modular Architecture, Low-RAM Memory Hygiene, Per-Channel Memory, Language Priority, Buffer Profiles & Live Health Status)
- **Clean Modular Refactoring**: Extracted `KeyInputHandler`, `PlayerConfigHelper`, and `DrawerController` from `MainActivity` with clean callback interfaces and lifecycle teardown (`release()` in `onDestroy`), keeping `MainActivity` lean with zero behavioral regressions.
- **Low-RAM Memory Hygiene (`MemoryHygieneManager`)**: Implements `onTrimMemory` / `onLowMemory` to evict `LogoLoader`'s in-memory `LruCache` and stale temp files without interrupting video playback, plus `"ქეშის გასუფთავება"` in Settings with exact freed-bytes reporting (`"ქეში გასუფთავდა: გათავისუფლდა X MB"`) while strictly preserving preferences, favorites, backups, and active playback.
- **Per-Channel Aspect Ratio & Audio Track Memory**: Remembers per-channel Aspect Ratio (`Fit / Fill / Zoom / 16:9`) and selected Audio Track (`lang/label/channels`) keyed by channel URL, automatically restoring both on subsequent tunes.
- **Auto Preferred Audio & Subtitle Language Priority (`პრიორიტეტული ენა`)**: 4 persisted presets (`ავტომატური`, `ქართული → რუსული → ინგლისური`, `რუსული → ქართული → ინგლისური`, `ინგლისური → ქართული → რუსული`) wired into Media3 `TrackSelectionParameters`, while explicit per-channel audio track selections always take precedence.
- **3 RAM-Safe Buffer Profiles (`ბუფერის პროფილი`)**: `ულტრა-სწრაფი სტარტი` (`600ms` / `10 MB` cap), `დაბალანსებული (ნაგულისხმევი)` (`1.2s` / `14 MB` cap), and `მაქსიმალური სტაბილურობა` (`2.5s` / strict `18 MB` cap) rebuilding ExoPlayer cleanly on switch without OOM risk on 1 GB TVs.
- **Live Health Status & "Working Channels Only" Filter (`HealthStatusManager`)**: Asynchronously fetches `health-status.json` over HTTPS on startup and manual refresh (silently ignoring 404/offline), renders a subtle muted indicator dot on offline rows in `ChannelAdapter`, and adds an optional `"მხოლოდ მუშა არხები"` toggle in Settings (OFF by default, keeping Favorites accessible).
- **Backup/Restore v2 Sync**: Extended JSON export/import to cover per-channel aspect/audio overrides, preferred language preset, buffer profile, and working-channels toggle while remaining backward-compatible with v1/v2 backups and never exporting tokens/PINs.

## Highlights in v2.7.1 (Phone Wi-Fi Web Remote PIN Auth Hotfix)
- **Fixed Off-Main-Thread ExoPlayer Crash in `/api/state` (`MainActivity`)**: Replaced direct `exoPlayer?.isPlaying` access inside `WebRemoteServer.Controller.buildStateJson()` with a `@Volatile` playback snapshot updated on the Main thread (`onIsPlayingChanged` / `onPlaybackStateChanged` / `onPause` / `releasePlayer`), preventing Media3's `verifyApplicationThread()` from dropping HTTP responses and causing valid PINs and QR scans to fail with `"არასწორი PIN"`.
- **Dedicated `POST /api/auth` Token Exchange & Bulletproof HTTP Parser (`WebRemoteServer`)**: Added unauthenticated `POST /api/auth` accepting JSON (`{"pin":"1234"}`) and URL-encoded form (`pin=1234`), comparing trimmed UTF-8 bytes in constant time (`MessageDigest.isEqual`), returning `{"ok":true,"token":"<sessionToken>"}`, tracking failed PIN attempts per IP with `429` + `retryAfterSeconds` (resetting immediately on valid PIN or valid QR token), hardening `readLine()` header draining + `SO_REUSEADDR` binding, and returning JSON `500` on unexpected errors instead of silent socket drops.
- **Live Single-Source-of-Truth PIN/QR Display & Mobile PIN UX (`MenuDialogs`, `WebRemoteServer`)**: Switched `showQrRemoteDialog` to dynamic lambdas reading live `webRemoteServer?.sessionPin` / `sessionToken` so toggling Web Remote ON immediately updates QR `?token=` and PIN; upgraded mobile `#pinInput` (`inputmode="numeric"`, `pattern="[0-9]*"`, `autocomplete="one-time-code"`, Enter-to-submit) with clear distinct messages for `401`, `429`, and Wi-Fi connection errors.

## Highlights in v2.7.0 (Smart EPG Discovery, VOD Continue Watching, Voice Web Remote 3.0 & Automation 2.0)
- **Program Detail Card (`dialog_program_detail.xml` + `EpgManager`)**: Parses compact XMLTV `<desc>` (max 260 chars) & `<category>` and presents a dark floating Program Detail Card (`ScrollView`, overscan margins, live `AccentTheme`) with channel logo/name, time range & duration, category badge, full annotation, `"ჩართვა ახლა"` / `"არხზე გადასვლა"`, and `"არქივი"` / `"დახურვა"` — accessible from EPG Grid (`MENU`/`INFO`/Long-OK), Global Search, and the On Now Hub.
- **Global EPG Program Search (`GlobalSearchAdapter`)**: Upgraded Search dialog searches both **არხები** (name/category) and **გადაცემები (EPG)** (live & upcoming titles/descriptions across all 155 channels), with live `LIVE` / `HH:mm` badges, immediate tuning on channels & live programs, and Program Detail Card on upcoming programs.
- **Smart "რა გადის ახლა?" Hub (`dialog_on_now.xml` / `OnNowAdapter`)**: Full-screen discovery hub accessible from the left drawer (`ახლა გადის`), Quick Controls Bar, Settings, Web Remote, and customizable Remote Color Keys — with 5 filter tabs (`ყველა`, `კინო`, `დოკუმენტური`, `სპორტი`, `სხვა`), 1-line `<desc>` previews, progress bars, and remaining minutes (`დარჩა N წთ`).
- **VOD / Continue Watching Mode (`VodResumeManager`)**: Automatically detects non-live VOD streams (`.mp4`/`.mkv`/`.avi`/`.mov`/`.webm`, `/movie/`, `/series/`, or non-live `> 2 min` duration), saves up to 30 items between `15s` and `92%` completion, auto-resumes with a calm floating pill (`"გაგრძელება 42:15-დან"`), adds `"თავიდან დაწყება"` in Quick Controls, and exposes a dynamic `"გაგრძელება"` drawer section only when resumable items exist (long-press to remove).
- **Phone Wi-Fi Web Remote 3.0 — Browser Voice Search/Switch & Backup v2 (`WebRemoteServer`)**: Adds zero-TV-RAM mobile browser `SpeechRecognition` (`ქარ / РУС / ENG`) + authenticated `POST /api/voice` supporting Georgian/Russian/English voice commands, fuzzy channel tuning, and live/upcoming EPG lookup, alongside Backup/Restore v2 covering all v2.6.0/v2.7.0 preferences and VOD Continue Watching progress (never tokens/PINs).
- **GitHub Automation 2.0**:
  - Expanded Personal EPG (`scripts/build_personal_epg.py`) covering 115–130+ of the 155 channels with compact `<desc>` & `<category>` in a lean gzipped `epg.xml.gz`.
  - Automated Dead-Channel Replacement Pull Requests (`scripts/health_check.py` + `.github/workflows/health-check.yml`): when a channel reaches 3+ consecutive offline runs with no working backup, searches `iptv-org` playlists, live-verifies candidates (6s timeout), and opens/updates a Pull Request on `auto/replace-dead-channels` for 1-click review (never blindly overwriting `main`).

## Highlights in v2.6.0 (Reliability, Audio/Video Polish, Eye-Care & Remote Remapping)
- **1-Button Recall / Last Channel (`RecallManager`)**: Tracks committed live channels cleanly (ignoring 450ms rapid zapping intermediates); triggered via `KEYCODE_LAST_CHANNEL`, `KEYCODE_TV_INPUT`, single `KEYCODE_0` (600ms recall timer that still allows multi-digit entry like `05`/`10`), Quick Controls Bar (`წინა არხი`), and Phone Wi-Fi Remote (`წინა არხი`).
- **Smart Live Failover (`FailoverManager`)**: Automatically switches silently to the next `backupUrl` on playback errors or unexpected `> 5s` buffering stalls (capped per session), shows a calm floating `"სათადარიგო წყარო"` pill while active, and resets to primary on the next channel change.
- **Network Watchdog (`NetworkWatchdog`)**: Lightweight `ConnectivityManager.NetworkCallback` showing `"ინტერნეტი გაითიშა — მიმდინარეობს ლოდინი..."` on drops and waiting 1.2s after `onAvailable` for DHCP/DNS settle before silently resuming playback.
- **Per-Channel A/V Sync Offset (`AvSyncAudioProcessor`)**: Custom bounded (`<= 512 KB` PCM ring buffer) Media3 `BaseAudioProcessor` wired via `DefaultRenderersFactory.buildAudioSink` for real-time `-500ms..+500ms` (`50ms` steps) lip-sync persisted per channel URL, controlled via a compact floating bottom adjuster while live video stays visible.
- **Night Audio Compressor (`NightAudioController`)**: Late-night clear dialogue / dynamic leveling (`ღამის ხმა`) using Android 9+ `DynamicsProcessing` (Pre-EQ vocal presence + 3-band MBC + soft peak Limiter) with defensive `Throwable` fallback to gentle `LoudnessEnhancer`.
- **Warm Eye-Care Filter (`თბილი ფილტრი`)**: Zero-CPU translucent amber overlay cycling `გამორთული` / `რბილი` / `თბილი` in Quick Controls, Settings, and Web Remote.
- **Low Internet Mode (`720p რეჟიმი`)**: One-click `1280x720` & `3 Mbps` bitrate cap on `DefaultTrackSelector` that integrates cleanly with manual quality limits and restores full adaptive 1080p/4K when off.
- **Subtitle Style Customization (`სუბტიტრების სტილი`)**: Live `CaptionStyleCompat` & `SubtitleView` styling for Size (`პატარა` / `საშუალო` / `დიდი`), Color (`თეთრი` / `ყვითელი`), and Background (`გამჭვირვალე შავი` / `მყარი შავი` / `ფონის გარეშე` with drop shadow).
- **Minimalist Ambient Clock Screensaver**: Upgraded `"მხოლოდ ხმა"` screen with large `HH:mm` clock, channel name, live EPG program title, accent-tinted `EqualizerIndicatorView`, and gentle anti-burn-in fade-reposition every 45 seconds (stopped strictly on exit and `onPause`).
- **Custom Remote Color Key Remapping (`პულტის ფერადი ღილაკები`)**: Remap Red, Green, Yellow, and Blue remote buttons in Settings across 11 quick actions (defaults: Red = Favorites, Green = EPG Grid, Yellow = Recall, Blue = Night Filter).
- **Optional Auto-Start on TV Boot (`ავტომატური გაშვება ჩართვისას`)**: Persisted toggle (OFF by default) wired to `BootReceiver`.

## Highlights in v2.5.2 (AOSP Android 9 TV Self-Update Fix)
- **Direct Package Installer Launch**: Removed the hard `canRequestPackageInstalls()` pre-block in `UpdateManager` (strictly after HTTPS + ZIP `PK` magic + constant-time SHA-256 checksum verification), launching `ACTION_VIEW` directly with automatic fallback to `ACTION_INSTALL_PACKAGE`.
- **Hidden Android Settings & 1-Click Save-to-Downloads**: Added `openHiddenInstallSettings()` (tries `ACTION_MANAGE_UNKNOWN_APP_SOURCES` → `ACTION_APPLICATION_DETAILS_SETTINGS` → `ACTION_SECURITY_SETTINGS` → `ACTION_SETTINGS`) and `exportVerifiedApkToDownloads()` (`Download/CurlyPlay-update.apk`) with `"ნებართვის გახსნა"` and `"Download-ში შენახვა"` buttons in the Update dialog plus `"სისტემური ნებართვა (Android)"` inside Settings.

## Highlights in v2.5.1 (Stability & UI Polish Hotfix)
- **Strict Drawer Clipping & Elevated Opaque Headers**: Separated both left/right floating drawer headers (`elevation="4dp"`, opaque charcoal surfaces + dividers) cleanly from `RecyclerView`s (`clipChildren="true"`, `clipToPadding="true"`) with subtle `1.015f` focus zoom so scrolled rows never overlap the CurlyPlay logo.
- **Systemic Anti-Crash TV Scrolling Engine**: Added `SafeLinearLayoutManager` (disables predictive animations + guards `IndexOutOfBoundsException`/`IllegalStateException`) across all `RecyclerView`s, 120ms debounced category focus switching, layout-safe adapter notifications, `LogoLoader` bounded `ThreadPoolExecutor` with `DiscardOldestPolicy()` + 3 MB `LruCache` + `Throwable` OOM guards, and lightweight `CrashGuard` diagnostics via authenticated `GET /api/last-crash`.
- **Georgian Typography & Responsive Dialog Layout Audit**: Fixed Credits dialog width/wrapping (`ScrollView` + clamped width + `lineSpacingMultiplier="1.25"`), converted Settings/List menus to bounded `RecyclerView`s with pinned footers, added `includeFontPadding="true"` across all 12 layouts, and replaced fixed button/chip heights with `wrap_content` + `minHeight` for 720p/1080p and `"დიდი"` scale safety.

## Highlights in v2.5.0
- **Full TV Program Guide Grid (`EPG ცხრილი`)**:
  - Full-screen floating dark EPG Guide overlay accessible from Quick Controls Bar (`პროგრამა (EPG)`), left drawer quick section, Settings, Web Remote, or remote `GUIDE` / `TV Contents` / `Bookmark` keys.
  - Top horizontal category pill tabs (`←`/`→`), channel logo + number + name on left, live current program + `HH:mm–HH:mm` + progress bar in center, upcoming `შემდეგ` program on right, `OK` to tune immediately, and Long-OK / `MENU` to open past catch-up archive.
- **Channel Pin & Custom Order (1–9 Quick Slots + Reordering)**:
  - Long-press any channel to **Pin to Top** (`მიმაგრება ზევით (Pin)` / `Unpin`) or enter **TV Reorder Mode** (`რიგითობის შეცვლა (ზევით / ქვევით)`), moving channels directly with `↑`/`↓` and saving with `OK` or `BACK`.
  - Direct numeric entry (`1–999`) respects pinned channels and custom ordering.
- **Minimalist Accent Color Customization (`აქცენტის ფერი`)**:
  - 5 instant, zero-restart living-room accent themes in Settings: `კლასიკური თეთრი` (`#FFFFFF`), `ელექტრო ლურჯი` (`#4DA3FF`), `ზურმუხტი` (`#34D399`), `ქარვა` (`#F59E0B`), and `იისფერი` (`#A78BFA`), live-tinting focus rings, equalizer bars, EPG/DVR progress bars, ON toggle pills, and active category highlights.
- **Phone Wi-Fi Web Remote 2.1 — Drag & Drop Reorder + JSON Backup/Restore**:
  - Preserves session token + 4-digit PIN auth, rate limiting, and SSRF protection while adding a **Manage Mode** for drag-and-drop & `↑`/`↓` channel/favorites ordering, Pin/Favorite/Hide channel & category toggles, one-click `curlyplay-backup-YYYYMMDD.json` export (never includes tokens/PINs), and schema + SSRF validated JSON restore (`<= 128 KB`).
- **Automated Personal Lightweight EPG (`update-epg.yml`) & Auto-Healing Health Check (`health-check.yml`)**:
  - Daily GitHub Action (`scripts/build_personal_epg.py`) compiles a compact `< 300 KB` `epg.xml.gz` filtered strictly to `channels.json` within `[now - 12h, now + 48h]`.
  - Weekly Auto-Healing Health Check (`scripts/health_check.py`) probes every primary and backup stream (HLS, MPEG-TS, live radio), automatically promotes working backup URLs when primaries fail, tracks consecutive failures in `health-status.json`, and publishes a concise Markdown summary in GitHub Actions.
- **All v2.3.0 / v2.4.0 Hardening, 60fps Floating UI, Anti-Freeze Engine & 155 Live Channels Preserved**:
  - Private Release signing, SHA-256 verified updates, HTTPS `network_security_config.xml`, RAM-capped `DefaultLoadControl` + stall watchdog + network recovery, 450ms zapping debounce, per-channel audio boost & trim memory, 60fps `CurlyPlayIntroView` + synthesized intro sound, raster PNG launcher icons/banner, Credits dialog (`აპლიკაცია შექმნილია გიგი მეფარიშვილის მიერ`), and all 155 live-verified channels in `channels.json`.
