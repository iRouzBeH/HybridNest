package dev.rouzbeh.hybridvpn.service

/**
 * Pure JVM-testable gate for foreground VPN notification updates.
 * Suppresses updates while the screen is non-interactive, deduplicates
 * identical (title, content) payloads, and enforces a minimum interval
 * between routine traffic updates.
 */
class NotificationUpdateGate(
    private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS
) {
    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 2500L
    }

    private var lastTitle: String? = null
    private var lastContent: String? = null
    private var lastNotifiedAtMs: Long? = null

    @Synchronized
    fun reset() {
        lastTitle = null
        lastContent = null
        lastNotifiedAtMs = null
    }

    /**
     * Records the initial foreground notification posted via startForeground()
     * so an immediate identical state emission is deduplicated, while leaving
     * lastNotifiedAtMs null so the first distinct state change is not throttled.
     */
    @Synchronized
    fun recordInitial(title: String, content: String) {
        lastTitle = title
        lastContent = content
        lastNotifiedAtMs = null
    }

    @Synchronized
    fun shouldNotify(
        title: String,
        content: String,
        isScreenInteractive: Boolean,
        nowMs: Long,
        bypassIntervalThrottle: Boolean = false
    ): Boolean {
        if (!isScreenInteractive) return false
        if (title == lastTitle && content == lastContent) return false
        val prevTime = lastNotifiedAtMs
        if (!bypassIntervalThrottle && prevTime != null && (nowMs - prevTime) < minIntervalMs) {
            return false
        }
        lastTitle = title
        lastContent = content
        lastNotifiedAtMs = nowMs
        return true
    }
}
