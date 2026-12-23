package com.domex.bike

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.domex.bike.ble.ConnectionState
import com.domex.bike.ble.ScannedBike
import com.domex.bike.prefs.AutoDisconnectTimeout
import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.ThemeMode
import com.domex.bike.prefs.UnitSystem
import com.domex.bike.protocol.ConsoleButton
import com.domex.bike.session.RideSessionService
import com.domex.bike.ui.MainUiState
import com.domex.bike.ui.RetryAction
import com.domex.bike.ui.RideServiceActions
import com.domex.bike.ui.RideViewModel
import com.domex.bike.ui.components.PermissionHelper
import com.domex.bike.ui.connect.ConnectScreen
import com.domex.bike.ui.ride.RideLayoutMode
import com.domex.bike.ui.ride.RideScreen
import com.domex.bike.ui.ride.resolveRideLayoutMode
import com.domex.bike.ui.settings.SettingsScreen
import com.domex.bike.ui.theme.DomexBikeTheme
import com.domex.bike.ui.workout.WorkoutPickerScreen
import com.domex.bike.ui.workout.WorkoutSummaryDialog
import com.domex.bike.workout.WorkoutPlan

class MainActivity : AppCompatActivity() {

    private lateinit var rideViewModel: RideViewModel
    private var hasBlePermissionsState = mutableStateOf(false)
    private var pendingBleAction: PendingAction? = null
    private var pendingNotificationAction: PendingAction? = null

