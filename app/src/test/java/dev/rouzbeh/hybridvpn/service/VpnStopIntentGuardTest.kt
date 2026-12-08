package dev.rouzbeh.hybridvpn.service

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VpnStopIntentGuardTest {

    @Before
    fun setup() {
        VpnStateManager.clearPreservedUptime()
        VpnStateManager.clearIntentionalCancel()
        VpnStateManager.setCurrentSessionId(0L)
        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
    }

    @After
    fun teardown() {
        VpnStateManager.clearPreservedUptime()
        VpnStateManager.clearIntentionalCancel()
        VpnStateManager.setCurrentSessionId(0L)
        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
    }

    @Test
    fun `shouldIgnoreStopIntent ignores only mismatched positive session IDs`() {
        assertFalse(VpnStopIntentGuard.shouldIgnoreStopIntent(-1L, 100L))
        assertFalse(VpnStopIntentGuard.shouldIgnoreStopIntent(0L, 100L))
        assertFalse(VpnStopIntentGuard.shouldIgnoreStopIntent(100L, 0L))
        assertFalse(VpnStopIntentGuard.shouldIgnoreStopIntent(100L, 100L))

        assertTrue(VpnStopIntentGuard.shouldIgnoreStopIntent(100L, 200L))
    }

    @Test
    fun `resolveStopTransitionState preserves RECONNECTING and maps canceling vs disconnecting accurately`() {
        for (state in ConnectionState.values()) {
            assertEquals(
                ConnectionState.RECONNECTING,
                VpnStopIntentGuard.resolveStopTransitionState(state, isReconnectStop = true)
            )
        }

        assertEquals(
            ConnectionState.RECONNECTING,
            VpnStopIntentGuard.resolveStopTransitionState(ConnectionState.RECONNECTING, isReconnectStop = false)
        )
        assertEquals(
            ConnectionState.CANCELING,
            VpnStopIntentGuard.resolveStopTransitionState(ConnectionState.CONNECTING, isReconnectStop = false)
        )
        assertEquals(
            ConnectionState.CANCELING,
            VpnStopIntentGuard.resolveStopTransitionState(ConnectionState.CANCELING, isReconnectStop = false)
        )
        assertEquals(
            ConnectionState.DISCONNECTING,
            VpnStopIntentGuard.resolveStopTransitionState(ConnectionState.CONNECTED, isReconnectStop = false)
        )
    }

    @Test
    fun `VpnStateManager preserves RECONNECTING across native cancel error and native connecting signal`() {
        VpnStateManager.updateState(ConnectionState.RECONNECTING)
        VpnStateManager.beginIntentionalCancel()

        // OpenConnect native abort (-4) emits stateCode = 3 while intentionalCancelInFlight=true
        VpnStateManager.updateStateFromNative(3)
        assertEquals(ConnectionState.RECONNECTING, VpnStateManager.connectionState.value)

        // OpenConnect native startup emits stateCode = 1 (CONNECTING) while reconnecting
        VpnStateManager.updateStateFromNative(1)
        assertEquals(ConnectionState.RECONNECTING, VpnStateManager.connectionState.value)

        // Reaching CONNECTED clears RECONNECTING cleanly
        VpnStateManager.updateStateFromNative(2)
        assertEquals(ConnectionState.CONNECTED, VpnStateManager.connectionState.value)
    }
}
