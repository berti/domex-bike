package com.domex.bike.ui.ride

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.domex.bike.R
import com.domex.bike.prefs.PrimaryStat
import com.domex.bike.prefs.UnitSystem
import com.domex.bike.session.RideSessionState
import com.domex.bike.session.TimerStatus
import com.domex.bike.ui.format.UnitFormatter

internal data class StatDisplay(
    @StringRes val labelRes: Int,
    val value: String,
    @StringRes val unitRes: Int? = null
)

internal fun statDisplayFor(
    stat: PrimaryStat,
    session: RideSessionState,
    unitSystem: UnitSystem
): StatDisplay = when (stat) {
    PrimaryStat.CADENCE -> StatDisplay(
        labelRes = R.string.stat_cadence,
        value = session.telemetry.cadenceRpm.toString(),
        unitRes = R.string.unit_rpm
    )

    PrimaryStat.SPEED -> StatDisplay(
        labelRes = R.string.stat_speed,
        value = UnitFormatter.formatSpeed(session.telemetry.speedKmh, unitSystem),
        unitRes = if (unitSystem == UnitSystem.IMPERIAL) R.string.unit_mph else R.string.unit_kmh
    )

    PrimaryStat.DISTANCE -> StatDisplay(
        labelRes = R.string.stat_distance,
        value = UnitFormatter.formatDistance(session.sessionDistanceKm, unitSystem),
        unitRes = if (unitSystem == UnitSystem.IMPERIAL) R.string.unit_mi else R.string.unit_km
    )

    PrimaryStat.CALORIES -> StatDisplay(
        labelRes = R.string.stat_calories,
        value = session.sessionCalories.toString(),
        unitRes = R.string.unit_kcal
    )

    PrimaryStat.HEART_RATE -> StatDisplay(
        labelRes = R.string.stat_heart_rate,
        value = UnitFormatter.formatHeartRate(session.telemetry.heartRateBpm),
        unitRes = R.string.unit_bpm
    )

    PrimaryStat.POWER -> StatDisplay(
        labelRes = R.string.stat_power,
        value = session.telemetry.estimatedWatts.toString(),
        unitRes = R.string.unit_watts
    )
}

