package dev.rouzbeh.hybridvpn.core.vpn

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException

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

    @Test
    fun `proxied session skips VPN-network getAllByName diagnostic`() {
        var resolved = false
        val logs = mutableListOf<String>()
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 10809))

        val ran = ConnectivityDiagnostics.runVpnNetworkDnsDiagnostic(
            sessionId = 42L,
            proxy = proxy,
            onLog = { logs.add(it) },
            resolveHost = {
                resolved = true
                emptyArray()
            }
        )

        assertFalse("Proxied mode must skip VPN-network DNS diagnostic", ran)
        assertFalse("Resolver must not be invoked in proxied mode", resolved)
        assertTrue("No VPN DNS failure log should be emitted in proxied mode", logs.isEmpty())
    }

    @Test
    fun `direct session executes VPN-network getAllByName diagnostic and reports failure cleanly`() {
        var resolvedHost: String? = null
        val logs = mutableListOf<String>()

        val ran = ConnectivityDiagnostics.runVpnNetworkDnsDiagnostic(
            sessionId = 9L,
            proxy = Proxy.NO_PROXY,
            onLog = { logs.add(it) },
            resolveHost = { host ->
                resolvedHost = host
                throw UnknownHostException("Unable to resolve host \"$host\"")
            }
        )

        assertTrue("Direct mode must execute VPN-network DNS diagnostic", ran)
        assertEquals("cp.cloudflare.com", resolvedHost)
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("diag: getAllByName on VPN network FAILED"))
    }

    @Test
    fun `proxied session reports genuine HttpFailure when proxied HTTP returns 503`() = runBlocking {
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 10809))
        val verdict = ConnectivityDiagnostics.runCheckInternal(
            sessionId = 15L,
            budgetMs = 10_000L,
            proxy = proxy,
            onLog = {},
            httpProbe = { _, _ -> 503 },
            delayFn = {},
            nowMs = { 1000L }
        )

        assertTrue("Expected HttpFailure on genuine 503 response", verdict is ConnectivityDiagnostics.Verdict.HttpFailure)
        assertEquals(503, (verdict as ConnectivityDiagnostics.Verdict.HttpFailure).code)
    }
}
