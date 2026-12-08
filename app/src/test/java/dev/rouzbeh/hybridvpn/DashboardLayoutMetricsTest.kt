package dev.rouzbeh.hybridvpn

import dev.rouzbeh.hybridvpn.feature.dashboard.DashboardLayoutMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardLayoutMetricsTest {

    @Test
    fun `3-button nav small phone fits cleanly without vertical scroll`() {
        val metrics = DashboardLayoutMetrics.calculate(
            availableWidthDp = 360f,
            availableHeightDp = 640f,
            systemFontScale = 1.0f
        )
        assertFalse(metrics.enableVerticalScroll)
        assertFalse(metrics.isCompact)
        assertEquals(12f, metrics.horizontalPaddingDp, 0.01f)
        assertTrue(metrics.totalRequiredHeightDp() <= 640f)
    }

    @Test
    fun `3-button nav standard phone fits cleanly without vertical scroll`() {
        val metrics = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 700f,
            systemFontScale = 1.0f
        )
        assertFalse(metrics.enableVerticalScroll)
        assertFalse(metrics.isCompact)
        assertEquals(16f, metrics.horizontalPaddingDp, 0.01f)
        assertTrue(metrics.totalRequiredHeightDp() <= 700f)
    }

    @Test
    fun `gesture nav standard phone uses comfortable proportions without scroll`() {
        val metrics790 = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 790f,
            systemFontScale = 1.0f
        )
        assertFalse(metrics790.enableVerticalScroll)
        assertFalse(metrics790.isCompact)
        assertTrue(metrics790.sectionGapDp > 10.5f)
        assertTrue(metrics790.bottomGridHeightDp > 145f)
        assertTrue(metrics790.networkCardMinHeightDp > 170f)
        assertTrue(metrics790.totalRequiredHeightDp() <= 790f)

        val metrics840 = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 840f,
            systemFontScale = 1.0f
        )
        assertFalse(metrics840.enableVerticalScroll)
        assertFalse(metrics840.isCompact)
        assertEquals(12f, metrics840.sectionGapDp, 0.01f)
        assertEquals(156f, metrics840.bottomGridHeightDp, 0.01f)
        assertEquals(185f, metrics840.networkCardMinHeightDp, 0.01f)
        assertTrue(metrics840.totalRequiredHeightDp() <= 840f)
    }

    @Test
    fun `compact phone fits cleanly without vertical scroll`() {
        val metrics = DashboardLayoutMetrics.calculate(
            availableWidthDp = 360f,
            availableHeightDp = 580f,
            systemFontScale = 1.0f
        )
        assertTrue(metrics.isCompact)
        assertFalse(metrics.enableVerticalScroll)
        assertTrue(metrics.totalRequiredHeightDp() <= 580f)
    }

    @Test
    fun `high OEM font scale on 3-button nav clamps safely and avoids scroll`() {
        val metrics = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 700f,
            systemFontScale = 1.30f
        )
        assertEquals(1.15f, metrics.clampedFontScale, 0.001f)
        assertFalse(metrics.enableVerticalScroll)
    }

    @Test
    fun `extreme accessibility font scale clamps to 1_15f and does not force unwanted vertical scroll`() {
        val metrics = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 790f,
            systemFontScale = 1.50f
        )
        assertEquals(1.15f, metrics.clampedFontScale, 0.001f)
        assertFalse(metrics.enableVerticalScroll)
    }

    @Test
    fun `tiny font scale clamps at minimum floor`() {
        val metrics = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 790f,
            systemFontScale = 0.70f
        )
        assertEquals(0.88f, metrics.clampedFontScale, 0.001f)
        assertFalse(metrics.enableVerticalScroll)
    }

    @Test
    fun `multi-window split screen enables vertical scroll so content never clips`() {
        val metrics = DashboardLayoutMetrics.calculate(
            availableWidthDp = 360f,
            availableHeightDp = 440f,
            systemFontScale = 1.0f
        )
        assertTrue(metrics.isCompact)
        assertTrue(metrics.enableVerticalScroll)
    }

    @Test
    fun `warning banner enables scroll only when height cannot accommodate it`() {
        val tight = DashboardLayoutMetrics.calculate(
            availableWidthDp = 360f,
            availableHeightDp = 580f,
            systemFontScale = 1.0f,
            hasExtraWarningBanner = true
        )
        assertTrue(tight.enableVerticalScroll)

        val spacious = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 820f,
            systemFontScale = 1.0f,
            hasExtraWarningBanner = true
        )
        assertFalse(spacious.enableVerticalScroll)
    }

    @Test
    fun `all layout dimensions scale strictly monotonically across 520dp to 860dp`() {
        var prev = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 520f,
            systemFontScale = 1.0f
        )
        for (h in 530..860 step 10) {
            val curr = DashboardLayoutMetrics.calculate(
                availableWidthDp = 393f,
                availableHeightDp = h.toFloat(),
                systemFontScale = 1.0f
            )
            assertTrue("topPaddingDp decreased at $h", curr.topPaddingDp >= prev.topPaddingDp)
            assertTrue("bottomPaddingDp decreased at $h", curr.bottomPaddingDp >= prev.bottomPaddingDp)
            assertTrue("sectionGapDp decreased at $h", curr.sectionGapDp >= prev.sectionGapDp)
            assertTrue("topBarHeightDp decreased at $h", curr.topBarHeightDp >= prev.topBarHeightDp)
            assertTrue("metricsRowHeightDp decreased at $h", curr.metricsRowHeightDp >= prev.metricsRowHeightDp)
            assertTrue("splitCardHeightDp decreased at $h", curr.splitCardHeightDp >= prev.splitCardHeightDp)
            assertTrue("protocolRowHeightDp decreased at $h", curr.protocolRowHeightDp >= prev.protocolRowHeightDp)
            assertTrue("serverRowHeightDp decreased at $h", curr.serverRowHeightDp >= prev.serverRowHeightDp)
            assertTrue("bottomGridHeightDp decreased at $h", curr.bottomGridHeightDp >= prev.bottomGridHeightDp)
            assertTrue("networkCardMinHeightDp decreased at $h", curr.networkCardMinHeightDp >= prev.networkCardMinHeightDp)
            assertTrue("nonFlagHeightDp decreased at $h", curr.nonFlagHeightDp() >= prev.nonFlagHeightDp())
            prev = curr
        }
    }

    @Test
    fun `gesture nav to 3-button nav height reduction is shared proportionally across non-flag cards`() {
        val gesture = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 817f,
            systemFontScale = 1.0f
        )
        val threeButton = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 793f,
            systemFontScale = 1.0f
        )
        val nonFlagDelta = gesture.nonFlagHeightDp() - threeButton.nonFlagHeightDp()
        val flagGesture = 817f - gesture.nonFlagHeightDp()
        val flagThreeButton = 793f - threeButton.nonFlagHeightDp()
        val flagDelta = flagGesture - flagThreeButton

        assertTrue("Expected non-flag sum to shrink > 5dp, was $nonFlagDelta", nonFlagDelta > 5f)
        assertTrue("Expected non-flag sum delta < 24dp, was $nonFlagDelta", nonFlagDelta < 24f)
        assertTrue("Expected flag card to absorb < 100% of 24dp loss, was $flagDelta", flagDelta < 24f)
    }

    @Test
    fun `compact 3-button nav phone and high systemFontScale stay non-scrollable while split-screen scrolls`() {
        val compact3Button = DashboardLayoutMetrics.calculate(
            availableWidthDp = 360f,
            availableHeightDp = 556f,
            systemFontScale = 1.50f
        )
        assertFalse(compact3Button.enableVerticalScroll)
        assertEquals(1.15f, compact3Button.clampedFontScale, 0.001f)
        val actualFlagHeight = 556f - compact3Button.nonFlagHeightDp()
        assertTrue(
            "Expected actual flag height ($actualFlagHeight) >= min (${compact3Button.networkCardMinHeightDp})",
            actualFlagHeight >= compact3Button.networkCardMinHeightDp
        )

        val splitScreen = DashboardLayoutMetrics.calculate(
            availableWidthDp = 360f,
            availableHeightDp = 460f,
            systemFontScale = 1.0f
        )
        assertTrue(splitScreen.enableVerticalScroll)
    }
}
