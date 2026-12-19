# Domex Bike (v1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the v1 Domex Bike Android app for controlling a Domyos E-Seat exercise bike over BLE with reliable background operation, adaptive portrait/landscape phone and tablet Compose UI, multi-language/unit preferences, a simulated Demo Bike for local CLI emulator testing, and GitHub Actions APK builds.

**Architecture:** Single-module (`:app`) Kotlin + Jetpack Compose app organized into `protocol`, `ble`, `session`, `prefs`, `di`, and `ui` packages with lightweight manual DI (`AppContainer`). A foreground `RideSessionService` drives `RideSessionManager` (timer, 5-second auto-pause, session-relative distance/calories, mid-ride auto-reconnect, and a v2 workout resistance hook) over a pluggable `BikeClient` interface (`DomyosBleBikeClient` for hardware, `SimulatedBikeClient` for local emulator testing).

**Tech Stack:** Kotlin 2.0.21, AGP 8.7.3, Gradle 8.13, JDK 17, Jetpack Compose BOM 2024.10.01, Material 3 + `material3-window-size-class`, AppCompat 1.7.0 (per-app locales), Jetpack Preferences DataStore 1.1.1, Kotlin Coroutines & `StateFlow` 1.9.0, JUnit 4 + `kotlinx-coroutines-test`.

**Spec:** `docs/superpowers/specs/2026-12-19-domex-bike-v1-design.md`

## Global Constraints

- Application ID and namespace: `com.domex.bike`.
- Android SDK levels: `minSdk = 26`, `compileSdk = 34`, `targetSdk = 34`; Java/Kotlin JVM target `17`; no Hilt/KSP/KAPT annotation processors.
- ChangYow BLE UUIDs: Service `49535343-fe7d-4ae5-8fa9-9fafd205e455`, Write `49535343-8841-43f4-a8d4-ecbe34729bb3`, Notify `49535343-1e4d-4bd9-ba61-23c647249616`, CCCD `00002902-0000-1000-8000-00805f9b34fb`; resistance range `1..15`; 20-byte BLE write chunking; 20+6 telemetry / 20+7 display reassembly.
- Foreground service manifest: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `android:foregroundServiceType="connectedDevice|specialUse"` with `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`; BLE rides use `FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE`, Demo Bike uses `FOREGROUND_SERVICE_TYPE_SPECIAL_USE`.
- BLE runtime permissions: `BLUETOOTH_SCAN` (`neverForLocation`) + `BLUETOOTH_CONNECT` on API 31+; `BLUETOOTH` + `BLUETOOTH_ADMIN` + `ACCESS_FINE_LOCATION` on API 26–30; `POST_NOTIFICATIONS` on API 33+ (optional—denial must not block riding).
- Adaptive layout breakpoints: Portrait phone (`width < 600dp` / `Compact` width) -> 2 swipeable pages; Landscape phone (`width >= 600dp` and `height < 480dp` / `Compact` height) -> 2 swipeable pages side-by-side; Tablet (`width >= 600dp` and `height >= 480dp`) -> single combined view. No orientation lock on `MainActivity`.
- Keep screen awake (`FLAG_KEEP_SCREEN_ON`) only while `MainActivity` is in the foreground and connected/reconnecting.
- Supported languages: System default, English (`en`), Spanish (`es`), German (`de`). Supported units: Metric (`km/h`, `km`) and Imperial (`mph`, `mi`; factor `0.621371`). Supported themes: System, Dark, Light.
- Session rules: auto-start on `cadenceRpm > 0`, auto-pause after 5 continuous seconds at `0 RPM`, auto-resume on `cadenceRpm > 0`, manual pause stays paused until resumed or `ConsoleButton.START`, mid-ride drops enter `Reconnecting` (~30s / 5 attempts) preserving session totals, manual Disconnect / Switch Bike / Reset / unrecoverable disconnect reset session totals to zero.

## Review Focus

1. **Held console button byte across repeated 300ms frames:** Domyos telemetry repeats `0x06` (`START`) or `0x07` (`STOP`) while a physical button is held; acting on every frame would rapidly flip Pause/Resume instead of firing once per press edge. *(Pinned in Task 5: `RideSessionManagerTest.consoleButton_heldAcrossFrames_triggersOnlyOnPressEdge`)*
2. **Hardware distance/calorie reset mid-ride or across auto-reconnect:** When the bike console resets or reconnects after a drop, reported cumulative distance/calories can fall below the captured baseline; naive subtraction produces negative values or wipes progress. *(Pinned in Task 5: `RideSessionManagerTest.reconnectAndConsoleReset_preservesAccumulatedTotalsWithoutNegatives`)*
3. **Rapid `-`/`+` taps or slider drags while bike motor lags:** Stale bike telemetry arriving within 1.5s of user input must not snap `targetResistance` backward, and out-of-range inputs must stay clamped to `1..15`. *(Pinned in Task 5: `RideSessionManagerTest.rapidResistanceChanges_holdTargetDuringOptimisticWindowAndClamp`)*
4. **Stale BLE tail or dropped fragment during ChangYow handshake:** An unsolicited notification fragment arriving before a command write, or a missing second fragment, must not falsely acknowledge a handshake step or corrupt subsequent packet assembly. *(Pinned in Task 1: `DomyosProtocolTest.packetAssembler_recoversFromDroppedTailAndCorruptedHeader` and Task 4: `BleResponseMatcherTest.staleNotificationBeforeWrite_doesNotSatisfyNewCommand`)*
5. **Landscape phone misclassified as tablet:** Checking width alone puts a rotated phone (wide width, compact height) into the cramped tablet view instead of the 2-page landscape phone layout. *(Pinned in Task 8: `RideLayoutModeTest.wideButCompactHeight_resolvesToLandscapePhone`)*

## File Structure

- Root build & tooling:
  - `.gitignore` (modify: add `.superpowers/`)
  - `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradlew`, `gradlew.bat`, `gradle/wrapper/*`
  - `app/build.gradle.kts`, `app/proguard-rules.pro`
  - `.github/workflows/android-ci.yml`, `scripts/emulator.sh`, `README.md`
- `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/locales_config.xml`, `app/src/main/res/values/themes.xml`, `app/src/main/res/values{,-es,-de}/strings.xml`, `app/src/main/res/drawable/ic_launcher_*.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- `app/src/main/java/com/domex/bike/`:
  - `protocol/DomyosProtocol.kt` — ChangYow UUIDs, packets, checksums, chunking, telemetry parsing, wattage formula, `DomyosPacketAssembler`
  - `prefs/UserPreferences.kt` — `ThemeMode`, `AppLanguage`, `UnitSystem`, `PrimaryStat`, `LastBike`, `UserPreferences`
  - `prefs/UserPreferencesRepository.kt` — DataStore-backed persistence flow and setters
  - `ble/BikeClient.kt` — `BikeClient` interface, `BikeTransportType`, `ConnectionState`, `ScannedBike`
  - `ble/SimulatedBikeClient.kt` — Virtual bike for emulator testing (pedaling toggle, simulated console buttons, simulated drop)
  - `ble/DomyosBleConfig.kt` — BLE settle delays, timeouts, and retry/reconnect constants
  - `ble/BleResponseMatcher.kt` — Pure Kotlin command/response correlation avoiding stale-chunk acks
  - `ble/DomyosBleBikeClient.kt` — Hardened Android BLE implementation with auto-retry and mid-ride auto-reconnect
  - `session/ResistanceController.kt` — `ResistanceSource` (`Manual`) and v2 workout controller seam
  - `session/RideSessionState.kt` — `TimerStatus` and `RideSessionState`
  - `session/RideSessionManager.kt` — Session timer, 5s auto-pause, baseline math, display sync, client lifecycle
  - `session/RideNotificationBuilder.kt` — Notification channel, formatting helpers, ongoing notification builder
  - `session/RideSessionService.kt` — Foreground service (`connectedDevice|specialUse`) + live notification updates
  - `di/AppContainer.kt`, `DomexBikeApplication.kt` — Manual dependency container and `Application` class
  - `ui/format/UnitFormatter.kt` — Metric/Imperial formatting, duration formatting, `PrimaryStat` value/label/cycling
  - `ui/theme/Theme.kt` — Dark slate/sky & high-contrast light Material 3 themes
  - `ui/RideViewModel.kt` — Screen state coordinator and user actions
  - `ui/components/PermissionHelper.kt` — API-aware BLE and notification permission utilities
  - `ui/connect/ConnectScreen.kt` — Permissions, Last Bike quick-reconnect, Scanner, Demo Bike, Connecting view
  - `ui/ride/RideLayoutMode.kt` — `WindowSizeClass` -> `PortraitPhone` / `LandscapePhone` / `Tablet`
  - `ui/ride/ResistanceControlCard.kt` — Oversized `-`/`+`, giant resistance readout, chunky step slider
  - `ui/ride/RideMetricsComponents.kt` — Tappable `PrimaryStatCard`, `TimeStatCard`, `FullStatsGrid`, `SessionControlsRow`
  - `ui/ride/RideScreen.kt` — Adaptive riding screen (`HorizontalPager` for phone portrait/landscape, two-pane for tablet)
  - `ui/settings/SettingsScreen.kt` — Theme, Language, Units, Primary Stat, BLE Diagnostics & Demo Bike controls
  - `MainActivity.kt` — `AppCompatActivity`, `FLAG_KEEP_SCREEN_ON`, `WindowSizeClass`, screen routing
- `app/src/test/java/com/domex/bike/`:
  - `protocol/DomyosProtocolTest.kt`
  - `ui/format/UnitFormatterTest.kt`
  - `prefs/UserPreferencesRepositoryTest.kt`
  - `ble/SimulatedBikeClientTest.kt`
  - `ble/BleResponseMatcherTest.kt`
  - `session/RideSessionManagerTest.kt`
  - `session/RideNotificationFormatterTest.kt`
  - `ui/RideViewModelTest.kt`
  - `ui/ride/RideLayoutModeTest.kt`

---

### Task 1: Project Scaffold, Gradle Wrapper, and Domyos Protocol

**Files:**
- Modify: `.gitignore`
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.properties`, `gradle/wrapper/gradle-wrapper.jar`
- Create: `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/themes.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/res/xml/locales_config.xml`, `app/src/main/java/com/domex/bike/MainActivity.kt`
- Create: `app/src/main/java/com/domex/bike/protocol/DomyosProtocol.kt`
- Test: `app/src/test/java/com/domex/bike/protocol/DomyosProtocolTest.kt`

