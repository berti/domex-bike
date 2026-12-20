package com.domex.bike.ui.ride

import androidx.compose.material3.windowsizeclass.WindowHeightSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass

enum class RideLayoutMode {
    PORTRAIT_PHONE,
    LANDSCAPE_PHONE,
    TABLET
}

fun resolveRideLayoutMode(
    widthSizeClass: WindowWidthSizeClass,
    heightSizeClass: WindowHeightSizeClass
): RideLayoutMode = when {
    widthSizeClass == WindowWidthSizeClass.Compact -> RideLayoutMode.PORTRAIT_PHONE
    heightSizeClass == WindowHeightSizeClass.Compact -> RideLayoutMode.LANDSCAPE_PHONE
    else -> RideLayoutMode.TABLET
}
