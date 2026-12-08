# Contributing to CurlyPlay

Thank you for contributing to **CurlyPlay** (`io.github.gmepar.curlyplay`). Because CurlyPlay supports universal Android TV, Google TV, Fire TV, and AOSP devices down to **1 GB RAM Android 7–9 TVs** (API 24–34), all changes must respect strict memory, frame-rate, and security standards.

---

## Core Engineering Guardrails

1. **Strict Kotlin + XML Views Only**: Do **not** introduce Jetpack Compose, Glide, Coil, Retrofit, Lottie, RenderScript blur, or other heavy third-party frameworks.
2. **60fps Low-RAM RecyclerView Discipline**:
   - Use `SafeLinearLayoutManager`, `itemAnimator = null`, `setHasFixedSize(true)`, and `setItemViewCacheSize(8)`.
   - Keep `android:clipChildren="true"` and `android:clipToPadding="true"` on every `RecyclerView`.
   - Never allocate `SimpleDateFormat`, `Regex`, or `Drawable` objects inside `onBindViewHolder()`.
   - Use bounded `1.0f` inset focus borders (no scale overshoot that clips against panel bounds).
3. **Georgian Typography & Zero-Emoji TV UI**:
   - Set `android:includeFontPadding="true"` on Georgian `TextView`s to avoid ascender/descender clipping.
   - Keep the TV UI clean and monochrome-vector-driven (zero emojis in TV layouts or `strings.xml`).
4. **Security First**:
   - Never commit `.jks`, `.keystore`, `.p12`, `.pfx`, `local.properties`, or plaintext credentials.
   - Never use `innerHTML` in `WebRemoteServer.kt` or `docs/index.html`.
   - Validate external URLs against SSRF (`WebRemoteServer.isSafeExternalStreamUrl`).

---

## Local Development Workflow

```bash
# 1. Clone the repository
git clone https://github.com/gmepar/CurlyPlay.git
cd CurlyPlay

# 2. Run the unified repository integrity validator (Python 3.10+ stdlib only)
python3 scripts/validate_project.py

# 3. Build a debug APK (JDK 17 + Gradle 8.7 + Android SDK 34)
gradle assembleDebug

# 4. If updating channels.json or docs dashboard styling, regenerate docs/index.html
python3 scripts/generate_status_page.py \
  --channels channels.json \
  --version version.json \
  --epg epg.xml.gz \
  --output docs/index.html
```

---

## Pull Request Checklist

Before opening a Pull Request against `main`:

- [ ] `python3 scripts/validate_project.py` passes with **0 errors**.
- [ ] If modifying `WebRemoteServer.kt` or `scripts/generate_status_page.py`, embedded JavaScript passes `node --check`.
- [ ] All new Android XML resources parse cleanly and obey `clipChildren` / `clipToPadding` / `includeFontPadding`.
- [ ] No temporary probe scripts, logs, or signing files are staged in `git status`.
- [ ] Any new user-facing feature or bug fix is summarized clearly in your PR description (and in `CHANGELOG.md` for releases).
