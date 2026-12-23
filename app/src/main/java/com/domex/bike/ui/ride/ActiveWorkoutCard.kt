package com.domex.bike.ui.ride

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.domex.bike.R
import com.domex.bike.ui.format.UnitFormatter
import com.domex.bike.ui.workout.WorkoutProfileChart
import com.domex.bike.ui.workout.workoutPhaseColor
import com.domex.bike.ui.workout.workoutPhaseLabel
import com.domex.bike.ui.workout.workoutPhaseLabelRes
import com.domex.bike.ui.workout.workoutPresetTitleRes
import com.domex.bike.workout.ActiveWorkoutState

@Composable
fun ActiveWorkoutCard(
    activeWorkout: ActiveWorkoutState,
    onEndClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val plan = activeWorkout.plan
    val currentSegment = activeWorkout.currentSegment
    val nextSegment = activeWorkout.nextSegment
    val phaseColor = workoutPhaseColor(currentSegment.phase)
    val totalDuration = plan.totalDurationSeconds.coerceAtLeast(1)
    val progressFraction = (activeWorkout.workoutElapsedSeconds.toFloat() / totalDuration.toFloat())
        .coerceIn(0f, 1f)

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
        ) {
            val hasBoundedHeight = constraints.hasBoundedHeight
            val compact = hasBoundedHeight && maxHeight < 210.dp
            val horizontalPadding = if (compact) 14.dp else 16.dp
            val verticalPadding = if (compact) 10.dp else 14.dp
            val sectionGap = if (compact) 6.dp else 8.dp
            val rowTextSize = if (compact) 14.sp else 15.sp
            val pillTextSize = if (compact) 12.5.sp else 13.5.sp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (hasBoundedHeight) Modifier.fillMaxHeight() else Modifier)
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                verticalArrangement = Arrangement.spacedBy(sectionGap)
            ) {
                // Header: opposite corners on 1 row when both pills fit; wraps cleanly to 2 rows otherwise
                val currentLabel = stringResource(
                    R.string.workout_current_segment,
                    workoutPhaseLabel(currentSegment).uppercase(),
                    activeWorkout.currentEffectiveResistance
                )
                val countdownText = stringResource(
                    R.string.workout_countdown_left,
                    UnitFormatter.formatElapsed(activeWorkout.segmentRemainingSeconds)
                )
                val nextText = if (nextSegment != null) {
                    val nextEffective = activeWorkout.effectiveResistanceFor(
                        activeWorkout.currentSegmentIndex + 1
                    )
                    stringResource(
                        R.string.workout_next_segment,
                        stringResource(workoutPhaseLabelRes(nextSegment.phase)),
                        nextEffective
                    )
                } else {
                    stringResource(R.string.workout_final_segment)
                }

                AdaptiveHeaderRow(
                    horizontalGap = 8.dp,
                    verticalGap = if (compact) 4.dp else 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = phaseColor.copy(alpha = 0.18f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(
                                horizontal = if (compact) 10.dp else 12.dp,
                                vertical = if (compact) 3.dp else 4.dp
                            )
                        ) {
                            Text(
                                text = currentLabel,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = pillTextSize,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = phaseColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = "·",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = pillTextSize,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = phaseColor.copy(alpha = 0.7f),
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = countdownText,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = pillTextSize,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = phaseColor,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Text(
                            text = nextText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = pillTextSize,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(
                                horizontal = if (compact) 9.dp else 11.dp,
                                vertical = if (compact) 3.dp else 4.dp
                            )
                        )
                    }
                }

                // Middle: Live profile chart
                val chartModifier = if (hasBoundedHeight) {
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 36.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .height(88.dp)
                }

                WorkoutProfileChart(
                    segments = plan.segments,
                    effectiveResistanceAt = { index -> activeWorkout.effectiveResistanceFor(index) },
                    progressFraction = progressFraction,
                    activeSegmentIndex = activeWorkout.currentSegmentIndex,
                    showGridLines = !compact,
                    modifier = chartModifier
                )

                // Bottom row: Workout title + End button (same text size as top row)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(workoutPresetTitleRes(plan.presetId)),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = rowTextSize,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Box(
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(role = Role.Button, onClick = onEndClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.heightIn(min = if (compact) 28.dp else 32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(R.string.action_end_workout_short),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = if (compact) 13.sp else 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(
                                        horizontal = if (compact) 12.dp else 14.dp,
                                        vertical = if (compact) 4.dp else 6.dp
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Places two header pills on opposite ends of a single row when both fit within [maxWidth],
 * and wraps the second pill onto a second row cleanly otherwise.
 */
@Composable
private fun AdaptiveHeaderRow(
    horizontalGap: Dp,
    verticalGap: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier
    ) { measurables, constraints ->
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(looseConstraints) }
        if (placeables.isEmpty()) {
            return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        }
        if (placeables.size == 1) {
            val first = placeables[0]
            val width = maxOf(constraints.minWidth, first.width)
            return@Layout layout(width, first.height) {
                first.placeRelative(0, 0)
            }
        }

        val first = placeables[0]
        val second = placeables[1]
        val hGapPx = horizontalGap.roundToPx()
        val vGapPx = verticalGap.roundToPx()
        val availableWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            first.width + hGapPx + second.width
        }

        if (first.width + hGapPx + second.width <= availableWidth) {
            val rowHeight = maxOf(first.height, second.height)
            layout(availableWidth, rowHeight) {
                first.placeRelative(0, (rowHeight - first.height) / 2)
                second.placeRelative(
                    availableWidth - second.width,
                    (rowHeight - second.height) / 2
                )
            }
        } else {
            val totalHeight = first.height + vGapPx + second.height
            layout(availableWidth, totalHeight) {
                first.placeRelative(0, 0)
                second.placeRelative(0, first.height + vGapPx)
            }
        }
    }
}
