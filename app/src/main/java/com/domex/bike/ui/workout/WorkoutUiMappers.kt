package com.domex.bike.ui.workout

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.domex.bike.R
import com.domex.bike.workout.WorkoutDifficulty
import com.domex.bike.workout.WorkoutDurationOption
import com.domex.bike.workout.WorkoutPhase
import com.domex.bike.workout.WorkoutPlan
import com.domex.bike.workout.WorkoutPresetId
import com.domex.bike.workout.WorkoutSegment

@StringRes
fun workoutPresetTitleRes(presetId: WorkoutPresetId): Int = when (presetId) {
    WorkoutPresetId.ENDURANCE -> R.string.workout_preset_endurance_title
    WorkoutPresetId.ROLLING_HILLS -> R.string.workout_preset_rolling_hills_title
    WorkoutPresetId.HILL_PYRAMID -> R.string.workout_preset_hill_pyramid_title
    WorkoutPresetId.CARDIO_4X4 -> R.string.workout_preset_cardio_4x4_title
    WorkoutPresetId.QUICK_HIIT -> R.string.workout_preset_quick_hiit_title
}

@StringRes
fun workoutPresetTaglineRes(presetId: WorkoutPresetId): Int = when (presetId) {
    WorkoutPresetId.ENDURANCE -> R.string.workout_preset_endurance_tagline
    WorkoutPresetId.ROLLING_HILLS -> R.string.workout_preset_rolling_hills_tagline
    WorkoutPresetId.HILL_PYRAMID -> R.string.workout_preset_hill_pyramid_tagline
    WorkoutPresetId.CARDIO_4X4 -> R.string.workout_preset_cardio_4x4_tagline
    WorkoutPresetId.QUICK_HIIT -> R.string.workout_preset_quick_hiit_tagline
}

@StringRes
fun workoutPhaseLabelRes(phase: WorkoutPhase): Int = when (phase) {
    WorkoutPhase.WARMUP -> R.string.workout_phase_warmup
    WorkoutPhase.STEADY -> R.string.workout_phase_steady
    WorkoutPhase.TEMPO -> R.string.workout_phase_tempo
    WorkoutPhase.CLIMB -> R.string.workout_phase_climb
    WorkoutPhase.HARD -> R.string.workout_phase_hard
    WorkoutPhase.RECOVERY -> R.string.workout_phase_recovery
    WorkoutPhase.COOLDOWN -> R.string.workout_phase_cooldown
}

@Composable
fun workoutPhaseLabel(segment: WorkoutSegment): String {
    val base = stringResource(workoutPhaseLabelRes(segment.phase))
    val index = segment.intervalIndex
    val count = segment.intervalCount
    return if (index != null && count != null) {
        stringResource(R.string.workout_phase_interval, base, index, count)
    } else {
        base
    }
}

@StringRes
fun workoutDifficultyLabelRes(difficulty: WorkoutDifficulty): Int = when (difficulty) {
    WorkoutDifficulty.EASIER -> R.string.workout_difficulty_easier
    WorkoutDifficulty.STANDARD -> R.string.workout_difficulty_standard
    WorkoutDifficulty.HARDER -> R.string.workout_difficulty_harder
    WorkoutDifficulty.PEAK -> R.string.workout_difficulty_peak
}

@Composable
fun workoutDurationLabel(option: WorkoutDurationOption): String {
    val repeats = option.repeatCountHint
    return if (repeats != null) {
        stringResource(R.string.workout_duration_minutes_repeats, option.totalMinutes, repeats)
    } else {
        stringResource(R.string.workout_duration_minutes, option.totalMinutes)
    }
}

@Composable
fun workoutPhaseColor(phase: WorkoutPhase): Color = when (phase) {
    WorkoutPhase.WARMUP,
    WorkoutPhase.RECOVERY,
    WorkoutPhase.COOLDOWN -> MaterialTheme.colorScheme.secondary

    WorkoutPhase.STEADY,
    WorkoutPhase.TEMPO -> MaterialTheme.colorScheme.primary

    WorkoutPhase.CLIMB,
    WorkoutPhase.HARD -> MaterialTheme.colorScheme.tertiary
}

fun workoutResistanceRange(plan: WorkoutPlan): IntRange {
    val min = plan.segments.minOfOrNull { it.plannedResistance } ?: 1
    val max = plan.segments.maxOfOrNull { it.plannedResistance } ?: 1
    return min..max
}

fun workoutWorkResistanceRange(plan: WorkoutPlan): IntRange {
    val workSegments = plan.segments.filter {
        it.phase != WorkoutPhase.WARMUP && !it.phase.isRestPhase
    }
    val source = workSegments.ifEmpty { plan.segments }
    val min = source.minOfOrNull { it.plannedResistance } ?: 1
    val max = source.maxOfOrNull { it.plannedResistance } ?: 1
    return min..max
}

