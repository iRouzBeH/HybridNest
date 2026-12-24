package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import org.junit.Assert.*
import org.junit.Test

class SubscriptionEndpointTest {
    private val source = "HTTPS://example.test/a%2Fb?sig=a%2BB&sig=c%2fd"
    private val other = "https://other.example.test/path"
    private val key = "sub:$source"
    private val legacy = "sub:old-group"

    private fun row(password: String, group: String = key, address: String = "node") =
        VpnProfile(name = "Server", protocol = "v2rayNG", username = group, password = password, serverAddress = address)

    @Test
    fun matchingAndMissingFieldsShareExactDisplayCopyRefreshAndMetadataValue() {
        val rows = listOf(row(source.replace("HTTPS", "https")), row(""))
        val target = SubscriptionManagementTarget.open(key, "Name", listOf(key))!!
        assertEquals(source, target.endpoint(rows).verified?.url)
        val refresh = resolveSubscriptionEndpoint(key, rows).verified!!
        assertEquals(source, refresh.url)
        assertEquals(source, refresh.metadataKey)
    }

    @Test
    fun legacyRequiresCorroborationWithinTheGroup() {
        assertEquals(other, resolveSubscriptionEndpoint(legacy, listOf(row(other, legacy), row(other, legacy))).verified?.url)
        assertEquals(other, resolveSubscriptionEndpoint(legacy, listOf(row(other, legacy, other))).verified?.url)
        assertNull(resolveSubscriptionEndpoint(legacy, listOf(row(other, legacy))).verified)
        assertNull(resolveSubscriptionEndpoint(legacy, listOf(row(other, legacy), row("", legacy))).verified)
    }

    @Test
    fun conflictsBlockAllConsumersRegardlessOfRowOrder() {
        val conflict = listOf(row(source), row(other), row(""))
        assertTrue(resolveSubscriptionEndpoint(key, listOf(row(other))) is SubscriptionEndpoint.Conflict)
        assertTrue(resolveSubscriptionEndpoint(key, conflict) is SubscriptionEndpoint.Conflict)
        assertTrue(resolveSubscriptionEndpoint(key, conflict.reversed()) is SubscriptionEndpoint.Conflict)
        assertTrue(resolveSubscriptionEndpoint(legacy, listOf(row(source, legacy), row(other, legacy))) is SubscriptionEndpoint.Conflict)
    }

    @Test
    fun rejectsMalformedUnsupportedAndCredentialBearingLinks() {
        listOf("https://", "ftp://example.test/a", "https://host_name.test", "https://example.test:65536",
            "https://user:pass@example.test", "https://example.test/%zz").forEach { input ->
            assertNull(validSubscriptionUrl(input))
            assertNull(resolveSubscriptionEndpoint("sub:$input", listOf(row(other, "sub:$input"))).verified)
        }
        assertTrue(resolveSubscriptionEndpoint(key, listOf(row("unrelated credential"))) is SubscriptionEndpoint.Conflict)
    }

    @Test
    fun unrelatedCredentialsAreIgnoredAndPreserved() {
        val unrelated = row("unrelated credential").copy(protocol = "OpenConnect")
        val unrelatedGroup = row(other, "sub:elsewhere")
        assertNull(resolveSubscriptionEndpoint(key, listOf(unrelated, unrelatedGroup)).verified)
        assertEquals(source, resolveSubscriptionEndpoint(key, listOf(row(""), unrelated, unrelatedGroup)).verified?.url)
        assertEquals("unrelated credential", unrelated.password)
    }

    @Test
    fun backupOnlyPartitionsSubscriptionRowsAndDeduplicatesWithinTheSameGroup() {
        val seen = mutableSetOf<BackupProfileIdentity>()
        fun add(protocol: String, username: String) = seen.add(backupProfileIdentity(protocol, "node", "Server", username))
        assertTrue(add("v2rayNG", key))
        assertTrue(add("v2rayNG", legacy))
        assertTrue(add("v2rayNG", "single"))
        assertFalse(add("v2rayNG", key))
        assertFalse(add("v2rayNG", legacy))
        assertFalse(add("v2rayNG", ""))
        listOf("OpenConnect", "WireGuard").forEach { protocol ->
            assertTrue(add(protocol, "first"))
            assertFalse(add(protocol, key))
        }
    }
}
