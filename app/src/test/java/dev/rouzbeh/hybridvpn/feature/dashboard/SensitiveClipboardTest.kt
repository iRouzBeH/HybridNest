package dev.rouzbeh.hybridvpn.feature.dashboard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveClipboardTest {
    @Test
    fun sensitiveClipboardExtraMatchesAndroidDocumentedConstant() {
        assertEquals("android.content.extra.IS_SENSITIVE", SENSITIVE_CLIP_KEY)
    }

    @Test
    fun syntheticBackupSerializationPreservesSchemaAndFields() {
        val root = JSONObject().apply {
            put("app", "HybridNest")
            put("version", 1)
            put("exportedAt", 1_700_000_000_000L)
            put(
                "profiles",
                JSONArray().put(
                    JSONObject().apply {
                        put("name", "Synthetic Node")
                        put("protocol", "WireGuard")
                        put("serverAddress", "wireguard://synthetic-key@198.51.100.2:51820?publickey=pub")
                        put("username", "single")
                        put("password", "")
                        put("countryCode", "un")
                        put("subName", "")
                    }
                )
            )
        }
        val parsed = JSONObject(root.toString())
        assertEquals("HybridNest", parsed.getString("app"))
        assertEquals(1, parsed.getInt("version"))
        val profile = parsed.getJSONArray("profiles").getJSONObject(0)
        assertEquals("Synthetic Node", profile.getString("name"))
        assertEquals("WireGuard", profile.getString("protocol"))
        assertTrue(profile.getString("serverAddress").startsWith("wireguard://"))
    }
}
