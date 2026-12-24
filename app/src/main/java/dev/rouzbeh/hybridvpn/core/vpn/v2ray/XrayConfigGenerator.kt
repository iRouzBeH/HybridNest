package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import android.util.Base64
import dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import dev.rouzbeh.hybridvpn.data.repository.SettingsValidator
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.Locale

object XrayConfigGenerator {

    const val SOCKS_PORT = 10808
    const val HTTP_PORT = 10809
    const val DEFAULT_TUN_MTU = 1400
    private const val DEFAULT_TUN_NAME = "xray0"

    private val UTILITY_PROTOCOLS = setOf("freedom", "blackhole", "dns", "loopback")

    fun isWireGuardProfile(profile: VpnProfile): Boolean {
        val address = profile.serverAddress.trim()
        return WireGuardConfig.isWireGuardConfig(address) ||
            profile.protocol.equals("wireguard", ignoreCase = true)
    }

    fun resolveEffectiveTunMtu(profile: VpnProfile): Int {
        if (!isWireGuardProfile(profile)) return DEFAULT_TUN_MTU
        if (V2raySettings.WG_MTU_OVERRIDE in 1280..1500) {
            return V2raySettings.WG_MTU_OVERRIDE
        }
        val profileMtu = runCatching {
            WireGuardConfig.parse(profile.serverAddress.trim()).mtu
        }.getOrDefault(DEFAULT_TUN_MTU)
        return profileMtu.coerceIn(1280, 1500)
    }

    private fun buildDefaultSessionPolicy(): JSONObject = JSONObject().apply {
        put("levels", JSONObject().apply {
            put("8", JSONObject().apply {
                put("handshake", 4)
                put("connIdle", 120)
                put("uplinkOnly", 2)
                put("downlinkOnly", 5)
                put("bufferSize", 128)
            })
        })
    }

