package dev.rouzbeh.hybridvpn

import dev.rouzbeh.hybridvpn.feature.dashboard.ServerCardDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ServerCardDisplayTest {

    @Test
    fun `valid wireguard URI formats to host and port without leaking private key or scheme`() {
        val privateKey = "aW52YWxpZF9zZWNyZXRfa2V5X2Zvcl90ZXN0aW5nXzEyMzQ="
        val uri = "wireguard://$privateKey@185.10.20.30:51820?publickey=cHVibGljX2tleV9mb3JfdGVzdGluZ18xMjM0NTY3ODkwMTI=&address=10.0.0.2/32#TestServer"
        val subtitle = ServerCardDisplay.formatWireGuardSubtitle(uri)

        assertEquals("185.10.20.30:51820", subtitle)
        assertFalse(subtitle.contains(privateKey))
        assertFalse(subtitle.contains("wireguard://"))
        assertFalse(subtitle.contains("@"))
    }

    @Test
    fun `valid wireguard URI with domain endpoint formats correctly`() {
        val privateKey = "aW52YWxpZF9zZWNyZXRfa2V5X2Zvcl90ZXN0aW5nXzEyMzQ="
        val uri = "wireguard://$privateKey@wg.example.com:51820?publickey=cHVibGljX2tleV9mb3JfdGVzdGluZ18xMjM0NTY3ODkwMTI=&address=10.0.0.2/32"
        val subtitle = ServerCardDisplay.formatWireGuardSubtitle(uri)

        assertEquals("wg.example.com:51820", subtitle)
        assertFalse(subtitle.contains(privateKey))
        assertFalse(subtitle.contains("wireguard://"))
    }

    @Test
    fun `valid wireguard URI with IPv6 endpoint formats correctly with brackets`() {
        val privateKey = "aW52YWxpZF9zZWNyZXRfa2V5X2Zvcl90ZXN0aW5nXzEyMzQ="
        val uri = "wireguard://$privateKey@[2001:db8::1]:51820?publickey=cHVibGljX2tleV9mb3JfdGVzdGluZ18xMjM0NTY3ODkwMTI=&address=10.0.0.2/32"
        val subtitle = ServerCardDisplay.formatWireGuardSubtitle(uri)

        assertEquals("[2001:db8::1]:51820", subtitle)
        assertFalse(subtitle.contains(privateKey))
        assertFalse(subtitle.contains("wireguard://"))
    }

    @Test
    fun `standard INI WireGuard config string formats without leaking PrivateKey`() {
        val privateKey = "aW52YWxpZF9zZWNyZXRfa2V5X2Zvcl90ZXN0aW5nXzEyMzQ="
        val conf = """
            [Interface]
            PrivateKey = $privateKey
            Address = 10.0.0.2/32

            [Peer]
            PublicKey = cHVibGljX2tleV9mb3JfdGVzdGluZ18xMjM0NTY3ODkwMTI=
            Endpoint = 198.51.100.1:51820
        """.trimIndent()
        val subtitle = ServerCardDisplay.formatWireGuardSubtitle(conf)

        assertEquals("198.51.100.1:51820", subtitle)
        assertFalse(subtitle.contains(privateKey))
        assertFalse(subtitle.contains("PrivateKey"))
    }

    @Test
    fun `malformed wireguard URI without endpoint never leaks private key`() {
        val secretKey = "SECRET_PRIVATE_KEY_XYZ"
        val malformedUri = "wireguard://$secretKey"
        val subtitle = ServerCardDisplay.formatWireGuardSubtitle(malformedUri)

        assertEquals("WireGuard", subtitle)
        assertFalse(subtitle.contains(secretKey))
        assertFalse(subtitle.contains("wireguard://"))
    }

    @Test
    fun `malformed wireguard URI with trailing at sign never leaks private key`() {
        val secretKey = "SECRET_PRIVATE_KEY_XYZ"
        val malformedUri = "wireguard://$secretKey@"
        val subtitle = ServerCardDisplay.formatWireGuardSubtitle(malformedUri)

        assertEquals("WireGuard", subtitle)
        assertFalse(subtitle.contains(secretKey))
        assertFalse(subtitle.contains("@"))
    }

    @Test
    fun `blank or empty input safely returns WireGuard fallback`() {
        assertEquals("WireGuard", ServerCardDisplay.formatWireGuardSubtitle(""))
        assertEquals("WireGuard", ServerCardDisplay.formatWireGuardSubtitle("   "))
    }

    @Test
    fun `formatV2raySubtitle formats CUSTOM Xray JSON and standard share links without leaking secrets`() {
        val customVlessXhttp = """
            {
              "outbounds": [
                {
                  "tag": "proxy",
                  "protocol": "vless",
                  "settings": {"vnext": [{"address": "secret.example.com", "port": 443, "users": [{"id": "secret-uuid"}]}]},
                  "streamSettings": {"network": "xhttp", "security": "reality"}
                }
              ]
            }
        """.trimIndent()
        val customSubtitle = ServerCardDisplay.formatV2raySubtitle(customVlessXhttp)
        assertEquals("CUSTOM • VLESS • XHTTP • REALITY", customSubtitle)
        assertFalse(customSubtitle.contains("secret-uuid"))
        assertFalse(customSubtitle.contains("{"))

        val customSs = """{"outbounds":[{"protocol":"shadowsocks","settings":{"servers":[{"address":"1.2.3.4","port":8388}]}}]}"""
        assertEquals("CUSTOM • SS", ServerCardDisplay.formatV2raySubtitle(customSs))

        assertEquals(
            "VLESS • XHTTP • REALITY",
            ServerCardDisplay.formatV2raySubtitle("vless://uuid@host:443?type=xhttp&security=reality#DE")
        )
        assertEquals(
            "TROJAN • WS • TLS",
            ServerCardDisplay.formatV2raySubtitle("trojan://pass@host:443?type=ws&security=tls#TR")
        )
        val vmessB64 = java.util.Base64.getEncoder().encodeToString(
            """{"ps":"Test","add":"1.2.3.4","port":443,"net":"ws","tls":"tls"}""".toByteArray(Charsets.UTF_8)
        )
        assertEquals("VMESS • WS • TLS", ServerCardDisplay.formatV2raySubtitle("vmess://$vmessB64"))
        assertEquals("SHADOWSOCKS", ServerCardDisplay.formatV2raySubtitle("ss://abc@1.2.3.4:8388#SS"))
    }

    @Test
    fun `formatV2raySubtitle compacts verbose transports and omits NONE security`() {
        assertEquals(
            "VLESS • HTTPUP • TLS",
            ServerCardDisplay.formatV2raySubtitle("vless://uuid@host:443?type=httpupgrade&security=tls#NL")
        )
        assertEquals(
            "TROJAN • HTTPUP",
            ServerCardDisplay.formatV2raySubtitle("trojan://pass@host:443?type=httpupgrade&security=none#TR")
        )
        assertEquals(
            "VLESS • XHTTP • REALITY",
            ServerCardDisplay.formatV2raySubtitle("vless://uuid@host:443?type=splithttp&security=reality#DE")
        )
        assertEquals(
            "VLESS • WS • TLS",
            ServerCardDisplay.formatV2raySubtitle("vless://uuid@host:443?type=websocket&security=tls#US")
        )
        val vmessHttpUpB64 = java.util.Base64.getEncoder().encodeToString(
            """{"ps":"Test","add":"1.2.3.4","port":443,"net":"httpupgrade","tls":"none"}""".toByteArray(Charsets.UTF_8)
        )
        assertEquals("VMESS • HTTPUP", ServerCardDisplay.formatV2raySubtitle("vmess://$vmessHttpUpB64"))

        val customHttpUp = """
            {
              "outbounds": [
                {
                  "tag": "proxy",
                  "protocol": "vless",
                  "settings": {"vnext": [{"address": "example.com", "port": 443, "users": [{"id": "uuid"}]}]},
                  "streamSettings": {"network": "httpupgrade", "security": "tls"}
                }
              ]
            }
        """.trimIndent()
        assertEquals("CUSTOM • VLESS • HTTPUP • TLS", ServerCardDisplay.formatV2raySubtitle(customHttpUp))
    }
}
