package com.domex.bike.session

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.domex.bike.DomexBikeApplication
import com.domex.bike.ble.BikeTransportType
import com.domex.bike.ble.ConnectionState
import com.domex.bike.ble.ScannedBike
import com.domex.bike.ble.SimulatedBikeClient
import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.UnitSystem
import com.domex.bike.prefs.UserPreferences
import com.domex.bike.prefs.UserPreferencesRepository
import com.domex.bike.workout.WorkoutPresetId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class RideSessionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var sessionManager: RideSessionManager
    private lateinit var preferencesRepository: UserPreferencesRepository
    private lateinit var notificationBuilder: RideNotificationBuilder
    private lateinit var notificationManager: NotificationManagerCompat
    private lateinit var cuePlayer: WorkoutCuePlayer

    private var observerJob: Job? = null
    private var cueObserverJob: Job? = null
    private var pendingUpdateJob: Job? = null

    private var sessionStarted = false
    private var connectActionDispatched = false
    private var hasSeenActiveState = false
    private var sessionGeneration = 0L
    private var lastNotificationKey: NotificationKey? = null
    private var lastNotifyTimeMillis = 0L
    private var latestPrefs = UserPreferences()
    private var latestSnapshot: Pair<RideSessionState, UserPreferences>? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as DomexBikeApplication).container
        sessionManager = container.sessionManager
        preferencesRepository = container.preferencesRepository
        notificationBuilder = RideNotificationBuilder(this)
        notificationManager = NotificationManagerCompat.from(this)
        cuePlayer = WorkoutCuePlayer(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_BLE -> {
                val name = intent.getStringExtra(EXTRA_BIKE_NAME)
                val address = intent.getStringExtra(EXTRA_BIKE_ADDRESS)
                val rssi = intent.getIntExtra(EXTRA_BIKE_RSSI, 0)
                if (name.isNullOrBlank() || address.isNullOrBlank()) {
                    Log.w(TAG, "ACTION_START_BLE missing bike name or address")
                    if (!sessionStarted) stopForegroundAndSelf()
                    return START_NOT_STICKY
                }
                val bike = ScannedBike(name = name, address = address, rssi = rssi)
                startSession(BikeTransportType.BLE, bike.name) {
                    sessionManager.connectBle(bike)
                }
            }

            ACTION_START_BLE_ADDRESS -> {
                val name = intent.getStringExtra(EXTRA_BIKE_NAME)
                val address = intent.getStringExtra(EXTRA_BIKE_ADDRESS)
                if (name.isNullOrBlank() || address.isNullOrBlank()) {
                    Log.w(TAG, "ACTION_START_BLE_ADDRESS missing bike name or address")
                    if (!sessionStarted) stopForegroundAndSelf()
                    return START_NOT_STICKY
                }
                startSession(BikeTransportType.BLE, name) {
                    sessionManager.connectBleByAddress(name, address)
                }
            }

            ACTION_START_DEMO -> {
                startSession(BikeTransportType.SIMULATED, SimulatedBikeClient.DEMO_BIKE.name) {
                    sessionManager.connectDemo()
                }
            }

            ACTION_DISCONNECT -> {
                sessionManager.disconnect()
                stopForegroundAndSelf()
            }

            else -> {
                if (!sessionStarted) {
                    stopForegroundAndSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        observerJob?.cancel()
        observerJob = null
        cueObserverJob?.cancel()
        cueObserverJob = null
        pendingUpdateJob?.cancel()
        pendingUpdateJob = null
        if (::cuePlayer.isInitialized) {
            cuePlayer.release()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startSession(
        transportType: BikeTransportType,
        deviceName: String,
        connectAction: () -> Unit
    ) {
        val generation = ++sessionGeneration
        sessionStarted = true
        connectActionDispatched = false
        hasSeenActiveState = false
        lastNotificationKey = null
        lastNotifyTimeMillis = 0L
        latestSnapshot = null
        pendingUpdateJob?.cancel()
        pendingUpdateJob = null
        observerJob?.cancel()
        observerJob = null
        cueObserverJob?.cancel()
        cueObserverJob = null

        val placeholderState = RideSessionState(
            connectionState = ConnectionState.Connecting(deviceName),
            transportType = transportType
        )
        if (!promoteToForeground(transportType, placeholderState)) {
            sessionManager.disconnect()
            stopForegroundAndSelf()
            return
        }

        connectAction()
        connectActionDispatched = true

        if (sessionManager.state.value.connectionState is ConnectionState.Error) {
            stopForegroundAndSelf()
            return
        }

        ensureObserverStarted(generation)
        ensureCueObserverStarted(generation)
    }

    private fun promoteToForeground(
        transportType: BikeTransportType,
        initialState: RideSessionState
    ): Boolean {
        notificationBuilder.ensureChannel()
        val notification = notificationBuilder.build(initialState, latestPrefs)
        val fgsType = foregroundServiceTypeFor(transportType)
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            lastNotifyTimeMillis = SystemClock.elapsedRealtime()
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing permission to start foreground service ($transportType): ${e.message}")
            false
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Unable to promote foreground service ($transportType): ${e.message}")
            false
        }
    }

    private fun ensureObserverStarted(generation: Long) {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            combine(
                sessionManager.state,
                preferencesRepository.preferences
            ) { state, prefs -> state to prefs }
                .collect { (state, prefs) ->
                    if (generation != sessionGeneration || !sessionStarted) return@collect
                    handleStateUpdate(state, prefs, generation)
                }
        }
    }

    private fun ensureCueObserverStarted(generation: Long) {
        cueObserverJob?.cancel()
        cueObserverJob = serviceScope.launch {
            sessionManager.workoutCueEvents.collect { event ->
                if (generation != sessionGeneration || !sessionStarted) return@collect
                val prefs = latestPrefs
                cuePlayer.play(
                    event = event,
                    soundEnabled = prefs.workoutSoundCuesEnabled,
                    vibrationEnabled = prefs.workoutVibrationCuesEnabled
                )
            }
        }
    }

    private fun handleStateUpdate(
        state: RideSessionState,
        prefs: UserPreferences,
        generation: Long
    ) {
        latestPrefs = prefs
        latestSnapshot = state to prefs

        if (isActiveConnectionState(state.connectionState)) {
            hasSeenActiveState = true
        }

        val shouldStop = sessionStarted && when (state.connectionState) {
            is ConnectionState.Error -> connectActionDispatched
            ConnectionState.Disconnected -> hasSeenActiveState
            else -> false
        }
        if (shouldStop) {
            stopForegroundAndSelf()
            return
        }

        val key = NotificationKey(
            connectionState = state.connectionState,
            timerStatus = state.timerStatus,
            targetResistance = state.targetResistance,
            primaryStat = prefs.primaryStat,
            unitSystem = prefs.unitSystem,
            workoutPresetId = state.activeWorkout?.plan?.presetId,
            workoutSegmentIndex = state.activeWorkout?.currentSegmentIndex
        )
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastNotifyTimeMillis

        if (key != lastNotificationKey || elapsed >= NOTIFICATION_MIN_INTERVAL_MS) {
            pendingUpdateJob?.cancel()
            pendingUpdateJob = null
            lastNotificationKey = key
            lastNotifyTimeMillis = now
            postNotification(state, prefs)
        } else if (pendingUpdateJob?.isActive != true) {
            val remainingMs = (NOTIFICATION_MIN_INTERVAL_MS - elapsed).coerceAtLeast(1L)
            pendingUpdateJob = serviceScope.launch {
                delay(remainingMs)
                pendingUpdateJob = null
                if (!sessionStarted || generation != sessionGeneration) return@launch
                val snapshot = latestSnapshot ?: return@launch
                lastNotifyTimeMillis = SystemClock.elapsedRealtime()
                postNotification(snapshot.first, snapshot.second)
            }
        }
    }

    private fun postNotification(state: RideSessionState, prefs: UserPreferences) {
        if (!canPostNotifications()) return
        try {
            notificationManager.notify(NOTIFICATION_ID, notificationBuilder.build(state, prefs))
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to update ride notification: ${e.message}")
        }
    }

    private fun canPostNotifications(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun stopForegroundAndSelf() {
        sessionGeneration++
        sessionStarted = false
        connectActionDispatched = false
        hasSeenActiveState = false
        lastNotificationKey = null
        latestSnapshot = null
        pendingUpdateJob?.cancel()
        pendingUpdateJob = null
        observerJob?.cancel()
        observerJob = null
        cueObserverJob?.cancel()
        cueObserverJob = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun foregroundServiceTypeFor(transportType: BikeTransportType): Int {
        return when (transportType) {
            BikeTransportType.BLE -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                } else {
                    0
                }
            }

            BikeTransportType.SIMULATED -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
            }
        }
    }

    private fun isActiveConnectionState(state: ConnectionState): Boolean {
        return state is ConnectionState.Connecting ||
            state is ConnectionState.Initializing ||
            state is ConnectionState.Connected ||
            state is ConnectionState.Reconnecting
    }

    private data class NotificationKey(
        val connectionState: ConnectionState,
        val timerStatus: TimerStatus,
        val targetResistance: Int,
        val primaryStat: PrimaryStat,
        val unitSystem: UnitSystem,
        val workoutPresetId: WorkoutPresetId?,
        val workoutSegmentIndex: Int?
    )

    companion object {
        private const val TAG = "RideSessionService"
        private const val NOTIFICATION_MIN_INTERVAL_MS = 1_000L

        const val NOTIFICATION_ID = 1001

        const val ACTION_START_BLE = "com.domex.bike.action.START_BLE"
        const val ACTION_START_BLE_ADDRESS = "com.domex.bike.action.START_BLE_ADDRESS"
        const val ACTION_START_DEMO = "com.domex.bike.action.START_DEMO"
        const val ACTION_DISCONNECT = "com.domex.bike.action.DISCONNECT"

        const val EXTRA_BIKE_NAME = "com.domex.bike.extra.BIKE_NAME"
        const val EXTRA_BIKE_ADDRESS = "com.domex.bike.extra.BIKE_ADDRESS"
        const val EXTRA_BIKE_RSSI = "com.domex.bike.extra.BIKE_RSSI"

        fun startBleConnect(context: Context, bike: ScannedBike) {
            val intent = Intent(context, RideSessionService::class.java).apply {
                action = ACTION_START_BLE
                putExtra(EXTRA_BIKE_NAME, bike.name)
                putExtra(EXTRA_BIKE_ADDRESS, bike.address)
                putExtra(EXTRA_BIKE_RSSI, bike.rssi)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startBleReconnect(context: Context, name: String, address: String) {
            val intent = Intent(context, RideSessionService::class.java).apply {
                action = ACTION_START_BLE_ADDRESS
                putExtra(EXTRA_BIKE_NAME, name)
                putExtra(EXTRA_BIKE_ADDRESS, address)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startDemo(context: Context) {
            val intent = Intent(context, RideSessionService::class.java).apply {
                action = ACTION_START_DEMO
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun disconnect(context: Context) {
            val intent = Intent(context, RideSessionService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            try {
                context.startService(intent)
            } catch (_: IllegalStateException) {
                // Service is not running and background start is disallowed; nothing to disconnect.
            }
        }
    }
}
