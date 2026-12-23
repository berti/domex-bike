package com.domex.bike.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.domex.bike.MainActivity
import com.domex.bike.R
import com.domex.bike.ble.ConnectionState
import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.UnitSystem
import com.domex.bike.prefs.UserPreferences
import com.domex.bike.protocol.DomyosProtocol
import com.domex.bike.ui.format.UnitFormatter
import com.domex.bike.workout.ActiveWorkoutState
import com.domex.bike.workout.WorkoutPhase

object RideNotificationFormatter {
    fun formatContentText(
        state: RideSessionState,
        prefs: UserPreferences,
        statusLabel: String,
        primaryStatText: String,
        resistanceLabel: String,
        workoutSummaryText: String? = null
    ): String {
        return if (state.connectionState is ConnectionState.Connected) {
            if (!workoutSummaryText.isNullOrBlank()) {
                "$statusLabel · $workoutSummaryText · $primaryStatText · $resistanceLabel"
            } else {
                val elapsed = UnitFormatter.formatElapsed(state.elapsedSeconds)
                "$statusLabel · $elapsed · $primaryStatText · $resistanceLabel"
            }
        } else {
            statusLabel
        }
    }
}

class RideNotificationBuilder(private val context: Context) {

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        NotificationManagerCompat.from(context).createNotificationChannel(channel)
    }

    fun build(state: RideSessionState, prefs: UserPreferences): Notification {
        val title = formatTitle(state.connectionState)
        val statusLabel = formatStatusLabel(state)
        val primaryStatText = formatPrimaryStat(state, prefs)
        val resistanceLabel = context.getString(
            R.string.resistance_level_of_max,
            state.targetResistance,
            DomyosProtocol.MAX_RESISTANCE
        )
        val workoutSummaryText = state.activeWorkout?.let(::formatWorkoutSummary)
        val contentText = RideNotificationFormatter.formatContentText(
            state = state,
            prefs = prefs,
            statusLabel = statusLabel,
            primaryStatText = primaryStatText,
            resistanceLabel = resistanceLabel,
            workoutSummaryText = workoutSummaryText
        )

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = Intent(context, RideSessionService::class.java).apply {
            action = RideSessionService.ACTION_DISCONNECT
        }
        val disconnectPendingIntent = PendingIntent.getService(
            context,
            REQUEST_CODE_DISCONNECT,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bike)
            .setContentTitle(title)
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentPendingIntent)
            .addAction(
                0,
                context.getString(R.string.notification_action_disconnect),
                disconnectPendingIntent
            )
            .build()
    }

    private fun formatTitle(connectionState: ConnectionState): String {
        return when (connectionState) {
            is ConnectionState.Connected -> connectionState.deviceName
            is ConnectionState.Connecting -> connectionState.deviceName
            is ConnectionState.Initializing -> connectionState.deviceName
            is ConnectionState.Reconnecting -> connectionState.deviceName
            ConnectionState.Disconnected,
            ConnectionState.Scanning,
            is ConnectionState.Error -> context.getString(R.string.notification_title_default)
        }
    }

    private fun formatStatusLabel(state: RideSessionState): String {
        return when (val connection = state.connectionState) {
            is ConnectionState.Connected -> when (state.timerStatus) {
                TimerStatus.RUNNING -> context.getString(R.string.notification_status_riding)
                TimerStatus.AUTO_PAUSED -> context.getString(R.string.notification_status_auto_paused)
                TimerStatus.MANUAL_PAUSED -> context.getString(R.string.notification_status_paused)
                TimerStatus.IDLE -> context.getString(R.string.notification_status_idle)
            }

            is ConnectionState.Connecting -> {
                if (connection.attempt > 1) {
                    context.getString(
                        R.string.status_connecting_attempt,
                        connection.attempt,
                        connection.maxAttempts
                    )
                } else {
                    context.getString(R.string.notification_status_connecting)
                }
            }

            is ConnectionState.Initializing ->
                context.getString(R.string.notification_status_initializing)

            is ConnectionState.Reconnecting ->
                context.getString(
                    R.string.status_reconnecting_attempt,
                    connection.attempt,
                    connection.maxAttempts
                )

            ConnectionState.Scanning ->
                context.getString(R.string.scanning_bikes)

            is ConnectionState.Error ->
                connection.message.ifBlank { context.getString(R.string.error_connection_title) }

            ConnectionState.Disconnected ->
                context.getString(R.string.notification_status_idle)
        }
    }

    private fun formatPrimaryStat(
        state: RideSessionState,
        prefs: UserPreferences
    ): String {
        val telemetry = state.telemetry
        return when (prefs.primaryStat) {
            PrimaryStat.CADENCE ->
                "${telemetry.cadenceRpm} ${context.getString(R.string.unit_rpm)}"

            PrimaryStat.SPEED -> {
                val unitRes = if (prefs.unitSystem == UnitSystem.IMPERIAL) {
                    R.string.unit_mph
                } else {
                    R.string.unit_kmh
                }
                "${UnitFormatter.formatSpeed(telemetry.speedKmh, prefs.unitSystem)} ${context.getString(unitRes)}"
            }

            PrimaryStat.DISTANCE -> {
                val unitRes = if (prefs.unitSystem == UnitSystem.IMPERIAL) {
                    R.string.unit_mi
                } else {
                    R.string.unit_km
                }
                "${UnitFormatter.formatDistance(state.sessionDistanceKm, prefs.unitSystem)} ${context.getString(unitRes)}"
            }

            PrimaryStat.CALORIES ->
                "${state.sessionCalories} ${context.getString(R.string.unit_kcal)}"

            PrimaryStat.HEART_RATE ->
                "${UnitFormatter.formatHeartRate(telemetry.heartRateBpm)} ${context.getString(R.string.unit_bpm)}"

            PrimaryStat.POWER ->
                "${telemetry.estimatedWatts} ${context.getString(R.string.unit_watts)}"
        }
    }

    private fun formatWorkoutSummary(activeWorkout: ActiveWorkoutState): String {
        val segment = activeWorkout.currentSegment
        val phaseName = context.getString(phaseStringRes(segment.phase))
        val phaseLabel = if (segment.intervalIndex != null && segment.intervalCount != null) {
            context.getString(
                R.string.workout_phase_interval,
                phaseName,
                segment.intervalIndex,
                segment.intervalCount
            )
        } else {
            phaseName
        }
        val remainingText = UnitFormatter.formatElapsed(activeWorkout.workoutRemainingSeconds)
        return context.getString(R.string.workout_notification_summary, phaseLabel, remainingText)
    }

    private fun phaseStringRes(phase: WorkoutPhase): Int {
        return when (phase) {
            WorkoutPhase.WARMUP -> R.string.workout_phase_warmup
            WorkoutPhase.STEADY -> R.string.workout_phase_steady
            WorkoutPhase.TEMPO -> R.string.workout_phase_tempo
            WorkoutPhase.CLIMB -> R.string.workout_phase_climb
            WorkoutPhase.HARD -> R.string.workout_phase_hard
            WorkoutPhase.RECOVERY -> R.string.workout_phase_recovery
            WorkoutPhase.COOLDOWN -> R.string.workout_phase_cooldown
        }
    }

    companion object {
        const val CHANNEL_ID = "domex_ride_session"
        private const val REQUEST_CODE_OPEN_APP = 1001
        private const val REQUEST_CODE_DISCONNECT = 1002
    }
}
