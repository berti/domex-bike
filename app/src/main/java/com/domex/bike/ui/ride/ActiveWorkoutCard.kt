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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
            val compact = hasBoundedHeight && maxHeight < 170.dp
            val horizontalPadding = if (compact) 14.dp else 16.dp
            val verticalPadding = if (compact) 10.dp else 14.dp
            val sectionGap = if (compact) 6.dp else 10.dp
            val innerWidth = (maxWidth - horizontalPadding * 2).coerceAtLeast(120.dp)
            val rowTextSize = if (compact) 13.5.sp else 15.sp
            val pillTextSize = if (compact) 12.sp else 13.sp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (hasBoundedHeight) Modifier.fillMaxHeight() else Modifier)
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                verticalArrangement = Arrangement.spacedBy(sectionGap)
            ) {
                // Top row: Now -> Time left -> Next
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val currentLabel = stringResource(
                            R.string.workout_current_segment,
                            workoutPhaseLabel(currentSegment).uppercase(),
                            activeWorkout.currentEffectiveResistance
                        )
                        Surface(
                            modifier = Modifier.weight(1f, fill = false),
                            shape = RoundedCornerShape(50),
                            color = phaseColor.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = currentLabel,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = pillTextSize,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = phaseColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(
                                    horizontal = if (compact) 8.dp else 10.dp,
                                    vertical = if (compact) 3.dp else 4.dp
                                )
                            )
                        }

                        Text(
                            text = stringResource(
                                R.string.workout_countdown_left,
                                UnitFormatter.formatElapsed(activeWorkout.segmentRemainingSeconds)
                            ),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = rowTextSize,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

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

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .widthIn(max = innerWidth * 0.44f)
                    ) {
                        Text(
                            text = nextText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = pillTextSize,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(
                                horizontal = if (compact) 8.dp else 10.dp,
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

                // Bottom row: Workout title + End button (same prominence as top row)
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