**Interfaces:**
- Consumes: PoC protocol reference `/home/berti/code/domyos-bike/app/src/main/java/com/domyos/bike/protocol/DomyosProtocol.kt` and Gradle wrapper `/home/berti/code/domyos-bike/gradlew*`, `gradle/wrapper/*`.
- Produces:
  - `enum class ConsoleButton { START, STOP }`
  - `data class DomyosTelemetry(val speedKmh: Double = 0.0, val cadenceRpm: Int = 0, val resistance: Int = DomyosProtocol.MIN_RESISTANCE, val calories: Int = 0, val distanceKm: Double = 0.0, val heartRateBpm: Int = 0, val estimatedWatts: Int = 0, val consoleButton: ConsoleButton? = null, val lastUpdatedMillis: Long = 0L)`
  - `data class BleCommand(val chunks: List<ByteArray>, val label: String, val waitForResponse: Boolean = true)`
  - `object DomyosProtocol` with `SERVICE_UUID`, `WRITE_CHAR_UUID`, `NOTIFY_CHAR_UUID`, `CCCD_UUID`, `MIN_RESISTANCE = 1`, `MAX_RESISTANCE = 15`, `BLE_CHUNK_SIZE = 20`, `isDomyosBikeName(name: String?): Boolean`, `checksum(bytes: ByteArray, length: Int = bytes.size - 1): Byte`, `splitChunks(packet: ByteArray, chunkSize: Int = BLE_CHUNK_SIZE): List<ByteArray>`, `initSequenceChangYow(): List<BleCommand>`, `noOpCommand(): BleCommand`, `forceResistancePacket(level: Int): ByteArray`, `forceResistanceCommand(level: Int): BleCommand`, `updateDisplayPacket(elapsedSeconds: Int, speedKmh: Double, heartRateBpm: Int, cadenceRpm: Int, calories: Int): ByteArray`, `updateDisplayCommand(...): BleCommand`, `parseTelemetry(packet: ByteArray, nowMillis: Long = System.currentTimeMillis()): DomyosTelemetry?`, `estimateWatts(resistance: Int, cadenceRpm: Int): Int`, `ByteArray.toHexString(): String`
  - `class DomyosPacketAssembler` with `val hasIncompletePacket: Boolean`, `fun reset()`, `fun onNotification(chunk: ByteArray): ByteArray?`

- [ ] **Step 1: Scaffold Gradle project, wrapper, `.gitignore`, and minimal manifest**

Copy the Gradle 8.13 wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`) from `/home/berti/code/domyos-bike` (ensuring `chmod +x gradlew`). Add `.superpowers/` to `.gitignore`. Configure:
- `settings.gradle.kts`: `rootProject.name = "DomexBike"`, `include(":app")`.
- `build.gradle.kts`: AGP `8.7.3`, Kotlin `2.0.21`, Compose plugin `2.0.21`.
- `gradle.properties`: `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8`, `android.useAndroidX=true`, `kotlin.code.style=official`, `android.nonTransitiveRClass=true`.
- `app/build.gradle.kts`: namespace & applicationId `com.domex.bike`, `compileSdk = 34`, `minSdk = 26`, `targetSdk = 34`, `versionCode = 1`, `versionName = "1.0.0"`, Java/Kotlin 17, `compose = true`, dependencies: Compose BOM `2024.10.01`, `core-ktx:1.13.1`, `appcompat:1.7.0`, `lifecycle-runtime-ktx/compose/viewmodel-compose:2.8.6`, `activity-compose:1.9.3`, `material3`, `material3-window-size-class`, `material-icons-extended`, `datastore-preferences:1.1.1`, `kotlinx-coroutines-android:1.9.0`, test deps `junit:4.13.2` and `kotlinx-coroutines-test:1.9.0`.
- Minimal `AndroidManifest.xml` (registering `.MainActivity` as `MAIN`/`LAUNCHER` with no orientation lock), stub `MainActivity.kt` (`AppCompatActivity`), `locales_config.xml` (`en`, `es`, `de`), `themes.xml` (`Theme.AppCompat.DayNight.NoActionBar`), `strings.xml` (`app_name = Domex Bike`), and `local.properties` (`sdk.dir=/home/berti/Android/Sdk` — untracked via `.gitignore`).

- [ ] **Step 2: Write failing unit tests in `app/src/test/java/com/domex/bike/protocol/DomyosProtocolTest.kt`**

```kotlin
package com.domex.bike.protocol

import org.junit.Assert.*
import org.junit.Test

class DomyosProtocolTest {
    @Test fun initSequence_allPacketsHaveValidChecksumsAndMax20ByteChunks() {
        val commands = DomyosProtocol.initSequenceChangYow()
        assertEquals(10, commands.size)
        for (cmd in commands) {
            val full = cmd.chunks.reduce { acc, b -> acc + b }
            assertEquals("Checksum mismatch in ${cmd.label}", DomyosProtocol.checksum(full), full.last())
            assertTrue(cmd.chunks.all { it.size <= 20 })
        }
    }

    @Test fun forceResistancePacket_encodesLevelChecksumSplitsAndClamps() {
        val p = DomyosProtocol.forceResistancePacket(5)
        assertEquals(23, p.size)
        assertEquals(0x05.toByte(), p[10])
        assertEquals(0x92.toByte(), p[22])
        assertEquals(1.toByte(), DomyosProtocol.forceResistancePacket(0)[10])
        assertEquals(15.toByte(), DomyosProtocol.forceResistancePacket(20)[10])
        val cmd = DomyosProtocol.forceResistanceCommand(5)
        assertEquals(listOf(20, 3), cmd.chunks.map { it.size })
    }

    @Test fun updateDisplayPacket_encodesElapsedSpeedHrCadenceCaloriesAndChecksum() {
        val p = DomyosProtocol.updateDisplayPacket(
            elapsedSeconds = 125, speedKmh = 24.5, heartRateBpm = 132, cadenceRpm = 75, calories = 310
        )
        assertEquals(27, p.size)
        assertEquals(2.toByte(), p[3])
        assertEquals(5.toByte(), p[4])
        assertEquals(132.toByte(), p[12])
        assertEquals(75.toByte(), p[16])
        assertEquals(DomyosProtocol.checksum(p), p[26])
    }

