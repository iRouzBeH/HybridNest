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
        val metrics = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 790f,
            systemFontScale = 1.0f
        )
        assertFalse(metrics.enableVerticalScroll)
        assertFalse(metrics.isCompact)
        assertEquals(12f, metrics.sectionGapDp, 0.01f)
        assertEquals(156f, metrics.bottomGridHeightDp, 0.01f)
        assertEquals(185f, metrics.networkCardMinHeightDp, 0.01f)
        assertTrue(metrics.totalRequiredHeightDp() <= 790f)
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
    fun `extreme accessibility font scale clamps and enables vertical scroll fallback`() {
        val metrics = DashboardLayoutMetrics.calculate(
            availableWidthDp = 393f,
            availableHeightDp = 790f,
            systemFontScale = 1.50f
        )
        assertEquals(1.15f, metrics.clampedFontScale, 0.001f)
        assertTrue(metrics.enableVerticalScroll)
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
}
