package com.domex.bike.ui.ride

import androidx.compose.material3.windowsizeclass.WindowHeightSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import org.junit.Assert.assertEquals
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
}
