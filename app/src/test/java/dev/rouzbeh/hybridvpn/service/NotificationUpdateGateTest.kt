package dev.rouzbeh.hybridvpn.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationUpdateGateTest {

    @Test
    fun `first notification is allowed when screen is interactive`() {
        val gate = NotificationUpdateGate(minIntervalMs = 2500L)

        assertTrue(
            gate.shouldNotify(
                title = "US",
                content = "DL ↓ 1.0 KB - UL ↑ 512.0 B",
                isScreenInteractive = true,
                nowMs = 1000L
            )
        )
    }

    @Test
    fun `unchanged title and content are suppressed even after interval and with bypass`() {
        val gate = NotificationUpdateGate(minIntervalMs = 2500L)
        assertTrue(gate.shouldNotify("US", "DL ↓ 0 B - UL ↑ 0 B", isScreenInteractive = true, nowMs = 1000L))

        assertFalse(gate.shouldNotify("US", "DL ↓ 0 B - UL ↑ 0 B", isScreenInteractive = true, nowMs = 5000L))
        assertFalse(
            gate.shouldNotify(
                title = "US",
                content = "DL ↓ 0 B - UL ↑ 0 B",
                isScreenInteractive = true,
                nowMs = 5000L,
                bypassIntervalThrottle = true
            )
        )
    }

    @Test
    fun `changed content is throttled inside 2500ms unless bypass is set`() {
        val gate = NotificationUpdateGate(minIntervalMs = 2500L)
        assertTrue(gate.shouldNotify("US", "DL ↓ 100 B - UL ↑ 50 B", isScreenInteractive = true, nowMs = 10_000L))

        // 2499ms later -> throttled
        assertFalse(gate.shouldNotify("US", "DL ↓ 200 B - UL ↑ 50 B", isScreenInteractive = true, nowMs = 12_499L))

        // 2500ms later -> allowed
        assertTrue(gate.shouldNotify("US", "DL ↓ 200 B - UL ↑ 50 B", isScreenInteractive = true, nowMs = 12_500L))

        // Immediate state transition with bypassIntervalThrottle=true -> allowed
        assertTrue(
            gate.shouldNotify(
                title = "OpenConnect",
                content = "Waiting for network...",
                isScreenInteractive = true,
                nowMs = 12_600L,
                bypassIntervalThrottle = true
            )
        )
    }

    @Test
    fun `screen off suppresses updates without dropping pending change on screen on`() {
        val gate = NotificationUpdateGate(minIntervalMs = 2500L)
        assertTrue(gate.shouldNotify("US", "DL ↓ 1.0 KB - UL ↑ 1.0 KB", isScreenInteractive = true, nowMs = 1000L))

        // Screen turns off while traffic changes
        assertFalse(gate.shouldNotify("US", "DL ↓ 5.0 MB - UL ↑ 2.0 MB", isScreenInteractive = false, nowMs = 4000L))
        assertFalse(
            gate.shouldNotify(
                title = "US",
                content = "DL ↓ 5.0 MB - UL ↑ 2.0 MB",
                isScreenInteractive = false,
                nowMs = 5000L,
                bypassIntervalThrottle = true
            )
        )

        // Screen turns back on -> pending content is NOT considered already notified
        assertTrue(gate.shouldNotify("US", "DL ↓ 5.0 MB - UL ↑ 2.0 MB", isScreenInteractive = true, nowMs = 6000L))
    }

    @Test
    fun `recordInitial deduplicates identical follow-up while allowing immediate distinct state`() {
        val gate = NotificationUpdateGate(minIntervalMs = 2500L)
        gate.recordInitial("HybridNest", "Connecting...")

        assertFalse(gate.shouldNotify("HybridNest", "Connecting...", isScreenInteractive = true, nowMs = 100L))
        assertTrue(gate.shouldNotify("US", "DL ↓ 0 B - UL ↑ 0 B", isScreenInteractive = true, nowMs = 200L))
    }

    @Test
    fun `reset clears prior title content and throttle timestamp`() {
        val gate = NotificationUpdateGate(minIntervalMs = 2500L)
        assertTrue(gate.shouldNotify("US", "DL ↓ 1.0 KB - UL ↑ 0 B", isScreenInteractive = true, nowMs = 1000L))

        gate.reset()

        assertTrue(gate.shouldNotify("US", "DL ↓ 1.0 KB - UL ↑ 0 B", isScreenInteractive = true, nowMs = 1100L))
    }
}
