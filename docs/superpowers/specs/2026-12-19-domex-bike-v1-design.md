# Domex Bike (v1) — Design Specification

**Date:** 2026-12-19  
**Repository:** `/home/berti/code/domex-bike` (`git@github.com:berti/domex-bike.git`)  
**PoC Reference:** `/home/berti/code/domyos-bike` (tested on a real Domyos E-Seat, `Domyos-Bike-3775`)

---

## 1. Intent and Why

Domex Bike is a modern Android application for controlling a Domyos E-Seat exercise bike over Bluetooth Low Energy (BLE). An earlier proof of concept (`domyos-bike`) proved the ChangYow BLE protocol works on a real bike, but exposed two deal-breakers during real workouts:

1. **Fragile connection:** Connecting often took several attempts and caused the bike's built-in console to go blank for a few seconds.
2. **Poor on-bike ergonomics:** Packing resistance buttons, slider, presets, 7 telemetry tiles, and timer controls onto one portrait-only scrollable screen made the buttons too small to hit reliably while seated and pedaling.

Additionally, real rides rarely mean staring solely at the bike app—the rider wants to pick up their phone to chat or browse the web without losing the bike connection or ride timer, and their partner also rides the bike with different stat preferences.

**v1** focuses on delivering a dependable, console-friendly live riding experience across portrait phones, landscape phones, and tablets, with background connectivity, local emulator testability without Android Studio, and GitHub Actions APK builds. Its internal architecture is intentionally shaped so **v2** (pre-designed and custom terrain-profile workouts with configurable durations) can plug directly into the ride session engine without rewriting BLE or UI plumbing.

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals (v1)
- **Dependable BLE connection:** Connect cleanly to a Domyos E-Seat without blanking the console or requiring repeated manual retries.
- **Multi-bike support (one at a time):** Support connecting to different Domyos bikes without per-bike settings; remember the last connected bike for quick reconnect while keeping bike switching simple.
- **Background continuity:** Keep the BLE connection and active ride session alive when the user switches to another app (chat, browser, etc.) via an Android foreground service with a compact live notification.
- **Console-usable adaptive UI:**
  - **Portrait phone:** Two swipeable pages—Page 1 keeps controls huge (`-`/`+`, resistance slider, current resistance `1–15`, Total Time, and a configurable primary stat widget); Page 2 shows all stats plus Pause/Resume and Reset.
  - **Landscape phone:** Two swipeable pages adapted horizontally so resistance controls remain large on the left with Primary Stat and Total Time stacked on the right, and full stats + session controls on Page 2.
  - **Tablet (portrait or landscape):** Single combined layout showing resistance controls and full stats + session controls at the same time.
- **Configurable primary stat widget:** Defaulting to Cadence (RPM), the user can tap the stat tile on Page 1 to cycle through stats mid-ride and/or pick it in Preferences (synced and persisted).
- **Smart ride timer:** Auto-start when pedaling begins, auto-pause after a short idle period (`0 RPM` for 5 seconds) and auto-resume when pedaling restarts, plus explicit manual Pause/Resume, Reset, and support for the bike console's physical Start/Stop buttons.
- **App-level preferences:** Theme (System / Dark / Light), Language (System / English / Spanish / German), Units (Metric / Imperial), and Primary Stat.
- **Lightweight local & CI workflow:** Build APKs and run unit tests via GitHub Actions; run and test the full app locally on a CLI Android emulator without Android Studio using a built-in simulated bike mode.

