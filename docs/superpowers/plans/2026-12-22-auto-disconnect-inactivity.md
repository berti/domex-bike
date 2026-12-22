# Auto-Disconnect on Inactivity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Automatically disconnect a Domyos bike (or Demo bike) after a user-configurable inactivity period (**Off, 5 min, 10 min default, 30 min**) whenever connected and not actively riding, returning cleanly to the Connect screen with a dismissible informational banner.

**Architecture:** Persist `AutoDisconnectTimeout` in `UserPreferences` / `UserPreferencesRepository` (DataStore) and inject it as a `Flow<AutoDisconnectTimeout>` into `RideSessionManager` from `AppContainer`. `RideSessionManager` owns the lock-safe, `clockMillis`-based inactivity deadline alongside the existing 5-second auto-pause timer, disconnecting the active client and setting `RideSessionState.disconnectNotice` on expiration—which automatically triggers `RideSessionService` to stop its foreground service and `MainActivity` to clear `FLAG_KEEP_SCREEN_ON`. Expose the setting in `SettingsScreen` (Ride section) and render the calm dismissible notice in `ConnectScreen` across EN, DE, and ES locales.

**Tech Stack:** Kotlin, Jetpack Compose (`compose-bom:2024.10.01`), Material 3, Jetpack DataStore Preferences, Kotlin Coroutines, JUnit 4 + `kotlinx-coroutines-test` (`./gradlew testDebugUnitTest`, `./gradlew assembleDebug`).

**Spec:** `docs/superpowers/specs/2026-12-22-auto-disconnect-inactivity-design.md`

## Global Constraints

- Keep `RideSessionManager` pure Kotlin with zero Android dependencies and deterministic testing via injected `clockMillis` and `CoroutineScope`.
- Store `AutoDisconnectTimeout` by `.name` in DataStore (`UserPreferencesRepository`) with safe fallback to `AutoDisconnectTimeout.TEN_MINUTES` on missing/unknown values.
- Do not add new dependencies, `AlarmManager` wakeups, post-disconnect system notifications, or workout summaries.
- Never surface an inactivity auto-disconnect as `ConnectionState.Error`; transition cleanly to `ConnectionState.Disconnected` with `DisconnectNotice.InactivityTimeout` so `RideSessionService` stops foreground automatically.
- Add all new user-facing strings to `values` (English), `values-de` (German), and `values-es` (Spanish).

## Review Focus

- **Async `Disconnected` callback from `BikeClient.disconnect()` after auto-disconnect:** Client disconnect triggers `onConnectionStateChanged(Disconnected)`, which must preserve `DisconnectNotice.InactivityTimeout`, whereas manual `disconnect()`, `startScan()`, `connectBle()`, `connectBleByAddress()`, `connectDemo()`, and `ConnectionState.Error` must clear it (pinned in Task 2).
- **Stale coroutine job race on countdown reset:** Resetting the countdown (resistance adjustment, pause toggle, reset, or resuming then pausing again) must invalidate any previously scheduled inactivity coroutine so the old deadline never fires early (pinned in Task 2).
- **Clock jump past timeout (e.g. OS sleep/Doze wakeup):** When `clockMillis()` jumps past the deadline, an arriving telemetry packet with `cadenceRpm > 0` from `IDLE`/`AUTO_PAUSED` must transition to `RUNNING` and cancel inactivity rather than disconnecting mid-pedal stroke, whereas `cadenceRpm == 0` or `MANUAL_PAUSED` must disconnect immediately (pinned in Task 2).
- **Mid-ride `Reconnecting` followed by recovery into a paused state:** Entering `Reconnecting` must pause/clear the inactivity timer while reconnect retries run, and recovering into `MANUAL_PAUSED` or `AUTO_PAUSED` must start a fresh countdown (pinned in Task 2).
- **Mid-session preference change (shortening timeout or switching to `OFF`):** Switching from `30 min` to `5 min` while already paused for 6 minutes must restart a fresh 5-minute countdown instead of kicking the user out mid-tap in Settings, and switching to `OFF` must cancel the active countdown immediately (pinned in Task 2).

---

## File Map

