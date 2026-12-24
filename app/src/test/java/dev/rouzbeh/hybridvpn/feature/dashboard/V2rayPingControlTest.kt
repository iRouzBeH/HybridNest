package dev.rouzbeh.hybridvpn.feature.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V2rayPingControlTest {

    @Test
    fun `1 SingleLinks tab idle hides update subscription, stop ping action, stop banner, and shows retest failed`() {
        val state = V2rayTabMenuPolicy.resolveMenuState(
            selectedTab = V2rayTabOrderResolver.SINGLE_LINKS_TAB,
            activePingTabs = emptySet()
        )
        assertFalse("showUpdateSubscription must be false for SingleLinks", state.showUpdateSubscription)
        assertFalse("showStopPingAction must be false when SingleLinks is idle", state.showStopPingAction)
        assertFalse("showStopPingBanner must be false when SingleLinks is idle", state.showStopPingBanner)
        assertTrue("showRetestFailedAction must be true when SingleLinks is idle", state.showRetestFailedAction)
        assertTrue("showDeleteFailedAction must be true when SingleLinks is idle and unblocked", state.showDeleteFailedAction)

        val blocked = V2rayTabMenuPolicy.resolveMenuState(
            selectedTab = V2rayTabOrderResolver.SINGLE_LINKS_TAB,
            activePingTabs = emptySet(),
            isDeleteFailedBlocked = true
        )
        assertFalse("showDeleteFailedAction must be false when blocked by active work or VPN lock", blocked.showDeleteFailedAction)
    }

    @Test
    fun `2 SingleLinks tab pinging hides update subscription, hides retest failed, and shows stop ping action and stop banner`() {
        val state = V2rayTabMenuPolicy.resolveMenuState(
            selectedTab = V2rayTabOrderResolver.SINGLE_LINKS_TAB,
            activePingTabs = setOf(V2rayTabOrderResolver.SINGLE_LINKS_TAB)
        )
        assertFalse("showUpdateSubscription must be false for SingleLinks", state.showUpdateSubscription)
        assertTrue("showStopPingAction must be true when SingleLinks is pinging", state.showStopPingAction)
        assertTrue("showStopPingBanner must be true when SingleLinks is pinging", state.showStopPingBanner)
        assertFalse("showRetestFailedAction must be false while SingleLinks batch is pinging", state.showRetestFailedAction)
        assertFalse("showDeleteFailedAction must be false while SingleLinks batch is pinging", state.showDeleteFailedAction)
    }

    @Test
    fun `3 subscription tab idle shows update subscription and hides stop ping action, banner, and retest failed`() {
        val subTab = "sub:VIP"
        val state = V2rayTabMenuPolicy.resolveMenuState(
            selectedTab = subTab,
            activePingTabs = emptySet()
        )
        assertTrue("showUpdateSubscription must be true on subscription tab", state.showUpdateSubscription)
        assertFalse("showStopPingAction must be false on subscription tab", state.showStopPingAction)
        assertFalse("showStopPingBanner must be false on subscription tab", state.showStopPingBanner)
        assertFalse("showRetestFailedAction must be false on subscription tab", state.showRetestFailedAction)
        assertFalse("showDeleteFailedAction must always be false on subscription tab", state.showDeleteFailedAction)
    }

    @Test
    fun `4 subscription tab pinging shows update subscription and keeps banner and retest failed hidden`() {
        val subTab = "sub:VIP"
        val state = V2rayTabMenuPolicy.resolveMenuState(
            selectedTab = subTab,
            activePingTabs = setOf(subTab)
        )
        assertTrue("showUpdateSubscription must be true on subscription tab", state.showUpdateSubscription)
        assertFalse("showStopPingAction must be false for subscription pinging", state.showStopPingAction)
        assertFalse("showStopPingBanner must be false for subscription pinging", state.showStopPingBanner)
        assertFalse("showRetestFailedAction must be false on subscription tab", state.showRetestFailedAction)
        assertFalse("showDeleteFailedAction must remain false on subscription tab", state.showDeleteFailedAction)
    }

    @Test
    fun `5 subscription tab selected while SingleLinks is pinging in background does not show banner or retest failed`() {
        val subTab = "sub:VIP"
        val state = V2rayTabMenuPolicy.resolveMenuState(
            selectedTab = subTab,
            activePingTabs = setOf(V2rayTabOrderResolver.SINGLE_LINKS_TAB)
        )
        assertTrue("showUpdateSubscription must be true on subscription tab", state.showUpdateSubscription)
        assertFalse("showStopPingAction must be false when subscription is selected", state.showStopPingAction)
        assertFalse("showStopPingBanner must be false on subscription tab even if SingleLinks is pinging in background", state.showStopPingBanner)
        assertFalse("showRetestFailedAction must remain false on subscription tab", state.showRetestFailedAction)
        assertFalse("showDeleteFailedAction must remain false on subscription tab", state.showDeleteFailedAction)
    }

    @Test
    fun `6 SingleLinks tab selected while a subscription tab is pinging stays idle and keeps retest failed available`() {
        val state = V2rayTabMenuPolicy.resolveMenuState(
            selectedTab = V2rayTabOrderResolver.SINGLE_LINKS_TAB,
            activePingTabs = setOf("sub:VIP", "sub:Pro")
        )
        assertFalse("showUpdateSubscription must be false on SingleLinks", state.showUpdateSubscription)
        assertFalse("showStopPingAction must be false when SingleLinks is not the one pinging", state.showStopPingAction)
        assertFalse("showStopPingBanner must be false when SingleLinks is not pinging", state.showStopPingBanner)
        assertTrue("showRetestFailedAction remains true when only subscription tabs are pinging", state.showRetestFailedAction)
        assertTrue("showDeleteFailedAction remains true when only subscription tabs are pinging", state.showDeleteFailedAction)
    }

    @Test
    fun `7 PingProgress clamps edge cases and prevents division by zero or NaN`() {
        // Zero total
        val zeroTotal = PingProgress(completed = 0, total = 0)
        assertEquals(0, zeroTotal.safeTotal)
        assertEquals(0, zeroTotal.safeCompleted)
        assertEquals(0f, zeroTotal.fraction, 0.0001f)
        assertFalse(zeroTotal.isComplete)

        // Negative values
        val negativeValues = PingProgress(completed = -5, total = -10)
        assertEquals(0, negativeValues.safeTotal)
        assertEquals(0, negativeValues.safeCompleted)
        assertEquals(0f, negativeValues.fraction, 0.0001f)
        assertFalse(negativeValues.isComplete)

        // Negative completed with positive total
        val negCompleted = PingProgress(completed = -3, total = 100)
        assertEquals(100, negCompleted.safeTotal)
        assertEquals(0, negCompleted.safeCompleted)
        assertEquals(0f, negCompleted.fraction, 0.0001f)
        assertFalse(negCompleted.isComplete)

        // Completed > Total clamps safely to 1.0f
        val overflow = PingProgress(completed = 150, total = 100)
        assertEquals(100, overflow.safeTotal)
        assertEquals(100, overflow.safeCompleted)
        assertEquals(1.0f, overflow.fraction, 0.0001f)
        assertTrue(overflow.isComplete)
    }

    @Test
    fun `8 PingProgress normal progression computes fraction and completion status accurately`() {
        val p0 = PingProgress(completed = 0, total = 1000)
        assertEquals(0, p0.safeCompleted)
        assertEquals(1000, p0.safeTotal)
        assertEquals(0.0f, p0.fraction, 0.0001f)
        assertFalse(p0.isComplete)

        val p250 = PingProgress(completed = 250, total = 1000)
        assertEquals(250, p250.safeCompleted)
        assertEquals(1000, p250.safeTotal)
        assertEquals(0.25f, p250.fraction, 0.0001f)
        assertFalse(p250.isComplete)

        val p750 = PingProgress(completed = 750, total = 1000)
        assertEquals(750, p750.safeCompleted)
        assertEquals(1000, p750.safeTotal)
        assertEquals(0.75f, p750.fraction, 0.0001f)
        assertFalse(p750.isComplete)

        val p1000 = PingProgress(completed = 1000, total = 1000)
        assertEquals(1000, p1000.safeCompleted)
        assertEquals(1000, p1000.safeTotal)
        assertEquals(1.0f, p1000.fraction, 0.0001f)
        assertTrue(p1000.isComplete)
    }

    @Test
    fun `9 V2rayPingProgressState starting a batch registers group without marking queued profiles active until measured`() {
        val state = V2rayPingProgressState()
        assertTrue(state.activeProfileIds.isEmpty())
        assertTrue(state.activeBatchGroups.isEmpty())

        val batchState = state.startBatch("SingleLinks")
        assertEquals(setOf("SingleLinks"), batchState.activeBatchGroups)
        assertTrue(batchState.activeProfileIds.isEmpty())

        val measuring = batchState
            .startProfileInBatch("SingleLinks", 1)
            .startProfileInBatch("SingleLinks", 2)
        assertEquals(setOf(1, 2), measuring.activeProfileIds)
        assertEquals(setOf(1, 2), measuring.batchByGroup["SingleLinks"])
    }

    @Test
    fun `10 V2rayPingProgressState finishing active batch profiles removes only finished IDs and keeps batch active until cleared`() {
        val batchState = V2rayPingProgressState()
            .startBatch("sub:VIP")
            .startProfileInBatch("sub:VIP", 10)
            .startProfileInBatch("sub:VIP", 20)
            .startProfileInBatch("sub:VIP", 30)

        val afterOne = batchState.finishProfileInBatch("sub:VIP", 20)
        assertEquals(setOf(10, 30), afterOne.activeProfileIds)
        assertEquals(setOf("sub:VIP"), afterOne.activeBatchGroups)

        val afterSecond = afterOne.finishProfileInBatch("sub:VIP", 10)
        assertEquals(setOf(30), afterSecond.activeProfileIds)

        // Finishing the last currently executing worker empties active IDs while batch remains active
        val afterLastWorker = afterSecond.finishProfileInBatch("sub:VIP", 30)
        assertTrue(afterLastWorker.activeProfileIds.isEmpty())
        assertTrue(afterLastWorker.batchByGroup.containsKey("sub:VIP"))
        assertEquals(setOf("sub:VIP"), afterLastWorker.activeBatchGroups)

        val cleared = afterLastWorker.clearBatch("sub:VIP")
        assertFalse(cleared.batchByGroup.containsKey("sub:VIP"))
        assertTrue(cleared.activeBatchGroups.isEmpty())
    }

    @Test
    fun `11 V2rayPingProgressState concurrent batches on two different groups remain independent and clearing TabA does not clear TabB`() {
        val s1 = V2rayPingProgressState()
            .startBatch("TabA")
            .startProfileInBatch("TabA", 100)
            .startProfileInBatch("TabA", 101)
            .startBatch("TabB")
            .startProfileInBatch("TabB", 200)
            .startProfileInBatch("TabB", 201)

        assertEquals(setOf(100, 101, 200, 201), s1.activeProfileIds)
        assertEquals(setOf("TabA", "TabB"), s1.activeBatchGroups)

        val s2 = s1.clearBatch("TabA")
        assertEquals(setOf(200, 201), s2.activeProfileIds)
        assertFalse(s2.batchByGroup.containsKey("TabA"))
        assertEquals(setOf("TabB"), s2.activeBatchGroups)
        assertEquals(setOf(200, 201), s2.batchByGroup["TabB"])
    }

    @Test
    fun `12 V2rayPingProgressState stopping or clearing a batch immediately clears all active IDs and group state`() {
        val s = V2rayPingProgressState()
            .startBatch("SingleLinks")
            .startProfileInBatch("SingleLinks", 1)
            .startProfileInBatch("SingleLinks", 2)
            .startProfileInBatch("SingleLinks", 3)
        assertEquals(3, s.activeProfileIds.size)

        val stopped = s.clearBatch("SingleLinks")
        assertTrue("Stopping a batch must immediately clear all active IDs", stopped.activeProfileIds.isEmpty())
        assertFalse(stopped.batchByGroup.containsKey("SingleLinks"))
        assertTrue(stopped.activeBatchGroups.isEmpty())
    }

    @Test
    fun `13 V2rayPingProgressState single ping IDs remain independent of batch IDs across finish and clear operations`() {
        val s = V2rayPingProgressState()
            .startBatch("TabA")
            .startProfileInBatch("TabA", 1)
            .startProfileInBatch("TabA", 2)
            .startSingle(99)

        assertEquals(setOf(1, 2, 99), s.activeProfileIds)
        assertEquals(setOf(99), s.singleIds)

        // Clearing batch does not prematurely clear single ping
        val clearedBatch = s.clearBatch("TabA")
        assertEquals(setOf(99), clearedBatch.activeProfileIds)
        assertEquals(setOf(99), clearedBatch.singleIds)

        // Finishing single ping does not alter batch IDs
        val restoredBatch = s.finishSingle(99)
        assertEquals(setOf(1, 2), restoredBatch.activeProfileIds)
        assertTrue(restoredBatch.singleIds.isEmpty())
    }

    @Test
    fun `14 V2rayPingProgressState edge cases and idempotent transitions handle non-existent IDs and inactive groups safely`() {
        val initial = V2rayPingProgressState()

        // Finishing non-existent single id is a no-op
        val s1 = initial.finishSingle(123)
        assertEquals(initial, s1)

        // Starting or finishing profile on non-existent group is a no-op
        assertEquals(initial, initial.startProfileInBatch("non_existent", 456))
        assertEquals(initial, initial.finishProfileInBatch("non_existent", 456))

        val sWithBatch = initial.startBatch("TabA").startProfileInBatch("TabA", 10)
        assertEquals(sWithBatch, sWithBatch.finishProfileInBatch("TabA", 999))
        assertEquals(sWithBatch, sWithBatch.startProfileInBatch("TabA", 10))
        assertEquals(sWithBatch, sWithBatch.startBatch("TabA"))

        // Clearing non-existent group is a no-op
        assertEquals(initial, initial.clearBatch("ghost"))

        // Starting single with existing id is idempotent
        val s5 = initial.startSingle(50).startSingle(50)
        assertEquals(setOf(50), s5.singleIds)
    }
}
