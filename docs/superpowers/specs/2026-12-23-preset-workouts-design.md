# Preset Workouts — Design Specification

**Date:** 2026-12-23  
**Project:** `domex-bike` (Android / Kotlin / Jetpack Compose)  
**Scope:** Project (multi-subsystem feature)

---

## 1. Intent & Why

Today, `domex-bike` connects to a Domyos E-Seat (15-level motorized magnetic resistance over BLE) and lands straight in a zero-friction free ride. Adding built-in **preset workouts** gives riders structured, scientifically grounded training sessions where the bike automatically adjusts resistance over time while the app guides target cadence — without taking away the instant "connect and pedal" free-ride experience.

This design builds on exercise physiology literature (ACSM stationary cycling guidelines, Buchheit & Laursen's HIIT framework) and empirical power-pedal calibration data for 15-level Domyos magnetic bikes (`qdomyos-zwift` `profile_v2`), where each resistance step represents roughly a **+14–16% geometric increase in torque/power** (from ~5.0 Nm at Level 1 to ~35.9 Nm at Level 15).

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- Preserve zero-friction free ride as the default immediately upon connecting.
- Provide a curated catalog of **5 physiologically distinct built-in workouts** (*Zone 2 Endurance*, *Rolling Hills*, *Hill Pyramid*, *4×4 Cardio Intervals*, *Quick HIIT 40/20*).
- Give riders clear per-segment expectations via **automatic bike resistance (`1..15`)** plus **target cadence ranges (RPM)** and **phase labels**.
- Allow **guardrailed pre-ride customization** of **Duration** and **Difficulty** per workout, restricting choices to bounds that preserve each workout's physiological purpose.
- Allow **mid-ride resistance nudging (`+`/`-`)** as a **live offset for the remaining workout**, with the delta clearly visible next to the current resistance and a safety guardrail preventing positive offsets from ruining warm-up, recovery, or cool-down segments.
- Provide **configurable audio and vibration cues** on segment transitions and completion.
- Return bike resistance smoothly to `1` when a workout finishes or is ended early, and show an **End-of-Workout Summary** with compiled workout stats.
- Support all 4 existing device layouts cleanly: portrait phone, landscape phone, portrait tablet, and landscape tablet, plus EN/DE/ES localization.

### Non-Goals (explicitly deferred)
- Custom user-authored workouts or a workout editor.
- Persistent workout history, free-ride history, or Health Connect export (planned for a future feature; `WorkoutSummary` should be modeled cleanly so it can feed history/export later).
- Closed-loop ERG (watt-target) or HR-target resistance control.
- Modifying `DomyosProtocol.estimateWatts` (existing `v1` formula stays unchanged in this feature).

### Anti-Goals
- **No friction on connect:** Users must never be forced through a workout picker or modal after connecting.
- **No fighting the bike mid-ride:** Manually lowering resistance must not snap back up seconds later on the next segment.
- **No broken workout extremes:** Customization must never stretch short HIIT intervals into long grinds, shrink warm-up/cool-down to unsafe durations, collapse work onto recovery, or flatten distinct peaks against Level 15.

---

## 3. Constraints

- **Hardware:** Domyos BLE protocol (`DomyosProtocol`) controls discrete resistance `1..15` (`MIN_RESISTANCE = 1`, `MAX_RESISTANCE = 15`) and reports `cadenceRpm`, `speedKmh`, `resistance`, `calories`, `distanceKm`, `heartRateBpm`, and `estimatedWatts`.
- **Architecture:** `RideSessionManager` and the new `workout` domain package must remain **pure Kotlin** (no Android framework dependencies) so all workout logic is deterministically JVM unit-testable with fake clocks.
- **Existing hooks:** Extend `ResistanceSource` in `app/src/main/java/com/domex/bike/session/ResistanceController.kt`.
- **Android manifest:** Add `<uses-permission android:name="android.permission.VIBRATE" />` for vibration cues.
- **Localization:** Maintain string parity across `values`, `values-de`, and `values-es`.
- **Demo mode:** Preset workouts must work identically on both real BLE bikes and `SimulatedBikeClient` (Demo mode).

---

## 4. Architectural Approaches Considered

### Approach 1 — Pure-Kotlin `WorkoutEngine` inside `RideSessionManager` + Separate Android `WorkoutCuePlayer` *(Selected)*
- Parametric, phase-aware preset templates in `com.domex.bike.workout` generate concrete `WorkoutPlan` instances for any valid `(duration, difficulty)` pair.
- `RideSessionManager` owns `WorkoutEngine` under its existing `stateLock` and 1-second running timer loop (`startTimerLocked`), extends `ResistanceSource` (`Manual` vs `Workout`), exposes `activeWorkout` and `completedWorkoutSummary` inside `RideSessionState`, and emits one-shot `WorkoutCueEvent`s via a `SharedFlow`.
- An Android-only `WorkoutCuePlayer` owned by `RideSessionService` observes `workoutCueEvents` and DataStore cue preferences to play tones (`ToneGenerator`) and haptics (`Vibrator`), working reliably even if the screen dims or the app briefly backgrounds.
- **Why chosen:** Single source of truth under `stateLock` (zero clock drift or pause/reconnect/auto-disconnect races), clean separation between workout-driven resistance commands and manual user offset taps, and 100% pure-Kotlin JVM testability.

### Approach 2 — External `WorkoutCoordinator` Observing `RideSessionManager` Flows *(Rejected)*
- A separate class watches `sessionManager.state` and calls `setResistance(...)` on segment boundaries.
- **Why rejected:** Fights `RideSessionManager`'s existing design (which treats all `setResistance` calls as manual input with optimistic windows and inactivity timer resets), risks async 1-tick races across pause/reconnect/reset, and splits workout-scoped stats away from telemetry ingestion.

---

## 5. Workout Domain & Catalog Design (`com.domex.bike.workout`)

### 5.1 Core Types
- `WorkoutPresetId`: `ENDURANCE`, `ROLLING_HILLS`, `HILL_PYRAMID`, `CARDIO_4X4`, `QUICK_HIIT`
- `WorkoutPhase`: `WARMUP`, `STEADY`, `TEMPO`, `CLIMB`, `HARD`, `RECOVERY`, `COOLDOWN`
  - Helper `isRestPhase`: `true` for `RECOVERY`, `COOLDOWN`; `false` for `WARMUP`, `STEADY`, `TEMPO`, `CLIMB`, `HARD`.
- `WorkoutDifficulty`: `EASIER`, `STANDARD`, `HARDER`, `PEAK` (each preset declares its supported difficulty options and exact level delta so no preset breaks its physiological profile).
- `WorkoutDurationOption(val id: String, val totalMinutes: Int, val repeatCountHint: Int? = null)` (e.g., `28m` / `3×`, `35m` / `4×`, `42m` / `5×`, mapped to localized labels in the UI layer).
- `WorkoutSegment`:
  - `phase: WorkoutPhase`
  - `durationSeconds: Int`
  - `plannedResistance: Int` (`1..15`)
  - `cadenceRange: IntRange` (e.g., `85..95`)
  - `intervalIndex: Int?` and `intervalCount: Int?` (set on repeated work intervals, e.g., `2` of `4` for `HARD 2/4`, `null` for non-repeating segments)
- `WorkoutPlan`:
  - `presetId: WorkoutPresetId`
  - `difficulty: WorkoutDifficulty`
  - `totalDurationSeconds: Int`
  - `segments: List<WorkoutSegment>` (non-empty; sum of `durationSeconds == totalDurationSeconds`)
- `WorkoutPreset`:
  - Metadata (`id`, string resource keys or pure-Kotlin IDs mapped in UI to localized strings), `defaultDurationId`, `durationOptions`, `defaultDifficulty = STANDARD`, `difficultyOptions`, and `buildPlan(durationId, difficulty): WorkoutPlan`.
  - *(Design call)* Keep Android `@StringRes` IDs out of `com.domex.bike.workout` (map `WorkoutPresetId`, `WorkoutPhase`, and `WorkoutDifficulty` to string resources in UI layer) so the workout domain stays 100% pure Kotlin.

### 5.2 Curated 5-Preset Catalog

All presets keep default (`STANDARD`) peaks around Levels `6–12` (leaving headroom below Level 15 for `HARDER`/`PEAK` and mid-ride `+` offsets) and keep `WARMUP`/`RECOVERY`/`COOLDOWN` anchored low.

1. **Zone 2 Endurance (`ENDURANCE`)** — Steady aerobic base
   - **Structure:** Warm-up (`3m`: 90s @ Lvl 3 + 90s @ Lvl 4, `75–85 RPM`) → Steady Main (`80–90 RPM`, standard Lvl `6`) → Cool-down (`3m`: Lvl `2`, `70–80 RPM`).
   - **Durations (scales main block only):** `20m` (14m main), `30m` *(default, 24m main)*, `45m` (39m main), `60m` (54m main).
   - **Difficulties (work offset):** `EASIER (-2)` [main Lvl 4; warm-up 2→3], `STANDARD (0)` [main Lvl 6; warm-up 3→4], `HARDER (+1)` [main Lvl 7; warm-up 3→5], `PEAK (+2)` [main Lvl 8; warm-up 3→5]. Cool-down stays Lvl `2`.

2. **Rolling Hills (`ROLLING_HILLS`)** — Undulating tempo waves
   - **Structure:** Warm-up (`3m`: 90s @ Lvl 3 + 90s @ Lvl 4, `75–85 RPM`) → `N` cycles of 6 min (`2m TEMPO @ Lvl 7, 80–90 RPM` → `2m CLIMB @ Lvl 10, 70–80 RPM` → `2m RECOVERY @ Lvl 5, 80–90 RPM`) → Cool-down (`3m`: Lvl `2`, `70–80 RPM`).
   - **Durations (scales repeat count `N`):** `24m` (`3×`), `30m` *(default, `4×`)*, `36m` (`5×`), `42m` (`6×`).
   - **Difficulties:** `EASIER (-2)` [tempo 5, climb 8, valley 4], `STANDARD (0)` [tempo 7, climb 10, valley 5], `HARDER (+2)` [tempo 9, climb 12, valley 5], `PEAK (+3)` [tempo 10, climb 13, valley 5]. Warm-up stays 3→4 (2→3 on `EASIER`), cool-down stays `2`.

3. **Hill Pyramid (`HILL_PYRAMID`)** — Progressive seated climb & descent
   - **Structure:** Warm-up (`4m`: 2m @ Lvl 3 + 2m @ Lvl 5, `75–85 RPM`) → 7-step symmetric pyramid (`TEMPO Lvl 7 @ 75–85 RPM` → `CLIMB Lvl 9 @ 70–80 RPM` → `CLIMB Lvl 11 @ 65–75 RPM` → `CLIMB Lvl 12 @ 65–75 RPM` → `CLIMB Lvl 11 @ 65–75 RPM` → `CLIMB Lvl 9 @ 70–80 RPM` → `TEMPO Lvl 7 @ 75–85 RPM`) → Cool-down (`4m`: Lvl `2`, `70–80 RPM`).
   - **Durations (scales step lengths within sound bounds):**
     - `22m`: `[2, 2, 2, 2, 2, 2, 2]` min (14m main + 4m + 4m)
     - `30m` *(default)*: `[3, 3, 3, 4, 3, 3, 3]` min (22m main + 4m + 4m)
     - `38m`: `[4, 4, 4, 6, 4, 4, 4]` min (30m main + 4m + 4m)
   - **Difficulties:** `EASIER (-2)` [5→7→9→10→9→7→5], `STANDARD (0)` [7→9→11→12→11→9→7], `HARDER (+1)` [8→10→12→13→12→10→8], `PEAK (+2)` [9→11→13→14→13→11→9]. Warm-up stays 3→5 (2→4 on `EASIER`), cool-down stays `2`.

4. **4×4 Cardio Intervals (`CARDIO_4X4`)** — Norwegian VO₂max long intervals
   - **Structure:** Warm-up (`5m`: 3m @ Lvl 3 + 2m @ Lvl 5, `75–85 RPM`) → `N` hard bouts of `4m HARD @ Lvl 11, 85–95 RPM` separated by `(N - 1)` bouts of `3m RECOVERY @ Lvl 3, 70–80 RPM` (no redundant recovery after the final hard bout since cool-down follows immediately) → Cool-down (`5m`: Lvl `2`, `70–80 RPM`).
   - **Durations (scales repeat count `N`):** `28m` (`3×4`), `35m` *(default, `4×4`)*, `42m` (`5×4`).
   - **Difficulties:** `EASIER (-2)` [hard 9, recovery 3], `STANDARD (0)` [hard 11, recovery 3], `HARDER (+2)` [hard 13, recovery 4], `PEAK (+3)` [hard 14, recovery 4]. Warm-up stays 3→5 (2→4 on `EASIER`), cool-down stays `2`.

5. **Quick HIIT 40/20 (`QUICK_HIIT`)** — Short-interval VO₂max bursts
   - **Structure:** Warm-up (`4m`: 2m @ Lvl 3 + 2m @ Lvl 5, `80–90 RPM`) → `N` × (`40s HARD @ Lvl 11, 90–105 RPM` + `20s RECOVERY @ Lvl 3, 70–80 RPM`) → Cool-down (`4m`: Lvl `2`, `70–80 RPM`).
   - **Durations (scales repeat count `N`, never stretches 40s/20s):** `16m` (`8×`), `20m` *(default, `12×`)*, `24m` (`16×`), `28m` (`20×`).
   - **Difficulties:** `EASIER (-2)` [hard 9, recovery 3], `STANDARD (0)` [hard 11, recovery 3], `HARDER (+2)` [hard 13, recovery 4], `PEAK (+3)` [hard 14, recovery 4]. Warm-up stays 3→5 (2→4 on `EASIER`), cool-down stays `2`.

---

## 6. Runtime Behavior & Session Lifecycle

### 6.1 Resistance & Mid-Ride Live Offset Rules
- Every segment `s` has a `plannedResistance` (`1..15`). `WorkoutEngine` tracks:
  - `liveResistanceOffset: Int` (initial `0`) — the rider's workout-wide offset.
  - `currentSegmentOverrideResistance: Int?` (initial `null`, cleared automatically on every segment transition) — used only when the rider nudges resistance while inside an already-capped `RECOVERY` or `COOLDOWN` segment.
- **Effective resistance for any segment `s`:**
  - Positive-offset capping applies specifically to `RECOVERY` and `COOLDOWN` (`s.phase.isRestPhase`: `RECOVERY`, `COOLDOWN`), **not** `WARMUP` (so nudging resistance up during a 2-step warm-up preserves a monotonic ramp rather than dropping back down on warm-up step 2).
  - Uncapped formula: `raw = (s.plannedResistance + liveResistanceOffset).coerceIn(1, 15)`.
  - If `liveResistanceOffset > 0` AND `s.phase.isRestPhase`:
    `baseEffective = minOf(raw, maxOf(s.plannedResistance, REST_PHASE_POSITIVE_OFFSET_CAP))` where `REST_PHASE_POSITIVE_OFFSET_CAP = 5`.
  - Otherwise: `baseEffective = raw`.
  - For the currently active segment, if `currentSegmentOverrideResistance != null`, use `currentSegmentOverrideResistance`; otherwise use `baseEffective`.
- **When the rider taps `+` or `-` mid-workout** (`stepResistance(delta)`):
  - Compute `desired = (currentEffective + delta).coerceIn(1, 15)`.
  - Check whether the current segment is a **capped rest phase**: `currentSegment.phase.isRestPhase && liveResistanceOffset > 0 && (currentSegment.plannedResistance + liveResistanceOffset) > maxOf(currentSegment.plannedResistance, REST_PHASE_POSITIVE_OFFSET_CAP)`.
    - **If currently inside a capped rest phase:** set `currentSegmentOverrideResistance = desired` and **leave `liveResistanceOffset` unchanged**. This guarantees tapping `+`/`-` during a capped recovery/cool-down responds monotonically without accidentally lowering or slashing upcoming work intervals.
    - **Otherwise (any work phase, any warm-up segment, or any uncapped rest phase):** set `currentSegmentOverrideResistance = null` and `liveResistanceOffset = desired - currentSegment.plannedResistance`.
  - Commands the bike via `client.requestResistance(desired)` and resets the inactivity timer if not `RUNNING` (matching existing behavior).
- **Displayed delta badge:** Next to the resistance number (e.g. `9` `-1`), always show `currentEffective - currentSegment.plannedResistance` whenever non-zero, so the badge always reflects the exact difference from the current segment's planned target.
- **Profile chart reflects live offset:** Upcoming bars on the active workout profile chart render at their `baseEffective` resistance (with `liveResistanceOffset` and the `RECOVERY`/`COOLDOWN` cap applied) so the rider is never surprised by the next segment.
- **BLE convergence vs. physical bike console resistance buttons:** *(Design call)*
  - Because `DomyosBleBikeClient` polls every 300 ms with a 1,000 ms response timeout and retries failed writes once, a single retried `forceResistance` command can exceed `OPTIMISTIC_RESISTANCE_WINDOW_MS = 1_500L`. Therefore, an unacknowledged transition must **never** be misread as a manual offset change.
  - `RideSessionManager` tracks `workoutResistanceSettled: Boolean` and `workoutResistanceRetryCount: Int` whenever a workout commands a new resistance `desired`:
    - While `!workoutResistanceSettled`: telemetry reporting the old resistance does **not** mutate `liveResistanceOffset`. As soon as telemetry reports `sample.resistance == desired`, `workoutResistanceSettled` becomes `true`. If the optimistic window expires and telemetry still reports `sample.resistance != desired`, `RideSessionManager` re-sends `requestResistance(desired)` up to `MAX_WORKOUT_RESISTANCE_RETRIES = 2` times (spaced by `OPTIMISTIC_RESISTANCE_WINDOW_MS`); if still unacknowledged after retries, `targetResistance` remains `desired` (showing the existing "Adjusting X → Y" hint) without corrupting `liveResistanceOffset`.
    - Once `workoutResistanceSettled == true` and outside the optimistic window: if `sample.resistance` actively changes to a new value (`sample.resistance != targetResistance`), treat it as a genuine physical bike console button press and apply `stepResistance(sample.resistance - targetResistance)` so the workout respects the rider's console input instead of fighting them back.

### 6.2 Starting, Pausing, Reconnecting, Resetting, Ending, and Completing
- **Starting a workout (`startWorkout(plan)`):**
  - Requires `ConnectionState.Connected`.
  - Sets `ResistanceSource.Workout(plan.presetId)`, initializes `WorkoutEngine` at segment `0`, `elapsedWorkoutSeconds = 0`, `liveResistanceOffset = 0`, clears any prior `completedWorkoutSummary`, and sends `client.requestResistance(segment0.plannedResistance)`.
  - Preserves current `timerStatus` and cumulative free-ride session stats:
    - If `IDLE` / `AUTO_PAUSED` / `MANUAL_PAUSED`: workout waits until pedaling begins or Resume is tapped.
    - If already `RUNNING`: workout begins ticking on the next 1-second timer tick.
  - Starting a new workout while another is active replaces the active workout (UI asks for confirmation if the current workout has `elapsedWorkoutSeconds > 0`).
- **Pausing & Auto-Pausing:**
  - The workout clock advances **only** inside `RideSessionManager`'s existing 1-second `RUNNING` timer tick.
  - `AUTO_PAUSED` (5s at 0 RPM), `MANUAL_PAUSED` (app Pause or console `STOP`), and `ConnectionState.Reconnecting` all freeze the workout clock automatically and resume cleanly from the exact second when riding resumes.
  - Inactivity auto-disconnect continues to work identically across `IDLE` / `AUTO_PAUSED` / `MANUAL_PAUSED`.
- **BLE Reconnect recovery:**
  - When transitioning from `Reconnecting` back to `Connected` while a workout is active, `RideSessionManager` re-sends the active segment's current effective resistance to the bike so the hardware matches the workout state.
- **Reset (`resetSession()` while a workout is active):**
  - Resets ride session counters (`elapsedSeconds = 0`, `sessionDistanceKm = 0.0`, `sessionCalories = 0`, `timerStatus = IDLE`) **and restarts the current workout from `0:00`** (segment `0`, `liveResistanceOffset = 0`, workout-scoped stats zeroed, bike resistance commanded to segment `0`'s planned level).
  - Confirmation dialog explicitly states that session stats will be reset and the current workout will restart from `0:00`.
- **Ending early (`endWorkout()`):**
  - Triggered from the **End** button on the Active Workout Strip (after a confirmation dialog if `elapsedWorkoutSeconds > 0`; immediate if `0`).
  - Stops the workout, sets `ResistanceSource.Manual`, commands bike resistance to `1` (`MIN_RESISTANCE`), keeps cumulative ride session stats (`elapsedSeconds`, `sessionDistanceKm`, `sessionCalories`) intact in free ride, and:
    - If `elapsedWorkoutSeconds > 0`: populates `completedWorkoutSummary` (`completed = false`) to show the End-of-Workout Summary dialog.
    - If `elapsedWorkoutSeconds == 0`: exits silently back to free ride (no empty summary).
- **Natural completion (final segment reaches `0`):**
  - Emits `WorkoutCueEvent.WorkoutCompleted`, clears `activeWorkout`, sets `ResistanceSource.Manual`, commands bike resistance to `1`, keeps cumulative ride session stats running in free ride, and populates `completedWorkoutSummary` (`completed = true`) to show the End-of-Workout Summary dialog.
- **Disconnect (manual, error, or inactivity auto-disconnect):**
  - Clears both `activeWorkout` and `completedWorkoutSummary` and resets `ResistanceSource.Manual`.

### 6.3 Workout-Scoped Summary Metrics (`WorkoutSummary`)
Tracked inside `WorkoutEngine` during `RUNNING` ticks while the workout is active:
- `presetId: WorkoutPresetId`
- `difficulty: WorkoutDifficulty`
- `completed: Boolean` (finished naturally vs. ended early)
- `elapsedSeconds: Int` and `plannedDurationSeconds: Int`
- `distanceKm: Double` (sum of positive telemetry distance deltas during the workout)
- `calories: Int` (sum of positive telemetry calorie deltas during the workout)
- `averageCadenceRpm: Int` (rounded mean of `cadenceRpm` across ticks with `cadenceRpm > 0`; `0` if none)
- `averageResistance: Double` (mean of effective target resistance across workout ticks, displayed to 1 decimal e.g. `7.4`)
- `averageEstimatedWatts: Int` (rounded mean of `estimatedWatts` across ticks with `cadenceRpm > 0`; `0` if none)

---

## 7. Audio & Vibration Transition Cues

### 7.1 User Preferences (`UserPreferences` & DataStore)
Add two independent boolean preferences in `UserPreferences` / `UserPreferencesRepository`:
- `workoutSoundCuesEnabled: Boolean = true`
- `workoutVibrationCuesEnabled: Boolean = true`

Exposed in `SettingsScreen` under **Ride Preferences** as two switches (*Workout sound cues* and *Workout vibration cues*). *(Design call: enabled by default so riders get immediate feedback without digging into settings, and independently toggleable because sound helps on the console while vibration helps in hand.)*

### 7.2 Cue Events & Android Player (`WorkoutCuePlayer`)
`RideSessionManager` exposes `workoutCueEvents: SharedFlow<WorkoutCueEvent>` (extra buffer capacity, non-suspending `tryEmit`):
- `CountdownTick(secondsRemaining: Int)` — emitted at `3`, `2`, `1` seconds remaining in a segment (only when the segment duration is `> 5s`, avoiding noise on tiny segments; applies to all catalog segments including 20s HIIT recoveries).
- `SegmentChanged(phase: WorkoutPhase, targetResistance: Int, isHarder: Boolean)` — emitted when transitioning into the next segment.
- `WorkoutCompleted` — emitted when the final segment finishes naturally.

`WorkoutCuePlayer` (Android-only, instantiated & observed inside `RideSessionService` alongside `sessionManager.state`):
- Plays short, unobtrusive tones via `ToneGenerator` (`AudioManager.STREAM_NOTIFICATION` or `STREAM_MUSIC`, gracefully catching runtime failures if audio hardware is unavailable) when `workoutSoundCuesEnabled` is true:
  - Soft short pip on `CountdownTick`
  - Distinct rising/falling confirmation tone on `SegmentChanged`
  - Pleasant multi-pip chime on `WorkoutCompleted`
- Plays short `VibrationEffect` waveforms via `VibratorManager` (API 31+) / `Vibrator` (API < 31) when `workoutVibrationCuesEnabled` is true and the device has a vibrator:
  - Subtle tick on `CountdownTick`
  - Crisp pulse on `SegmentChanged`
  - Double pulse on `WorkoutCompleted`
- Properly releases `ToneGenerator` in `RideSessionService.onDestroy()`.

---

## 8. UI & Navigation Design

### 8.1 Navigation & Entry Point
- **Ride top app bar (`RideScreen`):** Add a **Workouts** action next to Settings and Disconnect:
  - Portrait phone (`PORTRAIT_PHONE`): icon-only `IconButton` (e.g. `Icons.Rounded.FitnessCenter` or `Icons.Rounded.ShowChart`) so the top bar stays uncluttered.
  - Landscape phone & Tablet (`LANDSCAPE_PHONE`, `TABLET`): `TextButton` with icon + label ("Workouts"), matching the existing responsive Disconnect action pattern.
  - Disabled while `ConnectionState.Reconnecting`? *(Design call: allow browsing/opening while connected; disable Start Workout button while reconnecting.)*
- **Full-screen Workouts overlay (`WorkoutPickerScreen`):** Managed in `RideViewModel` / `DomexBikeShell` cleanly just like `showSettings` (`showWorkoutPicker: Boolean`, automatically closed on disconnect).

### 8.2 Full-Screen Workout Picker & Customizer (`WorkoutPickerScreen`)
- **Phone (Portrait & Landscape) — Two-Step Flow:**
  1. **Catalog List:** Vertical list of all 5 preset cards. Each card shows: preset title, default duration, concise goal tagline, resistance range (e.g. `3–11`), cadence hint (e.g. `85–95 RPM`), and a mini color-coded profile bar chart.
  2. **Customize & Start:** Tapping a preset opens the detail step (back arrow returns to Catalog List) with:
     - Large live-updating color-coded profile chart (green = warm-up/recovery/cool-down, sky = steady/tempo, amber = climb/hard).
     - Human-readable structure summary (e.g. `5m warm-up · 4×(4m @ 11, 85–95 RPM / 3m @ 3) · 5m cool-down`).
     - Guardrailed **Duration** `FlowRow` of `FilterChip`s (only valid options for that preset).
     - Guardrailed **Difficulty** `FlowRow` of `FilterChip`s (`Easier`, `Standard`, `Harder`, `Peak`) showing the resulting peak/work resistance range and noting that recovery stays low.
     - Prominent **Start Workout** button at the bottom.
- **Tablet — Two-Pane Split:**
  - Left pane (~43%): Catalog List with selected preset highlighted.
  - Right pane (~57%): Live Profile Preview + guardrailed Duration & Difficulty chips + Start Workout button.
- *(Design call)* If a workout is already active and has `elapsedWorkoutSeconds > 0`, tapping **Start Workout** in the picker shows a confirmation dialog ("Replace current workout?") before switching.

### 8.3 Active Workout on `RideScreen`
When `activeWorkout == null` (free ride), `RideScreen` is **completely unchanged** from today.

When `activeWorkout != null`:
1. **Card 1 — `PrimaryStatCard` (Cadence Zone Bar — Style B):**
   - Keeps `Icons.Rounded.SwapHoriz` in the top-right corner and remains tap-to-cycle across all stats.
   - *(Design call)* Starting a workout temporarily displays `PrimaryStat.CADENCE` on Card 1 (without overwriting saved `UserPreferences.primaryStat`) so the cadence target is immediately visible; the rider can tap to cycle to any stat anytime, and ending the workout restores their saved preference.
   - Whenever Cadence is displayed on Card 1 during a workout, renders **Style B — Zone Bar + Live Marker**:
     - Horizontal track with a highlighted green center target band and a live dot showing where current `cadenceRpm` sits relative to the segment's `cadenceRange` (dot shifts left in sky blue when too slow, sits inside green band when on target, shifts right in amber when too fast), with the numeric target range (e.g. `85–95`) centered cleanly below the bar.
     - On wide landscape phone cards, places the zone bar neatly to the right of the RPM readout to make good use of the horizontal space.
     - No redundant arrow or "On target" text in the top-right corner (`SwapHoriz` stays there cleanly).
2. **Card 2 — `TimeStatCard` (Tap-to-Swap):**
   - Displays `Icons.Rounded.SwapHoriz` in the top-right corner (matching Card 1).
   - Defaults to **Workout Left** as the primary large readout with **Total** ride elapsed time underneath; tapping swaps **Ride Total** to the primary readout with **Left** underneath (transient UI toggle reset when workout ends).
3. **Card 3 — Decluttered `ActiveWorkoutCard`:**
   - Top row: Phase pill (e.g., `HARD 2/4` for repeated intervals, or `CLIMB` / `WARM-UP` / `COOL-DOWN` for non-repeating segments) + segment countdown with explicit `left` label (e.g. `02:14 left`) on the left; small **End** pill button on the right (opens confirmation dialog when `elapsedWorkoutSeconds > 0`).
   - Middle: Live color-coded profile bar chart (bars scaled to effective resistance including live offset) with a vertical playhead marking current progress (completed segments muted, active segment highlighted, upcoming segments dimmed).
   - Footer: Workout name on the left; clean next-segment chip on the right (`Next: Recovery · 3` — omitting `"Lvl"`, or `Final segment` / `Finishing soon` on the last segment).
4. **Card 4 — Compact `ResistanceControlCard` (Workout Mode):**
   - Drops the resistance slider during active workouts to eliminate accidental large drags and maximize room for the workout strip.
   - Uses horizontal `[ − ]  9 (-1)  [ + ]` controls with generous tappable step buttons.
   - Displays the live delta badge (e.g., `-1`, `+2`) in amber next to the resistance readout whenever `effectiveResistance != plannedResistance`.
5. **Responsive Layouts across all 4 form factors:**
   - **Portrait phone (Page 1):** Top row (`Card 1` + `Card 2`) → `Card 3` (`ActiveWorkoutCard`) → `Card 4` (Compact slider-free Resistance Card). Page 2 remains `FullStatsGrid` + Pause/Reset.
   - **Landscape phone (Page 1):** Left column (~58%) stacks `Card 3` (`ActiveWorkoutCard`) above `Card 4` (Compact Resistance Card); Right column (~42%) stacks wide `Card 1` (Cadence + side-by-side Zone Bar) above `Card 2` (Time). Page 2 remains `FullStatsGrid` + Pause/Reset.
   - **Landscape tablet:** Left column (45%) stacks `Card 3` above `Card 4`; Right column (55%) keeps top row (`Card 1` + `Card 2`) above 3-column `FullStatsGrid` + Pause/Reset.
   - **Portrait tablet:** Vertical stack of Top row (`Card 1` + `Card 2`) → `Card 3` → `Card 4` → 3-column `FullStatsGrid` + Pause/Reset — all on one screen without scrolling.

### 8.4 End-of-Workout Summary Dialog (`WorkoutSummaryDialog`)
- Shown automatically when `session.completedWorkoutSummary != null`.
- Displays completion badge (`Workout Complete` vs. `Workout Ended`), workout title, difficulty, and elapsed / planned time.
- 2-column metric grid: **Duration**, **Distance** (respecting Metric/Imperial preference), **Avg Cadence**, **Avg Resistance**, **Calories**, **Avg Est. Power**.
- Two actions: **New Workout** (dismisses summary and opens `WorkoutPickerScreen`) and **Back to Free Ride** (dismisses summary).

### 8.5 Foreground Notification (`RideNotificationBuilder`)
- *(Design call)* When a workout is active, include the active workout phase/remaining time concisely in the ongoing ride notification content text alongside existing ride metrics.

---

## 9. Left to the Builder

- Exact Compose sizing thresholds (`RideSizing.kt`), spacing tokens, and Canvas bar-chart corner radii / gridline details so all 4 layouts render cleanly at standard and large font scales without overflow or truncation.
- Exact `ToneGenerator` tone constants, durations, and `VibrationEffect` millisecond timings (kept crisp and non-startling).
- Whether `WorkoutPickerScreen` remembers the last-selected `(durationId, difficulty)` per preset in memory within a session (nice touch, not persisted to disk).
- Exact unit test decomposition across `WorkoutCatalogTest`, `WorkoutEngineTest`, `RideSessionManagerWorkoutTest`, `UserPreferencesRepositoryTest`, and `RideViewModelTest`.