    @Test fun packetAssembler_reassembles20Plus6AndParsesTelemetry() {
        val assembler = DomyosPacketAssembler()
        val head = ByteArray(20).apply {
            this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte()
            this[7] = 0xFA.toByte(); this[9] = 72; this[11] = 45
            this[13] = 32; this[14] = 8; this[18] = 135.toByte()
        }
        val tail = byteArrayOf(0x00, 0xFF.toByte(), 0x00, 0x00, 0x01, 0xAB.toByte())
        assertNull(assembler.onNotification(head))
        assertTrue(assembler.hasIncompletePacket)
        val full = assembler.onNotification(tail)!!
        assertFalse(assembler.hasIncompletePacket)
        val t = DomyosProtocol.parseTelemetry(full, nowMillis = 1234L)!!
        assertEquals(25.0, t.speedKmh, 0.001)
        assertEquals(72, t.cadenceRpm)
        assertEquals(45, t.calories)
        assertEquals(3.2, t.distanceKm, 0.001)
        assertEquals(8, t.resistance)
        assertEquals(135, t.heartRateBpm)
        assertTrue(t.estimatedWatts > 0)
    }

    @Test fun packetAssembler_recoversFromDroppedTailAndCorruptedHeader() {
        val assembler = DomyosPacketAssembler()
        val firstHead = ByteArray(20).apply { this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte() }
        val secondHead = ByteArray(20).apply {
            this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte(); this[9] = 80; this[14] = 6
        }
        val tail = byteArrayOf(0x00, 0x00, 0x06, 0x00, 0x01, 0x00)
        assertNull(assembler.onNotification(firstHead))
        assertNull(assembler.onNotification(secondHead))
        val recovered = assembler.onNotification(tail)!!
        val t = DomyosProtocol.parseTelemetry(recovered)!!
        assertEquals(80, t.cadenceRpm)
        assertEquals(6, t.resistance)
        assertEquals(ConsoleButton.START, t.consoleButton)
        assertNull(DomyosProtocol.parseTelemetry(ByteArray(26)))
    }

    @Test fun parseTelemetry_handlesStartupCaloriesFFFFZeroResistanceAndBikeFilter() {
        val p = ByteArray(26).apply {
            this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte()
            this[10] = 0xFF.toByte(); this[11] = 0xFF.toByte()
            this[14] = 0; this[22] = 0x07
        }
        val t = DomyosProtocol.parseTelemetry(p)!!
        assertEquals(0, t.calories)
        assertEquals(1, t.resistance)
        assertEquals(ConsoleButton.STOP, t.consoleButton)
        assertEquals(0, t.estimatedWatts)
        assertTrue(DomyosProtocol.isDomyosBikeName("Domyos-Bike-3775"))
        assertFalse(DomyosProtocol.isDomyosBikeName("DomyosBridge-1234"))
    }
}
```

- [ ] **Step 3: Run unit tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.protocol.DomyosProtocolTest"`
Expected: FAIL (compilation error: `DomyosProtocol` / `DomyosPacketAssembler` unresolved).

- [ ] **Step 4: Implement `DomyosProtocol.kt` in `app/src/main/java/com/domex/bike/protocol/DomyosProtocol.kt`**

Port the verified ChangYow protocol from `/home/berti/code/domyos-bike/app/src/main/java/com/domyos/bike/protocol/DomyosProtocol.kt` into package `com.domex.bike.protocol`, preserving all UUIDs, checksums, 10-step `initSequenceChangYow`, `forceResistancePacket`, `updateDisplayPacket`, `parseTelemetry`, `estimateWatts`, and `DomyosPacketAssembler`.

- [ ] **Step 5: Run unit tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.protocol.DomyosProtocolTest"`
Expected: PASS (all 6 tests passing).

- [ ] **Step 6: Commit**

```bash
git add .gitignore settings.gradle.kts build.gradle.kts gradle.properties gradlew gradlew.bat gradle app
git commit -m "feat: scaffold Gradle Android project and Domyos ChangYow protocol"
```

---

### Task 2: User Preferences, Unit Formatting, and Localization (EN / ES / DE)

**Files:**
- Create: `app/src/main/java/com/domex/bike/prefs/UserPreferences.kt`
- Create: `app/src/main/java/com/domex/bike/prefs/UserPreferencesRepository.kt`
- Create: `app/src/main/java/com/domex/bike/ui/format/UnitFormatter.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Create: `app/src/main/res/values-es/strings.xml`, `app/src/main/res/values-de/strings.xml`
- Test: `app/src/test/java/com/domex/bike/ui/format/UnitFormatterTest.kt`
- Test: `app/src/test/java/com/domex/bike/prefs/UserPreferencesRepositoryTest.kt`

**Interfaces:**
- Consumes: `DomyosTelemetry` (Task 1).
- Produces:
  - `enum class ThemeMode { SYSTEM, DARK, LIGHT }`
  - `enum class AppLanguage(val tag: String) { SYSTEM(""), ENGLISH("en"), SPANISH("es"), GERMAN("de") }`
  - `enum class UnitSystem { METRIC, IMPERIAL }`
  - `enum class PrimaryStat { CADENCE, SPEED, DISTANCE, CALORIES, HEART_RATE, POWER }` with `fun next(): PrimaryStat`
  - `data class LastBike(val name: String, val address: String)`
  - `data class UserPreferences(val themeMode: ThemeMode = ThemeMode.SYSTEM, val language: AppLanguage = AppLanguage.SYSTEM, val unitSystem: UnitSystem = UnitSystem.METRIC, val primaryStat: PrimaryStat = PrimaryStat.CADENCE, val lastBike: LastBike? = null)`
  - `class UserPreferencesRepository(private val dataStore: DataStore<Preferences>)` with `val preferences: Flow<UserPreferences>`, `suspend fun setThemeMode(mode: ThemeMode)`, `suspend fun setLanguage(language: AppLanguage)`, `suspend fun setUnitSystem(unitSystem: UnitSystem)`, `suspend fun setPrimaryStat(stat: PrimaryStat)`, `suspend fun setLastBike(bike: LastBike?)`
  - `object UnitFormatter` with `KM_TO_MI = 0.621371`, `formatSpeed(kmh: Double, units: UnitSystem): String`, `formatDistance(km: Double, units: UnitSystem): String`, `formatElapsed(totalSeconds: Int): String`, `formatHeartRate(bpm: Int): String`

- [ ] **Step 1: Write failing unit tests for `UnitFormatter` and `UserPreferencesRepository`**

In `UnitFormatterTest.kt`:
```kotlin
package com.domex.bike.ui.format

import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Test

class UnitFormatterTest {
    @Test fun formatSpeedAndDistance_convertsMetricAndImperial() {
        assertEquals("25.0", UnitFormatter.formatSpeed(25.0, UnitSystem.METRIC))
        assertEquals("15.5", UnitFormatter.formatSpeed(25.0, UnitSystem.IMPERIAL))
        assertEquals("10.0", UnitFormatter.formatDistance(10.0, UnitSystem.METRIC))
        assertEquals("6.2", UnitFormatter.formatDistance(10.0, UnitSystem.IMPERIAL))
    }

    @Test fun formatElapsedAndHeartRate_handlesHoursAndZeroHr() {
        assertEquals("00:00", UnitFormatter.formatElapsed(0))
        assertEquals("05:09", UnitFormatter.formatElapsed(309))
        assertEquals("1:02:03", UnitFormatter.formatElapsed(3723))
        assertEquals("--", UnitFormatter.formatHeartRate(0))
        assertEquals("138", UnitFormatter.formatHeartRate(138))
    }

    @Test fun primaryStat_nextCyclesInFixedOrderAndWraps() {
        val expected = listOf(
            PrimaryStat.CADENCE, PrimaryStat.SPEED, PrimaryStat.DISTANCE,
            PrimaryStat.CALORIES, PrimaryStat.HEART_RATE, PrimaryStat.POWER
        )
        var current = PrimaryStat.CADENCE
        val visited = mutableListOf<PrimaryStat>()
        repeat(expected.size) {
            visited += current
            current = current.next()
        }
        assertEquals(expected, visited)
        assertEquals(PrimaryStat.CADENCE, current)
    }
}
```

In `UserPreferencesRepositoryTest.kt`: create a temp-file `PreferenceDataStoreFactory.create` inside `@Rule val tmp = TemporaryFolder()`, assert default `UserPreferences` (`SYSTEM`, `SYSTEM`, `METRIC`, `CADENCE`, `lastBike == null`), update every field (including `setLastBike(LastBike("Domyos-Bike-3775", "AA:BB:CC:DD:EE:FF"))` and clearing it with `null`), and assert `preferences.first()` matches each change.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ui.format.UnitFormatterTest" --tests "com.domex.bike.prefs.UserPreferencesRepositoryTest"`
Expected: FAIL (unresolved symbols).

