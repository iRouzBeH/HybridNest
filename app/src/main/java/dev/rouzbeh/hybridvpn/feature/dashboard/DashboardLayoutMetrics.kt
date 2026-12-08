package dev.rouzbeh.hybridvpn.feature.dashboard

/**
 * Pure-Kotlin adaptive layout sizing and scroll/font-scale policy for the main dashboard.
 *
 * All dimensions are expressed in `dp` relative to the post-inset usable viewport inside
 * `BoxWithConstraints` (after `statusBarsPadding()`, `displayCutoutPadding()`, and
 * `navigationBarsPadding()`, including ~48dp 3-button navigation bars).
 */
data class DashboardLayoutMetrics(
    val enableVerticalScroll: Boolean,
    val topPaddingDp: Float,
    val bottomPaddingDp: Float,
    val sectionGapDp: Float,
    val horizontalPaddingDp: Float,
    val topBarHeightDp: Float,
    val metricsRowHeightDp: Float,
    val splitCardHeightDp: Float,
    val protocolRowHeightDp: Float,
    val serverRowHeightDp: Float,
    val bottomGridHeightDp: Float,
    val networkCardMinHeightDp: Float,
    val clampedFontScale: Float,
    val isCompact: Boolean
) {
    fun nonFlagHeightDp(hasExtraWarningBanner: Boolean = false): Float {
        val gapCount = if (hasExtraWarningBanner) 7 else 6
        val warningHeight = if (hasExtraWarningBanner) WARNING_BANNER_HEIGHT_DP else 0f
        return topPaddingDp +
            bottomPaddingDp +
            topBarHeightDp +
            warningHeight +
            metricsRowHeightDp +
            splitCardHeightDp +
            protocolRowHeightDp +
            serverRowHeightDp +
            bottomGridHeightDp +
            (gapCount * sectionGapDp)
    }

    fun totalRequiredHeightDp(hasExtraWarningBanner: Boolean = false): Float =
        nonFlagHeightDp(hasExtraWarningBanner) + networkCardMinHeightDp

    companion object {
        private const val WARNING_BANNER_HEIGHT_DP = 46f
        private const val MIN_FONT_SCALE = 0.88f
        private const val MAX_FONT_SCALE = 1.15f
        private const val MIN_FIT_HEIGHT_DP = 520f
        private const val MAX_COMFORT_HEIGHT_DP = 840f
        private const val COMPACT_HEIGHT_THRESHOLD_DP = 620f
        private const val NARROW_WIDTH_DP = 370f

        private fun lerp(start: Float, end: Float, fraction: Float): Float =
            start + (end - start) * fraction.coerceIn(0f, 1f)

        fun calculate(
            availableWidthDp: Float,
            availableHeightDp: Float,
            systemFontScale: Float,
            hasExtraWarningBanner: Boolean = false
        ): DashboardLayoutMetrics {
            val clampedFontScale = systemFontScale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
            val horizontalPaddingDp = if (availableWidthDp < NARROW_WIDTH_DP) 12f else 16f
            val t = ((availableHeightDp - MIN_FIT_HEIGHT_DP) /
                (MAX_COMFORT_HEIGHT_DP - MIN_FIT_HEIGHT_DP)).coerceIn(0f, 1f)
            val isCompact = availableHeightDp < COMPACT_HEIGHT_THRESHOLD_DP

            val draft = DashboardLayoutMetrics(
                enableVerticalScroll = false,
                topPaddingDp = lerp(4f, 6f, t),
                bottomPaddingDp = lerp(6f, 10f, t),
                sectionGapDp = lerp(6f, 12f, t),
                horizontalPaddingDp = horizontalPaddingDp,
                topBarHeightDp = lerp(44f, 58f, t),
                metricsRowHeightDp = lerp(44f, 56f, t),
                splitCardHeightDp = lerp(46f, 60f, t),
                protocolRowHeightDp = lerp(56f, 76f, t),
                serverRowHeightDp = lerp(46f, 60f, t),
                bottomGridHeightDp = lerp(116f, 156f, t),
                networkCardMinHeightDp = lerp(114f, 185f, t),
                clampedFontScale = clampedFontScale,
                isCompact = isCompact
            )

            val requiredHeight = draft.totalRequiredHeightDp(hasExtraWarningBanner)
            val enableScroll = requiredHeight > availableHeightDp

            return draft.copy(enableVerticalScroll = enableScroll)
        }
    }
}
