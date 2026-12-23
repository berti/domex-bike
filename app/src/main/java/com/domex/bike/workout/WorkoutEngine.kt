package com.domex.bike.workout

import com.domex.bike.protocol.DomyosProtocol
import com.domex.bike.protocol.DomyosTelemetry
import kotlin.math.roundToInt

data class WorkoutTickResult(
    val activeState: ActiveWorkoutState?,
    val completedSummary: WorkoutSummary?,
    val targetResistanceChangedTo: Int?,
    val cueEvents: List<WorkoutCueEvent>
)

class WorkoutEngine(private val plan: WorkoutPlan) {
    init {
        require(plan.segments.isNotEmpty()) { "WorkoutPlan must contain at least one segment" }
    }

    var currentState: ActiveWorkoutState = initialState()
        private set

    private var isCompleted: Boolean = false
    private var workoutDistanceKm: Double = 0.0
    private var workoutCalories: Int = 0
    private var lastDistanceKm: Double? = null
    private var lastCalories: Int? = null
    private var resistanceSum: Long = 0L
    private var totalTicks: Int = 0
    private var cadenceSum: Long = 0L
    private var wattsSum: Long = 0L
    private var activePedalingTicks: Int = 0

    fun onTelemetrySample(telemetry: DomyosTelemetry) {
        if (isCompleted) return
        updateDistance(telemetry.distanceKm)
        updateCalories(telemetry.calories)
    }

    fun tick(telemetry: DomyosTelemetry): WorkoutTickResult {
        if (isCompleted) {
            return WorkoutTickResult(
                activeState = null,
                completedSummary = null,
                targetResistanceChangedTo = null,
                cueEvents = emptyList()
            )
        }

        val state = currentState
        resistanceSum += state.currentEffectiveResistance
        totalTicks += 1
        if (telemetry.cadenceRpm > 0) {
            cadenceSum += telemetry.cadenceRpm
            wattsSum += telemetry.estimatedWatts
            activePedalingTicks += 1
        }

        val currentSegment = state.currentSegment
        val nextSegmentElapsed = state.segmentElapsedSeconds + 1
        val nextWorkoutElapsed = state.workoutElapsedSeconds + 1

        if (nextSegmentElapsed < currentSegment.durationSeconds) {
            val nextState = state.copy(
                segmentElapsedSeconds = nextSegmentElapsed,
                workoutElapsedSeconds = nextWorkoutElapsed
            )
            currentState = nextState
            val remaining = currentSegment.durationSeconds - nextSegmentElapsed
            val cues = if (remaining in 1..3 && currentSegment.durationSeconds > 5) {
                listOf(WorkoutCueEvent.CountdownTick(remaining))
            } else {
                emptyList()
            }
            return WorkoutTickResult(
                activeState = nextState,
                completedSummary = null,
                targetResistanceChangedTo = null,
                cueEvents = cues
            )
        }

        val nextIndex = state.currentSegmentIndex + 1
        if (nextIndex < plan.segments.size) {
            val previousEffective = state.currentEffectiveResistance
            val nextSegment = plan.segments[nextIndex]
            val nextEffective = WorkoutCatalog.baseEffectiveResistance(
                segment = nextSegment,
                liveOffset = state.liveResistanceOffset
            )
            val nextState = ActiveWorkoutState(
                plan = plan,
                currentSegmentIndex = nextIndex,
                segmentElapsedSeconds = 0,
                workoutElapsedSeconds = nextWorkoutElapsed,
                liveResistanceOffset = state.liveResistanceOffset,
                currentSegmentOverrideResistance = null,
                currentEffectiveResistance = nextEffective
            )
            currentState = nextState
            val changedTo = if (nextEffective != previousEffective) nextEffective else null
            return WorkoutTickResult(
                activeState = nextState,
                completedSummary = null,
                targetResistanceChangedTo = changedTo,
                cueEvents = listOf(
                    WorkoutCueEvent.SegmentChanged(
                        phase = nextSegment.phase,
                        targetResistance = nextEffective,
                        isHarder = nextEffective > previousEffective
                    )
                )
            )
        }

        currentState = state.copy(
            segmentElapsedSeconds = nextSegmentElapsed,
            workoutElapsedSeconds = nextWorkoutElapsed
        )
        isCompleted = true
        return WorkoutTickResult(
            activeState = null,
            completedSummary = buildSummary(completed = true),
            targetResistanceChangedTo = null,
            cueEvents = listOf(WorkoutCueEvent.WorkoutCompleted)
        )
    }

