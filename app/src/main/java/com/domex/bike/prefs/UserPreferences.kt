package com.domex.bike.prefs

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

enum class UnitSystem {
    METRIC,
    IMPERIAL
}

enum class PrimaryStat {
    CADENCE,
    SPEED,
    DISTANCE,
    CALORIES,
    HEART_RATE,
    POWER;

    fun next(): PrimaryStat {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class AutoDisconnectTimeout(val timeoutMinutes: Int?) {
    OFF(null),
    FIVE_MINUTES(5),
    TEN_MINUTES(10),
    THIRTY_MINUTES(30);

    val timeoutMillis: Long?
        get() = timeoutMinutes?.let { it * 60_000L }
}

data class LastBike(
    val name: String,
    val address: String
)

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val primaryStat: PrimaryStat = PrimaryStat.CADENCE,
    val autoDisconnectTimeout: AutoDisconnectTimeout = AutoDisconnectTimeout.TEN_MINUTES,
    val lastBike: LastBike? = null,
    val workoutSoundCuesEnabled: Boolean = true,
    val workoutVibrationCuesEnabled: Boolean = true
)
