package com.domex.bike.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutCatalogTest {
    @Test
    fun allPresets_allDurationAndDifficultyCombinations_produceValidInRangePlans() {
        assertEquals(5, WorkoutCatalog.presets.size)
        for (preset in WorkoutCatalog.presets) {
            assertEquals(preset, WorkoutCatalog.preset(preset.id))
            assertEquals(WorkoutDifficulty.STANDARD, preset.defaultDifficulty)
            assertTrue(preset.durationOptions.any { it.id == preset.defaultDurationId })
            for (duration in preset.durationOptions) {
                for (difficulty in preset.difficultyOptions) {
                    val plan = WorkoutCatalog.buildPlan(preset.id, duration.id, difficulty)
                    assertEquals(preset.id, plan.presetId)
                    assertEquals(difficulty, plan.difficulty)
                    assertEquals(duration, plan.durationOption)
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
        assertTrue(recoverySegments.all { it.durationSeconds == 180 && it.plannedResistance == 3 && it.cadenceRange == 70..80 })
        // Second-to-last segment is HARD 4/4, followed directly by COOLDOWN
        assertEquals(WorkoutPhase.HARD, plan.segments[plan.segments.lastIndex - 1].phase)
        assertEquals(WorkoutPhase.COOLDOWN, plan.segments.last().phase)
        assertEquals(300, plan.segments.last().durationSeconds)
    }

    @Test
    fun quickHiit_scalesRepeatCountOnly_preserving40s20sRatio() {
        val shortPlan = WorkoutCatalog.buildPlan(WorkoutPresetId.QUICK_HIIT, "16m", WorkoutDifficulty.STANDARD)
        val longPlan = WorkoutCatalog.buildPlan(WorkoutPresetId.QUICK_HIIT, "28m", WorkoutDifficulty.PEAK)
        val shortHard = shortPlan.segments.filter { it.phase == WorkoutPhase.HARD }
        val longHard = longPlan.segments.filter { it.phase == WorkoutPhase.HARD }
        assertEquals(8, shortHard.size)
        assertEquals(20, longHard.size)
        assertTrue(shortHard.all { it.durationSeconds == 40 && it.plannedResistance == 11 && it.cadenceRange == 90..105 })
        assertTrue(longHard.all { it.durationSeconds == 40 && it.plannedResistance == 14 && it.cadenceRange == 90..105 })
        assertTrue(longPlan.segments.filter { it.phase == WorkoutPhase.RECOVERY }.all { it.durationSeconds == 20 && it.plannedResistance == 4 })
        assertEquals((1..20).toList(), longHard.map { it.intervalIndex })
        assertTrue(longHard.all { it.intervalCount == 20 })
    }

    @Test
    fun hillPyramid_isSymmetricAndScalesStepDurations() {
        val plan = WorkoutCatalog.buildPlan(WorkoutPresetId.HILL_PYRAMID, "30m", WorkoutDifficulty.STANDARD)
        val main = plan.segments.filter { !it.phase.isRestPhase && it.phase != WorkoutPhase.WARMUP }
        assertEquals(listOf(7, 9, 11, 12, 11, 9, 7), main.map { it.plannedResistance })
        assertEquals(listOf(180, 180, 180, 240, 180, 180, 180), main.map { it.durationSeconds })

        val longPeak = WorkoutCatalog.buildPlan(WorkoutPresetId.HILL_PYRAMID, "38m", WorkoutDifficulty.PEAK)
        val longMain = longPeak.segments.filter { !it.phase.isRestPhase && it.phase != WorkoutPhase.WARMUP }
        assertEquals(listOf(9, 11, 13, 14, 13, 11, 9), longMain.map { it.plannedResistance })
        assertEquals(listOf(240, 240, 240, 360, 240, 240, 240), longMain.map { it.durationSeconds })
    }

    @Test
    fun enduranceAndRollingHills_matchSpecResistanceAndDurations() {
        val endPeak = WorkoutCatalog.buildPlan(WorkoutPresetId.ENDURANCE, "45m", WorkoutDifficulty.PEAK)
        assertEquals(45 * 60, endPeak.totalDurationSeconds)
        assertEquals(8, endPeak.segments.first { it.phase == WorkoutPhase.STEADY }.plannedResistance)
        assertEquals(listOf(3, 5), endPeak.segments.filter { it.phase == WorkoutPhase.WARMUP }.map { it.plannedResistance })

        val hillsStd = WorkoutCatalog.buildPlan(WorkoutPresetId.ROLLING_HILLS, "30m", WorkoutDifficulty.STANDARD)
        assertEquals(4, hillsStd.segments.count { it.phase == WorkoutPhase.CLIMB })
        assertEquals(10, hillsStd.segments.first { it.phase == WorkoutPhase.CLIMB }.plannedResistance)
        assertEquals(5, hillsStd.segments.first { it.phase == WorkoutPhase.RECOVERY }.plannedResistance)
    }

    @Test
    fun unknownDurationId_fallsBackToPresetDefaultDuration() {
        val plan = WorkoutCatalog.buildPlan(WorkoutPresetId.ENDURANCE, "unknown-duration", WorkoutDifficulty.STANDARD)
        assertEquals("30m", plan.durationOption.id)
        assertEquals(30 * 60, plan.totalDurationSeconds)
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

    @Test
    fun activeWorkoutState_helpersAndEffectiveResistanceOverridesWorkCorrectly() {
        val plan = WorkoutCatalog.buildPlan(WorkoutPresetId.CARDIO_4X4, "35m", WorkoutDifficulty.STANDARD)
        val recoveryIndex = plan.segments.indexOfFirst { it.phase == WorkoutPhase.RECOVERY }
        val recoverySeg = plan.segments[recoveryIndex]

        val state = ActiveWorkoutState(
            plan = plan,
            currentSegmentIndex = recoveryIndex,
            segmentElapsedSeconds = 45,
            workoutElapsedSeconds = 585,
            liveResistanceOffset = +4,
            currentSegmentOverrideResistance = 7,
            currentEffectiveResistance = 7
        )

        assertEquals(recoverySeg, state.currentSegment)
        assertEquals(plan.segments[recoveryIndex + 1], state.nextSegment)
        assertEquals(recoverySeg.durationSeconds - 45, state.segmentRemainingSeconds)
        assertEquals(plan.totalDurationSeconds - 585, state.workoutRemainingSeconds)
        assertEquals(7 - recoverySeg.plannedResistance, state.displayedResistanceDelta)
        assertEquals(7, state.effectiveResistanceFor(recoveryIndex))
        // Next hard segment (index + 1) uses baseEffectiveResistance with live offset (+4 -> 11 + 4 = 15)
        assertEquals(15, state.effectiveResistanceFor(recoveryIndex + 1))

        val lastIndex = plan.segments.lastIndex
        val finalState = state.copy(
            currentSegmentIndex = lastIndex,
            currentSegmentOverrideResistance = null,
            currentEffectiveResistance = 5
        )
        assertNull(finalState.nextSegment)
        assertEquals(5, finalState.effectiveResistanceFor(lastIndex))
    }
}
