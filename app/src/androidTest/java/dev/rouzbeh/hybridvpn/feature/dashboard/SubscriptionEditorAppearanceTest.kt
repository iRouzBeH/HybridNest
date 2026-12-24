package dev.rouzbeh.hybridvpn.feature.dashboard

import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.rouzbeh.hybridvpn.core.designsystem.OpenNestTheme
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import dev.rouzbeh.hybridvpn.service.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SubscriptionEditorAppearanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun editorOwnsReorderingAndKeepsDraftAndExactCopy() {
        val url = "https://example.test/feeds/mobile/device/region?fixture=${"synthetic%2Fvalue".repeat(12)}&limit=2"
        val group = "sub:$url"
        val other = "sub:https://example.test/another-feed"
        val legacy = "sub:legacy-fixture"
        val original = sampleRow(1, group, "Work")
        val alternate = sampleRow(2, other, "Play")
        val rows = mutableStateOf(listOf(original, alternate, sampleRow(3, legacy, "Legacy")))
        val order = mutableStateOf(listOf(group, other, V2rayTabOrderResolver.SINGLE_LINKS_TAB, legacy))
        val selected = mutableStateOf(group)
        var deleted: String? = null
        var sortTarget: String? = null

        compose.setContent {
            OpenNestTheme {
                ServerListFullScreen(
                    protocol = "v2rayNG",
                    servers = rows.value,
                    activeProfile = null,
                    connectionState = ConnectionState.DISCONNECTED,
                    onSelect = {},
                    onDelete = {},
                    onDeleteSubGroup = { deleted = it },
                    onSaveSubscriptionEdits = { target, name, newOrder ->
                        if (newOrder != null) order.value = newOrder
                        if (name != null) {
                            rows.value = rows.value.map { it.renamedSubscriptionGroup(target, name) ?: it }
                        }
                    },
                    onTestSinglePing = {},
                    onTestAllV2rayPing = {},
                    onSortV2ray = { sortTarget = it },
                    onUpdateSub = {},
                    v2rayTabOrder = order.value,
                    v2raySelectedTab = selected.value,
                    onSelectV2rayTab = { selected.value = it },
                    onEdit = {},
                    onNavigateBack = {}
                )
            }
        }

        compose.onNodeWithContentDescription("Options").performClick()
        compose.onNodeWithText("Reorder tabs", ignoreCase = true).assertDoesNotExist()
        compose.onNodeWithText("Test Real delay config").assertExists()
        compose.onNodeWithText("Update subscription").assertExists()
        compose.waitForIdle()
        captureUiEvidence("subscription-server-overflow")
        compose.onNodeWithText("Sorting by test results").performClick()
        compose.runOnIdle { assertEquals(group, sortTarget) }

        compose.onNodeWithText("1 server in Work").assertExists()
        compose.onNodeWithText("Work (1)").assertDoesNotExist()
        compose.onNodeWithText("(1)").assertDoesNotExist()
        compose.onNodeWithText("(0)").assertDoesNotExist()
        compose.onNodeWithContentDescription("Edit subscription Work").assertExists()
        compose.onNodeWithContentDescription("Edit subscription Play").assertDoesNotExist()
        compose.onNodeWithContentDescription("Edit subscription Legacy").assertDoesNotExist()
        compose.waitForIdle()
        captureUiEvidence("subscription-tabs-work-selected")

        compose.onNodeWithContentDescription("Edit subscription Work").performClick()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Position 1 of 4").assertExists()
        compose.onNodeWithContentDescription("Move subscription left").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Move subscription right").assertIsEnabled()
        captureUiEvidence("subscription-editor-disabled-save-first")

        // Reorder-only updates draft position, enables Save, and leaves live order untouched
        compose.onNodeWithContentDescription("Move subscription right").performClick()
        compose.onNodeWithText("Position 2 of 4").assertExists()
        compose.onNodeWithContentDescription("Move subscription left").assertIsEnabled()
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.runOnIdle { assertEquals(group, order.value.first()) }
        captureUiEvidence("subscription-editor-reorder-only-enabled-save")

        // Moving back to original position disables Save again when name is unchanged
        compose.onNodeWithContentDescription("Move subscription left").performClick()
        compose.onNodeWithText("Position 1 of 4").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled()

        // Cancel discards both draft reorder and draft rename
        repeat(2) { compose.onNodeWithContentDescription("Move subscription right").performClick() }
        compose.onNodeWithText("Position 3 of 4").assertExists()
        compose.onNodeWithContentDescription("Subscription Name").performTextReplacement("Temp")
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertEquals(group, order.value.first())
            assertEquals("Work", rows.value.first().subName)
        }

        // Reopen, rename + reorder, verify still uncommitted before Save, then Save commits both
        compose.onNodeWithContentDescription("Edit subscription Work").performClick()
        compose.onNodeWithContentDescription("Subscription Name").performTextReplacement("Travel")
        compose.onNodeWithText("Save").assertIsEnabled()
        repeat(3) { compose.onNodeWithContentDescription("Move subscription right").performClick() }
        compose.onNodeWithText("Position 4 of 4").assertExists()
        compose.onNodeWithContentDescription("Move subscription right").assertIsNotEnabled()
        compose.onNodeWithText("Travel").assertExists()
        compose.runOnIdle { assertEquals(group, order.value.first()) }
        captureUiEvidence("subscription-editor-enabled-save-last")

        compose.onNodeWithContentDescription("Copy subscription URL").performClick()
        compose.onNodeWithText("Subscription URL copied").assertExists()
        compose.runOnIdle {
            val clipboard = checkNotNull(compose.activity.getSystemService(ClipboardManager::class.java))
            val clip = checkNotNull(clipboard.primaryClip)
            assertEquals(url, clip.getItemAt(0).text.toString())
            assertTrue(clip.description.extras!!.getBoolean("android.content.extra.IS_SENSITIVE"))
        }

        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle {
            assertEquals(original.copy(subName = "Travel"), rows.value.first())
            assertEquals(alternate, rows.value[1])
            assertEquals(group, order.value.last())
        }

        compose.onNodeWithContentDescription("Edit subscription Travel").performClick()
        compose.onNodeWithText("Delete Subscription").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertNull(deleted) }
        compose.onNodeWithText("Delete Subscription").performClick()
        compose.onNodeWithText("Delete", substring = false).performClick()
        compose.runOnIdle { assertEquals(group, deleted) }

        compose.runOnIdle { selected.value = legacy }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Edit subscription Legacy").assertExists()
        compose.onNodeWithContentDescription("Edit subscription Play").assertDoesNotExist()
        captureUiEvidence("subscription-tabs-legacy-selected")
        compose.onNodeWithContentDescription("Edit subscription Legacy").performClick()
        compose.onNodeWithContentDescription("Copy subscription URL").assertIsNotEnabled()
        captureUiEvidence("subscription-editor-legacy-unavailable")
    }

    @Test
    fun connectedVpnLocksSubscriptionEditorAndDismissesOpenDialog() {
        val url = "https://example.test/feeds/locked"
        val group = "sub:$url"
        val rows = listOf(sampleRow(1, group, "Work"))
        val order = listOf(group, V2rayTabOrderResolver.SINGLE_LINKS_TAB)
        val connectionState = mutableStateOf(ConnectionState.CONNECTED)
        var warningMessage: String? = null

        compose.setContent {
            OpenNestTheme {
                ServerListFullScreen(
                    protocol = "v2rayNG",
                    servers = rows,
                    activeProfile = rows.first(),
                    connectionState = connectionState.value,
                    onSelect = {},
                    onDelete = {},
                    onDeleteSubGroup = {},
                    onSaveSubscriptionEdits = { _, _, _ -> },
                    onTestSinglePing = {},
                    onTestAllV2rayPing = {},
                    onSortV2ray = {},
                    onUpdateSub = {},
                    v2rayTabOrder = order,
                    v2raySelectedTab = group,
                    onSelectV2rayTab = {},
                    onEdit = {},
                    onNavigateBack = {},
                    onShowDisconnectWarning = { warningMessage = it }
                )
            }
        }

        compose.onNodeWithContentDescription("Edit subscription Work").performClick()
        compose.runOnIdle { assertTrue(!warningMessage.isNullOrBlank()) }
        compose.onNodeWithText("Edit Subscription").assertDoesNotExist()

        compose.runOnIdle {
            connectionState.value = ConnectionState.DISCONNECTED
            warningMessage = null
        }
        compose.onNodeWithContentDescription("Edit subscription Work").performClick()
        compose.onNodeWithText("Edit Subscription").assertExists()

        compose.runOnIdle { connectionState.value = ConnectionState.CONNECTED }
        compose.onNodeWithText("Edit Subscription").assertDoesNotExist()
    }

    private fun sampleRow(id: Int, key: String, name: String) = VpnProfile(
        id = id,
        name = "Synthetic server $id",
        protocol = "v2rayNG",
        serverAddress = "server.example.test",
        username = key,
        subName = name,
        ping = 33L
    )
}
