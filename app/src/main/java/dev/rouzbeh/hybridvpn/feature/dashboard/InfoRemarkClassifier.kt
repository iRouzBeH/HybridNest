package dev.rouzbeh.hybridvpn.feature.dashboard

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

internal data class InfoPiece(
    val volumeValues: List<String>,   // in the order written, e.g. ["5.40 GB", "10.00 GB"]
    val timeAmount: Int?,             // primary time amount (days or hours)
    val timeUnit: String?,            // "day" or "hour"
    val extraHours: Int? = null,      // optional hours component for compound durations like "25D,9H"
    val isoDate: String? = null,      // optional YYYY-MM-DD expiry date
    val isRemainingOnly: Boolean = false
) {
    val hasTime: Boolean
        get() = timeAmount != null || !isoDate.isNullOrBlank()
}

enum class SubscriptionBannerSource {
    HTTP_HEADER,
    REMARK_FALLBACK
}

data class SubscriptionBannerMeta(
    val usedStr: String? = null,
    val totalStr: String? = null,
    val remainingStr: String? = null,
    val usageFraction: Float? = null,
    val timeDisplay: String? = null,
    val isExpired: Boolean = false,
    val isUnlimitedTraffic: Boolean = false,
    val source: SubscriptionBannerSource = SubscriptionBannerSource.REMARK_FALLBACK
)

internal object InfoRemarkClassifier {
    // invisible chars: zero-width, bidi marks/controls, variation selectors (U+FE0F after emoji), NBSP, BOM
    private val INVISIBLE = Regex("[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFE00-\uFE0F\u00A0\uFEFF]")
    private val VOLUME = Regex("""(\d+(?:\.\d+)?)\s*(TB|GB|MB|KB|B)(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val COMPOUND_TIME = Regex("""(?<![A-Za-z0-9])(\d+)\s*[Dd]\s*[,/\s-]+\s*(\d+)\s*[Hh](?![A-Za-z0-9])""")
    private val ISO_DATE = Regex("""(?<!\d)(20\d{2}-(?:0[1-9]|1[0-2])-(?:0[1-9]|[12]\d|3[01]))(?!\d)""")
    private val TIME_WORD = Regex("""(\d+)\s*(days?|hours?|روز|ساعت)(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val TIME_MARKED_BEFORE = Regex("""(?:⏳|⌛|📅|📆|🗓|⏰|🕒)\s*(\d+)(?:\s*([DdHh])(?![A-Za-z]))?""")
    private val TIME_MARKED_AFTER = Regex("""(?<![A-Za-z0-9])(\d+)\s*([DdHh])(?![A-Za-z])\s*(?:⏳|⌛|📅|📆|🗓|⏰|🕒)""")
    private val SHORT_UNIT_TIME = Regex("""(?<![A-Za-z0-9])(\d+)\s*([Dd])(?![A-Za-z0-9])""")
    private val TIME_EMOJI = Regex("""[⏳⌛📅📆🗓⏰🕒]""")
    private val INFO_KEYWORDS = Regex(
        """\b(?:expire|expiry|exp|left|rem|remaining|traffic|data|used|total|days?|hours?|unlimited|expired)\b|روز|ساعت|حجم|انقضا|باقی|مانده""",
        RegexOption.IGNORE_CASE
    )
    private val REMAINING_HINT = Regex("""\b(?:left|rem|remaining)\b|باقی|مانده|📊""", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}_-]+")

    fun normalize(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(
                when (ch) {
                    in '\u06F0'..'\u06F9' -> '0' + (ch - '\u06F0')   // Persian digits
                    in '\u0660'..'\u0669' -> '0' + (ch - '\u0660')   // Arabic-Indic digits
                    '\u066B' -> '.'                                   // Arabic decimal separator
                    else -> ch
                }
            )
        }
        return SPACES.replace(INVISIBLE.replace(sb.toString(), ""), " ").trim()
    }

