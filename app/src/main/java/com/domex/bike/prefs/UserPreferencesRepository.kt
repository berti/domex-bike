package com.domex.bike.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val UNIT_SYSTEM = stringPreferencesKey("unit_system")
        val PRIMARY_STAT = stringPreferencesKey("primary_stat")
        val LAST_BIKE_NAME = stringPreferencesKey("last_bike_name")
        val LAST_BIKE_ADDRESS = stringPreferencesKey("last_bike_address")
    }

    val preferences: Flow<UserPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
        val bikeName = prefs[Keys.LAST_BIKE_NAME]
        val bikeAddress = prefs[Keys.LAST_BIKE_ADDRESS]
        val lastBike = if (!bikeName.isNullOrBlank() && !bikeAddress.isNullOrBlank()) {
            LastBike(name = bikeName, address = bikeAddress)
        } else {
            null
        }

        UserPreferences(
            themeMode = enumValueOrDefault(prefs[Keys.THEME_MODE], ThemeMode.SYSTEM),
            language = enumValueOrDefault(prefs[Keys.LANGUAGE], AppLanguage.SYSTEM),
            unitSystem = enumValueOrDefault(prefs[Keys.UNIT_SYSTEM], UnitSystem.METRIC),
            primaryStat = enumValueOrDefault(prefs[Keys.PRIMARY_STAT], PrimaryStat.CADENCE),
            lastBike = lastBike
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        dataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setUnitSystem(unitSystem: UnitSystem) {
        dataStore.edit { it[Keys.UNIT_SYSTEM] = unitSystem.name }
    }

    suspend fun setPrimaryStat(stat: PrimaryStat) {
        dataStore.edit { it[Keys.PRIMARY_STAT] = stat.name }
    }

    suspend fun setLastBike(bike: LastBike?) {
        dataStore.edit { prefs ->
            if (bike == null) {
                prefs.remove(Keys.LAST_BIKE_NAME)
                prefs.remove(Keys.LAST_BIKE_ADDRESS)
            } else {
                prefs[Keys.LAST_BIKE_NAME] = bike.name
                prefs[Keys.LAST_BIKE_ADDRESS] = bike.address
            }
        }
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(raw: String?, default: T): T {
        if (raw == null) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }
}
