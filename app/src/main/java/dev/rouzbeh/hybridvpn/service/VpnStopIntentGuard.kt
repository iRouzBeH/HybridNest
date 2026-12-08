package dev.rouzbeh.hybridvpn.service

/**
 * Pure guards for stop/reconnect intent handling in [HybridVpnService].
 */
object VpnStopIntentGuard {
    fun shouldIgnoreStopIntent(targetSessionId: Long, currentSessionId: Long): Boolean {
        return targetSessionId > 0L && currentSessionId > 0L && targetSessionId != currentSessionId
    }

    fun resolveStopTransitionState(
        preStopState: ConnectionState,
        isReconnectStop: Boolean
    ): ConnectionState {
        return when {
            isReconnectStop || preStopState == ConnectionState.RECONNECTING -> ConnectionState.RECONNECTING
            preStopState == ConnectionState.CANCELING || preStopState == ConnectionState.CONNECTING -> ConnectionState.CANCELING
            else -> ConnectionState.DISCONNECTING
        }
    }
}
