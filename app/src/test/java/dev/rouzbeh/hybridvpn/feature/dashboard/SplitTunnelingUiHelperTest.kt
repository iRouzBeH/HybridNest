package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelLegacyRecovery
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfile
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState
import dev.rouzbeh.hybridvpn.data.model.AppInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class SplitTunnelingUiHelperTest {

    private val sampleApps = listOf(
        SplitAppFilterEntry(
            appName = "Telegram",
            packageName = "org.telegram.messenger",
            isSystemApp = false,
            isSelected = true
        ),
        SplitAppFilterEntry(
            appName = "Chrome",
            packageName = "com.android.chrome",
            isSystemApp = false,
            isSelected = false
        ),
        SplitAppFilterEntry(
            appName = "Android System WebView",
            packageName = "com.google.android.webview",
            isSystemApp = true,
            isSelected = false
        ),
        SplitAppFilterEntry(
            appName = "Google Play Services",
            packageName = "com.google.android.gms",
            isSystemApp = true,
            isSelected = true
        ),
        SplitAppFilterEntry(
            appName = "Firefox",
            packageName = "org.mozilla.firefox",
            isSystemApp = false,
            isSelected = false
        )
    )

    @Test
    fun `filterApps with ALL returns all eligible apps matching system rule`() {
        val result = filterAppEntries(
            items = sampleApps,
            query = "",
            filter = SplitAppFilter.ALL,
            showSystemApps = false
        )
        // Telegram (user, selected) -> shown
        // Chrome (user, unselected) -> shown
        // Android System WebView (system, unselected) -> hidden
        // Google Play Services (system, selected) -> shown because selected
        // Firefox (user, unselected) -> shown
        val packageNames = result.map { it.packageName }
        assertEquals(
            listOf("org.telegram.messenger", "com.android.chrome", "com.google.android.gms", "org.mozilla.firefox"),
            packageNames
        )
    }

    @Test
    fun `filterApps with SELECTED returns only selected apps`() {
        val result = filterAppEntries(
            items = sampleApps,
            query = "",
            filter = SplitAppFilter.SELECTED,
            showSystemApps = false
        )
        // Only Telegram and Google Play Services are selected
        val packageNames = result.map { it.packageName }
        assertEquals(
            listOf("org.telegram.messenger", "com.google.android.gms"),
            packageNames
        )
    }

    @Test
    fun `filterApps with showSystemApps true includes unselected system apps`() {
        val result = filterAppEntries(
            items = sampleApps,
            query = "",
            filter = SplitAppFilter.ALL,
            showSystemApps = true
        )
        assertEquals(5, result.size)
        assertEquals(
            listOf(
                "org.telegram.messenger",
                "com.android.chrome",
                "com.google.android.webview",
                "com.google.android.gms",
                "org.mozilla.firefox"
            ),
            result.map { it.packageName }
        )
    }

    @Test
    fun `filterApps search matches case-insensitively against appName`() {
        val result = filterAppEntries(
            items = sampleApps,
            query = "  tele  ",
            filter = SplitAppFilter.ALL,
            showSystemApps = false
        )
        assertEquals(1, result.size)
        assertEquals("org.telegram.messenger", result.first().packageName)
    }

    @Test
    fun `filterApps search matches case-insensitively against packageName`() {
        val result = filterAppEntries(
            items = sampleApps,
            query = "MOZILLA",
            filter = SplitAppFilter.ALL,
            showSystemApps = false
        )
        assertEquals(1, result.size)
        assertEquals("org.mozilla.firefox", result.first().packageName)
    }

    @Test
    fun `filterApps search trims whitespace and returns empty if no match`() {
        val result = filterAppEntries(
            items = sampleApps,
            query = "   nonexistent_app_query   ",
            filter = SplitAppFilter.ALL,
            showSystemApps = true
        )
        assertEquals(0, result.size)
    }

    @Test
    fun `filterApps handles generic custom types correctly`() {
        data class CustomApp(val name: String, val id: String, val sys: Boolean, val sel: Boolean)
        val customList = listOf(
            CustomApp("AppA", "pkg.a", sys = false, sel = true),
            CustomApp("AppB", "pkg.b", sys = true, sel = false)
        )
        val filtered = filterApps(
            items = customList,
            query = "pkg.a",
            filter = SplitAppFilter.ALL,
            showSystemApps = false,
            nameOf = { it.name },
            packageOf = { it.id },
            isSystemOf = { it.sys },
            isSelectedOf = { it.sel }
        )
        assertEquals(1, filtered.size)
        assertEquals("pkg.a", filtered.first().id)
    }

    @Test
    fun `countVisibleApps and countSelectedApps compute correct counts`() {
        val visibleWithoutSystem = countVisibleApps(
            items = sampleApps,
            showSystemApps = false,
            isSystemOf = { it.isSystemApp },
            isSelectedOf = { it.isSelected }
        )
        assertEquals(4, visibleWithoutSystem)

        val visibleWithSystem = countVisibleApps(
            items = sampleApps,
            showSystemApps = true,
            isSystemOf = { it.isSystemApp },
            isSelectedOf = { it.isSelected }
        )
        assertEquals(5, visibleWithSystem)

        val selectedCount = countSelectedApps(
            items = sampleApps,
            isSelectedOf = { it.isSelected }
        )
        assertEquals(2, selectedCount)
    }

    @Test
    fun `formatRoutingSubtitle returns expected strings across all states`() {
        // 1. Loading state when totalLoadedCount == 0
        assertEquals(
            "Loading installed apps...",
            formatRoutingSubtitle(
                isPerAppEnabled = true,
                isBypassMode = false,
                selectedCount = 0,
                totalLoadedCount = 0
            )
        )

        // 2. Disabled per-app state
        assertEquals(
            "All apps use VPN",
            formatRoutingSubtitle(
                isPerAppEnabled = false,
                isBypassMode = false,
                selectedCount = 5,
                totalLoadedCount = 100
            )
        )
        assertEquals(
            "All apps use VPN",
            formatRoutingSubtitle(
                isPerAppEnabled = false,
                isBypassMode = true,
                selectedCount = 0,
                totalLoadedCount = 100
            )
        )

        // 3. Bypass mode: 0, 1, N
        assertEquals(
            "Bypass Mode · Select at least 1 app",
            formatRoutingSubtitle(
                isPerAppEnabled = true,
                isBypassMode = true,
                selectedCount = 0,
                totalLoadedCount = 50
            )
        )
        assertEquals(
            "Bypassing 1 app",
            formatRoutingSubtitle(
                isPerAppEnabled = true,
                isBypassMode = true,
                selectedCount = 1,
                totalLoadedCount = 50
            )
        )
        assertEquals(
            "Bypassing 5 apps",
            formatRoutingSubtitle(
                isPerAppEnabled = true,
                isBypassMode = true,
                selectedCount = 5,
                totalLoadedCount = 50
            )
        )

        // 4. Allow-only mode: 0, 1, N
        assertEquals(
            "Allow Mode · Select at least 1 app",
            formatRoutingSubtitle(
                isPerAppEnabled = true,
                isBypassMode = false,
                selectedCount = 0,
                totalLoadedCount = 50
            )
        )
        assertEquals(
            "VPN active for 1 app",
            formatRoutingSubtitle(
                isPerAppEnabled = true,
                isBypassMode = false,
                selectedCount = 1,
                totalLoadedCount = 50
            )
        )
        assertEquals(
            "VPN active for 4 apps",
            formatRoutingSubtitle(
                isPerAppEnabled = true,
                isBypassMode = false,
                selectedCount = 4,
                totalLoadedCount = 50
            )
        )
    }

    @Test
    fun `mode labels and descriptions reflect Allow Mode and Bypass Mode`() {
        assertEquals("Allow Mode", formatRoutingModeLabel(RoutingPolicy.Mode.ALLOW))
        assertEquals("Bypass Mode", formatRoutingModeLabel(RoutingPolicy.Mode.BYPASS))
        assertEquals("Allow Mode", formatRoutingModeLabel(isBypassMode = false))
        assertEquals("Bypass Mode", formatRoutingModeLabel(isBypassMode = true))
        assertEquals(
            "Only selected apps use the VPN.",
            formatRoutingModeDescription(RoutingPolicy.Mode.ALLOW)
        )
        assertEquals(
            "Selected apps bypass the VPN.",
            formatRoutingModeDescription(RoutingPolicy.Mode.BYPASS)
        )
    }

    @Test
    fun `dashboard routing summary formats global, profiles, singular plural, and uninstalled exclusions`() {
        val global = SplitTunnelState(isEnabled = false)
        val globalSummary = resolveDashboardRoutingSummary(global)
        assertEquals("All apps use VPN", globalSummary.fullText)
        assertNull(globalSummary.profileName)
        assertNull(globalSummary.suffixText)

        val bypass24Pkgs = (1..24).map { "ir.app$it" }.toSet()
        val iranianState = SplitTunnelState(
            isEnabled = true,
            activeProfileId = "p-ir",
            profiles = listOf(
                SplitTunnelProfile("p-ir", "Iranian Apps", RoutingPolicy.Mode.BYPASS, bypass24Pkgs)
            )
        )
        val irSummary = resolveDashboardRoutingSummary(iranianState)
        assertEquals("Iranian Apps · Bypass Mode · 24 Apps", irSummary.fullText)
        assertEquals("Iranian Apps", irSummary.profileName)
        assertEquals(" · Bypass Mode · 24 Apps", irSummary.suffixText)

        val gamingPkgs = (1..6).map { "com.game$it" }.toSet()
        val gamingState = SplitTunnelState(
            isEnabled = true,
            activeProfileId = "p-game",
            profiles = listOf(
                SplitTunnelProfile("p-game", "Gaming", RoutingPolicy.Mode.ALLOW, gamingPkgs)
            )
        )
        assertEquals("Gaming · Allow Mode · 6 Apps", formatDashboardRoutingSummary(gamingState))

        // Singular 1 app + uninstalled exclusion when installedPackages is known
        val workState = SplitTunnelState(
            isEnabled = true,
            activeProfileId = "p-work",
            profiles = listOf(
                SplitTunnelProfile(
                    id = "p-work",
                    name = "Work",
                    mode = RoutingPolicy.Mode.ALLOW,
                    packages = setOf("com.slack", "com.removed", "dev.rouzbeh.hybridvpn")
                )
            )
        )
        assertEquals(
            "Work · Allow Mode · 1 App",
            formatDashboardRoutingSummary(
                state = workState,
                installedPackages = setOf("com.slack", "dev.rouzbeh.hybridvpn"),
                ownPackageName = "dev.rouzbeh.hybridvpn"
            )
        )

        // Pre-load fallback excludes own package even before installedPackages finishes loading
        assertEquals(
            "Work · Allow Mode · 2 Apps",
            formatDashboardRoutingSummary(
                state = workState,
                installedPackages = null,
                ownPackageName = "dev.rouzbeh.hybridvpn"
            )
        )

        // Legacy recovery without active profile
        val recoveryState = SplitTunnelState(
            isEnabled = true,
            activeProfileId = null,
            profiles = emptyList(),
            legacyRecovery = SplitTunnelLegacyRecovery(RoutingPolicy.Mode.BYPASS, emptySet())
        )
        assertEquals("Bypass Mode · 0 Apps", formatDashboardRoutingSummary(recoveryState))
    }

    @Test
    fun `split editor subtitle formats global, loading, named profile, and empty states`() {
        assertEquals(
            "Global Mode · All apps use VPN",
            formatSplitEditorSubtitle(
                isPerAppEnabled = false,
                profileName = "Work",
                isBypassMode = false,
                effectiveSelectedCount = 3,
                isLoadingApps = false
            )
        )
        assertEquals(
            "Loading installed apps...",
            formatSplitEditorSubtitle(
                isPerAppEnabled = true,
                profileName = "Gaming",
                isBypassMode = false,
                effectiveSelectedCount = 0,
                isLoadingApps = true
            )
        )
        assertEquals(
            "Gaming · Allow Mode · Select at least 1 app",
            formatSplitEditorSubtitle(
                isPerAppEnabled = true,
                profileName = "Gaming",
                isBypassMode = false,
                effectiveSelectedCount = 0,
                isLoadingApps = false
            )
        )
        assertEquals(
            "Work · Bypassing 1 app",
            formatSplitEditorSubtitle(
                isPerAppEnabled = true,
                profileName = "Work",
                isBypassMode = true,
                effectiveSelectedCount = 1,
                isLoadingApps = false
            )
        )
        assertEquals(
            "VPN active for 3 apps",
            formatSplitEditorSubtitle(
                isPerAppEnabled = true,
                profileName = null,
                isBypassMode = false,
                effectiveSelectedCount = 3,
                isLoadingApps = false
            )
        )
    }

    @Test
    fun `selectAllVisiblePackages preserves out-of-filter selections and excludes own package`() {
        val existing = setOf("com.bank.hidden", "com.android.systemui")
        val visible = listOf("com.android.chrome", "dev.rouzbeh.hybridvpn", "org.telegram.messenger")
        val updated = selectAllVisiblePackages(
            currentSelected = existing,
            visiblePackages = visible,
            ownPackageName = "dev.rouzbeh.hybridvpn"
        )
        assertEquals(
            setOf("com.bank.hidden", "com.android.systemui", "com.android.chrome", "org.telegram.messenger"),
            updated
        )
    }

    @Test
    fun `countUninstalledSelectedPackages ignores own package and counts removed apps`() {
        val count = countUninstalledSelectedPackages(
            selectedPackages = setOf("com.chrome", "com.old.app1", "com.old.app2", "dev.rouzbeh.hybridvpn"),
            installedPackages = setOf("com.chrome", "dev.rouzbeh.hybridvpn"),
            ownPackageName = "dev.rouzbeh.hybridvpn"
        )
        assertEquals(2, count)
    }

    @Test
    fun `sortAppsForSession orders selected first and sorts deterministically under Locale ROOT`() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            val apps = listOf(
                AppInfo("instagram", "com.instagram.android", isSystemApp = false),
                AppInfo("Ibis", "com.ibis.app", isSystemApp = false),
                AppInfo("Telegram", "org.telegram.messenger", isSystemApp = false),
                AppInfo("Chrome", "com.android.chrome", isSystemApp = false)
            )
            val sorted = sortAppsForSession(apps, selectedPackages = setOf("org.telegram.messenger"))
            assertEquals(
                listOf("org.telegram.messenger", "com.android.chrome", "com.ibis.app", "com.instagram.android"),
                sorted.map { it.packageName }
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
