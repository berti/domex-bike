package com.domex.bike.ui.format

import com.domex.bike.prefs.UnitSystem
import java.util.Locale

object UnitFormatter {
    const val KM_TO_MI = 0.621371

    fun formatSpeed(kmh: Double, units: UnitSystem): String {
        val converted = if (units == UnitSystem.IMPERIAL) kmh * KM_TO_MI else kmh
        return String.format(Locale.US, "%.1f", converted)
    }

    fun formatDistance(km: Double, units: UnitSystem): String {
        val converted = if (units == UnitSystem.IMPERIAL) km * KM_TO_MI else km
        return String.format(Locale.US, "%.1f", converted)
    }

    fun formatElapsed(totalSeconds: Int): String {
        val safeSeconds = totalSeconds.coerceAtLeast(0)
        val hours = safeSeconds / 3600
        val minutes = (safeSeconds % 3600) / 60
        val seconds = safeSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatHeartRate(bpm: Int): String {
        return if (bpm <= 0) "--" else bpm.toString()
    }
}
