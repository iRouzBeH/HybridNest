package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelCommitResult
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelDraft
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelExitDecision
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelKeyValueStore
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelOperationResult
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfile
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfileOperations
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelRepositoryEngine
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelTransaction
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelingValidator
import dev.rouzbeh.hybridvpn.data.model.AppInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitTunnelEditorStateTest {

    private class FakeSplitStore(var failNextCommit: Boolean = false) : SplitTunnelKeyValueStore {
        private val data = LinkedHashMap<String, Any?>()

        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            data[key] as? Boolean ?: defaultValue

        override fun getLong(key: String, defaultValue: Long): Long =
            data[key] as? Long ?: defaultValue

        override fun getString(key: String, defaultValue: String?): String? =
            data[key] as? String ?: defaultValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String): Set<String> =
            (data[key] as? Set<String>)?.toSet() ?: emptySet()

        override fun contains(key: String): Boolean = data.containsKey(key)

        override fun commitTransaction(block: SplitTunnelTransaction.() -> Unit): Boolean {
            if (failNextCommit) {
                failNextCommit = false
                return false
            }
            val staged = LinkedHashMap<String, Any?>()
            val tx = object : SplitTunnelTransaction {
                override fun putBoolean(key: String, value: Boolean) {
                    staged[key] = value
                }

                override fun putLong(key: String, value: Long) {
                    staged[key] = value
                }

                override fun putString(key: String, value: String) {
                    staged[key] = value
                }

                override fun putStringSet(key: String, values: Set<String>) {
                    staged[key] = HashSet(values)
                }
            }
            tx.block()
            data.putAll(staged)
            return true
        }
    }

    private val ownPkg = "dev.rouzbeh.hybridvpn"
    private val gamePackages = setOf(
        "com.game.one",
        "com.game.two",
        "com.game.three",
        "com.game.four"
    )
    private val iranianPackages = setOf(
        "ir.app.one",
        "ir.app.two",
        "ir.app.three",
        "ir.app.four",
        "ir.app.five",
        "ir.app.six"
    )
    private val systemSelectedPkg = "com.android.systemui"
    private val telegramPkg = "org.telegram.messenger"
    private val chromePkg = "com.android.chrome"

    private val allApps = (
        gamePackages.map { AppInfo(it, it, isSystemApp = false) } +
            iranianPackages.map { AppInfo(it, it, isSystemApp = false) } +
            listOf(
                AppInfo("Telegram", telegramPkg, isSystemApp = false),
                AppInfo("Chrome", chromePkg, isSystemApp = false),
                AppInfo("System UI", systemSelectedPkg, isSystemApp = true),
                AppInfo("Hidden System Service", "com.android.settings", isSystemApp = true)
            )
        )
    private val installedSet = allApps.map { it.packageName }.toSet() + ownPkg

    private fun sampleState(): SplitTunnelState {
        val gaming = SplitTunnelProfile(
            id = "uuid-gaming",
            name = "Gaming",
            mode = RoutingPolicy.Mode.ALLOW,
            packages = gamePackages
        )
        val iranian = SplitTunnelProfile(
            id = "uuid-iranian",
            name = "Iranian Apps",
            mode = RoutingPolicy.Mode.BYPASS,
            packages = iranianPackages
        )
        return SplitTunnelState(
            isEnabled = true,
            activeProfileId = gaming.id,
            profiles = listOf(gaming, iranian)
        )
    }

    @Test
    fun `save button states cover global, loading, empty allow and bypass, valid draft, saving, and clean profiles`() {
        val committed = sampleState()

        val globalDraft = SplitTunnelDraft(
            isEnabled = false,
            profileId = null,
            profileName = "",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = emptySet()
        )
        assertEquals(
            SplitSaveButtonState.HIDDEN,
            resolveSplitSaveButtonState(globalDraft, committed, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )

        val validNewDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = null,
            profileName = "Test",
            mode = RoutingPolicy.Mode.BYPASS,
            selectedPackages = setOf(telegramPkg),
            isDirty = true
        )
        assertEquals(
            SplitSaveButtonState.LOADING,
            resolveSplitSaveButtonState(validNewDraft, committed, null, appsLoaded = false, isSaving = false, ownPkg)
        )
        assertEquals(
            SplitSaveButtonState.SAVING,
            resolveSplitSaveButtonState(validNewDraft, committed, installedSet, appsLoaded = true, isSaving = true, ownPkg)
        )
        assertEquals(
            SplitSaveButtonState.SAVE_ENABLED,
            resolveSplitSaveButtonState(validNewDraft, committed, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )

        // Empty selection disables Save in both Allow Mode and Bypass Mode
        val emptyAllow = validNewDraft.copy(mode = RoutingPolicy.Mode.ALLOW, selectedPackages = emptySet())
        val emptyBypass = validNewDraft.copy(mode = RoutingPolicy.Mode.BYPASS, selectedPackages = setOf("com.removed.pkg"))
        assertEquals(
            SplitSaveButtonState.INVALID_EMPTY,
            resolveSplitSaveButtonState(emptyAllow, committed, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )
        assertEquals(
            SplitSaveButtonState.INVALID_EMPTY,
            resolveSplitSaveButtonState(emptyBypass, committed, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )

        // A clean profile starts without a Save action
        val cleanGaming = SplitTunnelDraft(
            isEnabled = true,
            profileId = "uuid-gaming",
            profileName = "Gaming",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = gamePackages,
            isDirty = false
        )
        val savedState = resolveSplitSaveButtonState(cleanGaming, committed, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        assertEquals(SplitSaveButtonState.HIDDEN, savedState)
        assertFalse(savedState.isVisible)
        assertFalse(savedState.isEnabled)
    }

    @Test
    fun `meaningful edits enable save and reverting to baseline hides Save without duplicate revision`() {
        val committed = sampleState()
        val baselineDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = "uuid-gaming",
            profileName = "Gaming",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = gamePackages,
            isDirty = false
        )

        // Toggle an app -> meaningful change -> SAVE_ENABLED
        val addedApp = baselineDraft.copy(selectedPackages = gamePackages + telegramPkg)
        assertTrue(hasMeaningfulSplitDraftChanges(addedApp, committed, ownPkg))
        assertEquals(
            SplitSaveButtonState.SAVE_ENABLED,
            resolveSplitSaveButtonState(addedApp, committed, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )

        // Toggle mode -> meaningful change -> SAVE_ENABLED
        val switchedMode = baselineDraft.copy(mode = RoutingPolicy.Mode.BYPASS)
        assertTrue(hasMeaningfulSplitDraftChanges(switchedMode, committed, ownPkg))

        // Reverting all edits hides Save
        val reverted = addedApp.copy(mode = RoutingPolicy.Mode.ALLOW, selectedPackages = gamePackages)
        assertFalse(hasMeaningfulSplitDraftChanges(reverted, committed, ownPkg))
        assertEquals(
            SplitSaveButtonState.HIDDEN,
            resolveSplitSaveButtonState(reverted, committed, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )
    }

    @Test
    fun `explicit save persists new draft with stable uuid, clears draft pill, preserves view, and ignores no-op resubmission`() {
        val store = FakeSplitStore()
        val engine = SplitTunnelRepositoryEngine(store, idGenerator = { "uuid-test" })
        engine.commitState(sampleState())
        val initialRevision = store.getLong("routing_revision", 0L)

        // Create "Test" draft (Bypass Mode, Telegram)
        val draftSnapshot = SplitTunnelProfileOperations.createDraft(
            rawName = "Test",
            mode = RoutingPolicy.Mode.BYPASS,
            packages = setOf(telegramPkg),
            ownPackageName = ownPkg,
            existingProfiles = engine.readState().profiles
        )
        val initialDraftCtx = resolveEditorContextForDestination(draftSnapshot, nextTransitionId = 5L)
        assertEquals(SplitEditorContextKind.NEW_DRAFT, initialDraftCtx.kind)
        assertEquals(SplitAppFilter.ALL, initialDraftCtx.initialFilter)

        // Explicit commit via real engine
        val opResult = SplitTunnelProfileOperations.commitDraft(
            state = engine.readState(),
            draft = draftSnapshot,
            installedPackages = installedSet,
            appsLoaded = true,
            ownPackageName = ownPkg
        ) as SplitTunnelOperationResult.Success
        val commitResult = engine.commitState(opResult.state) as SplitTunnelCommitResult.Success

        assertTrue(commitResult.revisionBumped)
        assertEquals(initialRevision + 1L, commitResult.revision)
        val savedId = opResult.affectedProfileId
        assertNotNull(savedId)

        val reconciled = reconcileDraftAfterSave(
            latestDraft = draftSnapshot,
            savedSnapshot = draftSnapshot,
            committedState = commitResult.state,
            committedProfileId = savedId,
            draftEditedSinceSave = false,
            ownPackageName = ownPkg
        )
        assertEquals(savedId, reconciled.profileId)
        assertFalse(reconciled.isDirty)
        assertEquals(
            SplitSaveButtonState.HIDDEN,
            resolveSplitSaveButtonState(reconciled, commitResult.state, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )
        assertEquals(
            "Test · Bypass Mode · 1 App",
            formatDashboardRoutingSummary(commitResult.state, installedSet, ownPkg)
        )

        // In-place save preserves transitionId (no filter/search/scroll reset) while upgrading kind & stableKey
        val updatedCtx = preserveEditorContextAfterInPlaceSave(initialDraftCtx, savedId)
        assertEquals(5L, updatedCtx.transitionId)
        assertEquals(savedId, updatedCtx.stableKey)
        assertEquals(SplitEditorContextKind.SAVED_PROFILE, updatedCtx.kind)

        // Duplicate commit on unchanged Saved state does not bump routing revision or create extra profile
        val noop = SplitTunnelProfileOperations.commitDraft(
            state = commitResult.state,
            draft = reconciled,
            installedPackages = installedSet,
            appsLoaded = true,
            ownPackageName = ownPkg
        ) as SplitTunnelOperationResult.Success
        val secondCommit = engine.commitState(noop.state) as SplitTunnelCommitResult.Success
        assertFalse(secondCommit.revisionBumped)
        assertEquals(commitResult.revision, secondCommit.revision)
        assertEquals(3, secondCommit.state.profiles.size)
    }

    @Test
    fun `concurrent edit during in-flight save binds uuid and retains dirty state`() {
        val store = FakeSplitStore()
        val engine = SplitTunnelRepositoryEngine(store, idGenerator = { "uuid-concurrent" })
        engine.commitState(sampleState())

        val snapshotToSave = SplitTunnelDraft(
            isEnabled = true,
            profileId = null,
            profileName = "Test",
            mode = RoutingPolicy.Mode.BYPASS,
            selectedPackages = setOf(telegramPkg),
            isDirty = true
        )
        val opResult = SplitTunnelProfileOperations.commitDraft(
            state = engine.readState(),
            draft = snapshotToSave,
            installedPackages = installedSet,
            appsLoaded = true,
            ownPackageName = ownPkg
        ) as SplitTunnelOperationResult.Success
        val committed = engine.commitState(opResult.state) as SplitTunnelCommitResult.Success

        // User also toggled Chrome after clicking Save before IO completed
        val latestEditedDraft = snapshotToSave.copy(selectedPackages = setOf(telegramPkg, chromePkg))
        val reconciled = reconcileDraftAfterSave(
            latestDraft = latestEditedDraft,
            savedSnapshot = snapshotToSave,
            committedState = committed.state,
            committedProfileId = opResult.affectedProfileId,
            draftEditedSinceSave = true,
            ownPackageName = ownPkg
        )
        assertEquals(opResult.affectedProfileId, reconciled.profileId)
        assertEquals(setOf(telegramPkg, chromePkg), reconciled.selectedPackages)
        assertTrue(reconciled.isDirty)
        assertEquals(
            SplitSaveButtonState.SAVE_ENABLED,
            resolveSplitSaveButtonState(reconciled, committed.state, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )
    }

    @Test
    fun `persistence failure keeps unsaved edits intact and never displays saved`() {
        val store = FakeSplitStore()
        val engine = SplitTunnelRepositoryEngine(store)
        engine.commitState(sampleState())

        val editedGaming = SplitTunnelDraft(
            isEnabled = true,
            profileId = "uuid-gaming",
            profileName = "Gaming",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = gamePackages + telegramPkg,
            isDirty = true
        )
        store.failNextCommit = true
        val opResult = SplitTunnelProfileOperations.commitDraft(
            state = engine.readState(),
            draft = editedGaming,
            installedPackages = installedSet,
            appsLoaded = true,
            ownPackageName = ownPkg
        ) as SplitTunnelOperationResult.Success
        val commit = engine.commitState(opResult.state)
        assertTrue(commit is SplitTunnelCommitResult.WriteFailed)

        // State in store still only has original 4 packages -> Save button remains SAVE_ENABLED for retry
        val saveBtn = resolveSplitSaveButtonState(
            draft = editedGaming,
            committedState = engine.readState(),
            installedPackages = installedSet,
            appsLoaded = true,
            isSaving = false,
            ownPackageName = ownPkg
        )
        assertEquals(SplitSaveButtonState.SAVE_ENABLED, saveBtn)
        assertEquals(gamePackages + telegramPkg, editedGaming.selectedPackages)
    }

    @Test
    fun `explicit success acknowledges only the saved profile and edits supersede it`() {
        val profile = sampleState().activeProfile!!
        val draft = SplitTunnelDraft(isEnabled = true, profileId = profile.id, profileName = profile.name, mode = profile.mode, selectedPackages = profile.packages)
        val context = resolveEditorContextForDestination(draft, nextTransitionId = 3L)
        val saved = preserveEditorContextAfterInPlaceSave(context, profile.id, explicitSaveVersion = 10L)
        assertNull(splitSaveAcknowledgement(SplitSaveButtonState.HIDDEN, context, profile.id))
        assertEquals(10L, splitSaveAcknowledgement(SplitSaveButtonState.HIDDEN, saved, profile.id))
        assertNull(splitSaveAcknowledgement(SplitSaveButtonState.HIDDEN, saved, "another-profile"))
        assertNull(splitSaveAcknowledgement(SplitSaveButtonState.SAVE_ENABLED, saved, profile.id))
        assertNull(splitSaveAcknowledgement(SplitSaveButtonState.INVALID_EMPTY, saved, profile.id))
        assertNull(splitSaveAcknowledgement(SplitSaveButtonState.HIDDEN, saved.copy(explicitSaveVersion = null), profile.id))
        val reopened = resolveEditorContextForDestination(draft, nextTransitionId = 4L)
        assertNull(splitSaveAcknowledgement(SplitSaveButtonState.HIDDEN, reopened, profile.id))
    }

    @Test
    fun `an empty new profile shows disabled Save even before app discovery`() {
        val draft = SplitTunnelDraft(isEnabled = true, profileId = null, profileName = "New", mode = RoutingPolicy.Mode.ALLOW, selectedPackages = emptySet())
        val header = resolveSplitSaveButtonState(draft, sampleState(), null, appsLoaded = false, isSaving = false, ownPkg)
        assertEquals(SplitSaveButtonState.INVALID_EMPTY, header)
        assertTrue(header.isVisible)
        assertFalse(header.isEnabled)
    }

    @Test
    fun `profile transitions default saved profiles to Selected, new drafts to All, and handle equal counts`() {
        val state = sampleState()

        val gamingDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = "uuid-gaming",
            profileName = "Gaming",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = gamePackages,
            isDirty = false
        )
        val iranianDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = "uuid-iranian",
            profileName = "Iranian Apps",
            mode = RoutingPolicy.Mode.BYPASS,
            selectedPackages = iranianPackages,
            isDirty = false
        )
        val equalCountDisjointDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = "uuid-work",
            profileName = "Work",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = setOf(telegramPkg, chromePkg, systemSelectedPkg, "com.android.settings"),
            isDirty = false
        )

        val gamingCtx = resolveEditorContextForDestination(gamingDraft, nextTransitionId = 1L)
        assertEquals(SplitEditorContextKind.SAVED_PROFILE, gamingCtx.kind)
        assertEquals(SplitAppFilter.SELECTED, gamingCtx.initialFilter)

        val iranianCtx = resolveEditorContextForDestination(iranianDraft, nextTransitionId = 2L)
        assertNotEquals(gamingCtx.transitionId, iranianCtx.transitionId)
        assertEquals(SplitAppFilter.SELECTED, iranianCtx.initialFilter)

        // Gaming -> Iranian Apps displays only Iranian Apps' 6 selected packages (with cleared search)
        val iranianVisible = filterApps(
            items = allApps,
            query = "",
            filter = iranianCtx.initialFilter,
            showSystemApps = false,
            nameOf = { it.appName },
            packageOf = { it.packageName },
            isSystemOf = { it.isSystemApp },
            isSelectedOf = { iranianDraft.selectedPackages.contains(it.packageName) }
        )
        assertEquals(iranianPackages, iranianVisible.map { it.packageName }.toSet())

        // Switching between equal-count (4 vs 4) profiles with completely different packages bumps transitionId
        // and strictly displays only the destination profile's packages (including hidden selected system apps).
        val workCtx = resolveEditorContextForDestination(equalCountDisjointDraft, nextTransitionId = 3L)
        assertNotEquals(gamingCtx.transitionId, workCtx.transitionId)
        val workVisible = filterApps(
            items = allApps,
            query = "",
            filter = workCtx.initialFilter,
            showSystemApps = false,
            nameOf = { it.appName },
            packageOf = { it.packageName },
            isSystemOf = { it.isSystemApp },
            isSelectedOf = { equalCountDisjointDraft.selectedPackages.contains(it.packageName) }
        )
        assertEquals(equalCountDisjointDraft.selectedPackages, workVisible.map { it.packageName }.toSet())
        assertTrue(workVisible.any { it.packageName == systemSelectedPkg })

        // New empty draft defaults to ALL
        val newEmptyDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = null,
            profileName = "Test",
            mode = RoutingPolicy.Mode.BYPASS,
            selectedPackages = emptySet(),
            isDirty = true
        )
        val newCtx = resolveEditorContextForDestination(newEmptyDraft, nextTransitionId = 4L)
        assertEquals(SplitEditorContextKind.NEW_DRAFT, newCtx.kind)
        assertEquals(SplitAppFilter.ALL, newCtx.initialFilter)

        // Blocked navigation on empty draft prompts warning without discarding draft
        val exitDecision = SplitTunnelingValidator.evaluateExit(
            draft = newEmptyDraft,
            committedState = state,
            installedPackages = installedSet,
            appsLoaded = true,
            ownPackageName = ownPkg
        )
        assertTrue(exitDecision is SplitTunnelExitDecision.PromptInvalidEmptySelection)
        assertEquals("Test", newEmptyDraft.profileName)
    }

    @Test
    fun `atomic profile and global transitions keep save hidden while mismatched states would flash`() {
        val gamingState = sampleState()
        val iranianState = gamingState.copy(activeProfileId = "uuid-iranian")
        val globalState = gamingState.copy(isEnabled = false, activeProfileId = null)

        val gamingDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = "uuid-gaming",
            profileName = "Gaming",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = gamePackages,
            isDirty = false
        )
        val iranianDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = "uuid-iranian",
            profileName = "Iranian Apps",
            mode = RoutingPolicy.Mode.BYPASS,
            selectedPackages = iranianPackages,
            isDirty = false
        )
        val globalDraft = SplitTunnelDraft(
            isEnabled = false,
            profileId = null,
            profileName = "",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = emptySet(),
            isDirty = false
        )

        // Mismatched (old draft + new committedState) causes the 1-frame Save flash.
        assertEquals(
            SplitSaveButtonState.SAVE_ENABLED,
            resolveSplitSaveButtonState(gamingDraft, iranianState, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )
        assertEquals(
            SplitSaveButtonState.SAVE_ENABLED,
            resolveSplitSaveButtonState(gamingDraft, globalState, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        )

        // Atomic main-thread publication pairs matching (draft, committedState) -> HIDDEN with no Saved ack.
        val iranianSaveState = resolveSplitSaveButtonState(iranianDraft, iranianState, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        val iranianCtx = resolveEditorContextForDestination(iranianDraft, nextTransitionId = 2L)
        assertEquals(SplitSaveButtonState.HIDDEN, iranianSaveState)
        assertNull(splitSaveAcknowledgement(iranianSaveState, iranianCtx, iranianDraft.profileId))

        val globalSaveState = resolveSplitSaveButtonState(globalDraft, globalState, installedSet, appsLoaded = true, isSaving = false, ownPkg)
        val globalCtx = resolveEditorContextForDestination(globalDraft, nextTransitionId = 3L)
        assertEquals(SplitSaveButtonState.HIDDEN, globalSaveState)
        assertNull(splitSaveAcknowledgement(globalSaveState, globalCtx, globalDraft.profileId))
    }
}
