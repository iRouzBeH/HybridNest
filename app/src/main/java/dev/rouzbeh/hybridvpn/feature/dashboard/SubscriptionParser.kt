package dev.rouzbeh.hybridvpn.feature.dashboard

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.Locale

data class SubscriptionHeaderMeta(
    val uploadBytes: Long? = null,
    val downloadBytes: Long? = null,
    val totalBytes: Long? = null,
    val expireEpochSec: Long? = null,
    val profileTitle: String? = null,
    val updatedAtMs: Long = 0L
) {
    val usedBytes: Long?
        get() = if (uploadBytes != null || downloadBytes != null) {
            (uploadBytes ?: 0L).coerceAtLeast(0L) + (downloadBytes ?: 0L).coerceAtLeast(0L)
        } else {
            null
        }

    fun hasTrafficOrExpiry(): Boolean =
        uploadBytes != null || downloadBytes != null || totalBytes != null || expireEpochSec != null

    fun toJson(): JSONObject = JSONObject().apply {
        uploadBytes?.let { put("uploadBytes", it) }
        downloadBytes?.let { put("downloadBytes", it) }
        totalBytes?.let { put("totalBytes", it) }
        expireEpochSec?.let { put("expireEpochSec", it) }
        profileTitle?.takeIf { it.isNotBlank() }?.let { put("profileTitle", it) }
        put("updatedAtMs", updatedAtMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): SubscriptionHeaderMeta? {
            val upload = if (obj.has("uploadBytes") && !obj.isNull("uploadBytes")) obj.optLong("uploadBytes") else null
            val download = if (obj.has("downloadBytes") && !obj.isNull("downloadBytes")) obj.optLong("downloadBytes") else null
            val total = if (obj.has("totalBytes") && !obj.isNull("totalBytes")) obj.optLong("totalBytes") else null
            val expire = if (obj.has("expireEpochSec") && !obj.isNull("expireEpochSec")) obj.optLong("expireEpochSec") else null
            val title = if (obj.has("profileTitle") && !obj.isNull("profileTitle")) {
                obj.optString("profileTitle").trim().takeIf { it.isNotEmpty() }
            } else null
            val updatedAt = obj.optLong("updatedAtMs", 0L)
            val meta = SubscriptionHeaderMeta(
                uploadBytes = upload,
                downloadBytes = download,
                totalBytes = total,
                expireEpochSec = expire,
                profileTitle = title,
                updatedAtMs = updatedAt
            )
            return if (meta.hasTrafficOrExpiry() || meta.profileTitle != null) meta else null
        }
    }
}

data class ParsedSubscriptionItem(
    val name: String,
    val serverAddress: String,
    val isCustomJson: Boolean
)

/**
 * Pure-Kotlin parser for v2rayNG subscriptions, supporting:
 * - HTTP headers: `Subscription-Userinfo` and `Profile-Title` (plain & `base64:...`)
 * - Raw or Base64-encoded Xray JSON arrays / single Xray JSON objects (`CUSTOM`)
 * - Base64-encoded or raw share URI lists (`vless://`, `vmess://`, `trojan://`, `ss://`, `wireguard://`, `v2ray://`)
 */
object SubscriptionParser {

    val SUPPORTED_URI_PREFIXES = listOf(
        "vless://",
        "vmess://",
        "trojan://",
        "ss://",
        "wireguard://",
        "v2ray://"
    )

    private val BASE64_DECODE_TABLE = IntArray(128) { -1 }.apply {
        for (i in 0..25) {
            this['A'.code + i] = i
            this['a'.code + i] = i + 26
        }
        for (i in 0..9) {
            this['0'.code + i] = i + 52
        }
        this['+'.code] = 62
        this['-'.code] = 62
        this['/'.code] = 63
        this['_'.code] = 63
    }

    internal fun decodeBase64ToBytes(raw: String): ByteArray? {
        val stripped = buildString(raw.length) {
            for (ch in raw) {
                if (ch != '\r' && ch != '\n' && ch != ' ' && ch != '\t') {
                    append(ch)
                }
            }
        }
        if (stripped.isEmpty()) return null

        val withoutPadding = stripped.trimEnd('=')
        val padCount = stripped.length - withoutPadding.length
        if (padCount > 2 || withoutPadding.isEmpty() || withoutPadding.length % 4 == 1) return null

        val paddedLen = (withoutPadding.length + 3) / 4 * 4
        val padded = if (withoutPadding.length == paddedLen) {
            withoutPadding
        } else {
            withoutPadding + "=".repeat(paddedLen - withoutPadding.length)
        }

        val out = ByteArray((padded.length / 4) * 3)
        var outIdx = 0
        var i = 0
        while (i < padded.length) {
            val c0 = padded[i].code
            val c1 = padded[i + 1].code
            val c2 = padded[i + 2].code
            val c3 = padded[i + 3].code

            val v0 = if (c0 < 128) BASE64_DECODE_TABLE[c0] else -1
            val v1 = if (c1 < 128) BASE64_DECODE_TABLE[c1] else -1
            if (v0 < 0 || v1 < 0) return null

            val isPad2 = padded[i + 2] == '='
            val isPad3 = padded[i + 3] == '='
            if (isPad2 && !isPad3) return null

            val v2 = if (isPad2) 0 else if (c2 < 128) BASE64_DECODE_TABLE[c2] else -1
            val v3 = if (isPad3) 0 else if (c3 < 128) BASE64_DECODE_TABLE[c3] else -1
            if (v2 < 0 || v3 < 0) return null

            val triple = (v0 shl 18) or (v1 shl 12) or (v2 shl 6) or v3
            out[outIdx++] = ((triple shr 16) and 0xFF).toByte()
            if (!isPad2) {
                out[outIdx++] = ((triple shr 8) and 0xFF).toByte()
            }
            if (!isPad3) {
                out[outIdx++] = (triple and 0xFF).toByte()
            }
            i += 4
        }
        return out.copyOf(outIdx)
    }