    fun stepResistance(delta: Int): ActiveWorkoutState {
        if (isCompleted) return currentState

        val state = currentState
        val segment = state.currentSegment
        val desired = (state.currentEffectiveResistance + delta)
            .coerceIn(DomyosProtocol.MIN_RESISTANCE, DomyosProtocol.MAX_RESISTANCE)
        val isCappedRestPhase = segment.phase.isRestPhase &&
            state.liveResistanceOffset > 0 &&
            (segment.plannedResistance + state.liveResistanceOffset) >
            maxOf(segment.plannedResistance, WorkoutCatalog.REST_PHASE_POSITIVE_OFFSET_CAP)

        val nextState = if (isCappedRestPhase) {
            state.copy(
                currentSegmentOverrideResistance = desired,
                currentEffectiveResistance = desired
            )
        } else {
            state.copy(
                liveResistanceOffset = desired - segment.plannedResistance,
                currentSegmentOverrideResistance = null,
                currentEffectiveResistance = desired
            )
        }
        currentState = nextState
        return nextState
    }

    fun finishEarly(): WorkoutSummary? {
        if (isCompleted || currentState.workoutElapsedSeconds == 0) return null
        isCompleted = true
        return buildSummary(completed = false)
    }

    fun restart(): ActiveWorkoutState {
        isCompleted = false
        workoutDistanceKm = 0.0
        workoutCalories = 0
        lastDistanceKm = null
        lastCalories = null
        resistanceSum = 0L
        totalTicks = 0
        cadenceSum = 0L
        wattsSum = 0L
        activePedalingTicks = 0
        return initialState().also { currentState = it }
    }

    private fun initialState(): ActiveWorkoutState {
        val firstSegment = plan.segments[0]
        return ActiveWorkoutState(
            plan = plan,
            currentSegmentIndex = 0,
            segmentElapsedSeconds = 0,
            workoutElapsedSeconds = 0,
            liveResistanceOffset = 0,
            currentSegmentOverrideResistance = null,
            currentEffectiveResistance = WorkoutCatalog.baseEffectiveResistance(firstSegment, 0)
        )
    }

    private fun updateDistance(currentKm: Double) {
        val safeKm = currentKm.coerceAtLeast(0.0)
        val previous = lastDistanceKm
        if (previous == null) {
            lastDistanceKm = safeKm
        } else if (safeKm >= previous) {
            workoutDistanceKm += (safeKm - previous)
            lastDistanceKm = safeKm
        } else {
            if (safeKm > 0.0) {
                workoutDistanceKm += safeKm
            }
            lastDistanceKm = safeKm
        }
    }

    private fun updateCalories(currentCalories: Int) {
        val safeCalories = currentCalories.coerceAtLeast(0)
        val previous = lastCalories
        if (previous == null) {
            lastCalories = safeCalories
        } else if (safeCalories >= previous) {
            workoutCalories += (safeCalories - previous)
            lastCalories = safeCalories
        } else {
            if (safeCalories > 0) {
                workoutCalories += safeCalories
            }
            lastCalories = safeCalories
        }
    }

    private fun buildSummary(completed: Boolean): WorkoutSummary = WorkoutSummary(
        presetId = plan.presetId,
        difficulty = plan.difficulty,
        completed = completed,
        elapsedSeconds = currentState.workoutElapsedSeconds,
        plannedDurationSeconds = plan.totalDurationSeconds,
        distanceKm = workoutDistanceKm,
        calories = workoutCalories,
        averageCadenceRpm = if (activePedalingTicks == 0) {
            0
        } else {
            (cadenceSum.toDouble() / activePedalingTicks).roundToInt()
        },
        averageResistance = if (totalTicks == 0) {
            0.0
        } else {
            resistanceSum.toDouble() / totalTicks
        },
        averageEstimatedWatts = if (activePedalingTicks == 0) {
            0
        } else {
            (wattsSum.toDouble() / activePedalingTicks).roundToInt()
        }
    )
}