    fun isCustomXrayJson(link: String): Boolean {
        val trimmed = link.trim()
        if (!trimmed.startsWith("{")) return false
        return try {
            val obj = JSONObject(trimmed)
            val outbounds = obj.optJSONArray("outbounds")
            outbounds != null && outbounds.length() > 0
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Config for a REAL VPN session only. The ping/delay-test path must use
     * [generatePingConfig] instead — mirroring upstream v2rayNG, which builds a
     * separate trimmed config for speed tests (its postProcessForSpeedtest
     * clears inbounds, routing rules, dns and mux). Feeding this full session
     * config to Libv2ray.measureOutboundDelay routes the core's own DNS lookups
     * back through the proxy under test, which broke ping entirely.
     */
    fun generateConfig(profile: VpnProfile): String {
        if (isCustomXrayJson(profile.serverAddress)) {
            return generateCustomSessionConfig(profile.serverAddress)
        }
        val isWireGuard = isWireGuardProfile(profile)
        val effectiveTunMtu = resolveEffectiveTunMtu(profile)
        val root = JSONObject()

        root.put("log", JSONObject().apply { put("loglevel", "warning") })
        root.put("policy", buildDefaultSessionPolicy())

        if (V2raySettings.SESSION_DNS_MODULE) {
            putSessionDns(root, isWireGuard = isWireGuard)
        } else {
            // Pre-dns-fix behaviour: flat system DNS, used until dns-step-3.
            root.put("dns", JSONObject().apply {
                put("servers", JSONArray().apply { put("8.8.8.8"); put("1.1.1.1") })
                put("queryStrategy", "UseIPv4")
                put("disableCache", false)
            })
        }

        root.put("inbounds", buildStandardSessionInbounds(effectiveTunMtu = effectiveTunMtu))

        val outbounds = JSONArray()
        outbounds.put(buildProxyOutbound(profile, forSession = true).apply { put("tag", "proxy") })
        outbounds.put(JSONObject().apply {
            put("tag", "direct"); put("protocol", "freedom")
            put("settings", JSONObject().put("domainStrategy", "UseIP"))
        })
        outbounds.put(JSONObject().apply {
            put("tag", "block"); put("protocol", "blackhole")
            put("settings", JSONObject())
        })
        outbounds.put(JSONObject().apply {
            put("tag", "dns-out"); put("protocol", "dns")
            put("settings", JSONObject().apply {
                put("nonIPQuery", "drop")
                put("blockTypes", JSONArray().apply {
                    put(28) // AAAA (TUN is IPv4-only)
                    put(65) // HTTPS / SVCB
                })
            })
        })
        root.put("outbounds", outbounds)

        root.put("routing", JSONObject().apply {
            put("domainStrategy", "AsIs")
            put("rules", JSONArray().apply {
                if (V2raySettings.SESSION_DNS_MODULE) {
                    putSessionDnsRoutingRules(this)
                }
                put(JSONObject().apply {
                    put("type", "field"); put("port", "53")
                    put("network", "udp,tcp")
                    put("inboundTag", JSONArray().apply { put("tun-in") })
                    put("outboundTag", "dns-out")
                })
                val bypassedRules = V2raySettings.BYPASSED_DOMAINS.mapNotNull { toXrayDomainRule(it) }
                if (bypassedRules.isNotEmpty()) {
                    put(JSONObject().apply {
                        put("type", "field")
                        put("domain", JSONArray(bypassedRules))
                        put("outboundTag", "direct")
                    })
                }
                if (V2raySettings.BYPASS_LAN || V2raySettings.ALLOW_LAN_HOTSPOT) {
                    put(JSONObject().apply {
                        put("type", "field")
                        put("ip", JSONArray().apply { put("geoip:private") })
                        put("outboundTag", "direct")
                    })
                }
                put(JSONObject().apply {
                    put("type", "field")
                    put("ip", JSONArray().apply {
                        put("10.0.0.0/8"); put("172.16.0.0/12")
                        put("192.168.0.0/16"); put("127.0.0.0/8")
                        put("169.254.0.0/16")
                    })
                    put("outboundTag", "direct")
                })
                if (!isWireGuard && V2raySettings.MUX_XUDP_QUIC.equals("reject", ignoreCase = true)) {
                    put(JSONObject().apply {
                        put("type", "field")
                        put("inboundTag", JSONArray().apply {
                            put("tun-in")
                            put("socks-in")
                            put("http-in")
                        })
                        put("network", "udp")
                        put("port", "443")
                        put("outboundTag", "block")
                    })
                }
                put(org.json.JSONObject().apply {
                    put("type", "field")
                    put("inboundTag", org.json.JSONArray().apply {
                        put("tun-in")
                        put("socks-in")
                        put("http-in")
                    })
                    put("outboundTag", "proxy")
                })
            })
        })

        return root.toString()
    }

    private fun buildStandardSessionInbounds(effectiveTunMtu: Int = DEFAULT_TUN_MTU): JSONArray {
        val inbounds = JSONArray()

        // FIRST inbound: consumes raw IP packets from the Android tunFd
        inbounds.put(JSONObject().apply {
            put("tag", "tun-in")
            put("protocol", "tun")
            put("settings", JSONObject().apply {
                // Explicit TUN name avoids Xray-core's GetAvailableTunName() -> net.Interfaces()
                // fallback, which fails on Android with netlinkrib permission denied during JSON parse.
                // AndroidTun uses the externally supplied tunFd rather than creating an OS interface.
                put("name", DEFAULT_TUN_NAME)
                put("mtu", effectiveTunMtu)
                put("userLevel", 8)
            })
            put("sniffing", JSONObject().apply {
                put("enabled", V2raySettings.SNIFFING_ENABLED)
                put("destOverride", JSONArray().apply { put("http"); put("tls"); put("quic") })
                put("routeOnly", false)
            })
        })

        val listenAddress = if (V2raySettings.ALLOW_LAN_HOTSPOT) "0.0.0.0" else "127.0.0.1"

        inbounds.put(JSONObject().apply {
            put("tag", "socks-in")
            put("protocol", "socks")
            put("listen", listenAddress)
            put("port", SOCKS_PORT)
            put("settings", JSONObject().apply {
                put("auth", "noauth")
                put("udp", true)
                put("userLevel", 8)
            })
            put("sniffing", JSONObject().apply {
                put("enabled", V2raySettings.SNIFFING_ENABLED)
                put("destOverride", JSONArray().apply { put("http"); put("tls"); put("quic") })
                put("routeOnly", false)
            })
        })

        inbounds.put(JSONObject().apply {
            put("tag", "http-in")
            put("protocol", "http")
            put("listen", listenAddress)
            put("port", HTTP_PORT)
            put("settings", JSONObject().apply {
                put("allowTransparent", false)
                put("userLevel", 8)
            })
        })

        return inbounds
    }

    private fun generateCustomSessionConfig(rawJson: String): String {
        val root = JSONObject(rawJson.trim())
        requireSupportedTls(root)
        root.remove("api")
        root.remove("stats")
        root.remove("metrics")
        root.remove("remarks")
        root.remove("remark")
        root.remove("ps")

        val logObj = root.optJSONObject("log")
        if (logObj == null) {
            root.put("log", JSONObject().apply { put("loglevel", "warning") })
        } else {
            val level = logObj.optString("loglevel", "").trim().lowercase(Locale.ROOT)
            if (level.isEmpty() || level == "debug" || level == "info") {
                logObj.put("loglevel", "warning")
            }
        }

        if (!root.has("policy") || root.optJSONObject("policy") == null) {
            root.put("policy", buildDefaultSessionPolicy())
        }

        root.put("inbounds", buildStandardSessionInbounds())

        val outbounds = root.optJSONArray("outbounds") ?: JSONArray().also { root.put("outbounds", it) }
        val existingTags = HashSet<String>()
        for (i in 0 until outbounds.length()) {
            val tag = outbounds.optJSONObject(i)?.optString("tag", "")?.trim()
            if (!tag.isNullOrEmpty()) existingTags.add(tag)
        }
        if ("direct" !in existingTags) {
            outbounds.put(JSONObject().apply {
                put("tag", "direct")
                put("protocol", "freedom")
                put("settings", JSONObject().put("domainStrategy", "UseIP"))
            })
        }
        if ("block" !in existingTags) {
            outbounds.put(JSONObject().apply {
                put("tag", "block")
                put("protocol", "blackhole")
                put("settings", JSONObject())
            })
        }
        if ("dns-out" !in existingTags) {
            outbounds.put(JSONObject().apply {
                put("tag", "dns-out")
                put("protocol", "dns")
                put("settings", JSONObject().apply {
                    put("nonIPQuery", "drop")
                    put("blockTypes", JSONArray().apply {
                        put(28)
                        put(65)
                    })
                })
            })
        }

        var injectedSessionDns = false
        if (!root.has("dns") || root.optJSONObject("dns") == null) {
            if (V2raySettings.SESSION_DNS_MODULE) {
                putSessionDns(root)
                injectedSessionDns = true
            } else {
                root.put("dns", JSONObject().apply {
                    put("servers", JSONArray().apply { put("8.8.8.8"); put("1.1.1.1") })
                    put("queryStrategy", "UseIPv4")
                    put("disableCache", false)
                })
            }
        }

        val routing = root.optJSONObject("routing") ?: JSONObject().apply {
            put("domainStrategy", "AsIs")
        }.also { root.put("routing", it) }
        val existingRules = routing.optJSONArray("rules") ?: JSONArray().also { routing.put("rules", it) }

        var hasDnsOutRule = false
        for (i in 0 until existingRules.length()) {
            val rule = existingRules.optJSONObject(i) ?: continue
            if (rule.optString("outboundTag") == "dns-out") {
                hasDnsOutRule = true
                break
            }
        }

        val prefixRules = JSONArray()
        if (injectedSessionDns) {
            val primaryOutbound = findPrimaryProxyOutbound(root)
            val primaryTag = primaryOutbound?.optString("tag", "")?.trim()?.takeIf { it.isNotEmpty() }
                ?: "proxy".also { primaryOutbound?.put("tag", it) }
            prefixRules.put(JSONObject().apply {
                put("type", "field")
                put("inboundTag", JSONArray().apply { put(V2raySettings.TAG_DOMESTIC_DNS) })
                put("outboundTag", "direct")
            })
            prefixRules.put(JSONObject().apply {
                put("type", "field")
                put("inboundTag", JSONArray().apply { put(V2raySettings.TAG_DNS) })
                put("outboundTag", primaryTag)
            })
        }
        if (!hasDnsOutRule) {
            prefixRules.put(JSONObject().apply {
                put("type", "field")
                put("port", "53")
                put("network", "udp,tcp")
                put("inboundTag", JSONArray().apply { put("tun-in") })
                put("outboundTag", "dns-out")
            })
        }

        if (prefixRules.length() > 0) {
            val merged = JSONArray()
            for (i in 0 until prefixRules.length()) merged.put(prefixRules.get(i))
            for (i in 0 until existingRules.length()) merged.put(existingRules.get(i))
            routing.put("rules", merged)
        }

        return root.toString()
    }

    /**
     * Converts a domain bypass string (e.g. ".ir", "shaparak.ir", "https://example.com/test", "domain:foo")
     * into a valid Xray domain rule ("domain:ir", "domain:shaparak.ir", etc.).
     */
    fun toXrayDomainRule(rawEntry: String): String? {
        var s = rawEntry.trim().lowercase(Locale.ROOT)
        if (s.startsWith("geosite:") || s.startsWith("domain:") || s.startsWith("full:") || s.startsWith("regexp:")) {
            return s
        }
        if (s.startsWith("http://")) s = s.removePrefix("http://")
        if (s.startsWith("https://")) s = s.removePrefix("https://")
        if (s.contains('/')) s = s.substringBefore('/')
        if (s.contains(':')) s = s.substringBefore(':')
        while (s.startsWith(".")) s = s.removePrefix(".")
        if (s.startsWith("www.")) s = s.removePrefix("www.")
        s = s.trim()
        if (s.isEmpty()) return null
        return "domain:$s"
    }

    /**
     * Built-in DNS module, mirroring v2rayNG's getDns() — real sessions only.
     *  - tag = "dns-module" so the module's own upstream queries can be
     *    routed (inboundTag "dns-module" -> proxy, "domestic-dns" -> direct).
     *  - the remote resolver is queried THROUGH the proxy (encrypted inside
     *    the VLESS tunnel) so ISP plaintext-UDP/53 interception cannot poison
     *    it — this is the difference that makes browsers work where the old
     *    "forward raw 53 to 1.1.1.1 over the direct net" approach failed.
     *  - domestic resolver for direct domains, skipFallback like v2rayNG.
     */
    private fun putSessionDns(root: JSONObject, isWireGuard: Boolean = false) {
        val remoteDns = if (isWireGuard) {
            V2raySettings.WG_TUNNEL_DNS.trim()
                .takeIf { SettingsValidator.isValidIpv4(it) }
                ?: V2raySettings.DEFAULT_WG_TUNNEL_DNS
        } else {
            V2raySettings.REMOTE_DNS
        }
        val domesticDomains = JSONArray().apply {
            put("geosite:private")
            V2raySettings.BYPASSED_DOMAINS.forEach { raw ->
                toXrayDomainRule(raw)?.let { rule -> put(rule) }
            }
        }
        root.put("dns", JSONObject().apply {
            put("servers", JSONArray().apply {
                put(remoteDns)
                put(JSONObject().apply {
                    put("address", V2raySettings.DOMESTIC_DNS)
                    put("domains", domesticDomains)
                    put("skipFallback", true)
                    put("tag", V2raySettings.TAG_DOMESTIC_DNS)
                })
            })
            put("queryStrategy", "UseIPv4")
            put("disableCache", false)
            put("tag", V2raySettings.TAG_DNS)
        })
    }

    /**
     * DNS-module upstream routing — real sessions only. The dns-out outbound
     * hijacks A/AAAA into the built-in module, whose outgoing queries carry
     * inboundTag "dns-module"/"domestic-dns".
     */
    private fun putSessionDnsRoutingRules(rules: JSONArray) {
        rules.put(JSONObject().apply {
            put("type", "field")
            put("inboundTag", JSONArray().apply { put(V2raySettings.TAG_DOMESTIC_DNS) })
            put("outboundTag", "direct")
        })
        rules.put(JSONObject().apply {
            put("type", "field")
            put("inboundTag", JSONArray().apply { put(V2raySettings.TAG_DNS) })
            put("outboundTag", "proxy")
        })
    }

    /**
     * Unconditional safety rule: DNS for the proxy server's own domain NEVER
     * goes through the proxy. Inserted FIRST in routing.rules by the service
     * once it has resolved the domain to an IP, so any lookup that escapes the
     * hosts pin is still answered directly instead of deadlocking on the
     * not-yet-connected outbound. No-op for IP literals.
     */
    fun serverDomainDirectRule(serverDomain: String): JSONObject? {
        val d = serverDomain.trim()
        if (d.isEmpty() || isPureIpAddress(d)) return null
        return JSONObject().apply {
            put("type", "field")
            put("domain", JSONArray().apply { put(d) })
            put("outboundTag", "direct")
        }
    }

    /**
     * Proxy-server-domain bootstrap (mirrors upstream v2rayNG
     * resolveOutboundDomainsToHosts): pins the already system-resolved IP into
     * dns.hosts and prepends the direct-domain rule, so the core's DNS module
     * can never resolve the server address through the proxy it bootstraps.
     * Mutates [root] in place; returns true when the domain needed pinning.
     */
    fun pinServerDomainResolution(root: JSONObject, serverDomain: String, resolvedIp: String): Boolean {
        val rule = serverDomainDirectRule(serverDomain) ?: return false
        val dnsObj = root.optJSONObject("dns") ?: return false
        val hosts = dnsObj.optJSONObject("hosts") ?: JSONObject().also { dnsObj.put("hosts", it) }
        hosts.put(serverDomain.trim(), resolvedIp)
        val routing = root.optJSONObject("routing") ?: JSONObject().apply {
            put("domainStrategy", "AsIs")
        }.also { root.put("routing", it) }
        val rules = routing.optJSONArray("rules") ?: JSONArray().also { routing.put("rules", it) }
        val shifted = JSONArray()
        shifted.put(rule)
        for (i in 0 until rules.length()) shifted.put(rules.get(i))
        routing.put("rules", shifted)
        return true
    }

    /**
     * Extracts the server endpoint (host and port) from a configuration string.
     * Supports wireguard://, WireGuard .conf, vless://, trojan://, vmess://, and CUSTOM Xray JSON.
     */
    fun extractServerEndpoint(addressOrConfig: String): Pair<String, Int>? {
        val trimmed = addressOrConfig.trim()
        return when {
            isCustomXrayJson(trimmed) -> {
                runCatching {
                    val root = JSONObject(trimmed)
                    val primary = findPrimaryProxyOutbound(root) ?: return null
                    extractEndpointFromOutbound(primary)
                }.getOrNull()
            }
            WireGuardConfig.isWireGuardConfig(trimmed) -> {
                runCatching {
                    val wg = WireGuardConfig.parse(trimmed)
                    Pair(wg.endpointHost, wg.endpointPort)
                }.getOrNull()
            }
            trimmed.startsWith("vless://", true) || trimmed.startsWith("trojan://", true) -> {
                runCatching {
                    val link = parseShareLink(trimmed)
                    Pair(link.host, link.port)
                }.getOrNull()
            }
            trimmed.startsWith("vmess://", true) -> {
                runCatching {
                    val b64 = trimmed.substringAfter("://").substringBefore('#')
                    val decoded = String(WireGuardConfig.Base64Util.decode(b64))
                    val json = JSONObject(decoded)
                    Pair(json.optString("add"), json.optInt("port", 443))
                }.getOrNull()
            }
            else -> null
        }
    }

    /**
     * Extracts the server endpoint (host and port) from a VPN profile.
     */
    fun extractServerEndpoint(profile: VpnProfile): Pair<String, Int>? =
        extractServerEndpoint(profile.serverAddress)

    fun findPrimaryProxyOutbound(root: JSONObject): JSONObject? {
        val outbounds = root.optJSONArray("outbounds") ?: return null
        var firstNonUtility: JSONObject? = null
        for (i in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(i) ?: continue
            if (outbound.optString("tag") == "proxy") return outbound
            val proto = outbound.optString("protocol").trim().lowercase(Locale.ROOT)
            if (firstNonUtility == null && proto.isNotEmpty() && proto !in UTILITY_PROTOCOLS) {
                firstNonUtility = outbound
            }
        }
        return firstNonUtility
    }

    /**
     * Extracts the server endpoint (host and port) from an Xray outbound JSON object (e.g. tagged "proxy").
     * Supports vless, vmess, trojan, shadowsocks, socks, http, and wireguard outbounds.
     */
    fun extractEndpointFromOutbound(outbound: JSONObject): Pair<String, Int>? {
        val protocol = outbound.optString("protocol").trim().lowercase(Locale.ROOT)
        val settings = outbound.optJSONObject("settings") ?: return null
        return when (protocol) {
            "vless", "vmess" -> {
                val target = settings.optJSONArray("vnext")?.optJSONObject(0) ?: return null
                val addr = target.optString("address")
                val port = target.optInt("port", 443)
                if (addr.isNotBlank()) Pair(addr, port) else null
            }
            "trojan", "shadowsocks", "socks", "http" -> {
                val target = settings.optJSONArray("servers")?.optJSONObject(0) ?: return null
                val addr = target.optString("address")
                val port = target.optInt("port", 443)
                if (addr.isNotBlank()) Pair(addr, port) else null
            }
            "wireguard" -> {
                val peer = settings.optJSONArray("peers")?.optJSONObject(0) ?: return null
                val ep = peer.optString("endpoint")
                WireGuardConfig.parseHostAndPort(ep)
            }
            else -> null
        }
    }

    fun extractAllProxyEndpoints(root: JSONObject): List<Pair<String, Int>> {
        val outbounds = root.optJSONArray("outbounds") ?: return emptyList()
        val result = LinkedHashSet<Pair<String, Int>>()
        for (i in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(i) ?: continue
            val proto = outbound.optString("protocol").trim().lowercase(Locale.ROOT)
            if (proto.isEmpty() || proto in UTILITY_PROTOCOLS) continue
            val settings = outbound.optJSONObject("settings") ?: continue

            val vnext = settings.optJSONArray("vnext")
            if (vnext != null) {
                for (j in 0 until vnext.length()) {
                    val item = vnext.optJSONObject(j) ?: continue
                    val addr = item.optString("address").trim()
                    val port = item.optInt("port", 443)
                    if (addr.isNotEmpty() && port > 0) result.add(addr to port)
                }
            }

            val servers = settings.optJSONArray("servers")
            if (servers != null) {
                for (j in 0 until servers.length()) {
                    val item = servers.optJSONObject(j) ?: continue
                    val addr = item.optString("address").trim()
                    val port = item.optInt("port", 443)
                    if (addr.isNotEmpty() && port > 0) result.add(addr to port)
                }
            }

            val peers = settings.optJSONArray("peers")
            if (peers != null) {
                for (j in 0 until peers.length()) {
                    val item = peers.optJSONObject(j) ?: continue
                    val ep = item.optString("endpoint").trim()
                    WireGuardConfig.parseHostAndPort(ep)?.let { (addr, port) ->
                        if (addr.isNotBlank() && port > 0) result.add(addr.trim() to port)
                    }
                }
            }
        }
        return result.toList()
    }

    fun shouldRunTcpPreflight(root: JSONObject, isCustomJson: Boolean): Boolean {
        if (!isCustomJson) return true
        val outbounds = root.optJSONArray("outbounds") ?: return false
        val proxyOutbounds = mutableListOf<JSONObject>()
        for (i in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(i) ?: continue
            val proto = outbound.optString("protocol").trim().lowercase(Locale.ROOT)
            val settings = outbound.optJSONObject("settings")
            if (settings?.has("fragment") == true) return false
            if (proto.isNotEmpty() && proto !in UTILITY_PROTOCOLS) {
                if (proto == "wireguard") return false
                proxyOutbounds.add(outbound)
            }
        }
        if (proxyOutbounds.size != 1) return false
        val primary = proxyOutbounds.first()
        val proto = primary.optString("protocol").trim().lowercase(Locale.ROOT)
        if (proto !in setOf("vless", "vmess", "trojan")) return false

        val stream = primary.optJSONObject("streamSettings")
        val dialerProxy = stream?.optJSONObject("sockopt")?.optString("dialerProxy", "")?.trim()
        if (!dialerProxy.isNullOrEmpty()) return false

        val network = stream?.optString("network", "")?.trim()?.lowercase(Locale.ROOT)
        if (network in setOf("kcp", "mkcp", "quic")) return false

        return extractEndpointFromOutbound(primary) != null
    }

    fun extractCustomProtocolBadge(link: String): String {
        if (!isCustomXrayJson(link)) return "CUSTOM"
        return try {
            val root = JSONObject(link.trim())
            val primary = findPrimaryProxyOutbound(root) ?: return "CUSTOM"
            val rawProto = primary.optString("protocol", "").trim().lowercase(Locale.ROOT)
            if (rawProto.isEmpty()) return "CUSTOM"

            val protoLabel = when (rawProto) {
                "shadowsocks" -> "SS"
                "wireguard" -> "WG"
                else -> rawProto.uppercase(Locale.ROOT)
            }

            val stream = primary.optJSONObject("streamSettings")
            val rawNet = stream?.optString("network", "")?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val netLabel = when (rawNet) {
                "" -> ""
                "splithttp", "xhttp", "x-http" -> "XHTTP"
                "raw" -> "TCP"
                else -> rawNet.uppercase(Locale.ROOT)
            }

            val rawSec = stream?.optString("security", "")?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val secLabel = if (rawSec.isNotEmpty() && rawSec != "none") rawSec.uppercase(Locale.ROOT) else ""

            buildString {
                append("CUSTOM • ")
                append(protoLabel)
                if (netLabel.isNotEmpty()) {
                    append(" / ")
                    append(netLabel)
                }
                if (secLabel.isNotEmpty()) {
                    append(" / ")
                    append(secLabel)
                }
            }
        } catch (_: Exception) {
            "CUSTOM"
        }
    }

    /**
     * Updates the proxy outbound's endpoint address (and optionally port) with the resolved IP.
     * Supports vless, vmess, trojan, and wireguard outbounds.
     */
    fun updateProxyOutboundEndpoint(root: JSONObject, resolvedIp: String, port: Int? = null): Boolean {
        val outbounds = root.optJSONArray("outbounds") ?: return false
        val proxy = (0 until outbounds.length())
            .map { outbounds.getJSONObject(it) }
            .firstOrNull { it.optString("tag") == "proxy" } ?: return false
        val protocol = proxy.optString("protocol")
        val settings = proxy.optJSONObject("settings") ?: return false
        return when (protocol) {
            "vless", "vmess" -> {
                val target = settings.optJSONArray("vnext")?.optJSONObject(0) ?: return false
                target.put("address", resolvedIp)
                if (port != null && port > 0) target.put("port", port)
                true
            }
            "trojan" -> {
                val target = settings.optJSONArray("servers")?.optJSONObject(0) ?: return false
                target.put("address", resolvedIp)
                if (port != null && port > 0) target.put("port", port)
                true
            }
            "wireguard" -> {
                val peer = settings.optJSONArray("peers")?.optJSONObject(0) ?: return false
                val currentEp = peer.optString("endpoint")
                val currentPort = WireGuardConfig.parseHostAndPort(currentEp)?.second ?: (port ?: 51820)
                val p = if (port != null && port > 0) port else currentPort
                val newEp = if (resolvedIp.contains(":") && !resolvedIp.startsWith("[")) {
                    "[$resolvedIp]:$p"
                } else {
                    "$resolvedIp:$p"
                }
                peer.put("endpoint", newEp)
                true
            }
            else -> false
        }
    }

    /**
     * Config for the ping/delay-test path (Libv2ray.measureOutboundDelay).
     *
     * Mirrors upstream v2rayNG's getV2rayConfig4Speedtest, whose
     * postProcessForSpeedtest strips everything the delay test does not need:
     * inbounds.clear(), routing.rules.clear(), dns = null, mux = null. Our
     * equivalent keeps the same outbounds (proxy/direct/block/dns-out are
     * harmless without rules referencing them) but produces the pre-DNS-fix
     * structure exactly: flat system DNS, no "dns-module"/"domestic-dns"
     * routing rules, mux disabled. Feeding the session config here routed the
     * core's own upstream DNS through the proxy under test — a deadlock that
     * made every profile measure -1.
     */
    fun generatePingConfig(profile: VpnProfile): String {
        if (isCustomXrayJson(profile.serverAddress)) {
            return generateCustomPingConfig(profile.serverAddress)
        }
        val root = JSONObject()

        root.put("log", JSONObject().apply { put("loglevel", "warning") })

        // Flat system DNS, identical to pre-dns-fix: the ephemeral test core
        // resolves the (domain) server address via the device resolver.
        root.put("dns", JSONObject().apply {
            put("servers", JSONArray().apply { put("8.8.8.8"); put("1.1.1.1") })
            put("queryStrategy", "UseIPv4")
            put("disableCache", false)
        })

        // Omit session inbounds (tun-in/socks-in/http-in) in standard delay probes,
        // matching generateCustomPingConfig() and upstream v2rayNG: MeasureOutboundDelay
        // parses the entire JSON before clearing Inbound and dialing outbounds[0] directly.
        val outbounds = JSONArray()
        outbounds.put(buildProxyOutbound(profile, forSession = false).apply { put("tag", "proxy") })
        outbounds.put(JSONObject().apply {
            put("tag", "direct"); put("protocol", "freedom")
            put("settings", JSONObject().put("domainStrategy", "UseIP"))
        })
        outbounds.put(JSONObject().apply {
            put("tag", "block"); put("protocol", "blackhole")
            put("settings", JSONObject())
        })
        outbounds.put(JSONObject().apply {
            put("tag", "dns-out"); put("protocol", "dns")
            put("settings", JSONObject())
        })
        root.put("outbounds", outbounds)

        root.put("routing", JSONObject().apply {
            put("domainStrategy", "AsIs")
            put("rules", JSONArray().apply {
                put(JSONObject().apply {
                    put("type", "field"); put("port", "53")
                    put("network", "udp,tcp"); put("outboundTag", "dns-out")
                })
                put(JSONObject().apply {
                    put("type", "field")
                    put("ip", JSONArray().apply {
                        put("10.0.0.0/8"); put("172.16.0.0/12")
                        put("192.168.0.0/16"); put("127.0.0.0/8")
                        put("169.254.0.0/16")
                    })
                    put("outboundTag", "direct")
                })
            })
        })

        return root.toString()
    }

    private fun generateCustomPingConfig(rawJson: String): String {
        val root = JSONObject(rawJson.trim())
        requireSupportedTls(root)
        root.remove("inbounds")
        root.remove("api")
        root.remove("stats")
        root.remove("metrics")
        root.remove("remarks")
        root.remove("remark")
        root.remove("ps")
        root.put("log", JSONObject().apply { put("loglevel", "warning") })

        val routing = root.optJSONObject("routing")
        val rules = routing?.optJSONArray("rules")
        if (rules != null) {
            val filtered = JSONArray()
            for (i in 0 until rules.length()) {
                val rule = rules.optJSONObject(i) ?: continue
                val inboundTags = rule.optJSONArray("inboundTag")
                val referencesTunIn = inboundTags != null && (0 until inboundTags.length()).any { idx ->
                    inboundTags.optString(idx) == "tun-in"
                }
                if (!referencesTunIn) {
                    filtered.put(rule)
                }
            }
            routing.put("rules", filtered)
        }

        return root.toString()
    }

    private fun String?.requestsInsecureTls(): Boolean =
        this == "1" || equals("true", ignoreCase = true)

    private fun requireSupportedTls(node: Any?) {
        when (node) {
            is JSONObject -> node.keys().forEach { key ->
                val value = node.opt(key)
                if ((key.equals("tlsSettings", ignoreCase = true) ||
                        key.equals("realitySettings", ignoreCase = true)) &&
                    value is JSONObject &&
                    value.keys().asSequence().any {
                        it.equals("allowInsecure", ignoreCase = true) && value.optBoolean(it)
                    }
                ) {
                    throw UnsupportedXrayTlsException()
                }
                requireSupportedTls(value)
            }
            is JSONArray -> (0 until node.length()).forEach { requireSupportedTls(node.opt(it)) }
        }
    }

    private fun buildProxyOutbound(profile: VpnProfile, forSession: Boolean): JSONObject {
        val address = profile.serverAddress.trim()
        return when {
            address.startsWith("vless://", true) ||
            address.startsWith("trojan://", true) -> buildVlessOrTrojanOutbound(address, forSession)
            address.startsWith("vmess://", true)  -> buildVmessOutbound(address, forSession)
            WireGuardConfig.isWireGuardConfig(address) ||
            profile.protocol.equals("wireguard", ignoreCase = true) -> buildWireGuardOutbound(address)
            else -> error("Unsupported config scheme: ${address.substringBefore("://")}")
        }
    }

    private fun buildWireGuardOutbound(configText: String): JSONObject {
        val wg = WireGuardConfig.parse(configText)
        val effectiveMtu = if (V2raySettings.WG_MTU_OVERRIDE in 1280..1500) {
            V2raySettings.WG_MTU_OVERRIDE
        } else {
            wg.mtu.coerceIn(1280, 1500)
        }
        val effectiveKeepAlive = if (V2raySettings.WG_KEEPALIVE_OVERRIDE >= 0) V2raySettings.WG_KEEPALIVE_OVERRIDE else wg.keepAlive
        val settings = JSONObject().apply {
            put("secretKey", wg.secretKey)
            put("address", JSONArray(wg.localAddresses))
            put("mtu", effectiveMtu)
            put("noKernelTun", true)
            if (wg.reserved != null && wg.reserved.isNotEmpty()) {
                put("reserved", JSONArray(wg.reserved))
            }
            val peerObj = JSONObject().apply {
                val authority = if (wg.endpointHost.contains(":") && !wg.endpointHost.startsWith("[")) {
                    "[${wg.endpointHost}]:${wg.endpointPort}"
                } else {
                    "${wg.endpointHost}:${wg.endpointPort}"
                }
                put("endpoint", authority)
                put("publicKey", wg.publicKey)
                if (!wg.preSharedKey.isNullOrBlank()) {
                    put("preSharedKey", wg.preSharedKey)
                }
                if (effectiveKeepAlive > 0) {
                    put("keepAlive", effectiveKeepAlive)
                }
            }
            put("peers", JSONArray().put(peerObj))
        }

        return JSONObject().apply {
            put("protocol", "wireguard")
            put("settings", settings)
            // Note: WireGuard outbound is an L3 tunnel protocol and does not use streamSettings or mux
        }
    }

    private data class ShareLink(
        val credential: String,
        val host: String,
        val port: Int,
        val params: Map<String, String>
    )

    private fun parseShareLink(uriStr: String): ShareLink {
        val noScheme = uriStr.substringAfter("://")
        val noFragment = noScheme.substringBefore('#')
        val query = noFragment.substringAfter('?', "")
        val authority = noFragment.substringBefore('?')

        val at = authority.lastIndexOf('@')
        require(at > 0) { "Share link has no credential@host separator" }

        val credential = URLDecoder.decode(authority.substring(0, at), "UTF-8")
        var hostPort = authority.substring(at + 1)

        val host: String
        val portStr: String
        if (hostPort.startsWith("[")) {
            host = hostPort.substringAfter('[').substringBefore(']')
            portStr = hostPort.substringAfterLast("]:", "")
        } else {
            host = hostPort.substringBeforeLast(':')
            portStr = hostPort.substringAfterLast(':', "")
        }
        require(host.isNotBlank()) { "Share link has no host" }

        val params = query.split('&')
            .filter { it.contains('=') }
            .associate {
                URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                URLDecoder.decode(it.substringAfter('='), "UTF-8")
            }

        return ShareLink(credential, host, portStr.toIntOrNull() ?: 443, params)
    }

    private fun buildVlessOrTrojanOutbound(uriStr: String, forSession: Boolean): JSONObject {
        val isTrojan = uriStr.startsWith("trojan://", true)
        val link = parseShareLink(uriStr)

        return JSONObject().apply {
            put("protocol", if (isTrojan) "trojan" else "vless")
            if (isTrojan) {
                put("settings", JSONObject().put("servers", JSONArray().put(JSONObject().apply {
                    put("address", link.host)
                    put("port", link.port)
                    put("password", link.credential)
                    put("level", 8)
                })))
            } else {
                put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().apply {
                    put("address", link.host)
                    put("port", link.port)
                    put("users", JSONArray().put(JSONObject().apply {
                        put("id", link.credential)
                        put("encryption", link.params["encryption"] ?: "none")
                        put("level", 8)
                        link.params["flow"]?.takeIf { it.isNotBlank() }?.let { put("flow", it) }
                    }))
                })))
            }
            put("streamSettings", buildStreamSettings(link))
            put("mux", buildMux(forSession = forSession, isTrojan = isTrojan, normalizedNet = normalizedNetworkOf(link), hasVlessFlow = !isTrojan && hasVlessFlow(link)))
        }
    }

