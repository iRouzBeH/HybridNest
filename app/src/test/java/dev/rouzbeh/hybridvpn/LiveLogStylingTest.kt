package dev.rouzbeh.hybridvpn

import dev.rouzbeh.hybridvpn.feature.dashboard.LiveLogStyling
import dev.rouzbeh.hybridvpn.feature.dashboard.LogSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveLogStylingTest {

    @Test
    fun `extracts timestamp and numeric session tag cleanly`() {
        val parsed = LiveLogStyling.parse("[14:32:05] [42] [Info] app/proxyman/inbound: connection accepted")
        assertEquals("14:32:05", parsed.timestamp)
        assertEquals("42", parsed.sessionTag)
        assertEquals("[Info] app/proxyman/inbound: connection accepted", parsed.message)
        assertEquals(LogSeverity.INFO, parsed.severity)
    }

    @Test
    fun `extracts timestamp without session tag and leaves non-numeric bracket tag in message`() {
        val parsed = LiveLogStyling.parse("[09:15:44] [Warning] [123] failed to dial proxy")
        assertEquals("09:15:44", parsed.timestamp)
        assertNull(parsed.sessionTag)
        assertEquals("[Warning] [123] failed to dial proxy", parsed.message)
        assertEquals(LogSeverity.ERROR, parsed.severity)
    }

    @Test
    fun `handles plain log line without timestamp or session tag`() {
        val parsed = LiveLogStyling.parse("Plain informational message")
        assertNull(parsed.timestamp)
        assertNull(parsed.sessionTag)
        assertEquals("Plain informational message", parsed.message)
        assertEquals(LogSeverity.INFO, parsed.severity)
    }

    @Test
    fun `classifies error lines even when routing or dns terms appear`() {
        val lines = listOf(
            "[12:00:01] [7] Unable to resolve host example.com",
            "[12:00:02] [7] DNS route failed: connection refused",
            "[12:00:03] Fatal exception in native core",
            "[12:00:04] Handshake denied: invalid certificate"
        )
        lines.forEach { line ->
            assertEquals("Expected ERROR for: $line", LogSeverity.ERROR, LiveLogStyling.parse(line).severity)
        }
    }

    @Test
    fun `classifies warning lines accurately`() {
        val lines = listOf(
            "[12:01:00] [Warning] core/app/dns: fallback upstream active",
            "[12:01:01] Connectivity degraded, waiting for network",
            "[12:01:02] Probe timeout, scheduling retry"
        )
        lines.forEach { line ->
            assertEquals("Expected WARNING for: $line", LogSeverity.WARNING, LiveLogStyling.parse(line).severity)
        }
    }

    @Test
    fun `classifies success lines accurately`() {
        val lines = listOf(
            "[12:02:00] [12] Tunnel connected and ready",
            "[12:02:01] [12] HTTP 204 exit check verified",
            "[12:02:02] DNS OK, TCP OK — session established successfully"
        )
        lines.forEach { line ->
            assertEquals("Expected SUCCESS for: $line", LogSeverity.SUCCESS, LiveLogStyling.parse(line).severity)
        }
    }

    @Test
    fun `classifies routing and dns lines accurately`() {
        val lines = listOf(
            "[12:03:00] [5] [tun-in] tcp:1.1.1.1:443 -> proxy",
            "[12:03:01] [5] [dns-out] udp:8.8.8.8:53 -> direct",
            "[12:03:02] [socks-in] diag: mtu=1500 dns=1.1.1.1",
            "[12:03:03] Adding default route 0.0.0.0/0"
        )
        lines.forEach { line ->
            assertEquals("Expected ROUTING_DNS for: $line", LogSeverity.ROUTING_DNS, LiveLogStyling.parse(line).severity)
        }
    }

    @Test
    fun `classifies lifecycle lines accurately and does not confuse disconnected with connected`() {
        val lines = listOf(
            "[12:04:00] [9] Starting core with redacted profile",
            "[12:04:01] [9] Initializing core tunnel",
            "[12:04:02] [9] VPN disconnected cleanly",
            "[12:04:03] [9] Stop action received; teardown complete",
            "[12:04:04] [9] Reconnecting on network switch",
            "[12:04:05] [9] User requested cancel"
        )
        lines.forEach { line ->
            assertEquals("Expected LIFECYCLE for: $line", LogSeverity.LIFECYCLE, LiveLogStyling.parse(line).severity)
        }
    }
}
