package dev.rouzbeh.hybridvpn.core.routing

import dev.rouzbeh.hybridvpn.feature.dashboard.ConnectionLockGuard
import dev.rouzbeh.hybridvpn.feature.dashboard.LockActionOutcome
import dev.rouzbeh.hybridvpn.service.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitTunnelingValidatorTest {

    private val ownPkg = "dev.rouzbeh.hybridvpn"
    private val userChrome = "com.android.chrome"
    private val userTelegram = "org.telegram.messenger"
    private val systemWebView = "com.google.android.webview"
    private val uninstalledPkg = "com.example.removed"
    private val installed = setOf(ownPkg, userChrome, userTelegram, systemWebView)

    @Test
    fun `global mode permits empty selections`() {
        val result = SplitTunnelingValidator.validateSelection(
            isEnabled = false,
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = emptySet(),
            installedPackages = installed,
            appsLoaded = true,
            ownPackageName = ownPkg
        )
        assertTrue(result is SplitTunnelValidationResult.Valid)

        val committed = SplitTunnelState(isEnabled = false)
        val draft = SplitTunnelDraft(
            isEnabled = false,
            profileId = null,
            profileName = "Default",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = emptySet(),
            isDirty = false
        )
        val exit = SplitTunnelingValidator.evaluateExit(draft, committed, installed, appsLoaded = true, ownPkg)
        assertEquals(SplitTunnelExitDecision.CommitAndExit(shouldCommit = false), exit)
    }

    @Test
    fun `empty ALLOW and BYPASS drafts are both rejected at validation and exit boundaries`() {
        listOf(RoutingPolicy.Mode.ALLOW, RoutingPolicy.Mode.BYPASS).forEach { mode ->
            val emptyRes = SplitTunnelingValidator.validateSelection(
                isEnabled = true,
                mode = mode,
                selectedPackages = emptySet(),
                installedPackages = installed,
                appsLoaded = true,
                ownPackageName = ownPkg
            )
            assertTrue("Mode $mode with empty set must be invalid", emptyRes is SplitTunnelValidationResult.InvalidEmptySelection)
            emptyRes as SplitTunnelValidationResult.InvalidEmptySelection
            assertEquals(mode, emptyRes.mode)
            assertEquals(0, emptyRes.uninstalledSelectedCount)

            val uninstalledOnly = SplitTunnelingValidator.validateSelection(
                isEnabled = true,
                mode = mode,
                selectedPackages = setOf(uninstalledPkg),
                installedPackages = installed,
                appsLoaded = true,
                ownPackageName = ownPkg
            )
            assertTrue("Mode $mode with only uninstalled app must be invalid", uninstalledOnly is SplitTunnelValidationResult.InvalidEmptySelection)
            uninstalledOnly as SplitTunnelValidationResult.InvalidEmptySelection
            assertEquals(1, uninstalledOnly.uninstalledSelectedCount)
        }
    }

    @Test
    fun `own package cannot satisfy non-empty selection requirement`() {
        val result = SplitTunnelingValidator.validateSelection(
            isEnabled = true,
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = setOf(ownPkg),
            installedPackages = installed,
            appsLoaded = true,
            ownPackageName = ownPkg
        )
        assertTrue(result is SplitTunnelValidationResult.InvalidEmptySelection)
        assertEquals(0, (result as SplitTunnelValidationResult.InvalidEmptySelection).uninstalledSelectedCount)
    }

    @Test
    fun `hidden system applications count when installed and selected regardless of UI filters`() {
        // Only systemWebView is selected (e.g. when Show System is OFF and search query hides everything)
        val result = SplitTunnelingValidator.validateSelection(
            isEnabled = true,
            mode = RoutingPolicy.Mode.BYPASS,
            selectedPackages = setOf(systemWebView),
            installedPackages = installed,
            appsLoaded = true,
            ownPackageName = ownPkg
        )
        assertTrue(result is SplitTunnelValidationResult.Valid)
        assertEquals(
            setOf(systemWebView),
            SplitTunnelingValidator.effectiveInstalledPackages(setOf(systemWebView, uninstalledPkg), installed, ownPkg)
        )
    }

    @Test
    fun `loading app list is never treated as an empty selection`() {
        val result = SplitTunnelingValidator.validateSelection(
            isEnabled = true,
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = setOf(userChrome),
            installedPackages = emptySet(),
            appsLoaded = false,
            ownPackageName = ownPkg
        )
        assertTrue(result is SplitTunnelValidationResult.AppsStillLoading)

        val committed = SplitTunnelState(
            isEnabled = true,
            activeProfileId = "p1",
            profiles = listOf(SplitTunnelProfile("p1", "Work", RoutingPolicy.Mode.ALLOW, setOf(userChrome)))
        )
        val draft = SplitTunnelDraft(true, "p1", "Work", RoutingPolicy.Mode.ALLOW, setOf(userChrome))
        val exit = SplitTunnelingValidator.evaluateExit(draft, committed, emptySet(), appsLoaded = false, ownPkg)
        assertTrue(exit is SplitTunnelExitDecision.ExitPreservingCommitted)
    }

    @Test
    fun `exit evaluation differentiates discardable valid committed state vs unrecoverable legacy empty state`() {
        val validCommitted = SplitTunnelState(
            isEnabled = true,
            activeProfileId = "p1",
            profiles = listOf(SplitTunnelProfile("p1", "Work", RoutingPolicy.Mode.ALLOW, setOf(userChrome)))
        )
        val clearedDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = "p1",
            profileName = "Work",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = emptySet(),
            isDirty = true
        )
        val exitWithDiscard = SplitTunnelingValidator.evaluateExit(
            draft = clearedDraft,
            committedState = validCommitted,
            installedPackages = installed,
            appsLoaded = true,
            ownPackageName = ownPkg
        ) as SplitTunnelExitDecision.PromptInvalidEmptySelection
        assertTrue(exitWithDiscard.canDiscardToValidCommitted)
        assertTrue(exitWithDiscard.committedWasEnabled)

        // Legacy enabled-but-empty committed state cannot discard to a valid profile -> offers Use Global Mode
        val legacyEmptyCommitted = SplitTunnelState(
            isEnabled = true,
            activeProfileId = null,
            profiles = emptyList(),
            legacyRecovery = SplitTunnelLegacyRecovery(RoutingPolicy.Mode.ALLOW, emptySet())
        )
        val emptyDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = null,
            profileName = "Default",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = emptySet(),
            isDirty = false
        )
        val exitNoDiscard = SplitTunnelingValidator.evaluateExit(
            draft = emptyDraft,
            committedState = legacyEmptyCommitted,
            installedPackages = installed,
            appsLoaded = true,
            ownPackageName = ownPkg
        ) as SplitTunnelExitDecision.PromptInvalidEmptySelection
        assertFalse(exitNoDiscard.canDiscardToValidCommitted)
        assertTrue(exitNoDiscard.committedWasEnabled)
    }

    @Test
    fun `switching profiles with invalid empty bypass draft prompts validation instead of committing`() {
        val committed = SplitTunnelState(
            isEnabled = true,
            activeProfileId = "p1",
            profiles = listOf(
                SplitTunnelProfile("p1", "Bypass List", RoutingPolicy.Mode.BYPASS, setOf(userChrome, uninstalledPkg))
            )
        )
        // User deselected all installed apps, leaving only an uninstalled package
        val invalidSwitchDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = "p1",
            profileName = "Bypass List",
            mode = RoutingPolicy.Mode.BYPASS,
            selectedPackages = setOf(uninstalledPkg),
            isDirty = true
        )
        val decision = SplitTunnelingValidator.evaluateExit(
            draft = invalidSwitchDraft,
            committedState = committed,
            installedPackages = installed,
            appsLoaded = true,
            ownPackageName = ownPkg
        ) as SplitTunnelExitDecision.PromptInvalidEmptySelection
        assertEquals(1, decision.uninstalledSelectedCount)
        assertTrue(decision.canDiscardToValidCommitted)
    }

    @Test
    fun `connection lock guard blocks profile edits while connected or transitioning`() {
        assertEquals(LockActionOutcome.SHOW_LOCK_WARNING, ConnectionLockGuard.evaluateControlTap(ConnectionState.CONNECTED))
        assertEquals(LockActionOutcome.SHOW_LOCK_WARNING, ConnectionLockGuard.evaluateControlTap(ConnectionState.CONNECTING))
        assertEquals(LockActionOutcome.SHOW_LOCK_WARNING, ConnectionLockGuard.evaluateControlTap(ConnectionState.RECONNECTING))
        assertEquals(LockActionOutcome.IGNORE_WHILE_DISCONNECTING, ConnectionLockGuard.evaluateControlTap(ConnectionState.DISCONNECTING))
        assertEquals(LockActionOutcome.IGNORE_WHILE_DISCONNECTING, ConnectionLockGuard.evaluateControlTap(ConnectionState.CANCELING))
        assertEquals(LockActionOutcome.ALLOW, ConnectionLockGuard.evaluateControlTap(ConnectionState.DISCONNECTED))
        assertEquals(LockActionOutcome.ALLOW, ConnectionLockGuard.evaluateControlTap(ConnectionState.IDLE))
    }

    @Test
    fun `routing validation and resolution succeed before lazy UI app list initialization`() {
        // Simulates VPN startup directly after cold launch before SplitTunnelingScreen has loaded AppInfo list
        val coldPolicy = RoutingPolicy(
            enabled = true,
            mode = RoutingPolicy.Mode.ALLOW,
            packages = setOf(userChrome, uninstalledPkg),
            revision = 4L
        )
        val decision = RoutingPolicyResolver.resolveForTunnelStart(coldPolicy, installed) as RoutingDecision.Allow
        assertEquals(setOf(userChrome), decision.allowedPackages)

        // Validator also treats appsLoaded=false as loading, not an empty selection error
        val loadingCheck = SplitTunnelingValidator.validateSelection(
            isEnabled = true,
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = emptySet(),
            installedPackages = emptySet(),
            appsLoaded = false,
            ownPackageName = ownPkg
        )
        assertTrue(loadingCheck is SplitTunnelValidationResult.AppsStillLoading)
    }
}