    /** Returns null when the remark is NOT an info-bearing entry. */
    fun classify(raw: String): InfoPiece? {
        val text = normalize(raw)
        if (text.isEmpty()) return null

        val volumes = VOLUME.findAll(text)
            .map { "${it.groupValues[1]} ${it.groupValues[2].uppercase(Locale.ROOT)}" }
            .toList()

        val compoundMatch = COMPOUND_TIME.find(text)
        val isoDateMatch = ISO_DATE.find(text)
        val wordMatch = TIME_WORD.find(text)
        val markedBeforeMatch = TIME_MARKED_BEFORE.find(text)
        val markedAfterMatch = TIME_MARKED_AFTER.find(text)
        val hasTimeEmoji = TIME_EMOJI.containsMatchIn(text)
        val shortUnitMatch = if (volumes.isNotEmpty() || hasTimeEmoji) SHORT_UNIT_TIME.find(text) else null

        var timeAmount: Int? = null
        var timeUnit: String? = null
        var extraHours: Int? = null
        var isoDate: String? = null
        var matchedTimeRegex: Regex? = null
        var explicitTimeMarker = false

        when {
            compoundMatch != null -> {
                val d = compoundMatch.groupValues[1].toIntOrNull()
                val h = compoundMatch.groupValues[2].toIntOrNull()
                if (d != null && h != null) {
                    timeAmount = d
                    timeUnit = "day"
                    extraHours = h
                    matchedTimeRegex = COMPOUND_TIME
                    explicitTimeMarker = true
                }
            }
            markedBeforeMatch != null -> {
                val n = markedBeforeMatch.groupValues[1].toIntOrNull()
                val unitChar = markedBeforeMatch.groupValues[2].lowercase(Locale.ROOT)
                if (n != null) {
                    timeAmount = n
                    timeUnit = if (unitChar == "h") "hour" else "day"
                    matchedTimeRegex = TIME_MARKED_BEFORE
                    explicitTimeMarker = true
                }
            }
            markedAfterMatch != null -> {
                val n = markedAfterMatch.groupValues[1].toIntOrNull()
                val unitChar = markedAfterMatch.groupValues[2].lowercase(Locale.ROOT)
                if (n != null) {
                    timeAmount = n
                    timeUnit = if (unitChar == "h") "hour" else "day"
                    matchedTimeRegex = TIME_MARKED_AFTER
                    explicitTimeMarker = true
                }
            }
            wordMatch != null -> {
                val n = wordMatch.groupValues[1].toIntOrNull()
                if (n != null) {
                    val w = wordMatch.groupValues[2].lowercase(Locale.ROOT)
                    timeAmount = n
                    timeUnit = if (w.startsWith("hour") || w == "ساعت") "hour" else "day"
                    matchedTimeRegex = TIME_WORD
                }
            }
            isoDateMatch != null -> {
                isoDate = isoDateMatch.groupValues[1]
                matchedTimeRegex = ISO_DATE
                explicitTimeMarker = true
            }
            shortUnitMatch != null -> {
                val n = shortUnitMatch.groupValues[1].toIntOrNull()
                if (n != null) {
                    timeAmount = n
                    timeUnit = "day"
                    matchedTimeRegex = SHORT_UNIT_TIME
                }
            }
        }

        val hasTime = timeAmount != null || isoDate != null
        if (volumes.isEmpty() && !hasTime) return null

        var residue = text.replace(VOLUME, " ")
        if (matchedTimeRegex != null) {
            residue = residue.replace(matchedTimeRegex, " ")
        }
        if (hasTime) {
            residue = residue
                .replace(TIME_WORD, " ")
                .replace(Regex("""\b(?:days?|hours?|روز|ساعت)\b""", RegexOption.IGNORE_CASE), " ")
        }
        residue = residue.replace(INFO_KEYWORDS, " ")

        val hasResidue = residue.any { it.isLetterOrDigit() }
        val residueWords = residue.split(NON_WORD)
            .map { it.trim('-', '_') }
            .filter { it.isNotEmpty() }
        val residueLooksLikeId = residueWords.size <= 1 && residueWords.all { w -> w.any { it.isDigit() } }

        val dualSignal = volumes.isNotEmpty() && hasTime
        val volumePairWithShortId = volumes.size >= 2 && residueWords.size <= 2 &&
            residueWords.all { w -> w.any { it.isDigit() } || w.length <= 4 }

        val isInfo = !hasResidue ||
            (residueLooksLikeId && (explicitTimeMarker || hasTimeEmoji || dualSignal || volumes.size >= 2)) ||
            dualSignal ||
            volumePairWithShortId

        if (!isInfo) return null

        val isRemainingOnly = volumes.size == 1 && (REMAINING_HINT.containsMatchIn(text) || hasTime)
        return InfoPiece(
            volumeValues = volumes,
            timeAmount = timeAmount,
            timeUnit = timeUnit,
            extraHours = extraHours,
            isoDate = isoDate,
            isRemainingOnly = isRemainingOnly
        )
    }

