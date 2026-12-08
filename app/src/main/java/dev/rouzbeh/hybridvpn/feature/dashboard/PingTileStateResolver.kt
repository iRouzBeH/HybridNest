package dev.rouzbeh.hybridvpn.feature.dashboard

/**
 * Display states for the Dashboard live Ping tile.
 */
enum class PingTileStatus {
    IDLE,
    TESTING,
    MEASURED,
    RETRY
}

data class PingTileUiState(
    val status: PingTileStatus,
    val label: String,
    val latencyMs: Int? = null
)

/**
 * Resolves the live Ping tile UI state strictly from connection state, Kill Switch status,
 * and the current ping result string so stale or failed results never masquerade as idle/valid.
 */
object PingTileStateResolver {
    fun resolve(
        isConnected: Boolean,
        isKillSwitchWaiting: Boolean,
        pingResult: String?
    ): PingTileUiState {
        if (!isConnected || isKillSwitchWaiting) {
            return PingTileUiState(status = PingTileStatus.IDLE, label = "Ping")
        }
        val trimmed = pingResult?.trim()
        if (trimmed.isNullOrEmpty()) {
            return PingTileUiState(status = PingTileStatus.IDLE, label = "Ping")
        }
        if (trimmed.contains("Testing", ignoreCase = true)) {
            return PingTileUiState(status = PingTileStatus.TESTING, label = "Testing")
        }
        val numericValue = if (trimmed.startsWith("-")) {
            null
        } else {
            trimmed.filter { it.isDigit() }.toIntOrNull()
        }
        return if (numericValue != null && numericValue >= 0) {
            PingTileUiState(
                status = PingTileStatus.MEASURED,
                label = "${numericValue}ms",
                latencyMs = numericValue
            )
        } else {
            PingTileUiState(status = PingTileStatus.RETRY, label = "Try Again")
        }
    }
}
