package dev.rouzbeh.hybridvpn

import dev.rouzbeh.hybridvpn.service.NetworkRecoveryTracker
import dev.rouzbeh.hybridvpn.service.NetworkRecoveryTracker.RecoveryAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkRecoveryTrackerTest {

    @Test
    fun `initial network available establishes baseline without triggering reconnect`() {
        val tracker = NetworkRecoveryTracker()

        assertEquals(RecoveryAction.NONE, tracker.onNetworkAvailable(100L))
        assertFalse(tracker.isWaitingForNetwork)

        // Duplicate callback for the same baseline handle is a no-op
        assertEquals(RecoveryAction.NONE, tracker.onNetworkAvailable(100L))
        assertFalse(tracker.isWaitingForNetwork)
    }

    @Test
    fun `losing last available network enters waiting state`() {
        val tracker = NetworkRecoveryTracker()
        tracker.onNetworkAvailable(100L)

        assertEquals(RecoveryAction.ENTER_WAITING, tracker.onNetworkLost(100L))
        assertTrue(tracker.isWaitingForNetwork)

        // Duplicate loss while already waiting does not re-trigger ENTER_WAITING
        assertEquals(RecoveryAction.NONE, tracker.onNetworkLost(100L))
        assertTrue(tracker.isWaitingForNetwork)
    }

    @Test
    fun `network available while waiting triggers reconnect and clears waiting flag`() {
        val tracker = NetworkRecoveryTracker()
        tracker.onNetworkAvailable(100L)
        assertEquals(RecoveryAction.ENTER_WAITING, tracker.onNetworkLost(100L))
        assertTrue(tracker.isWaitingForNetwork)

        assertEquals(RecoveryAction.RECONNECT, tracker.onNetworkAvailable(200L))
        assertFalse(tracker.isWaitingForNetwork)

        // Subsequent duplicate callback for the new baseline is a no-op
        assertEquals(RecoveryAction.NONE, tracker.onNetworkAvailable(200L))
    }

    @Test
    fun `wifi to cellular handover before old network is lost triggers reconnect`() {
        val tracker = NetworkRecoveryTracker()
        assertEquals(RecoveryAction.NONE, tracker.onNetworkAvailable(100L))

        // Cellular comes up while Wi-Fi is still present -> handover to cellular
        assertEquals(RecoveryAction.RECONNECT, tracker.onNetworkAvailable(200L))
        assertFalse(tracker.isWaitingForNetwork)

        // Old Wi-Fi network later drops -> cellular remains baseline, no extra reconnect
        assertEquals(RecoveryAction.NONE, tracker.onNetworkLost(100L))
        assertFalse(tracker.isWaitingForNetwork)
    }

    @Test
    fun `losing secondary network preserves baseline while losing baseline promotes remaining network`() {
        val tracker = NetworkRecoveryTracker()
        assertEquals(RecoveryAction.NONE, tracker.onNetworkAvailable(100L))
        assertEquals(RecoveryAction.RECONNECT, tracker.onNetworkAvailable(200L))

        // Secondary (100L) drops while baseline (200L) remains -> NONE
        assertEquals(RecoveryAction.NONE, tracker.onNetworkLost(100L))
        assertFalse(tracker.isWaitingForNetwork)

        // Add another secondary (300L), then lose current baseline (300L) -> promotes 200L with RECONNECT
        assertEquals(RecoveryAction.RECONNECT, tracker.onNetworkAvailable(300L))
        assertEquals(RecoveryAction.RECONNECT, tracker.onNetworkLost(300L))
        assertFalse(tracker.isWaitingForNetwork)
    }

    @Test
    fun `reset clears all tracked state and treats next available network as baseline`() {
        val tracker = NetworkRecoveryTracker()
        tracker.onNetworkAvailable(100L)
        tracker.onNetworkLost(100L)
        assertTrue(tracker.isWaitingForNetwork)

        tracker.reset()
        assertFalse(tracker.isWaitingForNetwork)
        assertEquals(RecoveryAction.NONE, tracker.onNetworkAvailable(300L))
        assertFalse(tracker.isWaitingForNetwork)
    }
}
