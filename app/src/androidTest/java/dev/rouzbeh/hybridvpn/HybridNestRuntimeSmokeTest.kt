package dev.rouzbeh.hybridvpn

import android.os.ParcelFileDescriptor
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelCommitResult
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfile
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.UnsupportedXrayTlsException
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.V2RayManager
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.XrayAssetPreparer
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.XrayConfigGenerator
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.XrayRuntimeInitializer
import dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig
import dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardKeyUtils
import dev.rouzbeh.hybridvpn.data.local.AppDatabase
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import dev.rouzbeh.hybridvpn.data.repository.SettingsRepository
import dev.rouzbeh.hybridvpn.service.AnyConnectTrust
import dev.rouzbeh.hybridvpn.service.HybridVpnService
import dev.rouzbeh.hybridvpn.service.LogStore
import kotlinx.coroutines.runBlocking
import libv2ray.CoreCallbackHandler
import libv2ray.Libv2ray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class HybridNestRuntimeSmokeTest {

    private fun appContext() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    @Test
    fun mainActivityColdStartAndRecreationSucceed() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(scenario.state.isAtLeast(Lifecycle.State.STARTED))
            var initialActivity: MainActivity? = null
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing)
                initialActivity = activity
            }
            scenario.recreate()
            assertTrue(scenario.state.isAtLeast(Lifecycle.State.STARTED))
            scenario.onActivity { recreated ->
                assertFalse(recreated.isFinishing)
                assertNotSame(initialActivity, recreated)
            }
        }
    }

    @Test
    fun nativeLibrariesJniContractsAndGoBindingInitializeCleanly() {
        val context = appContext()
        assertTrue("libhybridvpn.so failed to load", HybridVpnService.nativeLibLoaded)

        val service = HybridVpnService()
        val ensureNonblocking = HybridVpnService::class.java.getDeclaredMethod(
            "ensureNonblockingFdNative",
            Int::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val configureOpenConnect = HybridVpnService::class.java.getDeclaredMethod(
            "configureOpenConnectNative",
            Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val stopOpenConnect = HybridVpnService::class.java.getDeclaredMethod(
            "stopOpenConnectNative",
            Long::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val establishTun = HybridVpnService::class.java.getDeclaredMethod(
            "establishTunNative",
            String::class.java,
            String::class.java,
            Long::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val protectSocket = HybridVpnService::class.java.getDeclaredMethod(
            "protectSocket",
            Int::class.javaPrimitiveType
        ).apply { isAccessible = true }
        assertNotNull(establishTun)
        assertNotNull(protectSocket)

        val pipe = ParcelFileDescriptor.createPipe()
        try {
            val nonblocking = ensureNonblocking.invoke(service, pipe[0].fd) as Boolean
            assertTrue("ensureNonblockingFdNative returned false", nonblocking)
        } finally {
            runCatching { pipe[0].close() }
            runCatching { pipe[1].close() }
        }
        configureOpenConnect.invoke(service, true, 180)
        assertTrue(stopOpenConnect.invoke(service, 0L) as Boolean)

        XrayRuntimeInitializer.ensureReady(context)
        assertTrue(XrayRuntimeInitializer.isReady())
        val version = Libv2ray.checkVersionX()
        assertTrue("Unexpected Xray version: $version", version.contains("Lib v40") && version.contains("Xray-core v26.11.9"))

        val controller = Libv2ray.newCoreController(object : CoreCallbackHandler {
            override fun startup(): Long = 0L
            override fun shutdown(): Long = 0L
            override fun onEmitStatus(code: Long, status: String?): Long = 0L
        })
        assertNotNull(controller)
        assertFalse(controller.isRunning)
        controller.stopLoop()
    }

    @Test
    fun androidTrustBundleAndGeoAssetUpgradeReconciliationWorkOnDevice() {
        val context = appContext()
        val trustDir = File(context.cacheDir, "qa-trust-smoke").apply { mkdirs() }
        try {
            val bundle = AnyConnectTrust.writeCaBundle(trustDir)
            assertTrue(bundle.isFile && bundle.length() > 1024L)
            val pem = bundle.readText()
            assertTrue(pem.contains("-----BEGIN CERTIFICATE-----"))
            assertTrue(pem.contains("-----END CERTIFICATE-----"))
        } finally {
            trustDir.deleteRecursively()
        }

        XrayRuntimeInitializer.ensureReady(context)
        val requiredAssets = listOf("geoip.dat", "geosite.dat", "geoip-only-cn-private.dat")
        requiredAssets.forEach { name ->
            val installed = File(context.filesDir, name)
            assertTrue("Missing prepared Geo asset $name", installed.isFile && installed.length() > 0L)
        }

        // Simulate upgrade/corruption in an isolated directory and verify atomic repair.
        val stagingDir = File(context.cacheDir, "qa-geo-reconcile").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val sourceApk = File(context.applicationInfo.sourceDir)
            File(stagingDir, "geoip.dat").writeBytes(ByteArray(256) { 0x5A })
            val firstReport = XrayAssetPreparer.prepareFromApk(stagingDir, sourceApk)
            assertEquals(requiredAssets, firstReport.copiedAssets)
            assertTrue(firstReport.optionalFailures.isEmpty())

            val secondReport = XrayAssetPreparer.prepareFromApk(stagingDir, sourceApk)
            assertTrue(secondReport.copiedAssets.isEmpty())
            assertEquals(requiredAssets, secondReport.reusedAssets)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun xrayWireGuardParsingConfigGenerationAndInsecureTlsRejectionWork() {
        val secureVless = VpnProfile(
            name = "qa-vless",
            protocol = "v2rayNG",
            serverAddress = "vless://11111111-1111-1111-1111-111111111111@198.51.100.10:443?security=tls&type=ws&path=%2Fws#qa-vless"
        )
        val sessionConfig = JSONObject(XrayConfigGenerator.generateConfig(secureVless))
        assertTrue(sessionConfig.getJSONArray("inbounds").length() >= 1)
        assertTrue(sessionConfig.getJSONArray("outbounds").length() >= 1)
        val pingConfig = JSONObject(XrayConfigGenerator.generatePingConfig(secureVless))
        assertFalse(pingConfig.has("inbounds"))

        val insecureVless = secureVless.copy(
            serverAddress = "vless://11111111-1111-1111-1111-111111111111@198.51.100.10:443?security=tls&allowInsecure=1#bad"
        )
        try {
            XrayConfigGenerator.generateConfig(insecureVless)
            fail("Expected UnsupportedXrayTlsException for allowInsecure=1")
        } catch (_: UnsupportedXrayTlsException) {
            // Expected fail-closed rejection
        }

        val (privateKey, publicKey) = WireGuardKeyUtils.generateKeyPair()
        assertEquals(publicKey, WireGuardKeyUtils.derivePublicKey(privateKey))
        val (_, peerPublicKey) = WireGuardKeyUtils.generateKeyPair()
        val conf = """
            [Interface]
            PrivateKey = $privateKey
            Address = 10.66.66.2/32
            MTU = 1380

            [Peer]
            PublicKey = $peerPublicKey
            Endpoint = 198.51.100.20:51820
            AllowedIPs = 0.0.0.0/0
            PersistentKeepalive = 25
        """.trimIndent()
        val parsed = WireGuardConfig.parse(conf, defaultRemark = "qa-wg").requireValid()
        assertEquals("198.51.100.20", parsed.endpointHost)
        assertEquals(51820, parsed.endpointPort)
        assertEquals(1380, parsed.mtu)
        val reparsed = WireGuardConfig.parse(parsed.toUri()).requireValid()
        assertEquals(parsed.endpointHost, reparsed.endpointHost)
        assertEquals(parsed.endpointPort, reparsed.endpointPort)

        val wgProfile = VpnProfile(name = "qa-wg", protocol = "WireGuard", serverAddress = parsed.toUri())
        val wgJson = JSONObject(XrayConfigGenerator.generateConfig(wgProfile))
        assertEquals("wireguard", wgJson.getJSONArray("outbounds").getJSONObject(0).getString("protocol"))
        assertFalse(V2RayManager.isRunning())
    }

    @Test
    fun roomSplitTunnelingAndLiveLogRedactionWorkEndToEnd() = runBlocking {
        val context = appContext()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.vpnProfileDao()
            val p1 = VpnProfile(id = 1, name = "p1", protocol = "OpenConnect", serverAddress = "vpn.invalid")
            val p2 = VpnProfile(id = 2, name = "p2", protocol = "OpenConnect", serverAddress = "vpn2.invalid")
            dao.insertProfile(p1)
            dao.insertProfile(p2)
            dao.setExclusiveActiveProfile(2)
            val active = dao.getActiveProfileSnapshot()
            assertNotNull(active)
            assertEquals(2, active?.id)
        } finally {
            db.close()
        }

        val repo = SettingsRepository(context)
        val originalSplit = repo.getSplitTunnelState()
        try {
            val profileId = UUID.randomUUID().toString()
            val targetPackages = setOf("com.android.settings")
            val testProfile = SplitTunnelProfile(
                id = profileId,
                name = "QA-Split-${profileId.take(6)}",
                mode = RoutingPolicy.Mode.ALLOW,
                packages = targetPackages
            )
            val updated = SplitTunnelState(
                isEnabled = true,
                activeProfileId = profileId,
                profiles = listOf(testProfile)
            )
            val commit = repo.commitSplitTunnelState(updated)
            assertTrue(commit is SplitTunnelCommitResult.Success)
            val reloaded = repo.getSplitTunnelState()
            assertTrue(reloaded.isEnabled)
            assertEquals(profileId, reloaded.activeProfileId)
            assertEquals(targetPackages, reloaded.activeProfile?.packages)
        } finally {
            repo.commitSplitTunnelState(originalSplit)
        }

        LogStore.clear("v2rayNG")
        try {
            LogStore.append("v2rayNG", "Authorization: Bearer super-secret-token-value")
            val lines = LogStore.v2rayLogs.value
            assertTrue(lines.isNotEmpty())
            assertFalse(lines.last().contains("super-secret-token-value"))
        } finally {
            LogStore.clear("v2rayNG")
        }
    }
}
