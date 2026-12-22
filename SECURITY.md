# Security Policy

CurlyPlay (`io.github.gmepar.curlyplay`) is engineered with a defense-in-depth security model tailored for local-network Android TV, Google TV, Fire TV, and AOSP hardware (API 24–34).

## Supported Versions

| Version | Supported |
| :--- | :---: |
| `1.7.x` (`versionCode >= 32`, Latest) | Yes |
| Legacy `< 1.7.0` (`versionCode < 32`) | No — please update via the verified 1-click in-app updater or GitHub Releases |

---

## Threat Model & Implemented Controls

### 1. LAN Wi-Fi Web Remote (`WebRemoteServer.kt`, Port `8787`)
- **Authentication, LAN-Only Peer & Rebinding Guards**: Rejects non-private peer IPs and validates `Host`/`Origin` headers (`403`) against DNS Rebinding & CSRF. Every `/api/*` endpoint (except unauthenticated `POST /api/auth` PIN exchange and public PWA manifest/icon assets) requires a cryptographically random **256-bit** session token (`SecureRandom`, `24 h` TTL, max `10` active sessions, revocable instantly with PIN rotation in Settings) or active 4-digit session PIN verified via constant-time `MessageDigest.isEqual`.
- **Brute-Force & Flood Protection**: Per-IP sliding-window request rate limiting (`60` requests / `10 s` general, plus a tighter `25` requests / `10 s` ceiling on state-changing `POST`/`PUT`/`DELETE` routes → `429` + `Retry-After`, bounded IP tracker cap) and dedicated PIN failure lockouts (`5` failed attempts → `60 s` cooldown).
- **Resource & DoS Bounds**: Hard `8 s` socket timeout (`socket.soTimeout = 8_000`), bounded `ThreadPoolExecutor` (max `8` concurrent sockets, bounded queue), strict HTTP header cap (`<= 16 KB` total / `<= 64` headers), chunked `POST`/`PUT` rejection (`413 Payload Too Large` prior to memory buffering), JSON body cap (`<= 128 KB`), and `.srt` upload cap (`<= 512 KB`).
- **Browser & Injection Hardening**: Mandatory response headers (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, strict `Content-Security-Policy`, and `Cache-Control: no-store` on API responses). The embedded PWA UI uses `textContent` and DOM APIs exclusively (zero `innerHTML`) alongside a defensive `escapeHtml()` utility.
- **File Upload Isolation**: Uploaded `.srt` subtitles ignore client-supplied filenames on disk, strip NUL bytes, validate UTF-8 + `-->` cues, write strictly to `cacheDir/subtitles/custom_sub_<ts>.srt`, and enforce canonical path containment.

### 2. Local Secrets & Credential Hygiene
- **Hardware-Backed Encryption (`SecureCredentialStore.kt`)**: Sensitive Xtream Codes passwords are encrypted at rest with Android Keystore `AES/GCM/NoPadding` (`256`-bit key, API 24+) with transparent migration from legacy plaintext and safe non-crashing fallback on stripped AOSP Keystore HALs.
- **Zero Secret Leakage**: `GET /api/backup` and `GET /api/playlists` **never** export or transmit Xtream passwords, session tokens, or PINs.
- **Manifest & Log Hygiene**: `AndroidManifest.xml` enforces `android:allowBackup="false"`, `android:fullBackupContent="false"`, Android 12–14 `res/xml/data_extraction_rules.xml` disabling cloud backup & device transfer, `android:permission="android.permission.RECEIVE_BOOT_COMPLETED"` on `BootReceiver`, and `FileProvider` restricted strictly to `cache/updates/`. `CrashLogManager.kt` writes only the single most recent crash to `filesDir/last_crash.txt` (hard-capped at `<= 32 KB`, downloadable exclusively via authenticated `GET /api/crash-log` on LAN) after stripping embedded URL userinfo/queries, Xtream `/live|movie|series/` credentials, `Authorization`/`X-Auth-Token` headers, `password=`/`token=`/`pin=` fields, and 4-digit PIN patterns. `proguard-rules.pro` strips `android.util.Log.v/d/i` in Release builds.

### 3. Supply-Chain & In-App Self-Updater (`UpdateManager.kt`)
- **Strict Origin Allowlist**: Accepts update manifests and APK downloads strictly over HTTPS across trusted GitHub release hosts (`github.com/gmepar/CurlyPlay/`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`) on every redirect hop, enforced by `network_security_config.xml`.
- **Cryptographic Integrity & Certificate Verification**: Verifies numeric `versionCode` progression, APK ZIP `PK` magic bytes, `<= 64 MB` size limit, constant-time SHA-256 digest matching `update-manifest.json`, and cross-API signing certificate SHA-256 fingerprint matching against the installed package before invoking the Android package installer.
- **CI Signing & Workflow Hygiene**: Release signing keystores are never committed to Git; `scripts/validate_project.py` scans every tracked file in CI to block `.jks`, `.keystore`, `.p12`, `.pfx`, `.pem`, `.key`, and private key headers. GitHub Actions workflows default to top-level `permissions: { contents: read }` with write scopes isolated strictly to publishing jobs and bounded `timeout-minutes`.

### 4. Network & Parser Safety (`UrlSecurityValidator.kt`, `EpgManager.kt`, `PlaylistRepository.kt`, `XtreamClient.kt`, `LogoLoader.kt`)
- **SSRF & Scheme Filtering (Every Redirect Hop)**: Shared `UrlSecurityValidator.isSafeExternalPlaylistUrl()` validates every user-supplied M3U, Xtream, EPG, stream, and logo URL — including every manual redirect hop (`max 4 hops`) in `PlaylistRepository` and `XtreamClient`. It permits only `http://`/`https://` (keeping RFC1918 LAN IPs `192.168.x.x`/`10.x.x.x`/`172.16–31.x.x` working for home NAS/TVHeadend/xTeVe proxies) while blocking `file://`, `content://`, `javascript:`, `data:`, `gopher:`, `ftp:`, `localhost`, `*.localhost`, `0.0.0.0/8`, `127.0.0.0/8`, `169.254.0.0/16`, `::1`, `::`, `fe80::/10`, IPv4-mapped IPv6, and obfuscated integer/hex/octal IPs.
- **XXE & Zip-Bomb Defense**: `EpgManager` pre-scans incoming XMLTV headers to reject `<!DOCTYPE` / `<!ENTITY` before parsing, disables external entity flags safely across AOSP `KXmlParser` and `SAXParser`, and caps compressed EPG downloads at `4 MB` (`25 MB` uncompressed) across 3 HTTPS-enforced mirrors. All HTTP fetchers and Backup/Restore imports enforce explicit byte ceilings (`version.json <= 64 KB`, Backup JSON `<= 256 KB` with allow-listed keys, `health-status.json <= 512 KB`, `channels.json <= 2 MB`, M3U/Xtream `<= 5 MB`).

---

## Reporting a Vulnerability

Please **do not** open a public GitHub Issue for security vulnerabilities.

1. Report privately via GitHub **Security Advisories** (`Security → Advisories → Report a vulnerability` on `gmepar/CurlyPlay`).
2. Include reproduction steps, affected version, device/AOSP details, and suggested remediation if available.
3. You can expect an acknowledgment within **72 hours** and a coordinated patch release once verified.
