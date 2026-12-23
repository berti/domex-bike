package com.domex.bike.ui.ride

import org.junit.Assert.assertEquals
import org.junit.Test

class CadenceZoneBarTest {

    @Test
    fun cadenceAtTargetStart_sitsAtLeftEdgeOfTargetBand() {
        val targetRange = 85..95
        val expectedLeftEdge = 20f / (targetRange.last - targetRange.first + 40f)
        assertEquals(
            expectedLeftEdge,
            computeCadenceMarkerFraction(cadenceRpm = targetRange.first, targetRange = targetRange),
            0.0001f
        )

        val hiitRange = 90..105
        val expectedHiitLeftEdge = 20f / (hiitRange.last - hiitRange.first + 40f)
        assertEquals(
            expectedHiitLeftEdge,
            computeCadenceMarkerFraction(cadenceRpm = hiitRange.first, targetRange = hiitRange),
            0.0001f
        )
    }

    @Test
    fun cadenceAtTargetEnd_sitsAtRightEdgeOfTargetBand() {
        val targetRange = 85..95
        val expectedRightEdge = (targetRange.last - targetRange.first + 20f) /
            (targetRange.last - targetRange.first + 40f)
        assertEquals(
            expectedRightEdge,
            computeCadenceMarkerFraction(cadenceRpm = targetRange.last, targetRange = targetRange),
            0.0001f
        )
    }

    @Test
    fun cadenceAtMidpoint_sitsAtHalf() {
        assertEquals(
            0.5f,
            computeCadenceMarkerFraction(cadenceRpm = 90, targetRange = 85..95),
            0.0001f
        )
        assertEquals(
            0.5f,
            computeCadenceMarkerFraction(cadenceRpm = 80, targetRange = 75..85),
            0.0001f
        )
    }

    @Test
    fun outOfBoundsCadence_clampsCleanlyToUnitInterval() {
        assertEquals(
            0f,
            computeCadenceMarkerFraction(cadenceRpm = 0, targetRange = 85..95),
            0.0001f
        )
        assertEquals(
            1f,
            computeCadenceMarkerFraction(cadenceRpm = 200, targetRange = 85..95),
            0.0001f
        )
    }
}
