package com.forge.nightforgefast.ui

/** Text-size bounds (sp) and step for the full-screen read-along view. */
internal const val READ_ALONG_MIN_FONT_SP = 18f
internal const val READ_ALONG_MAX_FONT_SP = 30f
internal const val READ_ALONG_FONT_STEP_SP = 3f

/** Larger/smaller step for the full-screen read-along text, clamped to readable bounds. */
internal fun stepReadAlongFont(sizeSp: Float, larger: Boolean): Float =
    (sizeSp + if (larger) READ_ALONG_FONT_STEP_SP else -READ_ALONG_FONT_STEP_SP)
        .coerceIn(READ_ALONG_MIN_FONT_SP, READ_ALONG_MAX_FONT_SP)

/**
 * Negative pixel offset for LazyListState.animateScrollToItem so the current
 * sentence sits about a third of the way down the screen instead of at the top.
 */
internal fun readAlongCenterOffset(viewportHeightPx: Int): Int =
    if (viewportHeightPx > 0) -(viewportHeightPx / 3) else 0