### Non-Goals (v1)
- Pre-designed or custom terrain-profile workouts (explicitly deferred to v2).
- Ride history, workout logs, local database storage, or external fitness integrations (Strava, Health Connect, Zwift/FTMS broadcasting).
- Connecting to multiple bikes simultaneously or storing per-bike preferences.
- External Bluetooth heart-rate monitor pairing (heart rate comes from the bike's own telemetry).
- Google Play Store distribution (sideloaded APKs from GitHub Actions).

### Anti-Goals (Failure Conditions)
- Small or crowded resistance buttons that require careful aim while pedaling.
- Dropping the BLE link or losing elapsed time when leaving the app to chat or browse.
- Blanking the bike console or requiring multiple manual connection attempts.
- Requiring Android Studio or slow annotation-processing build steps on a modest laptop.
- Being untestable on a local emulator because real BLE hardware is hardcoded into the UI flow.

---

## 3. Constraints

- **Stack:** Kotlin, Jetpack Compose, Material 3, Material 3 Adaptive (`WindowSizeClass`), Kotlin Coroutines & `StateFlow`, Jetpack Preferences DataStore, Gradle Kotlin DSL.
- **Android SDK & Local Toolchain:**
  - Local machine has OpenJDK 17, Android SDK at `/home/berti/Android/Sdk` with platforms `android-34` and `android-36.1`, build-tools `34.0.0`/`35.0.0`/`36.1.0`, `platform-tools` (`adb`), `emulator`, and system image `android-36.1/google_apis_playstore/x86_64` (no `cmdline-tools` installed).
  - *Proposal (my call):* Set `minSdk = 26`, `compileSdk = 34`, `targetSdk = 34` with AGP 8.7.x and Kotlin 2.0.x (matching the verified PoC and already-installed `android-34` platform so local builds work immediately with JDK 17 and without extra SDK downloads, while running cleanly on Android 14–16 devices and the Android 36.1 emulator).
  - *Proposal (my call):* Use applicationId / namespace `com.domex.bike`.
- **Android Background / Permissions Rules:**
  - BLE permissions: `BLUETOOTH_SCAN` (`neverForLocation`) and `BLUETOOTH_CONNECT` on Android 12+ (API 31+); `BLUETOOTH`, `BLUETOOTH_ADMIN`, and `ACCESS_FINE_LOCATION` on Android 8–11 (API 26–30).
  - Foreground service permissions: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, and `FOREGROUND_SERVICE_SPECIAL_USE` *(my call)* with `android:foregroundServiceType="connectedDevice|specialUse"` and the required `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE` manifest property. Real BLE sessions promote `RideSessionService` using `FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` (once BLE permissions are granted), while `SimulatedBikeClient` (Demo Bike) uses `FOREGROUND_SERVICE_TYPE_SPECIAL_USE` so Demo Bike and its live background notification run permission-free on Android 14+/36.1 emulators without throwing `SecurityException`.
  - Notifications: `POST_NOTIFICATIONS` runtime permission on Android 13+ (API 33+). If declined, the foreground service still runs and maintains the BLE link; the user simply won't see the ongoing notification.
- **Hardware Protocol:** Domyos E-Seat ChangYow BLE protocol (verified in `/home/berti/code/domyos-bike`):
  - Service UUID: `49535343-fe7d-4ae5-8fa9-9fafd205e455`
  - Write Characteristic: `49535343-8841-43f4-a8d4-ecbe34729bb3`
  - Notify Characteristic: `49535343-1e4d-4bd9-ba61-23c647249616`
  - CCCD: `00002902-0000-1000-8000-00805f9b34fb`
  - Resistance levels: integer `1..15`.
  - 20-byte BLE write chunking and 20+6 / 20+7 notification frame reassembly.
- **Laptop Resources:** Modest laptop; avoid Hilt/KSP/KAPT build overhead and do not require Android Studio to launch the emulator or build/install APKs.

---

## 4. Approaches Considered

### Approach A: Single-Module Layered App + Foreground Session Service & Pluggable `BikeClient` *(Selected)*
One `:app` Gradle module organized by clean packages (`protocol`, `ble`, `session`, `prefs`, `ui`) using manual dependency wiring (`AppContainer` in `Application`). A `RideSessionService` foreground service owns the active ride timer, auto-pause state machine, and `BikeClient` connection, with two implementations: `DomyosBleBikeClient` (hardened BLE) and `SimulatedBikeClient` (virtual bike for CLI emulator testing).
- **Trade-offs:** No compile-time Gradle module isolation and manual DI requires modest discipline, in exchange for fast builds on a modest laptop, full local emulator testability, zero Hilt/KSP overhead, and a clean v2 workout hook inside `RideSessionService`.

### Approach B: Multi-Module Architecture + Hilt DI
Separate Gradle modules (`:core-protocol`, `:core-ble`, `:core-session`, `:app`) wired with Hilt + KSP.
- **Trade-offs:** Stronger compile-time module boundaries, but heavier Gradle/KSP build times on a modest laptop and disproportionate boilerplate for a focused v1 app.

### Approach C: Thin Port of the PoC
Move `DomyosBleClient` and `BikeViewModel` from `domyos-bike` with a thin service wrapper and skip `BikeClient` / `SimulatedBikeClient`.
- **Trade-offs:** Fastest initial port, but unusable on a local emulator (no BLE hardware) and leaves BLE/session/UI tightly coupled, making v2 background workouts require a rewrite.

**Decision:** User selected **Approach A** for fast local/CI builds, full CLI emulator testability, reliable background operation, and clean v2 extensibility.

---

## 5. System Architecture

### 5.1 Package Structure (`com.domex.bike`)
- `protocol/` — Pure Kotlin Domyos ChangYow protocol (`DomyosProtocol`, `DomyosPacketAssembler`, `DomyosTelemetry`, `ConsoleButton`, `BleCommand`). Zero Android framework dependencies; thoroughly JVM unit-tested.
- `ble/` — `BikeClient` interface, `ConnectionState`, `ScannedBike`, `DomyosBleBikeClient` (hardened Android BLE), and `SimulatedBikeClient` (demo/emulator bike).
- `session/` — `RideSessionManager` (session state machine, auto-pause, relative distance/calorie deltas, console display sync, v2 `ResistanceController` seam), `RideSessionService` (Android foreground service + live notification), `RideSessionState`.
- `prefs/` — `UserPreferencesRepository` (Jetpack Preferences DataStore) and enums (`ThemeMode`, `AppLanguage`, `UnitSystem`, `PrimaryStat`).
- `ui/` — `RideViewModel`, `SettingsViewModel`, `AppTheme`, adaptive Compose screens (`ConnectScreen`, `RideScreen`, `SettingsSheet/Screen`), and unit formatting helpers.
- `di/` — `AppContainer` instantiated in `DomexBikeApplication` holding singletons (`UserPreferencesRepository`, `RideSessionManager`, `BikeClient` factory).

### 5.2 BLE Protocol & Connection Hardening (`DomyosBleBikeClient`)
The PoC's `DomyosProtocol` packet formats, checksums, 20-byte chunking, 20+6 telemetry parser, `updateDisplay` encoding, and wattage formula (`(10.39 + 1.45 * (resistance - 1)) * exp(0.028 * cadence)`) are preserved.

To address the PoC's multi-attempt failures and bike console blanking:
1. **Clean scan-to-connect handoff:** Stop BLE scanning and wait `200ms` before calling `device.connectGatt(..., TRANSPORT_LE)` so the Android BLE stack is not contending between scan and GATT initiation.
2. **Post-connect settle & priority:** On `STATE_CONNECTED`, request `BluetoothGatt.CONNECTION_PRIORITY_HIGH`, wait `300ms`, then invoke `discoverServices()`.
3. **Post-CCCD settle:** After writing `ENABLE_NOTIFICATION_VALUE` to the CCCD descriptor and receiving `GATT_SUCCESS`, wait `350ms` before starting the ChangYow init sequence so the bike's ChangYow UART-over-BLE bridge finishes stabilizing.
4. **Synchronized command/response handling:**
   - Clear any stale `pendingResponseDeferred` before issuing a new write.
   - Ignore incomplete 20-byte fragments when awaiting command responses; only complete response packets (or non-20-byte acks matching after a write) satisfy the waiter.
   - Use realistic timeouts (`800ms` write callback, `1000ms` response) and `250ms` backoff between retries (max 3 retries per step) instead of rapid-fire 100ms loops that overwhelm and reset the console.
   - Avoid firing `initConsoleStart` repeatedly if valid `0xBC` telemetry is already arriving; confirm at least one `noOp` telemetry exchange succeeds before entering `ConnectionState.Connected`.
5. **Transient GATT error auto-retry & mid-ride auto-reconnect:**
   - **Initial connect retry:** On early `GATT_ERROR` (e.g. status 133/8 during connect/discovery), cleanly close GATT, wait `600ms`, and automatically retry up to 2 times (showing "Connecting (retry 2/3)…" in UI) before transitioning to `ConnectionState.Error` with a manual Retry button.
   - **Mid-ride auto-reconnect:** If an already-connected session drops unexpectedly (e.g. supervision timeout / status 8 or console hiccup), transition to `ConnectionState.Reconnecting(deviceName, attempt, maxAttempts)` instead of dropping immediately to `ConnectScreen`. Keep `RideSessionService` running and attempt bounded background reconnection (e.g. up to ~30 seconds / ~5 attempts with short backoff — *my call*) while pausing the ride timer. If reconnection succeeds, re-run the ChangYow handshake and resume seamlessly; if the window expires or the user cancels/disconnects, treat it as an unrecoverable disconnect, reset session stats, stop the foreground service, and return to `ConnectScreen` with an error banner.
6. **Direct reconnect by MAC address:** Support reconnecting to the remembered last bike directly (`connectByAddress`), falling back cleanly to scanning if the bike isn't immediately reachable or advertising.
7. **Diagnostics:** Keep an in-memory rolling ring buffer (last 100 entries) of BLE events accessible from Settings → Diagnostics (with Clear action), without cluttering the riding top bar.

### 5.3 `BikeClient` Interface & `SimulatedBikeClient`
`BikeClient` abstracts bike discovery, connection, telemetry streaming, resistance requests, and display updates.

`SimulatedBikeClient` provides a realistic virtual Domyos bike directly selectable from the Connect screen ("Demo Bike"):
- Simulates realistic connection & brief initialization (~600ms) so connecting states can be verified.
- Streams telemetry at ~3 Hz (matching the real bike's 300ms poll cycle):
  - Resistance responds to `requestResistance(1..15)` with a slight realistic lag (~300ms).
  - When pedaling is active, simulates steady cadence (~78 RPM with subtle natural jitter), speed and incremental distance derived from cadence & resistance, estimated watts via `DomyosProtocol.estimateWatts`, calories, and realistic heart rate.
  - Exposes simulator controls (accessible in Settings or a subtle simulator bar only when connected to the Demo Bike) to **Pause/Resume simulated pedaling** (drops cadence to `0 RPM` to exercise 5-second auto-pause & auto-resume) and trigger simulated console **Start/Stop** button events.

### 5.4 Foreground Service & Ride Session Engine
`RideSessionManager` (singleton in `AppContainer`, driven by `RideSessionService` while active) owns:
- **Active `BikeClient`** (either `DomyosBleBikeClient` or `SimulatedBikeClient`).
- **Session Timer, Auto-Pause & Disconnect Lifecycle (`TimerStatus`):**
  - `Idle`: `elapsedSeconds == 0`. Transitions to `Running` when `cadenceRpm > 0`, user taps Start, or bike emits `ConsoleButton.START`.
  - `Running`: increments `elapsedSeconds` every 1 second.
    - If `cadenceRpm == 0` continuously for **5 seconds** *(my call: 5s default)*, transitions to `AutoPaused`.
    - If user taps Pause or bike emits `ConsoleButton.STOP`, transitions to `ManualPaused`.
    - If BLE drops unexpectedly (`ConnectionState.Reconnecting`), timer pauses automatically (preserving `elapsedSeconds`, session distance, and session calories) and resumes once reconnected and pedaling (or remains `ManualPaused` if it was manually paused).
  - `AutoPaused`: transitions immediately back to `Running` when `cadenceRpm > 0`, user taps Resume, or bike emits `ConsoleButton.START`.
  - `ManualPaused`: stays paused even if pedals move slightly; transitions to `Running` only when user taps Resume or bike emits `ConsoleButton.START`.
  - `Reset` / **Manual Disconnect** / **Switch Bike** / **Unrecoverable Disconnect**: resets `elapsedSeconds = 0`, zeroes accumulated session distance and calories, clears baselines, and returns timer state to `Idle`. (Manual Disconnect and Switch Bike always start the next session fresh at zero; history/cumulative totals are out of scope for v1 and belong in a separate part of the app later.)
- **Session-Relative Distance & Calories (with Reconnect Preservation):** Because the Domyos console reports cumulative distance and calories since the bike woke up, `RideSessionManager` tracks `accumulatedDistanceKm` / `accumulatedCalories` plus a per-connection baseline. During a normal ride or after **Reset**, session totals are derived relative to the baseline; if an automatic mid-ride reconnect occurs, pre-drop accumulated totals are frozen and the new post-reconnect bike readings are re-anchored additively so neither console resets nor reconnects wipe or spike session totals.
- **Target vs. Reported Resistance:** Keeps optimistic `targetResistance` for ~1.5s after user `-`/`+`/slider input (preventing slider jump-back while the bike motor catches up), then syncs with bike-reported resistance.
- **Console Display Sync:** Continues sending `updateDisplay` every ~1.2s with the session's elapsed time, speed, HR, cadence, and session calories (always in km/h as expected by the ChangYow protocol).
- **v2 Workout Seam:** `RideSessionManager` isolates manual resistance commands behind an internal `ResistanceSource` / controller boundary (`Manual` in v1; `WorkoutProfile` in v2 observing `elapsedSeconds` while `TimerStatus == Running` and driving `requestResistance` in the background).

**`RideSessionService` (Foreground Service):**
- Started via `startForegroundService` when initiating a bike connection; promotes to foreground with `ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` for `DomyosBleBikeClient` or `ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE` for `SimulatedBikeClient` (using a low-importance ongoing notification channel).
- Notification displays: Bike name, status (`Riding` / `Auto-paused` / `Paused` / `Reconnecting…` / `Connecting`), elapsed time, configurable primary stat (or RPM), and current resistance level (`Lvl 8/15`).
- Notification actions: Tapping opens `MainActivity` (`FLAG_ACTIVITY_SINGLE_TOP`); includes a **Disconnect** action button to stop the session directly from the notification shade.
- Stops foreground, resets session stats, and terminates cleanly on manual Disconnect, Switch Bike, or unrecoverable disconnect (after the mid-ride auto-reconnect window expires).

---

## 6. User Interface & Experience

### 6.1 Navigation & Lifecycle
- **No orientation lock:** `MainActivity` allows portrait and landscape on both phones and tablets.
- **Keep screen awake:** `FLAG_KEEP_SCREEN_ON` is enabled only while `MainActivity` is in the foreground and connected to a bike; releasing the app to the background lets the screen sleep normally while the foreground service keeps the ride alive.
- **Top-level states:**
  1. **Connect Screen** (when `Disconnected`, `Scanning`, or `Error`):
     - Inline permission card if BLE permissions are missing (explaining why they are needed; requesting `POST_NOTIFICATIONS` alongside or right before connecting on Android 13+).
     - **Last Bike Quick-Reconnect Card** (if a previous bike was saved): shows bike name/address and a large **Connect** button.
     - **Scan for Domyos Bikes** button + list of discovered bikes (name, address, signal strength) — tapping connects and saves as last bike.
     - **Demo Bike (Simulated)** secondary card/button for emulator testing without real BLE hardware.
     - Settings gear icon in top bar.
  2. **Connecting / Initializing View** (when `Connecting` or `Initializing`):
     - Clear progress indicator, bike name, phase text ("Connecting…", "Initializing console…", retry count if retrying), and a **Cancel** button.
  3. **Riding Screen** (when `Connected` or `Reconnecting`):
     - Compact top app bar: green status dot + bike name (or amber pulsing dot + `Reconnecting…` banner when `Reconnecting`, with resistance controls temporarily disabled until the link returns), `AUTO-PAUSED` or `PAUSED` pill when paused, **Settings** icon, and **Disconnect** (or overflow with Switch Bike / Disconnect).
     - Adaptive layout driven by Material 3 `WindowSizeClass` (both width and height):
       - **Portrait Phone** (`width < 600dp`):
         - `HorizontalPager` (2 pages) with pager dots at bottom.
         - **Page 1 (Ride):** Top row with two large equal cards: **Primary Stat** (tappable to cycle through Cadence, Speed, Distance, Calories, Heart Rate, Est. Power, with a subtle cycle indicator) and **Total Time**. Lower ~65% is the **Resistance Card**: giant level readout (`1–15`, with subtle `Bike: X → Y` hint while motor adjusts), two huge side-by-side `-` and `+` buttons (minimum `80dp` height), and a chunky step slider (`1..15`).
         - **Page 2 (Full Stats & Session):** 2-column grid displaying Time, Cadence, Speed, Distance, Calories, Est. Power, and Heart Rate (spanning full width or balanced grid), plus **Pause / Resume** and **Reset** buttons at the bottom. (Reset uses a confirmation dialog if `elapsedSeconds > 0` to prevent accidental wipes — *my call*.)
       - **Landscape Phone** (`width >= 600dp` and `height < 480dp`):
         - `HorizontalPager` (2 pages) with compact top bar and pager dots.
         - **Page 1 (Ride):** Two columns—Left (~58%): Resistance Card (`-` button | giant number | `+` button in a row, chunky slider below); Right (~42%): Primary Stat (tappable) and Total Time stacked vertically.
         - **Page 2 (Full Stats & Session):** 4x2 grid containing all 7 metrics plus the Pause/Resume and Reset buttons in the 8th slot.
       - **Tablet** (`width >= 600dp` and `height >= 480dp`):
         - Single combined screen (no pager needed): Left pane (~45%) shows the full Resistance Card (`1–15`, giant `-`/`+`, chunky slider); Right pane (~55%) shows highlighted Primary Stat & Total Time cards at top, remaining metrics grid in the middle, and Pause/Resume + Reset at the bottom. (In portrait tablet orientation where height is tall, stack Resistance Card cleanly above or keep side-by-side based on aspect ratio so touch targets remain oversized.)

### 6.2 Settings & Preferences
Accessible via the Settings icon from both the Connect screen and Riding screen (never disconnects the bike):
- **Theme:** System Default / Dark / Light.
- **Language:** System Default / English (`en`) / Español (`es`) / Deutsch (`de`), powered by Android string resources (`values/`, `values-es/`, `values-de/`) and `AppCompatDelegate.setApplicationLocales` (with `androidx.appcompat` / Android 13+ per-app locale support and `android:localeConfig`).
- **Units:** Metric (`km/h`, `km`) / Imperial (`mph`, `mi`). Converts speed (`* 0.621371`) and distance (`* 0.621371`) at display time only; protocol telemetry remains metric internally.
- **Primary Ride Stat:** Cadence (RPM) *(default)*, Speed, Distance, Calories, Heart Rate, Estimated Power. Synced bidirectionally with tapping the Primary Stat card on the Riding screen.
- **Diagnostics:** Expandable/toggleable BLE debug log viewer + Clear button; when connected to Demo Bike, includes a Pedaling On/Off toggle and Start/Stop console button trigger for testing auto-pause and console events.

---

## 7. Build, CI/CD, and Local Emulator Workflow

### 7.1 GitHub Actions (`.github/workflows/android-ci.yml`)
- **Triggers:** `push` to `main`, `pull_request`, `workflow_dispatch`, and git tags matching `v*`.
- **Jobs:**
  - Setup JDK 17 (`temurin`) and Gradle caching.
  - Run `./gradlew testDebugUnitTest` (protocol, session/auto-pause, unit conversion, simulator tests).
  - Run `./gradlew assembleDebug` and upload `domex-bike-debug.apk` as a workflow artifact.
  - If signing secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) are present in repo secrets, decode the keystore, run `./gradlew assembleRelease`, and upload `domex-bike-release.apk` (attaching to a GitHub Release automatically on `v*` tags). Otherwise, release signing step is skipped gracefully so CI works out of the box with zero secret setup.

### 7.2 Local CLI Emulator Workflow (No Android Studio)
- Provide a small helper script (e.g. `scripts/emulator.sh`) using `/home/berti/Android/Sdk` (respecting `ANDROID_HOME`/`ANDROID_SDK_ROOT` with fallback to `~/Android/Sdk`):
  - Bootstraps two lightweight AVD directories in `~/.android/avd/` (`domex-phone` and `domex-tablet`) referencing the already-installed `system-images/android-36.1/google_apis_playstore/x86_64` image (so `avdmanager`/`cmdline-tools` is not even required).
  - Launches `$ANDROID_SDK/emulator/emulator -avd <name> -no-audio -no-boot-anim -gpu auto` directly from the terminal.
  - Supports installing and launching via `./gradlew installDebug && adb shell am start -n com.domex.bike/.MainActivity`.
- Add `.superpowers/` to `.gitignore` during implementation so brainstorm files stay untracked.

---

## 8. Testing Strategy

- **JVM Unit Tests (`app/src/test`):**
  - `DomyosProtocolTest`: checksums, 10-step init packets, 20-byte chunking, resistance clamping (`1..15`), 20+6 telemetry reassembly & parsing, startup `0xFFFF` calories / `0` resistance handling, wattage estimation, bike name filtering.
  - `RideSessionManagerTest`: auto-start on cadence > 0, 5-second idle auto-pause & auto-resume, manual pause stickiness, Reset zeroing elapsed time + distance/calorie baselines, mid-ride `Reconnecting` preserving session totals and re-anchoring baselines additively on reconnect, manual/unrecoverable disconnect resetting session totals to zero, console `START`/`STOP` button handling, optimistic resistance sync window.
  - `UnitFormatterTest`: metric/imperial conversion accuracy and duration formatting.
  - `SimulatedBikeClientTest`: connect/disconnect lifecycle, resistance updates, pedaling toggle behavior.
- **Local Emulator Verification:**
  - Run on `domex-phone` (portrait & landscape) and `domex-tablet` using Demo Bike to verify layouts, swipe paging, tap-to-cycle stat widget, 5s auto-pause, background foreground notification while switching to Chrome/Messages, and live theme/language/unit switching.
- **Real Bike Verification:**
  - Sideload APK from local build or GitHub Actions onto physical phone/tablet and test connection stability (no console blanking, first-try connect), resistance `-`/`+`/slider response, console display sync, and background persistence.

---

## 9. Left to the Builder

- Exact Material 3 dark and light color palettes (building on the PoC's dark slate/sky-blue feel for dark mode and a crisp high-contrast light counterpart).
- Exact typography sizing, card corner radii, padding, and subtle transition animations (so long as resistance buttons remain oversized and easy to tap while pedaling).
- Exact Gradle dependency versions (latest stable Compose BOM, Material 3, DataStore, Lifecycle, AppCompat compatible with AGP 8.7.x / compileSdk 34 / JDK 17).
- Adaptive launcher icon design.
- Choosing between `Navigation Compose` vs. lightweight state-driven routing for the 3 simple screens (Connect, Ride, Settings).
- Exact notification icon and compact layout formatting.
