package com.domex.bike.ui.ride

internal data class StatTextSizing(
    val titleSp: Float,
    val valueSp: Float,
    val unitSp: Float,
    val horizontalPaddingDp: Float,
    val verticalPaddingDp: Float
)

internal data class ResistanceSizing(
    val labelSp: Float,
    val readoutSp: Float,
    val iconDp: Float,
    val hintSp: Float,
    val hintHeightDp: Float,
    val endLabelSp: Float
)

internal data class SessionControlSizing(
    val labelSp: Float,
    val iconDp: Float,
    val iconGapDp: Float
)

private const val DIGIT_WIDTH_EM = 0.64f
private const val PUNCTUATION_WIDTH_EM = 0.36f
private const val UNIT_FONT_RATIO = 0.35f
private const val STAT_UNIT_GAP_DP = 6f
private const val RESISTANCE_TWO_DIGIT_EM = 2f * DIGIT_WIDTH_EM
internal const val DELTA_BADGE_RESERVE_DP = 40f
private const val LONGEST_SESSION_BUTTON_CHARS = 12 // "Zurücksetzen"
private const val SESSION_BUTTON_CHAR_WIDTH_EM = 0.56f

private fun estimateTextEmWidth(text: String): Float =
    text.fold(0f) { acc, ch ->
        acc + if (ch == '.' || ch == ':') PUNCTUATION_WIDTH_EM else DIGIT_WIDTH_EM
    }

internal fun computeStatTextSizing(
    cardWidthDp: Float,
    cardHeightDp: Float,
    fontScale: Float,
    valueText: String,
    unitText: String?,
    emphasized: Boolean = false
): StatTextSizing {
    val safeWidth = cardWidthDp.coerceAtLeast(1f)
    val safeHeight = cardHeightDp.coerceAtLeast(1f)
    val safeFontScale = fontScale.coerceAtLeast(1f)

    val horizontalPaddingDp = if (safeWidth < 150f || safeHeight < 105f) 10f else 14f
    val verticalPaddingDp = if (safeHeight < 110f) 8f else 12f

    val targetTitleDp = if (emphasized && safeWidth >= 180f) 14f else 13f
    val titleSp = (targetTitleDp / safeFontScale).coerceIn(10f / safeFontScale, targetTitleDp)

    val minReferenceEm = when {
        unitText == null -> 4f * DIGIT_WIDTH_EM + PUNCTUATION_WIDTH_EM
        valueText.contains('.') -> 3f * DIGIT_WIDTH_EM + PUNCTUATION_WIDTH_EM
        else -> 3f * DIGIT_WIDTH_EM
    }
    val effectiveValueEm = maxOf(estimateTextEmWidth(valueText), minReferenceEm)
    val hasUnit = !unitText.isNullOrEmpty()
    val unitEm = if (hasUnit) estimateTextEmWidth(unitText!!) else 0f
    val unitEmInValueScale = unitEm * UNIT_FONT_RATIO
    val unitGapDp = if (hasUnit) STAT_UNIT_GAP_DP else 0f

    val usableWidthDp = (safeWidth - 2f * horizontalPaddingDp - unitGapDp).coerceAtLeast(24f) * 0.94f
    val titleBlockDp = titleSp * safeFontScale * 1.3f + 4f
    val usableHeightDp = (safeHeight - 2f * verticalPaddingDp - titleBlockDp).coerceAtLeast(24f)

    val maxByWidthDp = usableWidthDp / (effectiveValueEm + unitEmInValueScale)
    val maxByHeightDp = usableHeightDp * if (emphasized) 0.76f else 0.72f
    val maxCeilingDp = if (emphasized) 76f else 62f

    val rawValueDp = minOf(maxByWidthDp, maxByHeightDp, maxCeilingDp)
    val valueDp: Float
    val unitDp: Float
    if (hasUnit && rawValueDp * UNIT_FONT_RATIO < 11f) {
        val valueBudgetWithMinUnit = (usableWidthDp - unitEm * 11f) / effectiveValueEm
        if (valueBudgetWithMinUnit >= 20f) {
            valueDp = minOf(valueBudgetWithMinUnit, maxByHeightDp, maxCeilingDp)
            unitDp = 11f
        } else {
            valueDp = minOf(maxByWidthDp, maxByHeightDp, maxCeilingDp).coerceAtLeast(14f)
            unitDp = (valueDp * UNIT_FONT_RATIO).coerceIn(8f, (valueDp * 0.65f).coerceAtLeast(8f))
        }
    } else {
        valueDp = rawValueDp.coerceAtLeast(20f)
        unitDp = (valueDp * UNIT_FONT_RATIO).coerceIn(11f, (valueDp * 0.65f).coerceAtLeast(11f))
    }

    val valueSp = (valueDp / safeFontScale).coerceAtLeast(titleSp + 1f)
    val unitSp = (unitDp / safeFontScale).coerceAtMost((valueSp - 1f).coerceAtLeast(1f))

    return StatTextSizing(
        titleSp = titleSp,
        valueSp = valueSp,
        unitSp = unitSp,
        horizontalPaddingDp = horizontalPaddingDp,
        verticalPaddingDp = verticalPaddingDp
    )
}

