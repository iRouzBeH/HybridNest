package dev.rouzbeh.hybridvpn.feature.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionUpdateCancelTest {

    @Test
    fun `default state has canCancel false and policy delay is 5 seconds`() {
        val state = SubscriptionUpdateState()
        assertFalse(state.canCancel)
        assertEquals(5_000L, SubscriptionUpdatePolicy.CANCEL_BUTTON_DELAY_MS)
    }

    @Test
    fun `canCancel toggles cleanly while updating and resets to false on completion or reset`() {
        val updatingInitial = SubscriptionUpdateState(
            phase = SubscriptionUpdatePhase.UPDATING,
            targetGroupName = "sub:VIP",
            targetDisplayName = "VIP",
            detailText = "Syncing servers..."
        )
        assertFalse(updatingInitial.canCancel)
        assertTrue(updatingInitial.isLocked)

        val updatingCancelable = updatingInitial.copy(canCancel = true)
        assertTrue(updatingCancelable.canCancel)
        assertTrue(updatingCancelable.isLocked)

        val reset = SubscriptionUpdateState()
        assertFalse(reset.canCancel)
        assertFalse(reset.isLocked)
    }
}
