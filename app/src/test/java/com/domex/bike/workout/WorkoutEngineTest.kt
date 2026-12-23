package com.domex.bike.workout

import com.domex.bike.protocol.DomyosTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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

        // Tick 6 (final second of WARMUP) -> transitions to HARD (10)
        val transition = engine.tick(sample1)
        assertEquals(10, transition.targetResistanceChangedTo)
        assertEquals(
            listOf(WorkoutCueEvent.SegmentChanged(WorkoutPhase.HARD, 10, isHarder = true)),
            transition.cueEvents
        )

        // Finish remaining 6s in HARD with sample2 -> natural completion
        val sample2 = sample1.copy(cadenceRpm = 90, estimatedWatts = 200, distanceKm = 1.5, calories = 25)
        engine.onTelemetrySample(sample2)
        repeat(5) { engine.tick(sample2) }
        val done = engine.tick(sample2)
        assertNull(done.activeState)
        assertEquals(listOf(WorkoutCueEvent.WorkoutCompleted), done.cueEvents)
        val summary = requireNotNull(done.completedSummary)
        assertTrue(summary.completed)
        assertEquals(WorkoutPresetId.ENDURANCE, summary.presetId)
        assertEquals(WorkoutDifficulty.STANDARD, summary.difficulty)
        assertEquals(12, summary.elapsedSeconds)
        assertEquals(12, summary.plannedDurationSeconds)
        assertEquals(0.5, summary.distanceKm, 0.001)
        assertEquals(15, summary.calories)
        assertEquals(85, summary.averageCadenceRpm)
        assertEquals(160, summary.averageEstimatedWatts)
        assertEquals(6.5, summary.averageResistance, 0.05)
    }

    @Test
    fun tick_shortSegmentSkipsCountdown_andTracksIsHarderAndUnchangedTarget() {
        val plan = WorkoutPlan(
            presetId = WorkoutPresetId.QUICK_HIIT,
            difficulty = WorkoutDifficulty.STANDARD,
            durationOption = WorkoutDurationOption("test", 1),
            segments = listOf(
                WorkoutSegment(WorkoutPhase.HARD, 5, 10, 90..105),
                WorkoutSegment(WorkoutPhase.RECOVERY, 2, 10, 70..80),
                WorkoutSegment(WorkoutPhase.COOLDOWN, 2, 2, 70..80)
            )
        )
        val engine = WorkoutEngine(plan)
        val sample = DomyosTelemetry(cadenceRpm = 90, estimatedWatts = 200)

        // durationSeconds == 5 -> no CountdownTick events emitted before transition
        repeat(4) { assertTrue(engine.tick(sample).cueEvents.isEmpty()) }
        val equalTransition = engine.tick(sample)
        assertNull(equalTransition.targetResistanceChangedTo)
        assertEquals(
            listOf(WorkoutCueEvent.SegmentChanged(WorkoutPhase.RECOVERY, 10, isHarder = false)),
            equalTransition.cueEvents
        )

        engine.tick(sample)
        val easierTransition = engine.tick(sample)
        assertEquals(2, easierTransition.targetResistanceChangedTo)
        assertEquals(
            listOf(WorkoutCueEvent.SegmentChanged(WorkoutPhase.COOLDOWN, 2, isHarder = false)),
            easierTransition.cueEvents
        )
    }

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
    fun stepResistance_insideUncappedRecoveryAndCappedCooldown_appliesExactRule() {
        val plan = WorkoutPlan(
            presetId = WorkoutPresetId.CARDIO_4X4,
            difficulty = WorkoutDifficulty.STANDARD,
            durationOption = WorkoutDurationOption("test", 1),
            segments = listOf(
                WorkoutSegment(WorkoutPhase.RECOVERY, 2, 3, 70..80),
                WorkoutSegment(WorkoutPhase.COOLDOWN, 2, 2, 70..80)
            )
        )
        val engine = WorkoutEngine(plan)
        val sample = DomyosTelemetry(cadenceRpm = 75)

        // RECOVERY planned 3, liveOffset +2 -> raw 5 == cap 5 -> NOT capped yet
        repeat(2) { engine.stepResistance(+1) }
        assertEquals(5, engine.currentState.currentEffectiveResistance)
        assertEquals(+2, engine.currentState.liveResistanceOffset)
        assertNull(engine.currentState.currentSegmentOverrideResistance)

        // Stepping +1 updates liveResistanceOffset to +3 (still uncapped branch since prior raw was 5)
        val bumped = engine.stepResistance(+1)
        assertEquals(6, bumped.currentEffectiveResistance)
        assertEquals(+3, bumped.liveResistanceOffset)
        assertNull(bumped.currentSegmentOverrideResistance)

        // Enter COOLDOWN (planned 2, offset +3 -> raw 5 == cap 5 -> not capped)
        engine.tick(sample)
        val cooldownTransition = engine.tick(sample)
        assertEquals(5, cooldownTransition.targetResistanceChangedTo)
        assertEquals(+3, engine.currentState.liveResistanceOffset)

        // Push offset to +4 so COOLDOWN becomes capped (2 + 4 = 6 > 5)
        val cooldownBumped = engine.stepResistance(+1)
        assertEquals(6, cooldownBumped.currentEffectiveResistance)
        assertEquals(+4, cooldownBumped.liveResistanceOffset)
        assertNull(cooldownBumped.currentSegmentOverrideResistance)

        // Now COOLDOWN IS capped (2 + 4 > 5), so nudging -1 sets override and preserves offset +4
        val cooldownOverridden = engine.stepResistance(-1)
        assertEquals(5, cooldownOverridden.currentEffectiveResistance)
        assertEquals(+4, cooldownOverridden.liveResistanceOffset)
        assertEquals(5, cooldownOverridden.currentSegmentOverrideResistance)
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

    @Test
    fun stepResistance_clampsToHardwareRange() {
        val plan = WorkoutPlan(
            presetId = WorkoutPresetId.ENDURANCE,
            difficulty = WorkoutDifficulty.STANDARD,
            durationOption = WorkoutDurationOption("test", 1),
            segments = listOf(WorkoutSegment(WorkoutPhase.STEADY, 10, 2, 80..90))
        )
        val engine = WorkoutEngine(plan)

        val minState = engine.stepResistance(-10)
        assertEquals(1, minState.currentEffectiveResistance)
        assertEquals(-1, minState.liveResistanceOffset)

        val maxState = engine.stepResistance(+20)
        assertEquals(15, maxState.currentEffectiveResistance)
        assertEquals(+13, maxState.liveResistanceOffset)
    }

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
    fun summary_excludesZeroCadenceTicksFromCadenceAndWatts_butIncludesResistance() {
        val plan = WorkoutPlan(
            presetId = WorkoutPresetId.ENDURANCE,
            difficulty = WorkoutDifficulty.STANDARD,
            durationOption = WorkoutDurationOption("test", 1),
            segments = listOf(WorkoutSegment(WorkoutPhase.STEADY, 10, 6, 80..90))
        )
        val engine = WorkoutEngine(plan)
        engine.tick(DomyosTelemetry(cadenceRpm = 0, estimatedWatts = 50))
        engine.stepResistance(+4)
        engine.tick(DomyosTelemetry(cadenceRpm = 81, estimatedWatts = 151))
        engine.tick(DomyosTelemetry(cadenceRpm = 82, estimatedWatts = 152))

        val summary = requireNotNull(engine.finishEarly())
        // Rounded mean of 81, 82 -> 82; rounded mean of 151, 152 -> 152
        assertEquals(82, summary.averageCadenceRpm)
        assertEquals(152, summary.averageEstimatedWatts)
        // Resistance across ticks: 6, 10, 10 -> 26 / 3
        assertEquals(26.0 / 3.0, summary.averageResistance, 0.001)
    }

    @Test
    fun finishEarly_atZeroSeconds_returnsNull_andRestartZeroesStateAndTelemetryBaselines() {
        val plan = WorkoutCatalog.buildPlan(WorkoutPresetId.ENDURANCE, "20m", WorkoutDifficulty.STANDARD)
        val engine = WorkoutEngine(plan)
        assertNull(engine.finishEarly())

        engine.onTelemetrySample(DomyosTelemetry(cadenceRpm = 80, estimatedWatts = 150, distanceKm = 10.0, calories = 200))
        engine.onTelemetrySample(DomyosTelemetry(cadenceRpm = 80, estimatedWatts = 150, distanceKm = 11.2, calories = 230))
        engine.stepResistance(+2)
        engine.tick(DomyosTelemetry(cadenceRpm = 80, estimatedWatts = 150, distanceKm = 11.2, calories = 230))

        val restarted = engine.restart()
        assertEquals(0, restarted.workoutElapsedSeconds)
        assertEquals(0, restarted.currentSegmentIndex)
        assertEquals(0, restarted.liveResistanceOffset)
        assertNull(restarted.currentSegmentOverrideResistance)
        assertEquals(plan.segments.first().plannedResistance, restarted.currentEffectiveResistance)
        assertNull(engine.finishEarly())

        // After restart, first telemetry sample establishes a fresh baseline rather than diffing against 11.2 / 230
        engine.onTelemetrySample(DomyosTelemetry(cadenceRpm = 85, estimatedWatts = 160, distanceKm = 12.0, calories = 250))
        engine.onTelemetrySample(DomyosTelemetry(cadenceRpm = 85, estimatedWatts = 160, distanceKm = 12.4, calories = 262))
        engine.tick(DomyosTelemetry(cadenceRpm = 85, estimatedWatts = 160, distanceKm = 12.4, calories = 262))

        val summary = requireNotNull(engine.finishEarly())
        assertEquals(0.4, summary.distanceKm, 0.001)
        assertEquals(12, summary.calories)
        assertEquals(85, summary.averageCadenceRpm)
        assertEquals(160, summary.averageEstimatedWatts)
        assertEquals(plan.segments.first().plannedResistance.toDouble(), summary.averageResistance, 0.001)
    }

    @Test
    fun completedEngine_ignoresSubsequentTicksStepsAndFinishEarly() {
        val plan = WorkoutPlan(
            presetId = WorkoutPresetId.ENDURANCE,
            difficulty = WorkoutDifficulty.STANDARD,
            durationOption = WorkoutDurationOption("test", 1),
            segments = listOf(WorkoutSegment(WorkoutPhase.STEADY, 1, 5, 80..90))
        )
        val engine = WorkoutEngine(plan)
        val done = engine.tick(DomyosTelemetry(cadenceRpm = 80, estimatedWatts = 120))
        assertNotNullSummary(done.completedSummary)

        val stateAfterDone = engine.currentState
        assertEquals(stateAfterDone, engine.stepResistance(+2))
        val extraTick = engine.tick(DomyosTelemetry(cadenceRpm = 90, estimatedWatts = 200))
        assertNull(extraTick.activeState)
        assertNull(extraTick.completedSummary)
        assertNull(extraTick.targetResistanceChangedTo)
        assertTrue(extraTick.cueEvents.isEmpty())
        assertNull(engine.finishEarly())
    }

    private fun assertNotNullSummary(summary: WorkoutSummary?) {
        requireNotNull(summary)
    }
}
