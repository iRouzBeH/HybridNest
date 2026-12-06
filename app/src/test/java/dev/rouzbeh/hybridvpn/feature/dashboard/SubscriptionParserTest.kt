package dev.rouzbeh.hybridvpn.feature.dashboard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SubscriptionParserTest {

    @Test
    fun `parseUserinfoHeader parses upload download total and expire`() {
        val meta = SubscriptionParser.parseUserinfoHeader(
            "upload=102400; download=234905; total=21474836480; expire=1798848000"
        )
        assertNotNull(meta)
        meta!!
        assertEquals(102400L, meta.uploadBytes)
        assertEquals(234905L, meta.downloadBytes)
        assertEquals(337305L, meta.usedBytes)
        assertEquals(21474836480L, meta.totalBytes)
        assertEquals(1798848000L, meta.expireEpochSec)
        assertTrue(meta.hasTrafficOrExpiry())
    }

    @Test
    fun `parseUserinfoHeader handles case insensitivity, decimals, zero unlimited, and expired`() {
        val meta = SubscriptionParser.parseUserinfoHeader(
            "UPLOAD=0; Download=1.5e6; TOTAL=0; Expire=0"
        )
        assertNotNull(meta)
        meta!!
        assertEquals(0L, meta.uploadBytes)
        assertEquals(1_500_000L, meta.downloadBytes)
        assertEquals(0L, meta.totalBytes)
        assertEquals(0L, meta.expireEpochSec)

        assertNull(SubscriptionParser.parseUserinfoHeader(null))
        assertNull(SubscriptionParser.parseUserinfoHeader("   "))
        assertNull(SubscriptionParser.parseUserinfoHeader("foo=bar; upload=-5"))
    }

    @Test
    fun `parseProfileTitleHeader supports base64 standard, base64 url-safe, plain UTF-8, and blank`() {
        val rawTitle = "ECO-6293392523-86161"
        val b64Std = Base64.getEncoder().encodeToString(rawTitle.toByteArray(Charsets.UTF_8))
        assertEquals(rawTitle, SubscriptionParser.parseProfileTitleHeader("base64:$b64Std"))
        assertEquals(rawTitle, SubscriptionParser.parseProfileTitleHeader("BASE64: $b64Std"))

        val utf8Title = "سرور ویژه 🚀"
        val b64Url = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(utf8Title.toByteArray(Charsets.UTF_8))
        assertEquals(utf8Title, SubscriptionParser.parseProfileTitleHeader("base64:$b64Url"))

        assertEquals("VIP Plan", SubscriptionParser.parseProfileTitleHeader("  VIP Plan  "))
        assertNull(SubscriptionParser.parseProfileTitleHeader(""))
        assertNull(SubscriptionParser.parseProfileTitleHeader("   "))
        assertNull(SubscriptionParser.parseProfileTitleHeader("base64:   "))
    }

    @Test
    fun `parseHeaders extracts case-insensitive Subscription-Userinfo and Profile-Title`() {
        val b64Title = Base64.getEncoder().encodeToString("ECO-6293392523-86161".toByteArray(Charsets.UTF_8))
        val headers: Map<String?, List<String>> = mapOf(
            null to listOf("HTTP/1.1 200 OK"),
            "subscription-userinfo" to listOf("upload=100; download=337205; total=21474836480; expire=1798848000"),
            "PROFILE-TITLE" to listOf("base64:$b64Title")
        )
        val parsed = SubscriptionParser.parseHeaders(headers, nowMs = 123456L)
        assertNotNull(parsed)
        parsed!!
        assertEquals("ECO-6293392523-86161", parsed.profileTitle)
        assertEquals(337305L, parsed.usedBytes)
        assertEquals(21474836480L, parsed.totalBytes)
        assertEquals(1798848000L, parsed.expireEpochSec)
        assertEquals(123456L, parsed.updatedAtMs)
    }

    @Test
    fun `SubscriptionHeaderMeta JSON round-trip preserves null vs zero`() {
        val original = SubscriptionHeaderMeta(
            uploadBytes = 0L,
            downloadBytes = null,
            totalBytes = 0L,
            expireEpochSec = 1798848000L,
            profileTitle = "MySub",
            updatedAtMs = 9999L
        )
        val json = original.toJson()
        val restored = SubscriptionHeaderMeta.fromJson(json)
        assertEquals(original, restored)
    }

    @Test
    fun `parseBody parses raw Xray JSON array as CUSTOM items with remarks`() {
        val cfg1 = JSONObject().apply {
            put("remarks", "🇬🇧🇮🇷 London | Crown")
            put("outbounds", JSONArray().put(JSONObject().put("protocol", "vless").put("tag", "proxy")))
        }
        val cfg2 = JSONObject().apply {
            put("ps", "🍀 20.0 GB • 📅 31")
            put("outbounds", JSONArray().put(JSONObject().put("protocol", "shadowsocks").put("tag", "proxy")))
        }
        val cfg3 = JSONObject().apply {
            put("outbounds", JSONArray().put(JSONObject().put("protocol", "trojan").put("tag", "proxy")))
        }
        val rawArray = JSONArray().apply { put(cfg1); put(cfg2); put(cfg3) }.toString(2)

        val items = SubscriptionParser.parseBody(rawArray)
        assertEquals(3, items.size)
        assertTrue(items.all { it.isCustomJson })
        assertEquals("🇬🇧🇮🇷 London | Crown", items[0].name)
        assertEquals("🍀 20.0 GB • 📅 31", items[1].name)
        assertEquals("Custom Config #3", items[2].name)
        assertFalse(items[0].serverAddress.contains("\n"))
        assertTrue(JSONObject(items[0].serverAddress).has("outbounds"))
    }

    @Test
    fun `parseBody parses single Xray JSON object and Base64-encoded JSON array`() {
        val singleObj = JSONObject().apply {
            put("remark", "🇫🇮🇮🇷 Helsinki | Polar Bear")
            put("outbounds", JSONArray().put(JSONObject().put("protocol", "vless").put("tag", "proxy")))
        }
        val singleItems = SubscriptionParser.parseBody(singleObj.toString())
        assertEquals(1, singleItems.size)
        assertTrue(singleItems[0].isCustomJson)
        assertEquals("🇫🇮🇮🇷 Helsinki | Polar Bear", singleItems[0].name)

        val arr = JSONArray().put(singleObj).toString()
        val b64Arr = Base64.getEncoder().encodeToString(arr.toByteArray(Charsets.UTF_8))
        val b64Items = SubscriptionParser.parseBody(b64Arr)
        assertEquals(1, b64Items.size)
        assertTrue(b64Items[0].isCustomJson)
        assertEquals("🇫🇮🇮🇷 Helsinki | Polar Bear", b64Items[0].name)

        val invalidJson = """{"hello": "world"}"""
        assertTrue(SubscriptionParser.parseBody(invalidJson).isEmpty())
    }

    @Test
    fun `parseBody parses Base64 and raw URI lists including ss and wireguard`() {
        val vmessPayload = Base64.getEncoder().encodeToString(
            """{"v":"2","ps":"VMess Node","add":"1.2.3.4","port":443,"id":"uuid"}""".toByteArray(Charsets.UTF_8)
        )
        val rawList = listOf(
            "vless://uuid@example.com:443?type=xhttp&security=reality#DE%20Node",
            "vmess://$vmessPayload",
            "trojan://pass@example.com:443#Trojan%20One",
            "ss://YWVzLTI1Ni1nY206cGFzcw==@example.com:8388#SS%20Node",
            "wireguard://priv@198.51.100.1:51820?publickey=pub#WG%20Node",
            "v2ray://uuid@example.com:443#Legacy"
        ).joinToString("\n")

        val b64List = Base64.getEncoder().encodeToString(rawList.toByteArray(Charsets.UTF_8))
        for (input in listOf(rawList, b64List)) {
            val items = SubscriptionParser.parseBody(input)
            assertEquals(6, items.size)
            assertTrue(items.none { it.isCustomJson })
            assertEquals("DE Node", items[0].name)
            assertEquals("VMess Node", items[1].name)
            assertEquals("Trojan One", items[2].name)
            assertEquals("SS Node", items[3].name)
            assertEquals("WG Node", items[4].name)
            assertEquals("Legacy", items[5].name)
        }
    }
}
