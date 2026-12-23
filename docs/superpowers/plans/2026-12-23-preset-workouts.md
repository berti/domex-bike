# Preset Workouts Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add 5 physiologically grounded built-in preset workouts with guardrailed duration/difficulty customization, live mid-ride resistance offset control, cadence zone guidance, configurable audio/vibration transition cues, and an end-of-workout summary across all phone and tablet layouts.

**Architecture:** A pure-Kotlin `com.domex.bike.workout` package holds parametric preset definitions (`WorkoutCatalog`) and a deterministic state machine (`WorkoutEngine`). `RideSessionManager` owns `WorkoutEngine` under its existing `stateLock` and 1-second running timer loop, extends `ResistanceSource`, reconciles BLE resistance convergence vs. physical console presses, and emits `WorkoutCueEvent`s collected by an Android-only `WorkoutCuePlayer` inside `RideSessionService`. Compose UI adds a full-screen `WorkoutPickerScreen` (2-step phone / 2-pane tablet), an active workout strip + Style B cadence zone bar + slider-free resistance card on `RideScreen`, and a `WorkoutSummaryDialog`.

**Tech Stack:** Kotlin, Coroutines/StateFlow/SharedFlow, Jetpack Compose Material 3, Jetpack DataStore Preferences, Android `ToneGenerator` & `Vibrator`/`VibratorManager`, JUnit 4 + `kotlinx-coroutines-test`.

