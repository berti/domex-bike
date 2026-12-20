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
import org.junit.Assert.assertNull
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
        assertEquals(AppLanguage.SYSTEM, prefs.language)
        assertEquals(UnitSystem.METRIC, prefs.unitSystem)
        assertEquals(PrimaryStat.CADENCE, prefs.primaryStat)
        assertNull(prefs.lastBike)
    }

    @Test fun preferences_updatesAndPersistsAllFields() = runTest {
        val repo = UserPreferencesRepository(createDataStore())

        repo.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, repo.preferences.first().themeMode)

        repo.setLanguage(AppLanguage.SPANISH)
        assertEquals(AppLanguage.SPANISH, repo.preferences.first().language)

        repo.setUnitSystem(UnitSystem.IMPERIAL)
        assertEquals(UnitSystem.IMPERIAL, repo.preferences.first().unitSystem)

        repo.setPrimaryStat(PrimaryStat.POWER)
        assertEquals(PrimaryStat.POWER, repo.preferences.first().primaryStat)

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
            prefs[stringPreferencesKey("language")] = "FRENCH"
            prefs[stringPreferencesKey("unit_system")] = "NAUTICAL"
            prefs[stringPreferencesKey("primary_stat")] = "ALTITUDE"
        }
        val repo = UserPreferencesRepository(dataStore)
        val prefs = repo.preferences.first()

        assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
        assertEquals(AppLanguage.SYSTEM, prefs.language)
        assertEquals(UnitSystem.METRIC, prefs.unitSystem)
        assertEquals(PrimaryStat.CADENCE, prefs.primaryStat)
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
}
