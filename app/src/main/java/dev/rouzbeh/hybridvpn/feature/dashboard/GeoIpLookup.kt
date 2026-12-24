package dev.rouzbeh.hybridvpn.feature.dashboard

import org.json.JSONObject
import java.util.Locale

enum class IpFamily {
    IPV4,
    IPV6
}

data class NormalizedIp(
    val canonical: String,
    val family: IpFamily
)

data class GeoIpResult(
    val ip: String,
    val countryCode: String,
    val countryName: String,
    val providerId: String = "",
    val ipFamily: IpFamily = if (ip.contains(':')) IpFamily.IPV6 else IpFamily.IPV4
) {
    val location: String get() = countryName
    val flagCode: String get() = countryCode
}

object GeoIpLookup {

    val PRIMARY_PUBLIC_IP_ENDPOINTS: List<String> = listOf(
        "https://ipinfo.io/json",
        "https://ipwho.is/"
    )

    val FALLBACK_PUBLIC_IP_ENDPOINTS: List<String> = listOf(
        "https://free.freeipapi.com/api/json",
        "https://api-ipv4.ip.sb/geoip",
        "https://ifconfig.co/json"
    )

    val PUBLIC_IP_ENDPOINTS: List<String> = PRIMARY_PUBLIC_IP_ENDPOINTS + FALLBACK_PUBLIC_IP_ENDPOINTS

    fun primaryHostLookupUrls(ip: String): List<String> = listOf(
        "https://ipinfo.io/$ip/json",
        "https://ipwho.is/$ip"
    )

    fun fallbackHostLookupUrls(ip: String): List<String> = listOf(
        "https://free.freeipapi.com/api/json/$ip",
        "https://api.ip.sb/geoip/$ip"
    )

    fun hostLookupUrls(ip: String): List<String> = primaryHostLookupUrls(ip) + fallbackHostLookupUrls(ip)

    fun providerIdForUrl(url: String): String? {
        if (!url.startsWith("https://", ignoreCase = true)) return null
        val lower = url.lowercase(Locale.US)
        return when {
            lower.startsWith("https://ipinfo.io/") -> "ipinfo"
            lower.startsWith("https://ipwho.is/") -> "ipwho"
            lower.startsWith("https://free.freeipapi.com/") -> "freeipapi"
            lower.startsWith("https://api-ipv4.ip.sb/") || lower.startsWith("https://api.ip.sb/") -> "ipsb"
            lower.startsWith("https://ifconfig.co/") -> "ifconfig"
            else -> null
        }
    }

    /**
     * Parses and normalizes an IPv4 literal without triggering DNS resolution.
     * Rejects hostnames, ports, CIDR suffixes, empty segments, and leading zeros.
     */
    fun parseAndNormalizeIpv4(raw: String): String? {
        val bytes = parseIpv4Bytes(raw.trim()) ?: return null
        return bytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
    }