    /**
     * Returns a clean display name ending in `Config` when volume/time info was extracted
     * from [rawName], or `null` for ordinary server remarks.
     */
    fun formatInfoConfigDisplayName(rawName: String): String? {
        val piece = classify(rawName) ?: return null
        val hasVol = piece.volumeValues.isNotEmpty()
        val hasTime = piece.hasTime
        return when {
            hasVol && hasTime -> "Traffic & Expiry Config"
            hasVol -> "Traffic Info Config"
            hasTime -> "Expiry Info Config"
            else -> null
        }
    }

    fun formatTrafficBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe B"
        val kb = safe / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        if (gb < 1024.0) return String.format(Locale.US, "%.2f GB", gb)
        val tb = gb / 1024.0
        return String.format(Locale.US, "%.2f TB", tb)
    }

    fun parseVolumeToBytes(volStr: String): Double? {
        val match = VOLUME.find(volStr.trim()) ?: return null
        val num = match.groupValues[1].toDoubleOrNull() ?: return null
        val mult = when (match.groupValues[2].uppercase(Locale.ROOT)) {
            "B" -> 1.0
            "KB" -> 1024.0
            "MB" -> 1024.0 * 1024.0
            "GB" -> 1024.0 * 1024.0 * 1024.0
            "TB" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            else -> return null
        }
        return num * mult
    }

    fun resolveSubscriptionBannerMeta(
        headerMeta: SubscriptionHeaderMeta?,
        profileNames: List<String>,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): SubscriptionBannerMeta? {
        if (headerMeta != null && headerMeta.hasTrafficOrExpiry()) {
            return buildBannerFromHeader(headerMeta, nowEpochSec)
        }
        return buildBannerFromRemarks(profileNames, nowEpochSec)
    }

    private fun buildBannerFromHeader(
        meta: SubscriptionHeaderMeta,
        nowEpochSec: Long
    ): SubscriptionBannerMeta? {
        val used = meta.usedBytes
        val total = meta.totalBytes

        var usedStr: String? = null
        var totalStr: String? = null
        var usageFraction: Float? = null
        var isUnlimitedTraffic = false

        when {
            total != null && total > 0L -> {
                val u = (used ?: 0L).coerceAtLeast(0L)
                usedStr = formatTrafficBytes(u)
                totalStr = formatTrafficBytes(total)
                usageFraction = (u.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
            }
            total == 0L -> {
                isUnlimitedTraffic = true
                if (used != null && used > 0L) {
                    usedStr = formatTrafficBytes(used)
                }
            }
            used != null -> {
                usedStr = formatTrafficBytes(used)
            }
        }

        var timeDisplay: String? = null
        var isExpired = false
        val expire = meta.expireEpochSec
        if (expire != null) {
            when {
                expire == 0L -> {
                    timeDisplay = "Unlimited"
                }
                expire <= nowEpochSec -> {
                    timeDisplay = "Expired"
                    isExpired = true
                }
                else -> {
                    val diffSec = expire - nowEpochSec
                    val totalHours = diffSec / 3600L
                    val days = diffSec / 86400L
                    val remHours = (diffSec % 86400L) / 3600L
                    timeDisplay = when {
                        diffSec < 86400L -> {
                            val h = totalHours.coerceAtLeast(1L)
                            if (h == 1L) "1 Hour" else "$h Hours"
                        }
                        days <= 90L -> {
                            if (remHours > 0L) "${days}d ${remHours}h"
                            else if (days == 1L) "1 Day" else "$days Days"
                        }
                        else -> {
                            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                                timeZone = TimeZone.getTimeZone("UTC")
                            }
                            sdf.format(Date(expire * 1000L))
                        }
                    }
                }
            }
        }

        if (usedStr == null && totalStr == null && !isUnlimitedTraffic && timeDisplay == null) {
            return null
        }

        return SubscriptionBannerMeta(
            usedStr = usedStr,
            totalStr = totalStr,
            remainingStr = null,
            usageFraction = usageFraction,
            timeDisplay = timeDisplay,
            isExpired = isExpired,
            isUnlimitedTraffic = isUnlimitedTraffic,
            source = SubscriptionBannerSource.HTTP_HEADER
        )
    }

    private fun buildBannerFromRemarks(
        profileNames: List<String>,
        nowEpochSec: Long
    ): SubscriptionBannerMeta? {
        if (profileNames.isEmpty()) return null
        val pieces = profileNames.mapNotNull { classify(it) }
        if (pieces.isEmpty()) return null

        val pairVolPiece = pieces.firstOrNull { it.volumeValues.size >= 2 }
        val singleVolPiece = if (pairVolPiece == null) pieces.firstOrNull { it.volumeValues.isNotEmpty() } else null
        val timePiece = pieces.firstOrNull { it.hasTime }

        var usedStr: String? = null
        var totalStr: String? = null
        var remainingStr: String? = null
        var usageFraction: Float? = null

        if (pairVolPiece != null) {
            usedStr = pairVolPiece.volumeValues[0]
            totalStr = pairVolPiece.volumeValues[1]
            val usedBytes = parseVolumeToBytes(usedStr)
            val totalBytes = parseVolumeToBytes(totalStr)
            if (usedBytes != null && totalBytes != null && totalBytes > 0.0) {
                usageFraction = (usedBytes / totalBytes).toFloat().coerceIn(0f, 1f)
            }
        } else if (singleVolPiece != null) {
            remainingStr = singleVolPiece.volumeValues[0]
        }

        var timeDisplay: String? = null
        var isExpired = false
        if (timePiece != null) {
            when {
                timePiece.isoDate != null -> {
                    timeDisplay = timePiece.isoDate
                    val parsedEpoch = parseUtcIsoDateEndEpoch(timePiece.isoDate)
                    if (parsedEpoch != null && parsedEpoch <= nowEpochSec) {
                        isExpired = true
                    }
                }
                timePiece.timeAmount != null -> {
                    val amount = timePiece.timeAmount
                    val extraH = timePiece.extraHours
                    if (extraH != null && timePiece.timeUnit == "day") {
                        timeDisplay = "${amount}d ${extraH}h"
                    } else if (timePiece.timeUnit == "hour") {
                        timeDisplay = if (abs(amount) == 1) "$amount Hour" else "$amount Hours"
                    } else {
                        timeDisplay = if (abs(amount) == 1) "$amount Day" else "$amount Days"
                    }
                }
            }
        }

        if (usedStr == null && totalStr == null && remainingStr == null && timeDisplay == null) {
            return null
        }

        return SubscriptionBannerMeta(
            usedStr = usedStr,
            totalStr = totalStr,
            remainingStr = remainingStr,
            usageFraction = usageFraction,
            timeDisplay = timeDisplay,
            isExpired = isExpired,
            isUnlimitedTraffic = false,
            source = SubscriptionBannerSource.REMARK_FALLBACK
        )
    }

    private fun parseUtcIsoDateEndEpoch(isoDate: String): Long? {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val date = sdf.parse(isoDate) ?: return null
            (date.time / 1000L) + 86399L
        } catch (_: Exception) {
            null
        }
    }
}

