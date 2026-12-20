package com.domex.bike.ble

import com.domex.bike.protocol.ConsoleButton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SimulatedBikeClientTest {
    @Test
    fun connect_transitionsToConnectedAndStreamsTelemetry() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connect(SimulatedBikeClient.DEMO_BIKE)
        advanceTimeBy(1_000)
        assertTrue(client.connectionState.value is ConnectionState.Connected)
        assertTrue(client.telemetry.value.cadenceRpm > 0)
        assertTrue(client.telemetry.value.estimatedWatts > 0)
        assertTrue(client.telemetry.value.lastUpdatedMillis > 0L)
    }

    @Test
    fun requestResistance_clampsAndUpdatesReportedResistance() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connect(SimulatedBikeClient.DEMO_BIKE)
        advanceTimeBy(1_000)
        client.requestResistance(12)
        advanceTimeBy(700)
        assertEquals(12, client.telemetry.value.resistance)
        client.requestResistance(99)
        advanceTimeBy(700)
        assertEquals(15, client.telemetry.value.resistance)
        client.requestResistance(0)
        advanceTimeBy(700)
        assertEquals(1, client.telemetry.value.resistance)
    }

    @Test
    fun setPedalingFalse_dropsCadenceToZeroAndConsoleButtonEmitsOnce() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connect(SimulatedBikeClient.DEMO_BIKE)
        advanceTimeBy(1_000)
        client.setPedaling(false)
        advanceTimeBy(600)
        assertEquals(0, client.telemetry.value.cadenceRpm)
        assertEquals(0.0, client.telemetry.value.speedKmh, 0.01)
        assertEquals(0, client.telemetry.value.estimatedWatts)
        assertFalse(client.isPedaling.value)
        client.emitConsoleButton(ConsoleButton.STOP)
        advanceTimeBy(350)
        assertEquals(ConsoleButton.STOP, client.telemetry.value.consoleButton)
        advanceTimeBy(350)
        assertNull(client.telemetry.value.consoleButton)
    }

    @Test
    fun simulateTemporaryDrop_entersReconnectingThenRecovers() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connect(SimulatedBikeClient.DEMO_BIKE)
        advanceTimeBy(1_000)
        client.simulateTemporaryDrop(recoverAfterMillis = 1_500L)
        advanceTimeBy(100)
        assertTrue(client.connectionState.value is ConnectionState.Reconnecting)
        advanceTimeBy(2_000)
        assertTrue(client.connectionState.value is ConnectionState.Connected)
    }

    @Test
    fun startScan_populatesDemoBikeAndStopScanReturnsToDisconnected() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.startScan(durationMillis = 5_000L)
        runCurrent()
        assertEquals(ConnectionState.Scanning, client.connectionState.value)
        advanceTimeBy(500)
        assertEquals(listOf(SimulatedBikeClient.DEMO_BIKE), client.scannedDevices.value)
        client.stopScan()
        assertEquals(ConnectionState.Disconnected, client.connectionState.value)
    }

    @Test
    fun disconnect_stopsStreamingAndResetsStateToDisconnected() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connectByAddress("Domyos-Bike-Demo", SimulatedBikeClient.DEMO_BIKE.address)
        advanceTimeBy(1_000)
        assertTrue(client.connectionState.value is ConnectionState.Connected)
        client.disconnect()
        assertEquals(ConnectionState.Disconnected, client.connectionState.value)
        assertTrue(client.debugLogs.value.isNotEmpty())
        client.clearLogs()
        assertTrue(client.debugLogs.value.isEmpty())
    }

    @Test
    fun connect_resetsStaleTelemetryImmediately() = runTest {
        val client = SimulatedBikeClient(backgroundScope, clockMillis = { testScheduler.currentTime })
        client.connect(SimulatedBikeClient.DEMO_BIKE)
        advanceTimeBy(1_000)
        assertTrue(client.telemetry.value.cadenceRpm > 0)

        client.connect(SimulatedBikeClient.DEMO_BIKE)
        assertEquals(0, client.telemetry.value.cadenceRpm)
        assertEquals(0.0, client.telemetry.value.speedKmh, 0.0)
        assertEquals(0, client.telemetry.value.calories)
        assertEquals(0L, client.telemetry.value.lastUpdatedMillis)
    }
}