- **Modify:** `app/src/main/java/com/domex/bike/prefs/UserPreferences.kt` — Add `AutoDisconnectTimeout` enum and `autoDisconnectTimeout` field on `UserPreferences`.
- **Modify:** `app/src/main/java/com/domex/bike/prefs/UserPreferencesRepository.kt` — Persist and read `auto_disconnect_timeout` key with `TEN_MINUTES` fallback and `setAutoDisconnectTimeout`.
- **Test:** `app/src/test/java/com/domex/bike/prefs/UserPreferencesRepositoryTest.kt` — Verify default, persistence, and unrecognized-value fallback for `AutoDisconnectTimeout`.
- **Modify:** `app/src/main/java/com/domex/bike/session/RideSessionState.kt` — Add `DisconnectNotice` sealed interface and `disconnectNotice` field on `RideSessionState`.
- **Modify:** `app/src/main/java/com/domex/bike/session/RideSessionManager.kt` — Add `autoDisconnectTimeout` flow input, `clockMillis`-based inactivity countdown, reset/cancel hooks, auto-disconnect trigger, and `dismissDisconnectNotice()`.
- **Modify:** `app/src/main/java/com/domex/bike/di/AppContainer.kt` — Wire `preferencesRepository.preferences.map { it.autoDisconnectTimeout }.distinctUntilChanged()` into `RideSessionManager`.
- **Test:** `app/src/test/java/com/domex/bike/session/RideSessionManagerTest.kt` — Unit tests for `IDLE` / `AUTO_PAUSED` / `MANUAL_PAUSED`, Demo mode, `OFF`, and all five Review Focus cases.
- **Modify:** `app/src/main/java/com/domex/bike/ui/RideViewModel.kt` — Expose `setAutoDisconnectTimeout(timeout)` and `dismissDisconnectNotice()`.
- **Test:** `app/src/test/java/com/domex/bike/ui/RideViewModelTest.kt` — Verify `setAutoDisconnectTimeout` persistence and `dismissDisconnectNotice` state clearing.
- **Modify:** `app/src/main/java/com/domex/bike/MainActivity.kt` — Plumb `onSelectAutoDisconnectTimeout` to `SettingsScreen` and `onDismissDisconnectNotice` to `ConnectScreen`.
- **Modify:** `app/src/main/java/com/domex/bike/ui/settings/SettingsScreen.kt` — Add *Auto-disconnect* `SingleChoiceSegmentedButtonRow` inside the **Ride Preferences** card.
- **Modify:** `app/src/main/java/com/domex/bike/ui/connect/ConnectScreen.kt` — Add calm dismissible `DisconnectNoticeBannerCard` when `uiState.session.disconnectNotice != null`.
- **Modify:** `app/src/main/res/values/strings.xml`, `values-de/strings.xml`, `values-es/strings.xml` — Add localized strings for Settings control and Connect screen banner.

---

### Task 1: Auto-Disconnect Preference & DataStore Persistence

**Files:**
- Modify: `app/src/main/java/com/domex/bike/prefs/UserPreferences.kt`
- Modify: `app/src/main/java/com/domex/bike/prefs/UserPreferencesRepository.kt`
- Test: `app/src/test/java/com/domex/bike/prefs/UserPreferencesRepositoryTest.kt`

**Interfaces:**
- Consumes: none
- Produces (in package `com.domex.bike.prefs`):
  - `enum class AutoDisconnectTimeout(val timeoutMinutes: Int?)` with entries `OFF(null)`, `FIVE_MINUTES(5)`, `TEN_MINUTES(10)`, `THIRTY_MINUTES(30)` and computed property `val timeoutMillis: Long? get() = timeoutMinutes?.let { it * 60_000L }`
  - `UserPreferences(..., val autoDisconnectTimeout: AutoDisconnectTimeout = AutoDisconnectTimeout.TEN_MINUTES)`
  - `suspend fun UserPreferencesRepository.setAutoDisconnectTimeout(timeout: AutoDisconnectTimeout)`

- [ ] **Step 1: Write the failing unit tests in `UserPreferencesRepositoryTest.kt`**

