# Security Policy

CurlyPlay (`com.mytv.hyundai`) is engineered with a defense-in-depth security model tailored for local-network Android TV hardware (API 24–34, including stripped AOSP Android 9 devices).

## Supported Versions

| Version | Supported |
| :--- | :---: |
| `3.2.x` (Latest) | Yes |
| `< 3.2.0` | No — please update via the verified in-app updater or GitHub Releases |

---

## Threat Model & Implemented Controls

### 1. LAN Wi-Fi Web Remote (`WebRemoteServer.kt`, Port `8787`)
- **Authentication & Constant-Time Verification**: Every `/api/*` endpoint (except unauthenticated `POST /api/auth` PIN exchange and public PWA manifest/icon assets) requires a cryptographically random 128-bit session token (`SecureRandom`) or active 4-digit session PIN verified via constant-time `MessageDigest.isEqual`.
- **Brute-Force & Flood Protection**: Per-IP sliding-window request rate limiting (`429` + `Retry-After`) plus dedicated PIN failure lockouts (`5` failed attempts → `30 s` cooldown).
- **Resource & DoS Bounds**: Hard `8 s` socket timeout (`socket.soTimeout = 8_000`), bounded `ThreadPoolExecutor` (max `8` concurrent sockets, bounded queue), strict HTTP header cap (`<= 16 KB` total / `<= 64` headers), JSON body cap (`<= 128 KB`), and `.srt` upload cap (`<= 512 KB`).
- **Browser & Injection Hardening**: Mandatory response headers (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, strict `Content-Security-Policy`, and `Cache-Control: no-store` on API responses). The embedded PWA UI uses `textContent` and DOM APIs exclusively (zero `innerHTML`).
- **File Upload Isolation**: Uploaded `.srt` subtitles ignore client-supplied filenames on disk, strip NUL bytes, validate UTF-8 + `-->` cues, write strictly to `cacheDir/subtitles/custom_sub_<ts>.srt`, and enforce canonical path containment.

### 2. Local Secrets & Credential Hygiene
- **Hardware-Backed Encryption (`SecureCredentialStore.kt`)**: Sensitive Xtream Codes passwords are encrypted at rest with Android Keystore `AES/GCM/NoPadding` (`256`-bit key, API 24+) with transparent migration from legacy plaintext and safe non-crashing fallback on stripped AOSP Keystore HALs.
- **Zero Secret Leakage**: `GET /api/backup` and `GET /api/playlists` **never** export or transmit Xtream passwords, session tokens, or PINs.
- **Manifest & Log Hygiene**: `AndroidManifest.xml` enforces `android:allowBackup="false"` and `android:fullBackupContent="false"`. `CrashGuard.kt` redacts `password=`, `token=`, `pin=`, `Authorization`, `X-Auth-Token`, and Xtream credential URL segments before persisting crash traces. `proguard-rules.pro` strips `android.util.Log.v/d/i` in Release builds.

### 3. Supply-Chain & In-App Self-Updater (`UpdateManager.kt`)
- **Strict Origin Allowlist**: Accepts update manifests and APK downloads strictly over `https://github.com/gmepar/CurlyPlay/...` (including redirect hops).
- **Cryptographic Integrity**: Verifies APK ZIP `PK` magic bytes, `<= 64 MB` size limit, and constant-time SHA-256 digest matching `update-manifest.json` before invoking the Android package installer.
- **CI Signing Hygiene**: Release signing keystores are never committed to Git; `scripts/validate_project.py` scans every tracked file in CI to block `.jks`, `.keystore`, `.p12`, `.pfx`, `.pem`, `.key`, and private key headers.

### 4. Network & Parser Safety (`EpgManager.kt`, `PlaylistRepository.kt`, `LogoLoader.kt`)
- **SSRF & Scheme Filtering**: User-supplied stream, M3U, EPG, Xtream, and logo URLs reject `file://`, `content://`, `javascript:`, `data:`, `localhost`, `0.0.0.0`, `::1`, `127.*`, and `169.254.*` link-local metadata addresses.
- **XXE & Zip-Bomb Defense**: `EpgManager` disables `FEATURE_PROCESS_DOCDECL`, external entities, and `disallow-doctype-decl`, explicitly aborts on any `DOCDECL` token, and caps raw compressed EPG downloads at `3 MB` (and `25 MB` uncompressed). All HTTP fetchers enforce explicit byte ceilings (`version.json <= 64 KB`, `health-status.json <= 512 KB`, `channels.json <= 2 MB`, M3U/Xtream `<= 5 MB`).

---

## Reporting a Vulnerability

Please **do not** open a public GitHub Issue for security vulnerabilities.

1. Report privately via GitHub **Security Advisories** (`Security → Advisories → Report a vulnerability` on `gmepar/CurlyPlay`).
2. Include reproduction steps, affected version, device/AOSP details, and suggested remediation if available.
3. You can expect an acknowledgment within **72 hours** and a coordinated patch release once verified.
