package com.domex.bike.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class UserPreferencesRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var dataStoreScope: CoroutineScope

    @Before
    fun setUp() {
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        runBlocking {
            dataStoreScope.coroutineContext[Job]?.cancelAndJoin()
        }
    }

    private fun createDataStore() = PreferenceDataStoreFactory.create(
        scope = dataStoreScope,
        produceFile = { File(tmp.newFolder(), "user_preferences.preferences_pb") }
    )

    @Test fun preferences_emitsDefaultsWhenEmpty() = runTest {
        val repo = UserPreferencesRepository(createDataStore())
        val prefs = repo.preferences.first()
        assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
        assertEquals(UnitSystem.METRIC, prefs.unitSystem)
        assertEquals(PrimaryStat.CADENCE, prefs.primaryStat)
        assertEquals(AutoDisconnectTimeout.TEN_MINUTES, prefs.autoDisconnectTimeout)
        assertNull(prefs.lastBike)
    }

    @Test fun preferences_updatesAndPersistsAllFields() = runTest {
        val repo = UserPreferencesRepository(createDataStore())

        repo.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, repo.preferences.first().themeMode)

        repo.setUnitSystem(UnitSystem.IMPERIAL)
        assertEquals(UnitSystem.IMPERIAL, repo.preferences.first().unitSystem)

        repo.setPrimaryStat(PrimaryStat.POWER)
        assertEquals(PrimaryStat.POWER, repo.preferences.first().primaryStat)

        repo.setAutoDisconnectTimeout(AutoDisconnectTimeout.FIVE_MINUTES)
        assertEquals(
            AutoDisconnectTimeout.FIVE_MINUTES,
            repo.preferences.first().autoDisconnectTimeout
        )

        repo.setAutoDisconnectTimeout(AutoDisconnectTimeout.OFF)
        assertEquals(AutoDisconnectTimeout.OFF, repo.preferences.first().autoDisconnectTimeout)

        repo.setAutoDisconnectTimeout(AutoDisconnectTimeout.THIRTY_MINUTES)
        assertEquals(
            AutoDisconnectTimeout.THIRTY_MINUTES,
            repo.preferences.first().autoDisconnectTimeout
        )

        val bike = LastBike("Domyos-Bike-3775", "AA:BB:CC:DD:EE:FF")
        repo.setLastBike(bike)
        assertEquals(bike, repo.preferences.first().lastBike)

        repo.setLastBike(null)
        assertNull(repo.preferences.first().lastBike)
    }

    @Test fun preferences_fallsBackToDefaultsForUnrecognizedStoredValues() = runTest {
        val dataStore = createDataStore()
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("theme_mode")] = "UNKNOWN_THEME"
            prefs[stringPreferencesKey("unit_system")] = "NAUTICAL"
            prefs[stringPreferencesKey("primary_stat")] = "ALTITUDE"
            prefs[stringPreferencesKey("auto_disconnect_timeout")] = "NINETY_MINUTES"
        }
        val repo = UserPreferencesRepository(dataStore)
        val prefs = repo.preferences.first()

        assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
        assertEquals(UnitSystem.METRIC, prefs.unitSystem)
        assertEquals(PrimaryStat.CADENCE, prefs.primaryStat)
        assertEquals(AutoDisconnectTimeout.TEN_MINUTES, prefs.autoDisconnectTimeout)
    }

    @Test fun autoDisconnectTimeout_exposesExpectedMinutesAndMillis() {
        assertNull(AutoDisconnectTimeout.OFF.timeoutMinutes)
        assertNull(AutoDisconnectTimeout.OFF.timeoutMillis)
        assertEquals(5, AutoDisconnectTimeout.FIVE_MINUTES.timeoutMinutes)
        assertEquals(300_000L, AutoDisconnectTimeout.FIVE_MINUTES.timeoutMillis)
        assertEquals(10, AutoDisconnectTimeout.TEN_MINUTES.timeoutMinutes)
        assertEquals(600_000L, AutoDisconnectTimeout.TEN_MINUTES.timeoutMillis)
        assertEquals(30, AutoDisconnectTimeout.THIRTY_MINUTES.timeoutMinutes)
        assertEquals(1_800_000L, AutoDisconnectTimeout.THIRTY_MINUTES.timeoutMillis)
    }

    @Test fun preferences_emitsDefaultsWhenDataStoreThrowsIoException() = runTest {
        val failingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                throw IOException("disk read error")
            }

            override suspend fun updateData(
                transform: suspend (t: Preferences) -> Preferences
            ): Preferences = error("Not expected")
        }
        val repo = UserPreferencesRepository(failingDataStore)
        val prefs = repo.preferences.first()

        assertEquals(UserPreferences(), prefs)
    }

    @Test fun defaults_enableWorkoutSoundAndVibrationCues() = runTest {
        val repo = UserPreferencesRepository(createDataStore())
        val prefs = repo.preferences.first()

        assertTrue(prefs.workoutSoundCuesEnabled)
        assertTrue(prefs.workoutVibrationCuesEnabled)
    }

    @Test fun workoutCuePreferences_roundTripCorrectly() = runTest {
        val repo = UserPreferencesRepository(createDataStore())

        repo.setWorkoutSoundCuesEnabled(false)
        repo.setWorkoutVibrationCuesEnabled(false)
        val disabled = repo.preferences.first()
        assertFalse(disabled.workoutSoundCuesEnabled)
        assertFalse(disabled.workoutVibrationCuesEnabled)

        repo.setWorkoutSoundCuesEnabled(true)
        repo.setWorkoutVibrationCuesEnabled(true)
        val reenabled = repo.preferences.first()
        assertTrue(reenabled.workoutSoundCuesEnabled)
        assertTrue(reenabled.workoutVibrationCuesEnabled)
    }
}