    internal fun decodeBase64ToUtf8(raw: String): String? {
        val bytes = decodeBase64ToBytes(raw) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    fun parseUserinfoHeader(raw: String?): SubscriptionHeaderMeta? {
        if (raw.isNullOrBlank()) return null
        var upload: Long? = null
        var download: Long? = null
        var total: Long? = null
        var expire: Long? = null

        val parts = raw.split(';')
        for (part in parts) {
            val eqIdx = part.indexOf('=')
            if (eqIdx <= 0) continue
            val key = part.substring(0, eqIdx).trim().lowercase(Locale.ROOT)
            val valStr = part.substring(eqIdx + 1).trim()
            if (valStr.isEmpty()) continue
            val numeric = valStr.toLongOrNull()
                ?: valStr.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong()
                ?: continue
            if (numeric < 0L) continue
            when (key) {
                "upload" -> upload = numeric
                "download" -> download = numeric
                "total" -> total = numeric
                "expire" -> expire = numeric
            }
        }

        val meta = SubscriptionHeaderMeta(
            uploadBytes = upload,
            downloadBytes = download,
            totalBytes = total,
            expireEpochSec = expire
        )
        return if (meta.hasTrafficOrExpiry()) meta else null
    }

    fun parseProfileTitleHeader(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("base64:", ignoreCase = true)) {
            val encoded = trimmed.substring("base64:".length).trim()
            return decodeBase64ToUtf8(encoded)?.trim()?.takeIf { it.isNotEmpty() }
        }
        return trimmed
    }

    fun parseHeaders(
        headerFields: Map<String?, List<String>>,
        nowMs: Long = System.currentTimeMillis()
    ): SubscriptionHeaderMeta? {
        var userinfoRaw: String? = null
        var titleRaw: String? = null

        for ((key, values) in headerFields) {
            val k = key?.trim()?.lowercase(Locale.ROOT) ?: continue
            val firstVal = values.firstOrNull { it.isNotBlank() } ?: continue
            when (k) {
                "subscription-userinfo" -> if (userinfoRaw == null) userinfoRaw = firstVal
                "profile-title" -> if (titleRaw == null) titleRaw = firstVal
            }
        }

        val userinfo = parseUserinfoHeader(userinfoRaw)
        val title = parseProfileTitleHeader(titleRaw)
        if (userinfo == null && title == null) return null

        return (userinfo ?: SubscriptionHeaderMeta()).copy(
            profileTitle = title,
            updatedAtMs = nowMs
        )
    }

    fun parseBody(
        rawBody: String,
        fallbackNamePrefix: String = ""
    ): List<ParsedSubscriptionItem> {
        val trimmed = rawBody.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) return emptyList()

