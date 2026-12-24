package dev.rouzbeh.hybridvpn.core.designsystem

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.rouzbeh.hybridvpn.feature.dashboard.dashboardFlagCode
import dev.rouzbeh.hybridvpn.service.CountryConfidence
import dev.rouzbeh.hybridvpn.service.IpConfidence
import dev.rouzbeh.hybridvpn.service.NetworkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridMotionTest {

    @Test
    fun `classic palette and cyan control contrast are preserved`() {
        assertEquals(Color(0xFF00F0FF), PrimaryCyan)
        assertEquals(Color(0xFF04101A), SurfaceDark)
        assertEquals(Color(0xFF081726), SurfaceMenu)
        assertEquals(Color(0xFF0F1115), BackgroundDark)
        assertTrue((PrimaryCyan.luminance() + 0.05f) / (BackgroundDark.luminance() + 0.05f) >= 4.5f)
    }

    @Test
    fun `standard and power controls use quick press and slower release`() {
        assertEquals(0.985f, HybridMotion.pressTarget(true, false, HybridMotion.ControlPressScale), 0.0001f)
        assertEquals(0.978f, HybridMotion.pressTarget(true, false, HybridMotion.PowerPressScale), 0.0001f)
        assertEquals(1f, HybridMotion.pressTarget(false, false, HybridMotion.PowerPressScale), 0f)
        assertEquals(85, (HybridMotion.pressScaleSpec(true, false) as TweenSpec<Float>).durationMillis)
        assertEquals(180, (HybridMotion.pressScaleSpec(false, false) as TweenSpec<Float>).durationMillis)
    }

    @Test
    fun `reduced motion keeps the control at its resting size`() {
        assertEquals(1f, HybridMotion.pressTarget(true, true, HybridMotion.PowerPressScale), 0f)
        assertTrue(HybridMotion.pressScaleSpec(true, true) is SnapSpec)
        assertTrue(HybridMotion.pressScaleSpec(false, true) is SnapSpec)
    }

    @Test
    fun `disabled controls always settle at resting size`() {
        assertEquals(1f, HybridMotion.pressTarget(isPressed = true, reducedMotion = false, scale = HybridMotion.PowerPressScale, enabled = false), 0f)
        assertEquals(1f, HybridMotion.pressTarget(isPressed = true, reducedMotion = false, scale = HybridMotion.ControlPressScale, enabled = false), 0f)
    }

    @Test
    fun `hero flag is suppressed while changing routes or blocked at either confidence level`() {
        val confirmed = NetworkInfo("1.2.3.4", "London", "UK", IpConfidence.CONFIRMED, CountryConfidence.CONFIRMED)
        val provisional = confirmed.copy(
            ipConfidence = IpConfidence.UNCONFIRMED, countryConfidence = CountryConfidence.UNCONFIRMED
        )
        for (observation in listOf(confirmed, provisional)) {
            assertEquals("gb", dashboardFlagCode(observation, loading = false, waiting = false))
            assertNull(dashboardFlagCode(observation, loading = true, waiting = false))
            assertNull(dashboardFlagCode(observation, loading = false, waiting = true))
            assertNull(dashboardFlagCode(observation.copy(flagCode = "xx"), false, false))
        }
    }
}
