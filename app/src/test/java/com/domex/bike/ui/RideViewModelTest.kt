package com.domex.bike.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import com.domex.bike.ble.BikeClient
import com.domex.bike.ble.BikeTransportType
import com.domex.bike.ble.ConnectionState
import com.domex.bike.ble.DisplayMetrics
import com.domex.bike.ble.ScannedBike
import com.domex.bike.ble.SimulatedBikeClient
import com.domex.bike.prefs.AutoDisconnectTimeout
import com.domex.bike.prefs.LastBike
import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.UserPreferencesRepository
import com.domex.bike.protocol.DomyosTelemetry
import com.domex.bike.session.DisconnectNotice
import com.domex.bike.session.RideSessionManager
import com.domex.bike.workout.WorkoutCatalog
import com.domex.bike.workout.WorkoutDifficulty
import com.domex.bike.workout.WorkoutPresetId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class RideViewModelTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var testDispatcher: TestDispatcher
    private lateinit var viewModelStore: ViewModelStore
    private lateinit var dataStoreScope: CoroutineScope

    @Before
    fun setUp() {
        testDispatcher = StandardTestDispatcher(TestCoroutineScheduler())
        Dispatchers.setMain(testDispatcher)
        viewModelStore = ViewModelStore()
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        runBlocking {
            dataStoreScope.coroutineContext[Job]?.cancelAndJoin()
        }
        viewModelStore.clear()
        testDispatcher.scheduler.advanceUntilIdle()
        Dispatchers.resetMain()
    }

    private fun createPreferencesRepository(): UserPreferencesRepository {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { File(tmp.newFolder(), "user_preferences.preferences_pb") }
        )
        return UserPreferencesRepository(dataStore)
    }

    private fun createViewModel(
        sessionManager: RideSessionManager,
        preferencesRepository: UserPreferencesRepository,
        serviceActions: FakeRideServiceActions
    ): RideViewModel {
        val viewModel = RideViewModel(
            sessionManager = sessionManager,
            preferencesRepository = preferencesRepository,
            serviceActions = serviceActions
        )
        viewModelStore.put("ride_vm", viewModel)
        return viewModel
    }

    private fun TestScope.awaitUntil(predicate: () -> Boolean) {
        val deadlineMillis = System.currentTimeMillis() + 5_000L
        while (true) {
            runCurrent()
            if (predicate()) return
            if (System.currentTimeMillis() > deadlineMillis) {
                throw AssertionError("Timed out waiting for condition")
            }
            Thread.sleep(5L)
        }
    }

    @Test
    fun cyclePrimaryStat_advancesAndPersistsPreference() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
        )
        val prefsRepo = createPreferencesRepository()
        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

        runCurrent()
        assertEquals(PrimaryStat.CADENCE, viewModel.uiState.value.preferences.primaryStat)

        viewModel.cyclePrimaryStat()
        viewModel.cyclePrimaryStat()

        awaitUntil { viewModel.uiState.value.preferences.primaryStat == PrimaryStat.DISTANCE }
        assertEquals(PrimaryStat.DISTANCE, prefsRepo.preferences.first().primaryStat)
    }

    @Test
    fun connectBle_invokesServiceAndPersistsLastBikeWhenConnected() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
        )
        val prefsRepo = createPreferencesRepository()
        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

        val bike = ScannedBike("Domyos-Bike-3775", "11:22:33:44:55:66", -50)
        viewModel.connectBle(bike)
        runCurrent()

        assertEquals(listOf(bike), serviceActions.connectedBikes)

        fakeClient.emitConnection(ConnectionState.Connected(bike.name, bike.address))
        val expectedLastBike = LastBike(bike.name, bike.address)

        awaitUntil { viewModel.uiState.value.preferences.lastBike == expectedLastBike }
        assertEquals(expectedLastBike, prefsRepo.preferences.first().lastBike)
    }

    @Test
    fun connectDemo_doesNotOverwriteLastRealBike() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
        )
        val prefsRepo = createPreferencesRepository()
        val realBike = LastBike("Domyos-Bike-3775", "11:22:33:44:55:66")
        prefsRepo.setLastBike(realBike)

        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

        awaitUntil { viewModel.uiState.value.preferences.lastBike == realBike }

        viewModel.connectDemo()
        runCurrent()
        assertEquals(1, serviceActions.demoConnectCalls)

        advanceTimeBy(1_000L)
        runCurrent()
        assertTrue(
            "Expected Connected, got ${sessionManager.state.value.connectionState}",
            sessionManager.state.value.connectionState is ConnectionState.Connected
        )

        assertEquals(realBike, prefsRepo.preferences.first().lastBike)
        assertEquals(realBike, viewModel.uiState.value.preferences.lastBike)
    }

    @Test
    fun disconnect_delegatesToServiceAction() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
        )
        val prefsRepo = createPreferencesRepository()
        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

        viewModel.disconnect()
        assertEquals(1, serviceActions.disconnectCalls)
    }

    @Test
    fun retryLastAction_retriesActualFailedActionEvenWhenLastBikeIsSet() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
        )
        val prefsRepo = createPreferencesRepository()
        val lastBike = LastBike("Domyos-Last", "AA:AA:AA:AA:AA:AA")
        prefsRepo.setLastBike(lastBike)

        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)
        awaitUntil { viewModel.uiState.value.preferences.lastBike == lastBike }

        // Default fallback when no action has been attempted yet
        assertEquals(RetryAction.ReconnectLastBike, viewModel.resolveRetryAction())

        // Attempt connecting to a *different* discovered bike
        val otherBike = ScannedBike("Domyos-Other", "BB:BB:BB:BB:BB:BB", -55)
        viewModel.connectBle(otherBike)
        runCurrent()
        assertEquals(RetryAction.ConnectBike(otherBike), viewModel.resolveRetryAction())

        viewModel.retryLastAction()
        runCurrent()
        assertEquals(listOf(otherBike, otherBike), serviceActions.connectedBikes)
        assertTrue(serviceActions.reconnectedBikes.isEmpty())

        // Attempt scan while lastBike is set
        viewModel.startScan()
        runCurrent()
        assertEquals(RetryAction.Scan, viewModel.resolveRetryAction())
        assertEquals(ConnectionState.Scanning, fakeClient.connectionState.value)

        fakeClient.emitConnection(ConnectionState.Error("Bluetooth is disabled"))
        viewModel.retryLastAction()
        runCurrent()
        assertEquals(ConnectionState.Scanning, fakeClient.connectionState.value)
        assertTrue(serviceActions.reconnectedBikes.isEmpty())

        // Attempt reconnectLastBike
        viewModel.reconnectLastBike()
        runCurrent()
        assertEquals(RetryAction.ReconnectLastBike, viewModel.resolveRetryAction())
        viewModel.retryLastAction()
        runCurrent()
        assertEquals(
            listOf(lastBike.name to lastBike.address, lastBike.name to lastBike.address),
            serviceActions.reconnectedBikes
        )

        // Attempt demo
        viewModel.connectDemo()
        runCurrent()
        assertEquals(RetryAction.ConnectDemo, viewModel.resolveRetryAction())
        viewModel.retryLastAction()
        runCurrent()
        assertEquals(2, serviceActions.demoConnectCalls)
    }

    @Test
    fun resolveRetryAction_defaultsToScanWhenNoLastBike() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
        )
        val prefsRepo = createPreferencesRepository()
        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)
        runCurrent()

        assertEquals(RetryAction.Scan, viewModel.resolveRetryAction())
    }

    @Test
    fun setAutoDisconnectTimeout_updatesAndPersistsPreference() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
        )
        val prefsRepo = createPreferencesRepository()
        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

        runCurrent()
        assertEquals(
            AutoDisconnectTimeout.TEN_MINUTES,
            viewModel.uiState.value.preferences.autoDisconnectTimeout
        )

        viewModel.setAutoDisconnectTimeout(AutoDisconnectTimeout.FIVE_MINUTES)
        awaitUntil {
            viewModel.uiState.value.preferences.autoDisconnectTimeout == AutoDisconnectTimeout.FIVE_MINUTES
        }
        assertEquals(
            AutoDisconnectTimeout.FIVE_MINUTES,
            prefsRepo.preferences.first().autoDisconnectTimeout
        )

        viewModel.setAutoDisconnectTimeout(AutoDisconnectTimeout.OFF)
        awaitUntil {
            viewModel.uiState.value.preferences.autoDisconnectTimeout == AutoDisconnectTimeout.OFF
        }
        assertEquals(
            AutoDisconnectTimeout.OFF,
            prefsRepo.preferences.first().autoDisconnectTimeout
        )
    }

    @Test
    fun dismissDisconnectNotice_clearsInactivityNoticeFromUiState() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime },
            autoDisconnectTimeout = MutableStateFlow(AutoDisconnectTimeout.FIVE_MINUTES)
        )
        val prefsRepo = createPreferencesRepository()
        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

        val bike = ScannedBike("Domyos-Bike-3775", "11:22:33:44:55:66", -50)
        viewModel.connectBle(bike)
        runCurrent()
        fakeClient.emitConnection(ConnectionState.Connected(bike.name, bike.address))
        runCurrent()

        advanceTimeBy(300_000L)
        runCurrent()
        assertEquals(
            DisconnectNotice.InactivityTimeout(5),
            sessionManager.state.value.disconnectNotice
        )
        awaitUntil {
            viewModel.uiState.value.session.disconnectNotice == DisconnectNotice.InactivityTimeout(5)
        }

        viewModel.dismissDisconnectNotice()
        awaitUntil { viewModel.uiState.value.session.disconnectNotice == null }
        assertNull(viewModel.uiState.value.session.disconnectNotice)
    }

    @Test
    fun openAndCloseWorkoutPicker_andAutoCloseOnDisconnect() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
        )
        val prefsRepo = createPreferencesRepository()
        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

        val bike = ScannedBike("Domyos-Bike-3775", "11:22:33:44:55:66", -50)
        viewModel.connectBle(bike)
        runCurrent()
        fakeClient.emitConnection(ConnectionState.Connected(bike.name, bike.address))
        awaitUntil { viewModel.uiState.value.session.connectionState is ConnectionState.Connected }

        assertFalse(viewModel.uiState.value.showWorkoutPicker)
        viewModel.openWorkoutPicker()
        awaitUntil { viewModel.uiState.value.showWorkoutPicker }

        viewModel.closeWorkoutPicker()
        awaitUntil { !viewModel.uiState.value.showWorkoutPicker }

        viewModel.openWorkoutPicker()
        awaitUntil { viewModel.uiState.value.showWorkoutPicker }

        viewModel.disconnect()
        awaitUntil { !viewModel.uiState.value.showWorkoutPicker }
        assertFalse(viewModel.uiState.value.showWorkoutPicker)
    }

    @Test
    fun startWorkout_focusesCadenceWithoutMutatingSavedPrimaryStat_cyclesTransiently_andRestoresOnEnd() =
        runTest(testDispatcher) {
            val fakeClient = FakeBikeClient()
            val sessionManager = RideSessionManager(
                scope = backgroundScope,
                bleClientFactory = { fakeClient },
                simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
            )
            val prefsRepo = createPreferencesRepository()
            prefsRepo.setPrimaryStat(PrimaryStat.POWER)
            val serviceActions = FakeRideServiceActions(sessionManager)
            val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

            awaitUntil { viewModel.uiState.value.preferences.primaryStat == PrimaryStat.POWER }
            assertEquals(PrimaryStat.POWER, viewModel.uiState.value.effectivePrimaryStat)

            val bike = ScannedBike("Domyos-Bike-3775", "11:22:33:44:55:66", -50)
            viewModel.connectBle(bike)
            runCurrent()
            fakeClient.emitConnection(ConnectionState.Connected(bike.name, bike.address))
            awaitUntil { viewModel.uiState.value.session.connectionState is ConnectionState.Connected }

            val plan = WorkoutCatalog.buildPlan(
                presetId = WorkoutPresetId.ENDURANCE,
                durationId = "30m",
                difficulty = WorkoutDifficulty.STANDARD
            )
            viewModel.startWorkout(plan)
            awaitUntil {
                viewModel.uiState.value.session.activeWorkout != null &&
                    viewModel.uiState.value.effectivePrimaryStat == PrimaryStat.CADENCE
            }
            assertEquals(PrimaryStat.POWER, viewModel.uiState.value.preferences.primaryStat)
            assertEquals(PrimaryStat.POWER, prefsRepo.preferences.first().primaryStat)

            viewModel.cyclePrimaryStat()
            awaitUntil { viewModel.uiState.value.effectivePrimaryStat == PrimaryStat.SPEED }
            assertEquals(PrimaryStat.POWER, viewModel.uiState.value.preferences.primaryStat)
            assertEquals(PrimaryStat.POWER, prefsRepo.preferences.first().primaryStat)

            viewModel.endWorkout()
            awaitUntil {
                viewModel.uiState.value.session.activeWorkout == null &&
                    viewModel.uiState.value.effectivePrimaryStat == PrimaryStat.POWER
            }
            assertEquals(PrimaryStat.POWER, viewModel.uiState.value.effectivePrimaryStat)
            assertEquals(PrimaryStat.POWER, prefsRepo.preferences.first().primaryStat)
        }

    @Test
    fun workoutCuePreferenceSetters_updatePreferences() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) }
        )
        val prefsRepo = createPreferencesRepository()
        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

        runCurrent()
        assertTrue(viewModel.uiState.value.preferences.workoutSoundCuesEnabled)
        assertTrue(viewModel.uiState.value.preferences.workoutVibrationCuesEnabled)

        viewModel.setWorkoutSoundCuesEnabled(false)
        awaitUntil { !viewModel.uiState.value.preferences.workoutSoundCuesEnabled }
        assertFalse(prefsRepo.preferences.first().workoutSoundCuesEnabled)

        viewModel.setWorkoutVibrationCuesEnabled(false)
        awaitUntil { !viewModel.uiState.value.preferences.workoutVibrationCuesEnabled }
        assertFalse(prefsRepo.preferences.first().workoutVibrationCuesEnabled)
    }

    @Test
    fun startWorkout_closesPicker_andDismissWorkoutSummary_clearsSummary() = runTest(testDispatcher) {
        val fakeClient = FakeBikeClient()
        val sessionManager = RideSessionManager(
            scope = backgroundScope,
            bleClientFactory = { fakeClient },
            simulatedClientFactory = { SimulatedBikeClient(backgroundScope) },
            clockMillis = { testScheduler.currentTime }
        )
        val prefsRepo = createPreferencesRepository()
        val serviceActions = FakeRideServiceActions(sessionManager)
        val viewModel = createViewModel(sessionManager, prefsRepo, serviceActions)

        val bike = ScannedBike("Domyos-Bike-3775", "11:22:33:44:55:66", -50)
        viewModel.connectBle(bike)
        runCurrent()
        fakeClient.emitConnection(ConnectionState.Connected(bike.name, bike.address))
        awaitUntil { viewModel.uiState.value.session.connectionState is ConnectionState.Connected }

        viewModel.openWorkoutPicker()
        awaitUntil { viewModel.uiState.value.showWorkoutPicker }

        val plan = WorkoutCatalog.buildPlan(
            presetId = WorkoutPresetId.ENDURANCE,
            durationId = "30m",
            difficulty = WorkoutDifficulty.STANDARD
        )
        viewModel.startWorkout(plan)
        awaitUntil {
            !viewModel.uiState.value.showWorkoutPicker &&
                viewModel.uiState.value.session.activeWorkout != null
        }

        viewModel.togglePause()
        advanceTimeBy(1_000L)
        runCurrent()
        awaitUntil { (viewModel.uiState.value.session.activeWorkout?.workoutElapsedSeconds ?: 0) >= 1 }

        viewModel.endWorkout()
        awaitUntil { viewModel.uiState.value.session.completedWorkoutSummary != null }
        assertNotNull(viewModel.uiState.value.session.completedWorkoutSummary)

        viewModel.dismissWorkoutSummary()
        awaitUntil { viewModel.uiState.value.session.completedWorkoutSummary == null }
        assertNull(viewModel.uiState.value.session.completedWorkoutSummary)
    }

    private class FakeRideServiceActions(
        private val sessionManager: RideSessionManager
    ) : RideServiceActions {
        val connectedBikes = mutableListOf<ScannedBike>()
        val reconnectedBikes = mutableListOf<Pair<String, String>>()
        var demoConnectCalls = 0
        var disconnectCalls = 0

        override fun startBleConnect(bike: ScannedBike) {
            connectedBikes.add(bike)
            sessionManager.connectBle(bike)
        }

        override fun startBleReconnect(name: String, address: String) {
            reconnectedBikes.add(name to address)
            sessionManager.connectBleByAddress(name, address)
        }

        override fun startDemo() {
            demoConnectCalls++
            sessionManager.connectDemo()
        }

        override fun disconnect() {
            disconnectCalls++
            sessionManager.disconnect()
        }
    }

    private class FakeBikeClient : BikeClient {
        override val transportType: BikeTransportType = BikeTransportType.BLE

        private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
        override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

        private val _scannedDevices = MutableStateFlow<List<ScannedBike>>(emptyList())
        override val scannedDevices: StateFlow<List<ScannedBike>> = _scannedDevices.asStateFlow()

        private val _telemetry = MutableStateFlow(DomyosTelemetry())
        override val telemetry: StateFlow<DomyosTelemetry> = _telemetry.asStateFlow()

        private val _debugLogs = MutableStateFlow<List<String>>(emptyList())
        override val debugLogs: StateFlow<List<String>> = _debugLogs.asStateFlow()

        fun emitConnection(state: ConnectionState) {
            _connectionState.value = state
        }

        override fun startScan(durationMillis: Long) {
            _connectionState.value = ConnectionState.Scanning
        }

        override fun stopScan() {
            if (_connectionState.value is ConnectionState.Scanning) {
                _connectionState.value = ConnectionState.Disconnected
            }
        }

        override fun connect(bike: ScannedBike) {
            _connectionState.value = ConnectionState.Connecting(bike.name)
        }

        override fun connectByAddress(name: String, address: String) {
            _connectionState.value = ConnectionState.Connecting(name)
        }

        override fun disconnect() {
            _connectionState.value = ConnectionState.Disconnected
        }

        override fun requestResistance(level: Int) = Unit

        override fun setDisplayMetricsProvider(provider: () -> DisplayMetrics) = Unit

        override fun clearLogs() {
            _debugLogs.value = emptyList()
        }

        override fun close() = Unit
    }
}
