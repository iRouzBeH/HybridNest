package dev.rouzbeh.hybridvpn

import dev.rouzbeh.hybridvpn.core.vpn.ConnectivityDiagnostics
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Proxy

/**
 * Verdict-classification contract: the diagnostic layer classifies outcomes, it
 * never decides engine lifecycle. The device-behavior guarantee (a DnsFailure does
 * NOT disconnect a ready session) lives in HybridVpnService.launchConnectivityCheck,
 * whose code path exclusively maps non-Verified verdicts to
 * VpnStateManager.setConnectivityDegraded(true) — verified by inspection of the
 * single `when` over the verdict there.
 */
class ConnectivityDiagnosticsTest {

    @Test
    fun `HTTP 204 is Verified`() {
        val v = ConnectivityDiagnostics.classifyResponse(204)
        assertTrue(v is ConnectivityDiagnostics.Verdict.Verified)
    }

    @Test
    fun `HTTP 200 is Verified`() {
        val v = ConnectivityDiagnostics.classifyResponse(200)
        assertTrue(v is ConnectivityDiagnostics.Verdict.Verified)
    }

    @Test
    fun `redirect is an HttpFailure not Verified`() {
        val v = ConnectivityDiagnostics.classifyResponse(302)
        assertTrue(v is ConnectivityDiagnostics.Verdict.HttpFailure)
        assertEquals(302, (v as ConnectivityDiagnostics.Verdict.HttpFailure).code)
    }

    @Test
    fun `captive-portal style 403 is an HttpFailure`() {
        val v = ConnectivityDiagnostics.classifyResponse(403)
        assertTrue(v is ConnectivityDiagnostics.Verdict.HttpFailure)
    }

    @Test
    fun `5xx is an HttpFailure`() {
        val v = ConnectivityDiagnostics.classifyResponse(503)
        assertTrue(v is ConnectivityDiagnostics.Verdict.HttpFailure)
    }

    @Test
    fun `connection error (-1) is Inconclusive`() {
        val v = ConnectivityDiagnostics.classifyResponse(-1)
        assertTrue(v is ConnectivityDiagnostics.Verdict.Inconclusive)
    }

    @Test
    fun `proxied session skips unproxied ISP DNS and raw TCP probes and verifies via proxy`() = runBlocking {
        var dnsCalled = false
        var tcpCalled = false
        var probedUrl: String? = null
        val logs = mutableListOf<String>()
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 10809))

        val verdict = ConnectivityDiagnostics.runCheckInternal(
            sessionId = 42L,
            budgetMs = 10_000L,
            proxy = proxy,
            probeUrl = "https://www.google.com/generate_204",
            onLog = { logs.add(it) },
            dnsProbe = {
                dnsCalled = true
                ConnectivityDiagnostics.DnsResult.Failure("ISP blocked")
            },
            tcpProbe = {
                tcpCalled = true
                ConnectivityDiagnostics.TcpResult(false, "1.1.1.1 blocked by ISP")
            },
            httpProbe = { _, url ->
                probedUrl = url
                204
            },
            delayFn = {},
            nowMs = { 1000L }
        )

        assertFalse("Proxied check must skip unproxied DNS probe", dnsCalled)
        assertFalse("Proxied check must skip unproxied 1.1.1.1 TCP probe", tcpCalled)
        assertEquals("https://www.google.com/generate_204", probedUrl)
        assertTrue("Expected Verified verdict when proxied HTTP returns 204", verdict is ConnectivityDiagnostics.Verdict.Verified)
    }

    @Test
    fun `direct session still runs DNS stage and reports DnsFailure when DNS fails`() = runBlocking {
        var dnsCalled = false
        val verdict = ConnectivityDiagnostics.runCheckInternal(
            sessionId = 7L,
            budgetMs = 10_000L,
            proxy = Proxy.NO_PROXY,
            onLog = {},
            dnsProbe = {
                dnsCalled = true
                ConnectivityDiagnostics.DnsResult.Failure("NXDOMAIN")
            },
            tcpProbe = { ConnectivityDiagnostics.TcpResult(true, "ok") },
            httpProbe = { _, _ -> 204 },
            delayFn = {},
            nowMs = { 1000L }
        )

        assertTrue(dnsCalled)
        assertTrue(verdict is ConnectivityDiagnostics.Verdict.DnsFailure)
    }
}
