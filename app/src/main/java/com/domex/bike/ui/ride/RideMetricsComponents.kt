package com.domex.bike.ui.ride

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    compact: Boolean = false
) {
    val stat = statDisplayFor(primaryStat, session, unitSystem)
    val tapHint = stringResource(R.string.hint_tap_to_cycle)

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
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = if (compact) 12.dp else 14.dp, vertical = if (compact) 10.dp else 14.dp)
        ) {
            val wideCard = maxWidth >= 180.dp
            val valueFontSize = when {
                compact && wideCard -> 36.sp
                compact -> 30.sp
                wideCard -> 44.sp
                stat.value.length >= 4 -> 32.sp
                else -> 38.sp
            }
            val unitStyle = if (wideCard) {
                MaterialTheme.typography.titleMedium
            } else {
                MaterialTheme.typography.labelLarge
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(stat.labelRes).uppercase(),
                        style = MaterialTheme.typography.labelMedium,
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

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = stat.value,
                        style = (if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium)
                            .copy(
                                fontSize = valueFontSize,
                                lineHeight = valueFontSize * 1.1f,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1
                    )
                    if (stat.unitRes != null) {
                        Text(
                            text = stringResource(stat.unitRes),
                            style = unitStyle,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = if (compact) 4.dp else 5.dp)
                        )
                    }
                }

                if (!compact) {
                    Text(
                        text = tapHint,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun TimeStatCard(
    elapsedSeconds: Int,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val formatted = UnitFormatter.formatElapsed(elapsedSeconds)
    val isLongDuration = formatted.length > 5

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = modifier
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = if (compact) 12.dp else 14.dp, vertical = if (compact) 10.dp else 14.dp)
        ) {
            val wideCard = maxWidth >= 180.dp
            val fontSize = when {
                isLongDuration && compact && !wideCard -> 24.sp
                isLongDuration && compact -> 28.sp
                isLongDuration && wideCard -> 36.sp
                isLongDuration -> 28.sp
                compact && wideCard -> 36.sp
                compact -> 32.sp
                wideCard -> 44.sp
                else -> 36.sp
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.stat_total_time).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = formatted,
                    style = (if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium)
                        .copy(
                            fontSize = fontSize,
                            lineHeight = fontSize * 1.1f,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )

                if (!compact) {
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }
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
                            compact = compact,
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
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 10.dp else 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(stat.labelRes).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val isLongTime = stat.value.length > 5 && stat.unitRes == null
                Text(
                    text = stat.value,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = when {
                            isLongTime && compact -> 20.sp
                            isLongTime -> 24.sp
                            compact -> 24.sp
                            else -> 28.sp
                        },
                        lineHeight = if (compact) 28.sp else 34.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                if (stat.unitRes != null) {
                    Text(
                        text = stringResource(stat.unitRes),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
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
    modifier: Modifier = Modifier,
    stacked: Boolean = false
) {
    var showResetDialog by rememberSaveable { mutableStateOf(false) }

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
            showResetDialog = true
        } else {
            onResetSession()
        }
    }

    if (stacked) {
        Column(
            modifier = modifier,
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
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(primaryLabelRes),
                    style = MaterialTheme.typography.labelLarge,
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
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.action_reset),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    } else {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onTogglePause,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
            ) {
                Icon(
                    imageVector = primaryIcon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(primaryLabelRes),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onResetClick,
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_reset),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = {
                Text(text = stringResource(R.string.dialog_reset_title))
            },
            text = {
                Text(text = stringResource(R.string.dialog_reset_message))
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetDialog = false
                        onResetSession()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(text = stringResource(R.string.action_confirm_reset))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
