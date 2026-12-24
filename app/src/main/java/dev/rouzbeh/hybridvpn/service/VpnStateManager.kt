package dev.rouzbeh.hybridvpn.service

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    DISCONNECTING,
    CANCELING,
    ERROR,
    IDLE,
    FAILED,
    CANCELLED;

    val isConnected: Boolean
        get() = this == CONNECTED

    val isConnectingState: Boolean
        get() = this == CONNECTING || this == RECONNECTING

    val isTerminal: Boolean
        get() = this == DISCONNECTED || this == IDLE || this == ERROR || this == FAILED || this == CANCELLED
}

enum class VpnProtocol(val title: String) {
    OpenConnect("OpenConnect"),
    V2rayNG("v2rayNG"),
    WireGuard("WireGuard")
}

sealed class DetailedState {
    object Ready : DetailedState()
    data class Connected(val activeProtocol: VpnProtocol) : DetailedState()
}

enum class IpConfidence {
    DETECTING,
    CONFIRMED,
    UNCONFIRMED,
    UNCERTAIN,
    UNAVAILABLE
}

enum class CountryConfidence {
    UNKNOWN,
    CONFIRMED,
    UNCONFIRMED
}

data class NetworkInfo(
    val ip: String = "Detecting...",
    val location: String = "Detecting...",
    val flagCode: String = "un",
    val ipConfidence: IpConfidence = IpConfidence.DETECTING,
    val countryConfidence: CountryConfidence = CountryConfidence.UNKNOWN
) {
    companion object {
        fun detecting(): NetworkInfo = NetworkInfo(
            ip = "Detecting...",
            location = "Detecting...",
            flagCode = "un",
            ipConfidence = IpConfidence.DETECTING,
            countryConfidence = CountryConfidence.UNKNOWN
        )

        fun unavailable(location: String = "Unavailable"): NetworkInfo = NetworkInfo(
            ip = "Unavailable",
            location = location,
            flagCode = "un",
            ipConfidence = IpConfidence.UNAVAILABLE,
            countryConfidence = CountryConfidence.UNKNOWN
        )

        fun uncertain(location: String = "Conflicting results"): NetworkInfo = NetworkInfo(
            ip = "Uncertain",
            location = location,
            flagCode = "un",
            ipConfidence = IpConfidence.UNCERTAIN,
            countryConfidence = CountryConfidence.UNKNOWN
        )
    }
}

