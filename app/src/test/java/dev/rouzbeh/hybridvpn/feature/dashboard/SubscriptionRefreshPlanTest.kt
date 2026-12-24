package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionRefreshPlanTest {
    private val saved = VpnProfile(
        id = 1,
        name = "original",
        protocol = "v2rayNG",
        serverAddress = "synthetic:A",
        username = "sub:fixture",
        password = "fixture",
        isActive = true,
        ping = 70
    )

    @Test
    fun renameAndPingAreCompatibleWhileDeletionAndNewGenerationsAreFenced() {
        assertTrue(sameRefreshTargets(listOf(saved), listOf(saved.copy(ping = 98, subName = "renamed"))))
        assertFalse(sameRefreshTargets(listOf(saved), emptyList()))
        assertFalse(sameRefreshTargets(listOf(saved), listOf(saved.copy(id = 9))))
        assertFalse(sameRefreshTargets(listOf(saved), listOf(saved.copy(password = "another fixture"))))
        assertFalse(sameRefreshTargets(listOf(saved), listOf(saved.copy(serverAddress = "synthetic:B"))))
        assertFalse(sameRefreshTargets(listOf(saved), listOf(saved.copy(username = "sub:another"))))
    }

    @Test
    fun preservesMatchingSelectionAndUsesLatestGroupName() {
        val fresh = planSubscriptionRefresh(
            listOf(
                saved,
                saved.copy(id = 2, serverAddress = "synthetic:B", isActive = false),
                saved.copy(id = 3, serverAddress = "synthetic:D", isActive = false, ping = -1L)
            ),
            listOf(
                ParsedSubscriptionItem("updated", "synthetic:A", false),
                ParsedSubscriptionItem("updatedFailed", "synthetic:D", false),
                ParsedSubscriptionItem("new", "synthetic:C", false)
            ),
            "fixture",
            "renamed"
        )
        assertEquals(listOf(2), fresh.removed.map { it.id })
        assertEquals(listOf(1, 3), fresh.retained.map { it.id })
        assertEquals(0L, fresh.retained[0].ping)
        assertEquals(0L, fresh.retained[1].ping)
        assertTrue(fresh.retained[0].isActive)
        assertFalse(fresh.retained[1].isActive)
        assertEquals("renamed", fresh.retained[0].subName)
        assertEquals("sub:fixture", fresh.added.single().username)
        assertFalse(fresh.added.single().isActive)
    }

    @Test
    fun keepsEquivalentServerIsolatedByGroupAndReplacesRemovedSelection() {
        val otherGroupRow = saved.copy(id = 99, username = "sub:other", password = "other", isActive = false)
        val plan = planSubscriptionRefresh(
            listOf(saved),
            listOf(ParsedSubscriptionItem("replacement", "synthetic:New", false)),
            "fixture",
            "GroupA"
        )
        assertEquals(listOf(1), plan.removed.map { it.id })
        assertEquals("sub:fixture", plan.added.single().username)
        assertEquals("sub:other", otherGroupRow.username)
        val replacement = compatibleSubscriptionSelection(saved, plan.retained + plan.added)
            ?: (plan.retained + plan.added).first()
        assertEquals("replacement", replacement.name)
        assertNull(compatibleSubscriptionSelection(saved.copy(serverAddress = "synthetic:none", name = "none"), plan.added))
    }

    @Test
    fun emptyOrInvalidCandidateCannotProduceADeletionPlan() {
        assertThrows(IllegalArgumentException::class.java) {
            planSubscriptionRefresh(listOf(saved), emptyList(), "fixture", "")
        }
        assertThrows(IllegalArgumentException::class.java) {
            planSubscriptionRefresh(listOf(saved), listOf(ParsedSubscriptionItem("invalid", "", false)), "fixture", "")
        }
    }

    @Test
    fun malformedOrUnsupportedOnlyResponsesCannotReplaceAnExistingGroup() {
        val good = "vless://00000000-0000-0000-0000-000000000001@fixture.invalid:443"
        assertTrue(SubscriptionParser.validatedRefreshItems("", "Fixture").isEmpty())
        assertTrue(SubscriptionParser.validatedRefreshItems("vless://", "Fixture").isEmpty())
        assertTrue(SubscriptionParser.validatedRefreshItems("ss://unsupported", "Fixture").isEmpty())
        assertTrue(SubscriptionParser.validatedRefreshItems("$good\ntrojan://missing-host", "Fixture").isEmpty())
        assertEquals(2, SubscriptionParser.validatedRefreshItems("$good\nss://unsupported", "Fixture").size)
    }

    @Test
    fun plansLargeRefreshWithStableIdsAndUniqueConsumptionOfRows() {
        val current = (1..10_000).map { saved.copy(id = it, serverAddress = "synthetic:$it", isActive = it == 1) }
        val candidates = (5_001..15_000).map { ParsedSubscriptionItem("fixture $it", "synthetic:$it", false) }
        val result = planSubscriptionRefresh(current, candidates, "fixture", "")
        assertEquals((1..5_000).toList(), result.removed.map { it.id })
        assertEquals((5_001..10_000).toList(), result.retained.map { it.id })
        assertEquals(5_000, result.added.size)
    }
}
