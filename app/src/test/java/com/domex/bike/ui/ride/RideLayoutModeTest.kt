package com.domex.bike.ui.ride

import androidx.compose.material3.windowsizeclass.WindowHeightSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RideLayoutModeTest {
    @Test fun compactWidth_resolvesToPortraitPhone() {
        assertEquals(
            RideLayoutMode.PORTRAIT_PHONE,
            resolveRideLayoutMode(WindowWidthSizeClass.Compact, WindowHeightSizeClass.Medium)
        )
        assertEquals(
            RideLayoutMode.PORTRAIT_PHONE,
            resolveRideLayoutMode(WindowWidthSizeClass.Compact, WindowHeightSizeClass.Expanded)
        )
    }

    @Test fun wideButCompactHeight_resolvesToLandscapePhone() {
        assertEquals(
            RideLayoutMode.LANDSCAPE_PHONE,
            resolveRideLayoutMode(WindowWidthSizeClass.Medium, WindowHeightSizeClass.Compact)
        )
        assertEquals(
            RideLayoutMode.LANDSCAPE_PHONE,
            resolveRideLayoutMode(WindowWidthSizeClass.Expanded, WindowHeightSizeClass.Compact)
        )
    }

    @Test fun wideAndTall_resolvesToTablet() {
        assertEquals(
            RideLayoutMode.TABLET,
            resolveRideLayoutMode(WindowWidthSizeClass.Medium, WindowHeightSizeClass.Medium)
        )
        assertEquals(
            RideLayoutMode.TABLET,
            resolveRideLayoutMode(WindowWidthSizeClass.Expanded, WindowHeightSizeClass.Expanded)
        )
    }

    @Test fun portraitTablet_closesClippingWindowBetween620And719dp() {
        listOf(620f, 660f, 704f, 719f).forEach { height ->
            val config = resolveTabletLayoutConfig(innerWidthDp = 560f, innerHeightDp = height)
            assertTrue("Expected portrait tablet at height=$height", config.isPortrait)
            assertTrue("Expected scroll fallback at height=$height", config.useScrollFallback)
            assertTrue("Expected horizontal resistance at height=$height", config.horizontalResistance)
        }

        val at720 = resolveTabletLayoutConfig(innerWidthDp = 560f, innerHeightDp = 720f)
        assertTrue(at720.isPortrait)
        assertFalse(at720.useScrollFallback)
        assertTrue(at720.horizontalResistance)

        val at860 = resolveTabletLayoutConfig(innerWidthDp = 600f, innerHeightDp = 860f)
        assertTrue(at860.isPortrait)
        assertFalse(at860.useScrollFallback)
        assertFalse(at860.horizontalResistance)
    }

    @Test fun landscapePhone_scrollsBelow236dpInnerHeight() {
        assertTrue(shouldScrollLandscapePhone(208f))
        assertTrue(shouldScrollLandscapePhone(235f))
        assertFalse(shouldScrollLandscapePhone(236f))
        assertFalse(shouldScrollLandscapePhone(280f))
    }

    @Test fun landscapeTablet_scrollsBelow476dpWithStackedResistance() {
        listOf(220f, 316f, 340f, 360f, 475f).forEach { height ->
            val config = resolveTabletLayoutConfig(innerWidthDp = 800f, innerHeightDp = height)
            assertFalse("Expected landscape tablet at height=$height", config.isPortrait)
            assertFalse("Expected stacked resistance at height=$height", config.horizontalResistance)
            assertTrue("Expected scroll fallback at height=$height", config.useScrollFallback)
        }

        val at476 = resolveTabletLayoutConfig(innerWidthDp = 800f, innerHeightDp = 476f)
        assertFalse(at476.isPortrait)
        assertFalse(at476.horizontalResistance)
        assertFalse(at476.useScrollFallback)

        val roomy = resolveTabletLayoutConfig(innerWidthDp = 1024f, innerHeightDp = 700f)
        assertFalse(roomy.isPortrait)
        assertFalse(roomy.horizontalResistance)
        assertFalse(roomy.useScrollFallback)
    }
}
