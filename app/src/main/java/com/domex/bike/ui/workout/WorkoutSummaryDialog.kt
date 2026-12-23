package com.domex.bike.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.domex.bike.R
import com.domex.bike.prefs.UnitSystem
import com.domex.bike.ui.format.UnitFormatter
import com.domex.bike.workout.WorkoutSummary
import java.util.Locale

@Composable
fun WorkoutSummaryDialog(
    summary: WorkoutSummary,
    unitSystem: UnitSystem,
    onNewWorkout: () -> Unit,
    onDismiss: () -> Unit
) {
    val badgeBg = if (summary.completed) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val badgeFg = if (summary.completed) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val badgeIcon = if (summary.completed) Icons.Rounded.CheckCircle else Icons.Rounded.Flag
    val badgeLabel = if (summary.completed) {
        stringResource(R.string.workout_summary_complete_badge)
    } else {
        stringResource(R.string.workout_summary_ended_badge)
    }

    val distanceUnit = stringResource(
        if (unitSystem == UnitSystem.IMPERIAL) R.string.unit_mi else R.string.unit_km
    )
    val distanceValue = stringResource(
        R.string.workout_summary_value_unit,
        UnitFormatter.formatDistance(summary.distanceKm, unitSystem),
        distanceUnit
    )
    val cadenceValue = stringResource(
        R.string.workout_summary_value_unit,
        summary.averageCadenceRpm.toString(),
        stringResource(R.string.unit_rpm)
    )
    val resistanceValue = String.format(Locale.US, "%.1f", summary.averageResistance)
    val caloriesValue = stringResource(
        R.string.workout_summary_value_unit,
        summary.calories.toString(),
        stringResource(R.string.unit_kcal)
    )
    val powerValue = stringResource(
        R.string.workout_summary_value_unit,
        summary.averageEstimatedWatts.toString(),
        stringResource(R.string.unit_watts)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = badgeFg
                        )
                    }
                }
                Text(
                    text = stringResource(workoutPresetTitleRes(summary.presetId)),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(
                        R.string.workout_summary_elapsed_of_planned,
                        stringResource(workoutDifficultyLabelRes(summary.difficulty)),
                        UnitFormatter.formatElapsed(summary.elapsedSeconds),
                        UnitFormatter.formatElapsed(summary.plannedDurationSeconds)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SummaryMetricTile(
                        label = stringResource(R.string.workout_summary_duration),
                        value = UnitFormatter.formatElapsed(summary.elapsedSeconds),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    SummaryMetricTile(
                        label = stringResource(R.string.workout_summary_distance),
                        value = distanceValue,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SummaryMetricTile(
                        label = stringResource(R.string.workout_summary_avg_cadence),
                        value = cadenceValue,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    SummaryMetricTile(
                        label = stringResource(R.string.workout_summary_avg_resistance),
                        value = resistanceValue,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SummaryMetricTile(
                        label = stringResource(R.string.workout_summary_calories),
                        value = caloriesValue,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    SummaryMetricTile(
                        label = stringResource(R.string.workout_summary_avg_power),
                        value = powerValue,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onNewWorkout) {
                Text(text = stringResource(R.string.action_new_workout))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_back_to_free_ride))
            }
        }
    )
}

@Composable
private fun SummaryMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
