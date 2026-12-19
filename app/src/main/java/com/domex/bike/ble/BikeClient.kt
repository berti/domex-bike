package com.domex.bike.ble

import com.domex.bike.protocol.DomyosTelemetry
import kotlinx.coroutines.flow.StateFlow

enum class BikeTransportType {
    BLE,
    SIMULATED
}

data class ScannedBike(
    val name: String,
    val address: String,
    val rssi: Int
)

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Scanning : ConnectionState
    data class Connecting(
        val deviceName: String,
        val attempt: Int = 1,
        val maxAttempts: Int = 3
    ) : ConnectionState

    data class Initializing(val deviceName: String) : ConnectionState
    data class Connected(val deviceName: String, val address: String) : ConnectionState
    data class Reconnecting(
        val deviceName: String,
        val attempt: Int,
        val maxAttempts: Int
    ) : ConnectionState

    data class Error(val message: String) : ConnectionState
}

data class DisplayMetrics(
    val elapsedSeconds: Int,
    val speedKmh: Double,
    val heartRateBpm: Int,
    val cadenceRpm: Int,
    val calories: Int
)

interface BikeClient {
    val transportType: BikeTransportType
    val connectionState: StateFlow<ConnectionState>
    val scannedDevices: StateFlow<List<ScannedBike>>
    val telemetry: StateFlow<DomyosTelemetry>
    val debugLogs: StateFlow<List<String>>

    fun startScan(durationMillis: Long = 12_000L)
    fun stopScan()
    fun connect(bike: ScannedBike)
    fun connectByAddress(name: String, address: String)
    fun disconnect()
    fun requestResistance(level: Int)
    fun setDisplayMetricsProvider(provider: () -> DisplayMetrics)
    fun clearLogs()
    fun close()
}
