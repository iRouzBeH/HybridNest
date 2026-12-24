package dev.rouzbeh.hybridvpn.feature.dashboard

import java.util.Locale

/**
 * Semantic classification for redacted VPN log lines rendered in [LiveLogFullScreen].
 */
enum class LogSeverity {
    ERROR,
    WARNING,
    SUCCESS,
    ROUTING_DNS,
    LIFECYCLE,
    INFO
}

/**
 * Structured representation of a single live log line with extracted timestamp and session tag.
 */
data class ParsedLogLine(
    val timestamp: String?,
    val sessionTag: String?,
    val message: String,
    val severity: LogSeverity
)

/**
 * Pure-Kotlin parser and semantic severity classifier for VPN/core log streams.
 */
object LiveLogStyling {
    private val timestampPrefixRegex = Regex("^\\[(\\d{2}:\\d{2}:\\d{2})\\]\\s*")
    private val sessionPrefixRegex = Regex("^\\[(\\d+)\\]\\s*")
    private val xrayTimestampPrefixRegex = Regex("^\\d{4}/\\d{2}/\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?\\s+")
    private val logcatPrefixRegex = Regex("^[VDIWEFA]/[^\\(\\s:]+\\s*\\(\\s*\\d+\\s*\\):\\s*")
    private val explicitErrorPrefixRegex = Regex("^(?:\\[(?:fatal|error)\\]|(?:fatal|error)\\b\\s*:?|[EF]/)")
    private val explicitWarningPrefixRegex = Regex("^(?:\\[(?:warning|warn)\\]|(?:warning|warn)\\b\\s*:?|W/)")
    private val explicitInfoPrefixRegex = Regex("^(?:\\[(?:info|debug)\\]|[IDV]/)")
    private val connectedWordRegex = Regex("\\bconnected\\b")

    private val errorKeywords = listOf(
        "error",
        "fail",
        "failed",
        "fatal",
        "exception",
        "refused",
        "unable to resolve",
        "crash",
        "denied",
        "invalid"
    )

    private val warningKeywords = listOf(
        "[warning]",
        "warn",
        "degraded",
        "waiting for network",
        "timeout",
        "retry",
        "lost",
        "fallback"
    )

    private val successKeywords = listOf(
        "verified",
        "successfully",
        "http 204",
        "dns ok",
        "tcp ok",
        "ready"
    )

    private val routingDnsKeywords = listOf(
        "tun-in",
        "dns-out",
        "http-in",
        "socks-in",
        "-> proxy",
        "-> direct",
        "diag:",
        "dns=",
        "mtu=",
        "route"
    )

    private val lifecycleKeywords = listOf(
        "stop action",
        "disconnect",
        "teardown",
        "cancel",
        "starting core",
        "initializing core",
        "reconnecting"
    )

    /**
     * Parses [rawLine] into an optional `[HH:mm:ss]` timestamp, optional `[<digits>]` session tag,
     * remaining message text, and a deterministic [LogSeverity].
     */
    fun parse(rawLine: String): ParsedLogLine {
        var remaining = rawLine
        val timestampMatch = timestampPrefixRegex.find(remaining)
        val timestamp = timestampMatch?.groupValues?.getOrNull(1)
        if (timestampMatch != null) {
            remaining = remaining.substring(timestampMatch.range.last + 1)
        }

        val sessionMatch = sessionPrefixRegex.find(remaining)
        val sessionTag = sessionMatch?.groupValues?.getOrNull(1)
        if (sessionMatch != null) {
            remaining = remaining.substring(sessionMatch.range.last + 1)
        }

        val message = remaining.trimStart().ifEmpty {
            if (timestamp == null && sessionTag == null) rawLine else ""
        }

        return ParsedLogLine(
            timestamp = timestamp,
            sessionTag = sessionTag,
            message = message,
            severity = classifySeverity(message.ifEmpty { rawLine })
        )
    }

    internal fun classifySeverity(rawLine: String): LogSeverity {
        val body = stripPrefixesForClassification(rawLine)
        val lower = body.lowercase(Locale.US)

        // Explicit structured severity prefixes take precedence over loose substring matching
        // (for example, "[Warning] common/errors: ..." is a warning even though its package
        // path contains "errors", while "[Error] ... warning ..." remains an error).
        if (explicitErrorPrefixRegex.containsMatchIn(lower)) {
            return LogSeverity.ERROR
        }
        if (explicitWarningPrefixRegex.containsMatchIn(lower)) {
            return LogSeverity.WARNING
        }

        // Normal diagnostic-start status messages remain neutral even if they mention "disconnect".
        if (lower.startsWith("connectivity check starting")) {
            return LogSeverity.INFO
        }

        val bodyWithoutInfoPrefix = if (explicitInfoPrefixRegex.containsMatchIn(lower)) {
            // Preserve heuristic detection on untagged payload errors/successes inside [Info] lines,
            // while avoiding letting an explicit [Info] tag block genuine runtime outcomes.
            lower.replaceFirst(explicitInfoPrefixRegex, "").trimStart()
        } else {
            lower
        }

        return when {
            errorKeywords.any { bodyWithoutInfoPrefix.contains(it) } -> LogSeverity.ERROR
            warningKeywords.any { bodyWithoutInfoPrefix.contains(it) } -> LogSeverity.WARNING
            connectedWordRegex.containsMatchIn(bodyWithoutInfoPrefix) ||
                successKeywords.any { bodyWithoutInfoPrefix.contains(it) } -> LogSeverity.SUCCESS
            routingDnsKeywords.any { bodyWithoutInfoPrefix.contains(it) } -> LogSeverity.ROUTING_DNS
            lifecycleKeywords.any { bodyWithoutInfoPrefix.contains(it) } -> LogSeverity.LIFECYCLE
            else -> LogSeverity.INFO
        }
    }

    private fun stripPrefixesForClassification(rawLine: String): String {
        var remaining = rawLine.trimStart()
        timestampPrefixRegex.find(remaining)?.let {
            remaining = remaining.substring(it.range.last + 1).trimStart()
        }
        sessionPrefixRegex.find(remaining)?.let {
            remaining = remaining.substring(it.range.last + 1).trimStart()
        }
        logcatPrefixRegex.find(remaining)?.let {
            remaining = remaining.substring(it.range.last + 1).trimStart()
        }
        xrayTimestampPrefixRegex.find(remaining)?.let {
            remaining = remaining.substring(it.range.last + 1).trimStart()
        }
        return remaining
    }
}