- [ ] **Step 3: Implement `UserPreferences.kt`, `UserPreferencesRepository.kt`, `UnitFormatter.kt`, and complete EN/ES/DE `strings.xml` files**

- Implement `UserPreferences.kt`, `UserPreferencesRepository.kt` (gracefully falling back to enum defaults if stored strings are unrecognized), and `UnitFormatter.kt` (using `Locale.US` for consistent decimal formatting or simple `%.1f`).
- Populate complete localized string resources in `res/values/strings.xml` (English), `res/values-es/strings.xml` (Spanish), and `res/values-de/strings.xml` (German) covering all UI screens, stats, units, connection statuses, notification labels, auto-pause badges, dialogs, and Settings options. Ensure every string key exists in all three files.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ui.format.UnitFormatterTest" --tests "com.domex.bike.prefs.UserPreferencesRepositoryTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/prefs app/src/main/java/com/domex/bike/ui/format app/src/main/res app/src/test
git commit -m "feat: add DataStore preferences, unit formatter, and EN/ES/DE localization"
```

---

### Task 3: `BikeClient` Abstraction and `SimulatedBikeClient` (Demo Bike)

**Files:**
- Create: `app/src/main/java/com/domex/bike/ble/BikeClient.kt`
- Create: `app/src/main/java/com/domex/bike/ble/SimulatedBikeClient.kt`
- Test: `app/src/test/java/com/domex/bike/ble/SimulatedBikeClientTest.kt`

**Interfaces:**
- Consumes: `DomyosTelemetry`, `ConsoleButton`, `DomyosProtocol` (Task 1).
- Produces:
  - `enum class BikeTransportType { BLE, SIMULATED }`
  - `data class ScannedBike(val name: String, val address: String, val rssi: Int)`
  - `sealed interface ConnectionState` with `Disconnected`, `Scanning`, `Connecting(val deviceName: String, val attempt: Int = 1, val maxAttempts: Int = 3)`, `Initializing(val deviceName: String)`, `Connected(val deviceName: String, val address: String)`, `Reconnecting(val deviceName: String, val attempt: Int, val maxAttempts: Int)`, `Error(val message: String)`
  - `interface BikeClient` with:
    - `val transportType: BikeTransportType`
    - `val connectionState: StateFlow<ConnectionState>`
    - `val scannedDevices: StateFlow<List<ScannedBike>>`
    - `val telemetry: StateFlow<DomyosTelemetry>`
    - `val debugLogs: StateFlow<List<String>>`
    - `fun startScan(durationMillis: Long = 12_000L)`
    - `fun stopScan()`
    - `fun connect(bike: ScannedBike)`
    - `fun connectByAddress(name: String, address: String)`
    - `fun disconnect()`
    - `fun requestResistance(level: Int)`
    - `fun setDisplayMetricsProvider(provider: () -> DisplayMetrics)`
    - `fun clearLogs()`
    - `fun close()`
  - `data class DisplayMetrics(val elapsedSeconds: Int, val speedKmh: Double, val heartRateBpm: Int, val cadenceRpm: Int, val calories: Int)`
  - `class SimulatedBikeClient(scope: CoroutineScope, clockMillis: () -> Long = System::currentTimeMillis) : BikeClient` plus simulator controls `val isPedaling: StateFlow<Boolean>`, `fun setPedaling(pedaling: Boolean)`, `fun emitConsoleButton(button: ConsoleButton)`, `fun simulateTemporaryDrop(recoverAfterMillis: Long = 2_000L)`

- [ ] **Step 1: Write failing unit tests in `SimulatedBikeClientTest.kt`**

```kotlin
package com.domex.bike.ble

import com.domex.bike.protocol.ConsoleButton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SimulatedBikeClientTest {
    @Test fun connect_transitionsToConnectedAndStreamsTelemetry() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connect(SimulatedBikeClient.DEMO_BIKE)
        advanceTimeBy(1_000)
        assertTrue(client.connectionState.value is ConnectionState.Connected)
        assertTrue(client.telemetry.value.cadenceRpm > 0)
        assertTrue(client.telemetry.value.estimatedWatts > 0)
    }

    @Test fun requestResistance_clampsAndUpdatesReportedResistance() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connect(SimulatedBikeClient.DEMO_BIKE)
        advanceTimeBy(1_000)
        client.requestResistance(12)
        advanceTimeBy(700)
        assertEquals(12, client.telemetry.value.resistance)
        client.requestResistance(99)
        advanceTimeBy(700)
        assertEquals(15, client.telemetry.value.resistance)
    }

    @Test fun setPedalingFalse_dropsCadenceToZeroAndConsoleButtonEmitsOnce() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connect(SimulatedBikeClient.DEMO_BIKE)
        advanceTimeBy(1_000)
        client.setPedaling(false)
        advanceTimeBy(600)
        assertEquals(0, client.telemetry.value.cadenceRpm)
        assertEquals(0.0, client.telemetry.value.speedKmh, 0.01)
        client.emitConsoleButton(ConsoleButton.STOP)
        advanceTimeBy(350)
        assertEquals(ConsoleButton.STOP, client.telemetry.value.consoleButton)
        advanceTimeBy(350)
        assertNull(client.telemetry.value.consoleButton)
    }

    @Test fun simulateTemporaryDrop_entersReconnectingThenRecovers() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connect(SimulatedBikeClient.DEMO_BIKE)
        advanceTimeBy(1_000)
        client.simulateTemporaryDrop(recoverAfterMillis = 1_500L)
        advanceTimeBy(100)
        assertTrue(client.connectionState.value is ConnectionState.Reconnecting)
        advanceTimeBy(2_000)
        assertTrue(client.connectionState.value is ConnectionState.Connected)
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ble.SimulatedBikeClientTest"`
Expected: FAIL (unresolved symbols).

- [ ] **Step 3: Implement `BikeClient.kt` and `SimulatedBikeClient.kt`**