    /**
     * Mirrors v2rayNG updateOutboundWithGlobalSettings(): mux is forced OFF for
     * trojan and XHTTP transports; for a VLESS outbound that already has a flow
     * (e.g. xtls-rprx-vision) concurrency is -1 (single stream, no multiplexing).
     */
    private fun normalizedNetworkOf(link: ShareLink): String =
        when ((link.params["type"] ?: "tcp").lowercase(Locale.ROOT)) {
            "xhttp", "splithttp", "x-http", "h2", "h3", "http" -> "xhttp"
            else -> (link.params["type"] ?: "tcp").lowercase(Locale.ROOT)
        }

    private fun hasVlessFlow(link: ShareLink): Boolean =
        !link.params["flow"].isNullOrBlank()

    private fun buildMux(forSession: Boolean, isTrojan: Boolean, normalizedNet: String, hasVlessFlow: Boolean): JSONObject {
        // Ping/test outbounds never get mux — identical to pre-dns-fix, where
        // every outbound carried {"enabled": false} and nothing else.
        if (!forSession) return JSONObject().put("enabled", false)

        val enabled = V2raySettings.MUX_ENABLED && !isTrojan && normalizedNet != "xhttp"
        return JSONObject().apply {
            if (enabled) {
                put("enabled", true)
                put("concurrency", if (hasVlessFlow) -1 else V2raySettings.MUX_CONCURRENCY)
                put("xudpConcurrency", V2raySettings.MUX_XUDP_CONCURRENCY)
                put("xudpProxyUDP443", V2raySettings.MUX_XUDP_QUIC)
            } else {
                put("enabled", false)
                put("concurrency", -1)
            }
        }
    }

