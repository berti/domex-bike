# Auto-Disconnect on Inactivity — Design Spec

**Date:** 2026-12-22  
**Scope:** Small change (preferences, session lifecycle, Settings & Connect UI, EN/DE/ES strings, and JVM unit tests)

---

## Intent & Why

Domyos bikes use a single-connection Microchip/ISSC BLE UART module that stops advertising while a phone is connected. If a rider finishes a workout—or pauses or connects without pedaling—and walks away while still within Bluetooth range at home, the bike stays locked to that phone so nobody else in the household can discover or connect to it. Meanwhile, the connected phone continues polling BLE every 300 ms and holding the screen awake while the app is open. Automatically disconnecting after configurable inactivity releases the bike cleanly and stops background battery/screen drain.

---

## Goals, Non-Goals, and Anti-Goals

### Goals
- Automatically disconnect the bike after a configurable period of inactivity whenever connected and not actively riding (`IDLE`, `AUTO_PAUSED`, or `MANUAL_PAUSED`).
- Add an **Auto-disconnect** preference in **Settings → Ride** with **Off**, **5 min**, **10 min (default)**, and **30 min**.
- Return cleanly to the Connect screen on auto-disconnect (automatically stopping `RideSessionService`, removing the ongoing notification, and clearing `FLAG_KEEP_SCREEN_ON`) and show a persistent, dismissible informational banner explaining why the bike disconnected.
- Apply identically to both real BLE and Demo (`SimulatedBikeClient`) sessions.

### Non-Goals
- Showing or saving a workout summary after auto-disconnect (session stats reset to zero, matching manual disconnect).
- Making the existing 5-second auto-pause configurable.
- Posting a separate post-disconnect Android notification.
- Adding Android `AlarmManager` wakeups or extra background permissions.

### Anti-Goals
- Disconnecting while actively riding (`TimerStatus.RUNNING`) or disconnecting unexpectedly mid-tap right when a user adjusts resistance or changes the timeout in Settings.
- Presenting an inactivity disconnect as a red `ConnectionState.Error` (it is expected behavior, not a BLE failure).
- Leaving the foreground service or screen wake flag active after auto-disconnect.

---

## Constraints

- **Pure-Kotlin session layer:** `RideSessionManager` has no Android dependencies and uses injected `clockMillis` + `CoroutineScope` for deterministic JVM unit testing.
- **Preferences storage:** `UserPreferencesRepository` stores enum preferences by `.name` in Jetpack DataStore with safe fallback defaults.
- **Service lifecycle:** `RideSessionService` already observes `sessionManager.state` and calls `stopForegroundAndSelf()` when `connectionState` transitions to `ConnectionState.Disconnected` after an active session.
- **Locales:** All user-facing strings must be added across `values` (English), `values-de` (German), and `values-es` (Spanish).

---

## Approaches Considered

### Approach 1: Inactivity Timer Inside `RideSessionManager` *(Selected)*
Pass the auto-disconnect timeout preference flow into `RideSessionManager` (wired in `AppContainer`, with a sensible default parameter for unit tests). `RideSessionManager` tracks when inactivity began using `clockMillis`, schedules a coroutine for the remaining time (also checking elapsed time on telemetry/state updates to guard against timer drift), disconnects the active client on expiration, and stores a `disconnectNotice` on `RideSessionState`. `RideSessionService` stops itself automatically when `connectionState` becomes `Disconnected`.
- **Trade-offs:** Adds one lightweight preference input to `RideSessionManager`, in exchange for keeping all session timer logic (5 s auto-pause and inactivity auto-disconnect) in one lock-safe, pure-Kotlin class with fast deterministic JVM tests.

### Approach 2: Inactivity Timer Inside `RideSessionService`
Run the inactivity countdown inside `RideSessionService`, which already combines `sessionManager.state` and `preferencesRepository.preferences`, calling `sessionManager.disconnect()` on expiration.
- **Trade-offs:** Keeps `RideSessionManager` unaware of preferences and simplifies Android-only side effects, but splits timer logic across two layers, introduces race risks with `RideSessionManager`'s internal `stateLock` and reconnect transitions, and is much harder to unit-test.

### Ruled Out: Android `AlarmManager` Wakeup
Overkill because `RideSessionService` already runs as an active foreground service while connected, and comparing `clockMillis() - inactiveSinceMillis` handles minor sleep drift cleanly without extra alarm plumbing.

**Decision:** Selected **Approach 1** for single-source-of-truth session management, clean testability, and automatic integration with `RideSessionService`.

---

## Decided Behavior & Design

- **Preference (`AutoDisconnectTimeout`):** Enum with `OFF`, `FIVE_MINUTES`, `TEN_MINUTES` *(default)*, and `THIRTY_MINUTES`. Exposed in `SettingsScreen` inside the **Ride** card using the existing `SingleChoiceSegmentedButtonRow` pattern.
- **Inactive states:** All three non-running connected states—`IDLE`, `AUTO_PAUSED`, and `MANUAL_PAUSED`—share the exact same auto-disconnect timer. Entering `RUNNING` cancels the timer. During `ConnectionState.Reconnecting`, the inactivity timer is cleared/paused while the BLE reconnect loop runs, and restarts fresh if reconnection lands in a non-running state.
- **Countdown resets *(proposed & confirmed defaults)*:** Resuming/starting to ride (`RUNNING`), manual resistance adjustments (`stepResistance` / `setResistance`), manual pause/resume toggles, session reset (`resetSession`), and changing the Auto-disconnect preference in Settings all reset the inactivity start timestamp so users aren't surprised mid-interaction.
- **Expiration & Connect Screen notice:** When `clockMillis() - inactiveSinceMillis >= timeoutMillis` while `Connected` and not `RUNNING`, `RideSessionManager` disconnects the active client, resets session state to `ConnectionState.Disconnected`, and sets `disconnectNotice` (e.g. `DisconnectNotice.InactivityTimeout(timeoutMinutes)`). `ConnectScreen` shows a calm, dismissible informational banner card (distinct from `ErrorBannerCard`, with a Dismiss button, keeping `LastBikeCard` directly available below for one-tap reconnect). The notice is also cleared automatically on scan start, connect (BLE or Demo), or manual disconnect.
- **Demo mode *(proposed & confirmed default)*:** Works identically with `SimulatedBikeClient` so the feature is easy to exercise without hardware.

---

## Left to the Builder

- Exact internal timer/job structure and `stateLock` synchronization inside `RideSessionManager` (ensuring clean cancellation on disconnect, reconnect, client switch, and `OFF` selection, plus deadline re-check on incoming telemetry).
- Exact Material 3 card styling, icon choice, and localized copy (`values`, `values-de`, `values-es`) for the Settings control and Connect screen banner.
- Unit tests in `UserPreferencesRepositoryTest`, `RideSessionManagerTest`, and `RideViewModelTest` covering all three inactive states, `OFF`, interaction resets, mid-session preference changes, notice dismissal/auto-clear, and Demo mode.
