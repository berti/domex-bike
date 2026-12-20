# Domex Bike

Android companion app for **Domyos E-Seat** Bluetooth Low Energy (BLE) exercise bikes, built with Kotlin and Jetpack Compose (minSdk 26, targetSdk/compileSdk 34).

## Features

- **BLE Bike Connection & Auto-Reconnect:** Scans for Domyos bikes (`DomyosBleBikeClient`), remembers the last connected bike, and reconnects automatically on unexpected drops.
- **Demo Bike Mode:** Built-in simulated bike (`SimulatedBikeClient`) with pedaling toggle, console start/stop simulation, and simulated connection-drop controls in Settings for offline and emulator testing.
- **Live Ride Telemetry & Resistance Control:** Tracks cadence (RPM), speed, distance, calories, heart rate, estimated power, and elapsed time (`RideSessionManager`) with resistance stepping (`1–15`).
- **Foreground Ride Session:** Keeps the connection and live ride notification active in the background via `RideSessionService`.
- **Adaptive Layouts:** Dedicated phone portrait (paged Ride/Stats), phone landscape, and tablet split-pane layouts.
- **Customization & Localization:** System/Dark/Light themes, Metric/Imperial units, selectable primary ride stat, BLE debug log viewer, and English, Spanish (`es`), and German (`de`) translations.

## Building Locally

Requires **JDK 17** and the Android SDK (configured via `ANDROID_HOME` / `ANDROID_SDK_ROOT` or `local.properties`).

```bash
# Run unit tests and build debug APK
./gradlew testDebugUnitTest assembleDebug
```

If your default `java` on `PATH` is a JRE without `javac` and `JAVA_HOME` is unset (for example when Android Studio's JetBrains Runtime is installed at `/opt/android-studio/jbr`), pass `org.gradle.java.home`:

```bash
./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr testDebugUnitTest assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Running Emulators from the CLI

`scripts/emulator.sh` bootstraps lightweight AVD configs in `~/.android/avd` using the local Android SDK (`$ANDROID_HOME`, `$ANDROID_SDK_ROOT`, or `$HOME/Android/Sdk`) without needing `avdmanager` or Android Studio:

```bash
# Launch a phone emulator (domex-phone: 1080x2400, 420dpi)
./scripts/emulator.sh phone

# Or launch a tablet emulator (domex-tablet: 2560x1600, 320dpi)
./scripts/emulator.sh tablet

# In another terminal, build/install the debug APK and launch the app
./scripts/emulator.sh install

# List configured AVDs and connected ADB devices
./scripts/emulator.sh list
```

`scripts/emulator.sh install` automatically falls back to `-Dorg.gradle.java.home=/opt/android-studio/jbr` when `javac` is not on `PATH` and `JAVA_HOME` is unset. Once the app opens on the emulator, tap **Start Demo Ride** to exercise the full UI without physical BLE hardware.

## Release Signing & GitHub Actions CI

`.github/workflows/android-ci.yml` runs on pushes to `main`, `v*` tags, pull requests, and `workflow_dispatch`:

- Always runs `./gradlew testDebugUnitTest assembleDebug` and uploads `domex-bike-debug-apk`.
- When release signing secrets are configured, decodes the keystore, builds a signed release APK (`./gradlew assembleRelease`), uploads `domex-bike-release-apk`, and creates a GitHub Release on `vMAJOR.MINOR.PATCH` tags (automatically deriving `versionName`, `versionCode = major * 10000 + minor * 100 + patch`, and naming the asset `domex-bike-vMAJOR.MINOR.PATCH.apk`).

### Creating a Release

```bash
git tag v0.1.0
git push origin v0.1.0
```

### Local Signed Release Build

Set these environment variables before running `./gradlew assembleRelease` (when omitted, `app/build.gradle.kts` falls back to an unsigned release build):

```bash
export DOMEX_KEYSTORE_PATH=/path/to/release.jks
export DOMEX_KEYSTORE_PASSWORD=...
export DOMEX_KEY_ALIAS=...
export DOMEX_KEY_PASSWORD=...
./gradlew assembleRelease
```

### GitHub Actions Repository Secrets

To enable signed release APKs and tagged GitHub Releases in CI, configure all four repository secrets:

- `KEYSTORE_BASE64` — base64-encoded `.jks`/`.keystore` file (e.g. `base64 -w 0 release.jks`)
- `KEYSTORE_PASSWORD` — keystore password
- `KEY_ALIAS` — signing key alias
- `KEY_PASSWORD` — key password
