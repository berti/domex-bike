package com.domex.bike.session

import kotlinx.coroutines.flow.StateFlow

sealed interface ResistanceSource {
    data object Manual : ResistanceSource
}

interface ResistanceController {
    val source: StateFlow<ResistanceSource>
    fun requestManualResistance(level: Int)
}
