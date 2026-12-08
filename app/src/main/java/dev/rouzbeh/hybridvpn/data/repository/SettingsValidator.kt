package dev.rouzbeh.hybridvpn.data.repository

import java.net.URI
import java.net.URL
import java.util.Locale

/**
 * Pure JVM-testable input validator and sanitizer for protocol and feature settings.
 */
object SettingsValidator {

    const val DEFAULT_SUB_USER_AGENT = "v2rayNG/1.8.23"

    /**
     * Validates a strict IPv4 literal (4 decimal octets 0..255, no leading zeros on multi-digit
     * octets, no whitespace, commas, or ports).
     */
    fun isValidIpv4(value: String): Boolean {
        if (value.isEmpty() || value.any { it.isWhitespace() || it.isISOControl() }) {
            return false
        }
        val parts = value.split('.')
        if (parts.size != 4) return false
        for (part in parts) {
            if (part.isEmpty() || part.length > 3) return false
            if (!part.all { it in '0'..'9' }) return false
            if (part.length > 1 && part[0] == '0') return false
            val octet = part.toIntOrNull() ?: return false
            if (octet !in 0..255) return false
        }
        return true
    }

    /**
     * Validates an Xray DNS server address:
     * - `"localhost"` (case-insensitive) or strict IPv4 literal
     * - `tcp://<ipv4>[:port]` or `tcp+local://<ipv4>[:port]`
     * - `https://<host>[:port][/path]`, `https+local://...`, `quic://...`, `quic+local://...`
     */
    fun isValidXrayDnsAddress(value: String): Boolean {
        if (value.isEmpty() || value.any { it.isWhitespace() || it.isISOControl() }) {
            return false
        }
        if (value.equals("localhost", ignoreCase = true) || isValidIpv4(value)) {
            return true
        }

        val lower = value.lowercase(Locale.ROOT)
        val tcpPrefix = when {
            lower.startsWith("tcp://") -> "tcp://"
            lower.startsWith("tcp+local://") -> "tcp+local://"
            else -> null
        }
        if (tcpPrefix != null) {
            val rest = value.substring(tcpPrefix.length)
            if (rest.isEmpty() || rest.contains('/') || rest.contains('@') || rest.contains('?')) {
                return false
            }
            val colonCount = rest.count { it == ':' }
            if (colonCount > 1) return false
            val host = if (colonCount == 1) rest.substringBefore(':') else rest
            if (!isValidIpv4(host)) return false
            if (colonCount == 1) {
                val portStr = rest.substringAfter(':')
                if (!isValidPort(portStr)) return false
            }
            return true
        }

        val uriPrefix = when {
            lower.startsWith("https://") -> "https://"
            lower.startsWith("https+local://") -> "https+local://"
            lower.startsWith("quic://") -> "quic://"
            lower.startsWith("quic+local://") -> "quic+local://"
            else -> null
        }
        if (uriPrefix != null) {
            val rest = value.substring(uriPrefix.length)
            val authority = rest.substringBefore('/')
            if (authority.isEmpty() || authority.contains('@') || authority.contains('?')) {
                return false
            }
            val colonCount = authority.count { it == ':' }
            if (colonCount > 1) return false
            val host = if (colonCount == 1) authority.substringBefore(':') else authority
            if (colonCount == 1) {
                val portStr = authority.substringAfter(':')
                if (!isValidPort(portStr)) return false
            }
            return isValidIpv4(host) || isValidHostname(host)
        }

        return false
    }

    /**
     * Validates an HTTP or HTTPS URL with a non-blank host, optional valid port, and no whitespace
     * or control characters.
     */
    fun isValidHttpUrl(value: String): Boolean {
        if (value.isEmpty() || value.any { it.isWhitespace() || it.isISOControl() }) {
            return false
        }
        return runCatching {
            val uri = URI(value)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme != "http" && scheme != "https") return@runCatching false
            val host = uri.host
            if (host.isNullOrBlank()) return@runCatching false
            if (uri.port != -1 && uri.port !in 1..65535) return@runCatching false
            URL(value)
            true
        }.getOrDefault(false)
    }

    /**
     * Strips CR, LF, and ISO control characters, trims, caps length at 256 chars, and returns
     * [defaultValue] if empty.
     */
    fun sanitizeUserAgent(value: String, defaultValue: String = DEFAULT_SUB_USER_AGENT): String {
        val cleaned = value
            .filter { ch -> ch != '\r' && ch != '\n' && !ch.isISOControl() }
            .trim()
            .take(256)
        return cleaned.ifEmpty { defaultValue }
    }

    private fun isValidPort(portStr: String): Boolean {
        if (portStr.isEmpty() || !portStr.all { it in '0'..'9' }) return false
        val port = portStr.toIntOrNull() ?: return false
        return port in 1..65535
    }

    private fun isValidHostname(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        val labels = host.split('.')
        if (labels.any { it.isEmpty() || it.length > 63 }) return false
        for (label in labels) {
            if (label.startsWith('-') || label.endsWith('-')) return false
            if (!label.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' }) {
                return false
            }
        }
        // Reject all-numeric hosts that failed strict IPv4 validation (e.g. 999.999.999.999 or 12345).
        val hasNonNumericLabel = labels.any { label -> label.any { it !in '0'..'9' } }
        return hasNonNumericLabel && (labels.size > 1 || host.equals("localhost", ignoreCase = true))
    }
}
