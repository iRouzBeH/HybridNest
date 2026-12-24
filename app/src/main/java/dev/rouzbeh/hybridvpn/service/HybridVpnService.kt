package dev.rouzbeh.hybridvpn.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.rouzbeh.hybridvpn.core.routing.RoutingRefusedException
import dev.rouzbeh.hybridvpn.core.utils.LogRedactor
import dev.rouzbeh.hybridvpn.core.vpn.ConnectivityDiagnostics
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.UnsupportedXrayTlsException
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.V2RayManager
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.V2raySettings
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.XrayConfigGenerator
import dev.rouzbeh.hybridvpn.data.local.AppDatabase
import dev.rouzbeh.hybridvpn.data.repository.SettingsRepository
import dev.rouzbeh.hybridvpn.data.repository.SettingsValidator
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer
import java.util.Locale

class HybridVpnService : VpnService() {

    companion object {
        const val ACTION_START_VPN = "ACTION_START_VPN"
        const val EXTRA_PROTOCOL = "EXTRA_PROTOCOL"
        const val EXTRA_IS_RECONNECT = "dev.rouzbeh.hybridvpn.EXTRA_IS_RECONNECT"
        const val EXTRA_STOP_TARGET_SESSION_ID = "dev.rouzbeh.hybridvpn.EXTRA_STOP_TARGET_SESSION_ID"
        const val NOTIFICATION_ID = 0x5650
        private const val NOTIFICATION_UPDATE_INTERVAL_MS = NotificationUpdateGate.DEFAULT_MIN_INTERVAL_MS

        @Volatile var nativeLibLoaded = false; private set
        init {
            nativeLibLoaded = try {
                System.loadLibrary("hybridvpn")
                true
            } catch (e: Throwable) {
                android.util.Log.e("HybridVpnService", "libhybridvpn not loaded: ${e.message}")
                false
            }
        }
    }

    private val TAG = "HybridVpnService"
    private var vpnInterface: ParcelFileDescriptor? = null
    private var coreTunFd: ParcelFileDescriptor? = null
    private lateinit var settingsRepository: SettingsRepository
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(
        Dispatchers.IO + serviceJob +
        CoroutineExceptionHandler { _, t ->
            Log.e(TAG, "Uncaught service coroutine failure (${t.javaClass.simpleName})")
        }
    )
    private val stopScope = CoroutineScope(
        Dispatchers.IO + SupervisorJob() +
        CoroutineExceptionHandler { _, t ->
            Log.e(TAG, "Unhandled stopScope failure", t)
        }
    )
    private var notificationJob: Job? = null
    private var connectionJob: Job? = null
    private var checkJob: Job? = null
    private val CHANNEL_ID = "vpn_notification_channel"
    private var currentConnectedProtocol: VpnProtocol? = null
    private val isScreenInteractive = MutableStateFlow(true)
    private var screenStateReceiver: BroadcastReceiver? = null
    private val notificationUpdateGate = NotificationUpdateGate(minIntervalMs = NOTIFICATION_UPDATE_INTERVAL_MS)
    private var cachedPendingDisconnect: PendingIntent? = null
    private var cachedPendingLaunch: PendingIntent? = null


    /**
     * In-progress stop for the CURRENT session. Combined with [stoppingSessionId]
     * this makes [stopAllEngines] idempotent per session: duplicate stop requests
     * (service intent + observer failure + onRevoke/onDestroy) reuse the SAME
     * teardown instead of racing each other with duplicate native cancels.
     */
    private val stopLock = Any()
    private var stoppingSessionId: Long? = null
    /** Admission barrier for teardown. Native resource release is verified separately. */
    private var stopJob: Job? = null

    /** Diagnostic/failure reason preserved from the stop trigger through teardown. */
    @Volatile
    private var stopReason: String = "unknown"

    /** Immutable routing-policy snapshot for the CURRENT connection session. */
    @Volatile
    private var sessionRoutingPolicy: dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy? = null
    /** Session identifier; used to ignore callbacks from superseded sessions (Stage 2 foundation). */
    @Volatile
    private var sessionId: Long = 0L

    private data class ActiveSessionParams(
        val protocol: VpnProtocol,
        val profile: dev.rouzbeh.hybridvpn.data.local.VpnProfile
    )

    @Volatile
    private var activeSessionParams: ActiveSessionParams? = null

    @Volatile
    private var isIntentionalDisconnect: Boolean = false

    private val networkRecoveryTracker = NetworkRecoveryTracker()
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val networkMonitorLock = Any()
    private var networkRecoveryJob: Job? = null

    @Volatile
    private var networkMonitorStartedAtMs: Long = 0L

    @Volatile
    private var lastAutoReconnectAtMs: Long = 0L

    private data class PreparedXrayConfig(
        val json: String,
        val serverIp: InetAddress?,
        val serverPort: Int,
        val skipTcpPreflight: Boolean = false
    )