    private fun parseIpv4Bytes(trimmed: String): ByteArray? {
        if (trimmed.isEmpty() || trimmed.contains(':')) return null
        val parts = trimmed.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
            if (part.length > 1 && part[0] == '0') return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            out[i] = value.toByte()
        }
        return out
    }

    /**
     * Returns true iff [bytes] represents a publicly routable IPv4 address (RFC 6890 exclusions
     * rejected: 0/8, 10/8, 100.64/10, 127/8, 169.254/16, 172.16/12, 192.0.0/24, 192.0.2/24,
     * 192.168/16, 198.18/15, 198.51.100/24, 203.0.113/24, 224/4 multicast, 240/4 reserved/broadcast).
     */
    private fun isPublicIpv4Bytes(bytes: ByteArray): Boolean {
        val o0 = bytes[0].toInt() and 0xFF
        val o1 = bytes[1].toInt() and 0xFF
        val o2 = bytes[2].toInt() and 0xFF
        if (o0 == 0) return false
        if (o0 == 10) return false
        if (o0 == 100 && o1 in 64..127) return false
        if (o0 == 127) return false
        if (o0 == 169 && o1 == 254) return false
        if (o0 == 172 && o1 in 16..31) return false
        if (o0 == 192 && o1 == 0 && (o2 == 0 || o2 == 2)) return false
        if (o0 == 192 && o1 == 168) return false
        if (o0 == 198 && (o1 == 18 || o1 == 19)) return false
        if (o0 == 198 && o1 == 51 && o2 == 100) return false
        if (o0 == 203 && o1 == 0 && o2 == 113) return false
        if (o0 >= 224) return false
        return true
    }

    fun isPublicIpv4(raw: String): Boolean {
        val bytes = parseIpv4Bytes(raw.trim()) ?: return false
        return isPublicIpv4Bytes(bytes)
    }

    /**
     * Parses and RFC 5952-normalizes a pure IPv6 literal without DNS resolution.
     * Rejects zone IDs (`%`), brackets, CIDR slashes, and malformed groups.
     */
    fun parseAndNormalizeIpv6(raw: String): String? {
        val bytes = parseIpv6Bytes(raw.trim()) ?: return null
        return formatCanonicalIpv6(bytes)
    }

    private fun parseIpv6Bytes(trimmed: String): ByteArray? {
        if (trimmed.isEmpty() || !trimmed.contains(':')) return null
        if (trimmed.any { it.isWhitespace() || it == '%' || it == '/' || it == '[' || it == ']' }) return null

        val doubleColonIndex = trimmed.indexOf("::")
        if (doubleColonIndex >= 0 && trimmed.indexOf("::", doubleColonIndex + 2) >= 0) {
            return null
        }

        val hasCompression = doubleColonIndex >= 0
        val headPart = if (hasCompression) trimmed.substring(0, doubleColonIndex) else trimmed
        val tailPart = if (hasCompression) trimmed.substring(doubleColonIndex + 2) else ""

        val headTokens = if (headPart.isEmpty()) emptyList() else headPart.split(':')
        val tailTokens = if (tailPart.isEmpty()) emptyList() else tailPart.split(':')

        if (!hasCompression && headTokens.any { it.isEmpty() }) return null
        if (hasCompression && (headTokens.any { it.isEmpty() } || tailTokens.any { it.isEmpty() })) return null

        val headHextets = mutableListOf<Int>()
        val tailHextets = mutableListOf<Int>()

        fun parseSegmentTokens(tokens: List<String>, out: MutableList<Int>, allowEmbeddedIpv4AtEnd: Boolean): Boolean {
            for (i in tokens.indices) {
                val token = tokens[i]
                if (token.contains('.')) {
                    if (!allowEmbeddedIpv4AtEnd || i != tokens.lastIndex) return false
                    val ipv4 = parseIpv4Bytes(token) ?: return false
                    out.add(((ipv4[0].toInt() and 0xFF) shl 8) or (ipv4[1].toInt() and 0xFF))
                    out.add(((ipv4[2].toInt() and 0xFF) shl 8) or (ipv4[3].toInt() and 0xFF))
                } else {
                    if (token.length !in 1..4 || !token.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                        return false
                    }
                    out.add(token.toInt(16))
                }
            }
            return true
        }

        if (hasCompression) {
            if (!parseSegmentTokens(headTokens, headHextets, allowEmbeddedIpv4AtEnd = tailTokens.isEmpty())) return null
            if (!parseSegmentTokens(tailTokens, tailHextets, allowEmbeddedIpv4AtEnd = true)) return null
            val totalPresent = headHextets.size + tailHextets.size
            if (totalPresent >= 8) return null
            val missing = 8 - totalPresent
            val bytes = ByteArray(16)
            var idx = 0
            for (h in headHextets) {
                bytes[idx++] = (h ushr 8).toByte()
                bytes[idx++] = (h and 0xFF).toByte()
            }
            idx += missing * 2
            for (h in tailHextets) {
                bytes[idx++] = (h ushr 8).toByte()
                bytes[idx++] = (h and 0xFF).toByte()
            }
            return bytes
        } else {
            if (!parseSegmentTokens(headTokens, headHextets, allowEmbeddedIpv4AtEnd = true)) return null
            if (headHextets.size != 8) return null
            val bytes = ByteArray(16)
            var idx = 0
            for (h in headHextets) {
                bytes[idx++] = (h ushr 8).toByte()
                bytes[idx++] = (h and 0xFF).toByte()
            }
            return bytes
        }
    }

    private fun extractIpv4MappedBytes(bytes: ByteArray): ByteArray? {
        for (i in 0..9) {
            if (bytes[i] != 0.toByte()) return null
        }
        if (bytes[10] != 0xFF.toByte() || bytes[11] != 0xFF.toByte()) return null
        return byteArrayOf(bytes[12], bytes[13], bytes[14], bytes[15])
    }

    private fun isPublicIpv6Bytes(bytes: ByteArray): Boolean {
        extractIpv4MappedBytes(bytes)?.let { return isPublicIpv4Bytes(it) }
        // Require global unicast prefix 2000::/3 (excludes ::, ::1, fe80::/10, fec0::/10, fc00::/7, ff00::/8).
        if ((bytes[0].toInt() and 0xE0) != 0x20) return false
        val h0 = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
        val h1 = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
        val h2 = ((bytes[4].toInt() and 0xFF) shl 8) or (bytes[5].toInt() and 0xFF)
        if (h0 == 0x2001 && h1 == 0x0DB8) return false // 2001:db8::/32 documentation
        if (h0 == 0x2001 && h1 == 0x0000 && h2 == 0x0002) return false // 2001:2::/48 benchmarking
        if (h0 == 0x2001 && (h1 and 0xFFF0) == 0x0010) return false // 2001:10::/28 ORCHID
        return true
    }

    private fun formatCanonicalIpv6(bytes: ByteArray): String {
        val hextets = IntArray(8) { i ->
            ((bytes[i * 2].toInt() and 0xFF) shl 8) or (bytes[i * 2 + 1].toInt() and 0xFF)
        }
        var bestStart = -1
        var bestLen = 0
        var curStart = -1
        var curLen = 0
        for (i in 0 until 8) {
            if (hextets[i] == 0) {
                if (curStart == -1) curStart = i
                curLen++
                if (curLen > bestLen) {
                    bestLen = curLen
                    bestStart = curStart
                }
            } else {
                curStart = -1
                curLen = 0
            }
        }
        if (bestLen < 2) {
            return hextets.joinToString(":") { Integer.toHexString(it) }
        }
        val sb = StringBuilder()
        var i = 0
        while (i < 8) {
            if (i == bestStart) {
                sb.append("::")
                i += bestLen
            } else {
                if (sb.isNotEmpty() && sb[sb.length - 1] != ':') {
                    sb.append(':')
                }
                sb.append(Integer.toHexString(hextets[i]))
                i++
            }
        }
        return sb.toString()
    }

    /**
     * Validates and canonicalizes [raw] as a publicly routable IPv4 or IPv6 literal without DNS.
     * Public IPv4-mapped IPv6 addresses (`::ffff:a.b.c.d`) normalize to canonical IPv4.
     */
    fun normalizePublicIp(raw: String): NormalizedIp? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        parseIpv4Bytes(trimmed)?.let { v4 ->
            return if (isPublicIpv4Bytes(v4)) {
                NormalizedIp(
                    canonical = v4.joinToString(".") { (it.toInt() and 0xFF).toString() },
                    family = IpFamily.IPV4
                )
            } else {
                null
            }
        }
        parseIpv6Bytes(trimmed)?.let { v6 ->
            extractIpv4MappedBytes(v6)?.let { mappedV4 ->
                return if (isPublicIpv4Bytes(mappedV4)) {
                    NormalizedIp(
                        canonical = mappedV4.joinToString(".") { (it.toInt() and 0xFF).toString() },
                        family = IpFamily.IPV4
                    )
                } else {
                    null
                }
            }
            return if (isPublicIpv6Bytes(v6)) {
                NormalizedIp(
                    canonical = formatCanonicalIpv6(v6),
                    family = IpFamily.IPV6
                )
            } else {
                null
            }
        }
        return null
    }

    fun isValidIpv4(ip: String): Boolean = isPublicIpv4(ip)

    fun isIpv4Address(ip: String): Boolean = normalizePublicIp(ip)?.family == IpFamily.IPV4

    fun isValidIp(ip: String): Boolean = normalizePublicIp(ip) != null

    fun cleanCountryName(name: String): String {
        val trimmed = name.trim()
        val cleaned = if (trimmed.startsWith("The ", ignoreCase = true)) {
            trimmed.substring(4).trim()
        } else {
            trimmed
        }
        return if (cleaned.isNotBlank()) cleaned else "Unknown"
    }

    private val CANONICAL_COUNTRY_NAMES: Map<String, String> = mapOf(
        "tr" to "Turkey",
        "ir" to "Iran",
        "ru" to "Russia",
        "kr" to "South Korea",
        "kp" to "North Korea",
        "tw" to "Taiwan",
        "vn" to "Vietnam",
        "sy" to "Syria",
        "la" to "Laos",
        "bo" to "Bolivia",
        "ve" to "Venezuela",
        "md" to "Moldova",
        "tz" to "Tanzania",
        "ps" to "Palestine",
        "ci" to "Ivory Coast",
        "cw" to "Curacao"
    )

    private val COUNTRY_NAME_ALIASES: Map<String, String> = mapOf(
        "türkiye" to "tr",
        "turkiye" to "tr",
        "turkey" to "tr",
        "ivory coast" to "ci",
        "côte d'ivoire" to "ci",
        "côte d’ivoire" to "ci",
        "cote d'ivoire" to "ci",
        "curaçao" to "cw",
        "curacao" to "cw",
        "iran" to "ir",
        "russia" to "ru",
        "south korea" to "kr",
        "north korea" to "kp",
        "taiwan" to "tw",
        "vietnam" to "vn",
        "viet nam" to "vn",
        "syria" to "sy",
        "laos" to "la",
        "bolivia" to "bo",
        "venezuela" to "ve",
        "moldova" to "md",
        "tanzania" to "tz",
        "palestine" to "ps"
    )

    fun resolveCountryName(countryCode: String): String {
        val normalized = BundledFlags.normalizeCode(countryCode) ?: return ""
        CANONICAL_COUNTRY_NAMES[normalized]?.let { return it }
        val display = Locale("", normalized.uppercase(Locale.US)).getDisplayCountry(Locale.ENGLISH)
        val cleaned = cleanCountryName(display)
        return if (cleaned.isNotBlank() && !cleaned.equals(normalized, ignoreCase = true) && cleaned != "Unknown") {
            cleaned
        } else {
            normalized.uppercase(Locale.US)
        }
    }

    fun normalizeCountryName(countryCode: String?, rawName: String): String {
        val code = countryCode?.let { BundledFlags.normalizeCode(it) }
        if (code != null) {
            CANONICAL_COUNTRY_NAMES[code]?.let { return it }
        }
        val cleaned = cleanCountryName(rawName)
        if (cleaned != "Unknown") {
            COUNTRY_NAME_ALIASES[cleaned.lowercase(Locale.ROOT)]?.let { CANONICAL_COUNTRY_NAMES[it] }?.let { return it }
            return cleaned
        }
        return code?.let { resolveCountryName(it) }?.ifBlank { "Unknown" } ?: "Unknown"
    }

    fun resolveCountryCode(rawCode: String, countryName: String): String {
        val normalized = BundledFlags.normalizeCode(rawCode)
        if (normalized != null) {
            return normalized
        }
        if (countryName.isNotBlank() && countryName != "Unknown") {
            COUNTRY_NAME_ALIASES[cleanCountryName(countryName).lowercase(Locale.ROOT)]
                ?.let { BundledFlags.normalizeCode(it) }
                ?.let { return it }
            val match = Locale.getISOCountries().firstOrNull { iso ->
                val loc = Locale("", iso)
                loc.displayCountry.equals(countryName, ignoreCase = true) ||
                    loc.getDisplayCountry(Locale.ENGLISH).equals(countryName, ignoreCase = true)
            }
            val normalizedMatch = match?.let { BundledFlags.normalizeCode(it) }
            if (normalizedMatch != null) return normalizedMatch
        }
        return "un"
    }

    fun selectConsensusResult(orderedCandidates: List<GeoIpResult>): GeoIpResult? {
        val ipv4Candidates = orderedCandidates.filter { isIpv4Address(it.ip) }
        val effectivePool = if (ipv4Candidates.isNotEmpty()) ipv4Candidates else orderedCandidates
        if (effectivePool.isEmpty()) return null
        if (effectivePool.size == 1) return effectivePool.first()

        val validCandidates = effectivePool.filter { BundledFlags.normalizeCode(it.countryCode) != null }
        if (validCandidates.isEmpty()) {
            return effectivePool.first()
        }

        val votes = mutableMapOf<String, Int>()
        for (c in validCandidates) {
            val code = BundledFlags.normalizeCode(c.countryCode) ?: continue
            votes[code] = (votes[code] ?: 0) + 1
        }

        val maxVotes = votes.values.maxOrNull() ?: 0
        if (maxVotes >= 2) {
            val winningCodes = votes.filter { it.value == maxVotes }.keys
            val matching = effectivePool.filter { BundledFlags.normalizeCode(it.countryCode) in winningCodes }
            return matching.firstOrNull { it.countryName.isNotBlank() && it.countryName != "Unknown" }
                ?: matching.first()
        }

        return effectivePool.firstOrNull {
            BundledFlags.normalizeCode(it.countryCode) != null && it.countryName.isNotBlank() && it.countryName != "Unknown"
        }
            ?: effectivePool.firstOrNull { BundledFlags.normalizeCode(it.countryCode) != null }
            ?: effectivePool.first()
    }

    private data class ParsedRaw(
        val ip: String,
        val rawCode: String,
        val country: String
    )

    fun parseResponse(url: String, responseBody: String): GeoIpResult? {
        return try {
            val providerId = providerIdForUrl(url) ?: return null
            val trimmedBody = responseBody.trim()
            if (trimmedBody.isEmpty() || !trimmedBody.startsWith("{")) return null
            val json = JSONObject(trimmedBody)

            val rawParsed = when (providerId) {
                "ipinfo" -> {
                    if (json.optBoolean("bogon", false)) return null
                    val ip = json.optString("ip", "").trim()
                    val rawCode = json.optString("country", "un")
                    val rawCountry = resolveCountryName(rawCode)
                    ParsedRaw(ip, rawCode, rawCountry)
                }
                "ipwho" -> {
                    if (json.has("success") && !json.optBoolean("success", true)) return null
                    val ip = json.optString("ip", "").trim()
                    val rawCode = json.optString("country_code", "un")
                    val rawCountry = json.optString("country", "")
                    ParsedRaw(ip, rawCode, rawCountry)
                }
                "ipsb" -> {
                    val ip = json.optString("ip", "").trim()
                    val rawCode = json.optString("country_code", "un")
                    val rawCountry = json.optString("country", "")
                    ParsedRaw(ip, rawCode, rawCountry)
                }
                "ifconfig" -> {
                    val ip = json.optString("ip", "").trim()
                    val rawCode = json.optString("country_iso", json.optString("country_code", "un"))
                    val rawCountry = json.optString("country", "")
                    ParsedRaw(ip, rawCode, rawCountry)
                }
                "freeipapi" -> {
                    val ip = json.optString("ipAddress", json.optString("ip", "")).trim()
                    val rawCode = json.optString("countryCode", json.optString("country_code", "un"))
                    val rawCountry = json.optString("countryName", json.optString("country", ""))
                    ParsedRaw(ip, rawCode, rawCountry)
                }
                else -> return null
            }

            val normalizedIp = normalizePublicIp(rawParsed.ip) ?: return null

            val rawCode = rawParsed.rawCode.trim()
            val countryCode = resolveCountryCode(rawCode, rawParsed.country)
            val country = normalizeCountryName(countryCode, rawParsed.country)

            GeoIpResult(
                ip = normalizedIp.canonical,
                countryCode = countryCode,
                countryName = country,
                providerId = providerId,
                ipFamily = normalizedIp.family
            )
        } catch (_: Exception) {
            null
        }
    }
}