Implement `BikeClient.kt` with the exact interface and states above. Implement `SimulatedBikeClient` using injected `CoroutineScope` and `clockMillis`:
- `DEMO_BIKE = ScannedBike("Domyos-Bike-Demo", "00:00:00:00:DE:MO", -45)`.
- Connects via `Connecting` (250ms) -> `Initializing` (350ms) -> `Connected`, then ticks every `300ms`.
- Applies requested resistance (clamped `1..15`) on the next tick (~300ms lag).
- Computes realistic speed (`cadence * (0.28 + resistance * 0.015)` km/h when pedaling, `0.0` when stopped), incremental distance (`speedKmh * 0.3 / 3600.0`), watts via `DomyosProtocol.estimateWatts`, incremental calories, and smooth heart rate (`95 + resistance * 3 + cadence * 0.3` capped at `175`, easing down when not pedaling).
- `emitConsoleButton(button)` attaches the button to a single telemetry emission then clears it.
- `simulateTemporaryDrop(recoverAfterMillis)` moves state to `Reconnecting` for `recoverAfterMillis` (pausing telemetry) then returns to `Connected`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ble.SimulatedBikeClientTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/ble app/src/test/java/com/domex/bike/ble
git commit -m "feat: add BikeClient interface and SimulatedBikeClient for emulator testing"
```

---

### Task 4: Hardened `DomyosBleBikeClient` and Response Correlation

**Files:**
- Create: `app/src/main/java/com/domex/bike/ble/DomyosBleConfig.kt`
- Create: `app/src/main/java/com/domex/bike/ble/BleResponseMatcher.kt`
- Create: `app/src/main/java/com/domex/bike/ble/DomyosBleBikeClient.kt`
- Test: `app/src/test/java/com/domex/bike/ble/BleResponseMatcherTest.kt`

**Interfaces:**
- Consumes: `DomyosProtocol`, `DomyosPacketAssembler`, `BleCommand` (Task 1); `BikeClient`, `ConnectionState`, `ScannedBike`, `DisplayMetrics` (Task 3).
- Produces:
  - `object DomyosBleConfig` with `SCAN_STOP_SETTLE_MS = 200L`, `POST_CONNECT_SETTLE_MS = 300L`, `POST_CCCD_SETTLE_MS = 350L`, `WRITE_TIMEOUT_MS = 800L`, `RESPONSE_TIMEOUT_MS = 1_000L`, `STEP_RETRY_BACKOFF_MS = 250L`, `MAX_STEP_RETRIES = 3`, `INITIAL_CONNECT_MAX_ATTEMPTS = 3`, `INITIAL_CONNECT_BACKOFF_MS = 600L`, `MID_RIDE_RECONNECT_MAX_ATTEMPTS = 5`, `MID_RIDE_RECONNECT_DELAY_MS = 4_000L`, `POLL_INTERVAL_MS = 300L`, `DEBUG_LOG_LIMIT = 100`
  - `class BleResponseMatcher` with `fun armForResponse(): CompletableDeferred<ByteArray>`, `fun clearPending()`, `fun onNotificationChunk(chunk: ByteArray, assembledPacket: ByteArray?)`
  - `class DomyosBleBikeClient(context: Context) : BikeClient`

- [ ] **Step 1: Write failing unit tests in `BleResponseMatcherTest.kt`**

```kotlin
package com.domex.bike.ble

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class BleResponseMatcherTest {
    @Test fun staleNotificationBeforeWrite_doesNotSatisfyNewCommand() = runTest {
        val matcher = BleResponseMatcher()
        // Stale 6-byte tail arrives before we arm a new command
        matcher.onNotificationChunk(byteArrayOf(0, 0, 0, 0, 1, 2), assembledPacket = null)
        val waiter = matcher.armForResponse()
        assertFalse(waiter.isCompleted)
    }

    @Test fun twentyBytePrefixFragment_doesNotPrematurelyAckCommand() = runTest {
        val matcher = BleResponseMatcher()
        val waiter = matcher.armForResponse()
        val prefix = ByteArray(20).apply { this[0] = 0xF0.toByte(); this[1] = 0xBC.toByte() }
        matcher.onNotificationChunk(prefix, assembledPacket = null)
        assertFalse(waiter.isCompleted)
        val full = ByteArray(26)
        matcher.onNotificationChunk(ByteArray(6), assembledPacket = full)
        assertTrue(waiter.isCompleted)
        assertSame(full, waiter.await())
    }

    @Test fun shortAckPacket_completesArmedWaiterAndClearCancelsPrevious() = runTest {
        val matcher = BleResponseMatcher()
        val first = matcher.armForResponse()
        val second = matcher.armForResponse()
        assertTrue(first.isCancelled)
        val ack = byteArrayOf(0xF0.toByte(), 0xB8.toByte(), 0x01)
        matcher.onNotificationChunk(ack, assembledPacket = ack)
        assertTrue(second.isCompleted)
        assertArrayEquals(ack, second.await())
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ble.BleResponseMatcherTest"`
Expected: FAIL (unresolved `BleResponseMatcher`).

- [ ] **Step 3: Implement `DomyosBleConfig.kt`, `BleResponseMatcher.kt`, and `DomyosBleBikeClient.kt`**

- `BleResponseMatcher`: holds a single `@Volatile` `CompletableDeferred<ByteArray>?`. `armForResponse()` cancels any previous pending waiter and creates a new deferred. `onNotificationChunk(chunk, assembledPacket)` completes the waiter ONLY when `assembledPacket != null` (meaning either a complete single-chunk response or a finished 20+6 / 20+7 reassembled frame—never an incomplete 20-byte prefix and never anything received before `armForResponse()`).
- `DomyosBleBikeClient`: implements `BikeClient` using `DomyosBleConfig`, `DomyosProtocol`, `DomyosPacketAssembler`, and `BleResponseMatcher`:
  - `stopScan()` + `delay(SCAN_STOP_SETTLE_MS)` before `connectGatt(..., TRANSPORT_LE)`.
  - `connectByAddress(name, address)` looks up `bluetoothAdapter.getRemoteDevice(address)` (falling back to error if adapter disabled/invalid address).
  - On `STATE_CONNECTED`: calls `gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)`, waits `POST_CONNECT_SETTLE_MS`, then calls `gatt.discoverServices()`.
  - On `onServicesDiscovered`: enables CCCD notifications, waits `POST_CCCD_SETTLE_MS`, then runs `DomyosProtocol.initSequenceChangYow()` with `MAX_STEP_RETRIES`, `STEP_RETRY_BACKOFF_MS`, `WRITE_TIMEOUT_MS`, `RESPONSE_TIMEOUT_MS`. If valid `0xBC` telemetry is already streaming, skips re-sending `initConsoleStart`. Verifies at least one `noOp` exchange before entering `ConnectionState.Connected`.
  - Early GATT errors (before `Connected`): closes GATT cleanly, waits `INITIAL_CONNECT_BACKOFF_MS`, retries up to `INITIAL_CONNECT_MAX_ATTEMPTS` before emitting `ConnectionState.Error`.
  - Unexpected disconnect *after* reaching `Connected` (not triggered by `disconnect()`): enters `ConnectionState.Reconnecting(name, attempt, MID_RIDE_RECONNECT_MAX_ATTEMPTS)` and attempts up to `MID_RIDE_RECONNECT_MAX_ATTEMPTS` reconnects spaced by `MID_RIDE_RECONNECT_DELAY_MS` (~30s total) before closing and emitting `ConnectionState.Error`.
  - Maintains rolling `DEBUG_LOG_LIMIT` (100) log entries.

- [ ] **Step 4: Run tests and verify compilation**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ble.BleResponseMatcherTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/ble app/src/test/java/com/domex/bike/ble
git commit -m "feat: implement hardened DomyosBleBikeClient with reconnect and response matcher"
```

---

### Task 5: `RideSessionManager` (Timer, Auto-Pause, Reconnect Baselines, v2 Seam)

**Files:**
- Create: `app/src/main/java/com/domex/bike/session/ResistanceController.kt`
- Create: `app/src/main/java/com/domex/bike/session/RideSessionState.kt`
- Create: `app/src/main/java/com/domex/bike/session/RideSessionManager.kt`
- Test: `app/src/test/java/com/domex/bike/session/RideSessionManagerTest.kt`

**Interfaces:**
- Consumes: `BikeClient`, `ConnectionState`, `ScannedBike`, `DisplayMetrics` (Task 3); `DomyosTelemetry`, `ConsoleButton`, `DomyosProtocol` (Task 1).
- Produces:
  - `sealed interface ResistanceSource { data object Manual : ResistanceSource }`
  - `interface ResistanceController { val source: StateFlow<ResistanceSource>; fun requestManualResistance(level: Int) }`
  - `enum class TimerStatus { IDLE, RUNNING, AUTO_PAUSED, MANUAL_PAUSED }`
  - `data class RideSessionState(val connectionState: ConnectionState = ConnectionState.Disconnected, val transportType: BikeTransportType = BikeTransportType.BLE, val scannedBikes: List<ScannedBike> = emptyList(), val telemetry: DomyosTelemetry = DomyosTelemetry(), val targetResistance: Int = DomyosProtocol.MIN_RESISTANCE, val elapsedSeconds: Int = 0, val sessionDistanceKm: Double = 0.0, val sessionCalories: Int = 0, val timerStatus: TimerStatus = TimerStatus.IDLE, val debugLogs: List<String> = emptyList())`
  - `class RideSessionManager(scope: CoroutineScope, bleClientFactory: () -> BikeClient, simulatedClientFactory: () -> SimulatedBikeClient, clockMillis: () -> Long = System::currentTimeMillis)` implementing `ResistanceController`, with:
    - `val state: StateFlow<RideSessionState>`
    - `val activeSimulatedClient: SimulatedBikeClient?`
    - `fun startScan()`, `fun stopScan()`, `fun connectBle(bike: ScannedBike)`, `fun connectBleByAddress(name: String, address: String)`, `fun connectDemo()`, `fun disconnect()`, `fun stepResistance(delta: Int)`, `fun setResistance(level: Int)`, `fun togglePause()`, `fun resetSession()`, `fun clearLogs()`

- [ ] **Step 1: Write failing unit tests in `RideSessionManagerTest.kt`**

Create an in-file `FakeBikeClient` exposing helper methods `emitConnection(state)` and `emitTelemetry(telemetry)` plus recording `requestedResistances: MutableList<Int>`. Write tests pinning every requirement and Review Focus item:
1. `autoStart_andFiveSecondAutoPause_andAutoResumeOnPedaling`: connect -> cadence 70 starts timer (`RUNNING`), advance 3s (`elapsedSeconds == 3`) -> cadence 0 for 4s stays `RUNNING`, at 5th second transitions to `AUTO_PAUSED` -> cadence 65 transitions immediately to `RUNNING`.
2. `manualPause_staysPausedWhenPedalingUntilResumedOrConsoleStart`: while `RUNNING`, call `togglePause()` -> `MANUAL_PAUSED`; emit cadence 75 and advance 3s -> still `MANUAL_PAUSED` and `elapsedSeconds` unchanged; emit `ConsoleButton.START` -> transitions to `RUNNING`.
3. `consoleButton_heldAcrossFrames_triggersOnlyOnPressEdge`: while `RUNNING`, emit 3 consecutive telemetry packets all carrying `ConsoleButton.STOP` -> pauses once (`MANUAL_PAUSED`), does not oscillate; emit packet with `null`, then `ConsoleButton.START` twice -> resumes once (`RUNNING`).
4. `reconnectAndConsoleReset_preservesAccumulatedTotalsWithoutNegatives`: connect -> report distance `5.0 km`, calories `100` (baseline captured) -> report `6.5 km`, `140 kcal` (`sessionDistanceKm == 1.5`, `sessionCalories == 40`, `elapsedSeconds == 10`) -> emit `Reconnecting` -> timer pauses, totals preserved (`1.5`, `40`, `10`) -> emit `Connected` -> bike console reset to `0.0 km`, `0 kcal` then climbs to `0.8 km`, `20 kcal` -> assert `sessionDistanceKm == 2.3` (`±0.01`) and `sessionCalories == 60` and `elapsedSeconds == 10`. Also test mid-ride console rollover below baseline while connected never produces negative numbers.
5. `resetAndManualDisconnect_zeroSessionTotals`: after accumulating elapsed time, distance, and calories, `resetSession()` sets `elapsedSeconds == 0`, `sessionDistanceKm == 0.0`, `sessionCalories == 0`, `timerStatus == IDLE`; accumulate again, then `disconnect()` -> also resets all three to zero and `IDLE`.
6. `rapidResistanceChanges_holdTargetDuringOptimisticWindowAndClamp`: connect -> tap `stepResistance(+1)` 3 times (`targetResistance == 4`) -> stale bike telemetry reporting `resistance = 1` at `+500ms` does NOT overwrite `targetResistance` (stays `4`); at `+2000ms` bike telemetry reporting `resistance = 3` syncs `targetResistance` to `3`; `setResistance(0)` clamps to `1`, `setResistance(99)` clamps to `15`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.session.RideSessionManagerTest"`
Expected: FAIL (unresolved `RideSessionManager`).

- [ ] **Step 3: Implement `ResistanceController.kt`, `RideSessionState.kt`, and `RideSessionManager.kt`**

Implement the exact state machine and baseline math:
- Baseline model: store `accumulatedDistanceKm`, `accumulatedCalories`, and nullable `lastReportedDistanceKm` / `lastReportedCalories`. On each telemetry sample while `Connected`: if `lastReported == null`, initialize it to current reading (first sample establishes baseline); else if `current >= lastReported`, add `(current - lastReported)` to `accumulated`; else (console reset/rollover to smaller value), add `current` (if `> 0`) and re-anchor `lastReported = current`. On entering `Reconnecting`, clear `lastReported* = null` while preserving `accumulated*` and pausing the timer (remembering whether it was `MANUAL_PAUSED` so it doesn't auto-resume a manual pause). On `resetSession()`, manual `disconnect()`, or `Error`/`Disconnected`, zero `elapsedSeconds`, `accumulated*`, `lastReported*`, and set `TimerStatus.IDLE`.
- Track `lastConsoleButton: ConsoleButton?` so only transitions from `!= button` to `button` trigger `START`/`STOP` actions.
- Optimistic resistance window: `1_500L` ms from `lastManualResistanceChangeMillis` using injected `clockMillis`.
- Wire `activeClient.setDisplayMetricsProvider` to supply current `elapsedSeconds`, `telemetry.speedKmh`, `telemetry.heartRateBpm`, `telemetry.cadenceRpm`, and `sessionCalories`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.session.RideSessionManagerTest"`
Expected: PASS (all 6 tests passing).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/session app/src/test/java/com/domex/bike/session
git commit -m "feat: implement RideSessionManager with auto-pause, reconnect baselines, and v2 seam"
```

---

### Task 6: `RideSessionService` (Foreground Service + Live Notification) and `AppContainer`

**Files:**
- Create: `app/src/main/java/com/domex/bike/session/RideNotificationBuilder.kt`
- Create: `app/src/main/java/com/domex/bike/session/RideSessionService.kt`
- Create: `app/src/main/java/com/domex/bike/di/AppContainer.kt`
- Create: `app/src/main/java/com/domex/bike/DomexBikeApplication.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Test: `app/src/test/java/com/domex/bike/session/RideNotificationFormatterTest.kt`

**Interfaces:**
- Consumes: `RideSessionManager`, `RideSessionState`, `TimerStatus` (Task 5); `UserPreferencesRepository`, `UserPreferences`, `UnitFormatter` (Task 2); `DomyosBleBikeClient`, `SimulatedBikeClient`, `BikeTransportType` (Tasks 3–4).
- Produces:
  - `object RideNotificationFormatter` with `fun formatContentText(state: RideSessionState, prefs: UserPreferences, statusLabel: String, primaryStatText: String, resistanceLabel: String): String`
  - `class RideSessionService : Service()` with companion helpers `startBleConnect(context: Context, bike: ScannedBike)`, `startBleReconnect(context: Context, name: String, address: String)`, `startDemo(context: Context)`, `disconnect(context: Context)`
  - `class AppContainer(context: Context)` with `val preferencesRepository: UserPreferencesRepository`, `val sessionManager: RideSessionManager`
  - `class DomexBikeApplication : Application()` with `lateinit var container: AppContainer`

- [ ] **Step 1: Write failing unit tests in `RideNotificationFormatterTest.kt`**

```kotlin
package com.domex.bike.session

import com.domex.bike.ble.ConnectionState
import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.UnitSystem
import com.domex.bike.prefs.UserPreferences
import com.domex.bike.protocol.DomyosTelemetry
import org.junit.Assert.assertEquals
import org.junit.Test

class RideNotificationFormatterTest {
    @Test fun formatContentText_includesTimePrimaryStatAndResistance() {
        val state = RideSessionState(
            connectionState = ConnectionState.Connected("Domyos-Bike-3775", "AA:BB"),
            telemetry = DomyosTelemetry(cadenceRpm = 78, resistance = 8),
            targetResistance = 8,
            elapsedSeconds = 1122,
            timerStatus = TimerStatus.RUNNING
        )
        val text = RideNotificationFormatter.formatContentText(
            state = state,
            prefs = UserPreferences(primaryStat = PrimaryStat.CADENCE, unitSystem = UnitSystem.METRIC),
            statusLabel = "Riding",
            primaryStatText = "78 RPM",
            resistanceLabel = "Lvl 8/15"
        )
        assertEquals("Riding · 18:42 · 78 RPM · Lvl 8/15", text)
    }

    @Test fun formatContentText_showsConnectingStatusWithoutZeroStats() {
        val state = RideSessionState(
            connectionState = ConnectionState.Connecting("Domyos-Bike-3775", attempt = 2, maxAttempts = 3)
        )
        val text = RideNotificationFormatter.formatContentText(
            state = state,
            prefs = UserPreferences(),
            statusLabel = "Connecting (2/3)…",
            primaryStatText = "0 RPM",
            resistanceLabel = "Lvl 1/15"
        )
        assertEquals("Connecting (2/3)…", text)
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.session.RideNotificationFormatterTest"`
Expected: FAIL (unresolved `RideNotificationFormatter`).

- [ ] **Step 3: Implement `RideNotificationBuilder.kt`, `RideSessionService.kt`, `AppContainer.kt`, `DomexBikeApplication.kt`, and update `AndroidManifest.xml`**

- `RideNotificationBuilder`: creates `IMPORTANCE_LOW` channel (`domex_ride_session`), builds ongoing notification using `RideNotificationFormatter`, content intent launching `MainActivity` (`FLAG_ACTIVITY_SINGLE_TOP`), and a Disconnect action button sending `ACTION_DISCONNECT` to `RideSessionService`.
- `RideSessionService`:
  - `onStartCommand`: dispatches `ACTION_START_BLE`, `ACTION_START_BLE_ADDRESS`, `ACTION_START_DEMO`, `ACTION_DISCONNECT`.
  - Promotes with `ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)` where `fgsType` is `ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` for `BikeTransportType.BLE` and `ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE` for `BikeTransportType.SIMULATED` (on API 29+, `0` below).
  - Collects `combine(sessionManager.state, preferencesRepository.preferences)` in a service coroutine scope: updates notification at most once per second or on state changes; calls `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()` when state settles to `Disconnected` or `Error` after being started.
- `AndroidManifest.xml`: register `android:name=".DomexBikeApplication"`, BLE/notification/foreground permissions (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`), `RideSessionService` with `android:foregroundServiceType="connectedDevice|specialUse"` and `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="Simulated exercise bike demo session for offline UI testing" />`, and `androidx.appcompat.app.AppLocalesMetadataHolderService` (`autoStoreLocales=true`).

- [ ] **Step 4: Run tests and verify debug build compiles**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.session.RideNotificationFormatterTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/AndroidManifest.xml app/src/main/java/com/domex/bike/session app/src/main/java/com/domex/bike/di app/src/main/java/com/domex/bike/DomexBikeApplication.kt app/src/test
git commit -m "feat: add foreground RideSessionService, live notification, and AppContainer"
```

---

### Task 7: Theme, ViewModel, Connect/Connecting Screens, Settings Screen, and `MainActivity` Shell

**Files:**
- Create: `app/src/main/java/com/domex/bike/ui/theme/Theme.kt`
- Create: `app/src/main/java/com/domex/bike/ui/RideViewModel.kt`
- Create: `app/src/main/java/com/domex/bike/ui/components/PermissionHelper.kt`
- Create: `app/src/main/java/com/domex/bike/ui/connect/ConnectScreen.kt`
- Create: `app/src/main/java/com/domex/bike/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/java/com/domex/bike/MainActivity.kt`
- Create: `app/src/main/res/drawable/ic_launcher_background.xml`, `app/src/main/res/drawable/ic_launcher_foreground.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- Test: `app/src/test/java/com/domex/bike/ui/RideViewModelTest.kt`

**Interfaces:**
- Consumes: `AppContainer`, `RideSessionService` (Task 6); `RideSessionManager`, `RideSessionState` (Task 5); `UserPreferencesRepository`, `UserPreferences`, `UnitFormatter` (Task 2).
- Produces:
  - `data class MainUiState(val session: RideSessionState = RideSessionState(), val preferences: UserPreferences = UserPreferences(), val showSettings: Boolean = false, val demoPedaling: Boolean = true)`
  - `class RideViewModel(private val sessionManager: RideSessionManager, private val preferencesRepository: UserPreferencesRepository, private val serviceActions: RideServiceActions) : ViewModel()` with `val uiState: StateFlow<MainUiState>`, `fun cyclePrimaryStat()`, `fun setPrimaryStat(stat: PrimaryStat)`, `fun setThemeMode(mode: ThemeMode)`, `fun setLanguage(language: AppLanguage)`, `fun setUnitSystem(unitSystem: UnitSystem)`, `fun startScan()`, `fun stopScan()`, `fun connectBle(bike: ScannedBike)`, `fun reconnectLastBike()`, `fun connectDemo()`, `fun disconnect()`, `fun stepResistance(delta: Int)`, `fun setResistance(level: Int)`, `fun togglePause()`, `fun resetSession()`, `fun openSettings()`, `fun closeSettings()`, `fun clearLogs()`, `fun setDemoPedaling(pedaling: Boolean)`, `fun emitDemoConsoleButton(button: ConsoleButton)`, `fun simulateDemoDrop()`
  - `interface RideServiceActions` (so `RideViewModel` is pure JVM unit-testable without `Context`)

- [ ] **Step 1: Write failing unit tests in `RideViewModelTest.kt`**

Test with `FakeRideServiceActions`, temp `UserPreferencesRepository`, and `RideSessionManager`:
1. `cyclePrimaryStat_advancesAndPersistsPreference`: starts at `CADENCE`, calling `cyclePrimaryStat()` twice updates `uiState.value.preferences.primaryStat` to `DISTANCE`.
2. `connectBle_invokesServiceAndPersistsLastBikeWhenConnected`: `connectBle(ScannedBike("Domyos-Bike-3775", "11:22:33:44:55:66", -50))` calls `serviceActions.startBleConnect(...)`, and once session transitions to `Connected`, `preferences.lastBike` equals `LastBike("Domyos-Bike-3775", "11:22:33:44:55:66")`.
3. `connectDemo_doesNotOverwriteLastRealBike`: when `lastBike` is set, connecting Demo Bike leaves `preferences.lastBike` unchanged.
4. `disconnect_delegatesToServiceAction`: calling `disconnect()` invokes `serviceActions.disconnect()`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ui.RideViewModelTest"`
Expected: FAIL (unresolved `RideViewModel`).

- [ ] **Step 3: Implement `Theme.kt`, `RideViewModel.kt`, `PermissionHelper.kt`, `ConnectScreen.kt`, `SettingsScreen.kt`, launcher icon, and `MainActivity.kt`**

- `Theme.kt`: `DomexDarkColorScheme` (slate `#0B1120` / `#131C31`, sky `#38BDF8`, emerald `#34D399`) and high-contrast `DomexLightColorScheme` (crisp white/cool-slate surfaces, deep sky `#0284C7`, emerald `#059669`); `DomexBikeTheme(themeMode)` resolves `SYSTEM` via `isSystemInDarkTheme()`.
- `ConnectScreen.kt`:
  - Inline BLE permission card when missing.
  - Last Bike quick-reconnect card (when `preferences.lastBike != null`) with prominent Connect button.
  - Scan / Stop Scan button + discovered Domyos bikes list (name, address, RSSI).
  - Error banner when `ConnectionState.Error`.
  - Secondary "Demo Bike (Simulated)" card (always available, no BLE permission required).
  - `ConnectingCard` for `Connecting` / `Initializing` with retry progress and Cancel button.
- `SettingsScreen.kt`: modal/full-screen settings overlay (never disconnects the bike): Theme segmented selector, Language selector (calls `AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))`), Units selector (Metric/Imperial), Primary Ride Stat selector, expandable BLE Diagnostics log viewer + Clear button, and when `session.transportType == SIMULATED`, Demo Bike controls (Pedaling switch, Console Start/Stop buttons, Simulate Drop button).
- `MainActivity.kt`: extends `AppCompatActivity`, unlocks orientation, calculates `WindowSizeClass`, toggles `FLAG_KEEP_SCREEN_ON` only while foregrounded and `Connected`/`Reconnecting`, requests `POST_NOTIFICATIONS` politely on API 33+ once before starting a session without blocking if declined, hosts `ConnectScreen` / placeholder or `RideScreen` / `SettingsScreen`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ui.RideViewModelTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/ui app/src/main/java/com/domex/bike/MainActivity.kt app/src/main/res app/src/test
git commit -m "feat: add Material 3 theme, RideViewModel, Connect/Settings screens, and MainActivity"
```

---

### Task 8: Adaptive Riding Screen (Portrait Phone, Landscape Phone, and Tablet)

**Files:**
- Create: `app/src/main/java/com/domex/bike/ui/ride/RideLayoutMode.kt`
- Create: `app/src/main/java/com/domex/bike/ui/ride/ResistanceControlCard.kt`
- Create: `app/src/main/java/com/domex/bike/ui/ride/RideMetricsComponents.kt`
- Create: `app/src/main/java/com/domex/bike/ui/ride/RideScreen.kt`
- Modify: `app/src/main/java/com/domex/bike/MainActivity.kt` (wire `RideScreen`)
- Test: `app/src/test/java/com/domex/bike/ui/ride/RideLayoutModeTest.kt`

**Interfaces:**
- Consumes: `MainUiState`, `RideViewModel` (Task 7); `UnitFormatter` (Task 2); `RideSessionState`, `TimerStatus` (Task 5); `ConnectionState` (Task 3).
- Produces:
  - `enum class RideLayoutMode { PORTRAIT_PHONE, LANDSCAPE_PHONE, TABLET }`
  - `fun resolveRideLayoutMode(widthSizeClass: WindowWidthSizeClass, heightSizeClass: WindowHeightSizeClass): RideLayoutMode`
  - `@Composable fun RideScreen(uiState: MainUiState, layoutMode: RideLayoutMode, ...callbacks...)`

- [ ] **Step 1: Write failing unit tests in `RideLayoutModeTest.kt`**

```kotlin
package com.domex.bike.ui.ride

import androidx.compose.material3.windowsizeclass.WindowHeightSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import org.junit.Assert.assertEquals
import org.junit.Test

class RideLayoutModeTest {
    @Test fun compactWidth_resolvesToPortraitPhone() {
        assertEquals(
            RideLayoutMode.PORTRAIT_PHONE,
            resolveRideLayoutMode(WindowWidthSizeClass.Compact, WindowHeightSizeClass.Medium)
        )
        assertEquals(
            RideLayoutMode.PORTRAIT_PHONE,
            resolveRideLayoutMode(WindowWidthSizeClass.Compact, WindowHeightSizeClass.Expanded)
        )
    }

    @Test fun wideButCompactHeight_resolvesToLandscapePhone() {
        assertEquals(
            RideLayoutMode.LANDSCAPE_PHONE,
            resolveRideLayoutMode(WindowWidthSizeClass.Medium, WindowHeightSizeClass.Compact)
        )
        assertEquals(
            RideLayoutMode.LANDSCAPE_PHONE,
            resolveRideLayoutMode(WindowWidthSizeClass.Expanded, WindowHeightSizeClass.Compact)
        )
    }

    @Test fun wideAndTall_resolvesToTablet() {
        assertEquals(
            RideLayoutMode.TABLET,
            resolveRideLayoutMode(WindowWidthSizeClass.Medium, WindowHeightSizeClass.Medium)
        )
        assertEquals(
            RideLayoutMode.TABLET,
            resolveRideLayoutMode(WindowWidthSizeClass.Expanded, WindowHeightSizeClass.Expanded)
        )
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ui.ride.RideLayoutModeTest"`
Expected: FAIL (unresolved `RideLayoutMode`).

- [ ] **Step 3: Implement `RideLayoutMode.kt`, `ResistanceControlCard.kt`, `RideMetricsComponents.kt`, `RideScreen.kt`, and wire into `MainActivity.kt`**

- `RideLayoutMode.kt`:
  - `width == Compact` -> `PORTRAIT_PHONE`
  - `height == Compact` -> `LANDSCAPE_PHONE`
  - else -> `TABLET`
- `ResistanceControlCard.kt`:
  - Oversized `-` and `+` buttons (`minHeight = 84.dp`), giant tabular-numeral resistance readout (`1–15`), subtle `Bike: X → Y` subtitle when `targetResistance != telemetry.resistance`, chunky step `Slider` (`1f..15f`, `steps = 13`).
  - Supports both stacked layout (Portrait Phone & Tablet) and horizontal `- | Number | +` over slider (Landscape Phone).
  - Gracefully disables interaction while `ConnectionState.Reconnecting`.
- `RideMetricsComponents.kt`:
  - `PrimaryStatCard`: full card clickable to call `onCyclePrimaryStat()`, displays current `PrimaryStat` value + unit + subtle cycle icon (`Icons.Default.SwapHoriz` or `Refresh`).
  - `TimeStatCard`: large tabular-numeral elapsed time.
  - `FullStatsGrid`: 2-column grid (Portrait Phone), 4x2 grid with embedded Pause/Reset (Landscape Phone), or 3-column grid (Tablet) showing Time, Cadence, Speed, Distance, Calories, Heart Rate, Est. Power formatted with `UnitFormatter` and `preferences.unitSystem`.
  - `SessionControlsRow`: Pause/Resume button + Reset button opening an `AlertDialog` confirmation whenever `elapsedSeconds > 0`.
- `RideScreen.kt`:
  - Compact `TopAppBar` showing green/amber status dot + bike name, `AUTO-PAUSED` / `PAUSED` badge when paused, amber `Reconnecting (attempt/max)…` banner directly below top bar when `Reconnecting`, Settings icon, and Disconnect button.
  - `PORTRAIT_PHONE`: `HorizontalPager(pageCount = 2)` + pager dots; Page 1 = Primary Stat + Time row on top, `ResistanceControlCard` filling lower ~65%; Page 2 = `FullStatsGrid` + `SessionControlsRow`.
  - `LANDSCAPE_PHONE`: `HorizontalPager(pageCount = 2)` + pager dots; Page 1 = `ResistanceControlCard` left (~58%), Primary Stat + Time stacked right (~42%); Page 2 = 4x2 `FullStatsGrid` + `SessionControlsRow`.
  - `TABLET`: Single combined two-pane view (no pager)—`ResistanceControlCard` on left (~45%) and Primary Stat + Time, remaining stats grid, and `SessionControlsRow` on right (~55%).

- [ ] **Step 4: Run all unit tests and build debug APK**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: BUILD SUCCESSFUL, all unit tests pass, `app/build/outputs/apk/debug/app-debug.apk` generated.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/ui/ride app/src/main/java/com/domex/bike/MainActivity.kt app/src/test
git commit -m "feat: add adaptive phone portrait/landscape and tablet RideScreen"
```

---

### Task 9: GitHub Actions CI, Optional Release Signing, Local CLI Emulator Script, and README

**Files:**
- Modify: `app/build.gradle.kts` (optional env-driven release signing config)
- Create: `.github/workflows/android-ci.yml`
- Create: `scripts/emulator.sh`
- Create: `README.md`

**Interfaces:**
- Consumes: Complete `:app` Gradle build (Tasks 1–8) and local SDK layout (`/home/berti/Android/Sdk` with `system-images/android-36.1/google_apis_playstore/x86_64`, `emulator/emulator`, `platform-tools/adb`).
- Produces:
  - CI workflow `.github/workflows/android-ci.yml` running `testDebugUnitTest`, `assembleDebug`, and optional signed `assembleRelease` + GitHub Release on `v*` tags.
  - CLI helper `scripts/emulator.sh` supporting `phone`, `tablet`, `install`, and `list` subcommands without Android Studio.

- [ ] **Step 1: Add optional env-driven release signing to `app/build.gradle.kts`**

Configure `signingConfigs.create("release")` only when `DOMEX_KEYSTORE_PATH`, `DOMEX_KEYSTORE_PASSWORD`, `DOMEX_KEY_ALIAS`, and `DOMEX_KEY_PASSWORD` environment variables are non-empty, attaching it to `buildTypes.release` when present (falling back cleanly to unsigned release / debug builds when absent).

- [ ] **Step 2: Create `.github/workflows/android-ci.yml`**

Triggers: `push` (`main`), `pull_request`, `workflow_dispatch`, and tags `v*`.
Steps: checkout, `actions/setup-java@v4` (Temurin 17), `gradle/actions/setup-gradle@v4`, `./gradlew testDebugUnitTest assembleDebug`, upload `app/build/outputs/apk/debug/app-debug.apk` as `domex-bike-debug-apk`; if `secrets.KEYSTORE_BASE64 != ''`, decode keystore to runner temp path, export `DOMEX_*` vars, run `./gradlew assembleRelease`, upload `domex-bike-release-apk`, and on `refs/tags/v*` create a GitHub Release attaching the signed APK.

- [ ] **Step 3: Create `scripts/emulator.sh` and `README.md`**

- `scripts/emulator.sh` (`chmod +x`):
  - Resolves `ANDROID_SDK` from `$ANDROID_HOME`, `$ANDROID_SDK_ROOT`, or `$HOME/Android/Sdk`.
  - Auto-creates lightweight AVD config files in `~/.android/avd/domex-phone.{ini,avd/config.ini}` (1080×2400, 420dpi, 2048MB RAM) and `~/.android/avd/domex-tablet.{ini,avd/config.ini}` (2560×1600, 320dpi, 2048MB RAM) pointing at `system-images/android-36.1/google_apis_playstore/x86_64/` if not already present (no `avdmanager` or Android Studio required).
  - Subcommands: `./scripts/emulator.sh phone` (launches `domex-phone` with `-no-audio -no-boot-anim -gpu auto`), `./scripts/emulator.sh tablet` (launches `domex-tablet`), `./scripts/emulator.sh install` (runs `./gradlew installDebug` and starts `com.domex.bike/.MainActivity` via `adb`).
- `README.md`: short guide covering features, building locally, running phone/tablet emulators from CLI with Demo Bike, and configuring optional GitHub Actions release signing secrets.

- [ ] **Step 4: Verify script syntax, unit tests, and debug APK build**

Run: `bash -n scripts/emulator.sh && ./gradlew testDebugUnitTest assembleDebug`
Expected: Exit code 0, all unit tests pass, debug APK built cleanly.

- [ ] **Step 5: Commit**

```bash
git add app/build.gradle.kts .github/workflows/android-ci.yml scripts/emulator.sh README.md
git commit -m "chore: add GitHub Actions APK workflow, CLI emulator script, and README"
```