Update `app/src/test/java/com/domex/bike/prefs/UserPreferencesRepositoryTest.kt`:
- In `preferences_emitsDefaultsWhenEmpty`: assert `assertEquals(AutoDisconnectTimeout.TEN_MINUTES, prefs.autoDisconnectTimeout)`.
- In `preferences_updatesAndPersistsAllFields`: call `repo.setAutoDisconnectTimeout(AutoDisconnectTimeout.FIVE_MINUTES)` and assert `FIVE_MINUTES`, then `repo.setAutoDisconnectTimeout(AutoDisconnectTimeout.OFF)` and assert `OFF`, then `repo.setAutoDisconnectTimeout(AutoDisconnectTimeout.THIRTY_MINUTES)` and assert `THIRTY_MINUTES`.
- In `preferences_fallsBackToDefaultsForUnrecognizedStoredValues`: write `prefs[stringPreferencesKey("auto_disconnect_timeout")] = "NINETY_MINUTES"` and assert `assertEquals(AutoDisconnectTimeout.TEN_MINUTES, prefs.autoDisconnectTimeout)`.
- Add `autoDisconnectTimeout_exposesExpectedMinutesAndMillis`: assert `OFF.timeoutMinutes == null && OFF.timeoutMillis == null`, `FIVE_MINUTES.timeoutMinutes == 5 && FIVE_MINUTES.timeoutMillis == 300_000L`, `TEN_MINUTES.timeoutMinutes == 10 && TEN_MINUTES.timeoutMillis == 600_000L`, `THIRTY_MINUTES.timeoutMinutes == 30 && THIRTY_MINUTES.timeoutMillis == 1_800_000L`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.prefs.UserPreferencesRepositoryTest"`
Expected: FAIL with unresolved reference `AutoDisconnectTimeout` / `setAutoDisconnectTimeout`.

- [ ] **Step 3: Implement `AutoDisconnectTimeout` and DataStore persistence**

- In `app/src/main/java/com/domex/bike/prefs/UserPreferences.kt`:
  - Add `enum class AutoDisconnectTimeout(val timeoutMinutes: Int?)` with `OFF(null)`, `FIVE_MINUTES(5)`, `TEN_MINUTES(10)`, `THIRTY_MINUTES(30)` and `val timeoutMillis: Long? get() = timeoutMinutes?.let { it * 60_000L }`.
  - Add `val autoDisconnectTimeout: AutoDisconnectTimeout = AutoDisconnectTimeout.TEN_MINUTES` to `UserPreferences`.
- In `app/src/main/java/com/domex/bike/prefs/UserPreferencesRepository.kt`:
  - Add `val AUTO_DISCONNECT_TIMEOUT = stringPreferencesKey("auto_disconnect_timeout")` to `Keys`.
  - Map `autoDisconnectTimeout = enumValueOrDefault(prefs[Keys.AUTO_DISCONNECT_TIMEOUT], AutoDisconnectTimeout.TEN_MINUTES)` inside `preferences`.
  - Add `suspend fun setAutoDisconnectTimeout(timeout: AutoDisconnectTimeout)` writing `it[Keys.AUTO_DISCONNECT_TIMEOUT] = timeout.name`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.prefs.UserPreferencesRepositoryTest"`
Expected: PASS (all tests in `UserPreferencesRepositoryTest`).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/prefs/UserPreferences.kt \
        app/src/main/java/com/domex/bike/prefs/UserPreferencesRepository.kt \
        app/src/test/java/com/domex/bike/prefs/UserPreferencesRepositoryTest.kt
