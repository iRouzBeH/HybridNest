package dev.rouzbeh.hybridvpn.service

/**
 * Pure-Kotlin state machine tracking underlying non-VPN internet networks for an
 * active VPN session. Determines when the service should hold the TUN in
 * waiting-for-network mode (in-session kill-switch) or trigger a reconnect on
 * recovery / Wi-Fi-cellular handover.
 */
class NetworkRecoveryTracker {

    enum class RecoveryAction {
        NONE,
        ENTER_WAITING,
        RECONNECT
    }

    private val lock = Any()
    private val availableNetworks = LinkedHashSet<Long>()
    private var baselineNetworkHandle: Long? = null

    @Volatile
    private var waitingForNetwork: Boolean = false

    val isWaitingForNetwork: Boolean
        get() = waitingForNetwork

    /** Resets all tracked network handles and waiting state between sessions. */
    fun reset() {
        synchronized(lock) {
            availableNetworks.clear()
            baselineNetworkHandle = null
            waitingForNetwork = false
        }
    }

    /** Records an available underlying internet network and returns the recovery action. */
    fun onNetworkAvailable(networkHandle: Long): RecoveryAction {
        synchronized(lock) {
            availableNetworks.add(networkHandle)
            if (waitingForNetwork) {
                waitingForNetwork = false
                baselineNetworkHandle = networkHandle
                return RecoveryAction.RECONNECT
            }
            val baseline = baselineNetworkHandle
            if (baseline == null) {
                baselineNetworkHandle = networkHandle
                return RecoveryAction.NONE
            }
            if (networkHandle != baseline) {
                baselineNetworkHandle = networkHandle
                return RecoveryAction.RECONNECT
            }
            return RecoveryAction.NONE
        }
    }

    /** Records loss of an underlying internet network and returns the recovery action. */
    fun onNetworkLost(networkHandle: Long): RecoveryAction {
        synchronized(lock) {
            availableNetworks.remove(networkHandle)
            if (availableNetworks.isEmpty()) {
                baselineNetworkHandle = null
                return if (!waitingForNetwork) {
                    waitingForNetwork = true
                    RecoveryAction.ENTER_WAITING
                } else {
                    RecoveryAction.NONE
                }
            }
            if (baselineNetworkHandle == networkHandle) {
                baselineNetworkHandle = availableNetworks.last()
                return RecoveryAction.RECONNECT
            }
            return RecoveryAction.NONE
        }
    }
}
