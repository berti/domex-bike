package com.domex.bike.workout

enum class WorkoutPresetId {
    ENDURANCE,
    ROLLING_HILLS,
    HILL_PYRAMID,
    CARDIO_4X4,
    QUICK_HIIT
}

enum class WorkoutPhase {
    WARMUP,
    STEADY,
    TEMPO,
    CLIMB,
    HARD,
    RECOVERY,
    COOLDOWN;

    val isRestPhase: Boolean
        get() = this == RECOVERY || this == COOLDOWN
}

enum class WorkoutDifficulty {
    EASIER,
    STANDARD,
    HARDER,
    PEAK
}

data class WorkoutDurationOption(
    val id: String,
    val totalMinutes: Int,
    val repeatCountHint: Int? = null
)

data class WorkoutSegment(
    val phase: WorkoutPhase,
    val durationSeconds: Int,
    val plannedResistance: Int,
    val cadenceRange: IntRange,
    val intervalIndex: Int? = null,
    val intervalCount: Int? = null
)

data class WorkoutPlan(
    val presetId: WorkoutPresetId,
    val difficulty: WorkoutDifficulty,
    val durationOption: WorkoutDurationOption,
    val segments: List<WorkoutSegment>
) {
    val totalDurationSeconds: Int
        get() = segments.sumOf { it.durationSeconds }
}

data class WorkoutPreset(
    val id: WorkoutPresetId,
    val defaultDurationId: String,
    val durationOptions: List<WorkoutDurationOption>,
    val defaultDifficulty: WorkoutDifficulty = WorkoutDifficulty.STANDARD,
    val difficultyOptions: List<WorkoutDifficulty>
)

data class ActiveWorkoutState(
    val plan: WorkoutPlan,
    val currentSegmentIndex: Int,
    val segmentElapsedSeconds: Int,
    val workoutElapsedSeconds: Int,
    val liveResistanceOffset: Int,
    val currentSegmentOverrideResistance: Int?,
    val currentEffectiveResistance: Int
) {
    val currentSegment: WorkoutSegment
        get() = plan.segments[currentSegmentIndex]

    val nextSegment: WorkoutSegment?
        get() = plan.segments.getOrNull(currentSegmentIndex + 1)

    val segmentRemainingSeconds: Int
        get() = (currentSegment.durationSeconds - segmentElapsedSeconds).coerceAtLeast(0)

    val workoutRemainingSeconds: Int
        get() = (plan.totalDurationSeconds - workoutElapsedSeconds).coerceAtLeast(0)

    val displayedResistanceDelta: Int
        get() = currentEffectiveResistance - currentSegment.plannedResistance

    fun effectiveResistanceFor(segmentIndex: Int): Int {
        val segment = plan.segments[segmentIndex]
        val base = WorkoutCatalog.baseEffectiveResistance(segment, liveResistanceOffset)
        return if (segmentIndex == currentSegmentIndex) {
            currentSegmentOverrideResistance ?: base
        } else {
            base
        }
    }
}

data class WorkoutSummary(
    val presetId: WorkoutPresetId,
    val difficulty: WorkoutDifficulty,
    val completed: Boolean,
    val elapsedSeconds: Int,
    val plannedDurationSeconds: Int,
    val distanceKm: Double,
    val calories: Int,
    val averageCadenceRpm: Int,
    val averageResistance: Double,
    val averageEstimatedWatts: Int
)

sealed interface WorkoutCueEvent {
    data class CountdownTick(val secondsRemaining: Int) : WorkoutCueEvent
    data class SegmentChanged(
        val phase: WorkoutPhase,
        val targetResistance: Int,
        val isHarder: Boolean
    ) : WorkoutCueEvent
    data object WorkoutCompleted : WorkoutCueEvent
}
