package com.numberourdays.app.widget

import com.numberourdays.app.R

/**
 * Pure layout-size selection rules for home widgets. Kept free of Android framework calls so local
 * JVM unit tests can verify breakpoints and reachability within declared XML resize bounds.
 *
 * Note: AppWidgetManager OPTION_APPWIDGET_MIN_WIDTH / MIN_HEIGHT values are ALREADY in dp —
 * callers must pass dp directly without dividing by display density.
 */
object WidgetLayoutRules {
    const val DAY_COUNT_COMPACT_MIN_WIDE_WIDTH_DP = 200

    /**
     * Day-count widget: 2×2 compact vertical card for square-ish sizes; horizontal wide card (4×2)
     * once wide enough for left text block + right number + unit.
     */
    fun dayCountLayoutFor(widthDp: Int, heightDp: Int): Int =
        if (widthDp >= DAY_COUNT_COMPACT_MIN_WIDE_WIDTH_DP) {
            R.layout.widget_daycount_wide
        } else {
            R.layout.widget_daycount
        }

    fun dayCountNumberSizeSp(layout: Int): Float =
        if (layout == R.layout.widget_daycount_wide) 56f else 40f

    /**
     * Holiday widget layouts (all four reachable within 40..320dp × 40..180dp declared resize range):
     * - narrow & short 1×1 tiny card
     * - wide horizontal card (4× wide)
     * - short strip (2×1)
     * - remaining square/tall cards use the 2×2 full card (tag + name + number + unit + date range)
     */
    fun holidayLayoutFor(widthDp: Int, heightDp: Int): Int = when {
        widthDp < 105 && heightDp <= 105 -> R.layout.widget_holiday_1x1
        widthDp >= 220 -> R.layout.widget_holiday_wide
        heightDp <= 100 -> R.layout.widget_holiday_2x1
        else -> R.layout.widget_holiday
    }

    fun holidayNumberSizeSp(layout: Int): Float = when (layout) {
        R.layout.widget_holiday_1x1 -> 36f
        R.layout.widget_holiday_2x1 -> 32f
        R.layout.widget_holiday_wide -> 56f
        else -> 40f
    }
}