object VpnStateManager {
    val vpnLogs =
        kotlinx.coroutines.flow.MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 1000)

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _detailedConnectionState = MutableStateFlow<DetailedState>(DetailedState.Ready)
    val detailedConnectionStateFlow: StateFlow<DetailedState> =
        _detailedConnectionState.asStateFlow()

    private val _selectionLocked = MutableStateFlow(false)
    val selectionLocked: StateFlow<Boolean> = _selectionLocked.asStateFlow()

    private val _networkInfo = MutableStateFlow(NetworkInfo())
    val networkInfo: StateFlow<NetworkInfo> = _networkInfo.asStateFlow()

    /**
     * Preserved across rapid disconnect/reconnect cycles so post-connect lookups
     * can reject pre-tunnel leak responses that still carry the user's real ISP IP.
     */
    @Volatile
    var lastKnownRealIp: String? = null

    /**
     * True when the tunnel is up but the OPTIONAL public connectivity check did
     * not fully verify (DNS/HTTP failure or inconclusive). NEVER fails the engine;
     * surfaces degraded diagnostics so the UI can warn without disconnecting.
     * Cleared on every transition out of CONNECTED and on new sessions.
     */
    private val _connectivityDegraded = MutableStateFlow(false)
    val connectivityDegraded: StateFlow<Boolean> = _connectivityDegraded.asStateFlow()

    private val _isWaitingForNetwork = MutableStateFlow(false)
    val isWaitingForNetwork: StateFlow<Boolean> = _isWaitingForNetwork.asStateFlow()

    /**
     * Set while a user/application-initiated cancellation is in progress for the
     * current session. While true, a native ERROR report is re-interpreted as the
     * expected result of that cancellation (OpenConnect mainloop returns -4 on
     * cancel) instead of a spurious engine failure. Consumed once.
     */
    @Volatile
    var intentionalCancelInFlight: Boolean = false
        private set

    private val _speed = MutableStateFlow(Pair("0 B", "0 B"))
    val speed: StateFlow<Pair<String, String>> = _speed.asStateFlow()

    private val _rawSpeed = MutableStateFlow(Pair(0L, 0L))
    val rawSpeed: StateFlow<Pair<Long, Long>> = _rawSpeed.asStateFlow()

    private var startRx = -1L
    private var startTx = -1L
    private val uptimeLock = Any()

    @Volatile
    internal var nowMsProvider: () -> Long = { System.currentTimeMillis() }
    private fun nowMs(): Long = nowMsProvider()

    private val _connectionStartTime = MutableStateFlow(0L)
    val connectionStartTimeFlow: StateFlow<Long> = _connectionStartTime.asStateFlow()
    val connectionStartTime: Long
        get() = _connectionStartTime.value

    private val _frozenUptimeMs = MutableStateFlow<Long?>(null)
    val frozenUptimeMs: StateFlow<Long?> = _frozenUptimeMs.asStateFlow()

    private var preservedUptimeForReconnectMs: Long? = null

    private var sharedPrefs: android.content.SharedPreferences? = null

    private val engineScope =
        CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
    private var speedJob: kotlinx.coroutines.Job? = null
    private val speedLock = Any()

    private fun formatBytesStr(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
        return String.format(
            java.util.Locale.US,
            "%.1f %s",
            bytes / Math.pow(1024.0, digitGroups.toDouble()),
            units[digitGroups]
        )
    }

    private val _isScreenInteractive = MutableStateFlow(true)
    fun setScreenInteractive(interactive: Boolean) {
        _isScreenInteractive.value = interactive
    }

    private val speedGeneration = AtomicLong(0L)

    fun startEngine(context: Context, forceRestart: Boolean = false) {
        val myUid = android.os.Process.myUid()
        startEngineWithStatsProvider(forceRestart = forceRestart) {
            val uidRx = android.net.TrafficStats.getUidRxBytes(myUid)
            val uidTx = android.net.TrafficStats.getUidTxBytes(myUid)
            val useUidCounters = uidRx != android.net.TrafficStats.UNSUPPORTED.toLong() &&
                uidTx != android.net.TrafficStats.UNSUPPORTED.toLong()
            if (useUidCounters) {
                Pair(uidRx, uidTx)
            } else {
                Pair(
                    android.net.TrafficStats.getTotalRxBytes(),
                    android.net.TrafficStats.getTotalTxBytes()
                )
            }
        }
    }

    fun startEngine(context: Context, protocol: String, forceRestart: Boolean = false) {
        startEngine(context, forceRestart = forceRestart)
    }

    internal fun startEngineWithStatsProvider(
        forceRestart: Boolean = false,
        pollIntervalMs: Long = 1000L,
        scope: CoroutineScope = engineScope,
        statsProvider: () -> Pair<Long, Long>
    ) {
        val myGen: Long
        synchronized(speedLock) {
            if (!forceRestart && speedJob?.isActive == true) {
                // Already running, no need to restart and reset usage
                return
            }
            myGen = speedGeneration.incrementAndGet()
            speedJob?.cancel()
            speedJob = null
            startRx = -1L
            startTx = -1L
            _speed.value = Pair("0 B", "0 B")
            _rawSpeed.value = Pair(0L, 0L)
        }

        val (initialRx, initialTx) = runCatching { statsProvider() }.getOrDefault(Pair(0L, 0L))

        synchronized(speedLock) {
            if (myGen != speedGeneration.get()) return
            startRx = initialRx
            startTx = initialTx

            speedJob = scope.launch {
                var baselineRx = initialRx
                var baselineTx = initialTx
                var prevRx = initialRx
                var prevTx = initialTx
                var resumedFromPause = false

                try {
                    while (currentCoroutineContext().isActive &&
                        myGen == speedGeneration.get() &&
                        _connectionState.value == ConnectionState.CONNECTED
                    ) {
                        if (!_isScreenInteractive.value) {
                            _isScreenInteractive.first { it }
                            resumedFromPause = true
                            if (!currentCoroutineContext().isActive ||
                                myGen != speedGeneration.get() ||
                                _connectionState.value != ConnectionState.CONNECTED
                            ) {
                                break
                            }
                        }

                        val (currentRx, currentTx) = runCatching { statsProvider() }
                            .getOrDefault(Pair(prevRx, prevTx))

                        if (myGen != speedGeneration.get() ||
                            _connectionState.value != ConnectionState.CONNECTED
                        ) {
                            break
                        }

                        val deltaRx = currentRx - prevRx
                        val deltaTx = currentTx - prevTx
                        val checkSingleTickSpike = !resumedFromPause
                        resumedFromPause = false
                        // Android counters can reset across a network/interface change or overflow.
                        if (currentRx < baselineRx || deltaRx < 0 || (checkSingleTickSpike && deltaRx > 10_000_000_000L)) {
                            baselineRx = currentRx
                        }
                        if (currentTx < baselineTx || deltaTx < 0 || (checkSingleTickSpike && deltaTx > 10_000_000_000L)) {
                            baselineTx = currentTx
                        }
                        prevRx = currentRx
                        prevTx = currentTx

                        val rxVolume = (currentRx - baselineRx).coerceAtLeast(0L)
                        val txVolume = (currentTx - baselineTx).coerceAtLeast(0L)
                        synchronized(speedLock) {
                            if (myGen == speedGeneration.get() &&
                                _connectionState.value == ConnectionState.CONNECTED
                            ) {
                                updateSpeed(
                                    formatBytesStr(rxVolume),
                                    formatBytesStr(txVolume),
                                    rxVolume,
                                    txVolume
                                )
                            }
                        }
                        delay(pollIntervalMs)
                    }
                } finally {
                    synchronized(speedLock) {
                        if (myGen == speedGeneration.get()) {
                            startRx = -1L
                            startTx = -1L
                            _speed.value = Pair("0 B", "0 B")
                            _rawSpeed.value = Pair(0L, 0L)
                            speedJob = null
                        }
                    }
                }
            }
        }
    }

    fun stopEngine() {
        synchronized(speedLock) {
            speedGeneration.incrementAndGet()
            speedJob?.cancel()
            speedJob = null
            startRx = -1L
            startTx = -1L
            _speed.value = Pair("0 B", "0 B")
            _rawSpeed.value = Pair(0L, 0L)
            _isWaitingForNetwork.value = false
        }
        try {
            sharedPrefs?.edit()?.remove("START_RX")?.remove("START_TX")?.apply()
        } catch (_: Throwable) {}
    }

    fun stopEngine(context: Context) {
        stopEngine()
    }

    fun initPersist(context: android.content.Context) {
        if (sharedPrefs == null) {
            sharedPrefs = context.getSharedPreferences(
                "hybridvpn_prefs",
                android.content.Context.MODE_PRIVATE
            )
        }
        // Always refresh cached values from disk so a recreated ViewModel/Service
        // sees the persisted START_TIME even when the singleton already has a
        // SharedPreferences instance (process survived while Activity died).
        synchronized(uptimeLock) {
            _connectionStartTime.value = sharedPrefs?.getLong("START_TIME", 0L) ?: 0L
        }
    }

    fun getSavedState(context: android.content.Context): Pair<ConnectionState, Long> {
        val prefs =
            context.getSharedPreferences("hybridvpn_prefs", android.content.Context.MODE_PRIVATE)
        val startTime = prefs.getLong("START_TIME", 0L)
        // We only care about start time for now, but returning ConnectionState for future-proofing
        return Pair(_connectionState.value, startTime)
    }

    fun updateState(newState: ConnectionState) {
        val prevState = _connectionState.value
        if (newState == ConnectionState.CONNECTING ||
            newState == ConnectionState.RECONNECTING ||
            newState == ConnectionState.DISCONNECTING ||
            newState == ConnectionState.CANCELING ||
            (newState == ConnectionState.CONNECTED && prevState != ConnectionState.CONNECTED)
        ) {
            _networkInfo.value = NetworkInfo()
        }
        _connectionState.value = newState
        applyCommonStateSideEffects(newState, isNative = false)
    }

    fun updateSelectionLockedState(locked: Boolean) {
        _selectionLocked.value = locked
    }

    /** Marks an intentional user/app cancellation; affects the next native ERROR report. */
    @Synchronized
    fun beginIntentionalCancel() {
        intentionalCancelInFlight = true
        clearPreservedUptime()
    }

    /** Clears the intentional-cancel flag (new session start or teardown done). */
    @Synchronized
    fun clearIntentionalCancel() {
        intentionalCancelInFlight = false
    }

    fun setConnectivityDegraded(degraded: Boolean) {
        _connectivityDegraded.value = degraded
    }

    fun prepareForAutoReconnect() {
        synchronized(uptimeLock) {
            val snapshot = _frozenUptimeMs.value ?: run {
                val start = _connectionStartTime.value
                if (start > 0L) (nowMs() - start).coerceAtLeast(0L) else null
            }
            if (snapshot != null) {
                preservedUptimeForReconnectMs = snapshot
                _frozenUptimeMs.value = snapshot
            }
        }
    }

    fun clearPreservedUptime() {
        synchronized(uptimeLock) {
            preservedUptimeForReconnectMs = null
            _frozenUptimeMs.value = null
        }
    }

    fun setWaitingForNetwork(waiting: Boolean) {
        synchronized(uptimeLock) {
            _isWaitingForNetwork.value = waiting
            if (waiting) {
                val start = _connectionStartTime.value
                if (_frozenUptimeMs.value == null && start > 0L) {
                    _frozenUptimeMs.value = (nowMs() - start).coerceAtLeast(0L)
                }
            } else if (preservedUptimeForReconnectMs == null) {
                val frozen = _frozenUptimeMs.value
                if (frozen != null) {
                    if (_connectionState.value == ConnectionState.CONNECTED) {
                        val resumedStart = (nowMs() - frozen).coerceAtLeast(1L)
                        _connectionStartTime.value = resumedStart
                        try {
                            sharedPrefs?.edit()?.putLong("START_TIME", resumedStart)?.apply()
                        } catch (_: Throwable) {}
                    }
                    _frozenUptimeMs.value = null
                }
            }
        }
    }

    @Volatile
    var currentSessionId: Long = 0L
        private set

    internal const val CERTIFICATE_ERROR = 4
    internal const val XRAY_INSECURE_TLS = 5
    internal const val NATIVE_STOP_UNFINISHED = 6
    private val _connectionFailureMessage = MutableStateFlow<String?>(null)
    val connectionFailureMessage: StateFlow<String?> = _connectionFailureMessage.asStateFlow()

    @Synchronized
    fun setCurrentSessionId(id: Long) {
        if (currentSessionId != id) _connectionFailureMessage.value = null
        currentSessionId = id
    }

    private const val TAG = "VpnStateManager"

    private fun logDebug(tag: String, msg: String) {
        try {
            android.util.Log.d(tag, msg)
        } catch (_: Throwable) {
            // Ignored in unit test environment
        }
    }

    @JvmStatic
    @Synchronized
    fun updateStateFromNativeForSession(stateCode: Int, forSessionId: Long) {
        if (forSessionId != 0L && currentSessionId != 0L && forSessionId != currentSessionId) {
            logDebug(
                TAG,
                "Native state update ($stateCode) for superseded session $forSessionId ignored (currentSessionId=$currentSessionId)"
            )
            return
        }
        if (stateCode == 2 && (intentionalCancelInFlight ||
                (!_connectionState.value.isConnectingState && !_connectionState.value.isConnected))
        ) {
            return
        }
        updateStateFromNative(stateCode)
    }

    @Synchronized
    internal fun reportUnconfirmedStop(forSessionId: Long) {
        if (currentSessionId != forSessionId) return
        val current = _connectionState.value
        if (current != ConnectionState.CANCELING && current != ConnectionState.CANCELLED) return
        intentionalCancelInFlight = false
        updateStateFromNative(NATIVE_STOP_UNFINISHED)
    }

    @JvmStatic
    fun updateStateFromNative(stateCode: Int) {
        val newState = when (stateCode) {
            0 -> ConnectionState.DISCONNECTED
            1 -> ConnectionState.CONNECTING
            2 -> ConnectionState.CONNECTED
            3, CERTIFICATE_ERROR, XRAY_INSECURE_TLS, NATIVE_STOP_UNFINISHED -> ConnectionState.ERROR
            else -> ConnectionState.DISCONNECTED
        }

        // Avoid resetting state if it's identical (e.g. initial DISCONNECTED on app start)
        if (_connectionState.value == newState && newState == ConnectionState.DISCONNECTED) {
            return
        }

        val prevState = _connectionState.value
        if (stateCode != CERTIFICATE_ERROR && newState == ConnectionState.ERROR &&
            !intentionalCancelInFlight &&
            _isWaitingForNetwork.value &&
            prevState == ConnectionState.CONNECTED
        ) {
            logDebug(
                TAG,
                "Native ERROR suppressed while waiting for underlying network recovery"
            )
            return
        }
        val effectiveState = if (newState == ConnectionState.ERROR && intentionalCancelInFlight) {
            logDebug(
                TAG,
                "Native ERROR suppressed as expected cancellation (intentionalCancelInFlight=true)"
            )
            intentionalCancelInFlight = false
            if (prevState == ConnectionState.DISCONNECTING) {
                ConnectionState.DISCONNECTING
            } else if (prevState == ConnectionState.RECONNECTING) {
                ConnectionState.RECONNECTING
            } else {
                ConnectionState.CANCELLED
            }
        } else if (newState == ConnectionState.ERROR) {
            ConnectionState.FAILED
        } else if (newState == ConnectionState.CONNECTING && prevState == ConnectionState.RECONNECTING) {
            ConnectionState.RECONNECTING
        } else {
            newState
        }
        if (effectiveState == ConnectionState.CONNECTING ||
            effectiveState == ConnectionState.RECONNECTING ||
            effectiveState == ConnectionState.DISCONNECTING ||
            effectiveState == ConnectionState.CANCELING ||
            (effectiveState == ConnectionState.CONNECTED && prevState != ConnectionState.CONNECTED)
        ) {
            _networkInfo.value = NetworkInfo()
        }
        if (effectiveState == ConnectionState.FAILED) {
            _connectionFailureMessage.value = when (stateCode) {
                CERTIFICATE_ERROR -> "Server certificate verification failed."
                XRAY_INSECURE_TLS -> "This Xray profile requests unsupported insecure TLS."
                NATIVE_STOP_UNFINISHED -> "The previous VPN session is still stopping."
                else -> null
            }
        }
        _connectionState.value = effectiveState
        applyCommonStateSideEffects(effectiveState, isNative = true)
    }

    /**
     * Shared side effects for both state-entry points so JVM state transitions and
     * JNI state transitions stay consistent.
     */
    private fun applyCommonStateSideEffects(state: ConnectionState, isNative: Boolean) {
        if (state == ConnectionState.CONNECTED) {
            if (_detailedConnectionState.value !is DetailedState.Connected) {
                _detailedConnectionState.value = DetailedState.Connected(VpnProtocol.OpenConnect)
            }
            // Persist the connection start instant exactly once per session.
            // This is the authoritative fix for the uptime-reset-on-re-entry bug:
            // OpenConnect's native path calls updateStateFromNative(2) without
            // ever broadcasting DetailedState, so connectionStartTime would remain
            // 0 and the ViewModel would compute uptime = 0 on replay.
            synchronized(uptimeLock) {
                val preserved = preservedUptimeForReconnectMs
                val frozen = _frozenUptimeMs.value
                if (preserved != null) {
                    val resumedStart = (nowMs() - preserved).coerceAtLeast(1L)
                    _connectionStartTime.value = resumedStart
                    try {
                        sharedPrefs?.edit()?.putLong("START_TIME", resumedStart)?.apply()
                    } catch (_: Throwable) {}
                    preservedUptimeForReconnectMs = null
                    _frozenUptimeMs.value = null
                } else if (frozen != null && !_isWaitingForNetwork.value) {
                    val resumedStart = (nowMs() - frozen).coerceAtLeast(1L)
                    _connectionStartTime.value = resumedStart
                    try {
                        sharedPrefs?.edit()?.putLong("START_TIME", resumedStart)?.apply()
                    } catch (_: Throwable) {}
                    _frozenUptimeMs.value = null
                } else {
                    val prefs = sharedPrefs
                    if (prefs != null) {
                        val existing = prefs.getLong("START_TIME", 0L)
                        if (existing == 0L) {
                            val now = nowMs()
                            _connectionStartTime.value = now
                            try {
                                prefs.edit().putLong("START_TIME", now).apply()
                            } catch (_: Throwable) {}
                        } else {
                            _connectionStartTime.value = existing
                        }
                    } else {
                        if (_connectionStartTime.value == 0L) {
                            _connectionStartTime.value = nowMs()
                        }
                    }
                }
            }
            _connectivityDegraded.value = false
            // Do NOT reset usage on CONNECTED.
            return
        }

        if (state == ConnectionState.CONNECTING) {
            synchronized(uptimeLock) {
                if (preservedUptimeForReconnectMs == null) {
                    _frozenUptimeMs.value = null
                }
                _connectionStartTime.value = 0L
                try {
                    sharedPrefs?.edit()?.remove("START_TIME")?.apply()
                } catch (_: Throwable) {}
            }
            _connectivityDegraded.value = false
            stopEngine()
        }

        if (state == ConnectionState.RECONNECTING ||
            state == ConnectionState.DISCONNECTING ||
            state == ConnectionState.CANCELING
        ) {
            if (state == ConnectionState.DISCONNECTING || state == ConnectionState.CANCELING) {
                clearPreservedUptime()
            }
            stopEngine()
        }

        if (state.isTerminal) {
            _detailedConnectionState.value = DetailedState.Ready
            synchronized(uptimeLock) {
                val isFailureOrCancel = state == ConnectionState.ERROR ||
                    state == ConnectionState.FAILED ||
                    state == ConnectionState.CANCELLED
                if (isFailureOrCancel || preservedUptimeForReconnectMs == null) {
                    preservedUptimeForReconnectMs = null
                    _frozenUptimeMs.value = null
                }
                _connectionStartTime.value = 0L
                try {
                    sharedPrefs?.edit()?.remove("START_TIME")?.apply()
                } catch (_: Throwable) {}
            }
            _selectionLocked.value = false
            _connectivityDegraded.value = false
            stopEngine()
        }
    }

    @JvmStatic
    fun updateNetworkInfo(info: NetworkInfo) {
        val state = _connectionState.value
        val isResetToDetecting = info.ipConfidence == IpConfidence.DETECTING ||
            (info.ip == "Detecting..." && info.location == "Detecting..." && info.flagCode == "un")
        if (!isResetToDetecting) {
            if (state == ConnectionState.CONNECTING ||
                state == ConnectionState.RECONNECTING ||
                state == ConnectionState.DISCONNECTING ||
                state == ConnectionState.CANCELING
            ) {
                logDebug(TAG, "Ignored non-detecting networkInfo update while state=$state")
                return
            }
            if (state == ConnectionState.CONNECTED &&
                info.ipConfidence != IpConfidence.UNAVAILABLE &&
                info.ipConfidence != IpConfidence.UNCERTAIN &&
                info.ip != "Unavailable" &&
                info.ip != "Uncertain"
            ) {
                val realIp = lastKnownRealIp
                if (!realIp.isNullOrBlank() && info.ip.equals(realIp, ignoreCase = true)) {
                    logDebug(TAG, "Rejected pre-VPN IP match while CONNECTED")
                    return
                }
            }
        }
        _networkInfo.value = info
    }

    @JvmStatic
    fun updateNetworkInfo(
        ip: String,
        location: String,
        flagCode: String = "un",
        ipConfidence: IpConfidence = inferIpConfidence(ip, location),
        countryConfidence: CountryConfidence = inferCountryConfidence(flagCode, ipConfidence)
    ) {
        updateNetworkInfo(
            NetworkInfo(
                ip = ip,
                location = location,
                flagCode = flagCode,
                ipConfidence = ipConfidence,
                countryConfidence = countryConfidence
            )
        )
    }

    private fun inferIpConfidence(ip: String, location: String): IpConfidence = when {
        ip == "Detecting..." || location == "Detecting..." -> IpConfidence.DETECTING
        ip.equals("Uncertain", ignoreCase = true) -> IpConfidence.UNCERTAIN
        ip.equals("Unavailable", ignoreCase = true) ||
            ip.equals("Error", ignoreCase = true) ||
            ip.equals("Unknown", ignoreCase = true) ||
            ip == "0.0.0.0" ||
            ip == "127.0.0.1" ||
            ip.isBlank() ||
            location.equals("Unavailable", ignoreCase = true) ||
            location == "Failed to fetch IP" ||
            location.contains("VPN exit unavailable", ignoreCase = true) -> IpConfidence.UNAVAILABLE
        else -> IpConfidence.CONFIRMED
    }

    private fun inferCountryConfidence(flagCode: String, ipConfidence: IpConfidence): CountryConfidence {
        val code = flagCode.trim().lowercase()
        val hasCode = code.length == 2 && code != "un" && code != "xx"
        return when {
            ipConfidence == IpConfidence.CONFIRMED && hasCode -> CountryConfidence.CONFIRMED
            ipConfidence == IpConfidence.UNCONFIRMED && hasCode -> CountryConfidence.UNCONFIRMED
            else -> CountryConfidence.UNKNOWN
        }
    }

    @JvmStatic
    fun updateIp(ip: String) {
        val state = _connectionState.value
        if (state == ConnectionState.CONNECTING ||
            state == ConnectionState.RECONNECTING ||
            state == ConnectionState.DISCONNECTING ||
            state == ConnectionState.CANCELING
        ) {
            return
        }
        val realIp = lastKnownRealIp
        if (state == ConnectionState.CONNECTED && !realIp.isNullOrBlank() && ip.equals(realIp, ignoreCase = true)) {
            return
        }
        _networkInfo.value = _networkInfo.value.copy(ip = ip)
    }

    @JvmStatic
    fun updateSpeed(down: String, up: String, downRaw: Long, upRaw: Long) {
        _speed.value = Pair(down, up)
        _rawSpeed.value = Pair(downRaw, upRaw)
    }

    fun getStartRx() = startRx
    fun getStartTx() = startTx

    fun setStartRx(value: Long) {
        startRx = value
    }

    fun setStartTx(value: Long) {
        startTx = value
    }

    fun resetUsage() {
        stopEngine()
    }

    fun updateDetailedState(detailedState: DetailedState) {
        _detailedConnectionState.value = detailedState
        if (detailedState is DetailedState.Connected) {
            synchronized(uptimeLock) {
                if (preservedUptimeForReconnectMs != null || _frozenUptimeMs.value != null) {
                    return
                }
                // Ensure SharedPreferences handle is available (e.g. ViewModel was
                // destroyed and recreated after process stayed alive; initPersist may
                // not have been called on the new instance path).
                val existingTime = sharedPrefs?.getLong("START_TIME", 0L) ?: 0L
                if (existingTime == 0L) {
                    val currentTime = nowMs()
                    _connectionStartTime.value = currentTime
                    try {
                        sharedPrefs?.edit()?.putLong("START_TIME", currentTime)?.apply()
                    } catch (_: Throwable) {}
                } else {
                    _connectionStartTime.value = existingTime
                }
            }
        }
    }

    /**
     * Refresh the in-memory connectionStartTime from persisted SharedPreferences.
     * Used on ViewModel recreation so the uptime timer can resume without a new
     * CONNECTED broadcast.
     */
    fun refreshPersistedStartTime(context: Context) {
        try {
            if (sharedPrefs == null) initPersist(context)
            val t = sharedPrefs?.getLong("START_TIME", 0L) ?: 0L
            if (t != 0L) {
                synchronized(uptimeLock) {
                    _connectionStartTime.value = t
                }
            }
        } catch (_: Throwable) {}
    }
}

object BroadcastStateManager {
    fun broadcastConnectedStateDetailed(context: Context, activeProtocol: VpnProtocol) {
        VpnStateManager.updateDetailedState(DetailedState.Connected(activeProtocol))
    }

    fun broadcastReadyState(context: Context) {
        VpnStateManager.updateDetailedState(DetailedState.Ready)
    }
}
