package dev.rouzbeh.hybridvpn.feature.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V2rayPingPillStateTest {

    @Test
    fun untestedLatencyResolvesToTest() {
        val state = V2rayPingPillStateResolver.resolve(pingMs = 0L, isMeasuring = false)

        assertEquals(V2rayPingPillStatus.UNTESTED, state.status)
        assertEquals("Test", state.label)
        assertEquals("Test server latency", state.contentDescription)
        assertTrue(state.isClickable)
    }

    @Test
    fun failedAndNegativeSentinelsResolveToRetry() {
        for (negative in listOf(-1L, -2L, -500L, Long.MIN_VALUE)) {
            val state = V2rayPingPillStateResolver.resolve(pingMs = negative, isMeasuring = false)
            assertEquals("Expected RETRY for pingMs=$negative", V2rayPingPillStatus.RETRY, state.status)
            assertEquals("-1", state.label)
            assertEquals("Ping failed, tap to retest", state.contentDescription)
            assertTrue(state.isClickable)
        }
    }

    @Test
    fun positiveLatencyRetainsFormattedMillisecondsLabel() {
        val state = V2rayPingPillStateResolver.resolve(pingMs = 127L, isMeasuring = false)

        assertEquals(V2rayPingPillStatus.MEASURED, state.status)
        assertEquals("127 ms", state.label)
        assertEquals("Server latency 127 milliseconds. Tap to retest", state.contentDescription)
        assertTrue(state.isClickable)
    }

    @Test
    fun activeMeasurementOverridesHistoricalFailedLatency() {
        val state = V2rayPingPillStateResolver.resolve(pingMs = -1L, isMeasuring = true)

        assertEquals(V2rayPingPillStatus.MEASURING, state.status)
        assertEquals("", state.label)
        assertEquals("Testing server latency", state.contentDescription)
        assertFalse(state.isClickable)
    }

    @Test
    fun activeMeasurementOverridesHistoricalSuccessfulAndUntestedLatencies() {
        for (historical in listOf(0L, 127L, 1L, 999L)) {
            val state = V2rayPingPillStateResolver.resolve(pingMs = historical, isMeasuring = true)
            assertEquals(V2rayPingPillStatus.MEASURING, state.status)
            assertFalse(state.isClickable)
        }
    }

    @Test
    fun completionAfterFailureReturnsToRetry() {
        val measuring = V2rayPingPillStateResolver.resolve(pingMs = -1L, isMeasuring = true)
        assertEquals(V2rayPingPillStatus.MEASURING, measuring.status)

        val completed = V2rayPingPillStateResolver.resolve(pingMs = -1L, isMeasuring = false)
        assertEquals(V2rayPingPillStatus.RETRY, completed.status)
        assertEquals("-1", completed.label)
        assertTrue(completed.isClickable)
    }

    @Test
    fun completionAfterSuccessReturnsToMeasuredLatency() {
        val measuring = V2rayPingPillStateResolver.resolve(pingMs = -1L, isMeasuring = true)
        assertEquals(V2rayPingPillStatus.MEASURING, measuring.status)

        val completed = V2rayPingPillStateResolver.resolve(pingMs = 84L, isMeasuring = false)
        assertEquals(V2rayPingPillStatus.MEASURED, completed.status)
        assertEquals("84 ms", completed.label)
        assertTrue(completed.isClickable)
    }

    @Test
    fun queuedProfileInActiveBatchPreservesHistoricalPresentationAndRetryEligibility() {
        val queuedProfileId = 42
        val activeWorkerId = 1
        val progressState = V2rayPingProgressState()
            .startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB)
            .startProfileInBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, activeWorkerId)

        assertTrue(V2rayTabOrderResolver.SINGLE_LINKS_TAB in progressState.activeBatchGroups)
        assertFalse(queuedProfileId in progressState.activeProfileIds)

        val queuedFailed = V2rayPingPillStateResolver.resolve(
            pingMs = -1L,
            isMeasuring = queuedProfileId in progressState.activeProfileIds
        )
        assertEquals(V2rayPingPillStatus.RETRY, queuedFailed.status)
        assertEquals("-1", queuedFailed.label)
        assertTrue(queuedFailed.isClickable)

        val queuedSuccess = V2rayPingPillStateResolver.resolve(
            pingMs = 210L,
            isMeasuring = queuedProfileId in progressState.activeProfileIds
        )
        assertEquals(V2rayPingPillStatus.MEASURED, queuedSuccess.status)
        assertEquals("210 ms", queuedSuccess.label)
        assertTrue(queuedSuccess.isClickable)

        val nowMeasuring = progressState.startProfileInBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, queuedProfileId)
        val activeState = V2rayPingPillStateResolver.resolve(
            pingMs = -1L,
            isMeasuring = queuedProfileId in nowMeasuring.activeProfileIds
        )
        assertEquals(V2rayPingPillStatus.MEASURING, activeState.status)
        assertFalse(activeState.isClickable)
    }

    @Test
    fun consecutiveFailedAttemptsRetainActionableRetryEligibility() {
        val firstIdle = V2rayPingPillStateResolver.resolve(pingMs = -1L, isMeasuring = false)
        assertEquals(V2rayPingPillStatus.RETRY, firstIdle.status)
        assertTrue(firstIdle.isClickable)

        val firstRunning = V2rayPingPillStateResolver.resolve(pingMs = -1L, isMeasuring = true)
        assertEquals(V2rayPingPillStatus.MEASURING, firstRunning.status)
        assertFalse(firstRunning.isClickable)

        val secondIdle = V2rayPingPillStateResolver.resolve(pingMs = -1L, isMeasuring = false)
        assertEquals(V2rayPingPillStatus.RETRY, secondIdle.status)
        assertEquals("-1", secondIdle.label)
        assertTrue(secondIdle.isClickable)
    }
}