**Spec:** [docs/superpowers/specs/2026-12-23-preset-workouts-design.md](file:///home/berti/code/domex-bike/docs/superpowers/specs/2026-12-23-preset-workouts-design.md)

## Global Constraints

- Free ride remains the instant default on connect; no modal or picker interrupts connecting.
- Bike resistance range is strictly `DomyosProtocol.MIN_RESISTANCE..DomyosProtocol.MAX_RESISTANCE` (`1..15`).
- `com.domex.bike.workout` and `RideSessionManager` remain 100% pure Kotlin (zero Android framework or `@StringRes` dependencies).
- Positive live resistance offsets cap `RECOVERY` and `COOLDOWN` at `maxOf(plannedResistance, 5)`; `WARMUP` is uncapped.
- All user-visible strings must be added in EN (`values`), DE (`values-de`), and ES (`values-es`).
- Android manifest must declare `<uses-permission android:name="android.permission.VIBRATE" />`.
- Gradle must be invoked with `-Dorg.gradle.java.home=/opt/android-studio/jbr`.
- Works identically on both real BLE bikes and Demo (`SimulatedBikeClient`) sessions.
- Non-goals strictly excluded: no custom workout editor, no persistent history, no Health Connect export, no changes to `DomyosProtocol.estimateWatts`.

## Review Focus

1. **Nudging `+`/`-` inside a capped `RECOVERY`/`COOLDOWN` segment** — must override only the current rest segment monotonically without lowering or slashing upcoming work intervals (pinned in Task 2 `WorkoutEngineTest`).
2. **Slow, retried, or dropped BLE resistance write on a segment transition** — telemetry still reporting the previous level past 1.5s must trigger bounded retry (`<= 2`) and never corrupt `liveResistanceOffset`, whereas post-convergence physical console changes apply as a manual step (pinned in Task 3 `RideSessionManagerWorkoutTest`).
3. **BLE drop & reconnect mid-workout** — workout clock freezes while `Reconnecting`, resumes from the exact second upon reconnecting, and immediately re-sends the active segment's effective resistance (pinned in Task 3 `RideSessionManagerWorkoutTest`).
4. **Telemetry counter drop or zero-cadence coasting during a workout** — summary metrics must never accumulate negative distance/calorie deltas or divide by zero on average cadence/watts (pinned in Task 2 `WorkoutEngineTest`).
5. **Cycling Card 1 stats during a workout when saved `PrimaryStat` is not `CADENCE`** — must temporarily show `CADENCE` without mutating DataStore, allow cycling during the workout, and restore the saved `PrimaryStat` once the workout ends (pinned in Task 5 `RideViewModelTest`).

---

### Task 1: Pure-Kotlin Workout Domain & 5-Preset Catalog

**Files:**
- Create: `app/src/main/java/com/domex/bike/workout/WorkoutModels.kt`
- Create: `app/src/main/java/com/domex/bike/workout/WorkoutCatalog.kt`
- Test: `app/src/test/java/com/domex/bike/workout/WorkoutCatalogTest.kt`

**Interfaces:**
- Consumes: `DomyosProtocol.MIN_RESISTANCE`, `DomyosProtocol.MAX_RESISTANCE`
- Produces:
  - `enum class WorkoutPresetId { ENDURANCE, ROLLING_HILLS, HILL_PYRAMID, CARDIO_4X4, QUICK_HIIT }`
  - `enum class WorkoutPhase { WARMUP, STEADY, TEMPO, CLIMB, HARD, RECOVERY, COOLDOWN; val isRestPhase: Boolean }`
  - `enum class WorkoutDifficulty { EASIER, STANDARD, HARDER, PEAK }`
  - `data class WorkoutDurationOption(val id: String, val totalMinutes: Int, val repeatCountHint: Int? = null)`
  - `data class WorkoutSegment(val phase: WorkoutPhase, val durationSeconds: Int, val plannedResistance: Int, val cadenceRange: IntRange, val intervalIndex: Int? = null, val intervalCount: Int? = null)`
  - `data class WorkoutPlan(val presetId: WorkoutPresetId, val difficulty: WorkoutDifficulty, val durationOption: WorkoutDurationOption, val segments: List<WorkoutSegment>)` with `val totalDurationSeconds: Int`
  - `data class WorkoutPreset(val id: WorkoutPresetId, val defaultDurationId: String, val durationOptions: List<WorkoutDurationOption>, val defaultDifficulty: WorkoutDifficulty = WorkoutDifficulty.STANDARD, val difficultyOptions: List<WorkoutDifficulty>)`
  - `data class ActiveWorkoutState(val plan: WorkoutPlan, val currentSegmentIndex: Int, val segmentElapsedSeconds: Int, val workoutElapsedSeconds: Int, val liveResistanceOffset: Int, val currentSegmentOverrideResistance: Int?, val currentEffectiveResistance: Int)` with helpers `currentSegment`, `nextSegment`, `segmentRemainingSeconds`, `workoutRemainingSeconds`, `displayedResistanceDelta`, `effectiveResistanceFor(segmentIndex: Int): Int`
  - `data class WorkoutSummary(val presetId: WorkoutPresetId, val difficulty: WorkoutDifficulty, val completed: Boolean, val elapsedSeconds: Int, val plannedDurationSeconds: Int, val distanceKm: Double, val calories: Int, val averageCadenceRpm: Int, val averageResistance: Double, val averageEstimatedWatts: Int)`
  - `sealed interface WorkoutCueEvent { data class CountdownTick(val secondsRemaining: Int); data class SegmentChanged(val phase: WorkoutPhase, val targetResistance: Int, val isHarder: Boolean); data object WorkoutCompleted }`
  - `object WorkoutCatalog { const val REST_PHASE_POSITIVE_OFFSET_CAP = 5; val presets: List<WorkoutPreset>; fun preset(id: WorkoutPresetId): WorkoutPreset; fun buildPlan(presetId: WorkoutPresetId, durationId: String, difficulty: WorkoutDifficulty): WorkoutPlan; fun baseEffectiveResistance(segment: WorkoutSegment, liveOffset: Int): Int }`

- [ ] **Step 1: Write failing unit tests in `WorkoutCatalogTest.kt`**

```kotlin
class WorkoutCatalogTest {
    @Test
    fun allPresets_allDurationAndDifficultyCombinations_produceValidInRangePlans() {
        assertEquals(5, WorkoutCatalog.presets.size)
        for (preset in WorkoutCatalog.presets) {
            for (duration in preset.durationOptions) {
                for (difficulty in preset.difficultyOptions) {
                    val plan = WorkoutCatalog.buildPlan(preset.id, duration.id, difficulty)
                    assertTrue(plan.segments.isNotEmpty())
                    assertEquals(duration.totalMinutes * 60, plan.totalDurationSeconds)
                    assertEquals(plan.totalDurationSeconds, plan.segments.sumOf { it.durationSeconds })
                    plan.segments.forEach { seg ->
                        assertTrue(seg.durationSeconds > 0)
                        assertTrue(seg.plannedResistance in 1..15)
                        assertTrue(seg.cadenceRange.first > 0 && seg.cadenceRange.first < seg.cadenceRange.last)
                    }
                    assertEquals(WorkoutPhase.WARMUP, plan.segments.first().phase)
                    assertEquals(WorkoutPhase.COOLDOWN, plan.segments.last().phase)
                    assertEquals(2, plan.segments.last().plannedResistance)
                }
            }
        }
    }

    @Test
    fun cardio4x4_omitsTrailingRecoveryBeforeCooldown_andTagsIntervalIndices() {
        val plan = WorkoutCatalog.buildPlan(WorkoutPresetId.CARDIO_4X4, "35m", WorkoutDifficulty.STANDARD)
        assertEquals(35 * 60, plan.totalDurationSeconds)
        val hardSegments = plan.segments.filter { it.phase == WorkoutPhase.HARD }
        val recoverySegments = plan.segments.filter { it.phase == WorkoutPhase.RECOVERY }
        assertEquals(4, hardSegments.size)
        assertEquals(3, recoverySegments.size)
        assertEquals(listOf(1, 2, 3, 4), hardSegments.map { it.intervalIndex })
        assertTrue(hardSegments.all { it.intervalCount == 4 && it.plannedResistance == 11 && it.cadenceRange == 85..95 })
        // Second-to-last segment is HARD 4/4, followed directly by COOLDOWN
        assertEquals(WorkoutPhase.HARD, plan.segments[plan.segments.lastIndex - 1].phase)
        assertEquals(WorkoutPhase.COOLDOWN, plan.segments.last().phase)
    }

    @Test
    fun quickHiit_scalesRepeatCountOnly_preserving40s20sRatio() {
        val shortPlan = WorkoutCatalog.buildPlan(WorkoutPresetId.QUICK_HIIT, "16m", WorkoutDifficulty.STANDARD)
        val longPlan = WorkoutCatalog.buildPlan(WorkoutPresetId.QUICK_HIIT, "28m", WorkoutDifficulty.PEAK)
        val shortHard = shortPlan.segments.filter { it.phase == WorkoutPhase.HARD }
        val longHard = longPlan.segments.filter { it.phase == WorkoutPhase.HARD }
        assertEquals(8, shortHard.size)
        assertEquals(20, longHard.size)
        assertTrue(shortHard.all { it.durationSeconds == 40 && it.plannedResistance == 11 })
        assertTrue(longHard.all { it.durationSeconds == 40 && it.plannedResistance == 14 })
        assertTrue(longPlan.segments.filter { it.phase == WorkoutPhase.RECOVERY }.all { it.durationSeconds == 20 && it.plannedResistance == 4 })
    }

    @Test
    fun hillPyramid_isSymmetricAndScalesStepDurations() {
        val plan = WorkoutCatalog.buildPlan(WorkoutPresetId.HILL_PYRAMID, "30m", WorkoutDifficulty.STANDARD)
        val main = plan.segments.filter { !it.phase.isRestPhase && it.phase != WorkoutPhase.WARMUP }
        assertEquals(listOf(7, 9, 11, 12, 11, 9, 7), main.map { it.plannedResistance })
        assertEquals(listOf(180, 180, 180, 240, 180, 180, 180), main.map { it.durationSeconds })
    }

    @Test
    fun enduranceAndRollingHills_matchSpecResistanceAndDurations() {
        val endPeak = WorkoutCatalog.buildPlan(WorkoutPresetId.ENDURANCE, "45m", WorkoutDifficulty.PEAK)
        assertEquals(45 * 60, endPeak.totalDurationSeconds)
        assertEquals(8, endPeak.segments.first { it.phase == WorkoutPhase.STEADY }.plannedResistance)

        val hillsStd = WorkoutCatalog.buildPlan(WorkoutPresetId.ROLLING_HILLS, "30m", WorkoutDifficulty.STANDARD)
        assertEquals(4, hillsStd.segments.count { it.phase == WorkoutPhase.CLIMB })
        assertEquals(10, hillsStd.segments.first { it.phase == WorkoutPhase.CLIMB }.plannedResistance)
        assertEquals(5, hillsStd.segments.first { it.phase == WorkoutPhase.RECOVERY }.plannedResistance)
    }

    @Test
    fun baseEffectiveResistance_capsPositiveOffsetOnlyOnRecoveryAndCooldown() {
        val warmup = WorkoutSegment(WorkoutPhase.WARMUP, 120, 4, 75..85)
        val recovery = WorkoutSegment(WorkoutPhase.RECOVERY, 180, 3, 70..80)
        val cooldown = WorkoutSegment(WorkoutPhase.COOLDOWN, 180, 2, 70..80)
        val hard = WorkoutSegment(WorkoutPhase.HARD, 240, 11, 85..95)

        assertEquals(8, WorkoutCatalog.baseEffectiveResistance(warmup, +4))
        assertEquals(5, WorkoutCatalog.baseEffectiveResistance(recovery, +4))
        assertEquals(5, WorkoutCatalog.baseEffectiveResistance(cooldown, +4))
        assertEquals(15, WorkoutCatalog.baseEffectiveResistance(hard, +4))
        assertEquals(1, WorkoutCatalog.baseEffectiveResistance(recovery, -4))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.workout.WorkoutCatalogTest"`
Expected: FAIL with unresolved reference `WorkoutCatalog` / `WorkoutPresetId`.

- [ ] **Step 3: Implement `WorkoutModels.kt` and `WorkoutCatalog.kt`**

Implement the exact data models from Interfaces above in `WorkoutModels.kt` and the 5 parametric presets in `WorkoutCatalog.kt` matching Section 5.2 of the spec verbatim (including `ENDURANCE`, `ROLLING_HILLS`, `HILL_PYRAMID`, `CARDIO_4X4`, `QUICK_HIIT`, exact duration option IDs `"20m"`, `"30m"`, `"45m"`, `"60m"`, `"24m"`, `"36m"`, `"42m"`, `"22m"`, `"38m"`, `"28m"`, `"35m"`, `"16m"`, exact `repeatCountHint` values, and `REST_PHASE_POSITIVE_OFFSET_CAP = 5`). Invalid `durationId` falls back to `preset.defaultDurationId` via `require` or safe fallback — use `requireNotNull` on known presets and fall back to `defaultDurationId` if unknown so UI state can never crash.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.workout.WorkoutCatalogTest"`
Expected: PASS (all tests green).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/workout/WorkoutModels.kt \
        app/src/main/java/com/domex/bike/workout/WorkoutCatalog.kt \
        app/src/test/java/com/domex/bike/workout/WorkoutCatalogTest.kt
git commit -m "feat(workout): add pure-Kotlin workout models and 5-preset catalog"
```

---

### Task 2: Pure-Kotlin `WorkoutEngine` (Playback, Capped-Rest Offset Override, Cues, Summary)

**Files:**
- Create: `app/src/main/java/com/domex/bike/workout/WorkoutEngine.kt`
- Test: `app/src/test/java/com/domex/bike/workout/WorkoutEngineTest.kt`

**Interfaces:**
- Consumes: Task 1 types (`WorkoutPlan`, `ActiveWorkoutState`, `WorkoutSummary`, `WorkoutCueEvent`, `WorkoutCatalog.baseEffectiveResistance`), `DomyosTelemetry`
- Produces:
  - `data class WorkoutTickResult(val activeState: ActiveWorkoutState?, val completedSummary: WorkoutSummary?, val targetResistanceChangedTo: Int?, val cueEvents: List<WorkoutCueEvent>)`
  - `class WorkoutEngine(plan: WorkoutPlan)`:
    - `val currentState: ActiveWorkoutState`
    - `fun onTelemetrySample(telemetry: DomyosTelemetry)` — tracks cumulative distance/calorie deltas safely (ignoring resets/negative drops) when running
    - `fun tick(telemetry: DomyosTelemetry): WorkoutTickResult` — advances 1 second, records averages (cadence/watts on `cadenceRpm > 0`, resistance on every tick), emits `CountdownTick(3/2/1)` when `segment.durationSeconds > 5`, advances segment or completes workout
    - `fun stepResistance(delta: Int): ActiveWorkoutState` — implements Section 6.1 capped-rest override rule (`currentSegmentOverrideResistance` vs `liveResistanceOffset`)
    - `fun finishEarly(): WorkoutSummary?` — returns `null` when `workoutElapsedSeconds == 0`, else `WorkoutSummary(completed = false, ...)`
    - `fun restart(): ActiveWorkoutState` — resets to segment `0`, `0s`, `liveResistanceOffset = 0`, `currentSegmentOverrideResistance = null`, and zeroes all summary accumulators

- [ ] **Step 1: Write failing unit tests in `WorkoutEngineTest.kt`**

```kotlin
class WorkoutEngineTest {
    @Test
    fun tick_emitsCountdown321_segmentChanged_andNaturalCompletionSummary() {
        val plan = WorkoutPlan(
            presetId = WorkoutPresetId.ENDURANCE,
            difficulty = WorkoutDifficulty.STANDARD,
            durationOption = WorkoutDurationOption("test", 1),
            segments = listOf(
                WorkoutSegment(WorkoutPhase.WARMUP, 6, 3, 75..85),
                WorkoutSegment(WorkoutPhase.HARD, 6, 10, 85..95)
            )
        )
        val engine = WorkoutEngine(plan)
        val sample1 = DomyosTelemetry(cadenceRpm = 80, estimatedWatts = 120, distanceKm = 1.0, calories = 10)
        engine.onTelemetrySample(sample1)

        // Advance 3s -> 3s left in 6s segment -> CountdownTick(3)
        repeat(2) { assertTrue(engine.tick(sample1).cueEvents.isEmpty()) }
        assertEquals(listOf(WorkoutCueEvent.CountdownTick(3)), engine.tick(sample1).cueEvents)
        assertEquals(listOf(WorkoutCueEvent.CountdownTick(2)), engine.tick(sample1).cueEvents)
        assertEquals(listOf(WorkoutCueEvent.CountdownTick(1)), engine.tick(sample1).cueEvents)

        // Tick 6 -> transitions to HARD (10)
        val sample2 = sample1.copy(cadenceRpm = 90, estimatedWatts = 200, distanceKm = 1.5, calories = 25)
        engine.onTelemetrySample(sample2)
        val transition = engine.tick(sample2)
        assertEquals(10, transition.targetResistanceChangedTo)
        assertEquals(listOf(WorkoutCueEvent.SegmentChanged(WorkoutPhase.HARD, 10, isHarder = true)), transition.cueEvents)

        // Finish remaining 6s -> natural completion
        repeat(5) { engine.tick(sample2) }
        val done = engine.tick(sample2)
        assertNull(done.activeState)
        assertEquals(listOf(WorkoutCueEvent.WorkoutCompleted), done.cueEvents)
        val summary = requireNotNull(done.completedSummary)
        assertTrue(summary.completed)
        assertEquals(12, summary.elapsedSeconds)
        assertEquals(12, summary.plannedDurationSeconds)
        assertEquals(0.5, summary.distanceKm, 0.001)
        assertEquals(15, summary.calories)
        assertEquals(85, summary.averageCadenceRpm)
        assertEquals(160, summary.averageEstimatedWatts)
        assertEquals(6.5, summary.averageResistance, 0.05)
    }

    // Review Focus #1: Nudging +/- inside a capped RECOVERY/COOLDOWN segment
    @Test
    fun stepResistance_insideCappedRecovery_overridesCurrentSegmentWithoutCorruptingWorkOffset() {
        val plan = WorkoutPlan(
            presetId = WorkoutPresetId.CARDIO_4X4,
            difficulty = WorkoutDifficulty.STANDARD,
            durationOption = WorkoutDurationOption("test", 1),
            segments = listOf(
                WorkoutSegment(WorkoutPhase.HARD, 2, 11, 85..95),
                WorkoutSegment(WorkoutPhase.RECOVERY, 2, 3, 70..80),
                WorkoutSegment(WorkoutPhase.HARD, 2, 11, 85..95)
            )
        )
        val engine = WorkoutEngine(plan)
        val sample = DomyosTelemetry(cadenceRpm = 90)
        // Bump HARD 11 -> 15 (+4 offset)
        repeat(4) { engine.stepResistance(+1) }
        assertEquals(15, engine.currentState.currentEffectiveResistance)
        assertEquals(+4, engine.currentState.liveResistanceOffset)

        // Transition to RECOVERY (planned 3, capped at 5)
        engine.tick(sample)
        val recTransition = engine.tick(sample)
        assertEquals(5, recTransition.targetResistanceChangedTo)
        assertEquals(+2, engine.currentState.displayedResistanceDelta)

        // Tap + once inside capped RECOVERY -> 6, work offset stays +4 (never drops to +3!)
        val afterPlus = engine.stepResistance(+1)
        assertEquals(6, afterPlus.currentEffectiveResistance)
        assertEquals(+4, afterPlus.liveResistanceOffset)
        assertEquals(+3, afterPlus.displayedResistanceDelta)

        // Tap - twice inside capped RECOVERY -> 4, work offset STILL +4!
        engine.stepResistance(-1)
        val afterMinus = engine.stepResistance(-1)
        assertEquals(4, afterMinus.currentEffectiveResistance)
        assertEquals(+4, afterMinus.liveResistanceOffset)

        // Transition to next HARD -> override clears, HARD returns to 15!
        engine.tick(sample)
        val nextHard = engine.tick(sample)
        assertEquals(15, nextHard.targetResistanceChangedTo)
        assertNull(engine.currentState.currentSegmentOverrideResistance)
    }

    @Test
    fun stepResistance_duringTwoStepWarmup_rampsMonotonicallyWithoutDroppingOnStep2() {
        val plan = WorkoutCatalog.buildPlan(WorkoutPresetId.CARDIO_4X4, "35m", WorkoutDifficulty.STANDARD)
        val engine = WorkoutEngine(plan)
        // Warmup step 0 is planned 3 -> bump +3 to 6
        repeat(3) { engine.stepResistance(+1) }
        assertEquals(6, engine.currentState.currentEffectiveResistance)
        assertEquals(+3, engine.currentState.liveResistanceOffset)
        // Warmup step 1 is planned 5 -> should become 8 (NOT capped down to 5)
        assertEquals(8, engine.currentState.effectiveResistanceFor(1))
        // First recovery (planned 3) IS capped at 5
        val firstRecoveryIdx = plan.segments.indexOfFirst { it.phase == WorkoutPhase.RECOVERY }
        assertEquals(5, engine.currentState.effectiveResistanceFor(firstRecoveryIdx))
    }

    // Review Focus #4: Telemetry counter reset & zero-cadence coasting safety
    @Test
    fun summary_handlesTelemetryDropAndZeroCadenceWithoutNegativeDeltasOrDivideByZero() {
        val plan = WorkoutCatalog.buildPlan(WorkoutPresetId.ENDURANCE, "20m", WorkoutDifficulty.STANDARD)
        val engine = WorkoutEngine(plan)
        engine.onTelemetrySample(DomyosTelemetry(cadenceRpm = 0, distanceKm = 5.0, calories = 100))
        engine.tick(DomyosTelemetry(cadenceRpm = 0, distanceKm = 5.0, calories = 100))
        // Bike telemetry resets to 0.2 km / 4 kcal
        engine.onTelemetrySample(DomyosTelemetry(cadenceRpm = 0, distanceKm = 0.2, calories = 4))
        engine.tick(DomyosTelemetry(cadenceRpm = 0, distanceKm = 0.2, calories = 4))

        val summary = requireNotNull(engine.finishEarly())
        assertFalse(summary.completed)
        assertEquals(0, summary.averageCadenceRpm)
        assertEquals(0, summary.averageEstimatedWatts)
        assertEquals(0.2, summary.distanceKm, 0.001)
        assertEquals(4, summary.calories)
    }

    @Test
    fun finishEarly_atZeroSeconds_returnsNull_andRestartZeroesState() {
        val plan = WorkoutCatalog.buildPlan(WorkoutPresetId.ENDURANCE, "20m", WorkoutDifficulty.STANDARD)
        val engine = WorkoutEngine(plan)
        assertNull(engine.finishEarly())

        engine.stepResistance(+2)
        engine.tick(DomyosTelemetry(cadenceRpm = 80, estimatedWatts = 150))
        val restarted = engine.restart()
        assertEquals(0, restarted.workoutElapsedSeconds)
        assertEquals(0, restarted.currentSegmentIndex)
        assertEquals(0, restarted.liveResistanceOffset)
        assertNull(restarted.currentSegmentOverrideResistance)
        assertNull(engine.finishEarly())
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.workout.WorkoutEngineTest"`
Expected: FAIL with unresolved reference `WorkoutEngine`.

- [ ] **Step 3: Implement `WorkoutEngine.kt`**

Implement `WorkoutEngine` cleanly with:
- Segment index + segment elapsed + workout elapsed tracking.
- `onTelemetrySample` accumulating `workoutDistanceKm` and `workoutCalories` using the exact non-negative delta rule used in `RideSessionManager.updateDistanceLocked`/`updateCaloriesLocked` (handling console counter resets without negative deltas).
- `tick(telemetry)` advancing 1 second, recording running sums (`resistanceSum` / `totalTicks`, `cadenceSum` / `wattsSum` / `activePedalingTicks` when `cadenceRpm > 0`), emitting `CountdownTick(remaining)` when `remaining in 1..3 && currentSegment.durationSeconds > 5`, or advancing to next segment (`currentSegmentOverrideResistance = null`, emitting `SegmentChanged(nextPhase, nextEffective, nextEffective > prevEffective)`), or completing (`WorkoutCompleted` + `WorkoutSummary(completed = true, ...)`).
- `stepResistance(delta)` checking whether the current segment is a capped rest phase (`phase.isRestPhase && liveResistanceOffset > 0 && plannedResistance + liveResistanceOffset > maxOf(plannedResistance, REST_PHASE_POSITIVE_OFFSET_CAP)`) and setting `currentSegmentOverrideResistance` without altering `liveResistanceOffset`, or otherwise clearing `currentSegmentOverrideResistance` and updating `liveResistanceOffset = desired - currentSegment.plannedResistance`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.workout.WorkoutEngineTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/workout/WorkoutEngine.kt \
        app/src/test/java/com/domex/bike/workout/WorkoutEngineTest.kt
git commit -m "feat(workout): implement pure-Kotlin WorkoutEngine with offset guardrails and summary tracking"
```

---

### Task 3: `RideSessionManager` Integration & BLE Convergence Reconciliation

**Files:**
- Modify: `app/src/main/java/com/domex/bike/session/ResistanceController.kt`
- Modify: `app/src/main/java/com/domex/bike/session/RideSessionState.kt`
- Modify: `app/src/main/java/com/domex/bike/session/RideSessionManager.kt`
- Test: `app/src/test/java/com/domex/bike/session/RideSessionManagerWorkoutTest.kt`

**Interfaces:**
- Consumes: Task 1 & Task 2 (`WorkoutPlan`, `ActiveWorkoutState`, `WorkoutSummary`, `WorkoutCueEvent`, `WorkoutEngine`, `WorkoutPresetId`)
- Produces:
  - `ResistanceSource.Workout(val presetId: WorkoutPresetId) : ResistanceSource`
  - `RideSessionState`: adds `val activeWorkout: ActiveWorkoutState? = null`, `val completedWorkoutSummary: WorkoutSummary? = null`
  - `RideSessionManager`:
    - `val workoutCueEvents: SharedFlow<WorkoutCueEvent>` (buffered `extraBufferCapacity = 16`, emitted via `tryEmit`)
    - `fun startWorkout(plan: WorkoutPlan)`
    - `fun endWorkout()`
    - `fun dismissWorkoutSummary()`
    - Updated `stepResistance(delta: Int)` and `setResistance(level: Int)` (both route through `WorkoutEngine.stepResistance(...)` when a workout is active)
    - Updated `resetSession()` (when a workout is active, resets ride counters AND restarts active workout to `0:00` / segment `0` / `offset = 0`, sending segment `0` resistance)

- [ ] **Step 1: Write failing unit tests in `RideSessionManagerWorkoutTest.kt`**

```kotlin
class RideSessionManagerWorkoutTest {
    @Test
    fun startWorkout_whileIdle_setsSegment0Resistance_andWaitsForPedaling() {
        // Connect fake client, verify IDLE, call startWorkout(plan)
        // Assert: resistance commanded to segment 0, source is ResistanceSource.Workout, timerStatus still IDLE, elapsed stays 0
        // Emit pedaling telemetry (cadence = 80), advance 1s -> workoutElapsedSeconds == 1, ride elapsedSeconds == 1
    }

    @Test
    fun startWorkout_whileAlreadyRunning_preservesRideElapsed_andTracksWorkoutFromZero() {
        // Pedal 10s in free ride, then startWorkout(plan)
        // Assert: ride elapsedSeconds == 10, workoutElapsedSeconds == 0
        // Advance 3s -> ride elapsedSeconds == 13, workoutElapsedSeconds == 3
    }

    // Review Focus #2: Slow/retried BLE write vs. post-convergence physical console button
    @Test
    fun delayedBleResistanceAtTransition_retriesWithoutCorruptingOffset_whilePostConvergenceConsoleChangeAppliesOffset() {
        // Start short 2-segment workout (HARD 11 [2s] -> RECOVERY 3 [10s])
        // Bike reports 11 during HARD; after 2s workout transitions to RECOVERY 3 (sends requestResistance(3))
        // Advance clock 1_600ms (past 1.5s optimistic window) while bike STILL reports 11 (dropped/slow write)
        // Assert: liveResistanceOffset is STILL 0 (not +8!), targetResistance is still 3, retry requestResistance(3) was issued
        // Now bike reports 3 (converged -> settled = true)
        // Advance clock 1_600ms, then bike console reports 2 (user physically pressed '-' on console)
        // Assert: liveResistanceOffset becomes -1, targetResistance becomes 2
    }

    // Review Focus #3: BLE drop & reconnect mid-workout freezes clock and re-applies resistance
    @Test
    fun reconnectMidWorkout_freezesWorkoutClock_andReappliesEffectiveResistanceOnReconnect() {
        // Start workout, bump offset +1, pedal 5s
        // Emit ConnectionState.Reconnecting -> advance 10s -> workoutElapsedSeconds still 5
        // Emit ConnectionState.Connected -> assert client.requestedResistances.last() == activeWorkout.currentEffectiveResistance
        // Emit pedaling -> advances to 6
    }

    @Test
    fun resetSession_duringActiveWorkout_restartsWorkoutFromZeroAndCommandsSegment0Resistance() {
        // Pedal 10s into workout with +2 offset -> call resetSession()
        // Assert: ride elapsedSeconds == 0, distance == 0.0, calories == 0, timerStatus == IDLE
        // Assert: activeWorkout != null, workoutElapsedSeconds == 0, liveResistanceOffset == 0, client commanded segment 0 resistance
    }

    @Test
    fun endWorkout_returnsResistanceTo1_keepsRideStats_andShowsSummaryOnlyWhenElapsedPositive() {
        // Start workout, end immediately at 0s -> resistance commanded to 1, completedWorkoutSummary == null, ResistanceSource.Manual
        // Start workout again, pedal 5s, call endWorkout() -> resistance commanded to 1, ride elapsedSeconds preserved,
        // completedWorkoutSummary != null (completed = false, elapsedSeconds = 5), activeWorkout == null
    }

    @Test
    fun naturalCompletion_returnsResistanceTo1_emitsCompletedCue_andShowsSummary() {
        // Short 2-second plan, pedal 2s -> resistance commanded to 1, activeWorkout == null,
        // completedWorkoutSummary.completed == true, WorkoutCueEvent.WorkoutCompleted emitted, ResistanceSource.Manual
    }

    @Test
    fun disconnectAndInactivityAutoDisconnect_clearActiveWorkoutAndSummary() {
        // Start workout -> disconnect() -> activeWorkout == null, completedWorkoutSummary == null, ResistanceSource.Manual
        // Also test inactivity auto-disconnect clears activeWorkout & completedWorkoutSummary
    }

    @Test
    fun demoMode_supportsPresetWorkoutEndToEnd() {
        // connectDemo(), startWorkout(shortPlan), advance virtual time -> resistance changes and summary completes cleanly
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.session.RideSessionManagerWorkoutTest"`
Expected: FAIL with missing `startWorkout` / `activeWorkout` / `ResistanceSource.Workout`.

- [ ] **Step 3: Implement `ResistanceController.kt`, `RideSessionState.kt`, and `RideSessionManager.kt` changes**

Key details in `RideSessionManager.kt`:
- Add `private var workoutEngine: WorkoutEngine? = null`, `private var workoutResistanceSettled: Boolean = true`, `private var workoutResistanceRetryCount: Int = 0`, `private var lastWorkoutCommandMillis: Long? = null`, and `private val _workoutCueEvents = MutableSharedFlow<WorkoutCueEvent>(extraBufferCapacity = 16)`.
- `startWorkout(plan)`: under `stateLock`, require `ConnectionState.Connected`; create `WorkoutEngine(plan)`, seed it with current telemetry if connected, update `_source.value = ResistanceSource.Workout(plan.presetId)`, clear `completedWorkoutSummary`, set `workoutResistanceSettled = (current.telemetry.resistance == segment0Resistance)`, `workoutResistanceRetryCount = 0`, `lastWorkoutCommandMillis = clockMillis()`, update `_state` (`activeWorkout`, `targetResistance`), and call `client?.requestResistance(segment0Resistance)` outside `stateLock`.
- `onTelemetry`: if `workoutEngine != null`, forward `workoutEngine.onTelemetrySample(sample)`. For resistance reconciliation during an active workout:
  - If `!workoutResistanceSettled`: when `sample.resistance == current.targetResistance`, mark `workoutResistanceSettled = true` and `workoutResistanceRetryCount = 0`. Else if `clockMillis() - (lastWorkoutCommandMillis ?: 0L) >= OPTIMISTIC_RESISTANCE_WINDOW_MS` and `workoutResistanceRetryCount < MAX_WORKOUT_RESISTANCE_RETRIES` (`2`), increment `workoutResistanceRetryCount`, refresh `lastWorkoutCommandMillis = clockMillis()`, and re-send `client.requestResistance(current.targetResistance)` outside `stateLock`. Keep `nextTargetResistance = current.targetResistance`.
  - If `workoutResistanceSettled` and outside `OPTIMISTIC_RESISTANCE_WINDOW_MS` and `sample.resistance != current.targetResistance`: treat as a physical bike console press by stepping `workoutEngine.stepResistance(sample.resistance - current.targetResistance)` and syncing `targetResistance`!
- `startTimerLocked`: on each `RUNNING` tick (after auto-pause check), if `workoutEngine != null`, call `workoutEngine.tick(current.telemetry)`, emit `cueEvents` via `_workoutCueEvents.tryEmit`, command resistance outside `stateLock` if `targetResistanceChangedTo != null` (marking `workoutResistanceSettled = false`, `workoutResistanceRetryCount = 0`, `lastWorkoutCommandMillis = clockMillis()`), and handle natural completion (`workoutEngine = null`, `_source.value = ResistanceSource.Manual`, command `MIN_RESISTANCE`, store `completedSummary`).
- `onConnectionStateChanged`: on `Connected` after `Reconnecting` with active `workoutEngine`, mark `workoutResistanceSettled = false` and re-send `activeWorkout.currentEffectiveResistance` outside `stateLock`. On `Disconnected` or `Error`, clear `workoutEngine`, `_source.value = ResistanceSource.Manual`, `activeWorkout = null`, `completedWorkoutSummary = null`.
- `resetSession()`: if `workoutEngine != null`, call `workoutEngine.restart()`, zero ride counters (`elapsedSeconds`, `sessionDistanceKm`, `sessionCalories`, `timerStatus = IDLE`), update `targetResistance = restarted.currentEffectiveResistance`, and send `client?.requestResistance(...)` outside `stateLock`.

- [ ] **Step 4: Run all session tests to verify they pass**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.session.*"`
Expected: PASS (both existing `RideSessionManagerTest` and new `RideSessionManagerWorkoutTest`).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/session/ResistanceController.kt \
        app/src/main/java/com/domex/bike/session/RideSessionState.kt \
        app/src/main/java/com/domex/bike/session/RideSessionManager.kt \
        app/src/test/java/com/domex/bike/session/RideSessionManagerWorkoutTest.kt
git commit -m "feat(session): integrate WorkoutEngine into RideSessionManager with BLE convergence handling"
```

---

### Task 4: Audio & Vibration Cues, Preferences, `RideSessionService`, and Notification Formatting

**Files:**
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/java/com/domex/bike/prefs/UserPreferences.kt`
- Modify: `app/src/main/java/com/domex/bike/prefs/UserPreferencesRepository.kt`
- Create: `app/src/main/java/com/domex/bike/session/WorkoutCuePlayer.kt`
- Modify: `app/src/main/java/com/domex/bike/session/RideNotificationBuilder.kt`
- Modify: `app/src/main/java/com/domex/bike/session/RideSessionService.kt`
- Test: `app/src/test/java/com/domex/bike/prefs/UserPreferencesRepositoryTest.kt`
- Test: `app/src/test/java/com/domex/bike/session/RideNotificationFormatterTest.kt`

**Interfaces:**
- Consumes: Task 1 `WorkoutCueEvent`, `ActiveWorkoutState`, Task 3 `RideSessionManager.workoutCueEvents`
- Produces:
  - `UserPreferences`: adds `val workoutSoundCuesEnabled: Boolean = true`, `val workoutVibrationCuesEnabled: Boolean = true`
  - `UserPreferencesRepository`: `suspend fun setWorkoutSoundCuesEnabled(enabled: Boolean)`, `suspend fun setWorkoutVibrationCuesEnabled(enabled: Boolean)`
  - `class WorkoutCuePlayer(context: Context)`: `fun play(event: WorkoutCueEvent, soundEnabled: Boolean, vibrationEnabled: Boolean)`, `fun release()`
  - `RideNotificationFormatter.formatContentText(...)`: adds optional `workoutSummaryText: String? = null` (prepended/included when non-null)

- [ ] **Step 1: Write failing unit tests in `UserPreferencesRepositoryTest.kt` and `RideNotificationFormatterTest.kt`**

Add tests to `UserPreferencesRepositoryTest.kt`:
- `defaults_enableWorkoutSoundAndVibrationCues`: asserts both default to `true`.
- `workoutCuePreferences_roundTripCorrectly`: sets `workoutSoundCuesEnabled = false`, `workoutVibrationCuesEnabled = false`, reads back and asserts both `false`, then toggles back to `true`.

Add test to `RideNotificationFormatterTest.kt`:
- `formatContentText_includesActiveWorkoutPhaseAndRemainingTimeWhenPresent`: passes `workoutSummaryText = "Hard 2/4 · 14:22 left"` while `Connected` and asserts the formatted string contains `"Hard 2/4 · 14:22 left"`, primary stat, and resistance; passes `null` and asserts free-ride formatting is unchanged.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.prefs.UserPreferencesRepositoryTest" --tests "com.domex.bike.session.RideNotificationFormatterTest"`
Expected: FAIL with unresolved `workoutSoundCuesEnabled` / `workoutSummaryText`.

- [ ] **Step 3: Implement manifest permission, preferences, `WorkoutCuePlayer`, notification builder, and service wiring**

- Add `<uses-permission android:name="android.permission.VIBRATE" />` in `AndroidManifest.xml`.
- Add `booleanPreferencesKey("workout_sound_cues_enabled")` and `booleanPreferencesKey("workout_vibration_cues_enabled")` in `UserPreferencesRepository.kt` (default `true` when absent).
- Create `WorkoutCuePlayer.kt`:
  - Lazy/safe `ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)` wrapped in `runCatching` (releases in `release()`).
  - Resolves `Vibrator` via `VibratorManager` on API 31+ or `Context.VIBRATOR_SERVICE` on API < 31, guarding `vibrator.hasVibrator()`.
  - Distinct short tone + `VibrationEffect` patterns for `CountdownTick`, `SegmentChanged`, and `WorkoutCompleted`.
- Update `RideNotificationBuilder.kt`: format concise active workout text (e.g., `"${phaseLabel} · ${UnitFormatter.formatElapsed(activeWorkout.workoutRemainingSeconds)}"`) when `state.activeWorkout != null`. (Include a minimal phase-string mapper or wait for Task 5 string resources — better: add the needed notification/phase string keys or use `WorkoutUiMappers`? Since Task 4 runs before Task 5, define the 7 `workout_phase_*` strings in `values`, `values-de`, `values-es` in Task 4 or keep `RideNotificationFormatter` pure string and wire localized phase strings cleanly!) To avoid dangling string resource references, add the 7 `workout_phase_*` string keys in `values/strings.xml`, `values-de/strings.xml`, and `values-es/strings.xml` right in Task 4 so `:app:testDebugUnitTest` compiles cleanly at every commit!
- Update `RideSessionService.kt`: instantiate `WorkoutCuePlayer(this)` in `onCreate()`, launch a `cueObserverJob` collecting `sessionManager.workoutCueEvents` and calling `cuePlayer.play(event, latestPrefs.workoutSoundCuesEnabled, latestPrefs.workoutVibrationCuesEnabled)` (cancelled in `stopForegroundAndSelf()` and `onDestroy()`, and `cuePlayer.release()` in `onDestroy()`), and include `activeWorkout?.currentSegmentIndex` and `activeWorkout?.plan?.presetId` in `NotificationKey`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.prefs.UserPreferencesRepositoryTest" --tests "com.domex.bike.session.RideNotificationFormatterTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/AndroidManifest.xml \
        app/src/main/java/com/domex/bike/prefs/UserPreferences.kt \
        app/src/main/java/com/domex/bike/prefs/UserPreferencesRepository.kt \
        app/src/main/java/com/domex/bike/session/WorkoutCuePlayer.kt \
        app/src/main/java/com/domex/bike/session/RideNotificationBuilder.kt \
        app/src/main/java/com/domex/bike/session/RideSessionService.kt \
        app/src/main/res/values/strings.xml \
        app/src/main/res/values-de/strings.xml \
        app/src/main/res/values-es/strings.xml \
        app/src/test/java/com/domex/bike/prefs/UserPreferencesRepositoryTest.kt \
        app/src/test/java/com/domex/bike/session/RideNotificationFormatterTest.kt
git commit -m "feat(workout): add audio/vibration cue preferences, WorkoutCuePlayer, and ride notification support"
```

---

### Task 5: ViewModel, Settings Cue Toggles, Localized Strings (EN/DE/ES), Workout Picker & Summary UI

**Files:**
- Modify: `app/src/main/java/com/domex/bike/ui/RideViewModel.kt`
- Modify: `app/src/main/java/com/domex/bike/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/res/values-de/strings.xml`
- Modify: `app/src/main/res/values-es/strings.xml`
- Create: `app/src/main/java/com/domex/bike/ui/workout/WorkoutUiMappers.kt`
- Create: `app/src/main/java/com/domex/bike/ui/workout/WorkoutProfileChart.kt`
- Create: `app/src/main/java/com/domex/bike/ui/workout/WorkoutPickerScreen.kt`
- Create: `app/src/main/java/com/domex/bike/ui/workout/WorkoutSummaryDialog.kt`
- Test: `app/src/test/java/com/domex/bike/ui/RideViewModelTest.kt`

**Interfaces:**
- Consumes: Task 1–4 (`WorkoutCatalog`, `WorkoutPlan`, `ActiveWorkoutState`, `WorkoutSummary`, `RideSessionManager.startWorkout/endWorkout/dismissWorkoutSummary`, `UserPreferencesRepository.setWorkoutSoundCuesEnabled/setWorkoutVibrationCuesEnabled`)
- Produces:
  - `MainUiState`: adds `val showWorkoutPicker: Boolean = false`, `val effectivePrimaryStat: PrimaryStat = preferences.primaryStat`
  - `RideViewModel`:
    - `fun openWorkoutPicker()`
    - `fun closeWorkoutPicker()`
    - `fun startWorkout(plan: WorkoutPlan)`
    - `fun endWorkout()`
    - `fun dismissWorkoutSummary()`
    - `fun setWorkoutSoundCuesEnabled(enabled: Boolean)`
    - `fun setWorkoutVibrationCuesEnabled(enabled: Boolean)`
  - Composables:
    - `WorkoutProfileChart(segments: List<WorkoutSegment>, effectiveResistanceAt: (Int) -> Int, progressFraction: Float? = null, activeSegmentIndex: Int? = null, showGridLines: Boolean = false, modifier: Modifier = Modifier)`
    - `WorkoutPickerScreen(isTablet: Boolean, controlsEnabled: Boolean, activeWorkout: ActiveWorkoutState?, onClose: () -> Unit, onStartWorkout: (WorkoutPlan) -> Unit, modifier: Modifier = Modifier)`
    - `WorkoutSummaryDialog(summary: WorkoutSummary, unitSystem: UnitSystem, onNewWorkout: () -> Unit, onDismiss: () -> Unit)`
  - `WorkoutUiMappers`: localized string mappers for `WorkoutPresetId`, `WorkoutPhase`, `WorkoutDifficulty`, duration option labels, and phase bar colors

- [ ] **Step 1: Write failing unit tests in `RideViewModelTest.kt`**

Add tests covering:
- `openAndCloseWorkoutPicker_andAutoCloseOnDisconnect`: opens picker while connected, verifies `showWorkoutPicker == true`, disconnects, verifies `showWorkoutPicker == false`.
- **Review Focus #5:** `startWorkout_focusesCadenceWithoutMutatingSavedPrimaryStat_cyclesTransiently_andRestoresOnEnd`:
  - Save `PrimaryStat.POWER` in `UserPreferencesRepository`.
  - Start a workout → assert `uiState.effectivePrimaryStat == PrimaryStat.CADENCE` while `preferences.primaryStat == PrimaryStat.POWER`.
  - Call `cyclePrimaryStat()` during active workout → assert `uiState.effectivePrimaryStat == PrimaryStat.SPEED` while `preferences.primaryStat` is STILL `PrimaryStat.POWER`.
  - Call `endWorkout()` → assert `uiState.effectivePrimaryStat == PrimaryStat.POWER`.
- `workoutCuePreferenceSetters_updatePreferences`: calls `setWorkoutSoundCuesEnabled(false)` and `setWorkoutVibrationCuesEnabled(false)` and awaits updated `uiState.preferences`.
- `startWorkout_closesPicker_andDismissWorkoutSummary_clearsSummary`: verifies picker closes automatically when `startWorkout` runs, and `dismissWorkoutSummary` clears `uiState.session.completedWorkoutSummary`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.ui.RideViewModelTest"`
Expected: FAIL with unresolved `openWorkoutPicker` / `effectivePrimaryStat` / `startWorkout`.

- [ ] **Step 3: Implement ViewModel, Settings cue switches, localized strings, and Workout Picker / Chart / Summary UI**

- `RideViewModel.kt`:
  - Add `_showWorkoutPicker = MutableStateFlow(false)` and `_workoutPrimaryStatOverride = MutableStateFlow<PrimaryStat?>(null)`.
  - Observe `sessionManager.state` to clear `_showWorkoutPicker` when not `Connected`/`Reconnecting`, and clear `_workoutPrimaryStatOverride` whenever `activeWorkout == null`.
  - In `startWorkout(plan)`: call `sessionManager.startWorkout(plan)`, set `_workoutPrimaryStatOverride.value = PrimaryStat.CADENCE`, and set `_showWorkoutPicker.value = false`.
  - In `cyclePrimaryStat()`: if `sessionManager.state.value.activeWorkout != null`, cycle `_workoutPrimaryStatOverride` without writing DataStore; otherwise mutate `preferencesRepository.setPrimaryStat(...)` as before.
  - Compute `effectivePrimaryStat = if (session.activeWorkout != null) workoutStatOverride ?: preferences.primaryStat else preferences.primaryStat`.
- `SettingsScreen.kt`: add `onSetWorkoutSoundCuesEnabled: (Boolean) -> Unit` and `onSetWorkoutVibrationCuesEnabled: (Boolean) -> Unit` with two clean `Switch` rows under Ride Preferences (with divider below Auto-disconnect).
- `strings.xml` (`values`, `values-de`, `values-es`): add complete localized copy for all 5 preset names, goal taglines, difficulty tiers (`Easier`, `Standard`, `Harder`, `Peak`), picker headers/labels/buttons, replace-workout dialog, end-workout dialog, reset-workout dialog, active-ride labels (`left`, `Next: %1$s · %2$d`, `Final segment`, `Workout Left`, `Ride Total`, `End`), summary dialog metrics/badges/actions, and Settings sound/vibration switches.
- `WorkoutProfileChart.kt`: reusable `Canvas` bar chart proportional to each segment's `durationSeconds` (height scaled to resistance `1..15`), color-coded by phase (`secondary` emerald for `WARMUP`/`RECOVERY`/`COOLDOWN`, `primary` sky for `STEADY`/`TEMPO`, `tertiary` amber for `CLIMB`/`HARD`), optional horizontal gridlines, optional playhead line + completed/active/upcoming dimming.
- `WorkoutPickerScreen.kt`: handles `BackHandler`, remembers last-selected `(durationId, difficulty)` per preset in memory, renders 2-step phone flow (Catalog List → Customize & Start) and 2-pane tablet layout (`isTablet == true`), uses wrapping `FlowRow` of `FilterChip` for guardrailed Duration & Difficulty selectors, disables `Start Workout` when `!controlsEnabled`, and prompts confirmation before replacing an active workout with `elapsedWorkoutSeconds > 0`.
- `WorkoutSummaryDialog.kt`: Material 3 `AlertDialog` / card showing completion status badge, preset name, difficulty + `elapsed / planned`, 2-column grid (Duration, Distance in Metric/Imperial, Avg Cadence, Avg Resistance formatted `%.1f`, Calories, Avg Est. Power), and `New Workout` + `Back to Free Ride` buttons.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.ui.RideViewModelTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/ui/RideViewModel.kt \
        app/src/main/java/com/domex/bike/ui/settings/SettingsScreen.kt \
        app/src/main/java/com/domex/bike/ui/workout/ \
        app/src/main/res/values/strings.xml \
        app/src/main/res/values-de/strings.xml \
        app/src/main/res/values-es/strings.xml \
        app/src/test/java/com/domex/bike/ui/RideViewModelTest.kt
git commit -m "feat(ui): add WorkoutPickerScreen, WorkoutSummaryDialog, cue settings, and EN/DE/ES strings"
```

---

### Task 6: Active Workout Integration on `RideScreen` & `MainActivity` (All 4 Responsive Layouts)

**Files:**
- Create: `app/src/main/java/com/domex/bike/ui/ride/ActiveWorkoutCard.kt`
- Create: `app/src/main/java/com/domex/bike/ui/ride/CadenceZoneBar.kt`
- Modify: `app/src/main/java/com/domex/bike/ui/ride/RideMetricsComponents.kt`
- Modify: `app/src/main/java/com/domex/bike/ui/ride/ResistanceControlCard.kt`
- Modify: `app/src/main/java/com/domex/bike/ui/ride/RideScreen.kt`
- Modify: `app/src/main/java/com/domex/bike/MainActivity.kt`

**Interfaces:**
- Consumes: Task 1–5 (`ActiveWorkoutState`, `WorkoutSummary`, `WorkoutProfileChart`, `WorkoutPickerScreen`, `WorkoutSummaryDialog`, `WorkoutUiMappers`, `RideViewModel` actions, `MainUiState.effectivePrimaryStat`)
- Produces: Complete end-to-end connected experience across `PORTRAIT_PHONE`, `LANDSCAPE_PHONE`, and `TABLET` (portrait & landscape).

- [ ] **Step 1: Write failing unit test for `computeCadenceMarkerFraction` in `CadenceZoneBarTest.kt`**

Add `app/src/test/java/com/domex/bike/ui/ride/CadenceZoneBarTest.kt` verifying:
- `cadenceRpm == targetRange.first` sits at the left edge of the target band;
- midpoint sits at `0.5f`;
- `0 RPM` clamps cleanly to `0f` and `200 RPM` clamps cleanly to `1f`.

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.ui.ride.CadenceZoneBarTest"`
Expected: FAIL with unresolved `computeCadenceMarkerFraction`.

- [ ] **Step 2: Create `CadenceZoneBar.kt` and `ActiveWorkoutCard.kt` and run test**

- `CadenceZoneBar.kt`:
  - Pure-Compose Style B zone bar (`cadenceRpm: Int`, `targetRange: IntRange`, `compact: Boolean`, `modifier: Modifier`).
  - Extract `internal fun computeCadenceMarkerFraction(cadenceRpm: Int, targetRange: IntRange): Float` mapping `cadenceRpm` onto `[min - 20, max + 20]` (clamped to `0f..1f`), highlight `[targetMin, targetMax]` as the emerald green center band, draw a colored live marker dot (`primary` sky when below range, `secondary` emerald when inside range, `tertiary` amber when above range), and display `"${targetRange.first}–${targetRange.last}"` centered cleanly below.
- `ActiveWorkoutCard.kt`:
  - Decluttered Card 3:
    - Top row: phase pill (`HARD 2/4` when `intervalIndex != null && intervalCount != null`, else phase label) + `"${formatElapsed(segmentRemainingSeconds)} ${stringResource(R.string.workout_time_left_suffix)}"` on the left; small `End` pill button on the right.
    - Middle: `WorkoutProfileChart` using `activeWorkout.effectiveResistanceFor(index)` and playhead `workoutElapsedSeconds.toFloat() / plan.totalDurationSeconds.toFloat()`.
    - Footer: workout preset title on the left; `Next: ${phaseLabel} · ${nextEffectiveResistance}` chip on the right (or `Final segment` when `nextSegment == null`).

Run: `./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr :app:testDebugUnitTest --tests "com.domex.bike.ui.ride.CadenceZoneBarTest"`
Expected: PASS.

- [ ] **Step 3: Update `RideMetricsComponents.kt`, `ResistanceControlCard.kt`, `RideScreen.kt`, and `MainActivity.kt`**

- `RideMetricsComponents.kt`:
  - `PrimaryStatCard`: accept `cadenceTargetRange: IntRange? = null` and `wideLayout: Boolean = false`. Keep `Icons.Rounded.SwapHoriz` in top-right corner always. When `primaryStat == PrimaryStat.CADENCE && cadenceTargetRange != null`, render `CadenceZoneBar` below the readout (or beside it when `wideLayout == true` on landscape phone).
  - `TimeStatCard`: accept `workoutRemainingSeconds: Int? = null`, `showWorkoutRemaining: Boolean = true`, `onToggleTimeMode: (() -> Unit)? = null`. When `workoutRemainingSeconds != null`, make the card clickable with `Icons.Rounded.SwapHoriz` in the top-right corner, showing `Workout Left` + `Total MM:SS` underneath (or swapped to `Ride Total` + `Left MM:SS` underneath).
  - `ResetSessionDialog`: add `isWorkoutActive: Boolean = false`; when `true`, use the localized copy clearly stating that ride stats will be reset **and the current workout will restart from 0:00**.
  - Add `EndWorkoutDialog(onConfirm, onDismiss)`.
- `ResistanceControlCard.kt`:
  - Add `showSlider: Boolean = true` and `plannedResistanceDelta: Int? = null`.
  - When `plannedResistanceDelta != null && plannedResistanceDelta != 0`, render a compact amber delta badge (`+2` / `-1`) right beside the resistance readout number.
  - When `!showSlider`, omit the `Slider` + `1..15` labels cleanly so the horizontal `[ − ]  9 (-1)  [ + ]` row gets full card height.
- `RideScreen.kt`:
  - Add callbacks: `onOpenWorkoutPicker: () -> Unit`, `onEndWorkout: () -> Unit`, and state `showEndWorkoutDialog` + `showWorkoutRemaining` (reset when `activeWorkout == null`).
  - Top bar: add Workouts `IconButton` on `PORTRAIT_PHONE` (icon-only, e.g., `Icons.Rounded.FitnessCenter`) and `TextButton` (icon + label) on `LANDSCAPE_PHONE` and `TABLET`.
  - When `session.activeWorkout == null`: free-ride layouts remain 100% identical to today.
  - When `session.activeWorkout != null`:
    - Use `uiState.effectivePrimaryStat` for both `PrimaryStatCard` and tablet `FullStatsGrid(excludedStat = uiState.effectivePrimaryStat)` so Cadence is never duplicated in the tablet stats grid.
    - `PORTRAIT_PHONE` Page 1: Top row (`PrimaryStatCard` + `TimeStatCard`) → `ActiveWorkoutCard` → `ResistanceControlCard(horizontalControls = true, showSlider = false, plannedResistanceDelta = ...)`.
    - `LANDSCAPE_PHONE` Page 1: Left `58%` stacks `ActiveWorkoutCard` above `ResistanceControlCard(horizontalControls = true, showSlider = false, ...)`; Right `42%` stacks `PrimaryStatCard(wideLayout = true)` above `TimeStatCard`.
    - `TABLET` Landscape: Left `45%` stacks `ActiveWorkoutCard` above `ResistanceControlCard(horizontalControls = true, showSlider = false, ...)`; Right `55%` keeps Top row (`PrimaryStatCard` + `TimeStatCard`) above `FullStatsGrid` + `SessionControlsRow`.
    - `TABLET` Portrait: Vertical stack of Top row (`PrimaryStatCard` + `TimeStatCard`) → `ActiveWorkoutCard` → `ResistanceControlCard(horizontalControls = true, showSlider = false, ...)` → `FullStatsGrid` + `SessionControlsRow`.
  - Wire `End` button: if `activeWorkout.workoutElapsedSeconds > 0`, show `EndWorkoutDialog`; else call `onEndWorkout()` directly.
- `MainActivity.kt`:
  - Wire `SettingsScreen` new cue callbacks, `WorkoutPickerScreen` (shown when `uiState.showWorkoutPicker`), `RideScreen` new workout callbacks, and `WorkoutSummaryDialog` (shown when `uiState.session.completedWorkoutSummary != null` — `New Workout` calls `dismissWorkoutSummary()` + `openWorkoutPicker()`, `Back to Free Ride` calls `dismissWorkoutSummary()`).

- [ ] **Step 4: Run full unit test suite & debug APK build**

Run:
```bash
./gradlew -Dorg.gradle.java.home=/opt/android-studio/jbr testDebugUnitTest --rerun-tasks :app:assembleDebug
```
Expected: ALL unit tests PASS with 0 failures, and `:app:assembleDebug` succeeds cleanly with 0 compilation or resource errors.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/domex/bike/ui/ride/ \
        app/src/main/java/com/domex/bike/MainActivity.kt \
        app/src/test/java/com/domex/bike/ui/ride/CadenceZoneBarTest.kt
git commit -m "feat(ui): integrate active preset workout layouts across phone and tablet RideScreen"
```
