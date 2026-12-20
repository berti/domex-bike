package com.domex.bike.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import com.domex.bike.protocol.BleCommand
import com.domex.bike.protocol.DomyosPacketAssembler
import com.domex.bike.protocol.DomyosProtocol
import com.domex.bike.protocol.DomyosProtocol.toHexString
import com.domex.bike.protocol.DomyosTelemetry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@SuppressLint("MissingPermission")
class DomyosBleBikeClient(context: Context) : BikeClient {

    override val transportType: BikeTransportType = BikeTransportType.BLE

    private val appContext = context.applicationContext
    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager.adapter

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val stateLock = Any()
    private val assemblerLock = Any()
    private val logLock = Any()

    private val packetAssembler = DomyosPacketAssembler()
    private val responseMatcher = BleResponseMatcher()
    private val scannedDeviceCache = ConcurrentHashMap<String, BluetoothDevice>()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<ScannedBike>>(emptyList())
    override val scannedDevices: StateFlow<List<ScannedBike>> = _scannedDevices.asStateFlow()

    private val _telemetry = MutableStateFlow(DomyosTelemetry())
    override val telemetry: StateFlow<DomyosTelemetry> = _telemetry.asStateFlow()

    private val _debugLogs = MutableStateFlow<List<String>>(emptyList())
    override val debugLogs: StateFlow<List<String>> = _debugLogs.asStateFlow()

    private val sessionGeneration = AtomicLong(0L)
    private val pendingResistanceRequest = AtomicInteger(-1)
    private var resistanceRequestVersion = 0L
    private var lastRequeuedResistanceVersion = -1L

    @Volatile
    private var userDisconnected = false

    @Volatile
    private var closed = false

    @Volatile
    private var activeSession: GattSession? = null

    @Volatile
    private var displayMetricsProvider: (() -> DisplayMetrics)? = null

    private var scanJob: Job? = null
    private var connectionJob: Job? = null

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    override fun startScan(durationMillis: Long) {
        synchronized(stateLock) {
            if (closed) return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            synchronized(stateLock) {
                if (!closed) {
                    _connectionState.value = ConnectionState.Error("Bluetooth is disabled")
                }
            }
            log("Cannot scan: Bluetooth adapter unavailable or disabled")
            return
        }

        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            synchronized(stateLock) {
                if (!closed) {
                    _connectionState.value = ConnectionState.Error("BLE scanner is unavailable")
                }
            }
            log("Cannot scan: bluetoothLeScanner is null")
            return
        }