internal fun computeResistanceSizing(
    cardWidthDp: Float,
    cardHeightDp: Float,
    horizontalControls: Boolean,
    fontScale: Float,
    showSlider: Boolean = true
): ResistanceSizing {
    val safeWidth = cardWidthDp.coerceAtLeast(1f)
    val safeHeight = cardHeightDp.coerceAtLeast(1f)
    val safeFontScale = fontScale.coerceAtLeast(1f)

    val labelTargetDp = if (horizontalControls) 13f else 14f
    val labelSp = (labelTargetDp / safeFontScale).coerceAtLeast(10f / safeFontScale)
    val hintSp = (12f / safeFontScale).coerceAtLeast(9f / safeFontScale)
    val hintHeightDp = if (showSlider) 20f else 18f
    val endLabelSp = (12f / safeFontScale).coerceAtLeast(9f / safeFontScale)

    val tightVertical = horizontalControls || !showSlider || safeHeight < 300f
    val verticalPaddingTotal = if (horizontalControls) 24f else 36f
    val gapDp = if (tightVertical) 8f else 12f
    val labelLineHeightDp = labelSp * safeFontScale * 1.25f
    val endLabelLineHeightDp = endLabelSp * safeFontScale * 1.25f
    val sliderBlockDp = if (showSlider) 48f + 2f + endLabelLineHeightDp else 0f

    val readoutDp: Float
    val iconDp: Float
    if (horizontalControls) {
        val gapCount = if (showSlider) 2f else 1f
        val reservedChromeDp = verticalPaddingTotal + gapCount * gapDp + labelLineHeightDp + sliderBlockDp
        val middleRowH = (safeHeight - reservedChromeDp).coerceAtLeast(48f)
        val innerRowW = (safeWidth - 32f - 20f).coerceAtLeast(120f)
        val centerFraction = if (showSlider) 0.38f else 0.46f
        val buttonFraction = if (showSlider) 0.31f else 0.27f
        val centerW = (innerRowW * centerFraction).coerceAtLeast(48f)
        val buttonW = (innerRowW * buttonFraction).coerceAtLeast(48f)
        val maxByHeightDp = ((middleRowH - hintHeightDp).coerceAtLeast(24f) / 1.04f) * 0.92f
        val minReadoutDp = if (showSlider) 28f else 24f
        val minIconDp = if (showSlider) 44f else 28f
        val readoutWidthBudgetDp = if (showSlider) {
            centerW * 0.90f
        } else {
            (centerW - DELTA_BADGE_RESERVE_DP).coerceAtLeast(24f) * 0.90f
        }
        readoutDp = minOf(
            readoutWidthBudgetDp / RESISTANCE_TWO_DIGIT_EM,
            maxByHeightDp
        ).coerceIn(minReadoutDp, 128f)
        iconDp = (minOf(buttonW, middleRowH) * 0.48f).coerceIn(minIconDp, 84f)
    } else {
        val gapCount = if (showSlider) 3f else 2f
        val effectiveVerticalPadding = if (showSlider) verticalPaddingTotal else 24f
        val reservedChromeDp = effectiveVerticalPadding + gapCount * gapDp + labelLineHeightDp + sliderBlockDp
        val interiorH = (safeHeight - reservedChromeDp).coerceAtLeast(80f)
        val readoutBandH = interiorH * 0.42f
        val buttonBandH = interiorH * 0.58f
        val horizontalPaddingTotal = if (showSlider) 40f else 28f
        val buttonGap = if (showSlider) 16f else 10f
        val innerW = (safeWidth - horizontalPaddingTotal).coerceAtLeast(96f)
        val buttonW = ((innerW - buttonGap) * 0.5f).coerceAtLeast(44f)
        val maxByHeightDp = ((readoutBandH - hintHeightDp).coerceAtLeast(24f) / 1.04f) * 0.92f
        val readoutWidthBudgetDp = if (showSlider) {
            innerW * 0.85f
        } else {
            (innerW - DELTA_BADGE_RESERVE_DP).coerceAtLeast(40f) * 0.88f
        }
        val minReadoutDp = if (showSlider) 28f else 24f
        val minIconDp = if (showSlider) 48f else 28f
        readoutDp = minOf(
            readoutWidthBudgetDp / RESISTANCE_TWO_DIGIT_EM,
            maxByHeightDp
        ).coerceIn(minReadoutDp, 156f)
        iconDp = (minOf(buttonW, buttonBandH) * 0.46f).coerceIn(minIconDp, 88f)
    }

    return ResistanceSizing(
        labelSp = labelSp,
        readoutSp = readoutDp / safeFontScale,
        iconDp = iconDp,
        hintSp = hintSp,
        hintHeightDp = hintHeightDp,
        endLabelSp = endLabelSp
    )
}

internal fun computeSessionControlSizing(
    cellWidthDp: Float,
    cellHeightDp: Float,
    fontScale: Float
): SessionControlSizing {
    val safeWidth = cellWidthDp.coerceAtLeast(1f)
    val safeHeight = cellHeightDp.coerceAtLeast(1f)
    val safeFontScale = fontScale.coerceAtLeast(1f)

    val roomy = safeHeight >= 130f && safeWidth >= 180f
    val iconDp = if (roomy) 20f else 18f
    val iconGapDp = if (roomy) 6f else 4f
    val targetLabelDp = if (roomy) 16f else 14f

    val textWidthBudgetDp = (safeWidth - 20f - iconDp - iconGapDp).coerceAtLeast(40f)
    val maxLabelDp = (textWidthBudgetDp / (LONGEST_SESSION_BUTTON_CHARS * SESSION_BUTTON_CHAR_WIDTH_EM))
        .coerceIn(10f, targetLabelDp)

    return SessionControlSizing(
        labelSp = maxLabelDp / safeFontScale,
        iconDp = iconDp,
        iconGapDp = iconGapDp
    )
}
