package com.domex.bike

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.domex.bike.ble.ConnectionState
import com.domex.bike.ble.ScannedBike
import com.domex.bike.prefs.AppLanguage
import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.ThemeMode
import com.domex.bike.prefs.UnitSystem
import com.domex.bike.protocol.ConsoleButton
import com.domex.bike.session.RideSessionService
import com.domex.bike.ui.MainUiState
import com.domex.bike.ui.RideServiceActions
import com.domex.bike.ui.RideViewModel
import com.domex.bike.ui.components.PermissionHelper
import com.domex.bike.ui.connect.ConnectScreen
import com.domex.bike.ui.ride.RideScreen
import com.domex.bike.ui.ride.resolveRideLayoutMode
import com.domex.bike.ui.settings.SettingsScreen
import com.domex.bike.ui.theme.DomexBikeTheme

class MainActivity : AppCompatActivity() {

    private var hasBlePermissionsState = mutableStateOf(false)
    private var pendingBleAction: (() -> Unit)? = null
    private var pendingNotificationAction: (() -> Unit)? = null

    private val blePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.isNotEmpty() && results.values.all { it }
        hasBlePermissionsState.value = PermissionHelper.hasBlePermissions(this)
        val action = pendingBleAction
        pendingBleAction = null
        if (granted && hasBlePermissionsState.value) {
            action?.invoke()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        val action = pendingNotificationAction
        pendingNotificationAction = null
        action?.invoke()
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        hasBlePermissionsState.value = PermissionHelper.hasBlePermissions(this)

        val container = (application as DomexBikeApplication).container
        val serviceActions = AndroidRideServiceActions(applicationContext)

        setContent {
            val viewModel: RideViewModel = viewModel(
                factory = RideViewModel.factory(
                    sessionManager = container.sessionManager,
                    preferencesRepository = container.preferencesRepository,
                    serviceActions = serviceActions
                )
            )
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
                    onRequestBlePermissions = { runWithBlePermissions {} },
                    onStartScan = {
                        runWithBlePermissions { viewModel.startScan() }
                    },
                    onStopScan = viewModel::stopScan,
                    onConnectBike = { bike ->
                        runWithBlePermissions {
                            runWithOptionalNotificationPermission {
                                viewModel.connectBle(bike)
                            }
                        }
                    },
                    onReconnectLastBike = {
                        runWithBlePermissions {
                            runWithOptionalNotificationPermission {
                                viewModel.reconnectLastBike()
                            }
                        }
                    },
                    onConnectDemo = {
                        runWithOptionalNotificationPermission {
                            viewModel.connectDemo()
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
                    onSelectTheme = viewModel::setThemeMode,
                    onSelectLanguage = { language ->
                        viewModel.setLanguage(language)
                        AppCompatDelegate.setApplicationLocales(
                            LocaleListCompat.forLanguageTags(language.tag)
                        )
                    },
                    onSelectUnitSystem = viewModel::setUnitSystem,
                    onSelectPrimaryStat = viewModel::setPrimaryStat,
                    onClearLogs = viewModel::clearLogs,
                    onSetDemoPedaling = viewModel::setDemoPedaling,
                    onEmitDemoConsoleButton = viewModel::emitDemoConsoleButton,
                    onSimulateDemoDrop = viewModel::simulateDemoDrop
                )
            }
        }
    }

    private fun runWithBlePermissions(action: () -> Unit) {
        if (PermissionHelper.hasBlePermissions(this)) {
            hasBlePermissionsState.value = true
            action()
        } else {
            pendingBleAction = action
            blePermissionLauncher.launch(PermissionHelper.requiredBlePermissions())
        }
    }

    private fun runWithOptionalNotificationPermission(action: () -> Unit) {
        val permission = PermissionHelper.notificationPermissionIfNeeded()
        if (permission == null ||
            PermissionHelper.hasNotificationPermission(this) ||
            hasRequestedNotificationPermission()
        ) {
            action()
            return
        }
        markNotificationPermissionRequested()
        pendingNotificationAction = action
        notificationPermissionLauncher.launch(permission)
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

    private companion object {
        const val PREFS_UI = "domex_ui_prefs"
        const val KEY_NOTIFICATION_PERMISSION_REQUESTED = "notification_permission_requested"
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
    onCancelConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onStepResistance: (Int) -> Unit,
    onSetResistance: (Int) -> Unit,
    onCyclePrimaryStat: () -> Unit,
    onTogglePause: () -> Unit,
    onResetSession: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseSettings: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectUnitSystem: (UnitSystem) -> Unit,
    onSelectPrimaryStat: (PrimaryStat) -> Unit,
    onClearLogs: () -> Unit,
    onSetDemoPedaling: (Boolean) -> Unit,
    onEmitDemoConsoleButton: (ConsoleButton) -> Unit,
    onSimulateDemoDrop: () -> Unit
) {
    if (uiState.showSettings) {
        SettingsScreen(
            uiState = uiState,
            onClose = onCloseSettings,
            onSelectTheme = onSelectTheme,
            onSelectLanguage = onSelectLanguage,
            onSelectUnitSystem = onSelectUnitSystem,
            onSelectPrimaryStat = onSelectPrimaryStat,
            onClearLogs = onClearLogs,
            onSetDemoPedaling = onSetDemoPedaling,
            onEmitDemoConsoleButton = onEmitDemoConsoleButton,
            onSimulateDemoDrop = onSimulateDemoDrop
        )
        return
    }

    val connectionState = uiState.session.connectionState
    if (connectionState is ConnectionState.Connected ||
        connectionState is ConnectionState.Reconnecting
    ) {
        RideScreen(
            uiState = uiState,
            layoutMode = resolveRideLayoutMode(
                widthSizeClass = windowSizeClass.widthSizeClass,
                heightSizeClass = windowSizeClass.heightSizeClass
            ),
            onStepResistance = onStepResistance,
            onSetResistance = onSetResistance,
            onCyclePrimaryStat = onCyclePrimaryStat,
            onTogglePause = onTogglePause,
            onResetSession = onResetSession,
            onOpenSettings = onOpenSettings,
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
            onOpenSettings = onOpenSettings
        )
    }
}
