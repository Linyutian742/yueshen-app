# YueShen Kernel

[![Android CI](https://github.com/Linyutian742/yueshen-app/actions/workflows/android.yml/badge.svg)](https://github.com/Linyutian742/yueshen-app/actions/workflows/android.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-green.svg)

A fully local, zero-third-party-dependency native Android security tool. The UI is rendered from local HTML/CSS/JS assets and every capability is bridged to native Android APIs. No AndroidX, no Kotlin, no analytics or network SDK.

**SPDX-License-Identifier: MIT**

## Quick start

```bash
git clone https://github.com/Linyutian742/yueshen-app.git
cd yueshen-app
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio and click Run. Requirements: JDK 17, Gradle 8.9, Android SDK 35 (platform + build-tools 35.0.0). `gradle/wrapper/gradle-wrapper.properties` pins Gradle 8.9; the wrapper JAR is intentionally not committed, so run `gradle wrapper --gradle-version 8.9` if you want `./gradlew`.

## Features

- **Virus scan / SH script check**: scans sh scripts on the device and raises a dialog on dangerous commands (`rm`, `dd`, formatting, remounting system partitions). Checks only, never executes.
- **Downloadable clean rules**: category, whitelist, per-item confirmation; rules ship as `update/clean-rules.json` and can be updated without a new release.
- **Safe House**: foreground service, shake-to-brake emergency mode for screen-locking malware, script guard with allow/block dialog, accessibility-based ad skipping and prompt blocking.
- **Anti-ransomware**: triggers on a burst of file modifications.
- **Read-only system snapshots**: on every Safe House entry, records kernel/baseband and other critical readings as a comparison baseline. **Never writes back** to boot / baseband / dynamic partitions.
- **Private vault**: system Keystore encryption, all data on-device.
- **Real readings**: per-field fault isolation for memory, CPU, resolution, battery, model; nearby WiFi scan with encryption grading; low-level self check under "Me - Low-level self check".
- **Update pipeline**: check on launch, hourly in background, full probe of GitHub official + every CN mirror, fastest usable source wins, SHA-256 check, system install confirmation (never silent).

## Root

On an authorized device the app really runs `id -u` through `SuShell` (5s / 10s / 30s timeouts, merged stderr, forced process cleanup) instead of guessing from su file paths. All commands are read-only: no privilege escalation, no writes to /system, no partition changes. `Diagnostics` lists su output, Root grant, device readings, permissions and the encoding chain with real results.

## Repository layout

```
app/                     Android app module
  src/main/assets/       local UI (index.html, style.css, icons.js, app.js, logic.js)
  src/main/java/         native Java capabilities (30 classes)
  src/main/res/          icons, colors, strings, themes
update/                  update.json manifest + clean-rules.json
docs/                    BUILD.md, CLOUDFLARE.md
scripts/                 verify_repo.py, verify_update.py
.github/                 Issue Forms, PR template, Dependabot, android.yml
```

## Update configuration

`app/build.gradle` holds five `buildConfigField` values:

```groovy
buildConfigField 'String', 'UPDATE_OWNER',   '"Linyutian742"'
buildConfigField 'String', 'UPDATE_REPO',    '"yueshen-app"'
buildConfigField 'String', 'UPDATE_BRANCH',  '"main"'
buildConfigField 'String', 'UPDATE_VERSION', '"1.0.0"'
```

`UPDATE_CF_BASE` defaults to the official website `https://yueshen.dpdns.org` (override with `-PcfBase=` / `CF_R2_PUBLIC_BASE`) and is the APP first direct source. The APP reads `https://raw.githubusercontent.com/Linyutian742/yueshen-app/main/update/update.json` (or the Cloudflare mirror) and compares `version` / `versionCode` with the version compiled into the APK.

`update/update.json` is the server-side manifest (`version`, `versionCode`, `apk`, `sha256`, `changelog`, `publishedAt`, `mirrors`). `update/clean-rules.json` is the downloadable clean rules. Both must be pushed to `main`.

Run `python3 scripts/verify_update.py` to check version order, repo owner, release tag, branch, mirror format and Release asset name consistency.

## CI, Release and Cloudflare

**The website is a separate package/repo.** This repo only builds the app and publishes the Release; Cloudflare Pages connects to the website repo to pull and deploy the pages.

`.github/workflows/android.yml` chains two jobs:

1. `verify-and-build`: repo + update config checks, JDK 17, Gradle 8.9, explicit `platforms;android-35` + `build-tools;35.0.0`, `gradle assembleDebug`, artifact sanity check (classes.dex + AndroidManifest.xml), upload `yueshen-kernel-debug` artifact.
2. `publish-release` (on `v*` tags): uses the built-in `GITHUB_TOKEN` with job-level `contents: write` to create the Release and upload `yueshen-kernel-<tag>.apk`, then calls the mirror `/api/sync` for an immediate pull. No PAT, no manual web publishing.
The website package contains a Cron Worker that calls `/api/sync` every 30 minutes as a fallback. See that package's `deploy-guide.md` (Chinese default, English toggle) for the official Cloudflare deployment format.

> Public site and operations views are separated: `/` is the product website, `console.html` is the gated sync console with no link from the public site; without `CONSOLE_KEY` it returns 404. APP data endpoints `/update.json` and `/download/` are always public.

## Where the APK comes from

The repository is source only; `.gitignore` excludes `*.apk`. Get the APK from:

1. **Actions artifacts**: `yueshen-kernel-debug` -> `app-debug.apk`.
2. **Local build**: Android Studio Run, or `gradle assembleDebug` -> `app/build/outputs/apk/debug/`.
3. **Releases assets (automatic)**: push a `v*` tag and `publish-release` uploads `yueshen-kernel-<tag>.apk`. This is the public download page and the source the Cloudflare mirror pulls from.

## Community standards

[CONTRIBUTING.md](CONTRIBUTING.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), [SECURITY.md](SECURITY.md), [CHANGELOG.md](CHANGELOG.md), Issue Forms, PR template and Dependabot v2 follow GitHub Docs conventions. `.gitattributes` normalizes LF and marks PNG/JAR binary; `.gitignore` excludes build outputs, signing material and local batch tools.

## Honest boundaries

A normal app cannot do kernel-level interception. "Block execution" is best-effort process termination plus guidance to revoke permissions. Snapshots are read-only; changes are reported with a backup location, never written back. Update downloads always end at the system install confirmation page, with SHA-256 verification. All data stays on-device; there are no network requests except update checks and an ICMP latency probe.

## License

[MIT](LICENSE) (`SPDX-License-Identifier: MIT`), matching the remote repo, `Copyright (c) 2026 Linyutian742`.