git commit -m "feat: add configurable AutoDisconnectTimeout preference"
```

---

### Task 2: Inactivity Auto-Disconnect Timer & Notice in `RideSessionManager`

**Files:**
- Modify: `app/src/main/java/com/domex/bike/session/RideSessionState.kt`
- Modify: `app/src/main/java/com/domex/bike/session/RideSessionManager.kt`
- Modify: `app/src/main/java/com/domex/bike/di/AppContainer.kt`
- Test: `app/src/test/java/com/domex/bike/session/RideSessionManagerTest.kt`

**Interfaces:**
- Consumes (from Task 1): `com.domex.bike.prefs.AutoDisconnectTimeout`
- Produces (in package `com.domex.bike.session`):
  - `sealed interface DisconnectNotice` with `data class InactivityTimeout(val timeoutMinutes: Int) : DisconnectNotice`
  - `RideSessionState(..., val disconnectNotice: DisconnectNotice? = null)`
  - `RideSessionManager(..., private val autoDisconnectTimeout: Flow<AutoDisconnectTimeout> = MutableStateFlow(AutoDisconnectTimeout.TEN_MINUTES))`
  - `fun RideSessionManager.dismissDisconnectNotice()`

- [ ] **Step 1: Write the failing unit tests in `RideSessionManagerTest.kt`**

Add the following tests to `app/src/test/java/com/domex/bike/session/RideSessionManagerTest.kt`:
- `inactivityTimeout_disconnectsFromIdleAutoPausedAndManualPaused`:
  - With `MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)` and `clockMillis = { testScheduler.currentTime }`:
    1. **IDLE:** Connect BLE, emit `Connected`, advance `299_000L` → still `Connected` and `disconnectNotice == null`; advance `1_000L` → `Disconnected`, `disconnectNotice == DisconnectNotice.InactivityTimeout(5)`, `elapsedSeconds == 0`.
    2. **AUTO_PAUSED:** Reconnect BLE, emit pedaling (`cadenceRpm = 70`), advance `3_000L`, emit `cadenceRpm = 0`, advance `5_000L` → `AUTO_PAUSED`; advance `299_000L` → still `Connected`; advance `1_000L` → `Disconnected`, `disconnectNotice == DisconnectNotice.InactivityTimeout(5)`.
    3. **MANUAL_PAUSED:** Reconnect BLE, emit pedaling (`cadenceRpm = 70`), call `togglePause()` → `MANUAL_PAUSED`; advance `300_000L` → `Disconnected`, `disconnectNotice == DisconnectNotice.InactivityTimeout(5)`.
- `inactivityTimeout_doesNotFireWhileRunningOrWhenOff`:
  - With `FIVE_MINUTES`, connect and pedal (`cadenceRpm = 70`), advance `600_000L` (10 min) → remains `Connected`, `TimerStatus.RUNNING`, `disconnectNotice == null`.
  - With `OFF`, connect and stay `IDLE`, advance `3_600_000L` (60 min) → remains `Connected`, `TimerStatus.IDLE`, `disconnectNotice == null`.
- `inactivityTimeout_worksInDemoModeWhenNotPedaling`:
  - With `FIVE_MINUTES`, `manager.connectDemo()`, advance `1_000L` so `SimulatedBikeClient` connects and emits pedaling (`RUNNING`), call `manager.activeSimulatedClient?.setPedaling(false)`, advance `5_000L` → `AUTO_PAUSED`; advance `300_000L` → `Disconnected`, `disconnectNotice == DisconnectNotice.InactivityTimeout(5)`.
- `inactivityNotice_preservedAcrossClientDisconnect_andClearedOnManualActionsAndError` *(Review Focus #1)*:
  - Trigger auto-disconnect (`FIVE_MINUTES`), verify `FakeBikeClient.disconnect()` was called (which re-emits `ConnectionState.Disconnected`) and `disconnectNotice` is still `DisconnectNotice.InactivityTimeout(5)`.
  - Call `manager.dismissDisconnectNotice()` → `disconnectNotice == null`.
  - Trigger auto-disconnect again, then call `manager.startScan()` → `disconnectNotice == null`.
  - Trigger auto-disconnect again, then call `manager.connectBle(testBike)` → `disconnectNotice == null`.
  - Trigger auto-disconnect again, then call `manager.connectDemo()` → `disconnectNotice == null`.
  - Trigger auto-disconnect again, then call `manager.disconnect()` → `disconnectNotice == null`.
  - Trigger auto-disconnect again, then `fakeClient.emitConnection(ConnectionState.Error("BLE error"))` → `disconnectNotice == null`.
- `inactivityCountdown_resetsOnInteractionsWithoutStaleTimeoutFiring` *(Review Focus #2)*:
  - With `FIVE_MINUTES`, connect (`IDLE`), advance `240_000L` (4 min), call `manager.stepResistance(+1)`.
  - Advance `60_000L` (t = 5 min, old deadline) → still `Connected`, `disconnectNotice == null`.
  - Advance `180_000L` (4 min since resistance change), call `manager.setResistance(5)`.
  - Advance `60_000L` → still `Connected`.
  - Advance `180_000L`, call `manager.resetSession()`.
  - Advance `299_000L` → still `Connected`; advance `1_000L` → `Disconnected` with `InactivityTimeout(5)`.
- `inactivityClockJump_resumesOnPedalingOrDisconnectsWhenStillInactive` *(Review Focus #3)*:
  - Use a controllable `var nowMillis = 0L` clock (`clockMillis = { nowMillis }`) with `FIVE_MINUTES`.
  - Connect (`IDLE`), jump `nowMillis = 400_000L` (without advancing coroutine scheduler), emit telemetry with `cadenceRpm = 70` → transitions to `RUNNING`, remains `Connected`, `disconnectNotice == null`.
  - Pause via `togglePause()` (`MANUAL_PAUSED`, `nowMillis = 400_000L`), jump `nowMillis = 800_000L`, emit telemetry with `cadenceRpm = 70` (ignored while `MANUAL_PAUSED`) → immediately auto-disconnects to `Disconnected` with `InactivityTimeout(5)`.
- `inactivityTimer_pausesDuringReconnect_andRestartsFreshOnPausedRecovery` *(Review Focus #4)*:
  - With `FIVE_MINUTES`, connect, start riding, `togglePause()` (`MANUAL_PAUSED`), advance `240_000L`.
  - Emit `ConnectionState.Reconnecting(testBike.name, 1, 5)`, advance `120_000L` → still `Reconnecting`, `disconnectNotice == null`.
  - Emit `ConnectionState.Connected(testBike.name, testBike.address)` (recovers into `MANUAL_PAUSED`), advance `299_000L` → still `Connected`; advance `1_000L` → `Disconnected` with `InactivityTimeout(5)`.
- `inactivityPreferenceChange_restartsCountdownOnShorten_andCancelsOnOff` *(Review Focus #5)*:
  - Start with `timeoutFlow = MutableStateFlow(AutoDisconnectTimeout.THIRTY_MINUTES)`.
  - Connect (`IDLE`), advance `360_000L` (6 min).
  - Set `timeoutFlow.value = AutoDisconnectTimeout.FIVE_MINUTES`, `runCurrent()` → still `Connected`, `disconnectNotice == null` (does NOT disconnect immediately).
  - Advance `299_000L` → still `Connected`; set `timeoutFlow.value = AutoDisconnectTimeout.OFF`, `runCurrent()`, advance `600_000L` → remains `Connected`, `disconnectNotice == null`.
  - Set `timeoutFlow.value = AutoDisconnectTimeout.FIVE_MINUTES`, `runCurrent()`, advance `300_000L` → `Disconnected` with `InactivityTimeout(5)`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.session.RideSessionManagerTest"`
