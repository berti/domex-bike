package com.domex.bike.ui.ride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RideSizingTest {

    private fun estimateWidthEm(text: String): Float =
        text.fold(0f) { acc, ch ->
            acc + if (ch == '.' || ch == ':') 0.36f else 0.64f
        }

    private fun estimatedRenderedLineWidthDp(
        sizing: StatTextSizing,
        fontScale: Float,
        valueText: String,
        unitText: String?
    ): Float {
        val valueWidth = estimateWidthEm(valueText) * sizing.valueSp * fontScale
        if (unitText.isNullOrEmpty()) return valueWidth
        val unitWidth = estimateWidthEm(unitText) * sizing.unitSp * fontScale
        return valueWidth + 6f + unitWidth
    }

    @Test
    fun portraitPhonePrimaryStat_enlargesValueAndKeepsTitleUnderstated() {
        val sizing = computeStatTextSizing(
            cardWidthDp = 184f,
            cardHeightDp = 190f,
            fontScale = 1f,
            valueText = "78",
            unitText = "RPM",
            emphasized = true
        )

        assertTrue("Expected valueSp >= 46, got ${sizing.valueSp}", sizing.valueSp >= 46f)
        assertTrue("Expected unitSp >= 15, got ${sizing.unitSp}", sizing.unitSp >= 15f)
        assertTrue("Expected titleSp in 12..15, got ${sizing.titleSp}", sizing.titleSp in 12f..15f)
        assertTrue(sizing.valueSp > sizing.unitSp)
        assertTrue(sizing.valueSp > sizing.titleSp * 3f)
    }

    @Test
    fun landscapePhonePrimaryStat_usesWideCardWithoutCompactCap() {
        val sizing = computeStatTextSizing(
            cardWidthDp = 360f,
            cardHeightDp = 148f,
            fontScale = 1f,
            valueText = "78",
            unitText = "RPM",
            emphasized = true
        )

        assertTrue("Expected valueSp >= 60, got ${sizing.valueSp}", sizing.valueSp >= 60f)
        assertTrue("Expected unitSp >= 19, got ${sizing.unitSp}", sizing.unitSp >= 19f)
    }

    @Test
    fun statsTiles_scaleLargerThanLegacyCapsAcrossPhoneAndTablet() {
        val portraitTile = computeStatTextSizing(
            cardWidthDp = 184f,
            cardHeightDp = 165f,
            fontScale = 1f,
            valueText = "26.4",
            unitText = "km/h",
            emphasized = false
        )
        assertTrue("Portrait tile valueSp=${portraitTile.valueSp}", portraitTile.valueSp >= 40f)
        assertTrue("Portrait tile unitSp=${portraitTile.unitSp}", portraitTile.unitSp >= 14f)

        val landscapeTile = computeStatTextSizing(
            cardWidthDp = 212f,
            cardHeightDp = 148f,
            fontScale = 1f,
            valueText = "26.4",
            unitText = "km/h",
            emphasized = false
        )
        assertTrue("Landscape tile valueSp=${landscapeTile.valueSp}", landscapeTile.valueSp >= 44f)
        assertTrue("Landscape tile unitSp=${landscapeTile.unitSp}", landscapeTile.unitSp >= 15f)

        val tabletTile = computeStatTextSizing(
            cardWidthDp = 205f,
            cardHeightDp = 190f,
            fontScale = 1f,
            valueText = "78",
            unitText = "RPM",
            emphasized = false
        )
        assertTrue("Tablet tile valueSp=${tabletTile.valueSp}", tabletTile.valueSp >= 50f)
        assertTrue("Tablet tile unitSp=${tabletTile.unitSp}", tabletTile.unitSp >= 17f)
    }

    @Test
    fun midRideDigitChanges_doNotCauseFontJitter() {
        val oneDigit = computeStatTextSizing(184f, 165f, 1f, "8", "RPM", emphasized = false)
        val twoDigits = computeStatTextSizing(184f, 165f, 1f, "78", "RPM", emphasized = false)
        val threeDigits = computeStatTextSizing(184f, 165f, 1f, "125", "RPM", emphasized = false)
        assertEquals(oneDigit, twoDigits)
        assertEquals(twoDigits, threeDigits)

        val zeroTime = computeStatTextSizing(184f, 165f, 1f, "00:00", null, emphasized = false)
        val midTime = computeStatTextSizing(184f, 165f, 1f, "24:15", null, emphasized = false)
        val maxMmSs = computeStatTextSizing(184f, 165f, 1f, "59:59", null, emphasized = false)
        assertEquals(zeroTime, midTime)
        assertEquals(midTime, maxMmSs)

        val singleDigitDecimal = computeStatTextSizing(184f, 165f, 1f, "9.9", "km/h", emphasized = false)
        val doubleDigitDecimal = computeStatTextSizing(184f, 165f, 1f, "26.4", "km/h", emphasized = false)
        val maxTwoDigitDecimal = computeStatTextSizing(184f, 165f, 1f, "99.9", "km/h", emphasized = false)
        assertEquals(singleDigitDecimal, doubleDigitDecimal)
        assertEquals(doubleDigitDecimal, maxTwoDigitDecimal)
    }

    @Test
    fun longDurationAndLocalizedUnits_fitWithinCardWidthBudget() {
        val shortTime = computeStatTextSizing(156f, 120f, 1f, "24:15", null, emphasized = false)
        val longTime = computeStatTextSizing(156f, 120f, 1f, "1:23:45", null, emphasized = false)
        assertTrue(
            "Expected long duration (${longTime.valueSp}) < short duration (${shortTime.valueSp})",
            longTime.valueSp < shortTime.valueSp
        )

        val cases = listOf(
            Triple(184f, "1:23:45", null),
            Triple(156f, "128.4", "km/h"),
            Triple(156f, "120", "U/min"),
            Triple(156f, "999.9", "km"),
            Triple(120f, "128.4", "km/h"),
            Triple(110f, "120", "U/min"),
            Triple(100f, "128.4", "km/h")
        )
        cases.forEach { (widthDp, value, unit) ->
            val heightDp = if (widthDp <= 100f) 64f else 100f
            val sizing = computeStatTextSizing(widthDp, heightDp, 1f, value, unit, emphasized = false)
            val renderedWidth = estimatedRenderedLineWidthDp(sizing, 1f, value, unit)
            val innerWidth = widthDp - 2f * sizing.horizontalPaddingDp
            assertTrue(
                "Case ($widthDp, $value, $unit): renderedWidth=$renderedWidth > innerWidth=$innerWidth",
                renderedWidth <= innerWidth
            )
        }
    }

    @Test
    fun elevatedFontScale_normalizesRenderedDpWithinCardBounds() {
        listOf(1.0f, 1.3f, 1.5f, 2.0f).forEach { fontScale ->
            val sizing = computeStatTextSizing(
                cardWidthDp = 184f,
                cardHeightDp = 140f,
                fontScale = fontScale,
                valueText = "26.4",
                unitText = "km/h",
                emphasized = false
            )
            val renderedValueDp = sizing.valueSp * fontScale
            assertTrue("fontScale=$fontScale renderedValueDp=$renderedValueDp", renderedValueDp in 20f..90f)
            val renderedWidth = estimatedRenderedLineWidthDp(sizing, fontScale, "26.4", "km/h")
            val innerWidth = 184f - 2f * sizing.horizontalPaddingDp
            assertTrue(
                "fontScale=$fontScale renderedWidth=$renderedWidth > innerWidth=$innerWidth",
                renderedWidth <= innerWidth
            )
            val renderedHeight =
                sizing.valueSp * fontScale * 1.05f +
                    sizing.titleSp * fontScale * 1.25f +
                    2f * sizing.verticalPaddingDp
            assertTrue(
                "fontScale=$fontScale renderedHeight=$renderedHeight > 140",
                renderedHeight <= 140f
            )
        }

        listOf(1.0f, 1.3f, 1.5f, 2.0f).forEach { fontScale ->
            listOf(295f, 236f).forEach { heightDp ->
                val horiz = computeResistanceSizing(510f, heightDp, horizontalControls = true, fontScale = fontScale)
                val labelH = horiz.labelSp * fontScale * 1.25f
                val endLabelH = horiz.endLabelSp * fontScale * 1.25f
                val fixedChromeH = 24f + 16f + labelH + 50f + endLabelH
                val middleRowH = heightDp - fixedChromeH
                val readoutBlockH = horiz.readoutSp * fontScale * 1.04f + horiz.hintHeightDp
                assertTrue(
                    "horiz h=$heightDp fontScale=$fontScale: readoutBlockH=$readoutBlockH > middleRowH=$middleRowH",
                    readoutBlockH <= middleRowH
                )
                assertTrue(
                    "horiz h=$heightDp fontScale=$fontScale: hintLineH > hintHeightDp",
                    horiz.hintSp * fontScale * 1.25f <= horiz.hintHeightDp
                )
            }

            listOf(520f, 351f).forEach { heightDp ->
                val vert = computeResistanceSizing(380f, heightDp, horizontalControls = false, fontScale = fontScale)
                val labelH = vert.labelSp * fontScale * 1.25f
                val endLabelH = vert.endLabelSp * fontScale * 1.25f
                val fixedChromeH = 36f + 36f + labelH + 50f + endLabelH
                val readoutBandH = (heightDp - fixedChromeH) * 0.42f
                val readoutBlockH = vert.readoutSp * fontScale * 1.04f + vert.hintHeightDp
                assertTrue(
                    "vert h=$heightDp fontScale=$fontScale: readoutBlockH=$readoutBlockH > readoutBandH=$readoutBandH",
                    readoutBlockH <= readoutBandH
                )
                assertTrue(
                    "vert h=$heightDp fontScale=$fontScale: hintLineH > hintHeightDp",
                    vert.hintSp * fontScale * 1.25f <= vert.hintHeightDp
                )
            }
        }
    }

    @Test
    fun sessionControlsSizing_fitsGermanResetLabelAcrossWidthsAndFontScales() {
        val longestLabelChars = "Zurücksetzen".length
        listOf(
            Triple(150f, 140f, 1.0f),
            Triple(158f, 150f, 1.0f),
            Triple(184f, 115f, 1.5f),
            Triple(184f, 115f, 2.0f),
            Triple(205f, 190f, 1.0f)
        ).forEach { (w, h, fontScale) ->
            val sizing = computeSessionControlSizing(w, h, fontScale)
            val textBudget = w - 20f - sizing.iconDp - sizing.iconGapDp
            val estimatedLabelWidth = longestLabelChars * 0.56f * sizing.labelSp * fontScale
            assertTrue(
                "cell ($w,$h) fontScale=$fontScale: estimatedLabelWidth=$estimatedLabelWidth > textBudget=$textBudget",
                estimatedLabelWidth <= textBudget
            )
            assertTrue(sizing.labelSp > 0f && !sizing.labelSp.isNaN())
        }

        val roomyTablet = computeSessionControlSizing(205f, 190f, 1.0f)
        assertEquals(16f, roomyTablet.labelSp, 0.01f)
        assertEquals(20f, roomyTablet.iconDp, 0.01f)
    }

    @Test
    fun resistanceSizing_scalesReadoutAndIconsAcrossOrientations() {
        val landscapePhone = computeResistanceSizing(510f, 295f, horizontalControls = true, fontScale = 1f)
        assertTrue("landscape readoutSp=${landscapePhone.readoutSp}", landscapePhone.readoutSp >= 92f)
        assertTrue("landscape iconDp=${landscapePhone.iconDp}", landscapePhone.iconDp >= 64f)

        val portraitPhone = computeResistanceSizing(380f, 520f, horizontalControls = false, fontScale = 1f)
        assertTrue("portrait readoutSp=${portraitPhone.readoutSp}", portraitPhone.readoutSp >= 100f)
        assertTrue("portrait iconDp=${portraitPhone.iconDp}", portraitPhone.iconDp >= 68f)

        val tabletLandscape = computeResistanceSizing(520f, 620f, horizontalControls = false, fontScale = 1f)
        assertTrue("tablet readoutSp=${tabletLandscape.readoutSp}", tabletLandscape.readoutSp >= 120f)
        assertTrue("tablet iconDp=${tabletLandscape.iconDp}", tabletLandscape.iconDp >= 76f)
    }

    @Test
    fun workoutResistanceSizing_reservesDeltaBadgeWidthOnNarrowPortrait() {
        val cardWidthDp = 328f
        val innerRowW = cardWidthDp - 32f - 20f
        val centerWidthDp = innerRowW * 0.46f

        listOf(156f, 200f).forEach { cardHeightDp ->
            listOf(1.0f, 2.0f).forEach { fontScale ->
                val sizing = computeResistanceSizing(
                    cardWidthDp = cardWidthDp,
                    cardHeightDp = cardHeightDp,
                    horizontalControls = true,
                    fontScale = fontScale,
                    showSlider = false
                )
                val minReadout = 24f / fontScale
                val estimatedRowWidth =
                    sizing.readoutSp * fontScale * 1.28f + DELTA_BADGE_RESERVE_DP
                assertTrue(
                    "h=$cardHeightDp fontScale=$fontScale: rowWidth=$estimatedRowWidth > centerWidth=$centerWidthDp",
                    estimatedRowWidth <= centerWidthDp
                )
                assertTrue(
                    "h=$cardHeightDp fontScale=$fontScale: readoutSp=${sizing.readoutSp} < minReadout=$minReadout",
                    sizing.readoutSp >= minReadout
                )
                assertTrue(
                    "h=$cardHeightDp fontScale=$fontScale: hintLineH > hintHeightDp",
                    sizing.hintSp * fontScale * 1.2f <= sizing.hintHeightDp
                )
            }
        }
    }

    @Test
    fun workoutVerticalResistanceSizing_reservesDeltaBadgeWidthOnLandscapeColumn() {
        val cardWidthDp = 200f
        val innerW = cardWidthDp - 28f

        listOf(240f, 290f).forEach { cardHeightDp ->
            listOf(1.0f, 2.0f).forEach { fontScale ->
                val sizing = computeResistanceSizing(
                    cardWidthDp = cardWidthDp,
                    cardHeightDp = cardHeightDp,
                    horizontalControls = false,
                    fontScale = fontScale,
                    showSlider = false
                )
                val minReadout = 24f / fontScale
                val estimatedRowWidth =
                    sizing.readoutSp * fontScale * 1.28f + DELTA_BADGE_RESERVE_DP
                assertTrue(
                    "h=$cardHeightDp fontScale=$fontScale: rowWidth=$estimatedRowWidth > innerW=$innerW",
                    estimatedRowWidth <= innerW
                )
                assertTrue(
                    "h=$cardHeightDp fontScale=$fontScale: readoutSp=${sizing.readoutSp} < minReadout=$minReadout",
                    sizing.readoutSp >= minReadout
                )
            }
        }
    }

    @Test
    fun tinyAndZeroContainers_clampSafelyWithoutNaNOrInversion() {
        listOf(100f to 64f, 0f to 0f).forEach { (w, h) ->
            val stat = computeStatTextSizing(w, h, fontScale = 1f, valueText = "78", unitText = "RPM")
            assertFalse(stat.titleSp.isNaN())
            assertFalse(stat.valueSp.isNaN())
            assertFalse(stat.unitSp.isNaN())
            assertTrue(stat.titleSp > 0f)
            assertTrue(stat.valueSp > 0f)
            assertTrue(stat.unitSp > 0f)
            assertTrue("($w,$h): valueSp=${stat.valueSp} <= unitSp=${stat.unitSp}", stat.valueSp > stat.unitSp)
            assertTrue("($w,$h): valueSp=${stat.valueSp} <= titleSp=${stat.titleSp}", stat.valueSp > stat.titleSp)

            val resH = computeResistanceSizing(w, h, horizontalControls = true, fontScale = 1f)
            val resV = computeResistanceSizing(w, h, horizontalControls = false, fontScale = 1f)
            listOf(resH, resV).forEach { r ->
                assertFalse(r.labelSp.isNaN())
                assertFalse(r.readoutSp.isNaN())
                assertFalse(r.iconDp.isNaN())
                assertTrue(r.labelSp > 0f)
                assertTrue(r.readoutSp > 0f)
                assertTrue(r.iconDp > 0f)
            }
        }
    }
}