    private val blePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.isNotEmpty() && results.values.all { it }
        hasBlePermissionsState.value = PermissionHelper.hasBlePermissions(this)
        val action = pendingBleAction
        pendingBleAction = null
        if (granted && hasBlePermissionsState.value && action != null) {
            runPendingAction(action)
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        val action = pendingNotificationAction
        pendingNotificationAction = null
        if (action != null) {
            dispatchPendingAction(action)
        }
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        pendingBleAction = restorePendingAction(savedInstanceState, KEY_PREFIX_PENDING_BLE)
        pendingNotificationAction = restorePendingAction(savedInstanceState, KEY_PREFIX_PENDING_NOTIF)
        hasBlePermissionsState.value = PermissionHelper.hasBlePermissions(this)

        val container = (application as DomexBikeApplication).container
        val serviceActions = AndroidRideServiceActions(applicationContext)
        rideViewModel = ViewModelProvider(
            this,
            RideViewModel.factory(
                sessionManager = container.sessionManager,
                preferencesRepository = container.preferencesRepository,
                serviceActions = serviceActions
            )
        )[RideViewModel::class.java]

        setContent {
            val viewModel = rideViewModel
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val windowSizeClass = calculateWindowSizeClass(this)
            val hasBlePermissions by hasBlePermissionsState

            KeepScreenOnEffect(
                connectionState = uiState.session.connectionState,
                onResume = {
                    hasBlePermissionsState.value = PermissionHelper.hasBlePermissions(this)
                }
            )

            DomexBikeTheme(themeMode = uiState.preferences.themeMode) {
                DomexBikeShell(
                    uiState = uiState,
                    windowSizeClass = windowSizeClass,
                    hasBlePermissions = hasBlePermissions,
                    onRequestBlePermissions = { runPendingAction(PendingAction.RequestBleOnly) },
                    onStartScan = { runPendingAction(PendingAction.Scan) },
                    onStopScan = viewModel::stopScan,
                    onConnectBike = { bike -> runPendingAction(PendingAction.ConnectBike(bike)) },
                    onReconnectLastBike = { runPendingAction(PendingAction.ReconnectLastBike) },
                    onConnectDemo = { runPendingAction(PendingAction.ConnectDemo) },
                    onRetry = {
                        when (val action = viewModel.resolveRetryAction()) {
                            RetryAction.Scan -> runPendingAction(PendingAction.Scan)
                            is RetryAction.ConnectBike -> runPendingAction(PendingAction.ConnectBike(action.bike))
                            RetryAction.ReconnectLastBike -> runPendingAction(PendingAction.ReconnectLastBike)
                            RetryAction.ConnectDemo -> runPendingAction(PendingAction.ConnectDemo)
                        }
                    },
                    onCancelConnect = viewModel::disconnect,
                    onDisconnect = viewModel::disconnect,
                    onStepResistance = viewModel::stepResistance,
                    onSetResistance = viewModel::setResistance,
                    onCyclePrimaryStat = viewModel::cyclePrimaryStat,
                    onTogglePause = viewModel::togglePause,
                    onResetSession = viewModel::resetSession,
                    onOpenSettings = viewModel::openSettings,
                    onCloseSettings = viewModel::closeSettings,
                    onOpenWorkoutPicker = viewModel::openWorkoutPicker,
                    onCloseWorkoutPicker = viewModel::closeWorkoutPicker,
                    onStartWorkout = viewModel::startWorkout,
                    onEndWorkout = viewModel::endWorkout,
                    onDismissWorkoutSummary = viewModel::dismissWorkoutSummary,
                    onSelectTheme = viewModel::setThemeMode,
                    onSelectUnitSystem = viewModel::setUnitSystem,
                    onSelectPrimaryStat = viewModel::setPrimaryStat,
                    onSelectAutoDisconnectTimeout = viewModel::setAutoDisconnectTimeout,
                    onSetWorkoutSoundCuesEnabled = viewModel::setWorkoutSoundCuesEnabled,
                    onSetWorkoutVibrationCuesEnabled = viewModel::setWorkoutVibrationCuesEnabled,
                    onDismissDisconnectNotice = viewModel::dismissDisconnectNotice,
                    onClearLogs = viewModel::clearLogs,
                    onSetDemoPedaling = viewModel::setDemoPedaling,
                    onEmitDemoConsoleButton = viewModel::emitDemoConsoleButton,
                    onSimulateDemoDrop = viewModel::simulateDemoDrop
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        savePendingAction(outState, KEY_PREFIX_PENDING_BLE, pendingBleAction)
        savePendingAction(outState, KEY_PREFIX_PENDING_NOTIF, pendingNotificationAction)
    }

    private fun runPendingAction(action: PendingAction) {
        if (action.requiresBlePermission() && !PermissionHelper.hasBlePermissions(this)) {
            pendingBleAction = action
            blePermissionLauncher.launch(PermissionHelper.requiredBlePermissions())
            return
        }
        if (action.requiresBlePermission()) {
            hasBlePermissionsState.value = true
        }
        if (action.requiresOptionalNotificationPermission()) {
            val permission = PermissionHelper.notificationPermissionIfNeeded()
            if (permission != null &&
                !PermissionHelper.hasNotificationPermission(this) &&
                !hasRequestedNotificationPermission()
            ) {
                markNotificationPermissionRequested()
                pendingNotificationAction = action
                notificationPermissionLauncher.launch(permission)
                return
            }
        }
        dispatchPendingAction(action)
    }

    private fun dispatchPendingAction(action: PendingAction) {
        when (action) {
            PendingAction.RequestBleOnly -> Unit
            PendingAction.Scan -> rideViewModel.startScan()
            is PendingAction.ConnectBike -> rideViewModel.connectBle(action.bike)
            PendingAction.ReconnectLastBike -> rideViewModel.reconnectLastBike()
            PendingAction.ConnectDemo -> rideViewModel.connectDemo()
        }
    }

    private fun savePendingAction(outState: Bundle, prefix: String, action: PendingAction?) {
        if (action == null) return
        when (action) {
            PendingAction.RequestBleOnly -> {
                outState.putString("${prefix}_type", ACTION_TYPE_REQUEST_BLE_ONLY)
            }
            PendingAction.Scan -> {
                outState.putString("${prefix}_type", ACTION_TYPE_SCAN)
            }
            is PendingAction.ConnectBike -> {
                outState.putString("${prefix}_type", ACTION_TYPE_CONNECT_BIKE)
                outState.putString("${prefix}_name", action.bike.name)
                outState.putString("${prefix}_address", action.bike.address)
                outState.putInt("${prefix}_rssi", action.bike.rssi)
            }
            PendingAction.ReconnectLastBike -> {
                outState.putString("${prefix}_type", ACTION_TYPE_RECONNECT_LAST_BIKE)
            }
            PendingAction.ConnectDemo -> {
                outState.putString("${prefix}_type", ACTION_TYPE_CONNECT_DEMO)
            }
        }
    }

    private fun restorePendingAction(savedInstanceState: Bundle?, prefix: String): PendingAction? {
        savedInstanceState ?: return null
        return when (savedInstanceState.getString("${prefix}_type")) {
            ACTION_TYPE_REQUEST_BLE_ONLY -> PendingAction.RequestBleOnly
            ACTION_TYPE_SCAN -> PendingAction.Scan
            ACTION_TYPE_CONNECT_BIKE -> {
                val name = savedInstanceState.getString("${prefix}_name") ?: return null
                val address = savedInstanceState.getString("${prefix}_address") ?: return null
                if (name.isBlank() || address.isBlank()) return null
                val rssi = savedInstanceState.getInt("${prefix}_rssi", 0)
                PendingAction.ConnectBike(ScannedBike(name = name, address = address, rssi = rssi))
            }
            ACTION_TYPE_RECONNECT_LAST_BIKE -> PendingAction.ReconnectLastBike
            ACTION_TYPE_CONNECT_DEMO -> PendingAction.ConnectDemo
            else -> null
        }
    }

    private fun hasRequestedNotificationPermission(): Boolean {
        return getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, false)
    }

    private fun markNotificationPermissionRequested() {
        getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, true)
            .apply()
    }

    @Composable
    private fun KeepScreenOnEffect(
        connectionState: ConnectionState,
        onResume: () -> Unit
    ) {
        val lifecycleOwner = LocalLifecycleOwner.current
        var isForegrounded by remember {
            mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }

        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> isForegrounded = true
                    Lifecycle.Event.ON_RESUME -> {
                        isForegrounded = true
                        onResume()
                    }
                    Lifecycle.Event.ON_STOP -> isForegrounded = false
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        val shouldKeepScreenOn = isForegrounded && (
            connectionState is ConnectionState.Connected ||
                connectionState is ConnectionState.Reconnecting
            )

        DisposableEffect(shouldKeepScreenOn) {
            if (shouldKeepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onDispose {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    private sealed interface PendingAction {
        data object RequestBleOnly : PendingAction
        data object Scan : PendingAction
        data class ConnectBike(val bike: ScannedBike) : PendingAction
        data object ReconnectLastBike : PendingAction
        data object ConnectDemo : PendingAction

        fun requiresBlePermission(): Boolean = when (this) {
            RequestBleOnly, Scan, is ConnectBike, ReconnectLastBike -> true
            ConnectDemo -> false
        }

        fun requiresOptionalNotificationPermission(): Boolean = when (this) {
            is ConnectBike, ReconnectLastBike, ConnectDemo -> true
            RequestBleOnly, Scan -> false
        }
    }

    private companion object {
        const val PREFS_UI = "domex_ui_prefs"
        const val KEY_NOTIFICATION_PERMISSION_REQUESTED = "notification_permission_requested"
        const val KEY_PREFIX_PENDING_BLE = "pending_ble"
        const val KEY_PREFIX_PENDING_NOTIF = "pending_notif"
        const val ACTION_TYPE_REQUEST_BLE_ONLY = "REQUEST_BLE_ONLY"
        const val ACTION_TYPE_SCAN = "SCAN"
        const val ACTION_TYPE_CONNECT_BIKE = "CONNECT_BIKE"
        const val ACTION_TYPE_RECONNECT_LAST_BIKE = "RECONNECT_LAST_BIKE"
        const val ACTION_TYPE_CONNECT_DEMO = "CONNECT_DEMO"
    }
}

private class AndroidRideServiceActions(
    private val appContext: Context
) : RideServiceActions {
    override fun startBleConnect(bike: ScannedBike) {
        RideSessionService.startBleConnect(appContext, bike)
    }

    override fun startBleReconnect(name: String, address: String) {
        RideSessionService.startBleReconnect(appContext, name, address)
    }

    override fun startDemo() {
        RideSessionService.startDemo(appContext)
    }

    override fun disconnect() {
        RideSessionService.disconnect(appContext)
    }
}

@Composable
private fun DomexBikeShell(
    uiState: MainUiState,
    windowSizeClass: WindowSizeClass,
    hasBlePermissions: Boolean,
    onRequestBlePermissions: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnectBike: (ScannedBike) -> Unit,
    onReconnectLastBike: () -> Unit,
    onConnectDemo: () -> Unit,
    onRetry: () -> Unit,
    onCancelConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onStepResistance: (Int) -> Unit,
    onSetResistance: (Int) -> Unit,
    onCyclePrimaryStat: () -> Unit,
    onTogglePause: () -> Unit,
    onResetSession: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseSettings: () -> Unit,
    onOpenWorkoutPicker: () -> Unit,
    onCloseWorkoutPicker: () -> Unit,
    onStartWorkout: (WorkoutPlan) -> Unit,
    onEndWorkout: () -> Unit,
    onDismissWorkoutSummary: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectUnitSystem: (UnitSystem) -> Unit,
    onSelectPrimaryStat: (PrimaryStat) -> Unit,
    onSelectAutoDisconnectTimeout: (AutoDisconnectTimeout) -> Unit,
    onSetWorkoutSoundCuesEnabled: (Boolean) -> Unit,
    onSetWorkoutVibrationCuesEnabled: (Boolean) -> Unit,
    onDismissDisconnectNotice: () -> Unit,
    onClearLogs: () -> Unit,
    onSetDemoPedaling: (Boolean) -> Unit,
    onEmitDemoConsoleButton: (ConsoleButton) -> Unit,
    onSimulateDemoDrop: () -> Unit
) {
    var ridePage by rememberSaveable { mutableIntStateOf(0) }
    var showResetDialog by rememberSaveable { mutableStateOf(false) }

    val connectionState = uiState.session.connectionState
    val isInRide = connectionState is ConnectionState.Connected ||
        connectionState is ConnectionState.Reconnecting
    val layoutMode = resolveRideLayoutMode(
        widthSizeClass = windowSizeClass.widthSizeClass,
        heightSizeClass = windowSizeClass.heightSizeClass
    )
    LaunchedEffect(isInRide) {
        if (!isInRide) {
            ridePage = 0
            showResetDialog = false
        }
    }

    if (uiState.showSettings) {
        SettingsScreen(
            uiState = uiState,
            onClose = onCloseSettings,
            onSelectTheme = onSelectTheme,
            onSelectUnitSystem = onSelectUnitSystem,
            onSelectPrimaryStat = onSelectPrimaryStat,
            onSelectAutoDisconnectTimeout = onSelectAutoDisconnectTimeout,
            onSetWorkoutSoundCuesEnabled = onSetWorkoutSoundCuesEnabled,
            onSetWorkoutVibrationCuesEnabled = onSetWorkoutVibrationCuesEnabled,
            onClearLogs = onClearLogs,
            onSetDemoPedaling = onSetDemoPedaling,
            onEmitDemoConsoleButton = onEmitDemoConsoleButton,
            onSimulateDemoDrop = onSimulateDemoDrop
        )
        return
    }

    if (uiState.showWorkoutPicker && isInRide) {
        WorkoutPickerScreen(
            isTablet = layoutMode == RideLayoutMode.TABLET,
            controlsEnabled = connectionState is ConnectionState.Connected,
            activeWorkout = uiState.session.activeWorkout,
            onClose = onCloseWorkoutPicker,
            onStartWorkout = onStartWorkout
        )
        return
    }

    if (isInRide) {
        RideScreen(
            uiState = uiState,
            layoutMode = layoutMode,
            ridePage = ridePage,
            onRidePageChange = { ridePage = it },
            showResetDialog = showResetDialog,
            onShowResetDialogChange = { showResetDialog = it },
            onStepResistance = onStepResistance,
            onSetResistance = onSetResistance,
            onCyclePrimaryStat = onCyclePrimaryStat,
            onTogglePause = onTogglePause,
            onResetSession = onResetSession,
            onOpenSettings = onOpenSettings,
            onOpenWorkoutPicker = onOpenWorkoutPicker,
            onEndWorkout = onEndWorkout,
            onDisconnect = onDisconnect
        )
    } else {
        ConnectScreen(
            uiState = uiState,
            hasBlePermissions = hasBlePermissions,
            onRequestBlePermissions = onRequestBlePermissions,
            onStartScan = onStartScan,
            onStopScan = onStopScan,
            onConnectBike = onConnectBike,
            onReconnectLastBike = onReconnectLastBike,
            onConnectDemo = onConnectDemo,
            onCancelConnect = onCancelConnect,
            onRetry = onRetry,
            onDismissDisconnectNotice = onDismissDisconnectNotice,
            onOpenSettings = onOpenSettings
        )
    }

    val completedSummary = uiState.session.completedWorkoutSummary
    if (completedSummary != null) {
        WorkoutSummaryDialog(
            summary = completedSummary,
            unitSystem = uiState.preferences.unitSystem,
            onNewWorkout = {
                onDismissWorkoutSummary()
                onOpenWorkoutPicker()
            },
            onDismiss = onDismissWorkoutSummary
        )
    }
}
