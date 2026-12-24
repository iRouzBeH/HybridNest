package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import dev.rouzbeh.hybridvpn.service.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionManagementTest {
    private val source = "https://example.test/Feed?token=synthetic%2Fvalue&limit=2"
    private val groupKey = "sub:$source"
    private val otherGroup = "sub:https://other.example.test/feed"
    private val singleLinks = V2rayTabOrderResolver.SINGLE_LINKS_TAB
    private val order = listOf(singleLinks, groupKey, otherGroup)

    private fun row(key: String) = VpnProfile(name = "Server", protocol = "v2rayNG", username = key, serverAddress = "node")

    @Test
    fun `editor binds exact identity and original encoded URL even for matching names`() {
        val first = SubscriptionManagementTarget.open(groupKey, "Work", order)!!
        val second = SubscriptionManagementTarget.open(otherGroup, "Work", order)!!
        assertEquals(groupKey, first.groupKey)
        assertEquals(source, first.endpoint(listOf(row(groupKey))).verified?.url)
        assertEquals(otherGroup.removePrefix("sub:"), second.endpoint(listOf(row(otherGroup))).verified?.url)
        assertNull(SubscriptionManagementTarget.open(singleLinks, "SingleLinks", order))
        assertNull(SubscriptionManagementTarget.open(groupKey, "Work", listOf(otherGroup)))
    }

    @Test
    fun `legacy identity without verifiable original URL never falls back to another profile field`() {
        val legacy = VpnProfile(
            name = "Legacy",
            protocol = "v2rayNG",
            username = "sub:old-group",
            password = "https://credential.example.test/secret",
            serverAddress = "https://server.example.test/payload"
        )
        val target = SubscriptionManagementTarget.open(legacy.username, "Legacy", listOf(legacy.username))!!
        assertNull(target.endpoint(listOf(row(target.groupKey))).verified?.url)
        listOf("sub:", "sub:https://", "sub:https://bad host/path", "sub:ftp://example.test/file", singleLinks).forEach {
            assertNull(resolveOriginalSubscriptionUrl(it))
        }
    }

    @Test
    fun `renaming only changes the display name and ignores blank unchanged or absent targets`() {
        val target = SubscriptionManagementTarget.open(groupKey, "Work", order)!!
        assertNull(target.renameValue("Work", order))
        assertNull(target.renameValue("   ", order))
        assertNull(target.renameValue("Travel", listOf(otherGroup)))
        val renamed = target.renameValue("Travel", order)!!
        val row = VpnProfile(
            id = 4,
            name = "Synthetic server",
            protocol = "v2rayNG",
            serverAddress = "synthetic-server-config",
            username = groupKey,
            password = "existing-refresh-value",
            subName = "Work",
            isActive = true,
            ping = 33L
        )
        val updated = row.renamedSubscriptionGroup(target.groupKey, renamed)!!
        assertEquals(row.copy(subName = "Travel"), updated)
        assertNull(row.renamedSubscriptionGroup(otherGroup, renamed))
        assertNull(row.copy(protocol = "OpenConnect").renamedSubscriptionGroup(groupKey, renamed))
        val reopened = SubscriptionManagementTarget.open(updated.username, updated.subName, order)!!
        assertEquals("Travel", reopened.originalName)
        assertEquals(target.groupKey, reopened.groupKey)
        assertEquals(target.endpoint(listOf(row(groupKey))).verified?.url,
            reopened.endpoint(listOf(row(groupKey).copy(subName = renamed))).verified?.url)
    }

    @Test
    fun `reorder acts on the captured group without changing the selected tab or draft name`() {
        val target = SubscriptionManagementTarget.open(groupKey, "Work", order)!!
        val draft = "Travel"
        val moved = V2rayTabOrderResolver.moveTab(order, target.moveTarget(order, +1)!!, +1)
        assertEquals(listOf(singleLinks, otherGroup, groupKey), moved)
        assertEquals(otherGroup, V2rayTabOrderResolver.resolveEffectiveSelectedTab(otherGroup, moved))
        assertEquals(draft, target.renameValue(draft, moved))
        assertEquals(source, target.endpoint(listOf(row(groupKey))).verified?.url)
        assertNull(target.moveTarget(moved, +1))
    }

    @Test
    fun `cancelling is non-destructive and confirmed deletion keeps its target after reorder`() {
        val target = SubscriptionManagementTarget.open(groupKey, "Work", order)!!
        val moved = order.reversed()
        assertNull(target.deleteTarget(confirmed = false, availableGroupKeys = moved))
        assertEquals(groupKey, target.deleteTarget(confirmed = true, availableGroupKeys = moved))
        assertNull(target.deleteTarget(confirmed = true, availableGroupKeys = listOf(singleLinks, otherGroup)))
    }

    @Test
    fun `buildSaveCommit tracks draft rename and reorder together and blocks invalid saves`() {
        val target = SubscriptionManagementTarget.open(groupKey, "Work", order)!!
        val movedRight = V2rayTabOrderResolver.moveTab(order, groupKey, +1)

        // Unchanged draft cannot save
        assertNull(target.buildSaveCommit("Work", order, order, order))

        // Reorder-only enables save with null name and moved order
        assertEquals(
            SubscriptionEditCommit(newName = null, newTabOrder = movedRight),
            target.buildSaveCommit("Work", movedRight, order, order)
        )

        // Rename-only enables save with new name and null order
        assertEquals(
            SubscriptionEditCommit(newName = "Travel", newTabOrder = null),
            target.buildSaveCommit("Travel", order, order, order)
        )

        // Rename + reorder commits both together
        assertEquals(
            SubscriptionEditCommit(newName = "Travel", newTabOrder = movedRight),
            target.buildSaveCommit("Travel", movedRight, order, order)
        )

        // Round-trip reorder back to original position disables save when name is unchanged
        val movedBack = V2rayTabOrderResolver.moveTab(movedRight, groupKey, -1)
        assertEquals(order, movedBack)
        assertNull(target.buildSaveCommit("Work", movedBack, order, order))

        // Blank name blocks save even when reordered
        assertNull(target.buildSaveCommit("   ", movedRight, order, order))

        // Missing target group blocks save
        assertNull(target.buildSaveCommit("Travel", movedRight, order, listOf(singleLinks, otherGroup)))

        // Mismatched tab set or duplicate entries ignore invalid reorder
        val wrongSet = listOf(singleLinks, groupKey, "sub:https://unknown.example.test")
        assertNull(target.buildSaveCommit("Work", wrongSet, order, order))
        val duplicates = listOf(groupKey, groupKey, otherGroup)
        assertNull(target.buildSaveCommit("Work", duplicates, order, order))
    }

    @Test
    fun `server tab and subscription mutation guards block active and transitioning vpn states`() {
        val allowedStates = setOf(
            ConnectionState.DISCONNECTED,
            ConnectionState.IDLE,
            ConnectionState.CANCELLED,
            ConnectionState.ERROR,
            ConnectionState.FAILED
        )
        for (state in ConnectionState.values()) {
            val expected = state in allowedStates
            assertEquals("canMutateServerOrTab mismatch for $state", expected, canMutateServerOrTab(state))
            assertEquals(
                "canModifySubscriptionGroup mismatch for $state",
                expected,
                canModifySubscriptionGroup(groupKey, state, isSubscriptionUpdating = false)
            )
            assertFalse(
                "Updating subscription must stay locked in $state",
                canModifySubscriptionGroup(groupKey, state, isSubscriptionUpdating = true)
            )
            assertFalse(
                "Non-subscription tab key must never be modifiable in $state",
                canModifySubscriptionGroup(singleLinks, state, isSubscriptionUpdating = false)
            )
        }
        assertTrue(canModifySubscriptionGroup(groupKey, ConnectionState.DISCONNECTED, isSubscriptionUpdating = false))
    }
}
