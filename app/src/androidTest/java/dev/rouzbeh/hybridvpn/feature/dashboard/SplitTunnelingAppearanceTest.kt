package dev.rouzbeh.hybridvpn.feature.dashboard

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.rouzbeh.hybridvpn.core.designsystem.OpenNestTheme
import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelDraft
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfile
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState
import dev.rouzbeh.hybridvpn.data.model.AppInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SplitTunnelingAppearanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun shortcutsAndSaveStatesShareTheProfileEditor() {
        val notes = AppInfo("Sample Notes", "test.example.notes", isSystemApp = false)
        val maps = AppInfo("Sample Maps", "test.example.maps", isSystemApp = false)
        val existing = SplitTunnelProfile("travel-id", "Travel", RoutingPolicy.Mode.BYPASS, setOf(maps.packageName))
        val committed = mutableStateOf(SplitTunnelState(profiles = listOf(existing)))
        val draft = mutableStateOf<SplitTunnelDraft?>(null)
        val dialog = mutableStateOf<SplitTunnelDialogState?>(null)
        val editor = mutableStateOf(SplitTunnelEditorContext())
        val saving = mutableStateOf(false)
        var requests = 0

        compose.setContent {
            OpenNestTheme {
                SplitTunnelingScreen(
                    apps = listOf(notes, maps),
                    installedPackageNames = setOf(notes.packageName, maps.packageName),
                    appsLoaded = true,
                    isRefreshingApps = false,
                    splitTunnelState = committed.value,
                    splitTunnelDraft = draft.value,
                    editorContext = editor.value,
                    isBusy = saving.value,
                    isSaving = saving.value,
                    isPending = false,
                    exitWarning = null,
                    dialogState = dialog.value,
                    onDismissExitWarning = {},
                    onDiscardDraft = {},
                    onUseGlobalMode = {},
                    onSelectGlobalMode = {},
                    onSelectProfile = { id ->
                        val profile = committed.value.profiles.single { it.id == id }
                        committed.value = committed.value.copy(isEnabled = true, activeProfileId = id)
                        draft.value = null
                        editor.value = SplitTunnelEditorContext(
                            transitionId = editor.value.transitionId + 1,
                            stableKey = profile.id,
                            kind = SplitEditorContextKind.SAVED_PROFILE,
                            initialFilter = SplitAppFilter.SELECTED
                        )
                    },
                    onOpenCreateProfileDialog = { dialog.value = SplitTunnelDialogState.CreateProfile(it) },
                    onOpenRenameProfileDialog = {},
                    onOpenDeleteProfileDialog = {},
                    onDismissDialog = { dialog.value = null },
                    onSubmitCreateProfile = { name, mode ->
                        draft.value = SplitTunnelDraft(true, null, name, mode, emptySet(), true)
                        editor.value = resolveEditorContextForDestination(draft.value!!, nextTransitionId = 1)
                        dialog.value = null
                        null
                    },
                    onSubmitRenameProfile = { _, _, _, _ -> },
                    onConfirmDeleteProfile = {},
                    onSaveProfile = { requests++; saving.value = true },
                    onReconnect = {},
                    onBypassModeChange = {},
                    onToggleApp = { pkg ->
                        val current = draft.value!!
                        draft.value = current.copy(selectedPackages = current.selectedPackages + pkg)
                    },
                    onNavigateBack = {},
                    onSelectAllVisibleApps = {},
                    onDeselectAllApps = {}
                )
            }
        }

        fun modeOption(label: String) = compose.onNode(
            hasAnyAncestor(isDialog()) and hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        )

        compose.onNodeWithText("Global Mode").assertExists()
        compose.onNodeWithText("Save").assertDoesNotExist()
        compose.onNodeWithContentDescription("Profile options").assertDoesNotExist()
        compose.onNodeWithText("All eligible apps use the VPN when it’s connected.").assertExists()
        compose.waitForIdle()
        captureUiEvidence("split-global", view = compose.activity.window.decorView)

        compose.onNode(hasText("New Bypass Profile") and hasClickAction()).performScrollTo()
        compose.waitForIdle()
        compose.onNode(hasText("New Bypass Profile") and hasClickAction()).performClick()
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithText("New Profile").assertExists(); true }.getOrDefault(false)
        }
        modeOption("Bypass Mode").assertIsSelected()
        modeOption("Allow Mode").assertIsNotSelected()
        captureUiEvidence("split-new-bypass", view = compose.activity.window.decorView)
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertNull(draft.value)
            assertEquals(listOf(existing), committed.value.profiles)
        }

        compose.onNode(hasText("New Allow Profile") and hasClickAction()).performScrollTo()
        compose.waitForIdle()
        compose.onNode(hasText("New Allow Profile") and hasClickAction()).performClick()
        modeOption("Allow Mode").assertIsSelected()
        modeOption("Bypass Mode").assertIsNotSelected()
        captureUiEvidence("split-new-allow", view = compose.activity.window.decorView)
        compose.onNode(hasSetTextAction()).performTextReplacement("Work")
        compose.onNodeWithText("Create").performClick()
        compose.onNodeWithText("Split Tunneling").assertExists()
        compose.onNodeWithContentDescription("Save disabled until at least one app is selected").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(RoutingPolicy.Mode.ALLOW, draft.value!!.mode) }
        captureUiEvidence("split-empty-draft", view = compose.activity.window.decorView)

        compose.onNodeWithText(notes.appName).performClick()
        compose.onNodeWithContentDescription("Save profile changes").assertIsEnabled()
        captureUiEvidence("split-valid-draft", view = compose.activity.window.decorView)
        compose.onNodeWithContentDescription("Save profile changes").performClick()
        compose.onNodeWithContentDescription("Saving profile changes").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(1, requests)
            val work = SplitTunnelProfile("work-id", "Work", RoutingPolicy.Mode.ALLOW, setOf(notes.packageName))
            committed.value = SplitTunnelState(isEnabled = true, activeProfileId = work.id, profiles = listOf(existing, work))
            draft.value = null
            editor.value = preserveEditorContextAfterInPlaceSave(editor.value, work.id, explicitSaveVersion = 1)
            saving.value = false
        }
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithContentDescription("Profile changes saved").assertExists()
        captureUiEvidence("split-saved", view = compose.activity.window.decorView)
        compose.mainClock.advanceTimeBy(1250)
        compose.onNodeWithContentDescription("Profile changes saved").assertDoesNotExist()
        captureUiEvidence("split-clean-profile", view = compose.activity.window.decorView)
        compose.mainClock.autoAdvance = true

        compose.onNodeWithText(existing.name).performClick()
        compose.onNodeWithText(maps.appName).assertIsOn()
        compose.onNodeWithText(notes.appName).assertDoesNotExist()
        compose.onNodeWithText("Save").assertDoesNotExist()
    }
}