Expected: FAIL with unresolved references `DisconnectNotice`, `disconnectNotice`, `dismissDisconnectNotice`, or constructor parameter `autoDisconnectTimeout`.

- [ ] **Step 3: Implement `DisconnectNotice`, `RideSessionManager` inactivity logic, and `AppContainer` wiring**

- In `app/src/main/java/com/domex/bike/session/RideSessionState.kt`:
  - Add:
    ```kotlin
    sealed interface DisconnectNotice {
        data class InactivityTimeout(val timeoutMinutes: Int) : DisconnectNotice
    }
    ```
  - Add `val disconnectNotice: DisconnectNotice? = null` to `RideSessionState`.
- In `app/src/main/java/com/domex/bike/session/RideSessionManager.kt`:
  - Add constructor parameter `private val autoDisconnectTimeout: Flow<AutoDisconnectTimeout> = MutableStateFlow(AutoDisconnectTimeout.TEN_MINUTES)`.
  - Track under `stateLock`:
    - `private var currentAutoDisconnectTimeout: AutoDisconnectTimeout = (autoDisconnectTimeout as? StateFlow<AutoDisconnectTimeout>)?.value ?: AutoDisconnectTimeout.TEN_MINUTES`
    - `private var inactiveSinceMillis: Long? = null`
    - `private var inactivityJob: Job? = null`
  - In `init`: launch a collector on `scope` observing `autoDisconnectTimeout.distinctUntilChanged()`:
    - Under `stateLock`: if `nextTimeout == currentAutoDisconnectTimeout`, return; update `currentAutoDisconnectTimeout = nextTimeout`; if connected and `timerStatus != TimerStatus.RUNNING`, restart the countdown fresh (`resetInactivityTimerLocked()`), else `stopInactivityTimerLocked()`.
  - Add `fun dismissDisconnectNotice()`: under `stateLock`, `_state.update { it.copy(disconnectNotice = null) }`.
  - Clear `disconnectNotice = null` in `startScan()`, `connectBle()`, `connectBleByAddress()`, `connectDemo()`, manual `disconnect()`, and when `onConnectionStateChanged` receives `ConnectionState.Error`. Preserve `it.disconnectNotice` when `onConnectionStateChanged` receives `ConnectionState.Disconnected` so an async client disconnect callback never wipes an inactivity notice.
  - Core inactivity helper rules (all called under `stateLock`):
    - `stopInactivityTimerLocked()`: cancels `inactivityJob`, sets `inactivityJob = null`, `inactiveSinceMillis = null`.
    - `resetInactivityTimerLocked()`: sets `inactiveSinceMillis = clockMillis()` if `connectionState is ConnectionState.Connected && timerStatus != TimerStatus.RUNNING && currentAutoDisconnectTimeout.timeoutMillis != null`, then calls `scheduleInactivityCheckLocked()`; otherwise calls `stopInactivityTimerLocked()`.
    - `ensureInactivityTimerRunningLocked()`: if inactive + connected + timeout != null, keeps existing `inactiveSinceMillis` (setting it to `clockMillis()` only if null) and ensures `inactivityJob` is scheduled; otherwise calls `stopInactivityTimerLocked()`.
    - `scheduleInactivityCheckLocked()`: cancels prior `inactivityJob`; computes `remainingMs = (timeoutMillis - (clockMillis() - since)).coerceAtLeast(0L)`; launches `val job = scope.launch { delay(remainingMs); onInactivityDeadlineReached(job) }`; stores `inactivityJob = job`.
    - `onInactivityDeadlineReached(job: Job)`: acquires `stateLock`; if `inactivityJob !== job`, returns immediately (guards against stale job race); verifies `Connected`, `timerStatus != RUNNING`, and `timeoutMillis != null`; computes `elapsed = clockMillis() - since`; if `elapsed < timeoutMillis`, re-schedules for remaining time and returns; otherwise prepares disconnect atomically under `stateLock` (`resetSessionTrackingLocked(clearTelemetry = true, resetResistance = true, connectionState = ConnectionState.Disconnected, disconnectNotice = DisconnectNotice.InactivityTimeout(timeoutMinutes))`, stops inactivity timer) and invokes `client?.disconnect()` **outside** `stateLock`.
  - Hook points:
    - `onConnectionStateChanged(Connected)`: if `nextTimerStatus == TimerStatus.RUNNING` → `stopInactivityTimerLocked()`, else `resetInactivityTimerLocked()`.
    - `onConnectionStateChanged(Reconnecting / Disconnected / Error)` & `ensureClient()`: `stopInactivityTimerLocked()`.
    - `onTelemetry(...)`: after updating `nextTimerStatus` (console buttons + `cadenceRpm > 0`):
      - If `nextTimerStatus == TimerStatus.RUNNING` → `stopInactivityTimerLocked()`.
      - Else if `current.timerStatus == TimerStatus.RUNNING` (transitioned to `MANUAL_PAUSED` via console `STOP`) → `resetInactivityTimerLocked()`.
      - Else check clock-jump expiration: if `inactiveSinceMillis != null && timeoutMillis != null && clockMillis() - inactiveSinceMillis >= timeoutMillis`, perform auto-disconnect (releasing `stateLock` before `client?.disconnect()`), else `ensureInactivityTimerRunningLocked()`.
    - Auto-pause inside `startTimerLocked()` (when switching to `TimerStatus.AUTO_PAUSED`): call `resetInactivityTimerLocked()`.
    - `applyTargetResistanceLocked(...)` (called by `stepResistance` and `setResistance`): if connected and `timerStatus != TimerStatus.RUNNING`, call `resetInactivityTimerLocked()`.
    - `togglePause()`: when transitioning to `RUNNING` → `stopInactivityTimerLocked()`; when transitioning to `MANUAL_PAUSED` while connected → `resetInactivityTimerLocked()`.
    - `resetSession()`: resets to `IDLE`; if connected, call `resetInactivityTimerLocked()`.