    private fun buildStreamSettings(link: ShareLink): JSONObject {
        val p = link.params
        val rawNet = p["type"] ?: "tcp"
        val securityRaw = p["security"]?.takeIf { it.isNotBlank() }
        // v2rayNG: security is "tls" or "reality", otherwise null/no security
        val security = when (securityRaw?.lowercase(Locale.ROOT)) {
            "tls", "reality" -> securityRaw.lowercase(Locale.ROOT)
            else -> null
        }

        // Normalize network like v2rayNG NetworkType (+ legacy aliases) but keep
        // xhttp as "xhttp" so we emit the canonical name; Xray accepts both
        // xhttp and splithttp (TransportProtocol.Build maps both to splithttp).
        val normalizedNet = when (rawNet.lowercase(Locale.ROOT)) {
            "xhttp", "splithttp", "x-http" -> "xhttp"
            "tcp", "raw" -> "tcp"
            "ws", "websocket" -> "ws"
            "grpc" -> "grpc"
            "kcp", "mkcp" -> "kcp"
            "httpupgrade" -> "httpupgrade"
            // Legacy HTTP/H2 transports were removed in Xray ("HTTP transport ...
            // without header padding" -> use XHTTP stream-one). Map them to
            // XHTTP for forward-compat instead of emitting an invalid "h2".
            "h2", "h3", "http" -> "xhttp"
            else -> rawNet.lowercase(Locale.ROOT)
        }

        // Pre-extract fields exactly like FmtBase.getItemFormQuery / CoreOutboundBuilder
        val hostParam = p["host"]?.takeIf { it.isNotBlank() }
        val pathParam = p["path"]?.takeIf { it.isNotBlank() }
        val modeParam = p["mode"]?.takeIf { it.isNotBlank() }
        val extraParam = p["extra"]?.takeIf { it.isNotBlank() }
        val serviceNameParam = p["serviceName"]?.takeIf { it.isNotBlank() }
        val authorityParam = p["authority"]?.takeIf { it.isNotBlank() }
        val headerType = p["headerType"]?.takeIf { it.isNotBlank() }

        // Determine sniExt from transport host the same way CoreOutboundBuilder
        // does: the return value of populateTransportSettings.
        // For each network we compute it and then derive TLS SNI from it.
        var sniExt: String? = null
        val streamObj = JSONObject().apply {
            put("network", normalizedNet)
            if (security != null) put("security", security) else put("security", "none")

            when (normalizedNet) {
                "tcp" -> {
                    if (headerType == "http") {
                        val requestHost = hostParam ?: link.host
                        put("tcpSettings", JSONObject().put("header", JSONObject().apply {
                            put("type", "http")
                            put("request", JSONObject().apply {
                                put("path", JSONArray().put(pathParam ?: "/"))
                                put("headers", JSONObject().put("Host", JSONArray().put(requestHost)))
                            })
                        }))
                        sniExt = requestHost
                    } else {
                        // Still emit a tcpSettings header type none for completeness
                        put("tcpSettings", JSONObject().put("header", JSONObject().apply { put("type", "none") }))
                        sniExt = hostParam
                    }
                }
                "ws" -> {
                    put("wsSettings", JSONObject().apply {
                        put("path", pathParam ?: "/")
                        // v2rayNG WsSettingsBean uses plain host field, not headers map
                        if (!hostParam.isNullOrBlank()) put("host", hostParam) else put("host", "")
                    })
                    sniExt = hostParam
                }
                "grpc" -> {
                    put("grpcSettings", JSONObject().apply {
                        put("serviceName", serviceNameParam.orEmpty())
                        put("authority", authorityParam.orEmpty())
                        put("multiMode", modeParam == "multi")
                        // Align with v2rayNG defaults
                        put("idle_timeout", 60)
                        put("health_check_timeout", 20)
                    })
                    sniExt = authorityParam
                }
                "httpupgrade" -> {
                    put("httpupgradeSettings", JSONObject().apply {
                        put("path", pathParam ?: "/")
                        put("host", hostParam.orEmpty())
                    })
                    sniExt = hostParam
                }
                "xhttp" -> {
                    val xPath = pathParam ?: "/"
                    val xHost = hostParam.orEmpty()
                    val xhttpObj = JSONObject().apply {
                        put("path", xPath)
                        put("host", xHost)
                        if (!modeParam.isNullOrBlank()) put("mode", modeParam)
                        // v2rayNG uses xhttpExtra -> extra (parsed JSON), NOT headers
                        if (!extraParam.isNullOrBlank()) {
                            // Try to parse as JSON object; if invalid keep raw string
                            // to match JsonUtil.parseString behaviour (null on invalid)
                            try {
                                val parsed = JSONObject(extraParam)
                                put("extra", parsed)
                            } catch (_: Exception) {
                                try {
                                    val parsedArr = JSONArray(extraParam)
                                    put("extra", parsedArr)
                                } catch (_: Exception) {
                                    // Invalid JSON -> omit, matching v2rayNG null
                                }
                            }
                        }
                    }
                    // Emit both keys for Xray compat: infra/conf copies xhttpSettings->splithttpSettings
                    put("xhttpSettings", xhttpObj)
                    put("splithttpSettings", JSONObject(xhttpObj.toString()))
                    sniExt = hostParam
                }
                "kcp", "mkcp" -> {
                    put("kcpSettings", JSONObject().apply {
                        put("uplinkCapacity", 5)
                        put("downlinkCapacity", 20)
                        put("congestion", true)
                    })
                    sniExt = null
                }
            }

            // --- TLS / REALITY (populateTlsSettings) ---
            if (security != null) {
                // allowInsecure: support "insecure", "allowInsecure", "allow_insecure" like FmtBase
                val allowInsecureRaw = listOf("insecure", "allowInsecure", "allow_insecure").any { key ->
                    p[key].requestsInsecureTls()
                }
                val pinnedCA = p["pcs"]?.takeIf { it.isNotBlank() }
                val allowInsecure = allowInsecureRaw && pinnedCA.isNullOrEmpty()
                if (allowInsecure || (security == "reality" && allowInsecureRaw)) {
                    throw UnsupportedXrayTlsException()
                }

                // SNI resolution: mirrors CoreOutboundBuilder.populateTlsSettings
                val sniParam = p["sni"]?.takeIf { it.isNotBlank() }
                val sniValue: String? = if (sniParam.isNullOrBlank()) {
                    when {
                        !sniExt.isNullOrBlank() && isDomainName(sniExt) -> sniExt
                        isDomainName(link.host) -> link.host
                        else -> sniExt
                    }
                } else sniParam

                val fingerprint = p["fp"]?.takeIf { it.isNotBlank() }
                val alpnRaw = p["alpn"]?.takeIf { it.isNotBlank() }
                val alpnList = alpnRaw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
                val ech = p["ech"]?.takeIf { it.isNotBlank() }
                val vcn = p["vcn"]?.takeIf { it.isNotBlank() }
                val pcs = p["pcs"]?.takeIf { it.isNotBlank() }
                val pbk = p["pbk"]?.takeIf { it.isNotBlank() }
                val sid = p["sid"]?.takeIf { it.isNotBlank() }
                val spx = p["spx"]?.takeIf { it.isNotBlank() } ?: "/"
                val pqv = p["pqv"]?.takeIf { it.isNotBlank() }

                if (security == "tls") {
                    put("tlsSettings", JSONObject().apply {
                        put("serverName", sniValue ?: "")
                        put("allowInsecure", allowInsecure)
                        if (!fingerprint.isNullOrBlank()) put("fingerprint", fingerprint)
                        if (!alpnList.isNullOrEmpty()) put("alpn", JSONArray(alpnList))
                        if (!ech.isNullOrBlank()) put("echConfigList", ech)
                        if (!vcn.isNullOrBlank()) put("verifyPeerCertByName", vcn)
                        if (!pcs.isNullOrBlank()) put("pinnedPeerCertSha256", pcs)
                        // Reality-only fields are not set for TLS, but keep null-safe
                    })
                } else { // reality
                    put("realitySettings", JSONObject().apply {
                        put("serverName", sniValue ?: "")
                        put("fingerprint", fingerprint ?: "chrome")
                        put("publicKey", pbk.orEmpty())
                        put("shortId", sid.orEmpty())
                        put("spiderX", spx)
                        if (!pqv.isNullOrBlank()) put("mldsa65Verify", pqv)
                        // TLS-specific fields that also belong in realitySettings
                        put("allowInsecure", allowInsecure)
                        if (!alpnList.isNullOrEmpty()) put("alpn", JSONArray(alpnList))
                        if (!ech.isNullOrBlank()) put("echConfigList", ech)
                        if (!vcn.isNullOrBlank()) put("verifyPeerCertByName", vcn)
                        if (!pcs.isNullOrBlank()) put("pinnedPeerCertSha256", pcs)
                    })
                }
            }

            // finalmask: fm param -> finalmask (mirrors populateTransportSettings finalMask)
            p["fm"]?.takeIf { it.isNotBlank() }?.let { fmRaw ->
                try {
                    // fm is expected to be a JSON object string
                    val fmJson = JSONObject(fmRaw)
                    put("finalmask", fmJson)
                } catch (_: Exception) {
                    // Try raw as is (could be already JSON array/object fragment)
                    try { put("finalmask", JSONObject("""{"tcp":$fmRaw}""")) } catch (_: Exception) {}
                }
            }
        }
        return streamObj
    }

