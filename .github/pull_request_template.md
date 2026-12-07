## Summary

<!-- Briefly describe what this PR changes and why. -->

## Type of Change

- [ ] Bug fix (non-breaking change that fixes an issue)
- [ ] New feature (non-breaking change that adds functionality)
- [ ] Playlist / EPG / Automation update
- [ ] Documentation / Governance / CI improvement

## Validation & Engineering Checklist

- [ ] Ran `python3 scripts/validate_project.py` with **0 errors**
- [ ] Verified zero `.jks` / `.keystore` / `.p12` / plaintext credentials are included
- [ ] Strictly Kotlin + XML Views (no Jetpack Compose, Glide, Coil, Retrofit, or Lottie)
- [ ] 1 GB RAM / 60fps safeguards preserved (`SafeLinearLayoutManager`, `itemAnimator = null`, `clipChildren="true"`, `clipToPadding="true"`, zero allocations in `onBindViewHolder`)
- [ ] Embedded JS in `WebRemoteServer.kt` / `docs/index.html` checked with `node --check` (if touched)
- [ ] Tested on Android TV hardware or verified with local build (`gradle assembleDebug`)