        stopScanInternal()
        _scannedDevices.value = emptyList()
        val enteredScanning = synchronized(stateLock) {
            if (closed) {
                false
            } else {
                _connectionState.value = ConnectionState.Scanning
                true
            }
        }
        if (!enteredScanning) return
        log("Scanning for Domyos bikes...")

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            scanner.startScan(null, settings, scanCallback)
        } catch (e: SecurityException) {
            log("Scan permission denied: ${e.message}")
            synchronized(stateLock) {
                if (!closed) {
                    _connectionState.value = ConnectionState.Error("Missing Bluetooth scan permission")
                }
            }
            return
        } catch (e: IllegalStateException) {
            log("Scan failed to start (Bluetooth toggled off?): ${e.message}")
            synchronized(stateLock) {
                if (!closed) {
                    _connectionState.value = ConnectionState.Error("Bluetooth is unavailable")
                }
            }
            return
        }

        scanJob = scope.launch {
            delay(durationMillis.coerceAtLeast(0L))
            stopScanInternal()
            val finished = synchronized(stateLock) {
                if (!closed && isActive && _connectionState.value is ConnectionState.Scanning) {
                    _connectionState.value = ConnectionState.Disconnected
                    true
                } else {
                    false
                }
            }
            if (finished) {
                log("Scan finished")
            }
        }
    }

    override fun stopScan() {
        stopScanInternal()
        val stopped = synchronized(stateLock) {
            if (_connectionState.value is ConnectionState.Scanning) {
                _connectionState.value = ConnectionState.Disconnected
                true
            } else {
                false
            }
        }
        if (stopped) {
            log("Scan stopped")
        }
    }

    override fun connect(bike: ScannedBike) {
        connectByAddress(bike.name, bike.address)
    }

    override fun connectByAddress(name: String, address: String) {
        if (closed) return
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _connectionState.value = ConnectionState.Error("Bluetooth is disabled")
            log("Cannot connect to $name ($address): Bluetooth is disabled")
            return
        }

        val device = scannedDeviceCache[address] ?: try {
            adapter.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            log("Invalid Bluetooth address '$address': ${e.message}")
            _connectionState.value = ConnectionState.Error("Invalid Bluetooth address: $address")
            return
        } catch (e: SecurityException) {
            log("Missing Bluetooth permission for getRemoteDevice: ${e.message}")
            _connectionState.value = ConnectionState.Error("Missing Bluetooth connect permission")
            return
        }

        stopScanInternal()
        val generation = disconnectInternal(resetState = false, markUserDisconnected = false)

        val scheduled = synchronized(stateLock) {
            if (shouldAbort(generation)) {
                false
            } else {
                _connectionState.value = ConnectionState.Connecting(
                    deviceName = name,
                    attempt = 1,
                    maxAttempts = DomyosBleConfig.INITIAL_CONNECT_MAX_ATTEMPTS
                )
                connectionJob = scope.launch {
                    delay(DomyosBleConfig.SCAN_STOP_SETTLE_MS)
                    if (shouldAbort(generation)) return@launch
                    runConnectionLoop(device, name, address, generation)
                }
                true
            }
        }
        if (scheduled) {
            log("Preparing connection to $name ($address)...")
        }
    }

    override fun disconnect() {
        stopScanInternal()
        disconnectInternal(resetState = true, markUserDisconnected = true)
    }

    override fun requestResistance(level: Int) {
        val clamped = level.coerceIn(DomyosProtocol.MIN_RESISTANCE, DomyosProtocol.MAX_RESISTANCE)
        synchronized(stateLock) {
            resistanceRequestVersion++
            pendingResistanceRequest.set(clamped)
        }
        log("Requested resistance -> $clamped")
    }

    override fun setDisplayMetricsProvider(provider: () -> DisplayMetrics) {
        displayMetricsProvider = provider
    }

    override fun clearLogs() {
        _debugLogs.value = emptyList()
    }

    override fun close() {
        if (closed) return
        closed = true
        disconnect()
        scope.cancel()
    }

    private fun stopScanInternal() {
        scanJob?.cancel()
        scanJob = null
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
    }

    private fun disconnectInternal(resetState: Boolean, markUserDisconnected: Boolean): Long {
        val jobToCancel: Job?
        val sessionToClose: GattSession?
        val nextGeneration: Long

        synchronized(stateLock) {
            userDisconnected = markUserDisconnected
            nextGeneration = sessionGeneration.incrementAndGet()
            jobToCancel = connectionJob
            connectionJob = null
            sessionToClose = activeSession
            activeSession = null
            pendingResistanceRequest.set(-1)
            resistanceRequestVersion++
            lastRequeuedResistanceVersion = -1L
            if (resetState) {
                _connectionState.value = ConnectionState.Disconnected
            }
        }

        jobToCancel?.cancel()
        sessionToClose?.cancelPending()

        synchronized(assemblerLock) {
            packetAssembler.reset()
        }
        responseMatcher.clearPending()

        val gattToClose = sessionToClose?.takeAndClearGatt()
        if (gattToClose != null) {
            safeCloseGatt(gattToClose)
        }

        if (resetState) {
            log("Disconnected")
        }

        return nextGeneration
    }

    private suspend fun runConnectionLoop(
        device: BluetoothDevice,
        name: String,
        address: String,
        generation: Long
    ) {
        var lastError = "Unable to connect to $name"
        var reachedConnected = false

        for (attempt in 1..DomyosBleConfig.INITIAL_CONNECT_MAX_ATTEMPTS) {
            if (!setStateIfCurrent(
                    generation,
                    ConnectionState.Connecting(
                        deviceName = name,
                        attempt = attempt,
                        maxAttempts = DomyosBleConfig.INITIAL_CONNECT_MAX_ATTEMPTS
                    )
                )
            ) {
                return
            }
            log(
                "Connecting to $name ($address) " +
                    "[attempt $attempt/${DomyosBleConfig.INITIAL_CONNECT_MAX_ATTEMPTS}]..."
            )

            val result = attemptSingleConnection(
                device = device,
                name = name,
                address = address,
                generation = generation,
                isReconnect = false
            )

            when (result) {
                is AttemptResult.Cancelled -> return
                is AttemptResult.UnexpectedDisconnect -> {
                    reachedConnected = true
                    log("Mid-ride disconnect from $name: ${result.reason}")
                    break
                }
                is AttemptResult.Failed -> {
                    lastError = result.reason
                    log(
                        "Connect attempt $attempt/${DomyosBleConfig.INITIAL_CONNECT_MAX_ATTEMPTS} " +
                            "failed: ${result.reason}"
                    )
                    if (attempt < DomyosBleConfig.INITIAL_CONNECT_MAX_ATTEMPTS) {
                        delay(DomyosBleConfig.INITIAL_CONNECT_BACKOFF_MS)
                    }
                }
            }
        }

        if (!reachedConnected) {
            if (setStateIfCurrent(generation, ConnectionState.Error(lastError))) {
                log("Giving up connecting to $name: $lastError")
            }
            return
        }

        runMidRideReconnectLoop(device, name, address, generation)
    }

    private suspend fun runMidRideReconnectLoop(
        device: BluetoothDevice,
        name: String,
        address: String,
        generation: Long
    ) {
        var attempt = 1
        val maxAttempts = DomyosBleConfig.MID_RIDE_RECONNECT_MAX_ATTEMPTS

        while (attempt <= maxAttempts) {
            if (!setStateIfCurrent(
                    generation,
                    ConnectionState.Reconnecting(
                        deviceName = name,
                        attempt = attempt,
                        maxAttempts = maxAttempts
                    )
                )
            ) {
                return
            }
            log(
                "Reconnecting to $name ($attempt/$maxAttempts) " +
                    "in ${DomyosBleConfig.MID_RIDE_RECONNECT_DELAY_MS}ms..."
            )

            delay(DomyosBleConfig.MID_RIDE_RECONNECT_DELAY_MS)
            if (shouldAbort(generation)) return

            if (bluetoothAdapter?.isEnabled != true) {
                log("Reconnect attempt $attempt/$maxAttempts skipped: Bluetooth disabled")
                attempt++
                continue
            }

            val result = attemptSingleConnection(
                device = device,
                name = name,
                address = address,
                generation = generation,
                isReconnect = true
            )

            when (result) {
                is AttemptResult.Cancelled -> return
                is AttemptResult.UnexpectedDisconnect -> {
                    log("Connection dropped again after recovery: ${result.reason}")
                    attempt = 1
                }
                is AttemptResult.Failed -> {
                    log("Reconnect attempt $attempt/$maxAttempts failed: ${result.reason}")
                    attempt++
                }
            }
        }

        val errorMsg = "Lost connection to $name after $maxAttempts reconnect attempts"
        if (setStateIfCurrent(generation, ConnectionState.Error(errorMsg))) {
            log(errorMsg)
        }
    }

    private suspend fun attemptSingleConnection(
        device: BluetoothDevice,
        name: String,
        address: String,
        generation: Long,
        isReconnect: Boolean
    ): AttemptResult {
        val session = GattSession(generation)
        val registered = synchronized(stateLock) {
            if (shouldAbort(generation)) {
                false
            } else {
                activeSession = session
                true
            }
        }
        if (!registered) return AttemptResult.Cancelled

        synchronized(assemblerLock) {
            packetAssembler.reset()
        }
        responseMatcher.clearPending()

        try {
            val callback = createGattCallback(session)
            val gatt = try {
                device.connectGatt(
                    appContext,
                    false,
                    callback,
                    BluetoothDevice.TRANSPORT_LE
                )
            } catch (e: SecurityException) {
                return AttemptResult.Failed("Missing Bluetooth connect permission")
            }

            if (gatt == null) {
                return AttemptResult.Failed("connectGatt returned null")
            }

            val attached = synchronized(stateLock) {
                if (isCurrentSession(session)) {
                    session.gatt = gatt
                    true
                } else {
                    false
                }
            }
            if (!attached) {
                safeCloseGatt(gatt)
                return AttemptResult.Cancelled
            }

            val connectStatus = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                session.connectDeferred.await()
            }
            if (shouldAbort(generation)) return AttemptResult.Cancelled
            if (connectStatus == null) {
                return AttemptResult.Failed("Connection timed out")
            }
            if (connectStatus != BluetoothGatt.GATT_SUCCESS) {
                return AttemptResult.Failed(formatGattStatusError("BLE connection error", connectStatus))
            }

            try {
                val priorityRequested = gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                if (!priorityRequested) {
                    log("requestConnectionPriority(HIGH) returned false")
                }
            } catch (e: SecurityException) {
                log("requestConnectionPriority denied: ${e.message}")
            } catch (e: IllegalStateException) {
                log("requestConnectionPriority failed: ${e.message}")
            }

            if (delayOrDisconnect(DomyosBleConfig.POST_CONNECT_SETTLE_MS, session)) {
                return AttemptResult.Failed(session.disconnectReasonOrDefault("Disconnected before service discovery"))
            }
            if (shouldAbort(generation)) return AttemptResult.Cancelled

            log("Discovering services...")
            val discoveryStarted = try {
                gatt.discoverServices()
            } catch (e: SecurityException) {
                return AttemptResult.Failed("Missing Bluetooth permission for service discovery")
            }
            if (!discoveryStarted) {
                return AttemptResult.Failed("Failed to start service discovery")
            }

            val discoveryStatus = withTimeoutOrNull(SERVICE_DISCOVERY_TIMEOUT_MS) {
                session.servicesDeferred.await()
            }
            if (shouldAbort(generation)) return AttemptResult.Cancelled
            if (discoveryStatus == null) {
                return AttemptResult.Failed("Service discovery timed out")
            }
            if (discoveryStatus != BluetoothGatt.GATT_SUCCESS) {
                return AttemptResult.Failed(formatGattStatusError("Service discovery failed", discoveryStatus))
            }

            val service = gatt.getService(DomyosProtocol.SERVICE_UUID)
                ?: return AttemptResult.Failed("Domyos BLE service not found")
            val writeChar = service.getCharacteristic(DomyosProtocol.WRITE_CHAR_UUID)
            val notifyChar = service.getCharacteristic(DomyosProtocol.NOTIFY_CHAR_UUID)
            if (writeChar == null || notifyChar == null) {
                return AttemptResult.Failed("Domyos TX/RX characteristics not found")
            }

            session.writeCharacteristic = writeChar
            session.notifyCharacteristic = notifyChar

            if (!isReconnect) {
                if (!setStateIfCurrent(generation, ConnectionState.Initializing(name))) {
                    return AttemptResult.Cancelled
                }
            }
            log("Enabling CCCD notifications...")

            val enabled = enableNotifications(gatt, notifyChar, session)
            if (shouldAbort(generation)) return AttemptResult.Cancelled
            if (!enabled) {
                return AttemptResult.Failed(
                    session.disconnectReasonOrDefault("Failed to enable CCCD notifications")
                )
            }

            if (delayOrDisconnect(DomyosBleConfig.POST_CCCD_SETTLE_MS, session)) {
                return AttemptResult.Failed(session.disconnectReasonOrDefault("Disconnected after CCCD setup"))
            }
            if (shouldAbort(generation)) return AttemptResult.Cancelled

            log("Running ChangYow handshake...")
            for (cmd in DomyosProtocol.initSequenceChangYow()) {
                if (shouldAbort(generation)) return AttemptResult.Cancelled
                if (session.disconnectSignal.isCompleted) {
                    return AttemptResult.Failed(session.disconnectReasonOrDefault("Disconnected during init"))
                }

                val skipIfValidTelemetry: () -> Boolean =
                    if (cmd.label == INIT_CONSOLE_START_LABEL) {
                        { session.hasValidTelemetry.get() }
                    } else {
                        { false }
                    }

                if (skipIfValidTelemetry()) {
                    log("Valid 0xBC telemetry already streaming; skipping ${cmd.label}")
                    continue
                }

                val acknowledged = sendWithRetries(
                    gatt = gatt,
                    command = cmd,
                    session = session,
                    verboseLog = true,
                    skipIf = skipIfValidTelemetry
                )
                if (shouldAbort(generation)) return AttemptResult.Cancelled
                if (session.disconnectSignal.isCompleted) {
                    return AttemptResult.Failed(
                        session.disconnectReasonOrDefault("Disconnected during ${cmd.label}")
                    )
                }
                if (!acknowledged) {
                    log("No response for ${cmd.label} after ${DomyosBleConfig.MAX_STEP_RETRIES} attempts; continuing")
                }
            }

            val noOpVerified = sendWithRetries(
                gatt = gatt,
                command = DomyosProtocol.noOpCommand(),
                session = session,
                verboseLog = true
            )
            if (shouldAbort(generation)) return AttemptResult.Cancelled
            if (!noOpVerified || session.disconnectSignal.isCompleted) {
                return AttemptResult.Failed(
                    session.disconnectReasonOrDefault("noOp verification failed")
                )
            }

            if (!setStateIfCurrent(generation, ConnectionState.Connected(name, address))) {
                return AttemptResult.Cancelled
            }
            log("Bike initialized and ready")

            val disconnectReason = runTelemetryPollingLoop(gatt, session)
            return if (shouldAbort(generation)) {
                AttemptResult.Cancelled
            } else {
                AttemptResult.UnexpectedDisconnect(disconnectReason)
            }
        } finally {
            closeSession(session)
        }
    }

    private suspend fun sendWithRetries(
        gatt: BluetoothGatt,
        command: BleCommand,
        session: GattSession,
        verboseLog: Boolean,
        skipIf: () -> Boolean = { false }
    ): Boolean {
        for (attempt in 1..DomyosBleConfig.MAX_STEP_RETRIES) {
            if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
                return false
            }
            if (skipIf()) {
                log("Skipping ${command.label} (valid telemetry received before attempt $attempt)")
                return true
            }
            if (sendCommand(gatt, command, session, verboseLog)) {
                return true
            }
            if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
                return false
            }
            if (skipIf()) {
                log("Skipping remaining retries for ${command.label} (valid telemetry received)")
                return true
            }
            if (attempt < DomyosBleConfig.MAX_STEP_RETRIES) {
                log("Retrying ${command.label} ($attempt/${DomyosBleConfig.MAX_STEP_RETRIES})...")
                if (delayOrDisconnect(DomyosBleConfig.STEP_RETRY_BACKOFF_MS, session)) {
                    return false
                }
            }
        }
        return false
    }

    private suspend fun runTelemetryPollingLoop(
        gatt: BluetoothGatt,
        session: GattSession
    ): String {
        var tickCount = 0
        var incompleteTicks = 0

        while (currentCoroutineContext().isActive &&
            !shouldAbort(session.generation) &&
            !session.disconnectSignal.isCompleted
        ) {
            if (delayOrDisconnect(DomyosBleConfig.POLL_INTERVAL_MS, session)) {
                break
            }
            if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
                break
            }

            val incomplete = synchronized(assemblerLock) {
                packetAssembler.hasIncompletePacket
            }
            if (incomplete) {
                incompleteTicks++
                if (incompleteTicks < MAX_INCOMPLETE_FRAME_TICKS) {
                    continue
                }
                log("Resetting stale incomplete BLE frame after $incompleteTicks ticks")
                synchronized(assemblerLock) {
                    packetAssembler.reset()
                }
            }
            incompleteTicks = 0

            val reqVersion: Long
            val requestedRes: Int
            val isRetry: Boolean
            synchronized(stateLock) {
                reqVersion = resistanceRequestVersion
                requestedRes = pendingResistanceRequest.getAndSet(-1)
                isRetry = requestedRes != -1 && reqVersion == lastRequeuedResistanceVersion
                if (isRetry) {
                    lastRequeuedResistanceVersion = -1L
                }
            }
            if (requestedRes != -1) {
                val cmd = DomyosProtocol.forceResistanceCommand(requestedRes)
                val sent = sendCommand(gatt, cmd, session, verboseLog = true)
                if (!sent &&
                    !isRetry &&
                    !shouldAbort(session.generation) &&
                    !session.disconnectSignal.isCompleted
                ) {
                    val requeued = synchronized(stateLock) {
                        if (resistanceRequestVersion == reqVersion &&
                            pendingResistanceRequest.compareAndSet(-1, requestedRes)
                        ) {
                            lastRequeuedResistanceVersion = reqVersion
                            true
                        } else {
                            false
                        }
                    }
                    if (requeued) {
                        log("Re-queued forceResistance -> $requestedRes for retry")
                    }
                }
                continue
            }

            tickCount++
            if (tickCount >= DISPLAY_UPDATE_TICK_INTERVAL) {
                tickCount = 0
                val metrics = displayMetricsProvider?.invoke()
                val t = _telemetry.value
                val displayCmd = if (metrics != null) {
                    DomyosProtocol.updateDisplayCommand(
                        elapsedSeconds = metrics.elapsedSeconds,
                        speedKmh = metrics.speedKmh,
                        heartRateBpm = metrics.heartRateBpm,
                        cadenceRpm = metrics.cadenceRpm,
                        calories = metrics.calories
                    )
                } else {
                    DomyosProtocol.updateDisplayCommand(
                        elapsedSeconds = 0,
                        speedKmh = t.speedKmh,
                        heartRateBpm = t.heartRateBpm,
                        cadenceRpm = t.cadenceRpm,
                        calories = t.calories
                    )
                }
                sendCommand(gatt, displayCmd, session, verboseLog = false)
            } else {
                sendCommand(gatt, DomyosProtocol.noOpCommand(), session, verboseLog = false)
            }
        }

        return session.disconnectReasonOrDefault("Connection lost")
    }

    private suspend fun enableNotifications(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        session: GattSession
    ): Boolean {
        if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
            return false
        }
        val localOk = try {
            gatt.setCharacteristicNotification(characteristic, true)
        } catch (e: SecurityException) {
            log("setCharacteristicNotification denied: ${e.message}")
            return false
        }
        if (!localOk) return false

        val descriptor = characteristic.getDescriptor(DomyosProtocol.CCCD_UUID) ?: return false
        val deferred = CompletableDeferred<Int>()

        try {
            session.pendingDescriptorDeferred = deferred
            if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
                return false
            }
            val started = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(
                        descriptor,
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    ) == BluetoothGatt.GATT_SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(descriptor)
                }
            } catch (e: SecurityException) {
                log("writeDescriptor denied: ${e.message}")
                return false
            }

            if (!started) return false
            val status = withTimeoutOrNull(DESCRIPTOR_WRITE_TIMEOUT_MS) {
                select<Int?> {
                    deferred.onAwait { it }
                    session.disconnectSignal.onAwait { null }
                }
            }
            return status == BluetoothGatt.GATT_SUCCESS
        } finally {
            if (session.pendingDescriptorDeferred === deferred) {
                session.pendingDescriptorDeferred = null
            }
        }
    }

    private suspend fun sendCommand(
        gatt: BluetoothGatt,
        command: BleCommand,
        session: GattSession,
        verboseLog: Boolean
    ): Boolean = writeMutex.withLock {
        if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
            return false
        }
        val char = session.writeCharacteristic ?: return false

        if (command.waitForResponse && !waitForAssemblerReady(session, command.label, verboseLog)) {
            return false
        }

        for ((index, chunk) in command.chunks.withIndex()) {
            if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
                return false
            }
            val isLastChunk = index == command.chunks.lastIndex
            if (index > 0 && isLastChunk && command.waitForResponse &&
                !waitForAssemblerReady(session, command.label, verboseLog)
            ) {
                return false
            }
            val writeDeferred = CompletableDeferred<Int>()
            var responseDeferred: CompletableDeferred<ByteArray>? = null
            var completedSuccessfully = false

            try {
                session.pendingWriteDeferred = writeDeferred
                if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
                    return false
                }
                responseDeferred = if (isLastChunk && command.waitForResponse) {
                    responseMatcher.armForResponse()
                } else {
                    null
                }
                if (verboseLog) {
                    log(">> [${command.label}] ${chunk.toHexString()}")
                }

                if (!writeChunk(gatt, char, chunk)) {
                    return false
                }

                val writeStatus = withTimeoutOrNull(DomyosBleConfig.WRITE_TIMEOUT_MS) {
                    select<Int?> {
                        writeDeferred.onAwait { it }
                        session.disconnectSignal.onAwait { null }
                    }
                }
                if (writeStatus == null) {
                    if (verboseLog) {
                        if (session.disconnectSignal.isCompleted) {
                            log("Write aborted on disconnect for [${command.label}] chunk $index")
                        } else {
                            log("Write timeout on [${command.label}] chunk $index")
                        }
                    }
                    return false
                }
                if (writeStatus != BluetoothGatt.GATT_SUCCESS) {
                    if (verboseLog) {
                        log("Write failed on [${command.label}] status=$writeStatus")
                    }
                    return false
                }

                if (responseDeferred != null) {
                    val response = withTimeoutOrNull(DomyosBleConfig.RESPONSE_TIMEOUT_MS) {
                        select<ByteArray?> {
                            responseDeferred.onAwait { it }
                            session.disconnectSignal.onAwait { null }
                        }
                    }
                    if (response == null) {
                        if (verboseLog) {
                            log("Response timeout on [${command.label}]")
                        }
                        return false
                    }
                }

                completedSuccessfully = true
            } finally {
                if (session.pendingWriteDeferred === writeDeferred) {
                    session.pendingWriteDeferred = null
                }
                if (!completedSuccessfully && responseDeferred != null && isCurrentSession(session)) {
                    responseMatcher.clearPending()
                }
            }
        }
        return true
    }

    private fun writeChunk(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        data: ByteArray
    ): Boolean {
        val writeType =
            if ((characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(characteristic, data, writeType) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                characteristic.value = data
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(characteristic)
            }
        } catch (e: SecurityException) {
            log("writeCharacteristic denied: ${e.message}")
            false
        }
    }

    private fun createGattCallback(session: GattSession): BluetoothGattCallback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (!isCurrentSession(session)) return

                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    val reason = if (status != BluetoothGatt.GATT_SUCCESS) {
                        "GATT status $status (newState=$newState)"
                    } else {
                        "Disconnected by device"
                    }
                    log("GATT disconnected (session #${session.generation}): $reason")
                    val failureCode = if (status != BluetoothGatt.GATT_SUCCESS) status else GATT_DISCONNECTED_EARLY
                    session.disconnectReason = reason
                    session.connectDeferred.complete(failureCode)
                    session.servicesDeferred.complete(failureCode)
                    session.pendingWriteDeferred?.complete(GATT_DISCONNECTED_EARLY)
                    session.pendingDescriptorDeferred?.complete(GATT_DISCONNECTED_EARLY)
                    session.disconnectSignal.complete(reason)
                    return
                }

                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    log("GATT connected (session #${session.generation})")
                    session.connectDeferred.complete(BluetoothGatt.GATT_SUCCESS)
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (!isCurrentSession(session)) return
                session.servicesDeferred.complete(status)
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                if (!isCurrentSession(session)) return
                if (descriptor.uuid == DomyosProtocol.CCCD_UUID) {
                    session.pendingDescriptorDeferred?.complete(status)
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (!isCurrentSession(session)) return
                if (characteristic.uuid == DomyosProtocol.WRITE_CHAR_UUID) {
                    session.pendingWriteDeferred?.complete(status)
                }
            }

            @Deprecated("Used on Android 12 and below")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    if (characteristic.uuid != DomyosProtocol.NOTIFY_CHAR_UUID) return
                    @Suppress("DEPRECATION")
                    val value = characteristic.value ?: return
                    handleNotification(value, session)
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                if (characteristic.uuid != DomyosProtocol.NOTIFY_CHAR_UUID) return
                handleNotification(value, session)
            }
        }

    private fun handleNotification(rawValue: ByteArray, session: GattSession) {
        if (!isCurrentSession(session)) return
        val copy = rawValue.copyOf()
        val fullPacket = synchronized(assemblerLock) {
            packetAssembler.onNotification(copy)
        }

        if (fullPacket != null) {
            val parsed = DomyosProtocol.parseTelemetry(fullPacket)
            if (parsed != null) {
                session.hasValidTelemetry.set(true)
                _telemetry.value = parsed
            } else {
                log("<< (${fullPacket.size}B) ${fullPacket.toHexString()}")
            }
        }

        responseMatcher.onNotificationChunk(copy, fullPacket)
    }

    private suspend fun delayOrDisconnect(millis: Long, session: GattSession): Boolean {
        if (session.disconnectSignal.isCompleted) return true
        return withTimeoutOrNull(millis) {
            session.disconnectSignal.await()
            true
        } ?: false
    }

    private fun closeSession(session: GattSession) {
        val gattToClose = synchronized(stateLock) {
            if (activeSession === session) {
                activeSession = null
            }
            session.takeAndClearGatt()
        }
        session.cancelPending()
        if (sessionGeneration.get() == session.generation) {
            synchronized(assemblerLock) {
                packetAssembler.reset()
            }
            responseMatcher.clearPending()
        }
        if (gattToClose != null) {
            safeCloseGatt(gattToClose)
        }
    }

    private fun safeCloseGatt(gatt: BluetoothGatt) {
        try {
            gatt.disconnect()
        } catch (_: Exception) {
        }
        try {
            gatt.close()
        } catch (_: Exception) {
        }
    }

    private suspend fun waitForAssemblerReady(
        session: GattSession,
        commandLabel: String,
        verboseLog: Boolean
    ): Boolean {
        var waitedMs = 0L
        while (waitedMs < INCOMPLETE_FRAME_WAIT_TIMEOUT_MS) {
            if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
                return false
            }
            val incomplete = synchronized(assemblerLock) {
                packetAssembler.hasIncompletePacket
            }
            if (!incomplete) {
                return true
            }
            if (delayOrDisconnect(INCOMPLETE_FRAME_POLL_STEP_MS, session)) {
                return false
            }
            waitedMs += INCOMPLETE_FRAME_POLL_STEP_MS
        }

        if (shouldAbort(session.generation) || session.disconnectSignal.isCompleted) {
            return false
        }
        val stillIncomplete = synchronized(assemblerLock) {
            if (packetAssembler.hasIncompletePacket) {
                packetAssembler.reset()
                true
            } else {
                false
            }
        }
        if (stillIncomplete && verboseLog) {
            log("Cleared stale incomplete BLE frame before [$commandLabel]")
        }
        return true
    }

    private fun setStateIfCurrent(generation: Long, state: ConnectionState): Boolean =
        synchronized(stateLock) {
            if (shouldAbort(generation)) {
                false
            } else {
                _connectionState.value = state
                true
            }
        }

    private fun shouldAbort(generation: Long): Boolean =
        closed || userDisconnected || sessionGeneration.get() != generation

    private fun isCurrentSession(session: GattSession): Boolean =
        !closed &&
            !userDisconnected &&
            sessionGeneration.get() == session.generation &&
            activeSession === session

    private fun formatGattStatusError(prefix: String, status: Int): String =
        if (status == GATT_DISCONNECTED_EARLY) {
            "$prefix (disconnected early)"
        } else {
            "$prefix (status $status)"
        }

    private fun log(message: String) {
        val entry = synchronized(logLock) {
            "${timeFormat.format(Date())}  $message"
        }
        _debugLogs.update { logs ->
            (logs + entry).takeLast(DomyosBleConfig.DEBUG_LOG_LIMIT)
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val active = synchronized(stateLock) {
                !closed && _connectionState.value is ConnectionState.Scanning
            }
            if (!active) return

            val device = result.device ?: return
            val name = try {
                result.scanRecord?.deviceName ?: device.name
            } catch (_: SecurityException) {
                result.scanRecord?.deviceName
            }
            if (!DomyosProtocol.isDomyosBikeName(name)) return

            val safeName = name ?: return
            val address = device.address ?: return
            val stillActive = synchronized(stateLock) {
                !closed && _connectionState.value is ConnectionState.Scanning
            }
            if (!stillActive) return

            scannedDeviceCache[address] = device
            val bike = ScannedBike(
                name = safeName,
                address = address,
                rssi = result.rssi
            )
            _scannedDevices.update { current ->
                val existingIdx = current.indexOfFirst { it.address == address }
                if (existingIdx >= 0) {
                    current.toMutableList().apply { this[existingIdx] = bike }
                } else {
                    log("Found: $safeName ($address, RSSI ${bike.rssi})")
                    current + bike
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            val shouldReport = synchronized(stateLock) {
                if (closed || _connectionState.value !is ConnectionState.Scanning) {
                    false
                } else {
                    _connectionState.value = ConnectionState.Error("BLE scan failed (code $errorCode)")
                    true
                }
            }
            if (!shouldReport) return
            log("BLE scan failed: code $errorCode")
            stopScanInternal()
        }
    }

    private class GattSession(
        val generation: Long
    ) {
        private val gattLock = Any()
        private var gattRef: BluetoothGatt? = null

        var gatt: BluetoothGatt?
            get() = synchronized(gattLock) { gattRef }
            set(value) = synchronized(gattLock) { gattRef = value }

        @Volatile
        var writeCharacteristic: BluetoothGattCharacteristic? = null

        @Volatile
        var notifyCharacteristic: BluetoothGattCharacteristic? = null

        @Volatile
        var pendingWriteDeferred: CompletableDeferred<Int>? = null

        @Volatile
        var pendingDescriptorDeferred: CompletableDeferred<Int>? = null

        @Volatile
        var disconnectReason: String? = null

        val connectDeferred = CompletableDeferred<Int>()
        val servicesDeferred = CompletableDeferred<Int>()
        val disconnectSignal = CompletableDeferred<String>()
        val hasValidTelemetry = AtomicBoolean(false)

        fun takeAndClearGatt(): BluetoothGatt? = synchronized(gattLock) {
            gattRef.also {
                gattRef = null
                writeCharacteristic = null
                notifyCharacteristic = null
            }
        }

        fun disconnectReasonOrDefault(fallback: String): String =
            disconnectReason ?: fallback

        fun cancelPending() {
            connectDeferred.cancel()
            servicesDeferred.cancel()
            disconnectSignal.cancel()
            pendingWriteDeferred?.cancel()
            pendingWriteDeferred = null
            pendingDescriptorDeferred?.cancel()
            pendingDescriptorDeferred = null
        }
    }

    private sealed interface AttemptResult {
        data object Cancelled : AttemptResult
        data class Failed(val reason: String) : AttemptResult
        data class UnexpectedDisconnect(val reason: String) : AttemptResult
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val SERVICE_DISCOVERY_TIMEOUT_MS = 10_000L
        private const val DESCRIPTOR_WRITE_TIMEOUT_MS = 2_000L
        private const val DISPLAY_UPDATE_TICK_INTERVAL = 4
        private const val MAX_INCOMPLETE_FRAME_TICKS = 3
        private const val INCOMPLETE_FRAME_WAIT_TIMEOUT_MS = 200L
        private const val INCOMPLETE_FRAME_POLL_STEP_MS = 20L
        private const val INIT_CONSOLE_START_LABEL = "initConsoleStart"
        private const val GATT_DISCONNECTED_EARLY = -1
    }
}
