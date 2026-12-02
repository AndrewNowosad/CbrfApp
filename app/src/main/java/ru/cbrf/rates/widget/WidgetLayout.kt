package ru.cbrf.rates.widget

/**
 * How a cell renders one currency.
 * [ROW]: `🇺🇸 USD      81.50 → 81.85` on one line; [STACKED]: code above the value, centered.
 */
internal enum class CellStyle { ROW, STACKED }

/** Sizes for the header row and outer padding, tiered on the widget's smaller side. */
internal data class HeaderConfig(
    val headerSizeSp: Float,
    val iconSizeSp: Float,
    val paddingDp: Float,
    /** Widget is about one cell: no room for text hints. */
    val compact: Boolean = false
)

/**
 * A single column with the first [count] currencies, one per row; any currencies beyond [count]
 * don't fit and are hidden.
 * [showTomorrow] means there is room for the tomorrow arrow — it renders only when the value exists.
 */
internal data class WidgetLayout(
    val count: Int,
    val style: CellStyle,
    val codeSizeSp: Float,
    val valueSizeSp: Float,
    val showFlag: Boolean,
    val showTomorrow: Boolean,
    /**
     * Fixed height of each row when rows would be much taller than their content, so the
     * group stays centered instead of spreading to the widget edges; null — rows share the height.
     */
    val rowHeightDp: Float? = null
)

internal const val MAX_WIDGET_CURRENCIES = 4

internal fun headerConfig(widthDp: Float, heightDp: Float): HeaderConfig {
    val minDim = minOf(widthDp, heightDp)
    return when {
        minDim < 80f -> HeaderConfig(headerSizeSp = 9f, iconSizeSp = 11f, paddingDp = 4f, compact = true)
        minDim > 130f -> HeaderConfig(headerSizeSp = 11f, iconSizeSp = 16f, paddingDp = 8f)
        else -> HeaderConfig(headerSizeSp = 10f, iconSizeSp = 12f, paddingDp = 8f)
    }
}

internal fun HeaderConfig.heightDp(fontScale: Float): Float =
    maxOf(headerSizeSp, iconSizeSp) * fontScale * LINE_HEIGHT

// Value font tiers (largest first) with the matching currency-code font.
private val ROW_TIERS = listOf(17f to 15f, 15f to 13f, 13f to 12f)
private val STACKED_TIERS = listOf(22f to 15f, 17f to 12f, 15f to 11f, 13f to 10f)

/** Smallest value font for several currencies: below it, show fewer rows instead. */
private const val LIST_MIN_VALUE_SP = 15f

// Rough text metrics in dp per sp: Glance has no measuring API, so the layout is chosen from estimates.
private const val LINE_HEIGHT = 1.3f
private const val DIGIT_WIDTH = 0.6f
private const val LETTER_WIDTH = 0.65f
private const val FLAG_WIDTH = 1.5f // emoji + space
private const val ROW_GAP_DP = 6f   // between code and value, and before the tomorrow arrow
private const val ROW_VPAD_DP = 2f
private const val ROW_MAX_SPREAD = 2f // a ROW cell grows up to this many times its content height

/**
 * Picks the layout that shows as many currencies as possible, one per row, in the content area
 * ([contentWidthDp] × [contentHeightDp], i.e. without header and padding).
 *
 * For the same number of currencies it prefers, in order: room for tomorrow's rate, a larger
 * value font, [CellStyle.ROW] cells ([CellStyle.STACKED] for a single currency), room for the
 * flag. Room for tomorrow is scored whether or not tomorrow's rates are published, so the layout
 * doesn't jump when they appear in the afternoon.
 *
 * @param valueChars length of the longest formatted rate, e.g. 6 for "107.83"
 * @param codeChars length of the longest currency label, e.g. 3 for "USD", 9 for "10000 IDR"
 * @param fontScale system font scale — sp sizes are multiplied by it
 */
