package com.domex.bike.session

import com.domex.bike.ble.BikeClient
import com.domex.bike.ble.BikeTransportType
import com.domex.bike.ble.ConnectionState
import com.domex.bike.ble.DisplayMetrics
import com.domex.bike.ble.ScannedBike
import com.domex.bike.ble.SimulatedBikeClient
import com.domex.bike.protocol.ConsoleButton
import com.domex.bike.protocol.DomyosProtocol
import com.domex.bike.protocol.DomyosTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class RideSessionManager(
    private val scope: CoroutineScope,
    private val bleClientFactory: () -> BikeClient,
    private val simulatedClientFactory: () -> SimulatedBikeClient,
    private val clockMillis: () -> Long = System::currentTimeMillis
) : ResistanceController {

    private val _source = MutableStateFlow<ResistanceSource>(ResistanceSource.Manual)
    override val source: StateFlow<ResistanceSource> = _source.asStateFlow()

    private val _state = MutableStateFlow(RideSessionState())
    val state: StateFlow<RideSessionState> = _state.asStateFlow()

    private val stateLock = Any()

    private var activeClient: BikeClient? = null
    private var activeTransportType: BikeTransportType? = null
    private var observerJobs: List<Job> = emptyList()
    private var timerJob: Job? = null

    private var accumulatedDistanceKm: Double = 0.0
    private var accumulatedCalories: Int = 0
    private var lastReportedDistanceKm: Double? = null
    private var lastReportedCalories: Int? = null
    private var lastConsoleButton: ConsoleButton? = null
    private var zeroCadenceSeconds: Int = 0
    private var manualPauseBeforeReconnect: Boolean = false
    private var lastManualResistanceChangeMillis: Long? = null

    val activeSimulatedClient: SimulatedBikeClient?
        get() = synchronized(stateLock) { activeClient as? SimulatedBikeClient }

    fun startScan() {
        val client = ensureClient(BikeTransportType.BLE)
        client.startScan()
    }

    fun stopScan() {
        activeClientSnapshot()?.stopScan()
    }

    fun connectBle(bike: ScannedBike) {
        val client = ensureClient(BikeTransportType.BLE)
        resetSessionTracking(clearTelemetry = true, resetResistance = true)
        client.connect(bike)
    }

    fun connectBleByAddress(name: String, address: String) {
        val client = ensureClient(BikeTransportType.BLE)
        resetSessionTracking(clearTelemetry = true, resetResistance = true)
        client.connectByAddress(name, address)
    }

    fun connectDemo() {
        val client = ensureClient(BikeTransportType.SIMULATED)
        resetSessionTracking(clearTelemetry = true, resetResistance = true)
        client.connect(SimulatedBikeClient.DEMO_BIKE)
    }

    fun disconnect() {
        val client: BikeClient?
        synchronized(stateLock) {
            client = activeClient
            resetSessionTrackingLocked(
                clearTelemetry = true,
                resetResistance = true,
                connectionState = ConnectionState.Disconnected
            )
        }
        client?.disconnect()
    }

    fun stepResistance(delta: Int) {
        val clamped: Int
        val client: BikeClient?
        synchronized(stateLock) {
            clamped = (_state.value.targetResistance + delta)
                .coerceIn(DomyosProtocol.MIN_RESISTANCE, DomyosProtocol.MAX_RESISTANCE)
            client = applyTargetResistanceLocked(clamped)
        }
        client?.requestResistance(clamped)
    }

    fun setResistance(level: Int) {
        val clamped = level.coerceIn(DomyosProtocol.MIN_RESISTANCE, DomyosProtocol.MAX_RESISTANCE)
        val client: BikeClient?
        synchronized(stateLock) {
            client = applyTargetResistanceLocked(clamped)
        }
        client?.requestResistance(clamped)
    }

    private fun applyTargetResistanceLocked(clamped: Int): BikeClient? {
        lastManualResistanceChangeMillis = clockMillis()
        _state.update { it.copy(targetResistance = clamped) }
        return activeClient
    }

    override fun requestManualResistance(level: Int) {
        setResistance(level)
    }

    fun togglePause() {
        synchronized(stateLock) {
            val current = _state.value
            when (current.connectionState) {
                is ConnectionState.Connected -> {
                    when (current.timerStatus) {
                        TimerStatus.RUNNING -> {
                            zeroCadenceSeconds = 0
                            stopTimerLocked()
                            _state.update { it.copy(timerStatus = TimerStatus.MANUAL_PAUSED) }
                        }

                        TimerStatus.IDLE,
                        TimerStatus.AUTO_PAUSED,
                        TimerStatus.MANUAL_PAUSED -> {
                            zeroCadenceSeconds = 0
                            _state.update { it.copy(timerStatus = TimerStatus.RUNNING) }
                            startTimerLocked()
                        }
                    }
                }

                is ConnectionState.Reconnecting -> {
                    when (current.timerStatus) {
                        TimerStatus.MANUAL_PAUSED -> {
                            manualPauseBeforeReconnect = false
                            _state.update { it.copy(timerStatus = TimerStatus.AUTO_PAUSED) }
                        }

                        TimerStatus.AUTO_PAUSED -> {
                            manualPauseBeforeReconnect = true
                            _state.update { it.copy(timerStatus = TimerStatus.MANUAL_PAUSED) }
                        }

                        TimerStatus.IDLE,
                        TimerStatus.RUNNING -> Unit
                    }
                }

                else -> Unit
            }
        }
    }

    fun resetSession() {
        resetSessionTracking(clearTelemetry = false, resetResistance = false)
    }

    fun clearLogs() {
        activeClientSnapshot()?.clearLogs()
        synchronized(stateLock) {
            _state.update { it.copy(debugLogs = emptyList()) }
        }
    }

    private fun ensureClient(transportType: BikeTransportType): BikeClient {
        val oldClient: BikeClient?
        val newClient: BikeClient
        synchronized(stateLock) {
            val existing = activeClient
            if (existing != null && activeTransportType == transportType) {
                return existing
            }
            observerJobs.forEach { it.cancel() }
            observerJobs = emptyList()
            oldClient = existing
            newClient = when (transportType) {
                BikeTransportType.BLE -> bleClientFactory()
                BikeTransportType.SIMULATED -> simulatedClientFactory()
            }
            activeClient = newClient
            activeTransportType = transportType
            stopTimerLocked()
            clearSessionFieldsLocked(resetResistance = true)
            _state.value = RideSessionState(
                connectionState = ConnectionState.Disconnected,
                transportType = transportType
            )
            observerJobs = startObservers(newClient)
        }
        oldClient?.close()
        newClient.setDisplayMetricsProvider { currentDisplayMetrics() }
        return newClient
    }

    private fun startObservers(client: BikeClient): List<Job> = listOf(
        scope.launch {
            client.connectionState.collect { nextState ->
                onConnectionStateChanged(client, nextState)
            }
        },
        scope.launch {
            client.scannedDevices.collect { devices ->
                synchronized(stateLock) {
                    if (activeClient !== client) return@collect
                    _state.update { it.copy(scannedBikes = devices) }
                }
            }
        },
        scope.launch {
            client.telemetry.dropWhile { it == DEFAULT_TELEMETRY }.collect { sample ->
                onTelemetry(client, sample)
            }
        },
        scope.launch {
            client.debugLogs.collect { logs ->
                synchronized(stateLock) {
                    if (activeClient !== client) return@collect
                    _state.update { it.copy(debugLogs = logs) }
                }
            }
        }
    )

    private fun onConnectionStateChanged(client: BikeClient, nextState: ConnectionState) {
        synchronized(stateLock) {
            if (activeClient !== client) return
            val prevState = _state.value.connectionState
            val wasConnected = prevState is ConnectionState.Connected
            val wasReconnecting = prevState is ConnectionState.Reconnecting

            when (nextState) {
                is ConnectionState.Connected -> {
                    if (!wasConnected) {
                        lastReportedDistanceKm = null
                        lastReportedCalories = null
                        lastConsoleButton = null
                        zeroCadenceSeconds = 0
                    }
                    val nextTimerStatus = if (wasReconnecting && manualPauseBeforeReconnect) {
                        TimerStatus.MANUAL_PAUSED
                    } else {
                        _state.value.timerStatus
                    }
                    manualPauseBeforeReconnect = false
                    _state.update {
                        it.copy(
                            connectionState = nextState,
                            timerStatus = nextTimerStatus
                        )
                    }
                }

                is ConnectionState.Reconnecting -> {
                    stopTimerLocked()
                    lastReportedDistanceKm = null
                    lastReportedCalories = null
                    lastConsoleButton = null
                    zeroCadenceSeconds = 0
                    val currentTimer = _state.value.timerStatus
                    if (!wasReconnecting) {
                        manualPauseBeforeReconnect = currentTimer == TimerStatus.MANUAL_PAUSED
                    }
                    val pausedTimer = if (currentTimer == TimerStatus.RUNNING) {
                        TimerStatus.AUTO_PAUSED
                    } else {
                        currentTimer
                    }
                    _state.update {
                        it.copy(
                            connectionState = nextState,
                            timerStatus = pausedTimer
                        )
                    }
                }

                is ConnectionState.Disconnected,
                is ConnectionState.Error -> {
                    stopTimerLocked()
                    clearSessionFieldsLocked(resetResistance = true)
                    _state.update {
                        it.copy(
                            connectionState = nextState,
                            telemetry = DomyosTelemetry(),
                            targetResistance = DomyosProtocol.MIN_RESISTANCE,
                            elapsedSeconds = 0,
                            sessionDistanceKm = 0.0,
                            sessionCalories = 0,
                            timerStatus = TimerStatus.IDLE
                        )
                    }
                }

                is ConnectionState.Scanning,
                is ConnectionState.Connecting,
                is ConnectionState.Initializing -> {
                    _state.update { it.copy(connectionState = nextState) }
                }
            }
        }
    }

    private fun onTelemetry(client: BikeClient, sample: DomyosTelemetry) {
        synchronized(stateLock) {
            if (activeClient !== client) return
            val current = _state.value
            if (current.connectionState !is ConnectionState.Connected) return

            updateDistanceLocked(sample.distanceKm)
            updateCaloriesLocked(sample.calories)

            val previousButton = lastConsoleButton
            val currentButton = sample.consoleButton
            lastConsoleButton = currentButton

            var nextTimerStatus = current.timerStatus
            var shouldStartTimer = false
            var shouldStopTimer = false

            if (currentButton != null && currentButton != previousButton) {
                when (currentButton) {
                    ConsoleButton.START -> {
                        if (nextTimerStatus != TimerStatus.RUNNING) {
                            nextTimerStatus = TimerStatus.RUNNING
                            zeroCadenceSeconds = 0
                            shouldStartTimer = true
                        }
                    }

                    ConsoleButton.STOP -> {
                        if (nextTimerStatus == TimerStatus.RUNNING || nextTimerStatus == TimerStatus.AUTO_PAUSED) {
                            nextTimerStatus = TimerStatus.MANUAL_PAUSED
                            zeroCadenceSeconds = 0
                            shouldStopTimer = true
                        }
                    }
                }
            }

            if (sample.cadenceRpm > 0) {
                zeroCadenceSeconds = 0
                if (nextTimerStatus == TimerStatus.IDLE || nextTimerStatus == TimerStatus.AUTO_PAUSED) {
                    nextTimerStatus = TimerStatus.RUNNING
                    shouldStartTimer = true
                }
            }

            val lastManualChange = lastManualResistanceChangeMillis
            val elapsedSinceManualChange = if (lastManualChange != null) clockMillis() - lastManualChange else -1L
            val inOptimisticWindow = elapsedSinceManualChange in 0L until OPTIMISTIC_RESISTANCE_WINDOW_MS
            val nextTargetResistance = if (inOptimisticWindow) {
                current.targetResistance
            } else {
                sample.resistance.coerceIn(DomyosProtocol.MIN_RESISTANCE, DomyosProtocol.MAX_RESISTANCE)
            }

            _state.update {
                it.copy(
                    telemetry = sample,
                    targetResistance = nextTargetResistance,
                    sessionDistanceKm = accumulatedDistanceKm,
                    sessionCalories = accumulatedCalories,
                    timerStatus = nextTimerStatus
                )
            }

            if (shouldStopTimer) {
                stopTimerLocked()
            } else if (shouldStartTimer) {
                startTimerLocked()
            }
        }
    }

    private fun updateDistanceLocked(currentKm: Double) {
        val safeKm = currentKm.coerceAtLeast(0.0)
        val previous = lastReportedDistanceKm
        if (previous == null) {
            lastReportedDistanceKm = safeKm
        } else if (safeKm >= previous) {
            accumulatedDistanceKm += (safeKm - previous)
            lastReportedDistanceKm = safeKm
        } else {
            if (safeKm > 0.0) {
                accumulatedDistanceKm += safeKm
            }
            lastReportedDistanceKm = safeKm
        }
    }

    private fun updateCaloriesLocked(currentCalories: Int) {
        val safeCalories = currentCalories.coerceAtLeast(0)
        val previous = lastReportedCalories
        if (previous == null) {
            lastReportedCalories = safeCalories
        } else if (safeCalories >= previous) {
            accumulatedCalories += (safeCalories - previous)
            lastReportedCalories = safeCalories
        } else {
            if (safeCalories > 0) {
                accumulatedCalories += safeCalories
            }
            lastReportedCalories = safeCalories
        }
    }

    private fun startTimerLocked() {
        if (timerJob?.isActive == true) return
        timerJob = scope.launch {
            while (isActive) {
                delay(TIMER_TICK_MS)
                synchronized(stateLock) {
                    if (!isActive) return@launch
                    val current = _state.value
                    if (current.connectionState !is ConnectionState.Connected || current.timerStatus != TimerStatus.RUNNING) {
                        timerJob = null
                        return@launch
                    }
                    if (current.telemetry.cadenceRpm <= 0) {
                        zeroCadenceSeconds += 1
                        if (zeroCadenceSeconds >= AUTO_PAUSE_SECONDS) {
                            zeroCadenceSeconds = 0
                            timerJob = null
                            _state.update { it.copy(timerStatus = TimerStatus.AUTO_PAUSED) }
                            return@launch
                        }
                    } else {
                        zeroCadenceSeconds = 0
                    }
                    _state.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1) }
                }
            }
        }
    }

    private fun stopTimerLocked() {
        timerJob?.cancel()
        timerJob = null
    }

    private fun resetSessionTracking(clearTelemetry: Boolean, resetResistance: Boolean) {
        synchronized(stateLock) {
            resetSessionTrackingLocked(
                clearTelemetry = clearTelemetry,
                resetResistance = resetResistance,
                connectionState = _state.value.connectionState
            )
        }
    }

    private fun resetSessionTrackingLocked(
        clearTelemetry: Boolean,
        resetResistance: Boolean,
        connectionState: ConnectionState
    ) {
        stopTimerLocked()
        clearSessionFieldsLocked(resetResistance)
        _state.update {
            it.copy(
                connectionState = connectionState,
                telemetry = if (clearTelemetry) DomyosTelemetry() else it.telemetry,
                targetResistance = if (resetResistance) DomyosProtocol.MIN_RESISTANCE else it.targetResistance,
                elapsedSeconds = 0,
                sessionDistanceKm = 0.0,
                sessionCalories = 0,
                timerStatus = TimerStatus.IDLE
            )
        }
    }

    private fun clearSessionFieldsLocked(resetResistance: Boolean) {
        accumulatedDistanceKm = 0.0
        accumulatedCalories = 0
        lastReportedDistanceKm = null
        lastReportedCalories = null
        lastConsoleButton = null
        zeroCadenceSeconds = 0
        manualPauseBeforeReconnect = false
        if (resetResistance) {
            lastManualResistanceChangeMillis = null
        }
    }

    private fun activeClientSnapshot(): BikeClient? = synchronized(stateLock) { activeClient }

    private fun currentDisplayMetrics(): DisplayMetrics {
        val snapshot = _state.value
        return DisplayMetrics(
            elapsedSeconds = snapshot.elapsedSeconds,
            speedKmh = snapshot.telemetry.speedKmh,
            heartRateBpm = snapshot.telemetry.heartRateBpm,
            cadenceRpm = snapshot.telemetry.cadenceRpm,
            calories = snapshot.sessionCalories
        )
    }

    companion object {
        const val AUTO_PAUSE_SECONDS = 5
        const val OPTIMISTIC_RESISTANCE_WINDOW_MS = 1_500L
        private const val TIMER_TICK_MS = 1_000L
        private val DEFAULT_TELEMETRY = DomyosTelemetry()
    }
}
