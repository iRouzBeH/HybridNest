package dev.rouzbeh.hybridvpn

import dev.rouzbeh.hybridvpn.service.ConnectionState
import dev.rouzbeh.hybridvpn.service.VpnStateManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class UptimeFreezeTest {

    private var fakeNowMs = 100_000L

    @Before
    fun setup() {
        fakeNowMs = 100_000L
        VpnStateManager.nowMsProvider = { fakeNowMs }
        VpnStateManager.clearPreservedUptime()
        VpnStateManager.stopEngine()
        VpnStateManager.clearIntentionalCancel()
        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
    }

    @After
    fun teardown() {
        VpnStateManager.clearPreservedUptime()
        VpnStateManager.stopEngine()
        VpnStateManager.clearIntentionalCancel()
        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
        VpnStateManager.nowMsProvider = { System.currentTimeMillis() }
    }

    @Test
    fun `uptime freezes when entering waiting for network and stays fixed as clock advances`() {
        VpnStateManager.updateState(ConnectionState.CONNECTED)
        assertEquals(100_000L, VpnStateManager.connectionStartTime)
        assertNull(VpnStateManager.frozenUptimeMs.value)

        fakeNowMs = 123_000L
        VpnStateManager.setWaitingForNetwork(true)
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)

        fakeNowMs = 138_000L
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)

        // Calling setWaitingForNetwork(true) repeatedly must not overwrite the frozen snapshot
        VpnStateManager.setWaitingForNetwork(true)
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)
    }

    @Test
    fun `prepareForAutoReconnect preserves frozen uptime across reconnect transitions and resumes seamlessly`() {
        VpnStateManager.updateState(ConnectionState.CONNECTED)

        fakeNowMs = 123_000L
        VpnStateManager.setWaitingForNetwork(true)
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)

        fakeNowMs = 138_000L
        VpnStateManager.prepareForAutoReconnect()
        VpnStateManager.setWaitingForNetwork(false)
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)

        VpnStateManager.updateState(ConnectionState.RECONNECTING)
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)

        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)

        VpnStateManager.updateState(ConnectionState.CONNECTING)
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)

        fakeNowMs = 140_000L
        VpnStateManager.updateState(ConnectionState.CONNECTED)
        assertNull(VpnStateManager.frozenUptimeMs.value)

        fakeNowMs = 145_000L
        val elapsedMs = fakeNowMs - VpnStateManager.connectionStartTime
        assertEquals(28_000L, elapsedMs)
    }

    @Test
    fun `prepareForAutoReconnect snapshots active uptime even without prior waiting state`() {
        VpnStateManager.updateState(ConnectionState.CONNECTED)

        fakeNowMs = 115_000L
        VpnStateManager.prepareForAutoReconnect()
        assertEquals(15_000L, VpnStateManager.frozenUptimeMs.value)

        VpnStateManager.updateState(ConnectionState.RECONNECTING)
        assertEquals(15_000L, VpnStateManager.frozenUptimeMs.value)

        fakeNowMs = 118_000L
        VpnStateManager.updateState(ConnectionState.CONNECTED)
        assertNull(VpnStateManager.frozenUptimeMs.value)

        fakeNowMs = 122_000L
        val elapsedMs = fakeNowMs - VpnStateManager.connectionStartTime
        assertEquals(19_000L, elapsedMs)
    }

    @Test
    fun `clearing waiting for network while still connected resumes uptime seamlessly from frozen second`() {
        VpnStateManager.updateState(ConnectionState.CONNECTED)

        fakeNowMs = 123_000L
        VpnStateManager.setWaitingForNetwork(true)
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)

        fakeNowMs = 138_000L
        VpnStateManager.setWaitingForNetwork(false)
        assertNull(VpnStateManager.frozenUptimeMs.value)

        fakeNowMs = 145_000L
        val elapsedMs = fakeNowMs - VpnStateManager.connectionStartTime
        assertEquals(30_000L, elapsedMs)
    }

    @Test
    fun `intentional disconnect resets connectionStartTime and clears frozen uptime and traffic counters`() {
        VpnStateManager.updateState(ConnectionState.CONNECTED)
        VpnStateManager.updateSpeed("2.5 MB", "750.0 KB", 2_500_000L, 750_000L)

        fakeNowMs = 123_000L
        VpnStateManager.setWaitingForNetwork(true)
        VpnStateManager.prepareForAutoReconnect()
        assertEquals(23_000L, VpnStateManager.frozenUptimeMs.value)

        VpnStateManager.beginIntentionalCancel()
        VpnStateManager.stopEngine()
        VpnStateManager.updateState(ConnectionState.DISCONNECTED)

        assertEquals(0L, VpnStateManager.connectionStartTime)
        assertNull(VpnStateManager.frozenUptimeMs.value)
        assertEquals(Pair("0 B", "0 B"), VpnStateManager.speed.value)
        assertEquals(Pair(0L, 0L), VpnStateManager.rawSpeed.value)
    }

    @Test
    fun `failed auto-reconnect clears preserved and frozen uptime without leaking`() {
        VpnStateManager.updateState(ConnectionState.CONNECTED)

        fakeNowMs = 123_000L
        VpnStateManager.prepareForAutoReconnect()
        VpnStateManager.updateState(ConnectionState.RECONNECTING)
        VpnStateManager.updateStateFromNative(3) // maps to FAILED

        assertEquals(ConnectionState.FAILED, VpnStateManager.connectionState.value)
        assertNull(VpnStateManager.frozenUptimeMs.value)
        assertEquals(0L, VpnStateManager.connectionStartTime)

        fakeNowMs = 200_000L
        VpnStateManager.updateState(ConnectionState.CONNECTED)
        assertEquals(200_000L, VpnStateManager.connectionStartTime)
    }
}
