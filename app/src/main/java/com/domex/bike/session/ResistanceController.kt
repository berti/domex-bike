package com.domex.bike.session

import com.domex.bike.workout.WorkoutPresetId
import kotlinx.coroutines.flow.StateFlow

sealed interface ResistanceSource {
    data object Manual : ResistanceSource
    data class Workout(val presetId: WorkoutPresetId) : ResistanceSource
}

interface ResistanceController {
    val source: StateFlow<ResistanceSource>
    fun requestManualResistance(level: Int)
}