fun workoutHeadlineCadenceRange(plan: WorkoutPlan): IntRange {
    val peakSegment = plan.segments
        .filter { it.phase != WorkoutPhase.WARMUP && !it.phase.isRestPhase }
        .maxByOrNull { it.plannedResistance }
        ?: plan.segments.maxByOrNull { it.plannedResistance }
    return peakSegment?.cadenceRange ?: 75..85
}

@Composable
fun workoutResistanceRangeLabel(range: IntRange): String {
    return if (range.first == range.last) {
        stringResource(R.string.workout_resistance_single, range.first)
    } else {
        stringResource(R.string.workout_resistance_range, range.first, range.last)
    }
}

@Composable
fun workoutWorkResistanceRangeLabel(range: IntRange): String {
    return if (range.first == range.last) {
        stringResource(R.string.workout_work_resistance_single, range.first)
    } else {
        stringResource(R.string.workout_work_resistance_range, range.first, range.last)
    }
}

@Composable
fun workoutStructureSummary(plan: WorkoutPlan): String {
    val warmupMinutes = plan.segments
        .filter { it.phase == WorkoutPhase.WARMUP }
        .sumOf { it.durationSeconds } / 60
    val cooldownMinutes = plan.segments
        .filter { it.phase == WorkoutPhase.COOLDOWN }
        .sumOf { it.durationSeconds } / 60
    val bodySegments = plan.segments.filter {
        it.phase != WorkoutPhase.WARMUP && it.phase != WorkoutPhase.COOLDOWN
    }

    return when (plan.presetId) {
        WorkoutPresetId.ENDURANCE -> {
            val steady = bodySegments.first()
            stringResource(
                R.string.workout_structure_endurance,
                warmupMinutes,
                steady.durationSeconds / 60,
                steady.plannedResistance,
                steady.cadenceRange.first,
                steady.cadenceRange.last,
                cooldownMinutes
            )
        }

        WorkoutPresetId.ROLLING_HILLS -> {
            val tempo = bodySegments.first { it.phase == WorkoutPhase.TEMPO }
            val climb = bodySegments.first { it.phase == WorkoutPhase.CLIMB }
            val recovery = bodySegments.first { it.phase == WorkoutPhase.RECOVERY }
            val repeats = plan.durationOption.repeatCountHint ?: bodySegments.count { it.phase == WorkoutPhase.CLIMB }
            stringResource(
                R.string.workout_structure_rolling_hills,
                warmupMinutes,
                repeats,
                tempo.durationSeconds / 60,
                tempo.plannedResistance,
                climb.durationSeconds / 60,
                climb.plannedResistance,
                recovery.durationSeconds / 60,
                recovery.plannedResistance,
                cooldownMinutes
            )
        }

        WorkoutPresetId.HILL_PYRAMID -> {
            val levels = bodySegments.joinToString("→") { it.plannedResistance.toString() }
            stringResource(
                R.string.workout_structure_hill_pyramid,
                warmupMinutes,
                bodySegments.size,
                levels,
                cooldownMinutes
            )
        }

        WorkoutPresetId.CARDIO_4X4 -> {
            val hard = bodySegments.first { it.phase == WorkoutPhase.HARD }
            val recovery = bodySegments.first { it.phase == WorkoutPhase.RECOVERY }
            val repeats = plan.durationOption.repeatCountHint ?: bodySegments.count { it.phase == WorkoutPhase.HARD }
            stringResource(
                R.string.workout_structure_cardio_4x4,
                warmupMinutes,
                repeats,
                hard.durationSeconds / 60,
                hard.plannedResistance,
                hard.cadenceRange.first,
                hard.cadenceRange.last,
                recovery.durationSeconds / 60,
                recovery.plannedResistance,
                cooldownMinutes
            )
        }

        WorkoutPresetId.QUICK_HIIT -> {
            val hard = bodySegments.first { it.phase == WorkoutPhase.HARD }
            val recovery = bodySegments.first { it.phase == WorkoutPhase.RECOVERY }
            val repeats = plan.durationOption.repeatCountHint ?: bodySegments.count { it.phase == WorkoutPhase.HARD }
            stringResource(
                R.string.workout_structure_quick_hiit,
                warmupMinutes,
                repeats,
                hard.durationSeconds,
                hard.plannedResistance,
                hard.cadenceRange.first,
                hard.cadenceRange.last,
                recovery.durationSeconds,
                recovery.plannedResistance,
                cooldownMinutes
            )
        }
    }
}
