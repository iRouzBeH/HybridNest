package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.core.vpn.v2ray.XrayConfigGenerator
import dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig
import org.json.JSONObject
import java.util.Locale

object ServerCardDisplay {

    private fun compactTransport(raw: String): String {
        return when (raw.trim().uppercase(Locale.ROOT)) {
            "", "RAW" -> "TCP"
            "HTTPUPGRADE" -> "HTTPUP"
            "SPLITHTTP", "X-HTTP" -> "XHTTP"
            "WEBSOCKET" -> "WS"
            else -> raw.trim().uppercase(Locale.ROOT)
        }
    }

    private fun compactSecurity(raw: String?): String? {
        val cleaned = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return if (cleaned.isEmpty() || cleaned == "NONE") null else cleaned
    }

    private fun compactCustomBadge(badge: String): String {
        val tokens = badge
            .split(" • ", " / ")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { index, token ->
                // Preserve protocol/CUSTOM tokens, compact transport tokens
                if (index >= 2) {
                    when (token.uppercase(Locale.ROOT)) {
                        "HTTPUPGRADE" -> "HTTPUP"
                        "SPLITHTTP", "X-HTTP" -> "XHTTP"
                        "WEBSOCKET" -> "WS"
                        "RAW" -> "TCP"
                        else -> token.uppercase(Locale.ROOT)
                    }
                } else {
                    token
                }
            }
        return if (tokens.isEmpty()) "CUSTOM" else tokens.joinToString(" • ")
    }

    fun formatV2raySubtitle(serverAddress: String): String {
        val trimmed = serverAddress.trim()
        if (trimmed.isEmpty()) return "V2RAY"

        if (XrayConfigGenerator.isCustomXrayJson(trimmed)) {
            return compactCustomBadge(XrayConfigGenerator.extractCustomProtocolBadge(trimmed))
        }
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return "CUSTOM"
        }

        val scheme = trimmed.substringBefore("://", "").lowercase(Locale.ROOT)
        return when (scheme) {
            "vless", "trojan" -> {
                val type = compactTransport(
                    Regex("type=([^&#]+)").find(trimmed)?.groupValues?.get(1) ?: "TCP"
                )
                val sec = compactSecurity(
                    Regex("security=([^&#]+)").find(trimmed)?.groupValues?.get(1)
                )
                listOfNotNull(scheme.uppercase(Locale.ROOT), type, sec).joinToString(" • ")
            }
            "vmess" -> {
                try {
                    val b64 = trimmed.substringAfter("://").substringBefore('#')
                    val decoded = SubscriptionParser.decodeBase64ToUtf8(b64) ?: return "VMESS"
                    val json = JSONObject(decoded)
                    val net = compactTransport(json.optString("net", "TCP"))
                    val tls = compactSecurity(json.optString("tls", ""))
                    listOfNotNull("VMESS", net, tls).joinToString(" • ")
                } catch (_: Exception) {
                    "VMESS"
                }
            }
            "ss" -> "SHADOWSOCKS"
            "wireguard" -> "WIREGUARD"
            else -> if (scheme.isNotBlank()) scheme.uppercase(Locale.ROOT) else "V2RAY"
        }
    }

    /**
     * Formats a WireGuard server address for display in ServerItemCard.
     *
     * Returns "endpointHost:endpointPort" (or "[ipv6Host]:endpointPort") without
     * EVER exposing "wireguard://" or private key / credentials.
     * On parse failure or blank host, safely returns "WireGuard".
     */
    fun formatWireGuardSubtitle(serverAddress: String): String {
        val trimmed = serverAddress.trim()
        if (trimmed.isBlank()) return "WireGuard"

        // First attempt standard parsing via WireGuardConfig
        val parsed = runCatching { WireGuardConfig.parse(trimmed) }.getOrNull()
        if (parsed != null && parsed.endpointHost.isNotBlank()) {
            val host = parsed.endpointHost.trim()
            val port = parsed.endpointPort
            return formatHostPort(host, port)
        }

        // Fallback for partial/URI inputs starting with wireguard://
        if (trimmed.startsWith("wireguard://", ignoreCase = true)) {
            val withoutScheme = trimmed.substring("wireguard://".length)
            val withoutFragment = withoutScheme.substringBefore('#')
            val authority = withoutFragment.substringBefore('?')
            val atIndex = authority.lastIndexOf('@')
            if (atIndex >= 0) {
                val hostPort = authority.substring(atIndex + 1).trim()
                val parsedHp = WireGuardConfig.parseHostAndPort(hostPort)
                if (parsedHp != null && parsedHp.first.isNotBlank()) {
                    return formatHostPort(parsedHp.first, parsedHp.second)
                }
            }
        }

        return "WireGuard"
    }

    private fun formatHostPort(host: String, port: Int): String {
        val cleanHost = host.trim().removePrefix("[").removeSuffix("]").trim()
        if (cleanHost.isBlank() || cleanHost.contains("wireguard://", ignoreCase = true) || cleanHost.contains('@')) {
            return "WireGuard"
        }
        val isIpv6 = cleanHost.contains(':')
        return when {
            isIpv6 && port > 0 -> "[$cleanHost]:$port"
            isIpv6 -> "[$cleanHost]"
            port > 0 -> "$cleanHost:$port"
            else -> cleanHost
        }
    }
}
