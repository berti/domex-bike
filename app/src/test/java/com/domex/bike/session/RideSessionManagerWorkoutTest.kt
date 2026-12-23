package com.domex.bike.session

import com.domex.bike.ble.BikeClient
import com.domex.bike.ble.BikeTransportType
import com.domex.bike.ble.ConnectionState
import com.domex.bike.ble.DisplayMetrics
import com.domex.bike.ble.ScannedBike
import com.domex.bike.ble.SimulatedBikeClient
import com.domex.bike.prefs.AutoDisconnectTimeout
import com.domex.bike.protocol.DomyosProtocol
import com.domex.bike.protocol.DomyosTelemetry
import com.domex.bike.workout.WorkoutCueEvent
import com.domex.bike.workout.WorkoutDifficulty
import com.domex.bike.workout.WorkoutDurationOption
import com.domex.bike.workout.WorkoutPhase
import com.domex.bike.workout.WorkoutPlan
import com.domex.bike.workout.WorkoutPresetId
import com.domex.bike.workout.WorkoutSegment
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RideSessionManagerWorkoutTest {

    private val testBike = ScannedBike(
        name = "Domyos-Bike-Test",
        address = "AA:BB:CC:DD:EE:FF",
        rssi = -52
    )

    private fun testPlan(
        presetId: WorkoutPresetId = WorkoutPresetId.CARDIO_4X4,
        difficulty: WorkoutDifficulty = WorkoutDifficulty.STANDARD,
        segments: List<WorkoutSegment>
    ): WorkoutPlan = WorkoutPlan(
        presetId = presetId,
        difficulty = difficulty,
        durationOption = WorkoutDurationOption(id = "test", totalMinutes = 1),
        segments = segments
    )

    @Test
    fun startWorkout_whileIdle_setsSegment0Resistance_andWaitsForPedaling() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )
        val plan = testPlan(
            segments = listOf(
                WorkoutSegment(WorkoutPhase.WARMUP, durationSeconds = 5, plannedResistance = 4, cadenceRange = 75..85),
                WorkoutSegment(WorkoutPhase.COOLDOWN, durationSeconds = 5, plannedResistance = 2, cadenceRange = 70..80)
            )
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)

        manager.startWorkout(plan)
        assertEquals(ResistanceSource.Workout(WorkoutPresetId.CARDIO_4X4), manager.source.value)
        assertEquals(4, manager.state.value.targetResistance)
        assertEquals(listOf(4), fakeClient.requestedResistances)
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)
        assertEquals(0, manager.state.value.elapsedSeconds)
        assertEquals(0, manager.state.value.activeWorkout?.workoutElapsedSeconds)

        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)
        assertEquals(0, manager.state.value.elapsedSeconds)
        assertEquals(0, manager.state.value.activeWorkout?.workoutElapsedSeconds)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 80, resistance = 4))
        runCurrent()
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(1, manager.state.value.elapsedSeconds)
        assertEquals(1, manager.state.value.activeWorkout?.workoutElapsedSeconds)
    }

    @Test
    fun startWorkout_whileAlreadyRunning_preservesRideElapsed_andTracksWorkoutFromZero() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )
        val plan = testPlan(
            presetId = WorkoutPresetId.ENDURANCE,
            segments = listOf(
                WorkoutSegment(WorkoutPhase.STEADY, durationSeconds = 10, plannedResistance = 6, cadenceRange = 80..90)
            )
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 82, distanceKm = 1.0, calories = 10))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 82, distanceKm = 2.5, calories = 50))
        runCurrent()
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(10, manager.state.value.elapsedSeconds)
        assertEquals(1.5, manager.state.value.sessionDistanceKm, 0.001)
        assertEquals(40, manager.state.value.sessionCalories)

        manager.startWorkout(plan)
        assertEquals(10, manager.state.value.elapsedSeconds)
        assertEquals(0, manager.state.value.activeWorkout?.workoutElapsedSeconds)
        assertEquals(6, manager.state.value.targetResistance)
        assertEquals(6, fakeClient.requestedResistances.last())

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 84, resistance = 6, distanceKm = 2.8, calories = 62))
        runCurrent()
        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(13, manager.state.value.elapsedSeconds)
        assertEquals(3, manager.state.value.activeWorkout?.workoutElapsedSeconds)

        // End early and verify workout summary only counts post-start deltas (0.3 km, 12 cal).
        manager.endWorkout()
        val summary = manager.state.value.completedWorkoutSummary
        assertNotNull(summary)
        assertEquals(0.3, summary!!.distanceKm, 0.001)
        assertEquals(12, summary.calories)
        assertEquals(13, manager.state.value.elapsedSeconds)
        assertEquals(1.8, manager.state.value.sessionDistanceKm, 0.001)
        assertEquals(52, manager.state.value.sessionCalories)
    }

    @Test
    fun delayedBleResistanceAtTransition_retriesWithoutCorruptingOffset_whilePostConvergenceConsoleChangeAppliesOffset() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )
        val plan = testPlan(
            segments = listOf(
                WorkoutSegment(WorkoutPhase.HARD, durationSeconds = 2, plannedResistance = 11, cadenceRange = 85..95),
                WorkoutSegment(WorkoutPhase.RECOVERY, durationSeconds = 10, plannedResistance = 3, cadenceRange = 70..80)
            )
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        manager.startWorkout(plan)
        assertEquals(listOf(11), fakeClient.requestedResistances)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 88, resistance = 11))
        runCurrent()

        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(1, manager.state.value.activeWorkout?.currentSegmentIndex)
        assertEquals(3, manager.state.value.targetResistance)
        assertEquals(listOf(11, 3), fakeClient.requestedResistances)

        // Advance past 1.5s optimistic window while bike STILL reports 11 (retry #1).
        advanceTimeBy(1_600L)
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 78, resistance = 11))
        runCurrent()
        assertEquals(0, manager.state.value.activeWorkout?.liveResistanceOffset)
        assertEquals(3, manager.state.value.targetResistance)
        assertEquals(listOf(11, 3, 3), fakeClient.requestedResistances)

        // Still reporting 11 after another 1.6s -> retry #2 (last retry).
        advanceTimeBy(1_600L)
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 78, resistance = 11))
        runCurrent()
        assertEquals(0, manager.state.value.activeWorkout?.liveResistanceOffset)
        assertEquals(3, manager.state.value.targetResistance)
        assertEquals(listOf(11, 3, 3, 3), fakeClient.requestedResistances)

        // Still reporting 11 after another 1.6s -> no 3rd retry, offset stays 0.
        advanceTimeBy(1_600L)
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 78, resistance = 11))
        runCurrent()
        assertEquals(0, manager.state.value.activeWorkout?.liveResistanceOffset)
        assertEquals(3, manager.state.value.targetResistance)
        assertEquals(listOf(11, 3, 3, 3), fakeClient.requestedResistances)

        // Bike converges to 3 -> settled = true.
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 78, resistance = 3))
        runCurrent()
        assertEquals(0, manager.state.value.activeWorkout?.liveResistanceOffset)
        assertEquals(3, manager.state.value.targetResistance)

        // Past optimistic window, physical console button presses '-' -> 2.
        advanceTimeBy(1_600L)
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 78, resistance = 2))
        runCurrent()
        assertEquals(-1, manager.state.value.activeWorkout?.liveResistanceOffset)
        assertEquals(2, manager.state.value.targetResistance)
        assertEquals(2, manager.state.value.activeWorkout?.currentEffectiveResistance)
        assertEquals(listOf(11, 3, 3, 3), fakeClient.requestedResistances)
    }

    @Test
    fun reconnectMidWorkout_freezesWorkoutClock_andReappliesEffectiveResistanceOnReconnect() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )
        val plan = testPlan(
            presetId = WorkoutPresetId.ROLLING_HILLS,
            segments = listOf(
                WorkoutSegment(WorkoutPhase.TEMPO, durationSeconds = 20, plannedResistance = 7, cadenceRange = 80..90)
            )
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        manager.startWorkout(plan)
        manager.stepResistance(+1)
        assertEquals(8, manager.state.value.activeWorkout?.currentEffectiveResistance)
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 84, resistance = 8))
        runCurrent()

        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(5, manager.state.value.activeWorkout?.workoutElapsedSeconds)

        val commandsBeforeDrop = fakeClient.requestedResistances.size
        fakeClient.emitConnection(ConnectionState.Reconnecting(testBike.name, attempt = 1, maxAttempts = 3))
        runCurrent()

        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(5, manager.state.value.activeWorkout?.workoutElapsedSeconds)

        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        assertEquals(commandsBeforeDrop + 1, fakeClient.requestedResistances.size)
        assertEquals(8, fakeClient.requestedResistances.last())
        assertEquals(8, manager.state.value.targetResistance)

        // Bike reports reset resistance 1 before applying re-sent 8 -> must not corrupt offset.
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 84, resistance = 1))
        runCurrent()
        assertEquals(1, manager.state.value.activeWorkout?.liveResistanceOffset)
        assertEquals(8, manager.state.value.targetResistance)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(6, manager.state.value.activeWorkout?.workoutElapsedSeconds)
    }

    @Test
    fun resetSession_duringActiveWorkout_restartsWorkoutFromZeroAndCommandsSegment0Resistance() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )
        val plan = testPlan(
            presetId = WorkoutPresetId.HILL_PYRAMID,
            segments = listOf(
                WorkoutSegment(WorkoutPhase.WARMUP, durationSeconds = 5, plannedResistance = 3, cadenceRange = 75..85),
                WorkoutSegment(WorkoutPhase.CLIMB, durationSeconds = 10, plannedResistance = 9, cadenceRange = 70..80)
            )
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        manager.startWorkout(plan)
        manager.stepResistance(+2)
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 80, resistance = 5, distanceKm = 1.0, calories = 10))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 80, resistance = 5, distanceKm = 2.0, calories = 35))
        runCurrent()
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(1, manager.state.value.activeWorkout?.currentSegmentIndex)
        assertEquals(10, manager.state.value.elapsedSeconds)

        val requestsBeforeReset = fakeClient.requestedResistances.size
        manager.resetSession()

        assertEquals(0, manager.state.value.elapsedSeconds)
        assertEquals(0.0, manager.state.value.sessionDistanceKm, 0.001)
        assertEquals(0, manager.state.value.sessionCalories)
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)
        assertNotNull(manager.state.value.activeWorkout)
        assertEquals(0, manager.state.value.activeWorkout?.currentSegmentIndex)
        assertEquals(0, manager.state.value.activeWorkout?.workoutElapsedSeconds)
        assertEquals(0, manager.state.value.activeWorkout?.liveResistanceOffset)
        assertEquals(3, manager.state.value.targetResistance)
        assertEquals(requestsBeforeReset + 1, fakeClient.requestedResistances.size)
        assertEquals(3, fakeClient.requestedResistances.last())
        assertEquals(ResistanceSource.Workout(WorkoutPresetId.HILL_PYRAMID), manager.source.value)

        // Ending after restarting and pedaling 2s verifies workout distance/calories restarted cleanly too.
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 80, resistance = 3, distanceKm = 2.2, calories = 41))
        runCurrent()
        advanceTimeBy(2_000L)
        runCurrent()
        manager.endWorkout()
        val summary = manager.state.value.completedWorkoutSummary
        assertNotNull(summary)
        assertEquals(0.2, summary!!.distanceKm, 0.001)
        assertEquals(6, summary.calories)
    }

    @Test
    fun endWorkout_returnsResistanceTo1_keepsRideStats_andShowsSummaryOnlyWhenElapsedPositive() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )
        val plan = testPlan(
            presetId = WorkoutPresetId.QUICK_HIIT,
            segments = listOf(
                WorkoutSegment(WorkoutPhase.HARD, durationSeconds = 20, plannedResistance = 11, cadenceRange = 90..105)
            )
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        // End immediately at 0s -> no summary, resistance returns to 1, source returns to Manual.
        manager.startWorkout(plan)
        assertEquals(11, fakeClient.requestedResistances.last())
        manager.endWorkout()
        assertEquals(DomyosProtocol.MIN_RESISTANCE, fakeClient.requestedResistances.last())
        assertEquals(DomyosProtocol.MIN_RESISTANCE, manager.state.value.targetResistance)
        assertNull(manager.state.value.activeWorkout)
        assertNull(manager.state.value.completedWorkoutSummary)
        assertEquals(ResistanceSource.Manual, manager.source.value)

        // Start again, pedal 5s, end early -> summary with completed = false, ride elapsed preserved.
        manager.startWorkout(plan)
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 95, resistance = 11, distanceKm = 1.0, calories = 20))
        runCurrent()
        advanceTimeBy(5_000L)
        runCurrent()

        manager.endWorkout()
        assertEquals(DomyosProtocol.MIN_RESISTANCE, fakeClient.requestedResistances.last())
        assertEquals(DomyosProtocol.MIN_RESISTANCE, manager.state.value.targetResistance)
        assertEquals(5, manager.state.value.elapsedSeconds)
        assertNull(manager.state.value.activeWorkout)
        assertEquals(ResistanceSource.Manual, manager.source.value)

        val summary = manager.state.value.completedWorkoutSummary
        assertNotNull(summary)
        assertFalse(summary!!.completed)
        assertEquals(5, summary.elapsedSeconds)
        assertEquals(WorkoutPresetId.QUICK_HIIT, summary.presetId)

        // Optimistic window holds targetResistance at 1 briefly after ending.
        advanceTimeBy(500L)
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 90, resistance = 11))
        runCurrent()
        assertEquals(DomyosProtocol.MIN_RESISTANCE, manager.state.value.targetResistance)

        manager.dismissWorkoutSummary()
        assertNull(manager.state.value.completedWorkoutSummary)
    }

    @Test
    fun naturalCompletion_returnsResistanceTo1_emitsCompletedCue_andShowsSummary() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )
        val cues = mutableListOf<WorkoutCueEvent>()
        val cueJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.workoutCueEvents.collect { cues.add(it) }
        }
        val plan = testPlan(
            presetId = WorkoutPresetId.ENDURANCE,
            segments = listOf(
                WorkoutSegment(WorkoutPhase.STEADY, durationSeconds = 1, plannedResistance = 6, cadenceRange = 80..90),
                WorkoutSegment(WorkoutPhase.COOLDOWN, durationSeconds = 1, plannedResistance = 2, cadenceRange = 70..80)
            )
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        manager.startWorkout(plan)
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 85, resistance = 6))
        runCurrent()

        advanceTimeBy(2_000L)
        runCurrent()

        assertEquals(DomyosProtocol.MIN_RESISTANCE, fakeClient.requestedResistances.last())
        assertEquals(DomyosProtocol.MIN_RESISTANCE, manager.state.value.targetResistance)
        assertNull(manager.state.value.activeWorkout)
        assertEquals(ResistanceSource.Manual, manager.source.value)
        assertEquals(2, manager.state.value.elapsedSeconds)
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        val summary = manager.state.value.completedWorkoutSummary
        assertNotNull(summary)
        assertTrue(summary!!.completed)
        assertEquals(2, summary.elapsedSeconds)
        assertTrue(cues.any { it is WorkoutCueEvent.SegmentChanged && it.targetResistance == 2 && !it.isHarder })
        assertTrue(cues.contains(WorkoutCueEvent.WorkoutCompleted))

        cueJob.cancel()
    }

    @Test
    fun disconnectErrorAndInactivityAutoDisconnect_clearActiveWorkoutAndSummary() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)
        )
        val plan = testPlan(
            segments = listOf(
                WorkoutSegment(WorkoutPhase.STEADY, durationSeconds = 2, plannedResistance = 6, cadenceRange = 80..90)
            )
        )

        // 1. Manual disconnect clears both completedWorkoutSummary and activeWorkout
        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        manager.startWorkout(plan)
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 80, resistance = 6))
        runCurrent()
        advanceTimeBy(2_000L)
        runCurrent()
        assertNotNull(manager.state.value.completedWorkoutSummary)
        manager.disconnect()
        runCurrent()
        assertNull(manager.state.value.completedWorkoutSummary)
        assertEquals(ResistanceSource.Manual, manager.source.value)

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        manager.startWorkout(plan)
        assertNotNull(manager.state.value.activeWorkout)
        manager.disconnect()
        runCurrent()
        assertNull(manager.state.value.activeWorkout)
        assertNull(manager.state.value.completedWorkoutSummary)
        assertEquals(ResistanceSource.Manual, manager.source.value)

        // 2. Inactivity auto-disconnect clears activeWorkout
        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        manager.startWorkout(plan)
        assertNotNull(manager.state.value.activeWorkout)
        advanceTimeBy(300_000L)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertNull(manager.state.value.activeWorkout)
        assertNull(manager.state.value.completedWorkoutSummary)
        assertEquals(ResistanceSource.Manual, manager.source.value)

        // 3. Connection error clears activeWorkout and completedWorkoutSummary
        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        manager.startWorkout(plan)
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 80, resistance = 6))
        runCurrent()
        advanceTimeBy(2_000L)
        runCurrent()
        assertNotNull(manager.state.value.completedWorkoutSummary)
        fakeClient.emitConnection(ConnectionState.Error("GATT failure"))
        runCurrent()
        assertNull(manager.state.value.completedWorkoutSummary)
        assertEquals(ResistanceSource.Manual, manager.source.value)

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        manager.startWorkout(plan)
        assertNotNull(manager.state.value.activeWorkout)
        fakeClient.emitConnection(ConnectionState.Error("GATT failure"))
        runCurrent()
        assertNull(manager.state.value.activeWorkout)
        assertNull(manager.state.value.completedWorkoutSummary)
        assertEquals(ResistanceSource.Manual, manager.source.value)
    }

    @Test
    fun demoMode_supportsPresetWorkoutEndToEnd() = runTest {
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { FakeBikeClient() },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime }) },
            clockMillis = { testScheduler.currentTime }
        )
        val cues = mutableListOf<WorkoutCueEvent>()
        val cueJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.workoutCueEvents.collect { cues.add(it) }
        }
        val plan = testPlan(
            presetId = WorkoutPresetId.ROLLING_HILLS,
            segments = listOf(
                WorkoutSegment(WorkoutPhase.TEMPO, durationSeconds = 2, plannedResistance = 5, cadenceRange = 75..85),
                WorkoutSegment(WorkoutPhase.CLIMB, durationSeconds = 2, plannedResistance = 9, cadenceRange = 70..80)
            )
        )

        manager.connectDemo()
        advanceTimeBy(1_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)

        manager.startWorkout(plan)
        assertEquals(ResistanceSource.Workout(WorkoutPresetId.ROLLING_HILLS), manager.source.value)
        assertEquals(5, manager.state.value.targetResistance)

        advanceTimeBy(2_500L)
        runCurrent()
        assertEquals(1, manager.state.value.activeWorkout?.currentSegmentIndex)
        assertEquals(9, manager.state.value.targetResistance)

        advanceTimeBy(2_000L)
        runCurrent()
        assertNull(manager.state.value.activeWorkout)
        assertEquals(ResistanceSource.Manual, manager.source.value)
        assertEquals(DomyosProtocol.MIN_RESISTANCE, manager.state.value.targetResistance)
        assertTrue(manager.state.value.completedWorkoutSummary?.completed == true)
        assertTrue(cues.any { it is WorkoutCueEvent.SegmentChanged && it.targetResistance == 9 && it.isHarder })
        assertTrue(cues.contains(WorkoutCueEvent.WorkoutCompleted))

        cueJob.cancel()
    }

    @Test
    fun stepAndSetResistanceDuringWorkout_routeThroughEngineAndCommandOutsideLock() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )
        val plan = testPlan(
            segments = listOf(
                WorkoutSegment(WorkoutPhase.TEMPO, durationSeconds = 10, plannedResistance = 6, cadenceRange = 80..90)
            )
        )

        manager.startWorkout(plan)
        assertNull(manager.state.value.activeWorkout)
        assertEquals(ResistanceSource.Manual, manager.source.value)

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        manager.startWorkout(plan)

        var observedInCallback: Pair<Int, Int>? = null
        fakeClient.onRequestResistance = { requested ->
            observedInCallback = requested to manager.state.value.targetResistance
        }

        manager.stepResistance(+2)
        assertEquals(8 to 8, observedInCallback)
        assertEquals(2, manager.state.value.activeWorkout?.liveResistanceOffset)

        manager.setResistance(5)
        assertEquals(5 to 5, observedInCallback)
        assertEquals(-1, manager.state.value.activeWorkout?.liveResistanceOffset)
    }

    private class FakeBikeClient : BikeClient {
        override val transportType: BikeTransportType = BikeTransportType.BLE

        private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
        override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

        private val _scannedDevices = MutableStateFlow<List<ScannedBike>>(emptyList())
        override val scannedDevices: StateFlow<List<ScannedBike>> = _scannedDevices.asStateFlow()

        private val _telemetry = MutableStateFlow(DomyosTelemetry())
        override val telemetry: StateFlow<DomyosTelemetry> = _telemetry.asStateFlow()

        private val _debugLogs = MutableStateFlow<List<String>>(emptyList())
        override val debugLogs: StateFlow<List<String>> = _debugLogs.asStateFlow()

        val requestedResistances: MutableList<Int> = mutableListOf()
        var onRequestResistance: ((Int) -> Unit)? = null
        private var telemetrySequence: Long = 0L

        fun emitConnection(state: ConnectionState) {
            _connectionState.value = state
        }

        fun emitTelemetry(telemetry: DomyosTelemetry) {
            telemetrySequence += 1L
            _telemetry.value = if (telemetry.lastUpdatedMillis == 0L) {
                telemetry.copy(lastUpdatedMillis = telemetrySequence)
            } else {
                telemetry
            }
        }

        override fun startScan(durationMillis: Long) {
            _connectionState.value = ConnectionState.Scanning
        }

        override fun stopScan() {
            if (_connectionState.value is ConnectionState.Scanning) {
                _connectionState.value = ConnectionState.Disconnected
            }
        }

        override fun connect(bike: ScannedBike) = Unit

        override fun connectByAddress(name: String, address: String) = Unit

        override fun disconnect() {
            _connectionState.value = ConnectionState.Disconnected
        }

        override fun requestResistance(level: Int) {
            synchronized(requestedResistances) {
                requestedResistances.add(level)
            }
            onRequestResistance?.invoke(level)
        }

        override fun setDisplayMetricsProvider(provider: () -> DisplayMetrics) = Unit

        override fun clearLogs() {
            _debugLogs.value = emptyList()
        }

        override fun close() = Unit
    }
}
