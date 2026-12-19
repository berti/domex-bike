package com.domex.bike

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import com.domex.bike.ui.format.UnitFormatter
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
    @Suppress("UNUSED_PARAMETER") windowSizeClass: WindowSizeClass,
    hasBlePermissions: Boolean,
    onRequestBlePermissions: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnectBike: (ScannedBike) -> Unit,
    onReconnectLastBike: () -> Unit,
    onConnectDemo: () -> Unit,
    onCancelConnect: () -> Unit,
    onDisconnect: () -> Unit,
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
        // Temporary connected placeholder until Task 8 replaces this with RideScreen.
        ConnectedPlaceholderScreen(
            uiState = uiState,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectedPlaceholderScreen(
    uiState: MainUiState,
    onOpenSettings: () -> Unit,
    onDisconnect: () -> Unit
) {
    val session = uiState.session
    val units = uiState.preferences.unitSystem
    val speedUnit = stringResource(
        if (units == UnitSystem.IMPERIAL) R.string.unit_mph else R.string.unit_kmh
    )
    val connectionState = session.connectionState
    val title = when (connectionState) {
        is ConnectionState.Connected -> connectionState.deviceName
        is ConnectionState.Reconnecting -> connectionState.deviceName
        else -> stringResource(R.string.app_name)
    }
    val statusText = when (connectionState) {
        is ConnectionState.Connected -> stringResource(R.string.status_connected)
        is ConnectionState.Reconnecting -> stringResource(
            R.string.reconnecting_banner,
            connectionState.deviceName,
            connectionState.attempt,
            connectionState.maxAttempts
        )
        else -> ""
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = title, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (connectionState is ConnectionState.Reconnecting) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.action_settings)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = UnitFormatter.formatElapsed(session.elapsedSeconds),
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${stringResource(R.string.stat_cadence)}: ${session.telemetry.cadenceRpm} ${stringResource(R.string.unit_rpm)}",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "${stringResource(R.string.stat_speed)}: ${UnitFormatter.formatSpeed(session.telemetry.speedKmh, units)} $speedUnit",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    Text(
                        text = "${stringResource(R.string.label_resistance)}: ${session.targetResistance}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(text = stringResource(R.string.action_settings))
                }
                Button(
                    onClick = onDisconnect,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(text = stringResource(R.string.action_disconnect))
                }
            }
        }
    }
}
