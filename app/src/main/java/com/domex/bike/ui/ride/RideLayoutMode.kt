package com.domex.bike.ui.ride

import androidx.compose.material3.windowsizeclass.WindowHeightSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass

enum class RideLayoutMode {
    PORTRAIT_PHONE,
    LANDSCAPE_PHONE,
    TABLET
}

internal const val LANDSCAPE_PHONE_MIN_INNER_HEIGHT_DP = 236f
internal const val PORTRAIT_TABLET_SCROLL_THRESHOLD_DP = 720f
internal const val PORTRAIT_TABLET_HORIZONTAL_RESISTANCE_THRESHOLD_DP = 860f
internal const val LANDSCAPE_TABLET_HORIZONTAL_RESISTANCE_THRESHOLD_DP = 360f
internal const val LANDSCAPE_TABLET_SCROLL_THRESHOLD_DP = 236f

internal data class TabletLayoutConfig(
    val isPortrait: Boolean,
    val horizontalResistance: Boolean,
    val useScrollFallback: Boolean
)

fun resolveRideLayoutMode(
    widthSizeClass: WindowWidthSizeClass,
    heightSizeClass: WindowHeightSizeClass
): RideLayoutMode = when {
    widthSizeClass == WindowWidthSizeClass.Compact -> RideLayoutMode.PORTRAIT_PHONE
    heightSizeClass == WindowHeightSizeClass.Compact -> RideLayoutMode.LANDSCAPE_PHONE
    else -> RideLayoutMode.TABLET
}

internal fun shouldScrollLandscapePhone(innerHeightDp: Float): Boolean =
    innerHeightDp < LANDSCAPE_PHONE_MIN_INNER_HEIGHT_DP

internal fun resolveTabletLayoutConfig(
    innerWidthDp: Float,
    innerHeightDp: Float
): TabletLayoutConfig {
    val isPortrait = innerHeightDp > innerWidthDp
    return if (isPortrait) {
        TabletLayoutConfig(
            isPortrait = true,
            horizontalResistance = innerHeightDp < PORTRAIT_TABLET_HORIZONTAL_RESISTANCE_THRESHOLD_DP,
            useScrollFallback = innerHeightDp < PORTRAIT_TABLET_SCROLL_THRESHOLD_DP
        )
    } else {
        TabletLayoutConfig(
            isPortrait = false,
            horizontalResistance = innerHeightDp < LANDSCAPE_TABLET_HORIZONTAL_RESISTANCE_THRESHOLD_DP,
            useScrollFallback = innerHeightDp < LANDSCAPE_TABLET_SCROLL_THRESHOLD_DP
        )
    }
}