@Composable
fun PrimaryStatCard(
    primaryStat: PrimaryStat,
    session: RideSessionState,
    unitSystem: UnitSystem,
    onCyclePrimaryStat: () -> Unit,
    modifier: Modifier = Modifier,
    cadenceTargetRange: IntRange? = null,
    wideLayout: Boolean = false
) {
    val stat = statDisplayFor(primaryStat, session, unitSystem)
    val tapHint = stringResource(R.string.hint_tap_to_cycle)
    val unitText = stat.unitRes?.let { stringResource(it) }
    val showZoneBar = primaryStat == PrimaryStat.CADENCE && cadenceTargetRange != null

    Card(
        onClick = onCyclePrimaryStat,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        modifier = modifier.semantics {
            onClick(label = tapHint) {
                onCyclePrimaryStat()
                true
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val fontScale = LocalDensity.current.fontScale
            val compactZone = maxHeight < 155.dp
            val effectiveCardWidthDp = if (showZoneBar && wideLayout) {
                maxWidth.value * 0.52f
            } else {
                maxWidth.value
            }
            val effectiveCardHeightDp = if (showZoneBar && !wideLayout) {
                val reserveDp = (if (compactZone) 40f else 48f) * fontScale.coerceIn(1f, 1.4f)
                (maxHeight.value - reserveDp).coerceAtLeast(48f)
            } else {
                maxHeight.value
            }
            val sizing = computeStatTextSizing(
                cardWidthDp = effectiveCardWidthDp,
                cardHeightDp = effectiveCardHeightDp,
                fontScale = fontScale,
                valueText = stat.value,
                unitText = unitText,
                emphasized = true
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = sizing.horizontalPaddingDp.dp,
                        vertical = sizing.verticalPaddingDp.dp
                    )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(stat.labelRes).uppercase(),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = sizing.titleSp.sp,
                            lineHeight = (sizing.titleSp * 1.25f).sp
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (showZoneBar && wideLayout) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier.weight(0.52f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            PrimaryStatReadoutRow(
                                value = stat.value,
                                unitText = unitText,
                                sizing = sizing
                            )
                        }
                        CadenceZoneBar(
                            cadenceRpm = session.telemetry.cadenceRpm,
                            targetRange = cadenceTargetRange,
                            compact = true,
                            modifier = Modifier.weight(0.48f)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        PrimaryStatReadoutRow(
                            value = stat.value,
                            unitText = unitText,
                            sizing = sizing
                        )
                    }
                    if (showZoneBar) {
                        CadenceZoneBar(
                            cadenceRpm = session.telemetry.cadenceRpm,
                            targetRange = cadenceTargetRange,
                            compact = compactZone,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrimaryStatReadoutRow(
    value: String,
    unitText: String?,
    sizing: StatTextSizing
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.displayMedium.copy(
                fontSize = sizing.valueSp.sp,
                lineHeight = (sizing.valueSp * 1.04f).sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline()
        )
        if (unitText != null) {
            Text(
                text = unitText,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = sizing.unitSp.sp,
                    lineHeight = (sizing.unitSp * 1.15f).sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.alignByBaseline()
            )
        }
    }
}

@Composable
fun TimeStatCard(
    elapsedSeconds: Int,
    modifier: Modifier = Modifier,
    workoutRemainingSeconds: Int? = null,
    showWorkoutRemaining: Boolean = true,
    onToggleTimeMode: (() -> Unit)? = null
) {
    val remaining = workoutRemainingSeconds
    val isWorkoutMode = remaining != null
    val canToggleTimeMode = remaining != null && onToggleTimeMode != null
    val displayWorkoutRemaining = remaining != null && showWorkoutRemaining
    val formatted = if (remaining != null && showWorkoutRemaining) {
        UnitFormatter.formatElapsed(remaining)
    } else {
        UnitFormatter.formatElapsed(elapsedSeconds)
    }
    val headerText = when {
        displayWorkoutRemaining -> stringResource(R.string.workout_time_left_label).uppercase()
        isWorkoutMode -> stringResource(R.string.workout_ride_total_label).uppercase()
        else -> stringResource(R.string.stat_total_time).uppercase()
    }
    val subtitleText = if (remaining != null) {
        if (showWorkoutRemaining) {
            "${stringResource(R.string.workout_ride_total_label)} ${UnitFormatter.formatElapsed(elapsedSeconds)}"
        } else {
            stringResource(
                R.string.workout_countdown_left,
                UnitFormatter.formatElapsed(remaining)
            )
        }
    } else {
        null
    }
    val tapHint = stringResource(R.string.hint_tap_to_cycle)

    val cardContent: @Composable () -> Unit = {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val fontScale = LocalDensity.current.fontScale
            val compactTime = maxHeight < 155.dp
            val subtitleSizeSp = if (compactTime) 14f else 16f
            val effectiveHeightDp = if (subtitleText != null) {
                val reserveDp = (if (compactTime) 24f else 28f) * fontScale.coerceIn(1f, 1.4f)
                (maxHeight.value - reserveDp).coerceAtLeast(48f)
            } else {
                maxHeight.value
            }
            val sizing = computeStatTextSizing(
                cardWidthDp = maxWidth.value,
                cardHeightDp = effectiveHeightDp,
                fontScale = fontScale,
                valueText = formatted,
                unitText = null,
                emphasized = true
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = sizing.horizontalPaddingDp.dp,
                        vertical = sizing.verticalPaddingDp.dp
                    )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = headerText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = sizing.titleSp.sp,
                            lineHeight = (sizing.titleSp * 1.25f).sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (canToggleTimeMode) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = sizing.valueSp.sp,
                            lineHeight = (sizing.valueSp * 1.04f).sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (subtitleText != null) {
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = subtitleSizeSp.sp,
                            lineHeight = (subtitleSizeSp * 1.2f).sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (remaining != null && onToggleTimeMode != null) {
        Card(
            onClick = onToggleTimeMode,
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            modifier = modifier.semantics {
                onClick(label = tapHint) {
                    onToggleTimeMode()
                    true
                }
            }
        ) {
            cardContent()
        }
    } else {
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            modifier = modifier
        ) {
            cardContent()
        }
    }
}

@Composable
fun FullStatsGrid(
    session: RideSessionState,
    unitSystem: UnitSystem,
    columns: Int,
    modifier: Modifier = Modifier,
    includeTime: Boolean = true,
    excludedStat: PrimaryStat? = null,
    compact: Boolean = false,
    fillRows: Boolean = false,
    controlsSlot: (@Composable (Modifier) -> Unit)? = null
) {
    val metrics = buildList {
        if (includeTime) {
            add(
                StatDisplay(
                    labelRes = R.string.stat_total_time,
                    value = UnitFormatter.formatElapsed(session.elapsedSeconds),
                    unitRes = null
                )
            )
        }
        PrimaryStat.entries
            .filter { it != excludedStat }
            .forEach { stat ->
                add(statDisplayFor(stat, session, unitSystem))
            }
    }

    val safeColumns = columns.coerceAtLeast(1)
    val items: List<GridCell> = metrics.map { GridCell.Metric(it) } +
        if (controlsSlot != null) listOf(GridCell.Controls(controlsSlot)) else emptyList()
    val rows = items.chunked(safeColumns)
    val spacing = if (compact) 10.dp else 12.dp

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        val fallbackRowHeight = when {
            controlsSlot != null -> 110.dp
            compact -> 96.dp
            else -> 104.dp
        }
        rows.forEach { rowItems ->
            val rowModifier = if (fillRows) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            } else {
                Modifier
                    .fillMaxWidth()
                    .height(fallbackRowHeight)
            }
            Row(
                modifier = rowModifier,
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) {
                rowItems.forEach { cell ->
                    val cellModifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                    when (cell) {
                        is GridCell.Metric -> MetricTileCard(
                            stat = cell.display,
                            modifier = cellModifier
                        )

                        is GridCell.Controls -> cell.content(cellModifier)
                    }
                }
            }
        }
    }
}

private sealed interface GridCell {
    data class Metric(val display: StatDisplay) : GridCell
    data class Controls(val content: @Composable (Modifier) -> Unit) : GridCell
}

@Composable
private fun MetricTileCard(
    stat: StatDisplay,
    modifier: Modifier = Modifier
) {
    val unitText = stat.unitRes?.let { stringResource(it) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = modifier
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val sizing = computeStatTextSizing(
                cardWidthDp = maxWidth.value,
                cardHeightDp = maxHeight.value,
                fontScale = LocalDensity.current.fontScale,
                valueText = stat.value,
                unitText = unitText,
                emphasized = false
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = sizing.horizontalPaddingDp.dp,
                        vertical = sizing.verticalPaddingDp.dp
                    )
            ) {
                Text(
                    text = stringResource(stat.labelRes).uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = sizing.titleSp.sp,
                        lineHeight = (sizing.titleSp * 1.25f).sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stat.value,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = sizing.valueSp.sp,
                                lineHeight = (sizing.valueSp * 1.04f).sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.alignByBaseline()
                        )
                        if (unitText != null) {
                            Text(
                                text = unitText,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = sizing.unitSp.sp,
                                    lineHeight = (sizing.unitSp * 1.15f).sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.alignByBaseline()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SessionControlsRow(
    timerStatus: TimerStatus,
    elapsedSeconds: Int,
    onTogglePause: () -> Unit,
    onResetSession: () -> Unit,
    onRequestResetDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryIcon = if (timerStatus == TimerStatus.RUNNING) {
        Icons.Rounded.Pause
    } else {
        Icons.Rounded.PlayArrow
    }
    val primaryLabelRes = when (timerStatus) {
        TimerStatus.RUNNING -> R.string.action_pause
        TimerStatus.IDLE -> R.string.action_start
        TimerStatus.AUTO_PAUSED,
        TimerStatus.MANUAL_PAUSED -> R.string.action_resume
    }
    val onResetClick = {
        if (elapsedSeconds > 0) {
            onRequestResetDialog()
        } else {
            onResetSession()
        }
    }

    BoxWithConstraints(modifier = modifier) {
        val controlSizing = computeSessionControlSizing(
            cellWidthDp = maxWidth.value,
            cellHeightDp = maxHeight.value,
            fontScale = LocalDensity.current.fontScale
        )
        val buttonTextStyle = MaterialTheme.typography.titleMedium.copy(
            fontSize = controlSizing.labelSp.sp,
            lineHeight = (controlSizing.labelSp * 1.25f).sp
        )
        val iconSize = controlSizing.iconDp.dp
        val iconGap = controlSizing.iconGapDp.dp

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onTogglePause,
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = primaryIcon,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize)
                )
                Spacer(modifier = Modifier.width(iconGap))
                Text(
                    text = stringResource(primaryLabelRes),
                    style = buttonTextStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onResetClick,
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize)
                )
                Spacer(modifier = Modifier.width(iconGap))
                Text(
                    text = stringResource(R.string.action_reset),
                    style = buttonTextStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun ResetSessionDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isWorkoutActive: Boolean = false
) {
    val messageRes = if (isWorkoutActive) {
        R.string.dialog_reset_workout_message
    } else {
        R.string.dialog_reset_message
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.dialog_reset_title))
        },
        text = {
            Text(text = stringResource(messageRes))
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(text = stringResource(R.string.action_confirm_reset))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
internal fun EndWorkoutDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.dialog_end_workout_title))
        },
        text = {
            Text(text = stringResource(R.string.dialog_end_workout_message))
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(text = stringResource(R.string.action_end_workout))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_keep_riding))
            }
        }
    )
}
