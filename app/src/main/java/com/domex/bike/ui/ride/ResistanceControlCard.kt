package com.domex.bike.ui.ride

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.domex.bike.R
import com.domex.bike.protocol.DomyosProtocol
import kotlin.math.roundToInt

private const val RESISTANCE_STEPS =
    DomyosProtocol.MAX_RESISTANCE - DomyosProtocol.MIN_RESISTANCE - 1

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResistanceControlCard(
    targetResistance: Int,
    reportedResistance: Int,
    enabled: Boolean,
    horizontalControls: Boolean,
    onStepResistance: (Int) -> Unit,
    onSetResistance: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showSlider: Boolean = true,
    plannedResistanceDelta: Int? = null
) {
    val minResistance = DomyosProtocol.MIN_RESISTANCE
    val maxResistance = DomyosProtocol.MAX_RESISTANCE

    var dragValue by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(enabled, showSlider) {
        if (!enabled || !showSlider) {
            dragValue = null
        }
    }

    val displayedLevel = (dragValue?.roundToInt() ?: targetResistance)
        .coerceIn(minResistance, maxResistance)
    val showAdjustingHint = displayedLevel != reportedResistance
    val canDecrease = enabled && targetResistance > minResistance
    val canIncrease = enabled && targetResistance < maxResistance
    val resistanceLabel = stringResource(R.string.label_resistance)
    val interactionSource = remember { MutableInteractionSource() }
    val activeDelta = plannedResistanceDelta?.takeIf { it != 0 }

    val sliderColors = SliderDefaults.colors(
        thumbColor = MaterialTheme.colorScheme.primary,
        activeTrackColor = MaterialTheme.colorScheme.primary,
        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.6f),
        inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
        disabledThumbColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        disabledActiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f),
        disabledInactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    )

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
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
            val cardMaxHeight = maxHeight
            val tightVertical = horizontalControls || !showSlider || (hasBoundedHeight && cardMaxHeight < 300.dp)
            val sizing = computeResistanceSizing(
                cardWidthDp = maxWidth.value,
                cardHeightDp = if (hasBoundedHeight) cardMaxHeight.value else 360f,
                horizontalControls = horizontalControls,
                fontScale = LocalDensity.current.fontScale,
                showSlider = showSlider
            )
            val buttonWeight = if (showSlider) 0.31f else 0.27f
            val centerWeight = if (showSlider) 0.38f else 0.46f

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (hasBoundedHeight) Modifier.fillMaxHeight() else Modifier)
                    .weightOrWrapPadding(horizontalControls || !showSlider),
                verticalArrangement = Arrangement.spacedBy(if (tightVertical) 8.dp else 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = resistanceLabel.uppercase(),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = sizing.labelSp.sp,
                            lineHeight = (sizing.labelSp * 1.25f).sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (horizontalControls) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (hasBoundedHeight) Modifier.weight(1f) else Modifier),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val stepButtonHeightModifier = if (hasBoundedHeight) {
                            Modifier
                                .fillMaxHeight()
                                .heightIn(min = if (showSlider) 96.dp else 56.dp)
                        } else {
                            Modifier.height(if (showSlider) 112.dp else 88.dp)
                        }
                        ResistanceStepButton(
                            isIncrease = false,
                            enabled = canDecrease,
                            iconSizeDp = sizing.iconDp,
                            onClick = { onStepResistance(-1) },
                            modifier = Modifier
                                .weight(buttonWeight)
                                .then(stepButtonHeightModifier)
                        )

                        Column(
                            modifier = Modifier.weight(centerWeight),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            ResistanceReadout(
                                level = displayedLevel,
                                enabled = enabled,
                                fontSizeSp = sizing.readoutSp,
                                delta = activeDelta,
                                deltaFontSizeSp = sizing.hintSp
                            )
                            AdjustingHintSlot(
                                showHint = showAdjustingHint,
                                reportedResistance = reportedResistance,
                                targetResistance = displayedLevel,
                                enabled = enabled,
                                fontSizeSp = sizing.hintSp,
                                slotHeightDp = sizing.hintHeightDp
                            )
                        }

                        ResistanceStepButton(
                            isIncrease = true,
                            enabled = canIncrease,
                            iconSizeDp = sizing.iconDp,
                            onClick = { onStepResistance(1) },
                            modifier = Modifier
                                .weight(buttonWeight)
                                .then(stepButtonHeightModifier)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (hasBoundedHeight) Modifier.weight(0.42f) else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        ResistanceReadout(
                            level = displayedLevel,
                            enabled = enabled,
                            fontSizeSp = sizing.readoutSp,
                            delta = activeDelta,
                            deltaFontSizeSp = sizing.hintSp
                        )
                        AdjustingHintSlot(
                            showHint = showAdjustingHint,
                            reportedResistance = reportedResistance,
                            targetResistance = displayedLevel,
                            enabled = enabled,
                            fontSizeSp = sizing.hintSp,
                            slotHeightDp = sizing.hintHeightDp
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (hasBoundedHeight) {
                                    Modifier.weight(0.58f)
                                } else {
                                    Modifier.height(if (showSlider) 136.dp else 104.dp)
                                }
                            ),
                        horizontalArrangement = Arrangement.spacedBy(if (showSlider) 16.dp else 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ResistanceStepButton(
                            isIncrease = false,
                            enabled = canDecrease,
                            iconSizeDp = sizing.iconDp,
                            onClick = { onStepResistance(-1) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = if (showSlider) 96.dp else 56.dp)
                        )
                        ResistanceStepButton(
                            isIncrease = true,
                            enabled = canIncrease,
                            iconSizeDp = sizing.iconDp,
                            onClick = { onStepResistance(1) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = if (showSlider) 96.dp else 56.dp)
                        )
                    }
                }

                if (showSlider) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Slider(
                            value = dragValue ?: targetResistance.toFloat(),
                            onValueChange = { raw -> dragValue = raw },
                            onValueChangeFinished = {
                                val selected = dragValue?.roundToInt()
                                    ?.coerceIn(minResistance, maxResistance)
                                dragValue = null
                                if (selected != null) {
                                    onSetResistance(selected)
                                }
                            },
                            valueRange = minResistance.toFloat()..maxResistance.toFloat(),
                            steps = RESISTANCE_STEPS,
                            enabled = enabled,
                            interactionSource = interactionSource,
                            colors = sliderColors,
                            thumb = {
                                SliderDefaults.Thumb(
                                    interactionSource = interactionSource,
                                    colors = sliderColors,
                                    enabled = enabled,
                                    thumbSize = DpSize(width = 28.dp, height = 38.dp)
                                )
                            },
                            track = { sliderState ->
                                SliderDefaults.Track(
                                    sliderState = sliderState,
                                    modifier = Modifier.height(14.dp),
                                    colors = sliderColors,
                                    enabled = enabled
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = resistanceLabel
                                }
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = minResistance.toString(),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = sizing.endLabelSp.sp,
                                    lineHeight = (sizing.endLabelSp * 1.25f).sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = maxResistance.toString(),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = sizing.endLabelSp.sp,
                                    lineHeight = (sizing.endLabelSp * 1.25f).sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.weightOrWrapPadding(compact: Boolean): Modifier =
    this.padding(
        horizontal = if (compact) 16.dp else 20.dp,
        vertical = if (compact) 12.dp else 18.dp
    )

@Composable
private fun ResistanceReadout(
    level: Int,
    enabled: Boolean,
    fontSizeSp: Float,
    delta: Int? = null,
    deltaFontSizeSp: Float
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = level.toString(),
            style = MaterialTheme.typography.displayLarge.copy(
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.04f).sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = if (enabled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            },
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false
        )
        if (delta != null && delta != 0) {
            val deltaLabel = if (delta > 0) "+$delta" else delta.toString()
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.alpha(if (enabled) 1f else 0.55f)
            ) {
                Text(
                    text = deltaLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = deltaFontSizeSp.sp,
                        lineHeight = (deltaFontSizeSp * 1.2f).sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun AdjustingHintSlot(
    showHint: Boolean,
    reportedResistance: Int,
    targetResistance: Int,
    enabled: Boolean,
    fontSizeSp: Float,
    slotHeightDp: Float
) {
    Box(
        modifier = Modifier
            .height(slotHeightDp.dp)
            .alpha(if (enabled) 1f else 0.55f),
        contentAlignment = Alignment.Center
    ) {
        if (showHint) {
            Text(
                text = stringResource(
                    R.string.resistance_bike_adjusting,
                    reportedResistance,
                    targetResistance
                ),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 1.25f).sp,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ResistanceStepButton(
    isIncrease: Boolean,
    enabled: Boolean,
    iconSizeDp: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val icon = if (isIncrease) Icons.Rounded.Add else Icons.Rounded.Remove
    val contentDesc = stringResource(
        if (isIncrease) R.string.cd_increase_resistance else R.string.cd_decrease_resistance
    )
    val colorScheme = MaterialTheme.colorScheme
    val isLightTheme = colorScheme.background.luminance() > 0.5f

    val containerColor = when {
        isIncrease -> colorScheme.primary
        isLightTheme -> colorScheme.surface
        else -> colorScheme.surfaceContainerHighest
    }
    val contentColor = if (isIncrease) colorScheme.onPrimary else colorScheme.onSurface
    val border = when {
        !enabled -> BorderStroke(1.dp, colorScheme.outlineVariant)
        isIncrease -> null
        else -> BorderStroke(1.5.dp, colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
    }

    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        border = border,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
            disabledContentColor = colorScheme.onSurface.copy(alpha = 0.35f)
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDesc,
            modifier = Modifier.size(iconSizeDp.dp)
        )
    }
}
