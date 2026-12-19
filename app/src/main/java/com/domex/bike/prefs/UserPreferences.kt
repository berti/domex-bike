package com.domex.bike.prefs

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    ENGLISH("en"),
    SPANISH("es"),
    GERMAN("de")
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

data class LastBike(
    val name: String,
    val address: String
)

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val primaryStat: PrimaryStat = PrimaryStat.CADENCE,
    val lastBike: LastBike? = null
)