        // 1. Raw JSON (array or single object)
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            val jsonItems = tryParseCustomXrayJson(trimmed)
            if (jsonItems.isNotEmpty()) return jsonItems
        }

        // 2. Base64-decoded JSON or URI lines
        val decoded = decodeBase64ToUtf8(trimmed)
        if (decoded != null) {
            val decodedTrimmed = decoded.removePrefix("\uFEFF").trim()
            if (decodedTrimmed.startsWith("[") || decodedTrimmed.startsWith("{")) {
                val jsonItems = tryParseCustomXrayJson(decodedTrimmed)
                if (jsonItems.isNotEmpty()) return jsonItems
            }
            val decodedLines = parseUriLines(decodedTrimmed, fallbackNamePrefix)
            if (decodedLines.isNotEmpty()) return decodedLines
        }

        // 3. Fallback to raw URI lines
        return parseUriLines(trimmed, fallbackNamePrefix)
    }

    /** Identifies refresh responses safe to apply to an existing group. */
    internal fun validatedRefreshItems(rawBody: String, fallbackNamePrefix: String): List<ParsedSubscriptionItem> {
        val parsed = parseBody(rawBody, fallbackNamePrefix)
        val supported = parsed.filterNot {
            it.serverAddress.startsWith("ss://", ignoreCase = true) ||
                it.serverAddress.startsWith("v2ray://", ignoreCase = true)
        }
        // A provider can publish multiple client formats. Keep recognized unsupported
        // entries when supported entries are valid, but never replace a group solely with them.
        if (supported.isEmpty() || supported.any { !isStructurallyValid(it) }) return emptyList()
        return parsed
    }

    private fun isStructurallyValid(item: ParsedSubscriptionItem): Boolean = try {
        val address = item.serverAddress
        if (item.isCustomJson) {
            val outbounds = JSONObject(address).getJSONArray("outbounds")
            outbounds.length() > 0 && (0 until outbounds.length()).all {
                outbounds.optJSONObject(it)?.optString("protocol")?.isNotBlank() == true
            }
        } else when (address.substringBefore("://").lowercase(Locale.ROOT)) {
            "vless", "trojan" -> {
                val authority = address.substringAfter("://").substringBefore('#').substringBefore('?')
                val split = authority.lastIndexOf('@')
                val endpoint = authority.substring(split + 1)
                val host = if (endpoint.startsWith("[")) endpoint.substringAfter('[').substringBefore(']')
                else endpoint.substringBeforeLast(':')
                val port = if (endpoint.startsWith("[")) endpoint.substringAfter("]:", "") else endpoint.substringAfterLast(':', "")
                split > 0 && host.isNotBlank() && host.none(Char::isWhitespace) &&
                    (port.isEmpty() || (port.toIntOrNull() ?: 0) in 1..65535)
            }
            "vmess" -> {
                val payload = decodeBase64ToUtf8(address.substringAfter("://").substringBefore('#')).orEmpty()
                val json = JSONObject(payload)
                json.optString("add").isNotBlank() && json.optString("id").isNotBlank() &&
                    json.optInt("port", 443) in 1..65535
            }
            "wireguard" -> {
                dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.parse(address)
                true
            }
            else -> false
        }
    } catch (_: Exception) {
        false
    }

    private fun tryParseCustomXrayJson(text: String): List<ParsedSubscriptionItem> {
        val trimmed = text.trim()
        if (trimmed.startsWith("[")) {
            val arr = try {
                JSONArray(trimmed)
            } catch (_: Exception) {
                return emptyList()
            }
            val items = mutableListOf<ParsedSubscriptionItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (isXrayConfigObject(obj)) {
                    val remark = extractJsonRemark(obj) ?: "Custom Config #${items.size + 1}"
                    items.add(
                        ParsedSubscriptionItem(
                            name = remark,
                            serverAddress = obj.toString(),
                            isCustomJson = true
                        )
                    )
                }
            }
            return items
        }

        if (trimmed.startsWith("{")) {
            val obj = try {
                JSONObject(trimmed)
            } catch (_: Exception) {
                return emptyList()
            }
            if (isXrayConfigObject(obj)) {
                val remark = extractJsonRemark(obj) ?: "Custom Config #1"
                return listOf(
                    ParsedSubscriptionItem(
                        name = remark,
                        serverAddress = obj.toString(),
                        isCustomJson = true
                    )
                )
            }
        }
        return emptyList()
    }

    private fun isXrayConfigObject(obj: JSONObject): Boolean {
        val outbounds = obj.optJSONArray("outbounds") ?: return false
        return outbounds.length() > 0
    }

    private fun extractJsonRemark(obj: JSONObject): String? {
        val candidates = listOf("remarks", "remark", "ps")
        for (key in candidates) {
            val value = obj.optString(key, "").trim()
            if (value.isNotEmpty()) return value
        }
        return null
    }

    fun extractUriName(uri: String): String? {
        val trimmed = uri.trim()
        if (trimmed.startsWith("vmess://", ignoreCase = true)) {
            val b64 = trimmed.substring("vmess://".length).substringBefore('#')
            val decoded = decodeBase64ToUtf8(b64) ?: return null
            return try {
                JSONObject(decoded).optString("ps", "").trim().takeIf { it.isNotEmpty() }
            } catch (_: Exception) {
                null
            }
        }
        if (trimmed.contains('#')) {
            val rawFragment = trimmed.substringAfterLast('#')
            val decoded = try {
                URLDecoder.decode(rawFragment, "UTF-8")
            } catch (_: Exception) {
                rawFragment
            }.trim()
            return decoded.takeIf { it.isNotEmpty() }
        }
        return null
    }

    private fun parseUriLines(text: String, fallbackNamePrefix: String): List<ParsedSubscriptionItem> {
        val lines = text.lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() && SUPPORTED_URI_PREFIXES.any { prefix -> line.startsWith(prefix, ignoreCase = true) }
            }
        if (lines.isEmpty()) return emptyList()

        val prefix = fallbackNamePrefix.trim().ifBlank { "Server" }
        return lines.mapIndexed { index, line ->
            val extracted = extractUriName(line)
            val fallbackName = if (lines.size == 1 && fallbackNamePrefix.isNotBlank()) {
                prefix
            } else {
                "$prefix ${index + 1}"
            }
            ParsedSubscriptionItem(
                name = extracted ?: fallbackName,
                serverAddress = line,
                isCustomJson = false
            )
        }
    }
}