/** remarks MUST be in the subscription's original order. Returns (how many leading entries were consumed, merged info). */
internal fun mergeLeadingInfo(remarks: List<String>): Pair<Int, InfoPiece?> {
    var consumed = 0
    var volumes: List<String> = emptyList()
    var amount: Int? = null
    var unit: String? = null
    var extraHours: Int? = null
    var isoDate: String? = null
    for (r in remarks) {
        val p = InfoRemarkClassifier.classify(r) ?: break
        if (volumes.isEmpty() && p.volumeValues.isNotEmpty()) volumes = p.volumeValues
        if (amount == null && p.timeAmount != null) {
            amount = p.timeAmount
            unit = p.timeUnit
            extraHours = p.extraHours
        }
        if (isoDate == null && p.isoDate != null) {
            isoDate = p.isoDate
        }
        consumed++
    }
    return if (consumed == 0) {
        0 to null
    } else {
        consumed to InfoPiece(
            volumeValues = volumes,
            timeAmount = amount,
            timeUnit = unit,
            extraHours = extraHours,
            isoDate = isoDate
        )
    }
}

internal fun InfoPiece.toSubscriptionMeta(): SubscriptionMeta {
    val used = volumeValues.getOrNull(0) ?: ""
    val total = if (volumeValues.size > 1) volumeValues[1] else ""
    val usedGb = used.substringBefore(" ").toDoubleOrNull()
    val totalGb = total.substringBefore(" ").toDoubleOrNull()

    val timeUnitStr = when {
        timeAmount == null -> null
        timeUnit == "hour" -> if (timeAmount == 1) "Hour" else "Hours"
        else -> if (timeAmount == 1) "Day" else "Days"
    }
    val daysRawStr = if (timeAmount != null) "$timeAmount $timeUnitStr" else isoDate

    return SubscriptionMeta(
        usedStr = used,
        totalStr = total,
        usedGb = usedGb,
        totalGb = totalGb,
        daysLeft = timeAmount,
        daysRaw = daysRawStr,
        daysNum = timeAmount?.toString()
    )
}
