package com.domex.bike.ui.ride

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.domex.bike.R

internal const val CADENCE_ZONE_PADDING_RPM = 20

internal fun computeCadenceMarkerFraction(
    cadenceRpm: Int,
    targetRange: IntRange
): Float {
    val safeStart = minOf(targetRange.first, targetRange.last)
    val safeEnd = maxOf(targetRange.first, targetRange.last)
    val minBound = safeStart - CADENCE_ZONE_PADDING_RPM
    val maxBound = safeEnd + CADENCE_ZONE_PADDING_RPM
    val span = (maxBound - minBound).coerceAtLeast(1)
    return ((cadenceRpm - minBound).toFloat() / span.toFloat()).coerceIn(0f, 1f)
}

@Composable
fun CadenceZoneBar(
    cadenceRpm: Int,
    targetRange: IntRange,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val safeStart = minOf(targetRange.first, targetRange.last)
    val safeEnd = maxOf(targetRange.first, targetRange.last)
    val normalizedRange = safeStart..safeEnd

    val trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.22f)
    val targetBandColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.70f)
    val haloColor = MaterialTheme.colorScheme.primaryContainer
    val markerColor = when {
        cadenceRpm < safeStart -> MaterialTheme.colorScheme.primary
        cadenceRpm > safeEnd -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }

    val bandStartFraction = computeCadenceMarkerFraction(safeStart, normalizedRange)
    val bandEndFraction = computeCadenceMarkerFraction(safeEnd, normalizedRange)
    val markerFraction = computeCadenceMarkerFraction(cadenceRpm, normalizedRange)

    val trackHeight = if (compact) 6.dp else 8.dp
    val dotRadius = if (compact) 5.dp else 6.dp
    val haloWidth = 1.5.dp
    val canvasHeight = if (compact) 14.dp else 16.dp
    val labelSize = if (compact) 14.sp else 16.sp

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(canvasHeight)
        ) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val dotRadiusPx = dotRadius.toPx()
            val haloRadiusPx = dotRadiusPx + haloWidth.toPx()
            val edgePaddingPx = haloRadiusPx.coerceAtMost(size.width / 4f)
            val usableWidth = (size.width - 2f * edgePaddingPx).coerceAtLeast(1f)
            val trackHeightPx = trackHeight.toPx().coerceAtMost(size.height)
            val trackTop = (size.height - trackHeightPx) / 2f
            val trackCorner = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f)

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(edgePaddingPx, trackTop),
                size = Size(usableWidth, trackHeightPx),
                cornerRadius = trackCorner
            )

            val bandLeft = edgePaddingPx + bandStartFraction * usableWidth
            val bandRight = edgePaddingPx + bandEndFraction * usableWidth
            val bandWidth = (bandRight - bandLeft).coerceAtLeast(trackHeightPx)
            drawRoundRect(
                color = targetBandColor,
                topLeft = Offset(bandLeft, trackTop),
                size = Size(bandWidth, trackHeightPx),
                cornerRadius = trackCorner
            )

            val markerX = edgePaddingPx + markerFraction * usableWidth
            val centerY = size.height / 2f
            drawCircle(
                color = haloColor,
                radius = haloRadiusPx,
                center = Offset(markerX, centerY)
            )
            drawCircle(
                color = markerColor,
                radius = dotRadiusPx,
                center = Offset(markerX, centerY)
            )
        }

        Text(
            text = stringResource(R.string.workout_cadence_target_range, safeStart, safeEnd),
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = labelSize,
                lineHeight = (labelSize.value * 1.15f).sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
