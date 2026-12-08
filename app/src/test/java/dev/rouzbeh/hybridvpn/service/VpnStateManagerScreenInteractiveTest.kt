package dev.rouzbeh.hybridvpn.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class VpnStateManagerScreenInteractiveTest {

    @Before
    fun setup() {
        VpnStateManager.setScreenInteractive(true)
        VpnStateManager.stopEngine()
        VpnStateManager.clearIntentionalCancel()
        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
    }

    @After
    fun teardown() {
        VpnStateManager.setScreenInteractive(true)
        VpnStateManager.stopEngine()
        VpnStateManager.clearIntentionalCancel()
        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
    }

    @Test
    fun `screen off pauses stats polling and screen on resumes with accurate cumulative bytes`() = runBlocking {
        val testScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val rxBytes = AtomicLong(10_000L)
            val txBytes = AtomicLong(5_000L)
            val pollCount = AtomicInteger(0)

            VpnStateManager.updateState(ConnectionState.CONNECTED)
            VpnStateManager.startEngineWithStatsProvider(
                forceRestart = true,
                pollIntervalMs = 20L,
                scope = testScope
            ) {
                pollCount.incrementAndGet()
                Pair(rxBytes.get(), txBytes.get())
            }

            // First sample captures baseline (10_000, 5_000)
            delay(30L)
            rxBytes.addAndGet(2048L)
            txBytes.addAndGet(1024L)
            withTimeout(2_000L) {
                while (VpnStateManager.rawSpeed.value.first < 2048L) {
                    delay(10L)
                }
            }
            assertEquals(Pair(2048L, 1024L), VpnStateManager.rawSpeed.value)

            // Turn screen OFF and verify polling stops
            VpnStateManager.setScreenInteractive(false)
            delay(40L) // allow any in-flight delay(20L) to reach the screen-off gate
            val countAtPause = pollCount.get()
            delay(120L)
            assertEquals("Polling must remain paused while screen is off", countAtPause, pollCount.get())

            // Simulate large transfer (>10 GB) while screen was off; baseline must NOT reset on resume
            val hugeJumpRx = 12_000_000_000L
            val jumpTx = 500_000_000L
            rxBytes.addAndGet(hugeJumpRx)
            txBytes.addAndGet(jumpTx)

            VpnStateManager.setScreenInteractive(true)
            withTimeout(2_000L) {
                while (VpnStateManager.rawSpeed.value.first < 2048L + hugeJumpRx) {
                    delay(10L)
                }
            }
            assertEquals(Pair(2048L + hugeJumpRx, 1024L + jumpTx), VpnStateManager.rawSpeed.value)
            assertTrue(pollCount.get() > countAtPause)
        } finally {
            testScope.cancel()
        }
    }

    @Test
    fun `stopEngine while paused on screen off cancels cleanly and resets counters`() = runBlocking {
        val testScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            VpnStateManager.updateState(ConnectionState.CONNECTED)
            VpnStateManager.setScreenInteractive(false)
            VpnStateManager.startEngineWithStatsProvider(
                forceRestart = true,
                pollIntervalMs = 20L,
                scope = testScope
            ) {
                Pair(1000L, 500L)
            }

            delay(40L)
            VpnStateManager.stopEngine()
            assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
            assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)
        } finally {
            testScope.cancel()
        }
    }
}
