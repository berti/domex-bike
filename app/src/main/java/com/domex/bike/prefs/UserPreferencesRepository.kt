package com.domex.bike.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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
        val UNIT_SYSTEM = stringPreferencesKey("unit_system")
        val PRIMARY_STAT = stringPreferencesKey("primary_stat")
        val AUTO_DISCONNECT_TIMEOUT = stringPreferencesKey("auto_disconnect_timeout")
        val LAST_BIKE_NAME = stringPreferencesKey("last_bike_name")
        val LAST_BIKE_ADDRESS = stringPreferencesKey("last_bike_address")
        val WORKOUT_SOUND_CUES_ENABLED = booleanPreferencesKey("workout_sound_cues_enabled")
        val WORKOUT_VIBRATION_CUES_ENABLED = booleanPreferencesKey("workout_vibration_cues_enabled")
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
            unitSystem = enumValueOrDefault(prefs[Keys.UNIT_SYSTEM], UnitSystem.METRIC),
            primaryStat = enumValueOrDefault(prefs[Keys.PRIMARY_STAT], PrimaryStat.CADENCE),
            autoDisconnectTimeout = enumValueOrDefault(
                prefs[Keys.AUTO_DISCONNECT_TIMEOUT],
                AutoDisconnectTimeout.TEN_MINUTES
            ),
            lastBike = lastBike,
            workoutSoundCuesEnabled = prefs[Keys.WORKOUT_SOUND_CUES_ENABLED] ?: true,
            workoutVibrationCuesEnabled = prefs[Keys.WORKOUT_VIBRATION_CUES_ENABLED] ?: true
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setUnitSystem(unitSystem: UnitSystem) {
        dataStore.edit { it[Keys.UNIT_SYSTEM] = unitSystem.name }
    }

    suspend fun setPrimaryStat(stat: PrimaryStat) {
        dataStore.edit { it[Keys.PRIMARY_STAT] = stat.name }
    }

    suspend fun setAutoDisconnectTimeout(timeout: AutoDisconnectTimeout) {
        dataStore.edit { it[Keys.AUTO_DISCONNECT_TIMEOUT] = timeout.name }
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

    suspend fun setWorkoutSoundCuesEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.WORKOUT_SOUND_CUES_ENABLED] = enabled }
    }

    suspend fun setWorkoutVibrationCuesEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.WORKOUT_VIBRATION_CUES_ENABLED] = enabled }
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(raw: String?, default: T): T {
        if (raw == null) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }
}