internal fun chooseLayout(
    currencyCount: Int,
    contentWidthDp: Float,
    contentHeightDp: Float,
    valueChars: Int,
    codeChars: Int = 3,
    fontScale: Float = 1f
): WidgetLayout {
    for (count in currencyCount.coerceAtMost(MAX_WIDGET_CURRENCIES) downTo 1) {
        val cellH = contentHeightDp / count
        val minValueSp = if (count > 1) LIST_MIN_VALUE_SP else 0f
        val best = listOfNotNull(
            fitRow(contentWidthDp, cellH, valueChars, codeChars, fontScale, minValueSp)?.let { row ->
                val maxH = rowContentHeight(row.valueSizeSp, row.codeSizeSp, fontScale) * ROW_MAX_SPREAD
                row.copy(rowHeightDp = maxH.takeIf { it < cellH })
            },
            fitStacked(contentWidthDp, cellH, valueChars, codeChars, fontScale, minValueSp)
        )
            .map { it.copy(count = count) }
            .maxWithOrNull(
                compareBy<WidgetLayout> { it.showTomorrow }
                    .thenBy { it.valueSizeSp }
                    // A lone currency reads better centered; several — as a list
                    .thenBy { (it.style == CellStyle.ROW) != (it.count == 1) }
                    .thenBy { it.showFlag }
            )
        if (best != null) return best
    }
    // Not even one currency fits: show the first one at the smallest size and let it clip
    return WidgetLayout(1, CellStyle.STACKED, 10f, 13f, showFlag = false, showTomorrow = false)
}

private fun fitRow(
    cellW: Float, cellH: Float, valueChars: Int, codeChars: Int, fontScale: Float, minValueSp: Float
): WidgetLayout? {
    for ((value, code) in ROW_TIERS.filter { it.first >= minValueSp }) {
        val v = value * fontScale
        val c = code * fontScale
        if (rowContentHeight(value, code, fontScale) > cellH) continue
        val base = codeChars * c * LETTER_WIDTH + ROW_GAP_DP + valueChars * v * DIGIT_WIDTH
        if (base > cellW) continue
        val tomorrow = ROW_GAP_DP + (valueChars + 2) * v * DIGIT_WIDTH // "→ 81.85"
        val showTomorrow = base + tomorrow <= cellW
        val showFlag = base + (if (showTomorrow) tomorrow else 0f) + c * FLAG_WIDTH <= cellW
        return WidgetLayout(0, CellStyle.ROW, code, value, showFlag, showTomorrow)
    }
    return null
}

private fun rowContentHeight(valueSp: Float, codeSp: Float, fontScale: Float): Float =
    maxOf(valueSp, codeSp) * fontScale * LINE_HEIGHT + 2 * ROW_VPAD_DP

private fun fitStacked(
    cellW: Float, cellH: Float, valueChars: Int, codeChars: Int, fontScale: Float, minValueSp: Float
): WidgetLayout? {
    for ((value, code) in STACKED_TIERS.filter { it.first >= minValueSp }) {
        val v = value * fontScale
        val c = code * fontScale
        if ((v + c) * LINE_HEIGHT > cellH) continue
        val valueW = valueChars * v * DIGIT_WIDTH
        if (maxOf(valueW, codeChars * c * LETTER_WIDTH) > cellW) continue
        // Tomorrow goes inline after today's value: "81.50 → 81.85"
        val showTomorrow = valueW + (valueChars + 3) * v * DIGIT_WIDTH <= cellW
        val showFlag = (codeChars * LETTER_WIDTH + FLAG_WIDTH) * c <= cellW
        return WidgetLayout(0, CellStyle.STACKED, code, value, showFlag, showTomorrow)
    }
    return null
}

// SimpleRateWidget: one text line per currency at a fixed pitch, from the top
internal const val SIMPLE_ROW_GAP_DP = 4f
internal const val SIMPLE_PADDING_DP = 8f
/** Plus the row TextView's 2dp: lines up the first glyph with At a Glance on Pixel Launcher. */
internal const val SIMPLE_PADDING_START_DP = 3f

/** Height of one SimpleRateWidget row for a text size of [textSizeDp] (font scale applied). */
internal fun simpleRowHeightDp(textSizeDp: Float): Float = textSizeDp * LINE_HEIGHT

/** How many SimpleRateWidget rows fit entirely in [contentHeightDp]; at least one. */
internal fun simpleRowCount(currencyCount: Int, contentHeightDp: Float, rowHeightDp: Float): Int {
    val fit = ((contentHeightDp + SIMPLE_ROW_GAP_DP) / (rowHeightDp + SIMPLE_ROW_GAP_DP)).toInt()
    return fit.coerceIn(1, currencyCount.coerceAtMost(MAX_WIDGET_CURRENCIES).coerceAtLeast(1))
}
