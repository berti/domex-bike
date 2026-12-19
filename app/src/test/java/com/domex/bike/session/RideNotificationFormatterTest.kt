package com.domex.bike.session

import com.domex.bike.ble.ConnectionState
import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.UnitSystem
import com.domex.bike.prefs.UserPreferences
import com.domex.bike.protocol.DomyosTelemetry
import org.junit.Assert.assertEquals
import org.junit.Test

class RideNotificationFormatterTest {
    @Test
    fun formatContentText_includesTimePrimaryStatAndResistance() {
        val state = RideSessionState(
            connectionState = ConnectionState.Connected("Domyos-Bike-3775", "AA:BB"),
            telemetry = DomyosTelemetry(cadenceRpm = 78, resistance = 8),
            targetResistance = 8,
            elapsedSeconds = 1122,
            timerStatus = TimerStatus.RUNNING
        )
        val text = RideNotificationFormatter.formatContentText(
            state = state,
            prefs = UserPreferences(primaryStat = PrimaryStat.CADENCE, unitSystem = UnitSystem.METRIC),
            statusLabel = "Riding",
            primaryStatText = "78 RPM",
            resistanceLabel = "Lvl 8/15"
        )
        assertEquals("Riding · 18:42 · 78 RPM · Lvl 8/15", text)
    }

    @Test
    fun formatContentText_showsConnectingStatusWithoutZeroStats() {
        val state = RideSessionState(
            connectionState = ConnectionState.Connecting("Domyos-Bike-3775", attempt = 2, maxAttempts = 3)
        )
        val text = RideNotificationFormatter.formatContentText(
            state = state,
            prefs = UserPreferences(),
            statusLabel = "Connecting (2/3)…",
            primaryStatText = "0 RPM",
            resistanceLabel = "Lvl 1/15"
        )
        assertEquals("Connecting (2/3)…", text)
    }

    @Test
    fun formatContentText_formatsElapsedHoursWhenConnectedOverOneHour() {
        val state = RideSessionState(
            connectionState = ConnectionState.Connected("Domyos-Bike-3775", "AA:BB"),
            telemetry = DomyosTelemetry(speedKmh = 28.4, resistance = 10),
            targetResistance = 10,
            elapsedSeconds = 3723,
            timerStatus = TimerStatus.AUTO_PAUSED
        )
        val text = RideNotificationFormatter.formatContentText(
            state = state,
            prefs = UserPreferences(primaryStat = PrimaryStat.SPEED, unitSystem = UnitSystem.METRIC),
            statusLabel = "Auto-paused",
            primaryStatText = "28.4 km/h",
            resistanceLabel = "Lvl 10/15"
        )
        assertEquals("Auto-paused · 1:02:03 · 28.4 km/h · Lvl 10/15", text)
    }

    @Test
    fun formatContentText_showsReconnectingStatusWithoutStats() {
        val state = RideSessionState(
            connectionState = ConnectionState.Reconnecting("Domyos-Bike-3775", attempt = 1, maxAttempts = 3),
            elapsedSeconds = 600,
            timerStatus = TimerStatus.AUTO_PAUSED
        )
        val text = RideNotificationFormatter.formatContentText(
            state = state,
            prefs = UserPreferences(),
            statusLabel = "Reconnecting (1/3)…",
            primaryStatText = "0 RPM",
            resistanceLabel = "Lvl 8/15"
        )
        assertEquals("Reconnecting (1/3)…", text)
    }
}