- In `app/src/main/java/com/domex/bike/di/AppContainer.kt`:
  - Pass `autoDisconnectTimeout = preferencesRepository.preferences.map { it.autoDisconnectTimeout }.distinctUntilChanged()` to `RideSessionManager(...)`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.session.RideSessionManagerTest"`
Expected: PASS (all existing and new tests in `RideSessionManagerTest`).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/session/RideSessionState.kt \
        app/src/main/java/com/domex/bike/session/RideSessionManager.kt \
        app/src/main/java/com/domex/bike/di/AppContainer.kt \
        app/src/test/java/com/domex/bike/session/RideSessionManagerTest.kt
git commit -m "feat: add inactivity auto-disconnect timer and notice to RideSessionManager"
```

---

### Task 3: ViewModel, Settings Control, Connect Screen Banner & EN/DE/ES Strings

**Files:**
- Modify: `app/src/main/java/com/domex/bike/ui/RideViewModel.kt`
- Modify: `app/src/main/java/com/domex/bike/MainActivity.kt`
- Modify: `app/src/main/java/com/domex/bike/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/java/com/domex/bike/ui/connect/ConnectScreen.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/res/values-de/strings.xml`
- Modify: `app/src/main/res/values-es/strings.xml`
- Test: `app/src/test/java/com/domex/bike/ui/RideViewModelTest.kt`

**Interfaces:**
- Consumes:
  - `AutoDisconnectTimeout` & `UserPreferencesRepository.setAutoDisconnectTimeout(timeout)` (Task 1)
  - `DisconnectNotice`, `RideSessionState.disconnectNotice`, `RideSessionManager.dismissDisconnectNotice()` (Task 2)
- Produces:
  - `fun RideViewModel.setAutoDisconnectTimeout(timeout: AutoDisconnectTimeout)`
  - `fun RideViewModel.dismissDisconnectNotice()`
  - `SettingsScreen(..., onSelectAutoDisconnectTimeout: (AutoDisconnectTimeout) -> Unit)`
  - `ConnectScreen(..., onDismissDisconnectNotice: () -> Unit)`

- [ ] **Step 1: Write the failing unit tests in `RideViewModelTest.kt`**

Add to `app/src/test/java/com/domex/bike/ui/RideViewModelTest.kt`:
- `setAutoDisconnectTimeout_updatesAndPersistsPreference`:
  - Verify initial `viewModel.uiState.value.preferences.autoDisconnectTimeout == AutoDisconnectTimeout.TEN_MINUTES`.
  - Call `viewModel.setAutoDisconnectTimeout(AutoDisconnectTimeout.FIVE_MINUTES)` and `awaitUntil` UI state equals `FIVE_MINUTES`, asserting `prefsRepo.preferences.first().autoDisconnectTimeout == AutoDisconnectTimeout.FIVE_MINUTES`.
  - Call `viewModel.setAutoDisconnectTimeout(AutoDisconnectTimeout.OFF)` and assert both UI state and `prefsRepo` equal `OFF`.
- `dismissDisconnectNotice_clearsInactivityNoticeFromUiState`:
  - Construct `RideSessionManager` with `autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)` and `clockMillis = { testScheduler.currentTime }`.
  - Connect BLE (`viewModel.connectBle(bike)`), emit `ConnectionState.Connected(...)`, advance `300_000L`, `runCurrent()`.
  - Assert `viewModel.uiState.value.session.disconnectNotice == DisconnectNotice.InactivityTimeout(5)`.
  - Call `viewModel.dismissDisconnectNotice()`, `runCurrent()`.
  - Assert `viewModel.uiState.value.session.disconnectNotice == null`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ui.RideViewModelTest"`
