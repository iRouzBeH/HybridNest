package dev.rouzbeh.hybridvpn

import dev.rouzbeh.hybridvpn.service.ConnectionState
import dev.rouzbeh.hybridvpn.service.VpnStateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class TrafficCounterTest {

    @Before
    fun setup() {
        VpnStateManager.stopEngine()
        VpnStateManager.clearIntentionalCancel()
        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
    }

    @After
    fun teardown() {
        VpnStateManager.stopEngine()
        VpnStateManager.clearIntentionalCancel()
        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
    }

    @Test
    fun `resetUsage zeros speed and rawSpeed`() {
        VpnStateManager.updateSpeed("1.5 MB", "500.0 KB", 1500000L, 500000L)
        assertEquals(Pair("1.5 MB", "500.0 KB"), VpnStateManager.speed.value)
        assertEquals(Pair(1500000L, 500000L), VpnStateManager.rawSpeed.value)

        VpnStateManager.resetUsage()
        assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
        assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)
    }

    @Test
    fun `terminal state transition resets traffic counters`() {
        VpnStateManager.updateSpeed("10.0 MB", "2.0 MB", 10000000L, 2000000L)
        VpnStateManager.updateState(ConnectionState.FAILED)

        assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
        assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)
    }

    @Test
    fun `connecting state transition resets traffic counters for new session`() {
        VpnStateManager.updateSpeed("5.0 MB", "1.0 MB", 5000000L, 1000000L)
        VpnStateManager.updateState(ConnectionState.CONNECTING)

        assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
        assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)
    }

    @Test
    fun `active polling session resets to zero on stopEngine and cancelled job cannot overwrite counters`() = runBlocking {
        val testScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val rxCounter = AtomicLong(1000L)
            val txCounter = AtomicLong(500L)
            val polls = AtomicLong(0L)

            VpnStateManager.updateState(ConnectionState.CONNECTED)
            VpnStateManager.startEngineWithStatsProvider(
                forceRestart = true,
                pollIntervalMs = 20L,
                scope = testScope
            ) {
                val p = polls.incrementAndGet()
                // Keep increasing on every poll after baseline capture
                Pair(rxCounter.addAndGet(if (p == 1L) 0L else 1024L), txCounter.addAndGet(if (p == 1L) 0L else 512L))
            }

            withTimeout(2_000L) {
                while (VpnStateManager.rawSpeed.value.first <= 0L) {
                    delay(10L)
                }
            }
            assertTrue(VpnStateManager.rawSpeed.value.first >= 1024L)
            assertTrue(VpnStateManager.rawSpeed.value.second >= 512L)

            VpnStateManager.stopEngine()
            assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
            assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)

            // Wait across multiple poll intervals to verify cancelled job does not overwrite zeroed state
            delay(120L)
            assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
            assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)
        } finally {
            testScope.cancel()
        }
    }

    @Test
    fun `active polling session resets to zero on resetUsage and stops polling`() = runBlocking {
        val testScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val rxCounter = AtomicLong(2000L)
            val txCounter = AtomicLong(1000L)
            val polls = AtomicLong(0L)

            VpnStateManager.updateState(ConnectionState.CONNECTED)
            VpnStateManager.startEngineWithStatsProvider(
                forceRestart = true,
                pollIntervalMs = 20L,
                scope = testScope
            ) {
                val p = polls.incrementAndGet()
                Pair(rxCounter.addAndGet(if (p == 1L) 0L else 2048L), txCounter.addAndGet(if (p == 1L) 0L else 1024L))
            }

            withTimeout(2_000L) {
                while (VpnStateManager.rawSpeed.value.first <= 0L) {
                    delay(10L)
                }
            }

            VpnStateManager.resetUsage()
            assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
            assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)

            val pollsAtReset = polls.get()
            delay(120L)
            assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
            assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)
            assertTrue("Polling should stop after resetUsage", polls.get() - pollsAtReset <= 1L)
        } finally {
            testScope.cancel()
        }
    }

    @Test
    fun `subsequent session starts from zero despite monotonic cumulative OS counters`() = runBlocking {
        val testScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val osRx = AtomicLong(50_000L)
            val osTx = AtomicLong(10_000L)

            // Session 1
            VpnStateManager.updateState(ConnectionState.CONNECTED)
            VpnStateManager.startEngineWithStatsProvider(
                forceRestart = true,
                pollIntervalMs = 20L,
                scope = testScope
            ) {
                Pair(osRx.get(), osTx.get())
            }
            delay(30L)
            osRx.addAndGet(4096L)
            osTx.addAndGet(2048L)

            withTimeout(2_000L) {
                while (VpnStateManager.rawSpeed.value.first < 4096L) {
                    delay(10L)
                }
            }

            // Disconnect / switch server
            VpnStateManager.updateState(ConnectionState.DISCONNECTED)
            assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
            assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)

            // Session 2 starts with OS counters still at 54096 / 12048
            VpnStateManager.updateState(ConnectionState.CONNECTED)
            VpnStateManager.startEngineWithStatsProvider(
                forceRestart = true,
                pollIntervalMs = 20L,
                scope = testScope
            ) {
                Pair(osRx.get(), osTx.get())
            }

            delay(35L)
            // No new bytes transferred in Session 2 -> counters must read 0, not 4096/54096
            assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
            assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)

            // Transfer 1024 bytes in Session 2 -> counters report only 1024, not Session 1 + Session 2
            osRx.addAndGet(1024L)
            osTx.addAndGet(256L)
            withTimeout(2_000L) {
                while (VpnStateManager.rawSpeed.value.first <= 0L) {
                    delay(10L)
                }
            }
            assertEquals(Pair(1024L, 256L), VpnStateManager.rawSpeed.value)
        } finally {
            testScope.cancel()
        }
    }

    @Test
    fun `waiting for network resets on stopEngine and suppresses native error while connected`() {
        VpnStateManager.updateState(ConnectionState.CONNECTED)
        VpnStateManager.setWaitingForNetwork(true)
        assertTrue(VpnStateManager.isWaitingForNetwork.value)

        // OpenConnect native error during internet outage must keep tunnel state CONNECTED
        VpnStateManager.updateStateFromNative(3)
        assertEquals(ConnectionState.CONNECTED, VpnStateManager.connectionState.value)
        assertTrue(VpnStateManager.isWaitingForNetwork.value)

        // Stopping clears waiting state
        VpnStateManager.stopEngine()
        assertFalse(VpnStateManager.isWaitingForNetwork.value)
    }
}