    private fun android.net.VpnService.Builder.addIpv4DefaultRouteExcept(excludedAddress: Inet4Address) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addRoute("0.0.0.0", 0)
            excludeRoute(IpPrefix(excludedAddress, 32))
            return
        }
        val bytes = excludedAddress.address
        require(bytes.size == 4)
        val target = ByteBuffer.wrap(bytes).int
        for (prefixLength in 1..32) {
            val changedBit = 1 shl (32 - prefixLength)
            val sibling = target xor changedBit
            val mask = -1 shl (32 - prefixLength)
            val siblingNetwork = sibling and mask
            val networkBytes = ByteBuffer.allocate(4).putInt(siblingNetwork).array()
            val networkAddress = InetAddress.getByAddress(networkBytes).hostAddress ?: error("Failed to construct complementary route")
            addRoute(networkAddress, prefixLength)
        }
    }

    private suspend fun preparePinnedXrayConfig(
        activeProfile: dev.rouzbeh.hybridvpn.data.local.VpnProfile,
        skipDnsPinning: Boolean = false
    ): PreparedXrayConfig = withContext(Dispatchers.IO) {
        val isCustomJson = XrayConfigGenerator.isCustomXrayJson(activeProfile.serverAddress)
        val root = JSONObject(XrayConfigGenerator.generateConfig(activeProfile))

        if (isCustomJson) {
            val endpoints = XrayConfigGenerator.extractAllProxyEndpoints(root)
            var primaryServerIp: InetAddress? = null
            var primaryPort = 0
            for ((host, port) in endpoints) {
                if (skipDnsPinning && !SettingsValidator.isValidIpv4(host)) {
                    continue
                }
                try {
                    val resolvedAddresses = if (SettingsValidator.isValidIpv4(host)) {
                        arrayOf(InetAddress.getByName(host))
                    } else {
                        InetAddress.getAllByName(host)
                    }
                    val selectedAddress = resolvedAddresses.filterIsInstance<Inet4Address>().firstOrNull() ?: continue
                    val selectedIp = selectedAddress.hostAddress ?: continue
                    if (primaryServerIp == null) {
                        primaryServerIp = selectedAddress
                        primaryPort = port
                    }
                    if (!skipDnsPinning && !XrayConfigGenerator.isPureIpAddress(host)) {
                        val pinned = XrayConfigGenerator.pinServerDomainResolution(root, host, selectedIp)
                        if (pinned) {
                            emitLog("CUSTOM DNS bootstrap: proxy endpoint pinned and routed direct")
                        }
                    }
                } catch (t: Throwable) {
                    emitLog("CUSTOM DNS resolution skipped (${t.javaClass.simpleName})")
                }
            }

            val skipPreflight = !XrayConfigGenerator.shouldRunTcpPreflight(root, isCustomJson = true) ||
                primaryServerIp == null ||
                primaryPort <= 0

            return@withContext PreparedXrayConfig(
                json = root.toString(2),
                serverIp = primaryServerIp,
                serverPort = primaryPort,
                skipTcpPreflight = skipPreflight
            )
        }

        val outbounds = root.getJSONArray("outbounds")
        val proxyOutbound = (0 until outbounds.length())
            .map { outbounds.getJSONObject(it) }
            .firstOrNull { it.optString("tag") == "proxy" }
            ?: error("Generated configuration has no proxy outbound")

        val protocol = proxyOutbound.getString("protocol")
        val (originalHost, serverPort) = XrayConfigGenerator.extractEndpointFromOutbound(proxyOutbound)
            ?: error("Could not extract endpoint from outbound protocol: $protocol")

        val selectedAddress: Inet4Address?
        if (skipDnsPinning) {
            selectedAddress = if (SettingsValidator.isValidIpv4(originalHost)) {
                runCatching { InetAddress.getByName(originalHost) as? Inet4Address }.getOrNull()
            } else {
                null
            }
            emitLog("DNS bootstrap/pinning skipped for $protocol endpoint")
        } else {
            val resolvedAddresses = InetAddress.getAllByName(originalHost)
            selectedAddress = resolvedAddresses.filterIsInstance<Inet4Address>().firstOrNull()
                ?: error("The server resolved only to IPv6, but the current TUN supports only IPv4")
            val selectedIp = selectedAddress.hostAddress ?: error("Resolved server address has no textual IP")

            XrayConfigGenerator.updateProxyOutboundEndpoint(root, selectedIp)
            emitLog("Pinned $protocol endpoint")

            // Proxy-server-domain bootstrap (mirrors upstream v2rayNG
            // resolveOutboundDomainsToHosts): pin the already-resolved IP into
            // dns.hosts so the core never has to resolve the server domain, and
            // prepend a routing rule sending any stray lookup for it to "direct".
            // Together they make the circular "resolve the server via the proxy
            // that needs the server" deadlock impossible. IP literals skip both.
            try {
                val pinned = XrayConfigGenerator.pinServerDomainResolution(
                    root, originalHost, selectedIp
                )
                if (pinned) {
                    emitLog("DNS bootstrap: endpoint pinned and routed direct")
                }
            } catch (t: Throwable) {
                emitLog("DNS bootstrap failed (non-fatal): ${t.javaClass.simpleName}")
            }
        }

        PreparedXrayConfig(
            json = root.toString(2),
            serverIp = selectedAddress,
            serverPort = serverPort,
            skipTcpPreflight = false
        )
    }

    private suspend fun testDirectTcpConnection(address: InetAddress, port: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(address, port), 5_000)
            }
            emitLog("Direct TCP preflight succeeded")
            true
        } catch (t: Throwable) {
            emitLog("Direct TCP preflight failed (${t.javaClass.simpleName})")
            false
        }
    }

    private fun getFlagEmoji(countryCode: String?): String {
        if (countryCode.isNullOrBlank() || countryCode.length != 2 || countryCode == "un") return "🌍"
        val first = Character.codePointAt(countryCode.uppercase(Locale.ROOT), 0) - 0x41 + 0x1F1E6
        val second = Character.codePointAt(countryCode.uppercase(Locale.ROOT), 1) - 0x41 + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    private fun formatVolume(bytes: Long): String {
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

    private fun emitLog(msg: String) {
        val proto = currentConnectedProtocol?.title ?: "OpenConnect"
        // Producer-side redaction: secrets (Set-Cookie/Cookie/Authorization/URL
        // credentials) must never reach logcat or the UI flow. See LogRedactor.
        val safe = LogRedactor.redact(msg)
        VpnStateManager.vpnLogs.tryEmit(Pair(proto, safe))
        Log.d(TAG, safe)
    }

    fun protectSocket(fd: Int) {
        val success = protect(fd)
        Log.d(TAG, "Protecting socket $fd: $success")
    }

    private fun getOrCreatePendingDisconnect(): PendingIntent {
        cachedPendingDisconnect?.let { return it }
        val stopIntent = android.content.Intent(this, HybridVpnService::class.java).apply {
            action = "ACTION_STOP_VPN"
        }
        return android.app.PendingIntent.getService(
            this,
            0,
            stopIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        ).also { cachedPendingDisconnect = it }
    }

    private fun getOrCreatePendingLaunch(): PendingIntent? {
        cachedPendingLaunch?.let { return it }
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        return launchIntent?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }?.also { cachedPendingLaunch = it }
    }

    private fun createNotification(title: String, content: String): android.app.Notification {
        val pendingDisconnect = getOrCreatePendingDisconnect()
        val pendingLaunch = getOrCreatePendingLaunch()

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(dev.rouzbeh.hybridvpn.R.drawable.ic_notification)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingLaunch)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", pendingDisconnect)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun notifyIfChanged(title: String, content: String, bypassIntervalThrottle: Boolean = false) {
        val shouldPost = notificationUpdateGate.shouldNotify(
            title = title,
            content = content,
            isScreenInteractive = isScreenInteractive.value,
            nowMs = SystemClock.elapsedRealtime(),
            bypassIntervalThrottle = bypassIntervalThrottle
        )
        if (!shouldPost) return
        try {
            (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                ?.notify(NOTIFICATION_ID, createNotification(title, content))
        } catch (_: Throwable) {}
    }

    override fun onCreate() {
        super.onCreate()
        serviceScope.launch {
            VpnStateManager.connectionState.collect { state ->
                if (state == ConnectionState.FAILED || state == ConnectionState.DISCONNECTED) {
                    synchronized(stopLock) {
                        if (currentConnectedProtocol == VpnProtocol.OpenConnect &&
                            ownsStartup(sessionId) &&
                            VpnStateManager.connectionState.value == state
                        ) {
                            stopAllEngines(
                                reason = "AnyConnect stopped",
                                intentional = false,
                                preserveFailure = (state == ConnectionState.FAILED)
                            )
                        }
                    }
                }
            }
        }
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "VPN Status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
        settingsRepository = SettingsRepository(this)
        val interactive = (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
        isScreenInteractive.value = interactive
        VpnStateManager.setScreenInteractive(interactive)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isScreenInteractive.value = false
                        VpnStateManager.setScreenInteractive(false)
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        isScreenInteractive.value = true
                        VpnStateManager.setScreenInteractive(true)
                    }
                }
            }
        }
        screenStateReceiver = receiver
        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(this, receiver, screenFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                @Suppress("InlinedApi")
                startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "startForegroundCompat failed", t)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val isReconnectExtra = intent?.getBooleanExtra(EXTRA_IS_RECONNECT, false) == true
        val (initialTitle, initialContent) = when (intent?.action) {
            "STOP_SERVICE", "ACTION_STOP_VPN", "ACTION_FORCE_STOP" -> {
                if (isReconnectExtra) "HybridNest" to "Reconnecting..." else "HybridNest" to "Disconnecting..."
            }
            else -> {
                if (isReconnectExtra) "HybridNest" to "Reconnecting..." else "HybridNest" to "Connecting..."
            }
        }
        startForegroundCompat(createNotification(initialTitle, initialContent))
        notificationUpdateGate.recordInitial(initialTitle, initialContent)

        if (intent == null) {
            val state = VpnStateManager.connectionState.value
            val isKnownVpn = currentConnectedProtocol == VpnProtocol.V2rayNG ||
                currentConnectedProtocol == VpnProtocol.WireGuard ||
                currentConnectedProtocol == VpnProtocol.OpenConnect
            if (state != ConnectionState.CONNECTED || !isKnownVpn) {
                emitLog("Restarted with null intent but state is $state. Stopping.")
                if (sessionId == 0L) {
                    removeVpnNotification()
                    stopSelfResult(startId)
                } else {
                    stopAllEngines(reason = "null intent restart", intentional = true, startId = startId)
                }
                return START_NOT_STICKY
            }
        }

        when (intent?.action) {
            "STOP_SERVICE", "ACTION_STOP_VPN", "ACTION_FORCE_STOP" -> {
                val targetSessionId = intent.getLongExtra(EXTRA_STOP_TARGET_SESSION_ID, -1L)
                if (VpnStopIntentGuard.shouldIgnoreStopIntent(targetSessionId, sessionId)) {
                    emitLog("Ignoring stale stop action (${intent.action}) for session $targetSessionId; active session is $sessionId.")
                    notificationUpdateGate.reset()
                    return START_NOT_STICKY
                }
                synchronized(stopLock) {
                    if (stoppingSessionId == sessionId) {
                        emitLog("Stop action received (${intent.action}) while teardown of session $stoppingSessionId already in progress - ignoring duplicate.")
                        return START_NOT_STICKY
                    }
                }
                emitLog("Stop action received (${intent.action}).")
                stopAllEngines(
                    reason = "requested via ${intent.action}",
                    intentional = true,
                    startId = startId,
                    isReconnectStop = isReconnectExtra
                )
                return START_NOT_STICKY
            }
            "ACTION_REQUEST_STATE_SYNC" -> {
                replyToStateSyncRequest()
                return START_NOT_STICKY
            }
        }

        // Advance sessionId synchronously BEFORE marking CONNECTING so any
        // in-flight stopJob from a previous disconnect sees forSession != sessionId
        // and never clobbers the new session's CONNECTING state with DISCONNECTED.
        launchSession(
            requestedProtocol = intent?.getStringExtra(EXTRA_PROTOCOL),
            profileOverride = null,
            isAutoReconnect = isReconnectExtra
        )
        return START_STICKY
    }

    private fun launchSession(
        requestedProtocol: String?,
        profileOverride: dev.rouzbeh.hybridvpn.data.local.VpnProfile? = null,
        isAutoReconnect: Boolean = false
    ): Unit = synchronized(stopLock) {
        val nextSessionId = maxOf(System.currentTimeMillis(), VpnStateManager.currentSessionId + 1)
        sessionId = nextSessionId
        VpnStateManager.setCurrentSessionId(nextSessionId)
        VpnStateManager.clearIntentionalCancel()
        isIntentionalDisconnect = false
        if (!isAutoReconnect) {
            VpnStateManager.clearPreservedUptime()
            VpnStateManager.updateStateFromNativeForSession(1, nextSessionId)
        } else {
            VpnStateManager.updateState(ConnectionState.RECONNECTING)
        }

        emitLog(if (isAutoReconnect) "VpnService auto-reconnecting session #$nextSessionId." else "VpnService started.")

        startNotificationLoop(nextSessionId)

        val previousStartup = connectionJob
        previousStartup?.cancel()
        val startupFailure = CoroutineExceptionHandler { _, cause ->
            Log.e(TAG, "VPN startup failed (${cause.javaClass.simpleName})")
            failStartup(nextSessionId)
        }
        connectionJob = serviceScope.launch(startupFailure) {
            previousStartup?.join()
            if (!establishSession(requestedProtocol, nextSessionId)) return@launch
            ensureActive()

            val activeProfile = profileOverride ?: AppDatabase.getDatabase(applicationContext)
                .vpnProfileDao()
                .getActiveProfile()
                .firstOrNull()
            if (activeProfile == null) {
                emitLog("No active profile found. Stopping.")
                failStartup(nextSessionId)
                return@launch
            }
            val resolvedProtocol = when (activeProfile.protocol) {
                VpnProtocol.WireGuard.title -> VpnProtocol.WireGuard
                VpnProtocol.V2rayNG.title -> VpnProtocol.V2rayNG
                else -> VpnProtocol.OpenConnect
            }
            synchronized(stopLock) {
                if (!ownsStartup(nextSessionId)) return@launch
                currentConnectedProtocol = resolvedProtocol
                activeSessionParams = ActiveSessionParams(resolvedProtocol, activeProfile)
            }

            launch {
                var checkedForThisSession = false
                var startedSessionExtras = false
                val observedSessionId = nextSessionId
                VpnStateManager.connectionState.collect { state ->
                    synchronized(stopLock) {
                        if (!ownsStartup(observedSessionId)) {
                            android.util.Log.d(TAG, "Observer for superseded session $observedSessionId ignored state $state")
                            return@collect
                        }
                        if (state == ConnectionState.CONNECTED) {
                            currentConnectedProtocol?.let { proto ->
                                BroadcastStateManager.broadcastConnectedStateDetailed(applicationContext, proto)
                            }
                            if (!startedSessionExtras) {
                                startedSessionExtras = true
                                VpnStateManager.startEngine(applicationContext, forceRestart = true)
                                startNetworkMonitor(observedSessionId)
                            }
                            if (!checkedForThisSession &&
                                currentConnectedProtocol != VpnProtocol.V2rayNG &&
                                currentConnectedProtocol != VpnProtocol.WireGuard
                            ) {
                                checkedForThisSession = true
                                launchConnectivityCheck(observedSessionId)
                            }
                        } else if (state.isTerminal) {
                            if (!VpnStateManager.isWaitingForNetwork.value) {
                                activeSessionParams = null
                                stopNetworkMonitor()
                            }
                        }
                    }
                }
            }

            when (activeProfile.protocol) {
                "WireGuard", "v2rayNG" -> startV2Ray(activeProfile, nextSessionId)
                else -> startOpenConnectPath(activeProfile, nextSessionId)
            }
        }
        Unit
    }

    private fun startNotificationLoop(forSessionId: Long) {
        notificationJob?.cancel()
        notificationJob = serviceScope.launch(Dispatchers.IO) {
            VpnStateManager.connectionState.collectLatest { state ->
                if (VpnStateManager.currentSessionId != forSessionId) return@collectLatest
                if (state.isTerminal || state == ConnectionState.CANCELING) {
                    removeVpnNotification()
                    return@collectLatest
                }

                if (state == ConnectionState.RECONNECTING) {
                    notifyIfChanged("HybridNest", "Reconnecting...", bypassIntervalThrottle = true)
                } else if (state == ConnectionState.CONNECTING) {
                    notifyIfChanged("HybridNest", "Connecting...", bypassIntervalThrottle = true)
                } else if (state == ConnectionState.DISCONNECTING) {
                    notifyIfChanged("HybridNest", "Disconnecting...", bypassIntervalThrottle = true)
                } else if (state == ConnectionState.CONNECTED) {
                    var forceNextTick = true
                    while (coroutineContext.isActive &&
                        VpnStateManager.currentSessionId == forSessionId &&
                        VpnStateManager.connectionState.value == ConnectionState.CONNECTED
                    ) {
                        if (!isScreenInteractive.value) {
                            isScreenInteractive.first { it }
                            forceNextTick = true
                            if (!coroutineContext.isActive ||
                                VpnStateManager.currentSessionId != forSessionId ||
                                VpnStateManager.connectionState.value != ConnectionState.CONNECTED
                            ) {
                                break
                            }
                        }
                        if (VpnStateManager.isWaitingForNetwork.value) {
                            val title = currentConnectedProtocol?.title ?: "HybridNest"
                            notifyIfChanged(title, "Waiting for network...", bypassIntervalThrottle = forceNextTick)
                        } else {
                            val dlVolume = formatVolume(VpnStateManager.rawSpeed.value.first)
                            val ulVolume = formatVolume(VpnStateManager.rawSpeed.value.second)
                            val netInfo = VpnStateManager.networkInfo.value
                            val isDetecting = netInfo.location == "Detecting..." || netInfo.location.isBlank()
                            val title = if (isDetecting) "🌐 ${netInfo.location}" else "${getFlagEmoji(netInfo.flagCode)} ${netInfo.location}"
                            notifyIfChanged(title, "DL ↓ $dlVolume - UL ↑ $ulVolume", bypassIntervalThrottle = forceNextTick)
                        }
                        forceNextTick = false
                        delay(NOTIFICATION_UPDATE_INTERVAL_MS)
                    }
                }
            }
        }
    }

    /** Removes the foreground and visible notification. Safe to call multiple times. */
    private fun removeVpnNotification() {
        notificationUpdateGate.reset()
        try {
            (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIFICATION_ID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Throwable) {}
    }

    private fun ownsStartup(id: Long): Boolean =
        sessionId == id && VpnStateManager.currentSessionId == id &&
            stoppingSessionId == null && !isIntentionalDisconnect

    private fun takeTunnelDescriptors(): Pair<ParcelFileDescriptor?, ParcelFileDescriptor?> {
        val descriptors = vpnInterface to coreTunFd
        vpnInterface = null
        coreTunFd = null
        return descriptors
    }

    private fun closeTunnelDescriptors(descriptors: Pair<ParcelFileDescriptor?, ParcelFileDescriptor?>) {
        runCatching { descriptors.first?.close() }
        runCatching { descriptors.second?.close() }
    }

    private fun failStartup(id: Long, code: Int = 3) {
        synchronized(stopLock) {
            if (!ownsStartup(id)) return
            VpnStateManager.updateStateFromNativeForSession(code, id)
            stopAllEngines(reason = "VPN startup failed", intentional = false, preserveFailure = true)
        }
    }

    /**
     * Establishes session identity: captures profile-independent session data
     * (session id, routing snapshot) at connection start. Callbacks/results from
     * superseded sessions are ignored via the session id captured in observers.
     */
    private suspend fun establishSession(protocolTitle: String?, currentSessionId: Long): Boolean {
        synchronized(stopLock) { stopJob }?.join()
        val previousTun = synchronized(stopLock) {
            if (!ownsStartup(currentSessionId)) return false
            takeTunnelDescriptors()
        }
        // Native stop is bounded and retains ownership if the underlying call is unfinished.
        val openConnectStopped = !nativeLibLoaded || stopOpenConnectNative(currentSessionId - 1)
        val releasePreviousTun: (() -> Unit)? = if (previousTun.first != null || previousTun.second != null) {
            { closeTunnelDescriptors(previousTun) }
        } else {
            null
        }
        val xrayStopped = V2RayManager.stopCore(currentSessionId - 1, releasePreviousTun)
        if (!openConnectStopped || !xrayStopped) {
            failStartup(currentSessionId, VpnStateManager.NATIVE_STOP_UNFINISHED)
            return false
        }
        currentCoroutineContext().ensureActive()
        val snapshot = settingsRepository.snapshotRoutingPolicy()
        synchronized(stopLock) {
            if (!ownsStartup(currentSessionId)) return false
            sessionRoutingPolicy = snapshot
        }

        // Snapshot/revision consistency diagnostics: the settings the user sees NOW
        // must be the snapshot we captured. A mismatch means settings were written
        // concurrently; the log makes that visible for debugging.
        val currentSettingsRevision = settingsRepository.getRoutingRevision()
        if (currentSettingsRevision != snapshot.revision) {
            emitLog(
                "Routing revision changed while snapshotting: snapshot r${snapshot.revision} vs settings r$currentSettingsRevision " +
                    "(newer edits belong to the NEXT session)."
            )
        }

        emitLog(
            "Session #$currentSessionId started (requested protocol=" +
                (protocolTitle ?: "from profile") + "), policy r" + snapshot.revision + ": " +
                snapshot.describe()
        )
        return true
    }

    private suspend fun startV2Ray(
        activeProfile: dev.rouzbeh.hybridvpn.data.local.VpnProfile,
        forSessionId: Long
    ) {
        val settings = SettingsRepository(applicationContext).also { it.syncRuntimeSettings() }
        val isWireGuard = currentConnectedProtocol == VpnProtocol.WireGuard ||
            activeProfile.protocol.equals("WireGuard", ignoreCase = true) ||
            dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig.isWireGuardConfig(activeProfile.serverAddress)

        val targetProtocol = if (isWireGuard) VpnProtocol.WireGuard else VpnProtocol.V2rayNG
        synchronized(stopLock) {
            if (!ownsStartup(forSessionId)) return
            currentConnectedProtocol = targetProtocol
        }

        emitLog("Preparing Xray assets...")
        try {
            V2RayManager.ensureCoreEnvReady(applicationContext) { line -> emitLog(line) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            emitLog("FATAL: Cannot initialize Xray runtime: ${t.javaClass.simpleName}")
            failStartup(forSessionId)
            return
        }
        emitLog("Generating and pinning Xray configuration for ${targetProtocol.title}...")

        val skipDnsPinning = isWireGuard && !settings.isWireGuardBootstrapResolveEnabled()
        val preparedConfig = try {
            preparePinnedXrayConfig(activeProfile, skipDnsPinning = skipDnsPinning)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: UnsupportedXrayTlsException) {
            emitLog("FATAL: Profile requests unsupported allowInsecure TLS.")
            failStartup(forSessionId, VpnStateManager.XRAY_INSECURE_TLS)
            return
        } catch (t: Exception) {
            emitLog("FATAL: Cannot prepare Xray endpoint: ${t.javaClass.simpleName}")
            failStartup(forSessionId)
            return
        }

        val tunnelDns = if (isWireGuard) {
            settings.getWireGuardTunnelDns().ifBlank { dev.rouzbeh.hybridvpn.core.vpn.v2ray.V2raySettings.VPN_DNS }
        } else {
            settings.getV2rayVpnDns().ifBlank { dev.rouzbeh.hybridvpn.core.vpn.v2ray.V2raySettings.VPN_DNS }
        }

        val effectiveTunMtu = XrayConfigGenerator.resolveEffectiveTunMtu(activeProfile)
        emitLog("Establishing TUN (mtu=$effectiveTunMtu)...")
        val fd = try {
            establishTunNative(
                ip = "172.19.0.1",
                dns = tunnelDns,
                excludedServerIp = preparedConfig.serverIp,
                tunMtu = effectiveTunMtu,
                forSessionId = forSessionId
            )
        } catch (e: dev.rouzbeh.hybridvpn.core.routing.RoutingRefusedException) {
            emitLog("FATAL: Connection refused by routing policy: " + e.message)
            failStartup(forSessionId)
            return
        }

        if (fd < 0) {
            emitLog("FATAL: TUN establish failed.")
            failStartup(forSessionId)
            return
        }

        val transportReachable = when {
            isWireGuard -> {
                emitLog("WireGuard UDP endpoint prepared (TCP preflight skipped)")
                true
            }
            preparedConfig.skipTcpPreflight || preparedConfig.serverIp == null -> {
                emitLog("CUSTOM Xray config prepared (TCP preflight skipped)")
                true
            }
            else -> {
                testDirectTcpConnection(preparedConfig.serverIp, preparedConfig.serverPort)
            }
        }

        if (!transportReachable) {
            emitLog("FATAL: Direct TCP connection to the pinned endpoint failed.")
            failStartup(forSessionId)
            return
        }

        // Diagnostics for field verification: echo the effective v2rayNG
        // DNS/mux values taken from the generated config. Never-throwing.
        logV2rayEffectiveConfig(preparedConfig.json)

        emitLog("Starting Xray core with tun fd=$fd for ${targetProtocol.title}...")
        val startup = try {
            synchronized(stopLock) {
                if (!ownsStartup(forSessionId)) return
                V2RayManager.beginStart(applicationContext, forSessionId, preparedConfig.json, fd) { _, status ->
                    val msg = status ?: return@beginStart
                    if (!msg.contains("RpcSession") && !msg.contains("IpcRuntime")) {
                        emitLog("XRAY: $msg")
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
        if (startup == null || withTimeoutOrNull(15_000L) { startup.await() } != true) {
            emitLog("FATAL: ${targetProtocol.title} core failed to acknowledge startup.")
            failStartup(forSessionId)
            return
        }
        currentCoroutineContext().ensureActive()
        synchronized(stopLock) {
            if (!ownsStartup(forSessionId)) return
            BroadcastStateManager.broadcastConnectedStateDetailed(applicationContext, targetProtocol)
            VpnStateManager.updateStateFromNativeForSession(2, forSessionId)
            if (isWireGuard) {
                emitLog("WireGuard Xray core acknowledged readiness (peer handshake not verified by core startup). Running diagnostic connectivity check via local proxy.")
            } else {
                emitLog("${targetProtocol.title} core acknowledged tunnel readiness. Running diagnostic connectivity check via local proxy.")
            }
            launchConnectivityCheck(forSessionId)
        }
    }

    /**
     * Field-verification diagnostics: parses the already-generated Xray JSON and
     * echoes the values that decided the previous bug — VPN DNS, remote/domestic
     * resolvers, mux on/off + values, and the UDP mode the proxy outbound will
     * use. Fully defensive: any parse issue just logs a fallback, never throws.
     */
    private fun logV2rayEffectiveConfig(configJson: String) {
        try {
            val s = V2raySettings
            val isWg = currentConnectedProtocol == VpnProtocol.WireGuard
            val effectiveVpnDns = if (isWg) s.WG_TUNNEL_DNS else s.VPN_DNS
            val effectiveRemoteDns = if (isWg) s.WG_TUNNEL_DNS else s.REMOTE_DNS
            emitLog("V2Ray VPN DNS (addDnsServer): $effectiveVpnDns")
            emitLog("V2Ray DNS: remote=$effectiveRemoteDns (via proxy), domestic=${s.DOMESTIC_DNS} (direct)")
            val root = JSONObject(configJson)
            val proxy = XrayConfigGenerator.findPrimaryProxyOutbound(root)
            val mux = proxy?.optJSONObject("mux")
            if (mux != null) {
                val enabled = mux.optBoolean("enabled", false)
                val conc = mux.optInt("concurrency", -1)
                val xudp = mux.optInt("xudpConcurrency", -1)
                val quic = mux.optString("xudpProxyUDP443", "")
                emitLog("V2Ray mux: enabled=$enabled concurrency=$conc xudpConcurrency=$xudp xudpProxyUDP443=$quic")
            } else {
                emitLog("V2Ray mux: <absent in outbound>")
            }
            // UDP mode: with mux+xudp enabled the outbound relays UDP via XUDP
            // inside the tunnel; otherwise UDP only reaches the proxy if the
            // transport supports it. Report the effective relay path.
            val udpMode = if (mux?.optBoolean("enabled") == true &&
                mux.optInt("xudpConcurrency", -1) > 0) "XUDP via proxy" else "direct/best-effort"
            emitLog("V2Ray UDP mode: $udpMode")
        } catch (t: Throwable) {
            emitLog("V2Ray diagnostics parse failed (${t.javaClass.simpleName})")
        }
    }

    private fun isUnderlyingNetworkMetered(): Boolean = runCatching {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching false
        val active = cm.activeNetwork
        if (active != null) {
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return@runCatching !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
        }
        @Suppress("DEPRECATION")
        val nonVpnNet = cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net)
            caps != null &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        if (nonVpnNet != null) {
            val caps = cm.getNetworkCapabilities(nonVpnNet)
            if (caps != null) {
                return@runCatching !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
        }
        cm.isActiveNetworkMetered
    }.getOrDefault(false)

    @androidx.annotation.Keep
    private fun establishTunNative(ip: String, dns: String, forSessionId: Long): Int {
        if (synchronized(stopLock) { !canPublishAnyConnectTun(forSessionId) }) return -1
        emitLog("Establishing standard TUN for OpenConnect...")
        if (VpnService.prepare(this) != null) {
            emitLog("FATAL: VPN consent not granted / revoked.")
            return -1
        }
        val settings = SettingsRepository(applicationContext)
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingConfigure = android.app.PendingIntent.getActivity(
            this, 0, launchIntent, android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Builder()
            .setSession("HybridNestVPN")
            .setConfigureIntent(pendingConfigure)
            .setMtu(settings.getOpenConnectMtu())
            .addAddress(ip, 32)
            .addRoute("0.0.0.0", 0)

        // `dns` may be a comma-joined list of ALL server-assigned resolvers (native
        // layer forwards the complete X-CSTP-DNS list). Each is added individually so
        // a second advertised resolver is not silently dropped.
        // Filter out IPv6/invalid DNS servers since the OpenConnect TUN is configured as IPv4-only.
        val serverDnsServers = dns.split(",")
            .map { it.trim() }
            .filter { SettingsValidator.isValidIpv4(it) }
        serverDnsServers.forEach { server -> builder.addDnsServer(server) }
        // Fallback ONLY when the server assigned no valid IPv4 resolvers.
        val fallbackDns = settings.getOpenConnectFallbackDns()
            .takeIf { SettingsValidator.isValidIpv4(it) }
            ?: SettingsRepository.DEFAULT_OC_FALLBACK_DNS
        if (serverDnsServers.isEmpty()) builder.addDnsServer(fallbackDns)
        emitLog("Builder DNS servers: ${serverDnsServers.ifEmpty { listOf("$fallbackDns (fallback; server assigned none)") }}")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val isMetered = isUnderlyingNetworkMetered()
            runCatching { builder.setMetered(isMetered) }
            emitLog("TUN metered state mirrored from underlying network: metered=$isMetered")
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP_MR1) builder.setBlocking(false)

        // RoutingRefusedException propagates to the caller (JNI callback wrapper or
        // startV2Ray) which reports the refusal; never silently widened to global.
        val pfd = try {
            applyPerAppRouting(builder)
            builder.establish()
        } catch (e: dev.rouzbeh.hybridvpn.core.routing.RoutingRefusedException) {
            emitLog("FATAL: Connection refused by routing policy: " + e.message)
            activeSessionParams = null
            stopNetworkMonitor()
            throw e // Refusals must not be masked as generic establish failures.
        } catch (t: Throwable) {
            emitLog("FATAL: establish() threw: ${t.message}")
            null
        } ?: return -1

        return synchronized(stopLock) {
            if (!canPublishAnyConnectTun(forSessionId)) {
                runCatching { pfd.close() }
                return@synchronized -1
            }
            val duplicate = try {
                ParcelFileDescriptor.dup(pfd.fileDescriptor)
            } catch (_: java.io.IOException) {
                runCatching { pfd.close() }
                emitLog("Unable to duplicate the AnyConnect tunnel descriptor.")
                return@synchronized -1
            }
            try {
                RoutingPolicyStatus.publish(
                    sessionId = forSessionId,
                    revision = sessionRoutingPolicy?.revision ?: -1L,
                    protocol = VpnProtocol.OpenConnect.title,
                    nowMs = System.currentTimeMillis()
                )
                // Transfer a duplicate to the JNI worker. The original remains service-owned.
                val nativeFd = duplicate.detachFd()
                vpnInterface = pfd
                nativeFd
            } catch (failure: Throwable) {
                runCatching { duplicate.close() }
                runCatching { pfd.close() }
                throw failure
            }
        }
    }

    private fun canPublishAnyConnectTun(forSessionId: Long): Boolean =
        ownsStartup(forSessionId) && currentConnectedProtocol == VpnProtocol.OpenConnect && vpnInterface == null

    private fun canPublishXrayTun(forSessionId: Long): Boolean =
        ownsStartup(forSessionId) &&
            (currentConnectedProtocol == VpnProtocol.V2rayNG || currentConnectedProtocol == VpnProtocol.WireGuard) &&
            vpnInterface == null

    private fun establishTunNative(
        ip: String,
        dns: String,
        excludedServerIp: InetAddress?,
        tunMtu: Int = XrayConfigGenerator.DEFAULT_TUN_MTU,
        forSessionId: Long
    ): Int {
        if (synchronized(stopLock) { !canPublishXrayTun(forSessionId) }) return -1
        if (VpnService.prepare(this) != null) {
            emitLog("FATAL: VPN consent not granted / revoked.")
            return -1
        }
        val mtu = tunMtu.coerceIn(1280, 1500)
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingConfigure = android.app.PendingIntent.getActivity(
            this, 0, launchIntent, android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Builder()
            .setSession("HybridNestVPN")
            .setConfigureIntent(pendingConfigure)
            .setMtu(mtu)
            .addAddress(ip, 32)

        if (excludedServerIp != null && excludedServerIp !is Inet4Address) {
            emitLog("FATAL: IPv6 proxy endpoints are unsupported by the current TUN.")
            return -1
        }

        // Route strategy differs per mode:
        //
        // Global / Bypass: Xray runs in-process and dials the proxy server on
        //   the underlying network. The app's UID is explicitly excluded from
        //   the TUN (addDisallowedApplication) in Global/Bypass, so Xray's
        //   transport sockets never enter the tunnel — the route table is only
        //   consulted for tunneled UIDs, and the server IP exclusion is
        //   belt-and-suspenders.
        //
        // Allow: the VPN app is NOT in the allowed set (see applyPerAppRouting),
        //   so Xray's sockets are already UID-excluded. A plain 0.0.0.0/0 default
        //   route is correct and simpler than complementary routes — the route
        //   table does not affect the app's own traffic (no loop risk). The
        //   complementary-route trick was added in 1fd3ac5 on an unverified
        //   theory that a plain default route "swallows the server IP"; that
        //   theory is wrong because Xray's transport is outside the TUN by UID.
        //
        // IPv6 is intentionally NOT added: the TUN is IPv4-only, and the
        // framework's makeLinkProperties() already installs an RTN_UNREACHABLE
        // ::/0 route, giving allowed apps fast-fallback to IPv4. Advertising a
        // v6 address + route would attract Happy Eyeballs v6 traffic into a TUN
        // whose DNS (queryStrategy=UseIPv4) returns no AAAA records, creating a
        // black-hole — the very symptom this avoids.
        val policy = sessionRoutingPolicy
        val isAllowMode = policy != null && policy.enabled &&
            policy.mode == dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy.Mode.ALLOW
        if (isAllowMode || excludedServerIp == null) {
            builder.addRoute("0.0.0.0", 0)
            if (isAllowMode) {
                emitLog("V2Ray Allow mode: using full default route (app excluded from tunnel; no loop risk)")
            } else {
                emitLog("Using full default route (app excluded from tunnel; no loop risk)")
            }
        } else {
            builder.addIpv4DefaultRouteExcept(excludedServerIp)
            emitLog("Excluded Xray server from VPN routes")
        }

        // Xray config is pinned to IPs, so `dns` is a literal resolver address here;
        // parse defensively anyway (comma-joined list convention shared with the
        // OpenConnect path).
        val serverDnsServers = dns.split(",")
            .map { it.trim() }
            .filter { SettingsValidator.isValidIpv4(it) }
        val fallbackDns = if (currentConnectedProtocol == VpnProtocol.WireGuard) {
            V2raySettings.DEFAULT_WG_TUNNEL_DNS
        } else {
            V2raySettings.DEFAULT_VPN_DNS
        }
        serverDnsServers.forEach { server -> builder.addDnsServer(server) }
        if (serverDnsServers.isEmpty()) builder.addDnsServer(fallbackDns)
        emitLog("Builder DNS servers: ${serverDnsServers.ifEmpty { listOf("$fallbackDns (fallback)") }} (IPv4 default route excluding Xray endpoint)")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val isMetered = isUnderlyingNetworkMetered()
            runCatching { builder.setMetered(isMetered) }
            emitLog("TUN metered state mirrored from underlying network: metered=$isMetered")
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP_MR1) builder.setBlocking(false)

        val pfd = try {
            applyPerAppRouting(builder)
            builder.establish()
        } catch (e: dev.rouzbeh.hybridvpn.core.routing.RoutingRefusedException) {
            activeSessionParams = null
            stopNetworkMonitor()
            throw e // Refusals must not be masked as generic establish failures.
        } catch (t: Throwable) {
            emitLog("FATAL: establish() threw: ${t.message}")
            null
        } ?: run {
            emitLog("FATAL: establish() returned null (no consent or another VPN owns the slot).")
            return -1
        }

        return synchronized(stopLock) {
            if (!canPublishXrayTun(forSessionId)) {
                runCatching { pfd.close() }
                return@synchronized -1
            }
            val duplicate = try {
                ParcelFileDescriptor.dup(pfd.fileDescriptor)
            } catch (_: java.io.IOException) {
                runCatching { pfd.close() }
                emitLog("Unable to duplicate the Xray tunnel descriptor.")
                return@synchronized -1
            }
            // Xray's Android TUN calls SetNonblock then duplicates its input.
            // Keep the input open and already nonblocking so native SetNonblock
            // only reads its flags. This avoids its close-on-F_SETFL-error path.
            // Prefer Android Os.fcntlInt on API 30+ so Xray/WireGuard sessions
            // do not invoke the OpenConnect-linked JNI bridge unnecessarily.
            val nonblockingReady = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    val flags = android.system.Os.fcntlInt(
                        duplicate.fileDescriptor,
                        android.system.OsConstants.F_GETFL,
                        0
                    )
                    if (flags and android.system.OsConstants.O_NONBLOCK == 0) {
                        android.system.Os.fcntlInt(
                            duplicate.fileDescriptor,
                            android.system.OsConstants.F_SETFL,
                            flags or android.system.OsConstants.O_NONBLOCK
                        )
                    }
                    (android.system.Os.fcntlInt(
                        duplicate.fileDescriptor,
                        android.system.OsConstants.F_GETFL,
                        0
                    ) and android.system.OsConstants.O_NONBLOCK) != 0
                }.getOrDefault(false)
            } else if (nativeLibLoaded) {
                ensureNonblockingFdNative(duplicate.fd)
            } else {
                false
            }
            if (!nonblockingReady) {
                runCatching { duplicate.close() }
                runCatching { pfd.close() }
                emitLog("Unable to prepare a nonblocking Xray tunnel descriptor.")
                return@synchronized -1
            }
            vpnInterface = pfd
            coreTunFd = duplicate
            RoutingPolicyStatus.publish(
                sessionId = forSessionId,
                revision = sessionRoutingPolicy?.revision ?: -1L,
                protocol = currentConnectedProtocol?.title ?: "OpenConnect",
                nowMs = System.currentTimeMillis()
            )
            emitLog(
                "Routing applied: tunnel established with policy r" +
                    (sessionRoutingPolicy?.revision ?: -1L) + " (session $forSessionId)"
            )
            duplicate.fd
        }
    }

    // WARNING: this method is the executable per-app routing contract.
    // Keep package APIs and method-specific self-package behavior aligned with
    // PerAppContractTest and docs/PER_APP_CONTRACT.md.
    // Never mix allow/disallow APIs or silently widen a refused ALLOW policy.
    // Update the test and document with every intentional contract change.
    private fun applyPerAppRouting(builder: Builder) {
        // The snapshot was captured at session start (establishSession); re-read it here.
        val policy = sessionRoutingPolicy
            ?: run {
                emitLog("Routing: no session snapshot, falling back to current settings")
                settingsRepository.snapshotRoutingPolicy()
            }
        emitLog("Routing: applying policy r${policy.revision}: ${policy.describe()}")

        val decision = dev.rouzbeh.hybridvpn.core.routing.RoutingPolicyResolver.resolveForTunnelStart(
            policy = policy,
            installedPackages = installedPackagesForRouting()
        )
        emitLog("Routing decision: ${decision.describe()}")

        when (decision) {
            is dev.rouzbeh.hybridvpn.core.routing.RoutingDecision.Global -> {
                // Global routing. Transport exception for V2Ray and DNS:
                // Xray dials the proxy server directly from this app's UID; without
                // the exclusion its outbound traffic would loop back into its TUN.
                // For V2Ray and WireGuard, the app must not enter the tunnel (Xray runs in-process).
                // OpenConnect uses protect() on transport sockets and stays
                // INSIDE the tunnel for diagnostics.
                if (currentConnectedProtocol == dev.rouzbeh.hybridvpn.service.VpnProtocol.V2rayNG ||
                    currentConnectedProtocol == dev.rouzbeh.hybridvpn.service.VpnProtocol.WireGuard) {
                    addDisallow(builder, packageName)
                }
                android.util.Log.d("PerAppDebug", "Global $currentConnectedProtocol policy=${policy.describe()}")
            }

            is dev.rouzbeh.hybridvpn.core.routing.RoutingDecision.Allow -> {
                decision.prunedPackages.forEach {
                    emitLog("Routing: selected app not installed, pruned: $it")
                }
                var userPackagesAdded = 0
                decision.allowedPackages.forEach { pkg ->
                    if (addAllow(builder, pkg)) userPackagesAdded++
                }

                // Per-app Allow: the VPN app must be tunneled for OpenConnect
                // so its IP/location check (vpnNetwork.openConnection) sees the VPN exit.
                // OpenConnect transports are protected via protect() -> no loop risk.
                // For V2Ray and WireGuard the app must NOT be tunneled: Xray runs in this process
                // without protect(), allowing it would capture its transport -> loop.
                // V2Ray and WireGuard detect the exit via localhost HTTP proxy (127.0.0.1:10809).
                if (currentConnectedProtocol == dev.rouzbeh.hybridvpn.service.VpnProtocol.OpenConnect) {
                    val addedSelf = addAllow(builder, packageName)
                    if (addedSelf) {
                        emitLog("Routing: allowed self (OpenConnect Allow requires tunneled app for IP detection)")
                    }
                    android.util.Log.d("PerAppDebug", "Allow OpenConnect: userAdded=$userPackagesAdded selfAdded=$addedSelf packages=${decision.allowedPackages.sorted()} pruned=${decision.prunedPackages.sorted()}")
                } else if (currentConnectedProtocol == dev.rouzbeh.hybridvpn.service.VpnProtocol.V2rayNG ||
                           currentConnectedProtocol == dev.rouzbeh.hybridvpn.service.VpnProtocol.WireGuard) {
                    android.util.Log.d("PerAppDebug", "Allow ${currentConnectedProtocol?.title}: userAdded=$userPackagesAdded packages=${decision.allowedPackages.sorted()} pruned=${decision.prunedPackages.sorted()} (self NOT added to avoid Xray loop)")
                } else {
                    // DNS (and any other protocol): self is NOT added.
                    android.util.Log.d("PerAppDebug", "Allow $currentConnectedProtocol: userAdded=$userPackagesAdded packages=${decision.allowedPackages.sorted()}")
                }

                if (userPackagesAdded == 0) {
                    // Every user selection vanished at Builder time: refuse rather
                    // than establish an empty tunnel.
                    val msg = "All user-selected apps vanished before TUN creation; refusing establishment (allow policy not widened)."
                    emitLog("Routing: REFUSED - $msg")
                    throw RoutingRefusedException(msg)
                }
            }

            is dev.rouzbeh.hybridvpn.core.routing.RoutingDecision.Bypass -> {
                decision.prunedPackages.forEach {
                    emitLog("Routing: selected app not installed, pruned: $it")
                }
                decision.disallowedPackages.forEach { addDisallow(builder, it) }
                if (currentConnectedProtocol == dev.rouzbeh.hybridvpn.service.VpnProtocol.V2rayNG ||
                    currentConnectedProtocol == dev.rouzbeh.hybridvpn.service.VpnProtocol.WireGuard) {
                    addDisallow(builder, packageName)
                }
                android.util.Log.d("PerAppDebug", "Bypass $currentConnectedProtocol policy=${policy.describe()} disallowed=${decision.disallowedPackages.sorted()} pruned=${decision.prunedPackages.sorted()}")
            }

            is dev.rouzbeh.hybridvpn.core.routing.RoutingDecision.Refused -> {
                // allow-mode with no usable apps: refuse loudly. Never widen to global.
                emitLog("Routing: REFUSED — ${decision.reason}")
                throw dev.rouzbeh.hybridvpn.core.routing.RoutingRefusedException(decision.reason)
            }
        }
    }

    /**
     * Adds an allow rule. Returns true when the package was actually added to the
     * Builder; false when it vanished (NameNotFoundException). Throws on API-misuse
     * (UnsupportedOperationException) so mixed allow/disallow calls are never
     * silently absorbed.
     */
    private fun addAllow(builder: Builder, pkg: String): Boolean {
        return try {
            builder.addAllowedApplication(pkg)
            emitLog("Routing: allowed app: $pkg")
            true
        } catch (e: PackageManager.NameNotFoundException) {
            emitLog("Routing: package vanished, not added: $pkg")
            false
        } catch (e: UnsupportedOperationException) {
            // Builder API contract: a disallowed rule was already present.
            emitLog("Routing: MIXED API USAGE detected (allow after disallow): $pkg")
            throw e
        }
    }

    private fun addDisallow(builder: Builder, pkg: String) {
        try {
            builder.addDisallowedApplication(pkg)
            emitLog("Routing: disallowed app: $pkg")
        } catch (e: PackageManager.NameNotFoundException) {
            emitLog("Routing: package vanished, not added: $pkg")
        } catch (e: UnsupportedOperationException) {
            emitLog("Routing: MIXED API USAGE detected (disallow after allow): $pkg")
            throw e
        }
    }

    private fun installedPackagesForRouting(): Set<String> {
        return try {
            packageManager.getInstalledApplications(0)
                .asSequence()
                .map { it.packageName }
                .toSet()
        } catch (t: Throwable) {
            // Empty set means every selected package would be "pruned": in allow mode
            // this refuses the connection instead of widening it. Fail closed.
            emitLog("Routing: failed to enumerate installed packages (fail-closed): ${t.message}")
            emptySet()
        }
    }

    /**
     * Diagnostic-only connectivity check for the CURRENT session.
     *
     * Runs the bounded check via [ConnectivityDiagnostics]; a non-Verified verdict
     * is reported as DEGRADED (VpnStateManager.connectivityDegraded) — it NEVER
     * tears down the tunnel. Real engine failures reach the service through the
     * native state callback and are handled separately.
     *
     * Session-safety: [forSessionId] is captured at launch; the check job is
     * cancelled by stopAllEngines, and every state update re-checks that the
     * session is still current. A superseded check cannot stop or update a newer
     * session.
     */
    private fun launchConnectivityCheck(forSessionId: Long) {
        checkJob?.cancel()
        checkJob = serviceScope.launch {
            val settings = SettingsRepository(applicationContext)
            if (!settings.isConnectivityCheckEnabled()) {
                emitLog("Post-connect connectivity check skipped (disabled in Features settings).")
                return@launch
            }
            // Preserve the protocol captured at check start; V2Ray checks run in
            // startV2Ray with the local HTTP proxy instead.
            val proto = currentConnectedProtocol
            val isXray = proto == VpnProtocol.V2rayNG || proto == VpnProtocol.WireGuard
            val proxy = if (isXray) java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 10809)) else java.net.Proxy.NO_PROXY

            emitLog("Connectivity check starting (diagnostic only; will NOT disconnect).")
            val verdict = ConnectivityDiagnostics.runCheck(
                context = applicationContext,
                sessionId = forSessionId,
                budgetMs = 12_000,
                proxy = proxy,
                probeUrl = settings.getPingTestUrl(),
                onLog = { line -> emitLog(line) }
            )

            // Session-safety: only the owning session may publish its verdict.
            synchronized(stopLock) {
                if (!ownsStartup(forSessionId)) {
                    android.util.Log.d(TAG, "Connectivity verdict from superseded session $forSessionId discarded")
                    return@launch
                }
                when (verdict) {
                    is ConnectivityDiagnostics.Verdict.Verified -> {
                        VpnStateManager.setConnectivityDegraded(false)
                        emitLog("Connectivity VERIFIED (public endpoint reachable through tunnel).")
                    }
                    else -> {
                        // Degraded ≠ dead: the tunnel stays up. Preserve private/corporate
                        // VPNs that intentionally cannot reach the public check endpoint.
                        VpnStateManager.setConnectivityDegraded(true)
                        emitLog("Connectivity DEGRADED: ${verdict::class.java.simpleName} - ${verdict}")
                        emitLog("Tunnel remains up; this is diagnostic only (private VPNs legitimately fail this check).")
                    }
                }
            }
        }
    }

    private fun startNetworkMonitor(forSessionId: Long) {
        if (isIntentionalDisconnect || activeSessionParams == null) return
        stopNetworkMonitor(cancelRecoveryJob = true)
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(stopLock) {
                    if (!ownsStartup(forSessionId) ||
                        synchronized(networkMonitorLock) { networkCallback !== this }
                    ) return
                    val wasWaiting = networkRecoveryTracker.isWaitingForNetwork
                    when (networkRecoveryTracker.onNetworkAvailable(network.networkHandle)) {
                        NetworkRecoveryTracker.RecoveryAction.RECONNECT -> {
                            if (!wasWaiting && (System.currentTimeMillis() - networkMonitorStartedAtMs) < 500L) {
                                return
                            }
                            scheduleNetworkReconnect(forSessionId, network)
                        }
                        else -> Unit
                    }
                }
            }

            override fun onLost(network: Network) {
                synchronized(stopLock) {
                    if (!ownsStartup(forSessionId) ||
                        synchronized(networkMonitorLock) { networkCallback !== this }
                    ) return
                    when (networkRecoveryTracker.onNetworkLost(network.networkHandle)) {
                        NetworkRecoveryTracker.RecoveryAction.ENTER_WAITING -> enterWaitingForNetwork(forSessionId)
                        NetworkRecoveryTracker.RecoveryAction.RECONNECT -> scheduleNetworkReconnect(forSessionId, null)
                        NetworkRecoveryTracker.RecoveryAction.NONE -> Unit
                    }
                }
            }
        }
        synchronized(networkMonitorLock) {
            if (sessionId != forSessionId || isIntentionalDisconnect) return
            networkRecoveryTracker.reset()
            networkMonitorStartedAtMs = System.currentTimeMillis()
            connectivityManager = cm
            networkCallback = callback
            try {
                cm.registerNetworkCallback(request, callback)
            } catch (t: Throwable) {
                networkCallback = null
                connectivityManager = null
                emitLog("Network monitor registration failed (non-fatal): ${t.message}")
            }
        }
    }

    private fun stopNetworkMonitor(cancelRecoveryJob: Boolean = true) {
        if (cancelRecoveryJob) {
            networkRecoveryJob?.cancel()
            networkRecoveryJob = null
        }
        val cm: ConnectivityManager?
        val cb: ConnectivityManager.NetworkCallback?
        synchronized(networkMonitorLock) {
            cm = connectivityManager
            cb = networkCallback
            connectivityManager = null
            networkCallback = null
            networkRecoveryTracker.reset()
        }
        if (cm != null && cb != null) {
            try {
                cm.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {}
        }
        VpnStateManager.setWaitingForNetwork(false)
    }

    private fun enterWaitingForNetwork(forSessionId: Long) {
        if (sessionId != forSessionId || isIntentionalDisconnect) return
        networkRecoveryJob?.cancel()
        networkRecoveryJob = null
        // In-session kill-switch: keep vpnInterface open so tunneled traffic cannot leak outside VPN.
        VpnStateManager.setWaitingForNetwork(true)
        emitLog("Underlying internet lost — holding TUN interface and waiting for network...")
        val title = currentConnectedProtocol?.title ?: "HybridNest"
        notifyIfChanged(title, "Waiting for network...", bypassIntervalThrottle = true)
    }

    private fun scheduleNetworkReconnect(forSessionId: Long, recoveredNetwork: Network?) {
        networkRecoveryJob?.cancel()
        networkRecoveryJob = serviceScope.launch {
            delay(1200L)
            val now = System.currentTimeMillis()
            val sinceLast = now - lastAutoReconnectAtMs
            if (sinceLast < 3000L) {
                delay(3000L - sinceLast)
            }
            synchronized(stopLock) {
                if (!isActive ||
                    !ownsStartup(forSessionId) ||
                    networkRecoveryTracker.isWaitingForNetwork
                ) {
                    return@launch
                }
                val params = activeSessionParams ?: return@launch
                lastAutoReconnectAtMs = System.currentTimeMillis()
                runCatching {
                    setUnderlyingNetworks(recoveredNetwork?.let { arrayOf(it) })
                }
                VpnStateManager.prepareForAutoReconnect()
                VpnStateManager.setWaitingForNetwork(false)
                emitLog("Underlying network recovered/changed — reconnecting tunnel...")
                stopNetworkMonitor(cancelRecoveryJob = false)
                launchSession(
                    requestedProtocol = params.protocol.title,
                    profileOverride = params.profile,
                    isAutoReconnect = true
                )
            }
        }
    }

    private fun stopAllEngines(
        reason: String = "unspecified",
        intentional: Boolean,
        startId: Int = -1,
        isReconnectStop: Boolean = false,
        preserveFailure: Boolean = false
    ): Unit = synchronized(stopLock) {
        val forSession = sessionId
        val preStopState = VpnStateManager.connectionState.value
        val effectiveReconnectStop = isReconnectStop || preStopState == ConnectionState.RECONNECTING
        if (reason == "service destroyed" &&
            preStopState.isTerminal &&
            vpnInterface == null &&
            coreTunFd == null
        ) {
            activeSessionParams = null
            stopNetworkMonitor()
            VpnStateManager.clearPreservedUptime()
            VpnStateManager.stopEngine()
            Log.d(TAG, "stopAllEngines: service destroyed after session $forSession already terminal ($preStopState); skipping duplicate teardown")
            return
        }
        val finished = CompletableDeferred<Unit>()
        val priorStop = synchronized(stopLock) {
            if (sessionId != forSession || (stoppingSessionId == forSession && forSession != 0L)) {
                Log.d(TAG, "stopAllEngines: teardown of session $forSession already in progress; duplicate request ignored ($reason)")
                return
            }
            stoppingSessionId = forSession
            val previous = stopJob
            stopJob = finished
            previous
        }
        stopReason = reason
        val stopStartMs = System.currentTimeMillis()
        val teardownStartMs = SystemClock.elapsedRealtime()
        val shouldApplyDisconnectVisualFloor =
            intentional && !effectiveReconnectStop && reason != "service destroyed" && !preStopState.isTerminal
        Log.d(TAG, "Stopping all engines (session $forSession, intentional=$intentional, reconnectStop=$effectiveReconnectStop, reason=$reason, preState=$preStopState)...")

        if (intentional) {
            isIntentionalDisconnect = true
            VpnStateManager.beginIntentionalCancel()
        }
        activeSessionParams = null
        stopNetworkMonitor()
        VpnStateManager.clearPreservedUptime()
        VpnStateManager.stopEngine()

        // Immediately interrupt any blocking OpenConnect socket syscall (connect/TLS/read)
        // before launching the async teardown job.
        if (nativeLibLoaded) {
            try { interruptOpenConnectNative(forSession) } catch (e: Throwable) { Log.w(TAG, "interruptOpenConnectNative failed", e) }
        }

        val targetTransitionState = VpnStopIntentGuard.resolveStopTransitionState(
            preStopState = preStopState,
            isReconnectStop = isReconnectStop
        )
        if (!preStopState.isTerminal || preStopState == ConnectionState.CANCELLED) {
            VpnStateManager.updateState(targetTransitionState)
        }

        connectionJob?.cancel()
        connectionJob = null
        checkJob?.cancel()
        checkJob = null
        if (!effectiveReconnectStop) {
            notificationJob?.cancel()
            notificationJob = null

            // Signal the UI/ViewModel that a disconnect was requested.
            VpnActionBus.disconnectFlow.tryEmit(Unit)
        }

        val stopProtocol = currentConnectedProtocol
        currentConnectedProtocol = null
        sessionRoutingPolicy = null
        RoutingPolicyStatus.clearActive(forSession, intentional, reason)
        val descriptors = takeTunnelDescriptors()

        stopScope.launch {
            priorStop?.join()
            val openConnectStopped = !nativeLibLoaded || runCatching { stopOpenConnectNative(forSession) }.getOrDefault(false)
            val releaseDescriptors: (() -> Unit)? = if (descriptors.first != null || descriptors.second != null) {
                { closeTunnelDescriptors(descriptors) }
            } else {
                null
            }
            val xrayStopped = runCatching {
                V2RayManager.stopCore(forSession, releaseDescriptors)
            }.getOrDefault(false)
            val released = openConnectStopped && xrayStopped
            if (!released) {
                emitLog("Native shutdown exceeded its deadline. Resources remain with the engine.")
            }

            if (shouldApplyDisconnectVisualFloor && (forSession == sessionId && forSession == VpnStateManager.currentSessionId)) {
                val teardownElapsedMs = SystemClock.elapsedRealtime() - teardownStartMs
                if (teardownElapsedMs < 280L) {
                    delay(280L - teardownElapsedMs)
                }
            }

            // These mutate GLOBAL process state (system proxy props, process
            // network binding, the broadcast "Ready" detailed-state). A stale
            // teardown from a SUPERSEDED session must not apply them while a
            // newer session is live -> gate by session like the stopSelf path.
            if (forSession == sessionId && forSession == VpnStateManager.currentSessionId) {
                try {
                    System.clearProperty("socksProxyHost"); System.clearProperty("socksProxyPort")
                    System.clearProperty("http.proxyHost"); System.clearProperty("http.proxyPort")
                    System.clearProperty("https.proxyHost"); System.clearProperty("https.proxyPort")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        (getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.bindProcessToNetwork(null)
                    }
                } catch (_: Throwable) {}
                if (!effectiveReconnectStop) {
                    BroadcastStateManager.broadcastReadyState(applicationContext)
                }
            }

            if (forSession == sessionId && forSession == VpnStateManager.currentSessionId) {
                VpnStateManager.clearIntentionalCancel()
                if (!effectiveReconnectStop) {
                    if (!released) {
                        VpnStateManager.updateStateFromNativeForSession(VpnStateManager.NATIVE_STOP_UNFINISHED, forSession)
                    } else if (!preserveFailure) {
                        VpnStateManager.updateStateFromNativeForSession(0, forSession)
                    }
                    withContext(Dispatchers.Main) {
                        if (forSession == sessionId && forSession == VpnStateManager.currentSessionId) {
                            try {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                    stopForeground(STOP_FOREGROUND_REMOVE)
                                } else {
                                    @Suppress("DEPRECATION")
                                    stopForeground(true)
                                }
                                getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
                                notificationUpdateGate.reset()
                            } catch (_: Throwable) {}
                            if (startId != -1) {
                                stopSelfResult(startId)
                            } else {
                                stopSelf()
                            }
                        }
                    }
                }
            }
            if (released) {
                val elapsedMs = System.currentTimeMillis() - stopStartMs
                val safeReason = LogRedactor.redact(reason)
                Log.d(TAG, "Teardown of session $forSession complete in ${elapsedMs}ms (reason=$safeReason).")
                LogStore.append(
                    stopProtocol?.title ?: "OpenConnect",
                    "Teardown complete in ${elapsedMs}ms (reason=$safeReason)"
                )
            }
            if (released) VpnActionBus.teardownComplete.tryEmit(forSession)
        }.invokeOnCompletion {
            synchronized(stopLock) {
                if (stoppingSessionId == forSession) {
                    stoppingSessionId = null
                }
            }
            finished.complete(Unit)
        }
        Unit
    }

    private fun replyToStateSyncRequest() {
        VpnStateManager.initPersist(applicationContext)
        VpnStateManager.refreshPersistedStartTime(applicationContext)
        if (vpnInterface != null || VpnStateManager.connectionState.value == ConnectionState.CONNECTED) {
            // Re-broadcast CONNECTED even if vpnInterface handle was transiently null
            // due to service restart race; authoritative state is connectionState.
            val proto = currentConnectedProtocol ?: VpnProtocol.OpenConnect
            BroadcastStateManager.broadcastConnectedStateDetailed(applicationContext, proto)
            // Ensure persisted start time is authoritative for re-entry uptime.
            if (VpnStateManager.connectionStartTime == 0L) {
                val t = VpnStateManager.connectionStartTime
                // initPersist already restored it if available; nothing else to do.
                android.util.Log.d(TAG, "replyToStateSyncRequest: CONNECTED sync, startTime=$t")
            }
        } else BroadcastStateManager.broadcastReadyState(applicationContext)
    }

    override fun onRevoke() {
        isIntentionalDisconnect = true
        activeSessionParams = null
        stopNetworkMonitor()
        VpnStateManager.clearPreservedUptime()
        VpnStateManager.stopEngine()
        stopAllEngines(reason = "VPN revoked by system/user (onRevoke)", intentional = true)
        super.onRevoke()
    }

    override fun onDestroy() {
        screenStateReceiver?.let { receiver ->
            try {
                unregisterReceiver(receiver)
            } catch (_: Throwable) {}
        }
        screenStateReceiver = null
        notificationUpdateGate.reset()
        VpnStateManager.setScreenInteractive(true)
        isIntentionalDisconnect = true
        activeSessionParams = null
        stopNetworkMonitor()
        VpnStateManager.clearPreservedUptime()
        VpnStateManager.stopEngine()
        serviceScope.cancel()
        stopAllEngines(reason = "service destroyed", intentional = true)
        super.onDestroy()
    }

    private external fun ensureNonblockingFdNative(fd: Int): Boolean
    private external fun configureOpenConnectNative(enableDtls: Boolean, dpdTimeout: Int)
    private external fun startOpenConnectNative(serverAddress: String, username: String, password: String, caFile: String, sessionId: Long): Boolean
    private external fun interruptOpenConnectNative(throughSessionId: Long)
    private external fun stopOpenConnectNative(throughSessionId: Long): Boolean

    private fun startOpenConnectPath(p: dev.rouzbeh.hybridvpn.data.local.VpnProfile, forSessionId: Long) {
        if (!nativeLibLoaded) { 
            emitLog("FATAL: native lib unavailable") 
            failStartup(forSessionId)
            return 
        }
        val settings = SettingsRepository(applicationContext).also { it.syncRuntimeSettings() }
        configureOpenConnectNative(
            enableDtls = settings.isOpenConnectDtlsEnabled(),
            dpdTimeout = settings.getOpenConnectDpdTimeout()
        )
        val caBundle = try {
            AnyConnectTrust.writeCaBundle(cacheDir)
        } catch (_: Exception) {
            emitLog("Could not load Android certificate trust")
            failStartup(forSessionId, VpnStateManager.CERTIFICATE_ERROR)
            return
        }
        synchronized(stopLock) {
            if (!ownsStartup(forSessionId)) return
            if (!startOpenConnectNative(p.serverAddress, p.username, p.password, caBundle.absolutePath, forSessionId)) {
                failStartup(forSessionId, VpnStateManager.NATIVE_STOP_UNFINISHED)
            }
        }
    }
}