Expected: FAIL with unresolved references `setAutoDisconnectTimeout` / `dismissDisconnectNotice`.

- [ ] **Step 3: Implement ViewModel methods, strings (EN/DE/ES), `SettingsScreen` control, `ConnectScreen` banner, and `MainActivity` plumbing**

- In `app/src/main/java/com/domex/bike/ui/RideViewModel.kt`:
  - Add `fun setAutoDisconnectTimeout(timeout: AutoDisconnectTimeout)` calling `preferencesRepository.setAutoDisconnectTimeout(timeout)` in `viewModelScope`.
  - Add `fun dismissDisconnectNotice()` delegating to `sessionManager.dismissDisconnectNotice()`.
- Add localized strings in all three `strings.xml` files:
  - `values/strings.xml`:
    - `disconnect_notice_inactivity_title`: `Disconnected Automatically`
    - `disconnect_notice_inactivity_message`: `Disconnected after %1$d min of inactivity to free the bike.`
    - `action_dismiss`: `Dismiss`
    - `settings_auto_disconnect_label`: `Auto-disconnect on inactivity`
    - `auto_disconnect_off`: `Off`
    - `auto_disconnect_minutes`: `%1$d min`
  - `values-de/strings.xml`:
    - `disconnect_notice_inactivity_title`: `Automatisch getrennt`
    - `disconnect_notice_inactivity_message`: `Nach %1$d Min. Inaktivität getrennt, um das Fahrrad freizugeben.`
    - `action_dismiss`: `Schließen`
    - `settings_auto_disconnect_label`: `Automatisch trennen bei Inaktivität`
    - `auto_disconnect_off`: `Aus`
    - `auto_disconnect_minutes`: `%1$d Min.`
  - `values-es/strings.xml`:
    - `disconnect_notice_inactivity_title`: `Desconexión automática`
    - `disconnect_notice_inactivity_message`: `Desconectado tras %1$d min de inactividad para liberar la bicicleta.`
    - `action_dismiss`: `Cerrar`
    - `settings_auto_disconnect_label`: `Desconexión automática por inactividad`
    - `auto_disconnect_off`: `No`
    - `auto_disconnect_minutes`: `%1$d min`