    internal fun isDomainName(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val v = value.trim()
        // mirrored approximation of Utils.isDomainName: not pure IP and looks like domain
        if (isPureIpAddress(v)) return false
        // simple domain check: contains dot and valid chars
        return v.contains('.') && Regex("^[A-Za-z0-9.-]+$").matches(v)
    }

    internal fun isPureIpAddress(value: String): Boolean {
        val v = value.trim().removePrefix("[").removeSuffix("]")
        // IPv4
        if (Regex("^([0-9]{1,3}\\.){3}[0-9]{1,3}$").matches(v)) {
            return v.split('.').all { it.toIntOrNull() in 0..255 }
        }
        // IPv6 heuristic: contains colon and hex chars
        return v.contains(':') && Regex("^[0-9a-fA-F:]+$").matches(v)
    }

    private fun buildVmessOutbound(vmess: String, forSession: Boolean): JSONObject {
        val b64 = vmess.substringAfter("://").substringBefore('#')
        val decoded = String(Base64.decode(b64, Base64.DEFAULT or Base64.URL_SAFE))
        val json = JSONObject(decoded)
        val add = json.optString("add")
        val port = json.optInt("port", 443)

        val fakeParams = mutableMapOf<String, String>().apply {
            put("type", json.optString("net", "tcp"))
            put("security", json.optString("tls", "none").ifBlank { "none" })
            json.optString("sni").takeIf { it.isNotBlank() }?.let { put("sni", it) }
            json.optString("host").takeIf { it.isNotBlank() }?.let { put("host", it) }
            json.optString("path").takeIf { it.isNotBlank() }?.let { put("path", it) }
            json.optString("fp").takeIf { it.isNotBlank() }?.let { put("fp", it) }
            json.optString("alpn").takeIf { it.isNotBlank() }?.let { put("alpn", it) }
            json.optString("type").takeIf { it.isNotBlank() }?.let { put("headerType", it) }
            listOf("insecure", "allowInsecure", "allow_insecure").forEach { key ->
                if (json.optString(key).requestsInsecureTls()) put(key, "true")
            }
        }

        return JSONObject().apply {
            put("protocol", "vmess")
            put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().apply {
                put("address", add); put("port", port)
                put("users", JSONArray().put(JSONObject().apply {
                    put("id", json.optString("id"))
                    put("alterId", json.optInt("aid", 0))
                    put("security", json.optString("scy", "auto").ifBlank { "auto" })
                    put("level", 8)
                }))
            })))
            put("streamSettings", buildStreamSettings(ShareLink("", add, port, fakeParams)))
            put("mux", buildMux(forSession = forSession, isTrojan = false, normalizedNet = normalizedNetworkOf(ShareLink("", add, port, fakeParams)), hasVlessFlow = false))
        }
    }
}

internal class UnsupportedXrayTlsException : IllegalArgumentException(
    "This Xray profile requests unsupported insecure TLS. Use a securely configured profile."
)
