# CurlyPlay (`com.mytv.hyundai`) — v2.5.2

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
