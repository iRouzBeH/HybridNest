package dev.rouzbeh.hybridvpn.feature.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PingTileStateResolverTest {

    @Test
    fun `disconnected state always resets display to idle Ping even with stale result`() {
        val state = PingTileStateResolver.resolve(
            isConnected = false,
            isKillSwitchWaiting = false,
            pingResult = "142 ms"
        )
        assertEquals(PingTileStatus.IDLE, state.status)
        assertEquals("Ping", state.label)
        assertNull(state.latencyMs)
    }

    @Test
    fun `kill switch waiting masks stale ping and retry labels`() {
        val fromLatency = PingTileStateResolver.resolve(
            isConnected = true,
            isKillSwitchWaiting = true,
            pingResult = "88 ms"
        )
        assertEquals(PingTileStatus.IDLE, fromLatency.status)
        assertEquals("Ping", fromLatency.label)

        val fromTimeout = PingTileStateResolver.resolve(
            isConnected = true,
            isKillSwitchWaiting = true,
            pingResult = "Timeout"
        )
        assertEquals(PingTileStatus.IDLE, fromTimeout.status)
        assertEquals("Ping", fromTimeout.label)
    }

    @Test
    fun `null or blank ping result while connected renders idle Ping`() {
        assertEquals(
            PingTileUiState(PingTileStatus.IDLE, "Ping", null),
            PingTileStateResolver.resolve(isConnected = true, isKillSwitchWaiting = false, pingResult = null)
        )
        assertEquals(
            PingTileUiState(PingTileStatus.IDLE, "Ping", null),
            PingTileStateResolver.resolve(isConnected = true, isKillSwitchWaiting = false, pingResult = "   ")
        )
    }

    @Test
    fun `testing string while connected maps to TESTING`() {
        val state = PingTileStateResolver.resolve(
            isConnected = true,
            isKillSwitchWaiting = false,
            pingResult = "Testing..."
        )
        assertEquals(PingTileStatus.TESTING, state.status)
        assertEquals("Testing", state.label)
        assertNull(state.latencyMs)
    }

    @Test
    fun `numeric latency strings map to MEASURED without whitespace before ms`() {
        val normal = PingTileStateResolver.resolve(
            isConnected = true,
            isKillSwitchWaiting = false,
            pingResult = "123 ms"
        )
        assertEquals(PingTileStatus.MEASURED, normal.status)
        assertEquals("123ms", normal.label)
        assertEquals(123, normal.latencyMs)

        val zero = PingTileStateResolver.resolve(
            isConnected = true,
            isKillSwitchWaiting = false,
            pingResult = "0 ms"
        )
        assertEquals(PingTileStatus.MEASURED, zero.status)
        assertEquals("0ms", zero.label)
        assertEquals(0, zero.latencyMs)
    }

    @Test
    fun `timeout error or negative string while connected maps to RETRY Try Again`() {
        for (failure in listOf("Timeout", "Error", "-1 ms", "-1")) {
            val state = PingTileStateResolver.resolve(
                isConnected = true,
                isKillSwitchWaiting = false,
                pingResult = failure
            )
            assertEquals("Expected RETRY for '$failure'", PingTileStatus.RETRY, state.status)
            assertEquals("Try Again", state.label)
            assertNull(state.latencyMs)
        }
    }
}
