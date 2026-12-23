package com.domex.bike.ui.workout

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import com.domex.bike.protocol.DomyosProtocol
import com.domex.bike.workout.WorkoutPhase
import com.domex.bike.workout.WorkoutSegment

@Composable
fun WorkoutProfileChart(
    segments: List<WorkoutSegment>,
    effectiveResistanceAt: (Int) -> Int,
    progressFraction: Float? = null,
    activeSegmentIndex: Int? = null,
    showGridLines: Boolean = false,
    modifier: Modifier = Modifier
) {
    val warmupRestColor = MaterialTheme.colorScheme.secondary
    val steadyTempoColor = MaterialTheme.colorScheme.primary
    val climbHardColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val playheadColor = MaterialTheme.colorScheme.onSurface

    val barColors = segments.map { segment ->
        when (segment.phase) {
            WorkoutPhase.WARMUP,
            WorkoutPhase.RECOVERY,
            WorkoutPhase.COOLDOWN -> warmupRestColor

            WorkoutPhase.STEADY,
            WorkoutPhase.TEMPO -> steadyTempoColor

            WorkoutPhase.CLIMB,
            WorkoutPhase.HARD -> climbHardColor
        }
    }

    Canvas(modifier = modifier.clipToBounds()) {
        if (segments.isEmpty() || size.width <= 0f || size.height <= 0f) return@Canvas
        val totalDuration = segments.sumOf { it.durationSeconds }
        if (totalDuration <= 0) return@Canvas

        val maxLevel = DomyosProtocol.MAX_RESISTANCE.toFloat()
        val topPadding = if (progressFraction != null) 4.dp.toPx() else 0f
        val chartHeight = (size.height - topPadding).coerceAtLeast(1f)
        val chartBottom = size.height

        if (showGridLines) {
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            val gridLevels = listOf(5, 10, 15)
            gridLevels.forEach { level ->
                val y = chartBottom - (level / maxLevel) * chartHeight
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashEffect
                )
            }
        }

        val maxGapPx = 2.dp.toPx()
        val adaptiveGapPx = if (segments.size > 1) {
            minOf(maxGapPx, (size.width / segments.size) * 0.18f)
        } else {
            0f
        }
        val totalGapWidth = adaptiveGapPx * (segments.size - 1)
        val availableBarWidth = (size.width - totalGapWidth).coerceAtLeast(segments.size.toFloat())
        val cornerRadiusPx = minOf(4.dp.toPx(), chartHeight * 0.12f)

        var x = 0f
        segments.forEachIndexed { index, segment ->
            val weight = segment.durationSeconds.toFloat() / totalDuration.toFloat()
            val rawWidth = availableBarWidth * weight
            val barWidth = rawWidth.coerceAtLeast(1f)
            val level = effectiveResistanceAt(index)
                .coerceIn(DomyosProtocol.MIN_RESISTANCE, DomyosProtocol.MAX_RESISTANCE)
            val heightFraction = level.toFloat() / maxLevel
            val barHeight = (chartHeight * heightFraction).coerceAtLeast(3.dp.toPx())
            val barTop = chartBottom - barHeight

            val alpha = if (activeSegmentIndex != null) {
                when {
                    index < activeSegmentIndex -> 0.28f
                    index == activeSegmentIndex -> 1.0f
                    else -> 0.56f
                }
            } else {
                0.92f
            }

            val color = barColors[index].copy(alpha = alpha)
            val effectiveCorner = minOf(cornerRadiusPx, barWidth / 2f, barHeight / 2f)

            val barRect = Size(barWidth, barHeight)
            val topLeft = Offset(x, barTop)

            if (effectiveCorner > 0.5f) {
                val clip = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = topLeft.x,
                            top = topLeft.y,
                            right = topLeft.x + barRect.width,
                            bottom = topLeft.y + barRect.height,
                            topLeftCornerRadius = CornerRadius(effectiveCorner, effectiveCorner),
                            topRightCornerRadius = CornerRadius(effectiveCorner, effectiveCorner),
                            bottomLeftCornerRadius = CornerRadius.Zero,
                            bottomRightCornerRadius = CornerRadius.Zero
                        )
                    )
                }
                clipPath(clip) {
                    drawRect(color = color, topLeft = topLeft, size = barRect)
                }
            } else {
                drawRect(color = color, topLeft = topLeft, size = barRect)
            }

            x += rawWidth + adaptiveGapPx
        }

        if (progressFraction != null) {
            val clamped = progressFraction.coerceIn(0f, 1f)
            val playheadX = (clamped * size.width).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
            drawLine(
                color = playheadColor,
                start = Offset(playheadX, topPadding),
                end = Offset(playheadX, chartBottom),
                strokeWidth = 2.dp.toPx()
            )
            drawCircle(
                color = playheadColor,
                radius = 3.5.dp.toPx(),
                center = Offset(playheadX, topPadding)
            )
        }
    }
}
