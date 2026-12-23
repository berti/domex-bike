package com.domex.bike.session

import com.domex.bike.ble.BikeTransportType
import com.domex.bike.ble.ConnectionState
import com.domex.bike.ble.ScannedBike
import com.domex.bike.protocol.DomyosProtocol
import com.domex.bike.protocol.DomyosTelemetry
import com.domex.bike.workout.ActiveWorkoutState
import com.domex.bike.workout.WorkoutSummary

enum class TimerStatus {
    IDLE,
    RUNNING,
    AUTO_PAUSED,
    MANUAL_PAUSED
}

sealed interface DisconnectNotice {
    data class InactivityTimeout(val timeoutMinutes: Int) : DisconnectNotice
}

data class RideSessionState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val transportType: BikeTransportType = BikeTransportType.BLE,
    val scannedBikes: List<ScannedBike> = emptyList(),
    val telemetry: DomyosTelemetry = DomyosTelemetry(),
    val targetResistance: Int = DomyosProtocol.MIN_RESISTANCE,
    val elapsedSeconds: Int = 0,
    val sessionDistanceKm: Double = 0.0,
    val sessionCalories: Int = 0,
    val timerStatus: TimerStatus = TimerStatus.IDLE,
    val disconnectNotice: DisconnectNotice? = null,
    val activeWorkout: ActiveWorkoutState? = null,
    val completedWorkoutSummary: WorkoutSummary? = null,
    val debugLogs: List<String> = emptyList()
)
