package com.domex.bike.ui.format

import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Test

class UnitFormatterTest {
    @Test fun formatSpeedAndDistance_convertsMetricAndImperial() {
        assertEquals("25.0", UnitFormatter.formatSpeed(25.0, UnitSystem.METRIC))
        assertEquals("15.5", UnitFormatter.formatSpeed(25.0, UnitSystem.IMPERIAL))
        assertEquals("10.0", UnitFormatter.formatDistance(10.0, UnitSystem.METRIC))
        assertEquals("6.2", UnitFormatter.formatDistance(10.0, UnitSystem.IMPERIAL))
    }

    @Test fun formatElapsedAndHeartRate_handlesHoursAndZeroHr() {
        assertEquals("00:00", UnitFormatter.formatElapsed(0))
        assertEquals("05:09", UnitFormatter.formatElapsed(309))
        assertEquals("1:02:03", UnitFormatter.formatElapsed(3723))
        assertEquals("--", UnitFormatter.formatHeartRate(0))
        assertEquals("138", UnitFormatter.formatHeartRate(138))
    }

    @Test fun primaryStat_nextCyclesInFixedOrderAndWraps() {
        val expected = listOf(
            PrimaryStat.CADENCE, PrimaryStat.SPEED, PrimaryStat.DISTANCE,
            PrimaryStat.CALORIES, PrimaryStat.HEART_RATE, PrimaryStat.POWER
        )
        var current = PrimaryStat.CADENCE
        val visited = mutableListOf<PrimaryStat>()
        repeat(expected.size) {
            visited += current
            current = current.next()
        }
        assertEquals(expected, visited)
        assertEquals(PrimaryStat.CADENCE, current)
    }
}
