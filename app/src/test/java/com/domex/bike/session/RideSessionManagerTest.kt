package com.domex.bike.session

import com.domex.bike.ble.BikeClient
import com.domex.bike.ble.BikeTransportType
import com.domex.bike.ble.ConnectionState
import com.domex.bike.ble.DisplayMetrics
import com.domex.bike.ble.ScannedBike
import com.domex.bike.ble.SimulatedBikeClient
import com.domex.bike.prefs.AutoDisconnectTimeout
import com.domex.bike.protocol.ConsoleButton
import com.domex.bike.protocol.DomyosProtocol
import com.domex.bike.protocol.DomyosTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RideSessionManagerTest {

    private val testBike = ScannedBike(
        name = "Domyos-Bike-Test",
        address = "AA:BB:CC:DD:EE:FF",
        rssi = -52
    )

    @Test
    fun autoStart_andFiveSecondAutoPause_andAutoResumeOnPedaling() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, speedKmh = 24.0, heartRateBpm = 128))
        runCurrent()
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(3, manager.state.value.elapsedSeconds)
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        val metrics = fakeClient.readDisplayMetrics()
        assertEquals(3, metrics?.elapsedSeconds)
        assertEquals(24.0, metrics?.speedKmh ?: -1.0, 0.01)
        assertEquals(128, metrics?.heartRateBpm)
        assertEquals(70, metrics?.cadenceRpm)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 0))
        runCurrent()
        advanceTimeBy(4_000L)
        runCurrent()
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(TimerStatus.AUTO_PAUSED, manager.state.value.timerStatus)
        val elapsedAtPause = manager.state.value.elapsedSeconds

        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(TimerStatus.AUTO_PAUSED, manager.state.value.timerStatus)
        assertEquals(elapsedAtPause, manager.state.value.elapsedSeconds)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 65))
        runCurrent()
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)
    }

    @Test
    fun manualPause_staysPausedWhenPedalingUntilResumedOrConsoleStart() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70))
        runCurrent()
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(2, manager.state.value.elapsedSeconds)
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        manager.togglePause()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 75))
        runCurrent()
        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)
        assertEquals(2, manager.state.value.elapsedSeconds)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 75, consoleButton = ConsoleButton.START))
        runCurrent()
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(3, manager.state.value.elapsedSeconds)
    }

    @Test
    fun consoleButton_heldAcrossFrames_triggersOnlyOnPressEdge() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 72))
        runCurrent()
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        repeat(3) {
            fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 72, consoleButton = ConsoleButton.STOP))
            runCurrent()
            assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)
        }

        // Resuming manually while STOP is still held must not immediately re-pause on repeated STOP.
        manager.togglePause()
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 72, consoleButton = ConsoleButton.STOP))
        runCurrent()
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        // Release STOP, then press STOP again to pause.
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 72, consoleButton = null))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 72, consoleButton = ConsoleButton.STOP))
        runCurrent()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)

        // Release STOP, then hold START across two consecutive packets.
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 72, consoleButton = null))
        runCurrent()
        repeat(2) {
            fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 72, consoleButton = ConsoleButton.START))
            runCurrent()
            assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)
        }
    }

    @Test
    fun reconnectAndConsoleReset_preservesAccumulatedTotalsWithoutNegatives() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 5.0, calories = 100))
        runCurrent()
        assertEquals(0.0, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(0, manager.state.value.sessionCalories)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 6.5, calories = 140))
        runCurrent()
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(1.5, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(40, manager.state.value.sessionCalories)
        assertEquals(10, manager.state.value.elapsedSeconds)

        fakeClient.emitConnection(ConnectionState.Reconnecting(testBike.name, attempt = 1, maxAttempts = 3))
        runCurrent()
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1.5, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(40, manager.state.value.sessionCalories)
        assertEquals(10, manager.state.value.elapsedSeconds)

        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 0, distanceKm = 0.0, calories = 0))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 0, distanceKm = 0.8, calories = 20))
        runCurrent()
        assertEquals(2.3, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(60, manager.state.value.sessionCalories)
        assertEquals(10, manager.state.value.elapsedSeconds)

        // Mid-ride console rollover below baseline while connected never produces negatives.
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 0, distanceKm = 0.2, calories = 5))
        runCurrent()
        assertEquals(2.5, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(65, manager.state.value.sessionCalories)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 0, distanceKm = 0.0, calories = 0))
        runCurrent()
        assertEquals(2.5, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(65, manager.state.value.sessionCalories)
    }

    @Test
    fun resetAndManualDisconnect_zeroSessionTotals() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 1.0, calories = 20))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 2.2, calories = 55))
        runCurrent()
        advanceTimeBy(4_000L)
        runCurrent()
        assertEquals(4, manager.state.value.elapsedSeconds)
        assertEquals(1.2, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(35, manager.state.value.sessionCalories)

        manager.resetSession()
        assertEquals(0, manager.state.value.elapsedSeconds)
        assertEquals(0.0, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(0, manager.state.value.sessionCalories)
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 2.2, calories = 55))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 2.9, calories = 75))
        runCurrent()
        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(3, manager.state.value.elapsedSeconds)
        assertEquals(0.7, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(20, manager.state.value.sessionCalories)

        manager.disconnect()
        runCurrent()
        assertEquals(0, manager.state.value.elapsedSeconds)
        assertEquals(0.0, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(0, manager.state.value.sessionCalories)
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertNull(manager.activeSimulatedClient)

        // Unrecoverable error also clears session totals and returns timer to IDLE.
        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 0.5, calories = 10))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 1.0, calories = 25))
        runCurrent()
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(2, manager.state.value.elapsedSeconds)

        fakeClient.emitConnection(ConnectionState.Error("GATT disconnected"))
        runCurrent()
        assertEquals(0, manager.state.value.elapsedSeconds)
        assertEquals(0.0, manager.state.value.sessionDistanceKm, 0.01)
        assertEquals(0, manager.state.value.sessionCalories)
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)
    }

    @Test
    fun rapidResistanceChanges_holdTargetDuringOptimisticWindowAndClamp() = runTest {
        var nowMillis = 1_000L
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { nowMillis }
        )

        assertEquals(ResistanceSource.Manual, manager.source.value)

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        manager.stepResistance(+1)
        manager.stepResistance(+1)
        manager.stepResistance(+1)
        assertEquals(4, manager.state.value.targetResistance)
        assertEquals(listOf(2, 3, 4), fakeClient.requestedResistances)

        nowMillis += 500L
        fakeClient.emitTelemetry(DomyosTelemetry(resistance = 1))
        runCurrent()
        assertEquals(4, manager.state.value.targetResistance)

        nowMillis += 1_500L // +2000ms after last manual change
        fakeClient.emitTelemetry(DomyosTelemetry(resistance = 3))
        runCurrent()
        assertEquals(3, manager.state.value.targetResistance)

        manager.setResistance(0)
        assertEquals(DomyosProtocol.MIN_RESISTANCE, manager.state.value.targetResistance)
        assertEquals(DomyosProtocol.MIN_RESISTANCE, fakeClient.requestedResistances.last())

        manager.setResistance(99)
        assertEquals(DomyosProtocol.MAX_RESISTANCE, manager.state.value.targetResistance)
        assertEquals(DomyosProtocol.MAX_RESISTANCE, fakeClient.requestedResistances.last())
    }

    @Test
    fun manualPause_preservedAcrossReconnect() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70))
        runCurrent()
        advanceTimeBy(2_000L)
        runCurrent()
        manager.togglePause()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)

        fakeClient.emitConnection(ConnectionState.Reconnecting(testBike.name, attempt = 1, maxAttempts = 3))
        runCurrent()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)

        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 75))
        runCurrent()
        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)
        assertEquals(2, manager.state.value.elapsedSeconds)
    }

    @Test
    fun disconnectAndStepResistance_updateStateAtomicallyBeforeClientCalls() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )

        var disconnectObservedState: RideSessionState? = null
        var resistanceObservedInCallback: Pair<Int, Int>? = null
        fakeClient.onDisconnect = { disconnectObservedState = manager.state.value }

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        fakeClient.onRequestResistance = { level ->
            resistanceObservedInCallback = level to manager.state.value.targetResistance
        }
        manager.setResistance(4)
        assertEquals(4 to 4, resistanceObservedInCallback)
        fakeClient.onRequestResistance = null

        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 1.0, calories = 10))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70, distanceKm = 1.5, calories = 25))
        runCurrent()
        advanceTimeBy(2_000L)
        runCurrent()

        withContext(Dispatchers.Default) {
            coroutineScope {
                repeat(10) {
                    launch { manager.stepResistance(+1) }
                }
            }
        }
        assertEquals(14, manager.state.value.targetResistance)

        manager.disconnect()
        assertEquals(ConnectionState.Disconnected, disconnectObservedState?.connectionState)
        assertEquals(TimerStatus.IDLE, disconnectObservedState?.timerStatus)
        assertEquals(0, disconnectObservedState?.elapsedSeconds)
        assertEquals(0.0, disconnectObservedState?.sessionDistanceKm ?: -1.0, 0.01)
        assertEquals(0, disconnectObservedState?.sessionCalories)
    }

    @Test
    fun inactivityTimeout_disconnectsFromIdleAutoPausedAndManualPaused() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)
        )

        // 1. IDLE
        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)

        advanceTimeBy(299_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertNull(manager.state.value.disconnectNotice)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)
        assertEquals(0, manager.state.value.elapsedSeconds)

        // 2. AUTO_PAUSED
        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70))
        runCurrent()
        advanceTimeBy(3_000L)
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 0))
        runCurrent()
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(TimerStatus.AUTO_PAUSED, manager.state.value.timerStatus)

        advanceTimeBy(299_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertNull(manager.state.value.disconnectNotice)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)

        // 3. MANUAL_PAUSED
        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70))
        runCurrent()
        manager.togglePause()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)

        advanceTimeBy(300_000L)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)
    }

    @Test
    fun inactivityTimeout_doesNotFireWhileRunningOrWhenOff() = runTest {
        val fakeClient = FakeBikeClient()
        val timeoutFlow = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = timeoutFlow
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70))
        runCurrent()

        advanceTimeBy(600_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)
        assertNull(manager.state.value.disconnectNotice)

        val offClient = FakeBikeClient()
        val offManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { offClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.OFF)
        )
        offManager.connectBle(testBike)
        offClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        advanceTimeBy(3_600_000L)
        runCurrent()
        assertTrue(offManager.state.value.connectionState is ConnectionState.Connected)
        assertEquals(TimerStatus.IDLE, offManager.state.value.timerStatus)
        assertNull(offManager.state.value.disconnectNotice)
    }

    @Test
    fun inactivityTimeout_worksInDemoModeWhenNotPedaling() = runTest {
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { FakeBikeClient() },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime }) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)
        )

        manager.connectDemo()
        advanceTimeBy(1_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)

        manager.activeSimulatedClient?.setPedaling(false)
        advanceTimeBy(5_500L)
        runCurrent()
        assertEquals(TimerStatus.AUTO_PAUSED, manager.state.value.timerStatus)

        advanceTimeBy(300_000L)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)
    }

    @Test
    fun inactivityNotice_preservedAcrossClientDisconnect_andClearedOnManualActionsAndError() = runTest {
        val fakeClient = FakeBikeClient()
        var disconnectCalls = 0
        fakeClient.onDisconnect = { disconnectCalls++ }

        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime }) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)
        )

        fun triggerAutoDisconnect() {
            manager.connectBle(testBike)
            fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
            runCurrent()
            advanceTimeBy(300_000L)
            runCurrent()
            assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
            assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)
        }

        triggerAutoDisconnect()
        assertEquals(1, disconnectCalls)
        assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)

        manager.dismissDisconnectNotice()
        assertNull(manager.state.value.disconnectNotice)

        triggerAutoDisconnect()
        manager.startScan()
        assertNull(manager.state.value.disconnectNotice)

        triggerAutoDisconnect()
        manager.connectBle(testBike)
        assertNull(manager.state.value.disconnectNotice)

        triggerAutoDisconnect()
        manager.connectDemo()
        assertNull(manager.state.value.disconnectNotice)

        triggerAutoDisconnect()
        manager.disconnect()
        assertNull(manager.state.value.disconnectNotice)

        triggerAutoDisconnect()
        fakeClient.emitConnection(ConnectionState.Error("BLE error"))
        runCurrent()
        assertNull(manager.state.value.disconnectNotice)
    }

    @Test
    fun inactivityCountdown_resetsOnInteractionsWithoutStaleTimeoutFiring() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        advanceTimeBy(240_000L)
        runCurrent()
        manager.stepResistance(+1)

        // Old 5-minute deadline must not fire
        advanceTimeBy(60_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertNull(manager.state.value.disconnectNotice)

        advanceTimeBy(180_000L)
        runCurrent()
        manager.setResistance(5)

        advanceTimeBy(60_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)

        advanceTimeBy(180_000L)
        runCurrent()
        manager.resetSession()

        advanceTimeBy(299_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertNull(manager.state.value.disconnectNotice)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)
    }

    @Test
    fun inactivityClockJump_resumesOnPedalingOrDisconnectsWhenStillInactive() = runTest {
        var nowMillis = 0L
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { nowMillis },
            autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        assertEquals(TimerStatus.IDLE, manager.state.value.timerStatus)

        // Jump wall clock past timeout without advancing scheduler, then pedal -> must resume, not disconnect
        nowMillis = 400_000L
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70))
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertEquals(TimerStatus.RUNNING, manager.state.value.timerStatus)
        assertNull(manager.state.value.disconnectNotice)

        // Manually pause, jump clock past timeout, emit telemetry (ignored while MANUAL_PAUSED) -> must disconnect
        manager.togglePause()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)
        nowMillis = 800_000L
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70))
        runCurrent()
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)
    }

    @Test
    fun inactivityTimer_pausesDuringReconnect_andRestartsFreshOnPausedRecovery() = runTest {
        val fakeClient = FakeBikeClient()
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        fakeClient.emitTelemetry(DomyosTelemetry(cadenceRpm = 70))
        runCurrent()
        manager.togglePause()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)

        advanceTimeBy(240_000L)
        runCurrent()

        fakeClient.emitConnection(ConnectionState.Reconnecting(testBike.name, attempt = 1, maxAttempts = 5))
        runCurrent()
        advanceTimeBy(120_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Reconnecting)
        assertNull(manager.state.value.disconnectNotice)

        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()
        assertEquals(TimerStatus.MANUAL_PAUSED, manager.state.value.timerStatus)

        advanceTimeBy(299_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertNull(manager.state.value.disconnectNotice)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)
    }

    @Test
    fun inactivityPreferenceChange_restartsCountdownOnShorten_andCancelsOnOff() = runTest {
        val fakeClient = FakeBikeClient()
        val timeoutFlow = MutableStateFlow(AutoDisconnectTimeout.THIRTY_MINUTES)
        val manager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = timeoutFlow
        )

        manager.connectBle(testBike)
        fakeClient.emitConnection(ConnectionState.Connected(testBike.name, testBike.address))
        runCurrent()

        advanceTimeBy(360_000L)
        runCurrent()
        timeoutFlow.value = AutoDisconnectTimeout.FIVE_MINUTES
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertNull(manager.state.value.disconnectNotice)

        advanceTimeBy(299_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)

        timeoutFlow.value = AutoDisconnectTimeout.OFF
        runCurrent()
        advanceTimeBy(600_000L)
        runCurrent()
        assertTrue(manager.state.value.connectionState is ConnectionState.Connected)
        assertNull(manager.state.value.disconnectNotice)

        timeoutFlow.value = AutoDisconnectTimeout.FIVE_MINUTES
        runCurrent()
        advanceTimeBy(300_000L)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, manager.state.value.connectionState)
        assertEquals(DisconnectNotice.InactivityTimeout(5), manager.state.value.disconnectNotice)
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
        var onDisconnect: (() -> Unit)? = null
        var onRequestResistance: ((Int) -> Unit)? = null
        private var displayMetricsProvider: (() -> DisplayMetrics)? = null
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

        fun readDisplayMetrics(): DisplayMetrics? = displayMetricsProvider?.invoke()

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
            onDisconnect?.invoke()
            _connectionState.value = ConnectionState.Disconnected
        }

        override fun requestResistance(level: Int) {
            synchronized(requestedResistances) {
                requestedResistances.add(level)
            }
            onRequestResistance?.invoke(level)
        }

        override fun setDisplayMetricsProvider(provider: () -> DisplayMetrics) {
            displayMetricsProvider = provider
        }

        override fun clearLogs() {
            _debugLogs.value = emptyList()
        }

        override fun close() = Unit
    }
}
