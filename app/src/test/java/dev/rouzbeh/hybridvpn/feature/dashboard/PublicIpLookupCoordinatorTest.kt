package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.service.CountryConfidence
import dev.rouzbeh.hybridvpn.service.IpConfidence
import dev.rouzbeh.hybridvpn.service.NetworkInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class PublicIpLookupCoordinatorTest {

    private val p1 = "https://ipinfo.io/json"
    private val p2 = "https://ipwho.is/"
    private val p3 = "https://free.freeipapi.com/api/json"
    private val p4 = "https://api-ipv4.ip.sb/geoip"
    private val p5 = "https://ifconfig.co/json"

    private lateinit var executor: ExecutorService
    private lateinit var dispatcher: CoroutineDispatcher
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        executor = Executors.newCachedThreadPool()
        dispatcher = executor.asCoroutineDispatcher()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
    }

    @After
    fun tearDown() {
        scope.cancel()
        executor.shutdownNow()
    }

    private fun wifiIdentity(handle: Long = 101L) = NetworkIdentity(
        networkHandle = handle,
        transportSummary = "WIFI",
        hasVpnTransport = false,
        hasHttpProxy = false,
        linkSignature = "wlan0|192.168.1.5|"
    )

    private fun cellularIdentity(handle: Long = 202L) = NetworkIdentity(
        networkHandle = handle,
        transportSummary = "CELL",
        hasVpnTransport = false,
        hasHttpProxy = false,
        linkSignature = "rmnet_data0|10.1.2.3|"
    )

    @Test
    fun `two agreeing primary providers confirm IP and country in 2 requests`() = runBlocking {
        val calls = Collections.synchronizedList(mutableListOf<String>())
        val published = Collections.synchronizedList(mutableListOf<NetworkInfo>())
        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { _, url ->
                calls.add(url)
                when (url) {
                    p1 -> GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipinfo")
                    p2 -> GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipwho")
                    else -> error("Should not query fallback $url")
                }
            },
            onPublish = { _, info -> published.add(info) }
        )

        coordinator.requestLookup(LookupRouteKey.Disconnected(wifiIdentity()))!!.join()

        assertEquals(2, calls.size)
        assertTrue(calls.containsAll(listOf(p1, p2)))
        val finalInfo = published.last()
        assertEquals("5.160.12.34", finalInfo.ip)
        assertEquals("Iran", finalInfo.location)
        assertEquals("ir", finalInfo.flagCode)
        assertEquals(IpConfidence.CONFIRMED, finalInfo.ipConfidence)
        assertEquals(CountryConfidence.CONFIRMED, finalInfo.countryConfidence)
    }

    @Test
    fun `one blocked primary triggers Wave 2 fallback corroboration and cancels slower 4th provider`() = runBlocking {
        val started = Collections.synchronizedList(mutableListOf<String>())
        val p4Started = CountDownLatch(1)
        val cancelledP4 = CountDownLatch(1)
        val p4Gate = CompletableDeferred<Unit>()
        val published = Collections.synchronizedList(mutableListOf<NetworkInfo>())

        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { _, url ->
                started.add(url)
                when (url) {
                    p1 -> null // blocked/filtered
                    p2 -> GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipwho")
                    p3 -> {
                        p4Started.await(2, TimeUnit.SECONDS)
                        GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "freeipapi")
                    }
                    p4 -> {
                        p4Started.countDown()
                        try {
                            p4Gate.await()
                            GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipsb")
                        } catch (ce: CancellationException) {
                            cancelledP4.countDown()
                            throw ce
                        }
                    }
                    else -> error("Should not reach $url")
                }
            },
            onPublish = { _, info -> published.add(info) }
        )

        coordinator.requestLookup(LookupRouteKey.Disconnected(wifiIdentity()))!!.join()

        assertTrue("Slower 4th Wave-2 provider should be cancelled early", cancelledP4.await(2, TimeUnit.SECONDS))
        assertEquals(4, started.size)
        assertFalse(started.contains(p5))
        val finalInfo = published.last()
        assertEquals("5.160.12.34", finalInfo.ip)
        assertEquals("ir", finalInfo.flagCode)
        assertEquals(IpConfidence.CONFIRMED, finalInfo.ipConfidence)
        assertEquals(CountryConfidence.CONFIRMED, finalInfo.countryConfidence)
    }

    @Test
    fun `conflicting countries for same IP resolve via tie-breaker or stay neutral when unresolved`() {
        val resolved = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipinfo"),
                GeoIpResult("5.160.12.34", "de", "Germany", providerId = "ipwho"),
                GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "freeipapi")
            )
        )
        assertEquals("5.160.12.34", resolved.ip)
        assertEquals("ir", resolved.flagCode)
        assertEquals(IpConfidence.CONFIRMED, resolved.ipConfidence)
        assertEquals(CountryConfidence.CONFIRMED, resolved.countryConfidence)
        assertEquals("ir", NetworkInfoFlagResolver.resolveFlagCode(resolved))

        val tied = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipinfo"),
                GeoIpResult("5.160.12.34", "de", "Germany", providerId = "ipwho")
            )
        )
        assertEquals("5.160.12.34", tied.ip)
        assertEquals(IpConfidence.CONFIRMED, tied.ipConfidence)
        assertEquals(CountryConfidence.UNKNOWN, tied.countryConfidence)
        assertEquals("un", NetworkInfoFlagResolver.resolveFlagCode(tied))
    }

    @Test
    fun `matching countries with different IPs never count as confirmed IP`() {
        val outcome = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("2.31.203.3", "de", "Germany", providerId = "ipinfo"),
                GeoIpResult("49.12.1.1", "de", "Germany", providerId = "ipwho")
            )
        )
        assertEquals(IpConfidence.UNCERTAIN, outcome.ipConfidence)
        assertEquals("Uncertain", outcome.ip)
        assertEquals("un", outcome.flagCode)
    }

    @Test
    fun `single-provider availability shows a provisional non-Iranian flag`() = runBlocking {
        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { _, url ->
                if (url == p1) GeoIpResult("2.31.203.3", "de", "Germany", providerId = "ipinfo")
                else null
            },
            onPublish = { _, _ -> }
        )

        val info = coordinator.evaluateBounded(LookupRouteKey.Disconnected(wifiIdentity()))
        assertEquals("2.31.203.3", info.ip)
        assertEquals(IpConfidence.UNCONFIRMED, info.ipConfidence)
        assertEquals(CountryConfidence.UNCONFIRMED, info.countryConfidence)
        assertEquals("de", NetworkInfoFlagResolver.resolveFlagCode(info))
    }

    @Test
    fun `single Iranian observation shows the bundled flag and keeps the address masked`() {
        val info = PublicIpConsensus.evaluate(
            listOf(GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipinfo"))
        )
        assertEquals("ir", NetworkInfoFlagResolver.resolveFlagCode(info))
        assertEquals("Iran", info.location)
        assertEquals(CountryConfidence.UNCONFIRMED, info.countryConfidence)
        val masked = NetworkInfoIpPresentationResolver.resolve(info, isIpVisible = false)
        assertEquals("*.***.**.**", masked.displayText)
        assertEquals("IP address hidden", masked.contentDescription)
        assertTrue(networkLocationConfidenceExplanation(info, masked.effectiveIpConfidence).startsWith("One provider"))
    }

    @Test
    fun `provisional countries are neutral when the two IP families disagree`() {
        val info = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipinfo"),
                GeoIpResult("2606:4700::1111", "de", "Germany", providerId = "ipwho")
            )
        )
        assertEquals(IpConfidence.UNCONFIRMED, info.ipConfidence)
        assertEquals(CountryConfidence.UNKNOWN, info.countryConfidence)
        assertEquals("Unknown", info.location)
        assertEquals("un", NetworkInfoFlagResolver.resolveFlagCode(info))
    }

    @Test
    fun `one country vote for a corroborated IP keeps its actual confidence`() {
        val result = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipinfo"),
                GeoIpResult("5.160.12.34", "", "", providerId = "ipwho")
            )
        )
        assertEquals(IpConfidence.CONFIRMED, result.ipConfidence)
        assertEquals(CountryConfidence.UNCONFIRMED, result.countryConfidence)
        assertEquals("ir", NetworkInfoFlagResolver.resolveFlagCode(result))
    }

    @Test
    fun `completely conflicting IPs return UNCERTAIN and all-unavailable returns UNAVAILABLE`() = runBlocking {
        val conflicting = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("5.160.1.1", "ir", "Iran", providerId = "ipinfo"),
                GeoIpResult("2.31.203.3", "de", "Germany", providerId = "ipwho"),
                GeoIpResult("1.1.1.1", "au", "Australia", providerId = "freeipapi"),
                GeoIpResult("8.8.8.8", "us", "United States", providerId = "ipsb")
            )
        )
        assertEquals(IpConfidence.UNCERTAIN, conflicting.ipConfidence)
        assertEquals("Uncertain", conflicting.ip)
        assertEquals("un", NetworkInfoFlagResolver.resolveFlagCode(conflicting))

        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { _, _ -> null },
            onPublish = { _, _ -> }
        )
        val unavailable = coordinator.evaluateBounded(LookupRouteKey.ConnectedVpn(1L, "v2rayNG", 10), "VPN exit unavailable")
        assertEquals(IpConfidence.UNAVAILABLE, unavailable.ipConfidence)
        assertEquals("Unavailable", unavailable.ip)
        assertEquals("VPN exit unavailable", unavailable.location)
    }

    @Test
    fun `malformed responses and non-public IPs are rejected before consensus`() {
        val outcome = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("192.168.1.1", "de", "Germany", providerId = "ipinfo"),
                GeoIpResult("127.0.0.1", "de", "Germany", providerId = "ipwho"),
                GeoIpResult("fe80::1", "de", "Germany", providerId = "freeipapi"),
                GeoIpResult("bad-host.example", "de", "Germany", providerId = "ipsb")
            )
        )
        assertEquals(IpConfidence.UNAVAILABLE, outcome.ipConfidence)
    }

    @Test
    fun `IPv4-only, IPv6-only, and dual-stack precedence prevents single IPv4 from overriding corroborated IPv6`() {
        val v6Only = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("2A01:04F8:C012:0000:0000:0000:0000:0001", "de", "Germany", providerId = "ipinfo"),
                GeoIpResult("2a01:4f8:c012::1", "de", "Germany", providerId = "ipwho")
            )
        )
        assertEquals("2a01:4f8:c012::1", v6Only.ip)
        assertEquals(IpConfidence.CONFIRMED, v6Only.ipConfidence)
        assertEquals("de", NetworkInfoFlagResolver.resolveFlagCode(v6Only))

        val v6CorroboratedVsSingleV4 = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("2a01:4f8:c012::1", "de", "Germany", providerId = "ipinfo"),
                GeoIpResult("2a01:4f8:c012::1", "de", "Germany", providerId = "ipwho"),
                GeoIpResult("5.160.1.1", "ir", "Iran", providerId = "freeipapi")
            )
        )
        assertEquals("2a01:4f8:c012::1", v6CorroboratedVsSingleV4.ip)
        assertEquals(IpConfidence.CONFIRMED, v6CorroboratedVsSingleV4.ipConfidence)

        val bothCorroborated = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("2a01:4f8:c012::1", "de", "Germany", providerId = "ipinfo"),
                GeoIpResult("2a01:4f8:c012::1", "de", "Germany", providerId = "ipwho"),
                GeoIpResult("5.160.1.1", "ir", "Iran", providerId = "freeipapi"),
                GeoIpResult("5.160.1.1", "ir", "Iran", providerId = "ipsb")
            )
        )
        assertEquals("5.160.1.1", bothCorroborated.ip)
        assertEquals("ir", bothCorroborated.flagCode)
    }

    @Test
    fun `Iranian public IP with single conflicting foreign observation confirms IR without showing foreign flag`() {
        val outcome = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipinfo"),
                GeoIpResult("2.31.203.3", "de", "Germany", providerId = "ipwho"),
                GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "freeipapi")
            )
        )
        assertEquals("5.160.12.34", outcome.ip)
        assertEquals("ir", outcome.flagCode)
        assertEquals("Iran", outcome.location)
        assertEquals(IpConfidence.CONFIRMED, outcome.ipConfidence)
        assertEquals(CountryConfidence.CONFIRMED, outcome.countryConfidence)
    }

    @Test
    fun `legitimate Iranian VPN exit accepted when distinct from pre-tunnel IP and exact leak rejected`() = runBlocking {
        val preTunnelIp = "5.160.10.1"
        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { _, url ->
                when (url) {
                    p1 -> GeoIpResult("185.55.1.1", "ir", "Iran", providerId = "ipinfo")
                    p2 -> GeoIpResult("185.55.1.1", "ir", "Iran", providerId = "ipwho")
                    else -> null
                }
            },
            onPublish = { _, _ -> }
        )

        val vpnKey = LookupRouteKey.ConnectedVpn(sessionId = 7L, protocol = "v2rayNG", profileId = 9)
        val legit = coordinator.evaluateBounded(vpnKey) { res -> res.ip != preTunnelIp }
        assertEquals("185.55.1.1", legit.ip)
        assertEquals("ir", legit.flagCode)
        assertEquals(IpConfidence.CONFIRMED, legit.ipConfidence)

        val leaked = coordinator.evaluateBounded(vpnKey, unavailableLocation = "VPN exit unavailable") { res ->
            res.ip != "185.55.1.1"
        }
        assertEquals(IpConfidence.UNAVAILABLE, leaked.ipConfidence)
    }

    @Test
    fun `Wi-Fi to cellular transition cancels stale lookup and drops late Wi-Fi results`() = runBlocking {
        val wifiKey = LookupRouteKey.Disconnected(wifiIdentity())
        val cellKey = LookupRouteKey.Disconnected(cellularIdentity())
        val published = Collections.synchronizedList(mutableListOf<Pair<LookupRouteKey, NetworkInfo>>())
        val wifiStarted = CountDownLatch(1)
        val wifiGate = CompletableDeferred<Unit>()
        val activeKey = AtomicReference<LookupRouteKey>(wifiKey)

        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { key, url ->
                if (key == wifiKey) {
                    wifiStarted.countDown()
                    try {
                        wifiGate.await()
                    } catch (_: CancellationException) {
                        return@PublicIpLookupCoordinator null
                    }
                    GeoIpResult("2.31.203.3", "de", "Germany", providerId = GeoIpLookup.providerIdForUrl(url) ?: url)
                } else {
                    GeoIpResult("5.160.20.20", "ir", "Iran", providerId = GeoIpLookup.providerIdForUrl(url) ?: url)
                }
            },
            onPublish = { key, info -> published.add(key to info) }
        )

        val wifiJob = coordinator.requestLookup(wifiKey, isContextStillValid = { activeKey.get() == wifiKey })!!
        assertTrue(wifiStarted.await(2, TimeUnit.SECONDS))

        coordinator.invalidate(clearCache = true)
        activeKey.set(cellKey)
        wifiGate.complete(Unit)
        val cellJob = coordinator.requestLookup(cellKey, isContextStillValid = { activeKey.get() == cellKey })!!
        wifiJob.join()
        cellJob.join()

        assertFalse(published.any { (_, info) -> info.ip == "2.31.203.3" })
        val last = published.last()
        assertEquals(cellKey, last.first)
        assertEquals("5.160.20.20", last.second.ip)
    }

    @Test
    fun `cache hits within 60s TTL, coalesces concurrent requests, expires after 60s, and invalidates cleanly`() = runBlocking {
        var nowMs = 1_000L
        val providerCalls = AtomicInteger(0)
        val firstBatchStarted = CountDownLatch(2)
        val gate = CompletableDeferred<Unit>()
        val key = LookupRouteKey.Disconnected(wifiIdentity())
        val published = Collections.synchronizedList(mutableListOf<NetworkInfo>())

        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            cacheTtlMs = 60_000L,
            elapsedRealtimeMs = { nowMs },
            fetchProvider = { _, url ->
                providerCalls.incrementAndGet()
                firstBatchStarted.countDown()
                gate.await()
                GeoIpResult("5.160.12.34", "ir", "Iran", providerId = GeoIpLookup.providerIdForUrl(url) ?: url)
            },
            onPublish = { _, info -> published.add(info) }
        )

        val job1 = coordinator.requestLookup(key)!!
        assertTrue(firstBatchStarted.await(2, TimeUnit.SECONDS))
        val job2 = coordinator.requestLookup(key)!!
        assertTrue(job1 === job2)
        gate.complete(Unit)
        job1.join()
        assertEquals(2, providerCalls.get())

        nowMs += 30_000L
        coordinator.requestLookup(key)
        assertEquals(2, providerCalls.get())
        assertEquals("5.160.12.34", published.last().ip)

        nowMs += 31_000L
        coordinator.requestLookup(key)!!.join()
        assertEquals(4, providerCalls.get())

        coordinator.invalidateKey(key)
        assertNull(coordinator.getCachedIfFresh(key))
    }

    @Test
    fun `late disconnected response after VPN connects, late connected after disconnect, and rapid session switch are discarded`() = runBlocking {
        val currentConnected = AtomicBoolean(false)
        val currentSessionId = AtomicLong(0L)
        val published = Collections.synchronizedList(mutableListOf<Pair<LookupRouteKey, NetworkInfo>>())

        val discGate = CompletableDeferred<Unit>()
        val discStarted = CountDownLatch(1)
        val s10Gate = CompletableDeferred<Unit>()
        val s10Started = CountDownLatch(1)
        val s12Gate = CompletableDeferred<Unit>()
        val s12Started = CountDownLatch(1)

        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { key, url ->
                val pid = GeoIpLookup.providerIdForUrl(url) ?: url
                when (key) {
                    is LookupRouteKey.Disconnected -> {
                        discStarted.countDown()
                        discGate.await()
                        GeoIpResult("5.160.12.34", "ir", "Iran", providerId = pid)
                    }
                    is LookupRouteKey.ConnectedVpn -> when (key.sessionId) {
                        10L -> {
                            s10Started.countDown()
                            s10Gate.await()
                            GeoIpResult("2.31.203.10", "de", "Germany", providerId = pid)
                        }
                        12L -> {
                            s12Started.countDown()
                            s12Gate.await()
                            GeoIpResult("2.31.203.12", "de", "Germany", providerId = pid)
                        }
                        else -> GeoIpResult("2.31.203.11", "de", "Germany", providerId = pid)
                    }
                }
            },
            onPublish = { key, info -> published.add(key to info) }
        )

        // 1. Disconnected completes AFTER VPN connects -> dropped
        val discKey = LookupRouteKey.Disconnected(wifiIdentity())
        val discJob = coordinator.requestLookup(discKey, isContextStillValid = { !currentConnected.get() })!!
        assertTrue(discStarted.await(2, TimeUnit.SECONDS))
        currentConnected.set(true)
        currentSessionId.set(10L)
        discGate.complete(Unit)
        discJob.join()
        assertFalse(published.any { it.second.ip == "5.160.12.34" })

        // 2. Rapid session switch 10 -> 11 drops session 10 result
        val vpnKey10 = LookupRouteKey.ConnectedVpn(10L, "v2rayNG", 1)
        val vpnKey11 = LookupRouteKey.ConnectedVpn(11L, "v2rayNG", 2)
        val job10 = coordinator.requestLookup(vpnKey10, isContextStillValid = { currentConnected.get() && currentSessionId.get() == 10L })!!
        assertTrue(s10Started.await(2, TimeUnit.SECONDS))
        currentSessionId.set(11L)
        val job11 = coordinator.requestLookup(vpnKey11, isContextStillValid = { currentConnected.get() && currentSessionId.get() == 11L })!!
        s10Gate.complete(Unit)
        job10.join()
        job11.join()
        assertEquals("2.31.203.11", published.last().second.ip)

        // 3. Connected lookup completes AFTER disconnect -> dropped
        val vpnKey12 = LookupRouteKey.ConnectedVpn(12L, "OpenConnect", 3)
        currentSessionId.set(12L)
        val beforeSize = published.size
        val job12 = coordinator.requestLookup(vpnKey12, isContextStillValid = { currentConnected.get() && currentSessionId.get() == 12L })!!
        assertTrue(s12Started.await(2, TimeUnit.SECONDS))
        currentConnected.set(false)
        s12Gate.complete(Unit)
        job12.join()
        assertFalse(published.drop(beforeSize).any { it.second.ipConfidence == IpConfidence.CONFIRMED })
    }

    @Test
    fun `unavailable VPN route fails closed without invoking direct fallback requests`() = runBlocking {
        val providerCalls = AtomicInteger(0)
        val published = Collections.synchronizedList(mutableListOf<NetworkInfo>())
        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { _, _ ->
                providerCalls.incrementAndGet()
                GeoIpResult("5.160.12.34", "ir", "Iran", providerId = "ipinfo")
            },
            onPublish = { _, info -> published.add(info) }
        )

        coordinator.requestLookup(
            key = LookupRouteKey.ConnectedVpn(99L, "OpenConnect", 5),
            unavailableLocation = "VPN exit unavailable",
            canAttemptRoute = { false }
        )!!.join()

        assertEquals(0, providerCalls.get())
        assertEquals(IpConfidence.UNAVAILABLE, published.last().ipConfidence)
        assertEquals("VPN exit unavailable", published.last().location)
        assertEquals("un", published.last().flagCode)
    }

    @Test
    fun `missing or unsupported country codes never fabricate flag from location string`() {
        val confirmedIpUnknownCountry = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("2.31.203.3", "un", "Germany", providerId = "ipinfo"),
                GeoIpResult("2.31.203.3", "zz", "Germany", providerId = "ipwho")
            )
        )
        assertEquals("2.31.203.3", confirmedIpUnknownCountry.ip)
        assertEquals(IpConfidence.CONFIRMED, confirmedIpUnknownCountry.ipConfidence)
        assertEquals(CountryConfidence.UNKNOWN, confirmedIpUnknownCountry.countryConfidence)
        assertEquals("un", NetworkInfoFlagResolver.resolveFlagCode(confirmedIpUnknownCountry))

        val unconfirmedUiCheck = NetworkInfo(
            ip = "2.31.203.3",
            location = "Germany",
            flagCode = "un",
            ipConfidence = IpConfidence.UNCONFIRMED,
            countryConfidence = CountryConfidence.UNCONFIRMED
        )
        assertEquals("un", NetworkInfoFlagResolver.resolveFlagCode(unconfirmedUiCheck))
    }

    @Test
    fun `lookup obeys bounded request count and max concurrency of 2 while cancellation aborts cleanly`() = runBlocking {
        val activeConcurrency = AtomicInteger(0)
        val maxObservedConcurrency = AtomicInteger(0)
        val totalCalls = AtomicInteger(0)
        val cancelledCalls = CountDownLatch(1)
        val startedTwo = CountDownLatch(2)
        val hangGate = CompletableDeferred<Unit>()
        val shouldHang = AtomicBoolean(true)

        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            maxConcurrency = 2,
            maxProvidersPerLookup = 4,
            fetchProvider = { _, _ ->
                val cur = activeConcurrency.incrementAndGet()
                maxObservedConcurrency.updateAndGet { maxOf(it, cur) }
                totalCalls.incrementAndGet()
                startedTwo.countDown()
                try {
                    if (shouldHang.get()) {
                        hangGate.await()
                    }
                    null
                } catch (ce: CancellationException) {
                    cancelledCalls.countDown()
                    throw ce
                } finally {
                    activeConcurrency.decrementAndGet()
                }
            },
            onPublish = { _, _ -> }
        )

        val job = coordinator.requestLookup(LookupRouteKey.Disconnected(wifiIdentity()))!!
        assertTrue(startedTwo.await(2, TimeUnit.SECONDS))
        job.cancel()
        job.join()
        assertTrue(cancelledCalls.await(2, TimeUnit.SECONDS))

        // Full bounded lookup across 5 configured endpoints -> capped at 4 providers and <= 2 concurrency
        shouldHang.set(false)
        totalCalls.set(0)
        maxObservedConcurrency.set(0)
        val outcome = coordinator.evaluateBounded(LookupRouteKey.Disconnected(wifiIdentity()))
        assertEquals(IpConfidence.UNAVAILABLE, outcome.ipConfidence)
        assertEquals(4, totalCalls.get())
        assertTrue("Max concurrency exceeded 2: ${maxObservedConcurrency.get()}", maxObservedConcurrency.get() <= 2)
    }

    @Test
    fun `IPv4-only presentation displays canonical IPv4, masks cleanly, and preserves confidence`() {
        val confirmedInfo = NetworkInfo(
            ip = "185.55.1.1",
            location = "Turkey",
            flagCode = "tr",
            ipConfidence = IpConfidence.CONFIRMED,
            countryConfidence = CountryConfidence.CONFIRMED
        )
        val visible = NetworkInfoIpPresentationResolver.resolve(confirmedInfo, isIpVisible = true)
        assertEquals(IpDisplayKind.IPV4, visible.kind)
        assertEquals("185.55.1.1", visible.displayText)
        assertEquals("185.55.1.1", visible.contentDescription)
        assertEquals(IpConfidence.CONFIRMED, visible.effectiveIpConfidence)
        assertTrue(visible.canToggleVisibility)
        assertFalse(visible.isMasked)

        val masked = NetworkInfoIpPresentationResolver.resolve(confirmedInfo, isIpVisible = false)
        assertEquals(IpDisplayKind.IPV4, masked.kind)
        assertEquals("***.**.*.*", masked.displayText)
        assertEquals("IP address hidden", masked.contentDescription)
        assertFalse(masked.contentDescription.contains("185.55.1.1"))
        assertTrue(masked.canToggleVisibility)
        assertTrue(masked.isMasked)

        val unconfirmedInfo = confirmedInfo.copy(
            ipConfidence = IpConfidence.UNCONFIRMED,
            countryConfidence = CountryConfidence.UNCONFIRMED
        )
        val unconfirmedState = NetworkInfoIpPresentationResolver.resolve(unconfirmedInfo, isIpVisible = true)
        assertEquals(IpDisplayKind.IPV4, unconfirmedState.kind)
        assertEquals("185.55.1.1", unconfirmedState.displayText)
        assertEquals(IpConfidence.UNCONFIRMED, unconfirmedState.effectiveIpConfidence)
    }

    @Test
    fun `IPv6-only presentation renders em dash placeholder while preserving verified flag and hiding IPv6 in accessibility`() {
        val v6Confirmed = NetworkInfo(
            ip = "2a01:4f8:c012::1",
            location = "Turkey",
            flagCode = "tr",
            ipConfidence = IpConfidence.CONFIRMED,
            countryConfidence = CountryConfidence.CONFIRMED
        )

        val presentation = NetworkInfoIpPresentationResolver.resolve(v6Confirmed, isIpVisible = true)
        assertEquals(IpDisplayKind.IPV4_UNAVAILABLE_PLACEHOLDER, presentation.kind)
        assertEquals(NetworkInfoIpPresentationResolver.EM_DASH_PLACEHOLDER, presentation.displayText)
        assertEquals("IPv4 address unavailable", presentation.contentDescription)
        assertFalse(presentation.contentDescription.contains("2a01"))
        assertFalse(presentation.contentDescription.contains(":"))
        assertFalse(presentation.canToggleVisibility)
        assertEquals(IpConfidence.CONFIRMED, presentation.effectiveIpConfidence)
        assertEquals("tr", NetworkInfoFlagResolver.resolveFlagCode(v6Confirmed))
        assertEquals("Turkey", v6Confirmed.location)

        val v6Unconfirmed = v6Confirmed.copy(
            ipConfidence = IpConfidence.UNCONFIRMED,
            countryConfidence = CountryConfidence.UNCONFIRMED
        )
        val unconfirmedPresentation = NetworkInfoIpPresentationResolver.resolve(v6Unconfirmed, isIpVisible = false)
        assertEquals(IpDisplayKind.IPV4_UNAVAILABLE_PLACEHOLDER, unconfirmedPresentation.kind)
        assertEquals(NetworkInfoIpPresentationResolver.EM_DASH_PLACEHOLDER, unconfirmedPresentation.displayText)
        assertEquals(IpConfidence.UNCONFIRMED, unconfirmedPresentation.effectiveIpConfidence)
        assertFalse(unconfirmedPresentation.canToggleVisibility)
        assertEquals("tr", NetworkInfoFlagResolver.resolveFlagCode(v6Unconfirmed))
    }

    @Test
    fun `dual-stack same-route observation prefers eligible IPv4 with actual confidence and preserves verified country`() = runBlocking {
        val published = Collections.synchronizedList(mutableListOf<NetworkInfo>())
        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { _, url ->
                when (url) {
                    p1 -> GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "ipinfo")
                    p2 -> GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "ipwho")
                    p3 -> GeoIpResult("185.55.10.20", "tr", "Turkey", providerId = "freeipapi")
                    else -> null
                }
            },
            onPublish = { _, info -> published.add(info) }
        )

        // When Wave 1 already concludes IPv6 CONFIRMED, verify evaluateWithIpv4 on dual-stack observations directly,
        // and verify coordinator exposes route-scoped IPv4 when IPv4 arrives alongside IPv6 in Wave 1/Wave 2.
        val directDualStack = PublicIpConsensus.evaluateWithIpv4(
            listOf(
                GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "ipinfo"),
                GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "ipwho"),
                GeoIpResult("185.55.10.20", "tr", "Turkey", providerId = "freeipapi")
            )
        )
        // Raw networkInfo retains corroborated IPv6 & confirmed country/flag
        assertEquals("2a01:4f8:c012::1", directDualStack.networkInfo.ip)
        assertEquals(IpConfidence.CONFIRMED, directDualStack.networkInfo.ipConfidence)
        assertEquals("tr", NetworkInfoFlagResolver.resolveFlagCode(directDualStack.networkInfo))
        assertEquals("185.55.10.20", directDualStack.observedIpv4?.ip)
        assertEquals(IpConfidence.UNCONFIRMED, directDualStack.observedIpv4?.confidence)

        val routeKey = LookupRouteKey.ConnectedVpn(sessionId = 42L, protocol = "v2rayNG", profileId = 7)
        val scopedObs = RouteScopedIpv4Observation(
            routeKey = routeKey,
            sourceInfo = directDualStack.networkInfo,
            ipv4 = directDualStack.observedIpv4!!.ip,
            ipv4Confidence = directDualStack.observedIpv4!!.confidence
        )
        val visible = NetworkInfoIpPresentationResolver.resolve(
            networkInfo = directDualStack.networkInfo,
            isIpVisible = true,
            ipv4Observation = scopedObs,
            expectedRouteKey = routeKey
        )
        assertEquals(IpDisplayKind.IPV4, visible.kind)
        assertEquals("185.55.10.20", visible.displayText)
        assertEquals(IpConfidence.UNCONFIRMED, visible.effectiveIpConfidence)
        assertTrue(visible.canToggleVisibility)

        val masked = NetworkInfoIpPresentationResolver.resolve(
            networkInfo = directDualStack.networkInfo,
            isIpVisible = false,
            ipv4Observation = scopedObs,
            expectedRouteKey = routeKey
        )
        assertEquals("***.**.**.**", masked.displayText)
        assertEquals("IP address hidden", masked.contentDescription)

        // Also exercise coordinator when Wave 1 has 1 IPv6 + 1 IPv4 and Wave 2 confirms IPv6:
        val waveCoordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            fetchProvider = { _, url ->
                when (url) {
                    p1 -> GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "ipinfo")
                    p2 -> GeoIpResult("185.55.10.20", "tr", "Turkey", providerId = "ipwho")
                    p3 -> GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "freeipapi")
                    else -> null
                }
            },
            onPublish = { _, info -> published.add(info) }
        )
        waveCoordinator.requestLookup(routeKey)!!.join()
        val finalInfo = published.last()
        val liveObs = waveCoordinator.currentIpv4Observation.value
        assertEquals("2a01:4f8:c012::1", finalInfo.ip)
        assertEquals("tr", NetworkInfoFlagResolver.resolveFlagCode(finalInfo))
        assertEquals("185.55.10.20", liveObs?.ipv4)
        assertEquals(IpConfidence.UNCONFIRMED, liveObs?.ipv4Confidence)
        val resolvedLive = NetworkInfoIpPresentationResolver.resolve(
            networkInfo = finalInfo,
            isIpVisible = true,
            ipv4Observation = liveObs,
            expectedRouteKey = routeKey
        )
        assertEquals("185.55.10.20", resolvedLive.displayText)
        assertEquals(IpConfidence.UNCONFIRMED, resolvedLive.effectiveIpConfidence)
    }

    @Test
    fun `conflicting IPv4 alongside confirmed IPv6 does not expose unverified IPv4`() {
        val eval = PublicIpConsensus.evaluateWithIpv4(
            listOf(
                GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "ipinfo"),
                GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "ipwho"),
                GeoIpResult("185.55.10.20", "tr", "Turkey", providerId = "freeipapi"),
                GeoIpResult("185.55.10.21", "tr", "Turkey", providerId = "ipsb")
            )
        )
        assertEquals("2a01:4f8:c012::1", eval.networkInfo.ip)
        assertNull(eval.observedIpv4)

        val resolved = NetworkInfoIpPresentationResolver.resolve(eval.networkInfo, isIpVisible = true)
        assertEquals(IpDisplayKind.IPV4_UNAVAILABLE_PLACEHOLDER, resolved.kind)
        assertEquals(NetworkInfoIpPresentationResolver.EM_DASH_PLACEHOLDER, resolved.displayText)
    }

    @Test
    fun `stale route, mismatched sourceInfo, invalid IPv4, and invalidation never borrow prior IPv4`() = runBlocking {
        val wifiKey = LookupRouteKey.Disconnected(wifiIdentity())
        val vpnKey = LookupRouteKey.ConnectedVpn(sessionId = 77L, protocol = "WireGuard", profileId = 3)

        val v6Turkey = NetworkInfo(
            ip = "2a01:4f8:c012::1",
            location = "Turkey",
            flagCode = "tr",
            ipConfidence = IpConfidence.CONFIRMED,
            countryConfidence = CountryConfidence.CONFIRMED
        )
        val staleWifiObs = RouteScopedIpv4Observation(
            routeKey = wifiKey,
            sourceInfo = v6Turkey,
            ipv4 = "5.160.12.34",
            ipv4Confidence = IpConfidence.CONFIRMED
        )
        // Wrong routeKey -> rejected
        val wrongRoute = NetworkInfoIpPresentationResolver.resolve(
            networkInfo = v6Turkey,
            isIpVisible = true,
            ipv4Observation = staleWifiObs,
            expectedRouteKey = vpnKey
        )
        assertEquals(IpDisplayKind.IPV4_UNAVAILABLE_PLACEHOLDER, wrongRoute.kind)
        assertEquals(NetworkInfoIpPresentationResolver.EM_DASH_PLACEHOLDER, wrongRoute.displayText)

        // Mismatched sourceInfo -> rejected
        val differentSourceObs = staleWifiObs.copy(
            routeKey = vpnKey,
            sourceInfo = v6Turkey.copy(ip = "2a01:4f8:c012::2")
        )
        val mismatchedSource = NetworkInfoIpPresentationResolver.resolve(
            networkInfo = v6Turkey,
            isIpVisible = true,
            ipv4Observation = differentSourceObs,
            expectedRouteKey = vpnKey
        )
        assertEquals(IpDisplayKind.IPV4_UNAVAILABLE_PLACEHOLDER, mismatchedSource.kind)
        assertEquals(NetworkInfoIpPresentationResolver.EM_DASH_PLACEHOLDER, mismatchedSource.displayText)

        // Non-public IPv4 or UNCERTAIN/UNAVAILABLE observation -> rejected
        val privateObs = staleWifiObs.copy(routeKey = vpnKey, ipv4 = "10.0.0.2")
        assertEquals(
            NetworkInfoIpPresentationResolver.EM_DASH_PLACEHOLDER,
            NetworkInfoIpPresentationResolver.resolve(v6Turkey, true, ipv4Observation = privateObs).displayText
        )
        val uncertainObs = staleWifiObs.copy(routeKey = vpnKey, ipv4Confidence = IpConfidence.UNCERTAIN)
        assertEquals(
            NetworkInfoIpPresentationResolver.EM_DASH_PLACEHOLDER,
            NetworkInfoIpPresentationResolver.resolve(v6Turkey, true, ipv4Observation = uncertainObs).displayText
        )

        // Coordinator cache hit preserves observation; invalidation clears it
        var nowMs = 10_000L
        val coordinator = PublicIpLookupCoordinator(
            scope = scope,
            ioDispatcher = dispatcher,
            elapsedRealtimeMs = { nowMs },
            fetchProvider = { _, url ->
                when (url) {
                    p1 -> GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "ipinfo")
                    p2 -> GeoIpResult("185.55.10.20", "tr", "Turkey", providerId = "ipwho")
                    p3 -> GeoIpResult("2a01:4f8:c012::1", "tr", "Turkey", providerId = "freeipapi")
                    else -> null
                }
            },
            onPublish = { _, _ -> }
        )
        coordinator.requestLookup(vpnKey)!!.join()
        assertEquals("185.55.10.20", coordinator.currentIpv4Observation.value?.ipv4)

        nowMs += 5_000L
        coordinator.requestLookup(vpnKey) // cache hit
        assertEquals("185.55.10.20", coordinator.currentIpv4Observation.value?.ipv4)

        coordinator.invalidate(clearCache = true)
        assertNull(coordinator.currentIpv4Observation.value)
    }

    @Test
    fun `detecting, unavailable, error, and uncertain states are preserved`() {
        val detecting = NetworkInfoIpPresentationResolver.resolve(NetworkInfo.detecting(), isIpVisible = true)
        assertEquals(IpDisplayKind.DETECTING, detecting.kind)
        assertEquals("Detecting...", detecting.displayText)
        assertFalse(detecting.canToggleVisibility)

        val loadingOverride = NetworkInfoIpPresentationResolver.resolve(
            NetworkInfo("1.1.1.1", "Australia", "au", IpConfidence.CONFIRMED, CountryConfidence.CONFIRMED),
            isIpVisible = true,
            isLoading = true
        )
        assertEquals(IpDisplayKind.DETECTING, loadingOverride.kind)

        val unavailable = NetworkInfoIpPresentationResolver.resolve(
            NetworkInfo.unavailable("VPN exit unavailable"),
            isIpVisible = true
        )
        assertEquals(IpDisplayKind.UNAVAILABLE, unavailable.kind)
        assertEquals("Unavailable", unavailable.displayText)
        assertFalse(unavailable.canToggleVisibility)

        val errorInfo = NetworkInfoIpPresentationResolver.resolve(
            NetworkInfo("Error", "Failed to fetch IP", "un", IpConfidence.UNAVAILABLE, CountryConfidence.UNKNOWN),
            isIpVisible = true
        )
        assertEquals(IpDisplayKind.UNAVAILABLE, errorInfo.kind)
        assertEquals("Unavailable", errorInfo.displayText)

        val uncertain = NetworkInfoIpPresentationResolver.resolve(NetworkInfo.uncertain(), isIpVisible = true)
        assertEquals(IpDisplayKind.UNCERTAIN, uncertain.kind)
        assertEquals("Uncertain", uncertain.displayText)
        assertFalse(uncertain.canToggleVisibility)
    }

    @Test
    fun `consensus normalizes Turkiye to Turkey in single and multi provider paths`() {
        val single = PublicIpConsensus.evaluate(
            listOf(GeoIpResult("93.114.98.99", "tr", "Türkiye", providerId = "ipwho"))
        )
        assertEquals("Turkey", single.location)
        assertEquals("tr", single.flagCode)

        val confirmed = PublicIpConsensus.evaluate(
            listOf(
                GeoIpResult("93.114.98.99", "tr", "Türkiye", providerId = "ipinfo"),
                GeoIpResult("93.114.98.99", "tr", "Turkiye", providerId = "ipwho")
            )
        )
        assertEquals("Turkey", confirmed.location)
        assertEquals("tr", confirmed.flagCode)
    }
}
