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
    val iconDp: Float
)

private const val DIGIT_WIDTH_EM = 0.64f
private const val PUNCTUATION_WIDTH_EM = 0.36f
private const val UNIT_FONT_RATIO = 0.35f
private const val STAT_UNIT_GAP_DP = 6f
private const val RESISTANCE_TWO_DIGIT_EM = 2f * DIGIT_WIDTH_EM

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

    val minReferenceEm = if (unitText == null) {
        4f * DIGIT_WIDTH_EM + PUNCTUATION_WIDTH_EM
    } else {
        3f * DIGIT_WIDTH_EM
    }
    val effectiveValueEm = maxOf(estimateTextEmWidth(valueText), minReferenceEm)
    val hasUnit = !unitText.isNullOrEmpty()
    val unitEmInValueScale = if (hasUnit) {
        estimateTextEmWidth(unitText!!) * UNIT_FONT_RATIO
    } else {
        0f
    }
    val unitGapDp = if (hasUnit) STAT_UNIT_GAP_DP else 0f

    val usableWidthDp = (safeWidth - 2f * horizontalPaddingDp - unitGapDp).coerceAtLeast(24f) * 0.94f
    val titleBlockDp = titleSp * safeFontScale * 1.3f + 4f
    val usableHeightDp = (safeHeight - 2f * verticalPaddingDp - titleBlockDp).coerceAtLeast(24f)

    val maxByWidthDp = usableWidthDp / (effectiveValueEm + unitEmInValueScale)
    val maxByHeightDp = usableHeightDp * if (emphasized) 0.76f else 0.72f
    val maxCeilingDp = if (emphasized) 76f else 62f

    val valueDp = minOf(maxByWidthDp, maxByHeightDp, maxCeilingDp).coerceAtLeast(20f)
    val unitDp = (valueDp * UNIT_FONT_RATIO).coerceIn(11f, (valueDp * 0.65f).coerceAtLeast(11f))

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
    fontScale: Float
): ResistanceSizing {
    val safeWidth = cardWidthDp.coerceAtLeast(1f)
    val safeHeight = cardHeightDp.coerceAtLeast(1f)
    val safeFontScale = fontScale.coerceAtLeast(1f)

    val labelTargetDp = if (horizontalControls) 13f else 14f
    val labelSp = (labelTargetDp / safeFontScale).coerceAtLeast(10f)

    val readoutDp: Float
    val iconDp: Float
    if (horizontalControls) {
        val middleRowH = (safeHeight - 118f).coerceAtLeast(64f)
        val innerRowW = (safeWidth - 32f - 20f).coerceAtLeast(120f)
        val centerW = (innerRowW * 0.38f).coerceAtLeast(48f)
        val buttonW = (innerRowW * 0.31f).coerceAtLeast(48f)
        readoutDp = minOf(
            centerW * 0.90f / RESISTANCE_TWO_DIGIT_EM,
            (middleRowH - 22f).coerceAtLeast(36f) * 0.80f
        ).coerceIn(42f, 128f)
        iconDp = (minOf(buttonW, middleRowH) * 0.48f).coerceIn(44f, 84f)
    } else {
        val interiorH = (safeHeight - 130f).coerceAtLeast(120f)
        val readoutBandH = interiorH * 0.42f
        val buttonBandH = interiorH * 0.58f
        val innerW = (safeWidth - 40f).coerceAtLeast(96f)
        val buttonW = ((innerW - 16f) * 0.5f).coerceAtLeast(48f)
        readoutDp = minOf(
            innerW * 0.85f / RESISTANCE_TWO_DIGIT_EM,
            (readoutBandH - 22f).coerceAtLeast(44f) * 0.84f
        ).coerceIn(52f, 156f)
        iconDp = (minOf(buttonW, buttonBandH) * 0.46f).coerceIn(48f, 88f)
    }

    return ResistanceSizing(
        labelSp = labelSp,
        readoutSp = readoutDp / safeFontScale,
        iconDp = iconDp
    )
}
