package com.domex.bike.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.domex.bike.ble.BikeTransportType
import com.domex.bike.ble.ConnectionState
import com.domex.bike.ble.ScannedBike
import com.domex.bike.prefs.AutoDisconnectTimeout
import com.domex.bike.prefs.LastBike
import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.ThemeMode
import com.domex.bike.prefs.UnitSystem
import com.domex.bike.prefs.UserPreferences
import com.domex.bike.prefs.UserPreferencesRepository
import com.domex.bike.protocol.ConsoleButton
import com.domex.bike.session.RideSessionManager
import com.domex.bike.session.RideSessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface RideServiceActions {
    fun startBleConnect(bike: ScannedBike)
    fun startBleReconnect(name: String, address: String)
    fun startDemo()
    fun disconnect()
}

sealed interface RetryAction {
    data object Scan : RetryAction
    data class ConnectBike(val bike: ScannedBike) : RetryAction
    data object ReconnectLastBike : RetryAction
    data object ConnectDemo : RetryAction
}

data class MainUiState(
    val session: RideSessionState = RideSessionState(),
    val preferences: UserPreferences = UserPreferences(),
    val showSettings: Boolean = false,
    val demoPedaling: Boolean = true
)

class RideViewModel(
    private val sessionManager: RideSessionManager,
    private val preferencesRepository: UserPreferencesRepository,
    private val serviceActions: RideServiceActions
) : ViewModel() {

    private val _showSettings = MutableStateFlow(false)
    private val _demoPedaling = MutableStateFlow(true)
    private val _lastRetryAction = MutableStateFlow<RetryAction?>(null)
    private val primaryStatMutex = Mutex()

    val uiState: StateFlow<MainUiState> = combine(
        sessionManager.state,
        preferencesRepository.preferences,
        _showSettings,
        _demoPedaling
    ) { session, preferences, showSettings, demoPedaling ->
        MainUiState(
            session = session,
            preferences = preferences,
            showSettings = showSettings,
            demoPedaling = demoPedaling
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = MainUiState()
    )

    init {
        viewModelScope.launch {
            sessionManager.state
                .map { it.transportType to it.connectionState }
                .distinctUntilChanged()
                .collect { (transportType, connectionState) ->
                    if (transportType == BikeTransportType.BLE &&
                        connectionState is ConnectionState.Connected
                    ) {
                        preferencesRepository.setLastBike(
                            LastBike(
                                name = connectionState.deviceName,
                                address = connectionState.address
                            )
                        )
                    }
                }
        }
    }

    fun cyclePrimaryStat() {
        viewModelScope.launch {
            primaryStatMutex.withLock {
                val current = preferencesRepository.preferences.first().primaryStat
                preferencesRepository.setPrimaryStat(current.next())
            }
        }
    }

    fun setPrimaryStat(stat: PrimaryStat) {
        viewModelScope.launch {
            primaryStatMutex.withLock {
                preferencesRepository.setPrimaryStat(stat)
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun setUnitSystem(unitSystem: UnitSystem) {
        viewModelScope.launch {
            preferencesRepository.setUnitSystem(unitSystem)
        }
    }

    fun setAutoDisconnectTimeout(timeout: AutoDisconnectTimeout) {
        viewModelScope.launch {
            preferencesRepository.setAutoDisconnectTimeout(timeout)
        }
    }

    fun startScan() {
        _lastRetryAction.value = RetryAction.Scan
        sessionManager.startScan()
    }

    fun stopScan() {
        sessionManager.stopScan()
    }

    fun connectBle(bike: ScannedBike) {
        _lastRetryAction.value = RetryAction.ConnectBike(bike)
        serviceActions.startBleConnect(bike)
    }

    fun reconnectLastBike() {
        val lastBike = uiState.value.preferences.lastBike ?: return
        _lastRetryAction.value = RetryAction.ReconnectLastBike
        serviceActions.startBleReconnect(lastBike.name, lastBike.address)
    }

    fun connectDemo() {
        _lastRetryAction.value = RetryAction.ConnectDemo
        _demoPedaling.value = true
        serviceActions.startDemo()
    }

    fun resolveRetryAction(): RetryAction {
        return _lastRetryAction.value ?: if (uiState.value.preferences.lastBike != null) {
            RetryAction.ReconnectLastBike
        } else {
            RetryAction.Scan
        }
    }

    fun retryLastAction() {
        when (val action = resolveRetryAction()) {
            RetryAction.Scan -> startScan()
            is RetryAction.ConnectBike -> connectBle(action.bike)
            RetryAction.ReconnectLastBike -> reconnectLastBike()
            RetryAction.ConnectDemo -> connectDemo()
        }
    }

    fun disconnect() {
        serviceActions.disconnect()
    }

    fun stepResistance(delta: Int) {
        sessionManager.stepResistance(delta)
    }

    fun setResistance(level: Int) {
        sessionManager.setResistance(level)
    }

    fun togglePause() {
        sessionManager.togglePause()
    }

    fun resetSession() {
        sessionManager.resetSession()
    }

    fun dismissDisconnectNotice() {
        sessionManager.dismissDisconnectNotice()
    }

    fun openSettings() {
        _showSettings.value = true
    }

    fun closeSettings() {
        _showSettings.value = false
    }

    fun clearLogs() {
        sessionManager.clearLogs()
    }

    fun setDemoPedaling(pedaling: Boolean) {
        _demoPedaling.value = pedaling
        sessionManager.activeSimulatedClient?.setPedaling(pedaling)
    }

    fun emitDemoConsoleButton(button: ConsoleButton) {
        sessionManager.activeSimulatedClient?.emitConsoleButton(button)
    }

    fun simulateDemoDrop() {
        sessionManager.activeSimulatedClient?.simulateTemporaryDrop()
    }

    companion object {
        fun factory(
            sessionManager: RideSessionManager,
            preferencesRepository: UserPreferencesRepository,
            serviceActions: RideServiceActions
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(RideViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return RideViewModel(
                    sessionManager = sessionManager,
                    preferencesRepository = preferencesRepository,
                    serviceActions = serviceActions
                ) as T
            }
        }
    }
}
