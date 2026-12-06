package dev.rouzbeh.hybridvpn.feature.dashboard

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
            severity = classifySeverity(rawLine)
        )
    }

    internal fun classifySeverity(rawLine: String): LogSeverity {
        val lower = rawLine.lowercase()
        return when {
            errorKeywords.any { lower.contains(it) } -> LogSeverity.ERROR
            warningKeywords.any { lower.contains(it) } -> LogSeverity.WARNING
            connectedWordRegex.containsMatchIn(lower) ||
                successKeywords.any { lower.contains(it) } -> LogSeverity.SUCCESS
            routingDnsKeywords.any { lower.contains(it) } -> LogSeverity.ROUTING_DNS
            lifecycleKeywords.any { lower.contains(it) } -> LogSeverity.LIFECYCLE
            else -> LogSeverity.INFO
        }
    }
}
