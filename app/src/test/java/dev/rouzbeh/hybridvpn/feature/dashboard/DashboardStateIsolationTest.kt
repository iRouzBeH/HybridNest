package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardStateIsolationTest {

    @Test
    fun `resolveFilteredProfiles filters by protocol and sorts only explicitly sorted v2ray tabs`() {
        val profiles = listOf(
            VpnProfile(id = 1, name = "OC 1", protocol = "OpenConnect", serverAddress = "oc.example.com"),
            VpnProfile(id = 2, name = "WG 1", protocol = "WireGuard", serverAddress = "wireguard://k@1.1.1.1:51820"),
            VpnProfile(id = 3, name = "Single Slow", protocol = "v2rayNG", serverAddress = "vless://a", username = "single", ping = 240L),
            VpnProfile(id = 4, name = "Single Failed", protocol = "v2rayNG", serverAddress = "vless://b", username = "single", ping = -1L),
            VpnProfile(id = 5, name = "Single Fast", protocol = "v2rayNG", serverAddress = "vless://c", username = "single", ping = 45L),
            VpnProfile(id = 6, name = "Single Untested", protocol = "v2rayNG", serverAddress = "vless://d", username = "single", ping = 0L),
            VpnProfile(id = 7, name = "Sub B", protocol = "v2rayNG", serverAddress = "vless://e", username = "sub:https://ex/1", ping = 180L),
            VpnProfile(id = 8, name = "Sub A", protocol = "v2rayNG", serverAddress = "vless://f", username = "sub:https://ex/1", ping = 60L)
        )

        val ocOnly = resolveFilteredProfiles(profiles, "OpenConnect", emptySet())
        assertEquals(listOf(1), ocOnly.map { it.id })

        val wgOnly = resolveFilteredProfiles(profiles, "WireGuard", emptySet())
        assertEquals(listOf(2), wgOnly.map { it.id })

        // Sort only SingleLinks; subscription group keeps original insertion order
        val v2SortedSingle = resolveFilteredProfiles(profiles, "v2rayNG", setOf("SingleLinks"))
        val singleIds = v2SortedSingle.filter { !it.username.startsWith("sub:") }.map { it.id }
        val subIds = v2SortedSingle.filter { it.username.startsWith("sub:") }.map { it.id }
        assertEquals(listOf(5, 3, 4, 6), singleIds)
        assertEquals(listOf(7, 8), subIds)

        // Sort subscription group too
        val v2SortedSub = resolveFilteredProfiles(profiles, "v2rayNG", setOf("sub:https://ex/1"))
        val subSortedIds = v2SortedSub.filter { it.username.startsWith("sub:") }.map { it.id }
        assertEquals(listOf(8, 7), subSortedIds)
    }

    @Test
    fun `resolveFilteredProfiles handles empty profile list safely`() {
        assertTrue(resolveFilteredProfiles(emptyList(), "v2rayNG", setOf("SingleLinks")).isEmpty())
        assertTrue(resolveFilteredProfiles(emptyList(), "OpenConnect", emptySet()).isEmpty())
    }

    @Test
    fun `EmojiFilter preserves Persian English digits and punctuation while stripping emoji`() {
        val raw = "کاربر_123 🚀 test-user@host.ir 🇮🇷"
        val stripped = EmojiFilter.strip(raw)
        assertEquals("کاربر_123  test-user@host.ir ", stripped)
    }
}
