package com.domex.bike.ble

import com.domex.bike.protocol.ConsoleButton
import com.domex.bike.protocol.DomyosProtocol
import com.domex.bike.protocol.DomyosTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sin

class SimulatedBikeClient(
    private val scope: CoroutineScope,
    private val clockMillis: () -> Long = System::currentTimeMillis
) : BikeClient {

    override val transportType: BikeTransportType = BikeTransportType.SIMULATED

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<ScannedBike>>(emptyList())
    override val scannedDevices: StateFlow<List<ScannedBike>> = _scannedDevices.asStateFlow()

    private val _telemetry = MutableStateFlow(DomyosTelemetry())
    override val telemetry: StateFlow<DomyosTelemetry> = _telemetry.asStateFlow()

    private val _debugLogs = MutableStateFlow<List<String>>(emptyList())
    override val debugLogs: StateFlow<List<String>> = _debugLogs.asStateFlow()

    private val _isPedaling = MutableStateFlow(true)
    val isPedaling: StateFlow<Boolean> = _isPedaling.asStateFlow()

    private val stateLock = Any()
    private var scanJob: Job? = null
    private var connectionJob: Job? = null
    private var telemetryJob: Job? = null
    private var dropJob: Job? = null

    @Volatile
    private var closed = false
    private var activeDeviceName: String? = null
    private var activeDeviceAddress: String? = null
    private var requestedResistance: Int = DomyosProtocol.MIN_RESISTANCE
    private var pendingConsoleButton: ConsoleButton? = null
    private var displayMetricsProvider: (() -> DisplayMetrics)? = null

    private var distanceKm: Double = 0.0
    private var caloriesExact: Double = 0.0
    private var currentHeartRate: Double = BASE_HEART_RATE
    private var tickCount: Long = 0L

    override fun startScan(durationMillis: Long) {
        if (closed) return
        cancelJobs()
        _scannedDevices.value = emptyList()
        _connectionState.value = ConnectionState.Scanning
        log("Starting simulated BLE scan (${durationMillis}ms)")

        scanJob = scope.launch {
            val safeDuration = durationMillis.coerceAtLeast(0L)
            val discoveryDelay = minOf(SCAN_DISCOVERY_DELAY_MS, safeDuration)
            delay(discoveryDelay)
            if (!isActive || closed) return@launch
            _scannedDevices.value = listOf(DEMO_BIKE)
            log("Discovered ${DEMO_BIKE.name} (${DEMO_BIKE.address})")

            val remaining = (safeDuration - discoveryDelay).coerceAtLeast(0L)
            if (remaining > 0L) {
                delay(remaining)
            }
            if (isActive && !closed && _connectionState.value is ConnectionState.Scanning) {
                _connectionState.value = ConnectionState.Disconnected
                log("Simulated BLE scan finished")
            }
        }
    }

    override fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (_connectionState.value is ConnectionState.Scanning) {
            _connectionState.value = ConnectionState.Disconnected
            log("Simulated BLE scan stopped")
        }
    }

    override fun connect(bike: ScannedBike) {
        connectByAddress(bike.name, bike.address)
    }

    override fun connectByAddress(name: String, address: String) {
        if (closed) return
        cancelJobs()
        resetSessionMetrics()
        activeDeviceName = name
        activeDeviceAddress = address

        log("Connecting to $name ($address)")
        connectionJob = scope.launch {
            _connectionState.value = ConnectionState.Connecting(name, attempt = 1, maxAttempts = MAX_ATTEMPTS)
            delay(CONNECTING_DELAY_MS)
            if (!isActive || closed) return@launch

            _connectionState.value = ConnectionState.Initializing(name)
            log("Initializing ChangYow protocol on $name")
            delay(INITIALIZING_DELAY_MS)
            if (!isActive || closed) return@launch

            _connectionState.value = ConnectionState.Connected(name, address)
            log("Connected to $name")
            telemetryJob = launchTelemetryLoop()
        }
    }

    override fun disconnect() {
        cancelJobs()
        synchronized(stateLock) {
            pendingConsoleButton = null
        }
        activeDeviceName = null
        activeDeviceAddress = null
        if (_connectionState.value !is ConnectionState.Disconnected) {
            _connectionState.value = ConnectionState.Disconnected
            log("Disconnected from simulated bike")
        }
    }

    override fun requestResistance(level: Int) {
        val clamped = level.coerceIn(DomyosProtocol.MIN_RESISTANCE, DomyosProtocol.MAX_RESISTANCE)
        synchronized(stateLock) {
            requestedResistance = clamped
        }
        log("Requested resistance -> $clamped")
    }

    override fun setDisplayMetricsProvider(provider: () -> DisplayMetrics) {
        synchronized(stateLock) {
            displayMetricsProvider = provider
        }
    }

    override fun clearLogs() {
        _debugLogs.value = emptyList()
    }

    override fun close() {
        if (closed) return
        closed = true
        disconnect()
    }

    fun setPedaling(pedaling: Boolean) {
        _isPedaling.value = pedaling
        log("Pedaling set to $pedaling")
    }

    fun emitConsoleButton(button: ConsoleButton) {
        if (closed) return
        synchronized(stateLock) {
            pendingConsoleButton = button
        }
        log("Queued console button: $button")
    }

    fun simulateTemporaryDrop(recoverAfterMillis: Long = 2_000L) {
        if (closed) return
        val name = activeDeviceName ?: return
        val address = activeDeviceAddress ?: return
        if (_connectionState.value !is ConnectionState.Connected) return

        telemetryJob?.cancel()
        telemetryJob = null
        dropJob?.cancel()

        val safeRecoverMillis = recoverAfterMillis.coerceAtLeast(0L)
        _connectionState.value = ConnectionState.Reconnecting(
            deviceName = name,
            attempt = 1,
            maxAttempts = MAX_ATTEMPTS
        )
        log("Simulated connection drop; reconnecting in ${safeRecoverMillis}ms")

        dropJob = scope.launch {
            delay(safeRecoverMillis)
            if (!isActive || closed) return@launch
            _connectionState.value = ConnectionState.Connected(name, address)
            log("Recovered simulated connection to $name")
            telemetryJob = launchTelemetryLoop()
        }
    }

    private fun launchTelemetryLoop(): Job = scope.launch {
        while (isActive && !closed) {
            emitTelemetryTick()
            delay(TELEMETRY_INTERVAL_MS)
        }
    }

    private fun emitTelemetryTick() {
        val pedaling = _isPedaling.value
        val resistance: Int
        val button: ConsoleButton?
        val metricsProvider: (() -> DisplayMetrics)?
        synchronized(stateLock) {
            resistance = requestedResistance
            button = pendingConsoleButton
            pendingConsoleButton = null
            metricsProvider = displayMetricsProvider
        }

        metricsProvider?.invoke()

        val cadenceRpm = if (pedaling) {
            BASE_CADENCE_RPM + (sin(tickCount * 0.25) * CADENCE_SWING_RPM).roundToInt()
        } else {
            0
        }
        val speedKmh = if (pedaling) {
            cadenceRpm * (0.28 + resistance * 0.015)
        } else {
            0.0
        }
        val estimatedWatts = DomyosProtocol.estimateWatts(resistance, cadenceRpm)
        val tickSeconds = TELEMETRY_INTERVAL_MS / 1000.0
        distanceKm += speedKmh * tickSeconds / 3600.0
        caloriesExact += estimatedWatts * tickSeconds / 1000.0

        val targetHeartRate = if (pedaling) {
            (BASE_HEART_RATE + resistance * 3.0 + cadenceRpm * 0.3).coerceAtMost(MAX_HEART_RATE)
        } else {
            RESTING_HEART_RATE
        }
        currentHeartRate += (targetHeartRate - currentHeartRate) * HEART_RATE_SMOOTHING
        tickCount++

        _telemetry.value = DomyosTelemetry(
            speedKmh = speedKmh,
            cadenceRpm = cadenceRpm,
            resistance = resistance,
            calories = caloriesExact.toInt(),
            distanceKm = distanceKm,
            heartRateBpm = currentHeartRate.roundToInt(),
            estimatedWatts = estimatedWatts,
            consoleButton = button,
            lastUpdatedMillis = clockMillis()
        )
    }

    private fun resetSessionMetrics() {
        synchronized(stateLock) {
            requestedResistance = DomyosProtocol.MIN_RESISTANCE
            pendingConsoleButton = null
        }
        distanceKm = 0.0
        caloriesExact = 0.0
        currentHeartRate = BASE_HEART_RATE
        tickCount = 0L
        _isPedaling.value = true
        _telemetry.value = DomyosTelemetry()
    }

    private fun cancelJobs() {
        scanJob?.cancel()
        scanJob = null
        connectionJob?.cancel()
        connectionJob = null
        telemetryJob?.cancel()
        telemetryJob = null
        dropJob?.cancel()
        dropJob = null
    }

    private fun log(message: String) {
        val entry = "[${clockMillis()}] $message"
        synchronized(stateLock) {
            val updated = (_debugLogs.value + entry).takeLast(MAX_LOG_ENTRIES)
            _debugLogs.value = updated
        }
    }

    companion object {
        val DEMO_BIKE = ScannedBike(
            name = "Domyos-Bike-Demo",
            address = "00:00:00:00:DE:MO",
            rssi = -45
        )

        private const val MAX_ATTEMPTS = 3
        private const val SCAN_DISCOVERY_DELAY_MS = 350L
        private const val CONNECTING_DELAY_MS = 250L
        private const val INITIALIZING_DELAY_MS = 350L
        private const val TELEMETRY_INTERVAL_MS = 300L

        private const val BASE_CADENCE_RPM = 78
        private const val CADENCE_SWING_RPM = 4.0
        private const val BASE_HEART_RATE = 95.0
        private const val RESTING_HEART_RATE = 72.0
        private const val MAX_HEART_RATE = 175.0
        private const val HEART_RATE_SMOOTHING = 0.15
        private const val MAX_LOG_ENTRIES = 200
    }
}
