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
    val topPaddingDp: Float
        get() = when {
            isCompact -> 4f
            sectionGapDp >= 11.5f -> 6f
            else -> 5f
        }

    val bottomPaddingDp: Float
        get() = when {
            isCompact -> 6f
            sectionGapDp >= 11.5f -> 10f
            else -> 8f
        }

    fun totalRequiredHeightDp(hasExtraWarningBanner: Boolean = false): Float {
        val gapCount = if (hasExtraWarningBanner) 7 else 6
        val warningHeight = if (hasExtraWarningBanner) WARNING_BANNER_HEIGHT_DP else 0f
        return topPaddingDp +
            bottomPaddingDp +
            topBarHeightDp +
            networkCardMinHeightDp +
            warningHeight +
            metricsRowHeightDp +
            splitCardHeightDp +
            protocolRowHeightDp +
            serverRowHeightDp +
            bottomGridHeightDp +
            (gapCount * sectionGapDp)
    }

    companion object {
        private const val WARNING_BANNER_HEIGHT_DP = 46f
        private const val MIN_FONT_SCALE = 0.88f
        private const val MAX_FONT_SCALE = 1.15f
        private const val EXTREME_FONT_SCALE_SCROLL_THRESHOLD = 1.40f
        private const val COMFORTABLE_HEIGHT_DP = 740f
        private const val STANDARD_MIN_HEIGHT_DP = 620f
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

            val isCompact: Boolean
            val sectionGapDp: Float
            val topBarHeightDp: Float
            val metricsRowHeightDp: Float
            val splitCardHeightDp: Float
            val protocolRowHeightDp: Float
            val serverRowHeightDp: Float
            val bottomGridHeightDp: Float
            val networkCardMinHeightDp: Float

            when {
                availableHeightDp >= COMFORTABLE_HEIGHT_DP -> {
                    isCompact = false
                    sectionGapDp = 12f
                    topBarHeightDp = 58f
                    metricsRowHeightDp = 56f
                    splitCardHeightDp = 60f
                    protocolRowHeightDp = 76f
                    serverRowHeightDp = 60f
                    bottomGridHeightDp = 156f
                    networkCardMinHeightDp = 185f
                }
                availableHeightDp >= STANDARD_MIN_HEIGHT_DP -> {
                    isCompact = false
                    val t = (availableHeightDp - STANDARD_MIN_HEIGHT_DP) /
                        (COMFORTABLE_HEIGHT_DP - STANDARD_MIN_HEIGHT_DP)
                    sectionGapDp = lerp(8f, 11f, t)
                    topBarHeightDp = lerp(50f, 58f, t)
                    metricsRowHeightDp = lerp(52f, 60f, t)
                    splitCardHeightDp = lerp(54f, 62f, t)
                    protocolRowHeightDp = lerp(66f, 74f, t)
                    serverRowHeightDp = lerp(54f, 60f, t)
                    bottomGridHeightDp = lerp(134f, 152f, t)
                    networkCardMinHeightDp = lerp(140f, 175f, t)
                }
                else -> {
                    isCompact = true
                    sectionGapDp = 7f
                    topBarHeightDp = 48f
                    metricsRowHeightDp = 48f
                    splitCardHeightDp = 50f
                    protocolRowHeightDp = 62f
                    serverRowHeightDp = 50f
                    bottomGridHeightDp = 124f
                    networkCardMinHeightDp = 124f
                }
            }

            val draft = DashboardLayoutMetrics(
                enableVerticalScroll = false,
                sectionGapDp = sectionGapDp,
                horizontalPaddingDp = horizontalPaddingDp,
                topBarHeightDp = topBarHeightDp,
                metricsRowHeightDp = metricsRowHeightDp,
                splitCardHeightDp = splitCardHeightDp,
                protocolRowHeightDp = protocolRowHeightDp,
                serverRowHeightDp = serverRowHeightDp,
                bottomGridHeightDp = bottomGridHeightDp,
                networkCardMinHeightDp = networkCardMinHeightDp,
                clampedFontScale = clampedFontScale,
                isCompact = isCompact
            )

            val requiredHeight = draft.totalRequiredHeightDp(hasExtraWarningBanner)
            val enableScroll = requiredHeight > availableHeightDp ||
                systemFontScale > EXTREME_FONT_SCALE_SCROLL_THRESHOLD

            return draft.copy(enableVerticalScroll = enableScroll)
        }
    }
}
