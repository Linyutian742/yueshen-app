# Build guide

## Requirements

| Item | Version |
|---|---|
| JDK | 17 (Temurin recommended) |
| Gradle | 8.9 |
| Android SDK | platform android-35, build-tools 35.0.0 |
| Android Studio | any recent version with AGP 8.7.3 support |

## Build

```bash
gradle assembleDebug
ls app/build/outputs/apk/debug/
```

The APK must contain `classes.dex` and `AndroidManifest.xml`; CI verifies both plus a minimum size.

## Gradle wrapper

`gradle-wrapper.jar` is intentionally not committed (binary file). Generate it locally with:

```bash
gradle wrapper --gradle-version 8.9
```

Android Studio also offers to create it. CI uses the `gradle` command from `gradle/actions/setup-gradle@v4`, so the wrapper is not required there.

## Configuration checks

```bash
python3 scripts/verify_repo.py       # GitHub community standards + official Pages layout
python3 scripts/verify_update.py     # update config consistency
```

Both run as the first steps of `.github/workflows/android.yml`.

## Update source

`app/build.gradle` defines `UPDATE_OWNER`, `UPDATE_REPO`, `UPDATE_BRANCH`, `UPDATE_VERSION`, `UPDATE_VERSION_CODE` and `UPDATE_CF_BASE`. The official website `https://yueshen.dpdns.org` is already the default `UPDATE_CF_BASE` (override with `-PcfBase=`); it is the APP preferred direct source. All other sources (GitHub official + CN mirrors) are still probed.

## Install

Copy the APK to the device and open it. The system install confirmation appears; on first install allow "install unknown apps" for the source app. Nothing is installed silently.

## Troubleshooting

- "Failed to find Platform SDK with path": install `platforms;android-35` and `build-tools;35.0.0`.
- Blank device info fields: run "Me - Low-level self check"; each field reports its own failure reason.
- Root features idle: the app verifies a real `id -u` result, not the presence of a su file.
