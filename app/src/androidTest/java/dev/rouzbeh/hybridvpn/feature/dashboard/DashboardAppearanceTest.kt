package dev.rouzbeh.hybridvpn.feature.dashboard

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.PatternMatcher
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.rouzbeh.hybridvpn.core.designsystem.LocalReducedMotion
import dev.rouzbeh.hybridvpn.core.designsystem.OpenNestTheme
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import dev.rouzbeh.hybridvpn.service.ConnectionState
import dev.rouzbeh.hybridvpn.service.CountryConfidence
import dev.rouzbeh.hybridvpn.service.IpConfidence
import dev.rouzbeh.hybridvpn.service.NetworkInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class DashboardAppearanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun disconnectedPowerKeepsSurfaceAndEligibilityAcrossProtocols() {
        val protocol = mutableStateOf("OpenConnect")
        val selected = mutableStateOf(false)
        val available = mutableStateOf(false)
        val uptime = MutableStateFlow(0L)
        var requests = 0

        compose.setContent {
            OpenNestTheme {
                DashboardContent(
                    fallbackUptimeStartFlow = uptime,
                    connectionState = ConnectionState.DISCONNECTED,
                    networkInfo = NetworkInfo("Unavailable", "Unavailable", "un"),
                    activeProfile = if (selected.value) {
                        VpnProfile(name = "Sample server", protocol = protocol.value, serverAddress = "server.example.test")
                    } else null,
                    hasServers = available.value,
                    selectedProtocol = protocol.value,
                    onProtocolSelected = { protocol.value = it },
                    onStartVpn = { requests++ },
                    onStopVpn = {},
                    onCancelVpn = {},
                    onTestPing = {},
                    onOpenSplitTunneling = {},
                    onOpenServerList = {},
                    onOpenAddServer = {},
                    onOpenLiveLog = {},
                    onOpenDrawer = {},
                    onRetryIpFetch = {}
                )
            }
        }

        fun restingTile(description: String, evidence: String? = null): ImageBitmap {
            val bounds = compose.onNodeWithContentDescription(description).fetchSemanticsNode().boundsInWindow
            val screenshot = renderedDisplay(compose.activity.window.decorView)
            if (evidence != null) captureUiEvidence(evidence, screenshot)
            return Bitmap.createBitmap(
                screenshot,
                bounds.left.roundToInt(),
                bounds.top.roundToInt(),
                bounds.width.roundToInt(),
                bounds.height.roundToInt()
            ).asImageBitmap()
        }
        fun assertSameSurface(reference: ImageBitmap, candidate: ImageBitmap) {
            assertEquals(reference.width, candidate.width)
            assertEquals(reference.height, candidate.height)
            val expected = reference.toPixelMap()
            val actual = candidate.toPixelMap()
            for (x in listOf(2, reference.width / 4, reference.width * 3 / 4)) {
                assertEquals(expected[x, reference.height / 2], actual[x, reference.height / 2])
            }
        }

        val disabled = "Select a server to connect"
        val enabled = "Connect VPN"
        val reference = restingTile(disabled, "dashboard-anyconnect-empty")
        val pixels = reference.toPixelMap()
        assertTrue("The light border should be visible", pixels[1, reference.height / 2].red >
            pixels[reference.width / 4, reference.height / 2].red)

        for (next in listOf("WireGuard", "v2rayNG")) {
            compose.runOnIdle { protocol.value = next }
            compose.onNodeWithContentDescription(disabled).assertIsNotEnabled()
            assertSameSurface(reference, restingTile(disabled, "dashboard-${next.lowercase()}-empty"))
        }

        compose.runOnIdle { available.value = true }
        assertSameSurface(reference, restingTile(disabled))
        compose.runOnIdle { selected.value = true }
        compose.onNodeWithContentDescription(enabled).assertIsEnabled()
        assertSameSurface(reference, restingTile(enabled, "dashboard-v2rayng-selected"))
        compose.onNodeWithContentDescription(enabled).performTouchInput {
            down(center)
            cancel()
        }
        compose.waitForIdle()
        // Allow the compositor to present the settled resting frame after the 180ms release/ripple animation.
        Thread.sleep(300)
        assertSameSurface(reference, restingTile(enabled, "dashboard-power-after-cancel"))
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        // Allow the compositor to present the settled resting frame after Activity resume.
        Thread.sleep(300)
        assertSameSurface(reference, restingTile(enabled))
        compose.runOnIdle {
            selected.value = false
            available.value = false
        }
        assertSameSurface(reference, restingTile(disabled))
        assertEquals(0, requests)
    }

    @Test
    fun loadingAndFlagCrossfadeAnimateEntranceExitAndSkipRemountReplay() {
        val info = mutableStateOf(detecting)
        val state = mutableStateOf(ConnectionState.DISCONNECTED)
        val reducedMotion = mutableStateOf(false)
        val visible = mutableStateOf(true)
        val showDashboard = mutableStateOf(true)
        var locationClicks = 0
        val context = compose.activity
        val target = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.HERO, context.resources.displayMetrics.density)
        runBlocking {
            checkNotNull(FlagBitmapLoader.loadFlag(context, "de", target))
            checkNotNull(FlagBitmapLoader.loadFlag(context, "ir", target))
        }

        compose.mainClock.autoAdvance = false
        compose.setContent {
            OpenNestTheme {
                CompositionLocalProvider(LocalReducedMotion provides reducedMotion.value) {
                    Box {
                        if (showDashboard.value) {
                            NetworkInfoCard(
                                modifier = Modifier.fillMaxWidth().height(180.dp).testTag("network-card"),
                                networkInfo = info.value,
                                connectionState = state.value,
                                onMoreClick = { locationClicks++ },
                                onRetryClick = {},
                                dashboardVisible = visible.value
                            )
                        }
                    }
                }
            }
        }

        val card = compose.onNodeWithTag("network-card")
        fun advance(time: Long) = compose.mainClock.advanceTimeBy(time)
        fun frame(time: Long, label: String): ImageBitmap {
            advance(time)
            val image = card.captureToImage()
            captureUiEvidence(label)
            return image
        }

        fun ImageBitmap.colorAt(x: Int, y: Int) = toPixelMap()[width * x / 100, height * y / 100]

        advance(32)
        compose.onAllNodesWithContentDescription("Detecting").assertCountEquals(2)
        val dotEarly = frame(80, "dashboard-public-dots-early")
        val dotLate = frame(270, "dashboard-public-dots-late")
        val earlyPixels = dotEarly.toPixelMap()
        val latePixels = dotLate.toPixelMap()
        assertTrue("Loading dots must change opacity", (0 until dotEarly.height * 21 / 100).any { y ->
            (0 until dotEarly.width / 2).any { x ->
                earlyPixels[x, y] != latePixels[x, y]
            }
        })
        val neutral = dotLate.colorAt(85, 55)
        assertEquals(neutral, dotLate.colorAt(18, 30))

        compose.runOnIdle { info.value = confirmed("Iran", "ir") }
        val mid = frame(120, "dashboard-public-flag-fade-in-mid")
        val full = frame(260, "dashboard-public-flag-complete")
        assertNotEquals(neutral, mid.colorAt(85, 55))
        assertNotEquals(full.colorAt(85, 55), mid.colorAt(85, 55))
        assertNotEquals(neutral, full.colorAt(85, 55))

        // Unmount and remount while cached flag is already resolved: must NOT replay entrance animation.
        compose.runOnIdle { showDashboard.value = false }
        advance(32)
        compose.runOnIdle { showDashboard.value = true }
        val remounted = frame(16, "dashboard-public-flag-remount-no-replay")
        assertEquals(full.colorAt(85, 55), remounted.colorAt(85, 55))
        assertEquals(full.colorAt(18, 30), remounted.colorAt(18, 30))

        compose.onNodeWithContentDescription("Show IP address").performClick()
        assertEquals(full.colorAt(85, 55), frame(16, "dashboard-public-flag-ip-revealed").colorAt(85, 55))
        compose.onNodeWithContentDescription("Location information").performClick()
        compose.runOnIdle { assertEquals(1, locationClicks) }
        compose.onAllNodesWithContentDescription("Detecting").assertCountEquals(0)

        compose.runOnIdle {
            state.value = ConnectionState.CONNECTED
            info.value = detecting
        }
        val fadeOutMid = frame(80, "dashboard-flag-fade-out-mid")
        assertNotEquals(full.colorAt(85, 55), fadeOutMid.colorAt(85, 55))
        val virtualDetection = frame(160, "dashboard-virtual-ip-detecting")
        assertEquals(neutral, virtualDetection.colorAt(85, 55))
        assertEquals(neutral, virtualDetection.colorAt(18, 30))
        compose.onAllNodesWithContentDescription("Detecting").assertCountEquals(2)

        compose.runOnIdle { info.value = confirmed("Germany", "de") }
        frame(120, "dashboard-vpn-flag-partial")

        compose.runOnIdle {
            state.value = ConnectionState.DISCONNECTED
            info.value = detecting
        }
        val canceled = frame(240, "dashboard-superseded-flag-cleared")
        assertEquals(neutral, canceled.colorAt(18, 30))
        assertEquals(neutral, canceled.colorAt(85, 55))

        compose.runOnIdle {
            state.value = ConnectionState.CONNECTED
            info.value = confirmed("Germany", "de")
            reducedMotion.value = true
        }
        val reduced = frame(16, "dashboard-vpn-flag-reduced-motion")
        assertNotEquals(neutral, reduced.colorAt(85, 55))
        assertEquals(reduced.colorAt(85, 55), frame(300, "dashboard-vpn-flag-complete").colorAt(85, 55))

        compose.runOnIdle {
            reducedMotion.value = false
            visible.value = false
            info.value = detecting
        }
        val hidden = frame(16, "dashboard-hidden-motion-settled")
        assertEquals(hidden.colorAt(85, 55), frame(320, "dashboard-hidden-motion-static").colorAt(85, 55))

        // The third flag is cold. Wait for the real loader with the animation clock paused.
        assertNull(FlagBitmapLoader.getCached("jp", target))
        compose.runOnIdle {
            visible.value = true
            state.value = ConnectionState.DISCONNECTED
            info.value = confirmed("Japan", "jp")
        }
        advance(16)
        compose.waitUntil(10_000) { FlagBitmapLoader.getCached("jp", target) != null }
        val coldFull = frame(320, "dashboard-cold-flag-complete")
        assertNotEquals(neutral, coldFull.colorAt(85, 55))
    }

    @Test
    fun locationIconOpensTheOriginalBrowserUrlDirectly() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val filter = IntentFilter(Intent.ACTION_VIEW).apply {
            addDataScheme("https")
            addDataAuthority("browserleaks.com", null)
            addDataPath("/ip", PatternMatcher.PATTERN_LITERAL)
        }
        val monitor = instrumentation.addMonitor(
            filter, Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true
        )
        try {
            val uptime = MutableStateFlow(0L)
            compose.setContent {
                OpenNestTheme {
                    DashboardContent(
                        fallbackUptimeStartFlow = uptime,
                        connectionState = ConnectionState.DISCONNECTED,
                        networkInfo = confirmed("Iran", "ir"),
                        activeProfile = null,
                        selectedProtocol = "OpenConnect",
                        onProtocolSelected = {},
                        onStartVpn = {},
                        onStopVpn = {},
                        onCancelVpn = {},
                        onTestPing = {},
                        onOpenSplitTunneling = {},
                        onOpenServerList = {},
                        onOpenAddServer = {},
                        onOpenLiveLog = {},
                        onOpenDrawer = {},
                        onRetryIpFetch = {}
                    )
                }
            }
            compose.onNodeWithContentDescription("Location information").performClick()
            compose.runOnIdle { assertEquals(1, monitor.hits) }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun pingTileKeepsSurfaceAndBorderAcrossConnectionTransitions() {
        val state = mutableStateOf(ConnectionState.DISCONNECTED)
        val pingFlow = MutableStateFlow<String?>(null)
        val uptime = MutableStateFlow(0L)
        val sampleProfile = VpnProfile(name = "Sample server", protocol = "v2rayNG", serverAddress = "server.example.test")

        compose.setContent {
            OpenNestTheme {
                DashboardContent(
                    fallbackUptimeStartFlow = uptime,
                    pingResultFlow = pingFlow,
                    connectionState = state.value,
                    networkInfo = NetworkInfo("Unavailable", "Unavailable", "un"),
                    activeProfile = sampleProfile,
                    hasServers = true,
                    selectedProtocol = "v2rayNG",
                    onProtocolSelected = {},
                    onStartVpn = {},
                    onStopVpn = {},
                    onCancelVpn = {},
                    onTestPing = {},
                    onOpenSplitTunneling = {},
                    onOpenServerList = {},
                    onOpenAddServer = {},
                    onOpenLiveLog = {},
                    onOpenDrawer = {},
                    onRetryIpFetch = {}
                )
            }
        }

        val pingTileMatcher = SemanticsMatcher("Ping status tile") { node ->
            node.config.getOrNull(SemanticsProperties.StateDescription)?.startsWith("Ping, ") == true
        }
        fun restingPingTile(): ImageBitmap {
            val bounds = compose.onNode(pingTileMatcher).fetchSemanticsNode().boundsInWindow
            val screenshot = renderedDisplay(compose.activity.window.decorView)
            return Bitmap.createBitmap(
                screenshot,
                bounds.left.roundToInt(),
                bounds.top.roundToInt(),
                bounds.width.roundToInt(),
                bounds.height.roundToInt()
            ).asImageBitmap()
        }
        fun assertSameSurface(reference: ImageBitmap, candidate: ImageBitmap) {
            assertEquals(reference.width, candidate.width)
            assertEquals(reference.height, candidate.height)
            val expected = reference.toPixelMap()
            val actual = candidate.toPixelMap()
            for (x in listOf(1, reference.width / 4, reference.width * 3 / 4)) {
                assertEquals(expected[x, reference.height / 2], actual[x, reference.height / 2])
            }
        }

        compose.onNodeWithText("Ping").assertExists()
        val disconnectedRef = restingPingTile()
        val pixels = disconnectedRef.toPixelMap()
        val borderRed = pixels[1, disconnectedRef.height / 2].red
        val fillRed = pixels[disconnectedRef.width / 4, disconnectedRef.height / 2].red
        assertTrue("Ping tile light border should be visible", borderRed > fillRed)
        assertTrue("Ping tile fill should be brighter than pure SurfaceDark", fillRed > (0x04 / 255f))

        compose.runOnIdle {
            state.value = ConnectionState.CONNECTED
            pingFlow.value = "120ms"
        }
        compose.onNodeWithText("120ms").assertExists()
        assertSameSurface(disconnectedRef, restingPingTile())

        compose.runOnIdle {
            state.value = ConnectionState.DISCONNECTED
            pingFlow.value = null
        }
        compose.onNodeWithText("Ping").assertExists()
        assertSameSurface(disconnectedRef, restingPingTile())
    }

    @Test
    fun wireGuardConnectedShowsConnectedNotCoreReady() {
        val uptime = MutableStateFlow(0L)
        compose.setContent {
            OpenNestTheme {
                DashboardContent(
                    fallbackUptimeStartFlow = uptime,
                    connectionState = ConnectionState.CONNECTED,
                    networkInfo = confirmed("Turkey", "tr"),
                    activeProfile = VpnProfile(
                        name = "WG Sample",
                        protocol = "WireGuard",
                        serverAddress = "wireguard://priv@server.example.test:51820?address=10.0.0.2/32&publickey=pub"
                    ),
                    hasServers = true,
                    selectedProtocol = "WireGuard",
                    onProtocolSelected = {},
                    onStartVpn = {},
                    onStopVpn = {},
                    onCancelVpn = {},
                    onTestPing = {},
                    onOpenSplitTunneling = {},
                    onOpenServerList = {},
                    onOpenAddServer = {},
                    onOpenLiveLog = {},
                    onOpenDrawer = {},
                    onRetryIpFetch = {}
                )
            }
        }

        compose.onNodeWithText("Connected").assertExists()
        compose.onNodeWithText("Core ready").assertDoesNotExist()
    }

    @Test
    fun networkInfoCardHidesRetryWhenUnconfirmedIpIsResolvedAndShowsOnError() {
        val info = mutableStateOf(
            NetworkInfo("5.160.12.34", "Iran", "ir", IpConfidence.UNCONFIRMED, CountryConfidence.UNCONFIRMED)
        )
        compose.setContent {
            OpenNestTheme {
                NetworkInfoCard(
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    networkInfo = info.value,
                    connectionState = ConnectionState.DISCONNECTED,
                    onMoreClick = {},
                    onRetryClick = {}
                )
            }
        }

        compose.onNodeWithText("Iran").assertExists()
        compose.onNodeWithContentDescription("Retry Fetch IP").assertDoesNotExist()

        compose.runOnIdle { info.value = NetworkInfo.unavailable() }
        compose.onNodeWithContentDescription("Retry Fetch IP").assertExists()

        compose.runOnIdle {
            info.value = NetworkInfo("Error", "Failed to fetch IP", "un", IpConfidence.UNAVAILABLE, CountryConfidence.UNKNOWN)
        }
        compose.onNodeWithContentDescription("Retry Fetch IP").assertExists()
    }

    private val detecting = NetworkInfo("Detecting...", "Detecting...", "un", IpConfidence.DETECTING)

    private fun confirmed(country: String, code: String) =
        NetworkInfo("1.1.1.1", country, code, IpConfidence.CONFIRMED, CountryConfidence.CONFIRMED)
}

internal fun captureUiEvidence(name: String, screenshot: Bitmap? = null, view: View? = null) {
    val registry = InstrumentationRegistry.getArguments()
    val folder = registry.getString("visualQa") ?: return
    require(folder.matches(Regex("[a-zA-Z0-9_-]+")))
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val directory = File(instrumentation.targetContext.cacheDir, folder).apply { mkdirs() }
    val screen = screenshot ?: renderedDisplay(view)
    File(directory, "$name.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

private fun renderedDisplay(view: View?): Bitmap {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    if (view != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val frame = CountDownLatch(1)
        instrumentation.runOnMainSync {
            view.viewTreeObserver.registerFrameCommitCallback { frame.countDown() }
            view.postInvalidateOnAnimation()
        }
        // The Compose clock can stay frozen while SurfaceFlinger presents the committed frame.
        frame.await(10, TimeUnit.SECONDS)
    }
    return checkNotNull(instrumentation.uiAutomation.takeScreenshot())
}