- In `app/src/main/java/com/domex/bike/ui/settings/SettingsScreen.kt`:
  - Add `onSelectAutoDisconnectTimeout: (AutoDisconnectTimeout) -> Unit` parameter.
  - Inside the `"ride_preferences"` `SettingsSectionCard`, below the Primary Ride Stat `FlowRow`, add a `HorizontalDivider`, section label `R.string.settings_auto_disconnect_label`, and a `SingleChoiceSegmentedButtonRow` over `AutoDisconnectTimeout.entries` using `R.string.auto_disconnect_off` for `OFF` and `stringResource(R.string.auto_disconnect_minutes, timeout.timeoutMinutes!!)` for timed options (with `maxLines = 1`, `overflow = TextOverflow.Ellipsis`).
- In `app/src/main/java/com/domex/bike/ui/connect/ConnectScreen.kt`:
  - Add `onDismissDisconnectNotice: () -> Unit` parameter.
  - In the `else` branch (when `!isConnectingOrInit`), if `uiState.session.disconnectNotice != null`, emit `item(key = "disconnect_notice")` rendering `DisconnectNoticeBannerCard(notice, onDismiss = onDismissDisconnectNotice)`.
  - Style `DisconnectNoticeBannerCard` as a calm informational `Card` (`containerColor = MaterialTheme.colorScheme.secondaryContainer`, content in `onSecondaryContainer`, `RoundedCornerShape(16.dp)`) with `Icons.Rounded.TimerOff`, title (`disconnect_notice_inactivity_title`), message (`disconnect_notice_inactivity_message`), and a `TextButton` (`action_dismiss`).
- In `app/src/main/java/com/domex/bike/MainActivity.kt`:
  - Pass `onSelectAutoDisconnectTimeout = viewModel::setAutoDisconnectTimeout` and `onDismissDisconnectNotice = viewModel::dismissDisconnectNotice` through `DomexBikeShell` to `SettingsScreen` and `ConnectScreen`.

- [ ] **Step 4: Run full unit test suite and debug APK build**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: PASS — all unit tests pass and `:app:assembleDebug` succeeds with zero warnings/errors introduced.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/ui/RideViewModel.kt \
        app/src/main/java/com/domex/bike/MainActivity.kt \
        app/src/main/java/com/domex/bike/ui/settings/SettingsScreen.kt \
        app/src/main/java/com/domex/bike/ui/connect/ConnectScreen.kt \
        app/src/main/res/values/strings.xml \
        app/src/main/res/values-de/strings.xml \
        app/src/main/res/values-es/strings.xml \
        app/src/test/java/com/domex/bike/ui/RideViewModelTest.kt
git commit -m "feat: expose auto-disconnect setting and Connect screen inactivity banner"
```
