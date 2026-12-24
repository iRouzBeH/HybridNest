package dev.rouzbeh.hybridvpn.feature.dashboard

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import dev.rouzbeh.hybridvpn.service.CountryConfidence
import dev.rouzbeh.hybridvpn.service.IpConfidence
import androidx.room.withTransaction
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.rouzbeh.hybridvpn.data.local.AppDatabase
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import dev.rouzbeh.hybridvpn.core.routing.RoutingDecision
import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicyResolver
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelCommitResult
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelDraft
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelError
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelExitDecision
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelOperationResult
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfile
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfileOperations
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelValidationResult
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelingValidator
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.V2RayManager
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.XrayRuntimeInitializationException
import dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardConfig
import dev.rouzbeh.hybridvpn.core.vpn.wireguard.WireGuardParsedConfig
import dev.rouzbeh.hybridvpn.core.utils.LogRedactor
import dev.rouzbeh.hybridvpn.data.model.AppInfo
import dev.rouzbeh.hybridvpn.data.repository.SettingsRepository
import dev.rouzbeh.hybridvpn.service.BroadcastStateManager
import dev.rouzbeh.hybridvpn.service.ConnectionState
import dev.rouzbeh.hybridvpn.service.DetailedState
import dev.rouzbeh.hybridvpn.service.HybridVpnService
import dev.rouzbeh.hybridvpn.service.LogStore
import dev.rouzbeh.hybridvpn.service.NetworkInfo
import dev.rouzbeh.hybridvpn.service.RoutingPolicyStatus
import dev.rouzbeh.hybridvpn.service.VpnActionBus
import dev.rouzbeh.hybridvpn.service.VpnProtocol
import dev.rouzbeh.hybridvpn.service.VpnStateManager
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

private val subscriptionUpdateLock = AtomicBoolean(false)

internal fun canMutateServerOrTab(state: ConnectionState): Boolean =
    ConnectionLockGuard.evaluateControlTap(state) == LockActionOutcome.ALLOW

internal fun canModifySubscriptionGroup(
    subKey: String,
    state: ConnectionState,
    isSubscriptionUpdating: Boolean
): Boolean = isSubscriptionGroupKey(subKey) && !isSubscriptionUpdating && canMutateServerOrTab(state)

class DashboardViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application)
    private val dao = database.vpnProfileDao()
    private val settingsRepository = SettingsRepository(application)
    val settings: SettingsRepository get() = settingsRepository
    private var isIntentionalReconnect = false
    private var isInitialStateEmission = true
    private val logcatReaderLock = Mutex()
    private val _isWireGuardBatchPinging = MutableStateFlow(false)
    private var postDisconnectRefreshJob: Job? = null
    private var defaultNetworkDebounceJob: Job? = null
    private var defaultNetworkLostJob: Job? = null
    private var offlineNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private val defaultNetworkLock = Any()
    @Volatile private var currentDefaultNetwork: Network? = null
    @Volatile private var currentDefaultNetworkIdentity: NetworkIdentity? = null
    @Volatile private var preTunnelDirectIp: String? = null
    @Volatile private var lastObservedSessionId = 0L
    private val lastCompletedTeardownSessionId = MutableStateFlow(0L)
    private var postConnectCheckJob: Job? = null
    private var cancelJob: Job? = null
    private var serverSwitchJob: Job? = null
    private var wireGuardPingJob: Job? = null
    @Volatile private var subscriptionUpdateJob: Job? = null
    private val activeSubscriptionConnection = AtomicReference<HttpURLConnection?>(null)
    private val subscriptionUpdateCancelled = AtomicBoolean(false)

    private val disconnectCoordinator = DisconnectCoordinator(
        scope = viewModelScope,
        stateFlow = VpnStateManager.connectionState,
        setState = { VpnStateManager.updateState(it) },
        dispatchStopSignal = { dispatchVpnStop(getApplication()) },
        timeoutMs = 4_000L
    )

    private val v2rayPingCoordinator = V2rayPingCoordinator(
        scope = viewModelScope,
        ioDispatcher = Dispatchers.IO,
        concurrencyLimit = 5,
        ensureRuntimeReady = { V2RayManager.ensureCoreEnvReady(getApplication()) },
        measureDelay = { profile -> measureProfileDelay(profile) },
        persistPing = { profile, ping ->
            dao.updatePingIfConfigMatchesAndChanged(
                id = profile.id,
                expectedProtocol = profile.protocol,
                expectedServerAddress = profile.serverAddress,
                ping = ping
            )
        },
        onWarning = { message -> android.util.Log.w("DashboardViewModel", message) }
    )

    private val publicIpCoordinator = PublicIpLookupCoordinator(
        scope = viewModelScope,
        ioDispatcher = Dispatchers.IO,
        maxConcurrency = 2,
        maxProvidersPerLookup = 4,
        perRequestTimeoutMs = 3_500L,
        lookupDeadlineMs = 7_000L,
        cacheTtlMs = 60_000L,
        fetchProvider = { routeKey, url -> executeRouteScopedLookup(routeKey, url) },
        onPublish = { routeKey, info ->
            if (routeKey is LookupRouteKey.Disconnected &&
                !routeKey.networkIdentity.hasVpnTransport &&
                (info.ipConfidence == IpConfidence.CONFIRMED || info.ipConfidence == IpConfidence.UNCONFIRMED)
            ) {
                preTunnelDirectIp = info.ip
                VpnStateManager.lastKnownRealIp = info.ip
            }
            VpnStateManager.updateNetworkInfo(info)
        }
    )

    private val _sortedV2rayTabs = MutableStateFlow<Set<String>>(emptySet())
    val sortedV2rayTabs: StateFlow<Set<String>> = _sortedV2rayTabs.asStateFlow()
    val v2rayPingTabs: StateFlow<Set<String>> = v2rayPingCoordinator.pingTabs
    val singleLinksPingProgress: StateFlow<PingProgress?> = v2rayPingCoordinator.singleLinksProgress
    val v2rayPingingProfileIds: StateFlow<Set<Int>> = v2rayPingCoordinator.pingingProfileIds
    val isWireGuardBatchPinging: StateFlow<Boolean> = _isWireGuardBatchPinging.asStateFlow()
    private val isAnyBatchPinging: Flow<Boolean> = combine(
        v2rayPingTabs,
        _isWireGuardBatchPinging
    ) { tabs, wgBatch ->
        tabs.isNotEmpty() || wgBatch
    }.distinctUntilChanged()

    private val _v2rayTabOrder = MutableStateFlow<List<String>>(emptyList())
    val v2rayTabOrder: StateFlow<List<String>> = _v2rayTabOrder.asStateFlow()
    private val _v2raySelectedTab = MutableStateFlow(V2rayTabOrderResolver.SINGLE_LINKS_TAB)
    val v2raySelectedTab: StateFlow<String> = _v2raySelectedTab.asStateFlow()
    private val _subscriptionHeaderMetas = MutableStateFlow<Map<String, SubscriptionHeaderMeta>>(emptyMap())
    val subscriptionHeaderMetas: StateFlow<Map<String, SubscriptionHeaderMeta>> = _subscriptionHeaderMetas.asStateFlow()
    private val _singleLinksCleanupDialog = MutableStateFlow<SingleLinksCleanupDialogState?>(null)
    val singleLinksCleanupDialog: StateFlow<SingleLinksCleanupDialogState?> = _singleLinksCleanupDialog.asStateFlow()
    private val _isSingleLinksCleanupRunning = MutableStateFlow(false)
    val isSingleLinksCleanupRunning: StateFlow<Boolean> = _isSingleLinksCleanupRunning.asStateFlow()
    private var pendingSingleLinksCleanupSnapshot: SingleLinksCleanupSnapshot? = null
    private val singleLinksCleanupGeneration = AtomicLong(0L)
    private val singleLinksCleanupStateLock = Any()
    private var protocolRestoreJob: Job? = null

    val allProfiles: StateFlow<List<VpnProfile>> = dao.getAllProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedProtocol = MutableStateFlow("OpenConnect")
    val selectedProtocol: StateFlow<String> = _selectedProtocol.asStateFlow()

    val filteredProfiles: StateFlow<List<VpnProfile>> = combine(
        allProfiles.batchPresentation(
            isBatching = isAnyBatchPinging,
            coalesceMs = 100L,
            isStructuralChange = ::isProfileListStructuralChange
        ),
        _selectedProtocol,
        _sortedV2rayTabs
    ) { profiles, protocol, sortedTabs ->
        resolveFilteredProfiles(profiles, protocol, sortedTabs)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hasProfilesForSelectedProtocol: StateFlow<Boolean> = combine(
        allProfiles, _selectedProtocol
    ) { profiles, protocol ->
        profiles.any { it.protocol == protocol }
    }.distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            allProfiles.value.any { it.protocol == _selectedProtocol.value }
        )

    fun currentFilteredProfilesSnapshot(): List<VpnProfile> =
        resolveFilteredProfiles(allProfiles.value, _selectedProtocol.value, _sortedV2rayTabs.value)

    val activeProfile: StateFlow<VpnProfile?> = dao.getActiveProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _pendingRestoredProfile = MutableStateFlow<VpnProfile?>(null)
    val displayedActiveProfile: StateFlow<VpnProfile?> = combine(
        selectedProtocol,
        activeProfile,
        _pendingRestoredProfile
    ) { protocol, roomProfile, pendingProfile ->
        ProtocolSwitchResolver.resolveDisplayedActiveProfile(protocol, roomProfile, pendingProfile)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ProtocolSwitchResolver.resolveDisplayedActiveProfile(
            _selectedProtocol.value,
            activeProfile.value,
            _pendingRestoredProfile.value
        )
    )

    val connectionState: StateFlow<ConnectionState> = VpnStateManager.connectionState
    val speed: StateFlow<Pair<String, String>> = VpnStateManager.speed
    val networkInfo: StateFlow<NetworkInfo> = VpnStateManager.networkInfo
    val currentIpv4Observation: StateFlow<RouteScopedIpv4Observation?> = publicIpCoordinator.currentIpv4Observation
    val connectivityDegraded: StateFlow<Boolean> = VpnStateManager.connectivityDegraded
    val isWaitingForNetwork: StateFlow<Boolean> = VpnStateManager.isWaitingForNetwork

    /** Live Log now backed by process-scoped LogStore so it survives re-entry. */
    val currentLogs: StateFlow<List<String>> = combine(
        selectedProtocol, LogStore.openConnectLogs, LogStore.v2rayLogs, LogStore.wireguardLogs
    ) { protocol, ocLogs, v2Logs, wgLogs ->
        when (protocol) {
            "OpenConnect" -> ocLogs
            "WireGuard" -> wgLogs
            else -> v2Logs
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun clearLogs(protocol: String) { LogStore.clear(protocol) }

    fun clearAllProtocolLogs() {
        LogStore.clear("OpenConnect")
        LogStore.clear("WireGuard")
        LogStore.clear("v2rayNG")
        showToast("All logs cleared")
    }

    fun appendLog(protocol: String, log: String) { LogStore.append(protocol, log) }

    suspend fun captureLogs(protocol: String) {
        logcatReaderLock.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val currentPid = android.os.Process.myPid()
                    val cmd = buildLogcatCommand(protocol)
                    readOwnedLogProcess(
                        startProcess = { Runtime.getRuntime().exec(cmd) },
                        destroyProcess = ::destroyProcessSafely
                    ) { line ->
                        if (line.startsWith("--------- beginning of ") || line.contains("beginning of main")) {
                            return@readOwnedLogProcess
                        }
                        val parsed = LogStore.parseLogcatTimeLine(line)
                        if (parsed != null) {
                            if (parsed.pid != currentPid) return@readOwnedLogProcess
                            val cutoff = LogStore.getReplayCutoffMs(protocol)
                            val effectiveCutoff = if (parsed.hasMillis) cutoff else (cutoff / 1000L) * 1000L
                            if (parsed.epochMs < effectiveCutoff) return@readOwnedLogProcess
                            if (!LogStore.markLogcatLineIfNew(protocol, line)) return@readOwnedLogProcess
                            val msg = parsed.message
                            if (isDisplayableLogcatMessage(msg)) {
                                LogStore.appendHistorical(
                                    protocol = protocol,
                                    rawLine = LogRedactor.redact(msg),
                                    eventEpochMs = parsed.epochMs,
                                    timestampText = parsed.timeText,
                                    hasMillis = parsed.hasMillis,
                                    sourceTag = parsed.tag
                                )
                            }
                        } else {
                            if (!LogStore.markLogcatLineIfNew(protocol, line)) return@readOwnedLogProcess
                            val cleanLine = if (line.contains(": ")) line.substringAfter(": ") else line
                            if (isDisplayableLogcatMessage(cleanLine)) {
                                appendLog(protocol, LogRedactor.redact(cleanLine))
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (currentCoroutineContext().isActive) {
                        appendLog(protocol, LogRedactor.redact("Logcat capture error: ${e.message}"))
                    }
                }
            }
        }
    }

    private fun isDisplayableLogcatMessage(message: String): Boolean =
        message.isNotBlank() &&
            !message.contains("No work to do") &&
            !message.contains("DTLS packet") &&
            !message.contains("RpcSession") &&
            !message.contains("IpcRuntime")

    private fun buildLogcatCommand(protocol: String): Array<String> = when (protocol) {
        "v2rayNG", "WireGuard" -> arrayOf(
            "logcat", "-v", "time", "-T", "150",
            "HybridNestVPN:D", "GoLog:D", "libv2ray:D", "Go:D",
            "AndroidRuntime:E", "DEBUG:E", "libc:E", "System.err:W", "*:S"
        )
        else -> arrayOf(
            "logcat", "-v", "time", "-T", "150",
            "OpenConnect:D", "HybridNestJNI:D", "HybridNestVPN:D", "VPNService:D",
            "AndroidRuntime:E", "DEBUG:E", "libc:E", "*:S"
        )
    }

    private fun destroyProcessSafely(process: Process?) {
        if (process == null) return
        try {
            process.outputStream.close()
        } catch (_: Throwable) {}
        try {
            process.inputStream.close()
        } catch (_: Throwable) {}
        try {
            process.errorStream.close()
        } catch (_: Throwable) {}
        try {
            process.destroy()
        } catch (_: Throwable) {}
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && process.isAlive) {
                process.destroyForcibly()
            }
        } catch (_: Throwable) {}
    }

    private val _fallbackUptimeStart = MutableStateFlow(0L)
    val fallbackUptimeStart: StateFlow<Long> = _fallbackUptimeStart.asStateFlow()

    private val _pingResult = MutableStateFlow<String?>(null)
    val pingResult: StateFlow<String?> = _pingResult.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>()
    val toastMessage = _toastMessage.asSharedFlow()

    /**
     * Subscription-update results, delivered only to the v2rayNG server list.
     * Kept off the shared [toastMessage] flow so the message doesn't surface in
     * other methods' server lists. Emitted from the update coroutine on the main
     * dispatcher; collected by the screen-local toast.
     */
    private val _subscriptionToast = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val subscriptionToast = _subscriptionToast.asSharedFlow()

    private val _subscriptionUpdateState = MutableStateFlow(SubscriptionUpdateState())
    val subscriptionUpdateState: StateFlow<SubscriptionUpdateState> = _subscriptionUpdateState.asStateFlow()

    private fun showToast(message: String) {
        viewModelScope.launch { _toastMessage.emit(message) }
    }

    fun showDashboardToast(message: String) {
        showToast(message)
    }

    fun notifySettingsSaved(sectionName: String) {
        settingsRepository.syncRuntimeSettings()
        val msg = if (connectionState.value == ConnectionState.CONNECTED) {
            "$sectionName saved • Reconnect VPN to apply"
        } else {
            "$sectionName saved"
        }
        showToast(msg)
    }

    private val _installedApps = MutableStateFlow<List<AppInfo>>(emptyList())
    val installedApps: StateFlow<List<AppInfo>> = _installedApps.asStateFlow()

    private val _installedPackageNames = MutableStateFlow<Set<String>?>(null)
    val installedPackageNames: StateFlow<Set<String>?> = _installedPackageNames.asStateFlow()

    private val _installedAppsLoaded = MutableStateFlow(false)
    val installedAppsLoaded: StateFlow<Boolean> = _installedAppsLoaded.asStateFlow()

    private val _isRefreshingApps = MutableStateFlow(false)
    val isRefreshingApps: StateFlow<Boolean> = _isRefreshingApps.asStateFlow()

    private val _isSplitTunnelBusy = MutableStateFlow(false)
    val isSplitTunnelBusy: StateFlow<Boolean> = _isSplitTunnelBusy.asStateFlow()

    private val _isSplitTunnelSaving = MutableStateFlow(false)
    val isSplitTunnelSaving: StateFlow<Boolean> = _isSplitTunnelSaving.asStateFlow()

    private val _splitTunnelState = MutableStateFlow(settingsRepository.getSplitTunnelState())
    val splitTunnelState: StateFlow<SplitTunnelState> = _splitTunnelState.asStateFlow()

    val dashboardRoutingSummary: StateFlow<DashboardRoutingSummary> = combine(
        _splitTunnelState,
        _installedPackageNames
    ) { state, installed ->
        resolveDashboardRoutingSummary(
            state = state,
            installedPackages = installed,
            ownPackageName = ownPackageName()
        )
    }.distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            resolveDashboardRoutingSummary(
                state = _splitTunnelState.value,
                installedPackages = _installedPackageNames.value,
                ownPackageName = ownPackageName()
            )
        )

    private val _splitTunnelDraft = MutableStateFlow<SplitTunnelDraft?>(null)
    val splitTunnelDraft: StateFlow<SplitTunnelDraft?> = _splitTunnelDraft.asStateFlow()

    private val _splitTunnelEditorContext = MutableStateFlow(SplitTunnelEditorContext())
    val splitTunnelEditorContext: StateFlow<SplitTunnelEditorContext> = _splitTunnelEditorContext.asStateFlow()

    private val _splitTunnelExitWarning = MutableStateFlow<SplitTunnelEmptyPromptState?>(null)
    val splitTunnelExitWarning: StateFlow<SplitTunnelEmptyPromptState?> = _splitTunnelExitWarning.asStateFlow()

    private val _splitTunnelDialog = MutableStateFlow<SplitTunnelDialogState?>(null)
    val splitTunnelDialog: StateFlow<SplitTunnelDialogState?> = _splitTunnelDialog.asStateFlow()

    private var pendingSplitTunnelAction: SplitTunnelPendingAction? = null
    private var splitTunnelTransitionCounter: Long = 0L
    private var splitTunnelDraftVersion: Long = 0L
    private var splitTunnelSwitchGeneration: Long = 0L
    private var loadAppsJob: Job? = null
    private val splitTunnelCommitMutex = Mutex()
    private var latestCommittedSplitState: SplitTunnelState = _splitTunnelState.value

    private val _isRoutingPending = MutableStateFlow(false)
    val isRoutingPending: StateFlow<Boolean> = _isRoutingPending.asStateFlow()

    private val _isPerAppEnabled = MutableStateFlow(settingsRepository.isPerAppEnabled())
    val isPerAppEnabled: StateFlow<Boolean> = _isPerAppEnabled.asStateFlow()

    private val _isBypassMode = MutableStateFlow(settingsRepository.isBypassMode())
    val isBypassMode: StateFlow<Boolean> = _isBypassMode.asStateFlow()

    private var pingJob: Job? = null

    private fun clearLivePing() {
        pingJob?.cancel()
        pingJob = null
        _pingResult.value = null
    }

    private suspend fun activateProfileAndRemember(profile: VpnProfile) {
        settingsRepository.setLastServerId(profile.protocol, profile.id)
        dao.setExclusiveActiveProfile(profile.id)
    }

    // Subscription-info detection is shared with DashboardScreen so the UI and
    // the ViewModel agree on which profiles are informational cards.

    init {
        settingsRepository.migrateLegacyTabPrefsIfNeeded(application)
        _v2rayTabOrder.value = settingsRepository.getV2rayTabOrder()
        _v2raySelectedTab.value = settingsRepository.getV2rayLastSelectedTab() ?: V2rayTabOrderResolver.SINGLE_LINKS_TAB
        _subscriptionHeaderMetas.value = settingsRepository.getAllSubscriptionMeta()

        VpnStateManager.initPersist(application)
        // Re-hydrate in-memory start time if the process survived but
        // VpnStateManager's singleton lost its cached value (e.g. after
        // Activity recreation the ViewModel was GC'd but prefs still hold it).
        VpnStateManager.refreshPersistedStartTime(application)
        // Cache the flag now so replay logic can distinguish a real
        // state replay (collect immediately with isConnected==true) from a
        // normal emission. Must be computed BEFORE any coroutine collects.
        val initialIsConnected = VpnStateManager.connectionState.value.isConnected
        if (initialIsConnected) {
            // Hydrate fallback elapsed anchor only when authoritative connectionStartTime is absent.
            _fallbackUptimeStart.value = if (VpnStateManager.connectionStartTime > 0L) {
                0L
            } else {
                SystemClock.elapsedRealtime()
            }
        } else {
            VpnStateManager.updateNetworkInfo("Detecting...", "Detecting...", "un")
        }

        viewModelScope.launch {
            VpnStateManager.vpnLogs.collect { (protocol, msg) -> appendLog(protocol, msg) }
        }

        viewModelScope.launch {
            combine(selectedProtocol, activeProfile, _pendingRestoredProfile) { protocol, room, pending ->
                Triple(protocol, room, pending)
            }.collect { (protocol, room, pending) ->
                if (ProtocolSwitchResolver.shouldClearPendingProfile(protocol, room, pending)) {
                    _pendingRestoredProfile.value = null
                }
            }
        }

        viewModelScope.launch {
            // "applies after reconnect" state: recompute whenever the applied revision
            // changes (tunnel established/removed) or settings change.
            RoutingPolicyStatus.appliedRevision.collect {
                refreshRoutingPendingState()
            }
        }

        viewModelScope.launch {
            _singleLinksCleanupDialog
                .map { dialog -> dialog?.takeUnless { it.isExecuting }?.generation }
                .distinctUntilChanged()
                .collectLatest { openGeneration ->
                    if (openGeneration == null) return@collectLatest
                    combine(
                        connectionState,
                        activeProfile,
                        allProfiles,
                        v2rayPingTabs,
                        v2rayPingingProfileIds
                    ) { state, _, _, _, _ -> state }
                        .drop(1)
                        .collect {
                            invalidatePendingSingleLinksCleanupDialog()
                        }
                }
        }

        viewModelScope.launch {
            dev.rouzbeh.hybridvpn.service.VpnActionBus.disconnectFlow.collect {
                val current = VpnStateManager.connectionState.value
                if (current == ConnectionState.DISCONNECTING ||
                    current == ConnectionState.CANCELING ||
                    current == ConnectionState.RECONNECTING ||
                    isIntentionalReconnect ||
                    current.isTerminal
                ) {
                    android.util.Log.d("DashboardViewModel", "disconnectFlow: state=$current, intentionalReconnect=$isIntentionalReconnect, ignoring duplicate signal")
                } else {
                    cancelConnection(getApplication())
                }
            }
        }

        viewModelScope.launch {
            // Do not infer tunnel liveness from ConnectivityManager when this app
            // may be excluded from the tunnel (Allow mode for V2Ray, or any future
            // policy). That check incorrectly reports "no VPN" and forces a bogus
            // DISCONNECTED, which resets uptime and wipes the "Detecting..." state.
            // The service is authoritative: always ask it to sync state if we are
            // currently CONNECTED, otherwise ensure Ready state.
            val isConnected = VpnStateManager.connectionState.value.isConnected
            if (isConnected) {
                try {
                    val syncIntent = Intent(getApplication(), HybridVpnService::class.java).apply {
                        action = "ACTION_REQUEST_STATE_SYNC"
                    }
                    getApplication<Application>().startService(syncIntent)
                } catch (_: Exception) {
                    // Service not running (e.g. after process death while tunnel still technically exists)
                    // Keep CONNECTED UI and let uptime hydrate from persisted START_TIME.
                }
            } else {
                // Not connected: ensure UI is in Ready state without forcing DISCONNECTED
                // over an already-terminal state (avoids clobbering isInitialStateEmission logic).
                if (VpnStateManager.connectionState.value.isTerminal) {
                    BroadcastStateManager.broadcastReadyState(application)
                } else {
                    // Transitional state (CONNECTING etc) — request sync to recover.
                    try {
                        val syncIntent = Intent(getApplication(), HybridVpnService::class.java).apply {
                            action = "ACTION_REQUEST_STATE_SYNC"
                        }
                        getApplication<Application>().startService(syncIntent)
                    } catch (_: Exception) {}
                }
            }

            val active = dao.getActiveProfile().firstOrNull()
            val rememberedV2rayId = settingsRepository.getLastServerId("v2rayNG")
            if (rememberedV2rayId != null &&
                dao.getProfileById(rememberedV2rayId)?.protocol != "v2rayNG" &&
                settingsRepository.getLastServerId("v2rayNG") == rememberedV2rayId
            ) {
                if (active?.protocol == "v2rayNG") {
                    settingsRepository.setLastServerId("v2rayNG", active.id)
                } else {
                    settingsRepository.clearLastServerId("v2rayNG")
                }
            }
            if (active != null && settingsRepository.getLastServerId(active.protocol) == null) {
                settingsRepository.setLastServerId(active.protocol, active.id)
            }
            if (ConnectionLockGuard.isLocked(connectionState.value) && active != null) {
                _selectedProtocol.value = active.protocol
            } else {
                val targetProtocol = settingsRepository.getLastSelectedProtocol()
                    ?: active?.protocol?.takeIf { it in setOf("OpenConnect", "WireGuard", "v2rayNG") }
                    ?: "OpenConnect"
                _selectedProtocol.value = targetProtocol
                settingsRepository.setLastSelectedProtocol(targetProtocol)
                if (active?.protocol != targetProtocol && !ConnectionLockGuard.isLocked(connectionState.value)) {
                    val savedId = settingsRepository.getLastServerId(targetProtocol)
                    if (savedId != null) {
                        val savedProfile = dao.getProfileById(savedId)
                        if (savedProfile != null && savedProfile.protocol == targetProtocol) {
                            dao.setExclusiveActiveProfile(savedId)
                        } else {
                            settingsRepository.clearLastServerId(targetProtocol)
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            VpnStateManager.detailedConnectionStateFlow.collect { detailedState ->
                when (detailedState) {
                    is DetailedState.Connected -> {
                        _selectedProtocol.value = detailedState.activeProtocol.title
                        VpnStateManager.updateSelectionLockedState(true)
                    }
                    DetailedState.Ready -> {
                        VpnStateManager.updateSelectionLockedState(false)
                    }
                }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            val migrated = splitTunnelCommitMutex.withLock {
                settingsRepository.migrateLegacySplitTunnelIfNeeded().also {
                    latestCommittedSplitState = it
                }
            }
            withContext(Dispatchers.Main) {
                applyCommittedSplitState(migrated)
            }
        }
        registerDefaultNetworkMonitor()
        fetchInitialNetworkInfo()

        viewModelScope.launch {
            VpnActionBus.teardownComplete.collect { completedSessionId ->
                lastCompletedTeardownSessionId.value = completedSessionId
            }
        }

        viewModelScope.launch {
            VpnStateManager.isWaitingForNetwork.collect { waiting ->
                if (waiting) {
                    postConnectCheckJob?.cancel()
                    clearLivePing()
                }
            }
        }

        viewModelScope.launch {
            connectionState.collect { state ->
                if (isIntentionalReconnect) {
                    if (state == ConnectionState.CONNECTED || state == ConnectionState.ERROR || state == ConnectionState.FAILED) {
                        isIntentionalReconnect = false
                    } else {
                        clearLivePing()
                        VpnStateManager.stopEngine(getApplication())
                        if (state != ConnectionState.RECONNECTING) {
                            VpnStateManager.updateState(ConnectionState.RECONNECTING)
                        }
                        return@collect
                    }
                }

                if (state == ConnectionState.CONNECTED) {
                    VpnStateManager.startEngine(getApplication(), forceRestart = false)
                } else if (state == ConnectionState.DISCONNECTING || state == ConnectionState.CANCELING || state.isConnectingState) {
                    VpnStateManager.stopEngine(getApplication())
                }

                if (state == ConnectionState.CONNECTING) {
                    lastObservedSessionId = maxOf(lastObservedSessionId, VpnStateManager.currentSessionId)
                    invalidatePublicIpLookup(clearCache = true)
                    postDisconnectRefreshJob?.cancel()
                    postConnectCheckJob?.cancel()
                    cancelJob?.cancel()
                    clearLivePing()
                    VpnStateManager.updateNetworkInfo(NetworkInfo.detecting())
                    _fallbackUptimeStart.value = 0L // Force zero during connection phase
                    // Only clear logs when a NEW connection is about to be established,
                    // not on ViewModel recreation replay. The re-entry scenario replays
                    // CONNECTING only when a genuine new connection is starting; if we
                    // are replaying CONNECTING because the singleton still holds it from
                    // a previous session, the service's new sessionId will differ — but
                    // for correctness we gate on whether we actually transitioned INTO
                    // CONNECTING from a non-connecting state, not on replay.
                    // LogStore is process-scoped so naive clears would wipe history.
                    if (!isInitialStateEmission) {
                        clearLogs(activeProfile.value?.protocol ?: _selectedProtocol.value)
                    }
                } else if (state == ConnectionState.RECONNECTING) {
                    lastObservedSessionId = maxOf(lastObservedSessionId, VpnStateManager.currentSessionId)
                    invalidatePublicIpLookup(clearCache = true)
                    postDisconnectRefreshJob?.cancel()
                    postConnectCheckJob?.cancel()
                    clearLivePing()
                    VpnStateManager.updateNetworkInfo(NetworkInfo.detecting())
                } else if (state == ConnectionState.DISCONNECTING || state == ConnectionState.CANCELING) {
                    lastObservedSessionId = maxOf(lastObservedSessionId, VpnStateManager.currentSessionId)
                    invalidatePublicIpLookup(clearCache = true)
                    postDisconnectRefreshJob?.cancel()
                    postConnectCheckJob?.cancel()
                    clearLivePing()
                    VpnStateManager.updateNetworkInfo(NetworkInfo.detecting())
                } else if (state.isTerminal) {
                    if (state == ConnectionState.FAILED) {
                        VpnStateManager.connectionFailureMessage.value?.let(::showToast)
                    }
                    disconnectCoordinator.onStateChanged(state)
                    postConnectCheckJob?.cancel()
                    clearLivePing()
                    VpnStateManager.stopEngine(getApplication())
                    if (isInitialStateEmission) {
                        isInitialStateEmission = false
                    } else {
                        // Only stop things, do not reset persistent state here; VpnStateManager handles that internally
                        // when transitions actually happen natively, not just on UI reconnection.
                        _fallbackUptimeStart.value = 0L
                        VpnStateManager.updateSelectionLockedState(false)

                        invalidatePublicIpLookup(clearCache = true)
                        VpnStateManager.updateNetworkInfo(NetworkInfo.detecting())
                        schedulePostDisconnectIpRefresh(lastObservedSessionId)
                    }
                }

                if (state == ConnectionState.CONNECTED) {
                    lastObservedSessionId = maxOf(lastObservedSessionId, VpnStateManager.currentSessionId)
                    postDisconnectRefreshJob?.cancel()
                    if (VpnStateManager.connectionStartTime > 0L) {
                        _fallbackUptimeStart.value = 0L
                    } else if (_fallbackUptimeStart.value == 0L) {
                        _fallbackUptimeStart.value = SystemClock.elapsedRealtime()
                    }

                    val wasInitialReplay = isInitialStateEmission
                    if (isInitialStateEmission) {
                        isInitialStateEmission = false
                    }

                    // Reset IP/location/flag to the loading state immediately when
                    // entering CONNECTED so the card never flashes the previous
                    // ISP info before the VPN exit IP lookup completes.
                    val curNet = VpnStateManager.networkInfo.value
                    if (!wasInitialReplay || curNet.location == "Detecting..." || curNet.ip == "Detecting..." || curNet.ip == "Unknown") {
                        VpnStateManager.updateNetworkInfo(NetworkInfo.detecting())
                    }

                    // Track and cancel any prior postConnectCheckJob so a rapid
                    // disconnect->reconnect within 2s never lets the old session's
                    // delayed coroutine fire early during the new session.
                    val connectedSessionId = VpnStateManager.currentSessionId
                    postConnectCheckJob?.cancel()
                    postConnectCheckJob = viewModelScope.launch {
                        delay(2000.milliseconds)
                        if (isActive &&
                            connectionState.value == ConnectionState.CONNECTED &&
                            !VpnStateManager.isWaitingForNetwork.value &&
                            VpnStateManager.currentSessionId == connectedSessionId
                        ) {
                            fetchCurrentNetworkInfo()
                            testPing()
                        }
                    }
                }
            }
        }
    }

    fun setProtocol(protocol: String) {
        if (protocol !in setOf("OpenConnect", "WireGuard", "v2rayNG")) return
        if (ConnectionLockGuard.isLocked(connectionState.value)) return
        invalidatePendingSingleLinksCleanupDialog()

        val savedId = settingsRepository.getLastServerId(protocol)
        val matchedProfile = if (savedId != null) {
            allProfiles.value.firstOrNull { it.id == savedId && it.protocol == protocol }
        } else null

        _pendingRestoredProfile.value = matchedProfile
        _selectedProtocol.value = protocol
        settingsRepository.setLastSelectedProtocol(protocol)
        // Do NOT clear logs when switching protocol tabs; logs are per-protocol
        // buffers in LogStore and should persist until a new connection starts.

        protocolRestoreJob?.cancel()
        protocolRestoreJob = viewModelScope.launch(Dispatchers.IO) {
            if (ConnectionLockGuard.isLocked(connectionState.value)) return@launch
            val currentSavedId = settingsRepository.getLastServerId(protocol) ?: run {
                if (_selectedProtocol.value == protocol) {
                    _pendingRestoredProfile.value = null
                }
                return@launch
            }
            val savedProfile = dao.getProfileById(currentSavedId)
            if (savedProfile != null && savedProfile.protocol == protocol) {
                if (_selectedProtocol.value == protocol && !ConnectionLockGuard.isLocked(connectionState.value)) {
                    if (_pendingRestoredProfile.value?.id != currentSavedId && _selectedProtocol.value == protocol) {
                        _pendingRestoredProfile.value = savedProfile
                    }
                    if (dao.getActiveProfile().firstOrNull()?.id != currentSavedId) {
                        dao.setExclusiveActiveProfile(currentSavedId)
                    }
                }
            } else {
                settingsRepository.clearLastServerId(protocol)
                if (_selectedProtocol.value == protocol) {
                    _pendingRestoredProfile.value = null
                }
            }
        }
    }

    fun testPing(ipToPing: String = "8.8.8.8") {
        if (VpnStateManager.connectionState.value != ConnectionState.CONNECTED ||
            VpnStateManager.isWaitingForNetwork.value
        ) {
            return
        }
        val sessionAtStart = VpnStateManager.currentSessionId
        pingJob?.cancel()
        pingJob = viewModelScope.launch(Dispatchers.IO) {
            fun canPublish(): Boolean {
                return isActive &&
                    VpnStateManager.connectionState.value == ConnectionState.CONNECTED &&
                    !VpnStateManager.isWaitingForNetwork.value &&
                    VpnStateManager.currentSessionId == sessionAtStart
            }

            if (!canPublish()) return@launch
            _pingResult.value = "Testing..."

            val result: String = try {
                val activeProto = activeProfile.value?.protocol ?: _selectedProtocol.value
                if (activeProto == "v2rayNG" || activeProto == "WireGuard") {
                    val rtt = V2RayManager.measureRealPing(settingsRepository.getPingTestUrl())
                    if (rtt >= 0) "$rtt ms" else "Timeout"
                } else {
                    val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                    val vpnNetwork = cm.allNetworks.firstOrNull { net ->
                        cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                    }
                    if (vpnNetwork != null) {
                        val start = System.currentTimeMillis()
                        java.net.Socket().use { socket ->
                            vpnNetwork.bindSocket(socket)
                            socket.connect(java.net.InetSocketAddress("1.1.1.1", 53), 4500)
                        }
                        val rtt = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        "$rtt ms"
                    } else {
                        val process = Runtime.getRuntime().exec("ping -c 1 -w 4 $ipToPing")
                        val reader = process.inputStream.bufferedReader()
                        var rtt = -1.0
                        reader.forEachLine { line ->
                            if (line.contains("time=")) {
                                val timeStr = line.substringAfter("time=").substringBefore(" ms")
                                rtt = timeStr.toDouble()
                            }
                        }
                        process.waitFor()
                        if (rtt >= 0) "${rtt.toInt()} ms" else "Timeout"
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                "Error"
            }

            if (canPublish()) {
                _pingResult.value = result
            }
        }
    }

    private fun ownPackageName(): String = getApplication<Application>().packageName

    private fun installedPackageSet(): Set<String> =
        _installedPackageNames.value ?: _installedApps.value.asSequence().map { it.packageName }.toSet()

    private fun resolveInstalledPackagesForValidation(): Set<String> {
        if (_installedAppsLoaded.value) {
            return installedPackageSet()
        }
        return try {
            getApplication<Application>().packageManager
                .getInstalledApplications(0)
                .asSequence()
                .map { it.packageName }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun isSplitTunnelMutationBlocked(): Boolean =
        !connectionState.value.isTerminal

    private fun applyCommittedSplitState(state: SplitTunnelState) {
        _splitTunnelState.value = state
        _isPerAppEnabled.value = state.isEnabled
        val effective = state.toEffectiveRoutingTuple()
        _isBypassMode.value = if (state.isEnabled) {
            effective.mode == RoutingPolicy.Mode.BYPASS
        } else {
            state.activeProfile?.mode == RoutingPolicy.Mode.BYPASS
        }
    }

    fun loadApps(sortBySelection: Set<String>? = null) {
        loadAppsJob?.cancel()
        loadAppsJob = viewModelScope.launch(Dispatchers.IO) {
            _isRefreshingApps.value = true
            try {
                val pm = getApplication<Application>().packageManager
                val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                val ownPkg = ownPackageName()

                val rawList = apps.mapNotNull { app ->
                    // HybridNest itself is NEVER selectable: allow-mode includes it
                    // implicitly for tunnel diagnostics, bypass-mode cannot exclude it
                    // (that would kill the app's own connectivity checks).
                    if (app.packageName == ownPkg) return@mapNotNull null
                    val isSystemFlag = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    val isUpdatedSystemFlag = (app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    val isLaunchable = pm.getLaunchIntentForPackage(app.packageName) != null
                    val label = app.loadLabel(pm).toString()
                    AppInfo(
                        appName = label,
                        packageName = app.packageName,
                        isSystemApp = isSystemFlag && !isUpdatedSystemFlag && !isLaunchable
                    )
                }
                val selectedApps = _splitTunnelDraft.value?.selectedPackages
                    ?: sortBySelection
                    ?: _splitTunnelState.value.toEffectiveRoutingTuple().packages
                val pkgSet = rawList.asSequence().map { it.packageName }.toSet()
                val sortedList = sortAppsForSession(rawList, selectedApps)
                _installedApps.value = sortedList
                _installedPackageNames.value = pkgSet
                _installedAppsLoaded.value = true
                refreshRoutingPendingState()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                android.util.Log.e("DashboardViewModel", LogRedactor.redact("Failed to load apps: ${e.message}"))
            } finally {
                _isRefreshingApps.value = false
            }
        }
    }

    private fun advanceSplitEditorContext(draft: SplitTunnelDraft) {
        splitTunnelTransitionCounter += 1L
        _splitTunnelEditorContext.value = resolveEditorContextForDestination(
            draft = draft,
            nextTransitionId = splitTunnelTransitionCounter
        )
    }

    private fun updateDraftWithDirtyCheck(updated: SplitTunnelDraft) {
        splitTunnelDraftVersion += 1L
        _splitTunnelEditorContext.update { it.copy(explicitSaveVersion = null) }
        val dirty = hasMeaningfulSplitDraftChanges(
            draft = updated,
            committedState = _splitTunnelState.value,
            ownPackageName = ownPackageName()
        )
        _splitTunnelDraft.value = updated.copy(isDirty = dirty)
    }

    fun openSplitTunnelEditor(enableDraft: Boolean = false) {
        val committed = _splitTunnelState.value
        val ownPkg = ownPackageName()
        val rawDraft = if (enableDraft && !committed.isEnabled) {
            val remembered = committed.activeProfile
            if (remembered != null) {
                SplitTunnelDraft(
                    isEnabled = true,
                    profileId = remembered.id,
                    profileName = remembered.name,
                    mode = remembered.mode,
                    selectedPackages = SplitTunnelingValidator.sanitizePackages(remembered.packages, ownPkg),
                    isDirty = true
                )
            } else {
                SplitTunnelProfileOperations.createDraft(
                    rawName = SplitTunnelState.DEFAULT_PROFILE_NAME,
                    mode = committed.legacyRecovery?.mode ?: RoutingPolicy.Mode.ALLOW,
                    packages = emptySet(),
                    ownPackageName = ownPkg,
                    existingProfiles = committed.profiles
                )
            }
        } else {
            buildDraftFromCommittedState(committed, ownPkg)
        }
        val draft = rawDraft.copy(
            isDirty = hasMeaningfulSplitDraftChanges(rawDraft, committed, ownPkg)
        )
        splitTunnelSwitchGeneration += 1L
        splitTunnelDraftVersion += 1L
        pendingSplitTunnelAction = null
        _splitTunnelExitWarning.value = null
        _splitTunnelDialog.value = null
        _splitTunnelDraft.value = draft
        advanceSplitEditorContext(draft)
        if (_installedAppsLoaded.value && _installedApps.value.isNotEmpty()) {
            _installedApps.value = sortAppsForSession(_installedApps.value, draft.selectedPackages)
        }
        loadApps(sortBySelection = draft.selectedPackages)
    }

    private fun buildDraftFromCommittedState(
        committed: SplitTunnelState,
        ownPkg: String = ownPackageName()
    ): SplitTunnelDraft {
        val active = committed.activeProfile
        val recovery = committed.legacyRecovery
        return when {
            committed.isEnabled && active != null -> SplitTunnelDraft(
                isEnabled = true,
                profileId = active.id,
                profileName = active.name,
                mode = active.mode,
                selectedPackages = SplitTunnelingValidator.sanitizePackages(active.packages, ownPkg),
                isDirty = false
            )
            committed.isEnabled && recovery != null -> SplitTunnelDraft(
                isEnabled = true,
                profileId = null,
                profileName = SplitTunnelState.DEFAULT_PROFILE_NAME,
                mode = recovery.mode,
                selectedPackages = SplitTunnelingValidator.sanitizePackages(recovery.packages, ownPkg),
                isDirty = false
            )
            else -> SplitTunnelDraft(
                isEnabled = false,
                profileId = null,
                profileName = "",
                mode = RoutingPolicy.Mode.ALLOW,
                selectedPackages = emptySet(),
                isDirty = false
            )
        }
    }

    private fun ensureActiveDraft(): SplitTunnelDraft {
        _splitTunnelDraft.value?.let { return it }
        val draft = buildDraftFromCommittedState(_splitTunnelState.value)
        _splitTunnelDraft.value = draft
        return draft
    }

    fun toggleDraftAppSelection(packageName: String) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val ownPkg = ownPackageName()
        if (packageName == ownPkg) return
        val current = ensureActiveDraft()
        if (!current.isEnabled) return
        val updated = current.selectedPackages.toMutableSet()
        if (!updated.add(packageName)) {
            updated.remove(packageName)
        }
        updateDraftWithDirtyCheck(
            current.copy(
                selectedPackages = SplitTunnelingValidator.sanitizePackages(updated, ownPkg)
            )
        )
    }

    fun setDraftBypassMode(enabled: Boolean) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val current = ensureActiveDraft()
        if (!current.isEnabled) return
        val targetMode = if (enabled) RoutingPolicy.Mode.BYPASS else RoutingPolicy.Mode.ALLOW
        if (current.mode == targetMode) return
        updateDraftWithDirtyCheck(current.copy(mode = targetMode))
    }

    fun selectAllVisibleDraftApps(visiblePackageNames: Collection<String>) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val current = ensureActiveDraft()
        if (!current.isEnabled) return
        updateDraftWithDirtyCheck(
            current.copy(
                selectedPackages = selectAllVisiblePackages(
                    currentSelected = current.selectedPackages,
                    visiblePackages = visiblePackageNames,
                    ownPackageName = ownPackageName()
                )
            )
        )
    }

    fun selectAllDraftApps() {
        selectAllVisibleDraftApps(_installedApps.value.map { it.packageName })
    }

    fun deselectAllDraftApps() {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val current = ensureActiveDraft()
        if (!current.isEnabled) return
        updateDraftWithDirtyCheck(current.copy(selectedPackages = emptySet()))
    }

    fun saveSplitTunnelDraft() {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value || _isSplitTunnelSaving.value) return
        if (!_installedAppsLoaded.value) return
        val installedSnapshot = _installedPackageNames.value ?: return
        val draftSnapshot = _splitTunnelDraft.value ?: return
        if (!draftSnapshot.isEnabled) return
        val ownPkg = ownPackageName()
        val buttonState = resolveSplitSaveButtonState(
            draft = draftSnapshot,
            committedState = _splitTunnelState.value,
            installedPackages = installedSnapshot,
            appsLoaded = true,
            isSaving = false,
            ownPackageName = ownPkg
        )
        if (buttonState != SplitSaveButtonState.SAVE_ENABLED) return

        val startVersion = splitTunnelDraftVersion
        val startTransition = _splitTunnelEditorContext.value.transitionId
        _isSplitTunnelBusy.value = true
        _isSplitTunnelSaving.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = try {
                val installedForCommit = resolveInstalledPackagesForValidation()
                splitTunnelCommitMutex.withLock {
                    if (isSplitTunnelMutationBlocked()) {
                        null
                    } else {
                        when (
                            val opResult = SplitTunnelProfileOperations.commitDraft(
                                state = latestCommittedSplitState,
                                draft = draftSnapshot,
                                installedPackages = installedForCommit,
                                appsLoaded = true,
                                ownPackageName = ownPkg
                            )
                        ) {
                            is SplitTunnelOperationResult.Failure -> opResult
                            is SplitTunnelOperationResult.Success -> {
                                when (val commit = settingsRepository.commitSplitTunnelState(opResult.state)) {
                                    is SplitTunnelCommitResult.Success -> {
                                        latestCommittedSplitState = commit.state
                                        Pair(commit, opResult.affectedProfileId)
                                    }
                                    SplitTunnelCommitResult.WriteFailed ->
                                        SplitTunnelOperationResult.Failure(SplitTunnelError.PERSISTENCE_FAILED)
                                }
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SplitTunnelOperationResult.Failure(SplitTunnelError.PERSISTENCE_FAILED)
            }
            withContext(Dispatchers.Main) {
                if (outcome is Pair<*, *>) {
                    val commit = outcome.first as SplitTunnelCommitResult.Success
                    applyCommittedSplitState(commit.state)
                    refreshRoutingPendingState()
                }
                val stillEditing = _splitTunnelDraft.value != null &&
                    _splitTunnelEditorContext.value.transitionId == startTransition
                if (stillEditing) when (outcome) {
                    is Pair<*, *> -> {
                        val commit = outcome.first as SplitTunnelCommitResult.Success
                        val affectedProfileId = outcome.second as String?
                        _splitTunnelExitWarning.value = null
                        _splitTunnelDraft.value = reconcileDraftAfterSave(
                            latestDraft = _splitTunnelDraft.value,
                            savedSnapshot = draftSnapshot,
                            committedState = commit.state,
                            committedProfileId = affectedProfileId,
                            draftEditedSinceSave = splitTunnelDraftVersion != startVersion,
                            ownPackageName = ownPkg
                        )
                        _splitTunnelEditorContext.value = preserveEditorContextAfterInPlaceSave(
                            current = _splitTunnelEditorContext.value,
                            persistedProfileId = affectedProfileId ?: commit.state.activeProfileId,
                            explicitSaveVersion = startVersion.takeIf { it == splitTunnelDraftVersion }
                        )
                    }
                    is SplitTunnelOperationResult.Failure -> {
                        showToast(
                            if (outcome.error == SplitTunnelError.EMPTY_SELECTION_INVALID) {
                                "Select at least one installed app"
                            } else {
                                "Failed to save Split Tunneling settings"
                            }
                        )
                    }
                    null -> showToast("Disconnect VPN before changing Split Tunneling")
                }
                _isSplitTunnelSaving.value = false
                _isSplitTunnelBusy.value = false
            }
        }
    }

    fun requestSelectGlobalMode() {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val current = ensureActiveDraft()
        if (!current.isEnabled) return
        handleSplitEditorAction(SplitTunnelPendingAction.SwitchToGlobal)
    }

    fun requestSelectProfile(profileId: String) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val current = ensureActiveDraft()
        if (current.isEnabled && current.profileId == profileId) return
        handleSplitEditorAction(SplitTunnelPendingAction.SwitchToProfile(profileId))
    }

    fun requestOpenCreateProfileDialog(initialMode: RoutingPolicy.Mode) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        handleSplitEditorAction(SplitTunnelPendingAction.OpenCreateDialog(initialMode))
    }

    fun requestOpenRenameProfileDialog(profileId: String?) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val current = ensureActiveDraft()
        if (profileId == null) {
            if (!current.isEnabled) return
            _splitTunnelDialog.value = SplitTunnelDialogState.RenameProfile(
                profileId = "",
                currentName = current.profileName,
                isUnsavedDraft = true
            )
            return
        }
        val isEditingTarget = current.isEnabled && current.profileId == profileId
        if (isEditingTarget) {
            val target = _splitTunnelState.value.profiles.firstOrNull { it.id == profileId } ?: return
            _splitTunnelDialog.value = SplitTunnelDialogState.RenameProfile(
                profileId = target.id,
                currentName = target.name,
                isUnsavedDraft = false
            )
        } else {
            handleSplitEditorAction(SplitTunnelPendingAction.OpenRenameDialog(profileId))
        }
    }

    fun requestOpenDeleteProfileDialog(profileId: String) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val committed = _splitTunnelState.value
        val target = committed.profiles.firstOrNull { it.id == profileId } ?: return
        val current = ensureActiveDraft()
        val isEditingDifferentDirty = current.isDirty && (!current.isEnabled || current.profileId != profileId)
        if (isEditingDifferentDirty) {
            handleSplitEditorAction(SplitTunnelPendingAction.OpenDeleteDialog(profileId))
        } else {
            _splitTunnelDialog.value = SplitTunnelDialogState.DeleteProfile(
                profile = target,
                isCurrentlyActive = committed.isEnabled && committed.activeProfileId == profileId
            )
        }
    }

    fun dismissSplitTunnelDialog() {
        _splitTunnelDialog.value = null
    }

    fun submitCreateProfileDialog(rawName: String, mode: RoutingPolicy.Mode): SplitTunnelError? {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) {
            return SplitTunnelError.PERSISTENCE_FAILED
        }
        val normalized = SplitTunnelProfileOperations.normalizeName(rawName)
        SplitTunnelProfileOperations.validateProfileName(
            rawName = normalized,
            existingProfiles = _splitTunnelState.value.profiles
        )?.let { return it }

        _splitTunnelDialog.value = null
        pendingSplitTunnelAction = null
        _splitTunnelExitWarning.value = null
        val newDraft = SplitTunnelDraft(
            isEnabled = true,
            profileId = null,
            profileName = normalized,
            mode = mode,
            selectedPackages = emptySet(),
            isDirty = true
        )
        splitTunnelDraftVersion += 1L
        _splitTunnelDraft.value = newDraft
        advanceSplitEditorContext(newDraft)
        if (_installedAppsLoaded.value && _installedApps.value.isNotEmpty()) {
            _installedApps.value = sortAppsForSession(_installedApps.value, emptySet())
        }
        return null
    }

    fun submitRenameProfileDialog(
        profileId: String,
        newRawName: String,
        isUnsavedDraft: Boolean,
        onError: (SplitTunnelError) -> Unit
    ) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) {
            onError(SplitTunnelError.PERSISTENCE_FAILED)
            return
        }
        val normalized = SplitTunnelProfileOperations.normalizeName(newRawName)
        val validationError = SplitTunnelProfileOperations.validateProfileName(
            rawName = normalized,
            existingProfiles = _splitTunnelState.value.profiles,
            excludeProfileId = if (isUnsavedDraft) null else profileId
        )
        if (validationError != null) {
            onError(validationError)
            return
        }

        if (isUnsavedDraft) {
            _splitTunnelDraft.value?.let { updateDraftWithDirtyCheck(it.copy(profileName = normalized)) }
            _splitTunnelDialog.value = null
            return
        }

        _isSplitTunnelBusy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val result = executeProfileOperation { state ->
                SplitTunnelProfileOperations.renameProfile(state, profileId, normalized)
            }
            withContext(Dispatchers.Main) {
                when (result) {
                    is SplitTunnelOperationResult.Success -> {
                        applyCommittedSplitState(result.state)
                        refreshRoutingPendingState()
                        val currentDraft = _splitTunnelDraft.value
                        if (currentDraft != null && currentDraft.profileId == profileId) {
                            if (currentDraft.profileName != normalized) {
                                updateDraftWithDirtyCheck(currentDraft.copy(profileName = normalized))
                            }
                        }
                        _splitTunnelDialog.value = null
                    }
                    is SplitTunnelOperationResult.Failure -> {
                        if (result.error == SplitTunnelError.PERSISTENCE_FAILED) {
                            showToast("Failed to save Split Tunneling settings")
                        } else {
                            onError(result.error)
                        }
                    }
                }
                _isSplitTunnelBusy.value = false
            }
        }
    }

    fun confirmDeleteProfileDialog(profileId: String) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val committed = _splitTunnelState.value
        val wasActive = committed.isEnabled && committed.activeProfileId == profileId
        _isSplitTunnelBusy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val result = executeProfileOperation { state ->
                SplitTunnelProfileOperations.deleteProfile(
                    state = state,
                    profileId = profileId,
                    confirmActiveDeletion = wasActive
                )
            }
            withContext(Dispatchers.Main) {
                when (result) {
                    is SplitTunnelOperationResult.Success -> {
                        applyCommittedSplitState(result.state)
                        refreshRoutingPendingState()
                        _splitTunnelDialog.value = null
                        val currentDraft = _splitTunnelDraft.value
                        if (currentDraft != null && currentDraft.profileId == profileId) {
                            val updatedDraft = buildDraftFromCommittedState(result.state)
                            splitTunnelDraftVersion += 1L
                            _splitTunnelDraft.value = updatedDraft
                            advanceSplitEditorContext(updatedDraft)
                            if (_installedAppsLoaded.value && _installedApps.value.isNotEmpty()) {
                                _installedApps.value = sortAppsForSession(
                                    _installedApps.value,
                                    updatedDraft.selectedPackages
                                )
                            }
                        }
                        showToast(if (wasActive) "Profile deleted · Switched to Global Mode" else "Profile deleted")
                    }
                    is SplitTunnelOperationResult.Failure -> {
                        showToast("Failed to save Split Tunneling settings")
                    }
                }
                _isSplitTunnelBusy.value = false
            }
        }
    }

    fun dismissSplitTunnelExitWarning() {
        pendingSplitTunnelAction = null
        _splitTunnelExitWarning.value = null
    }

    fun discardSplitTunnelDraft(onClose: () -> Unit) {
        val action = pendingSplitTunnelAction ?: SplitTunnelPendingAction.ExitScreen
        val previousDraft = _splitTunnelDraft.value
        pendingSplitTunnelAction = null
        _splitTunnelExitWarning.value = null
        val restored = buildDraftFromCommittedState(_splitTunnelState.value)
        splitTunnelDraftVersion += 1L
        _splitTunnelDraft.value = restored
        val contextChanged = previousDraft == null ||
            previousDraft.isEnabled != restored.isEnabled ||
            previousDraft.profileId != restored.profileId
        if ((action is SplitTunnelPendingAction.OpenRenameDialog ||
                action is SplitTunnelPendingAction.OpenDeleteDialog) && contextChanged
        ) {
            advanceSplitEditorContext(restored)
        }
        if (_installedAppsLoaded.value && _installedApps.value.isNotEmpty()) {
            _installedApps.value = sortAppsForSession(_installedApps.value, restored.selectedPackages)
        }
        performSplitEditorAction(action, onClose)
    }

    fun requestExitSplitTunnelEditor(onClose: () -> Unit) {
        if (_isSplitTunnelBusy.value) return
        val draft = _splitTunnelDraft.value
        if (draft == null) {
            pendingSplitTunnelAction = null
            _splitTunnelExitWarning.value = null
            onClose()
            return
        }
        handleSplitEditorAction(SplitTunnelPendingAction.ExitScreen, onClose)
    }

    private fun handleSplitEditorAction(
        action: SplitTunnelPendingAction,
        onClose: () -> Unit = {}
    ) {
        val draft = _splitTunnelDraft.value
        if (draft == null) {
            performSplitEditorAction(action, onClose)
            return
        }
        val decision = SplitTunnelingValidator.evaluateExit(
            draft = draft,
            committedState = _splitTunnelState.value,
            installedPackages = installedPackageSet(),
            appsLoaded = _installedAppsLoaded.value,
            ownPackageName = ownPackageName()
        )
        when (decision) {
            is SplitTunnelExitDecision.ExitPreservingCommitted -> {
                performSplitEditorAction(action, onClose)
            }
            is SplitTunnelExitDecision.CommitAndExit -> {
                if (!decision.shouldCommit) {
                    performSplitEditorAction(action, onClose)
                } else {
                    commitDraftThenPerform(draft, action, onClose)
                }
            }
            is SplitTunnelExitDecision.PromptInvalidEmptySelection -> {
                pendingSplitTunnelAction = action
                _splitTunnelExitWarning.value = SplitTunnelEmptyPromptState(
                    decision = decision,
                    isUnsavedNewDraft = draft.isEnabled && draft.profileId == null,
                    isSwitchingAway = action !is SplitTunnelPendingAction.ExitScreen
                )
            }
        }
    }

    private fun commitDraftThenPerform(
        draft: SplitTunnelDraft,
        action: SplitTunnelPendingAction,
        onClose: () -> Unit
    ) {
        if (isSplitTunnelMutationBlocked()) {
            showToast("Disconnect VPN before changing Split Tunneling")
            return
        }
        _isSplitTunnelBusy.value = true
        _isSplitTunnelSaving.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val installedForCommit = resolveInstalledPackagesForValidation()
            val outcome = splitTunnelCommitMutex.withLock {
                if (isSplitTunnelMutationBlocked()) {
                    return@withLock null
                }
                val opResult = SplitTunnelProfileOperations.commitDraft(
                    state = latestCommittedSplitState,
                    draft = draft,
                    installedPackages = installedForCommit,
                    appsLoaded = true,
                    ownPackageName = ownPackageName()
                )
                when (opResult) {
                    is SplitTunnelOperationResult.Failure -> opResult
                    is SplitTunnelOperationResult.Success -> {
                        when (val commit = settingsRepository.commitSplitTunnelState(opResult.state)) {
                            is SplitTunnelCommitResult.Success -> {
                                latestCommittedSplitState = commit.state
                                commit
                            }
                            SplitTunnelCommitResult.WriteFailed ->
                                SplitTunnelOperationResult.Failure(SplitTunnelError.PERSISTENCE_FAILED)
                        }
                    }
                }
            }
            withContext(Dispatchers.Main) {
                when (outcome) {
                    is SplitTunnelCommitResult.Success -> {
                        applyCommittedSplitState(outcome.state)
                        refreshRoutingPendingState()
                        pendingSplitTunnelAction = null
                        _splitTunnelExitWarning.value = null
                        splitTunnelDraftVersion += 1L
                        _splitTunnelDraft.value = buildDraftFromCommittedState(outcome.state)
                        _isSplitTunnelSaving.value = false
                        _isSplitTunnelBusy.value = false
                        performSplitEditorAction(action, onClose)
                    }
                    is SplitTunnelOperationResult.Failure -> {
                        _isSplitTunnelSaving.value = false
                        _isSplitTunnelBusy.value = false
                        if (outcome.error == SplitTunnelError.EMPTY_SELECTION_INVALID) {
                            val prompt = SplitTunnelingValidator.evaluateExit(
                                draft = draft,
                                committedState = _splitTunnelState.value,
                                installedPackages = installedForCommit,
                                appsLoaded = true,
                                ownPackageName = ownPackageName()
                            ) as? SplitTunnelExitDecision.PromptInvalidEmptySelection
                            if (prompt != null) {
                                pendingSplitTunnelAction = action
                                _splitTunnelExitWarning.value = SplitTunnelEmptyPromptState(
                                    decision = prompt,
                                    isUnsavedNewDraft = draft.isEnabled && draft.profileId == null,
                                    isSwitchingAway = action !is SplitTunnelPendingAction.ExitScreen
                                )
                            }
                        } else {
                            showToast("Failed to save Split Tunneling settings")
                        }
                    }
                    null -> {
                        _isSplitTunnelSaving.value = false
                        _isSplitTunnelBusy.value = false
                        showToast("Disconnect VPN before changing Split Tunneling")
                    }
                }
            }
        }
    }

    private fun performSplitEditorAction(
        action: SplitTunnelPendingAction,
        onClose: () -> Unit = {}
    ) {
        when (action) {
            SplitTunnelPendingAction.ExitScreen -> {
                pendingSplitTunnelAction = null
                _splitTunnelExitWarning.value = null
                _splitTunnelDraft.value = null
                onClose()
            }
            SplitTunnelPendingAction.SwitchToGlobal -> {
                switchToGlobalMode()
            }
            is SplitTunnelPendingAction.SwitchToProfile -> {
                performSwitchToProfile(action.profileId)
            }
            is SplitTunnelPendingAction.OpenCreateDialog -> {
                _splitTunnelDialog.value = SplitTunnelDialogState.CreateProfile(action.initialMode)
            }
            is SplitTunnelPendingAction.OpenRenameDialog -> {
                val target = _splitTunnelState.value.profiles.firstOrNull { it.id == action.profileId } ?: return
                _splitTunnelDialog.value = SplitTunnelDialogState.RenameProfile(
                    profileId = target.id,
                    currentName = target.name,
                    isUnsavedDraft = false
                )
            }
            is SplitTunnelPendingAction.OpenDeleteDialog -> {
                val committed = _splitTunnelState.value
                val target = committed.profiles.firstOrNull { it.id == action.profileId } ?: return
                _splitTunnelDialog.value = SplitTunnelDialogState.DeleteProfile(
                    profile = target,
                    isCurrentlyActive = committed.isEnabled && committed.activeProfileId == action.profileId
                )
            }
        }
    }

    private fun performSwitchToProfile(profileId: String) {
        if (isSplitTunnelMutationBlocked() || _isSplitTunnelBusy.value) return
        val committed = _splitTunnelState.value
        val target = committed.profiles.firstOrNull { it.id == profileId } ?: return
        val switchGen = ++splitTunnelSwitchGeneration
        val installed = resolveInstalledPackagesForValidation()
        val isTargetValid = SplitTunnelingValidator.validateSelection(
            isEnabled = true,
            mode = target.mode,
            selectedPackages = target.packages,
            installedPackages = installed,
            appsLoaded = true,
            ownPackageName = ownPackageName()
        ) is SplitTunnelValidationResult.Valid

        if (!isTargetValid) {
            // Target profile currently has zero installed apps (e.g. apps were uninstalled externally).
            // Open it as an uncommitted draft so the user can add apps or delete it without persisting an empty policy.
            val draft = SplitTunnelDraft(
                isEnabled = true,
                profileId = target.id,
                profileName = target.name,
                mode = target.mode,
                selectedPackages = SplitTunnelingValidator.sanitizePackages(target.packages, ownPackageName()),
                isDirty = false
            )
            splitTunnelDraftVersion += 1L
            _splitTunnelDraft.value = draft
            advanceSplitEditorContext(draft)
            if (_installedAppsLoaded.value && _installedApps.value.isNotEmpty()) {
                _installedApps.value = sortAppsForSession(_installedApps.value, draft.selectedPackages)
            }
            return
        }

        _isSplitTunnelBusy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val result = executeProfileOperation { state ->
                SplitTunnelProfileOperations.activateProfile(
                    state = state,
                    profileId = profileId,
                    installedPackages = installed,
                    ownPackageName = ownPackageName()
                )
            }
            withContext(Dispatchers.Main) {
                if (result is SplitTunnelOperationResult.Success) {
                    applyCommittedSplitState(result.state)
                    refreshRoutingPendingState()
                }
                _isSplitTunnelBusy.value = false
                if (switchGen != splitTunnelSwitchGeneration) return@withContext
                when (result) {
                    is SplitTunnelOperationResult.Success -> {
                        val draft = buildDraftFromCommittedState(result.state)
                        splitTunnelDraftVersion += 1L
                        _splitTunnelDraft.value = draft
                        advanceSplitEditorContext(draft)
                        if (_installedAppsLoaded.value && _installedApps.value.isNotEmpty()) {
                            _installedApps.value = sortAppsForSession(_installedApps.value, draft.selectedPackages)
                        }
                    }
                    is SplitTunnelOperationResult.Failure -> {
                        showToast("Failed to activate profile")
                    }
                }
            }
        }
    }

    fun switchToGlobalMode(onClose: () -> Unit = {}) {
        if (isSplitTunnelMutationBlocked()) {
            showToast("Disconnect VPN before changing Split Tunneling")
            return
        }
        val shouldCloseAfter = (pendingSplitTunnelAction == null ||
            pendingSplitTunnelAction is SplitTunnelPendingAction.ExitScreen)
        _isSplitTunnelBusy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val committed = splitTunnelCommitMutex.withLock {
                if (isSplitTunnelMutationBlocked()) return@withLock null
                val op = SplitTunnelProfileOperations.switchToGlobalMode(latestCommittedSplitState)
                if (op !is SplitTunnelOperationResult.Success) return@withLock null
                when (val commit = settingsRepository.commitSplitTunnelState(op.state)) {
                    is SplitTunnelCommitResult.Success -> {
                        latestCommittedSplitState = commit.state
                        commit.state
                    }
                    SplitTunnelCommitResult.WriteFailed -> null
                }
            }
            withContext(Dispatchers.Main) {
                if (committed != null) {
                    applyCommittedSplitState(committed)
                    refreshRoutingPendingState()
                    pendingSplitTunnelAction = null
                    _splitTunnelExitWarning.value = null
                    val globalDraft = buildDraftFromCommittedState(committed)
                    splitTunnelDraftVersion += 1L
                    _splitTunnelDraft.value = globalDraft
                    if (shouldCloseAfter) {
                        _splitTunnelDraft.value = null
                        _isSplitTunnelBusy.value = false
                        onClose()
                    } else {
                        advanceSplitEditorContext(globalDraft)
                        _isSplitTunnelBusy.value = false
                    }
                } else {
                    _isSplitTunnelBusy.value = false
                    showToast("Failed to save Split Tunneling settings")
                }
            }
        }
    }

    fun createSplitProfile(
        rawName: String,
        mode: RoutingPolicy.Mode,
        packages: Set<String>,
        activate: Boolean = true,
        onResult: (SplitTunnelOperationResult) -> Unit = {}
    ) {
        if (isSplitTunnelMutationBlocked()) {
            onResult(SplitTunnelOperationResult.Failure(SplitTunnelError.PERSISTENCE_FAILED))
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val installed = resolveInstalledPackagesForValidation()
            val result = executeProfileOperation { state ->
                SplitTunnelProfileOperations.createProfile(
                    state = state,
                    rawName = rawName,
                    mode = mode,
                    packages = packages,
                    installedPackages = installed,
                    ownPackageName = ownPackageName(),
                    activate = activate
                )
            }
            withContext(Dispatchers.Main) {
                if (result is SplitTunnelOperationResult.Success) {
                    applyCommittedSplitState(result.state)
                    refreshRoutingPendingState()
                }
                onResult(result)
            }
        }
    }

    fun renameSplitProfile(
        profileId: String,
        newRawName: String,
        onResult: (SplitTunnelOperationResult) -> Unit = {}
    ) {
        if (isSplitTunnelMutationBlocked()) {
            onResult(SplitTunnelOperationResult.Failure(SplitTunnelError.PERSISTENCE_FAILED))
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val result = executeProfileOperation { state ->
                SplitTunnelProfileOperations.renameProfile(state, profileId, newRawName)
            }
            withContext(Dispatchers.Main) {
                if (result is SplitTunnelOperationResult.Success) {
                    applyCommittedSplitState(result.state)
                    refreshRoutingPendingState()
                }
                onResult(result)
            }
        }
    }

    fun activateSplitProfile(
        profileId: String,
        onResult: (SplitTunnelOperationResult) -> Unit = {}
    ) {
        if (isSplitTunnelMutationBlocked()) {
            onResult(SplitTunnelOperationResult.Failure(SplitTunnelError.PERSISTENCE_FAILED))
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val installed = resolveInstalledPackagesForValidation()
            val result = executeProfileOperation { state ->
                SplitTunnelProfileOperations.activateProfile(
                    state = state,
                    profileId = profileId,
                    installedPackages = installed,
                    ownPackageName = ownPackageName()
                )
            }
            withContext(Dispatchers.Main) {
                if (result is SplitTunnelOperationResult.Success) {
                    applyCommittedSplitState(result.state)
                    refreshRoutingPendingState()
                }
                onResult(result)
            }
        }
    }

    fun deleteSplitProfile(
        profileId: String,
        confirmActiveDeletion: Boolean = false,
        onResult: (SplitTunnelOperationResult) -> Unit = {}
    ) {
        if (isSplitTunnelMutationBlocked()) {
            onResult(SplitTunnelOperationResult.Failure(SplitTunnelError.PERSISTENCE_FAILED))
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val result = executeProfileOperation { state ->
                SplitTunnelProfileOperations.deleteProfile(
                    state = state,
                    profileId = profileId,
                    confirmActiveDeletion = confirmActiveDeletion
                )
            }
            withContext(Dispatchers.Main) {
                if (result is SplitTunnelOperationResult.Success) {
                    applyCommittedSplitState(result.state)
                    refreshRoutingPendingState()
                }
                onResult(result)
            }
        }
    }

    private suspend fun executeProfileOperation(
        transform: (SplitTunnelState) -> SplitTunnelOperationResult
    ): SplitTunnelOperationResult = splitTunnelCommitMutex.withLock {
        if (isSplitTunnelMutationBlocked()) {
            return@withLock SplitTunnelOperationResult.Failure(SplitTunnelError.PERSISTENCE_FAILED)
        }
        when (val op = transform(latestCommittedSplitState)) {
            is SplitTunnelOperationResult.Failure -> op
            is SplitTunnelOperationResult.Success -> {
                when (val commit = settingsRepository.commitSplitTunnelState(op.state)) {
                    is SplitTunnelCommitResult.Success -> {
                        latestCommittedSplitState = commit.state
                        op.copy(state = commit.state)
                    }
                    SplitTunnelCommitResult.WriteFailed ->
                        SplitTunnelOperationResult.Failure(SplitTunnelError.PERSISTENCE_FAILED)
                }
            }
        }
    }

    fun toggleAppSelection(packageName: String) {
        toggleDraftAppSelection(packageName)
    }

    fun setPerAppEnabled(enabled: Boolean) {
        if (enabled) {
            openSplitTunnelEditor(enableDraft = true)
        } else {
            switchToGlobalMode()
        }
    }

    fun setBypassMode(enabled: Boolean) {
        setDraftBypassMode(enabled)
    }

    fun selectAllApps() {
        selectAllDraftApps()
    }

    fun deselectAllApps() {
        deselectAllDraftApps()
    }

    /**
     * "applies after reconnect" marker. A tunnel, if any, was established with
     * RoutingPolicyStatus.appliedRevision; any change since (higher current revision)
     * is pending until the user explicitly reconnects.
     */
    private fun refreshRoutingPendingState() {
        val current = settingsRepository.getRoutingRevision()
        val applied = RoutingPolicyStatus.appliedRevision.value
        val wasPending = _isRoutingPending.value
        val nowPending = applied != null && current != applied
        _isRoutingPending.value = nowPending
        if (nowPending && !wasPending) {
            showToast("Routing changes apply after reconnect")
        }
    }

    private fun invalidatePublicIpLookup(clearCache: Boolean = true) {
        publicIpCoordinator.invalidate(clearCache = clearCache)
    }

    private fun buildFreshHttpClient(
        proxy: java.net.Proxy? = java.net.Proxy.NO_PROXY,
        boundNetwork: android.net.Network? = null
    ): okhttp3.OkHttpClient {
        val builder = okhttp3.OkHttpClient.Builder()
            .connectTimeout(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout(3500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .connectionPool(okhttp3.ConnectionPool(0, 1, java.util.concurrent.TimeUnit.MILLISECONDS))
            .retryOnConnectionFailure(false)
            .followRedirects(true)
            .followSslRedirects(true)
            .cache(null)
        if (proxy != null) {
            builder.proxy(proxy)
        }
        if (boundNetwork != null && (proxy == null || proxy == java.net.Proxy.NO_PROXY)) {
            builder.socketFactory(boundNetwork.socketFactory)
            builder.dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    return boundNetwork.getAllByName(hostname).toList()
                }
            })
        }
        return builder.build()
    }

    private suspend fun executeIpLookupRequest(
        client: okhttp3.OkHttpClient,
        url: String
    ): GeoIpResult? {
        if (!url.startsWith("https://", ignoreCase = true)) return null
        val req = okhttp3.Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Mobile Safari/537.36")
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .header("Connection", "close")
            .build()
        val call = client.newCall(req)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation {
                try { call.cancel() } catch (_: Throwable) {}
            }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val parsed = try {
                        response.use { resp ->
                            if (!resp.isSuccessful) null
                            else {
                                val body = resp.body?.string()
                                if (body != null) parseIpResponse(url, body) else null
                            }
                        }
                    } catch (_: Throwable) {
                        null
                    }
                    if (cont.isActive) cont.resume(parsed)
                }
            })
        }
    }

    private fun buildNetworkIdentity(
        cm: ConnectivityManager,
        network: Network,
        caps: NetworkCapabilities? = cm.getNetworkCapabilities(network),
        lp: LinkProperties? = cm.getLinkProperties(network)
    ): NetworkIdentity {
        val transports = ArrayList<String>(4)
        if (caps != null) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.add("WIFI")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.add("CELL")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.add("ETH")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.add("VPN")
        }
        val transportSummary = if (transports.isEmpty()) "OTHER" else transports.sorted().joinToString("+")
        val hasVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val proxyInfo = lp?.httpProxy
        val hasProxy = proxyInfo != null && !proxyInfo.host.isNullOrBlank()
        val iface = lp?.interfaceName.orEmpty()
        val addresses = lp?.linkAddresses
            ?.mapNotNull { it.address?.hostAddress }
            ?.sorted()
            ?.joinToString(",")
            .orEmpty()
        val proxySig = if (proxyInfo != null) "${proxyInfo.host.orEmpty()}:${proxyInfo.port}" else ""
        val linkSignature = "$iface|$addresses|$proxySig"
        val handle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            network.networkHandle
        } else {
            network.hashCode().toLong()
        }
        return NetworkIdentity(
            networkHandle = handle,
            transportSummary = transportSummary,
            hasVpnTransport = hasVpn,
            hasHttpProxy = hasProxy,
            linkSignature = linkSignature
        )
    }

    private fun snapshotEffectiveDefaultRoute(): Pair<Network?, NetworkIdentity?> {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null to null
        val net = cm.activeNetwork ?: synchronized(defaultNetworkLock) { currentDefaultNetwork }
            ?: return null to null
        val identity = buildNetworkIdentity(cm, net)
        synchronized(defaultNetworkLock) {
            currentDefaultNetwork = net
            currentDefaultNetworkIdentity = identity
        }
        return net to identity
    }

    private fun findVpnNetwork(cm: ConnectivityManager): Network? =
        cm.allNetworks.firstOrNull { net ->
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }

    private suspend fun executeRouteScopedLookup(routeKey: LookupRouteKey, url: String): GeoIpResult? {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        val client = when (routeKey) {
            is LookupRouteKey.Disconnected -> {
                val (activeNet, activeIdentity) = snapshotEffectiveDefaultRoute()
                if (activeNet == null || activeIdentity != routeKey.networkIdentity) return null
                // Bind DNS and sockets strictly to the same permitted effective default network
                // only when no external VPN or system HTTP proxy is active; otherwise preserve
                // Android's default/proxy routing without bypassing any system protection.
                if (!routeKey.networkIdentity.hasVpnTransport && !routeKey.networkIdentity.hasHttpProxy) {
                    buildFreshHttpClient(proxy = java.net.Proxy.NO_PROXY, boundNetwork = activeNet)
                } else {
                    buildFreshHttpClient(proxy = null, boundNetwork = null)
                }
            }
            is LookupRouteKey.ConnectedVpn -> {
                val isXray = routeKey.protocol == "v2rayNG" || routeKey.protocol == "WireGuard"
                if (isXray) {
                    buildFreshHttpClient(
                        proxy = java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 10809)),
                        boundNetwork = null
                    )
                } else {
                    val vpnNet = findVpnNetwork(cm) ?: return null
                    buildFreshHttpClient(proxy = java.net.Proxy.NO_PROXY, boundNetwork = vpnNet)
                }
            }
        }
        return try {
            executeIpLookupRequest(client, url)
        } finally {
            try { client.connectionPool.evictAll() } catch (_: Throwable) {}
        }
    }

    private fun registerDefaultNetworkMonitor() {
        try {
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            snapshotEffectiveDefaultRoute()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handleDefaultNetworkUpdate(cm, network)
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    handleDefaultNetworkUpdate(cm, network, caps = networkCapabilities)
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    handleDefaultNetworkUpdate(cm, network, lp = linkProperties)
                }

                override fun onLost(network: Network) {
                    val lostHandle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        network.networkHandle
                    } else {
                        network.hashCode().toLong()
                    }
                    val wasCurrent = synchronized(defaultNetworkLock) {
                        val matches = currentDefaultNetworkIdentity?.networkHandle == lostHandle
                        if (matches) {
                            currentDefaultNetwork = null
                            currentDefaultNetworkIdentity = null
                        }
                        matches
                    }
                    if (!wasCurrent) return

                    defaultNetworkDebounceJob?.cancel()
                    if (connectionState.value.isTerminal) {
                        invalidatePublicIpLookup(clearCache = true)
                        defaultNetworkLostJob?.cancel()
                        defaultNetworkLostJob = viewModelScope.launch {
                            delay(1200L)
                            val stillNone = synchronized(defaultNetworkLock) { currentDefaultNetwork == null }
                            if (stillNone && connectionState.value.isTerminal) {
                                VpnStateManager.updateNetworkInfo(NetworkInfo.unavailable())
                            }
                        }
                    }
                }
            }
            cm.registerDefaultNetworkCallback(callback)
            offlineNetworkCallback = callback
        } catch (e: Throwable) {
            android.util.Log.w("DashboardViewModel", "Default network callback registration failed: ${e.message}")
        }
    }

    private fun handleDefaultNetworkUpdate(
        cm: ConnectivityManager,
        network: Network,
        caps: NetworkCapabilities? = null,
        lp: LinkProperties? = null
    ) {
        val newIdentity = buildNetworkIdentity(
            cm = cm,
            network = network,
            caps = caps ?: cm.getNetworkCapabilities(network),
            lp = lp ?: cm.getLinkProperties(network)
        )
        val changed = synchronized(defaultNetworkLock) {
            val same = currentDefaultNetworkIdentity == newIdentity
            currentDefaultNetwork = network
            currentDefaultNetworkIdentity = newIdentity
            !same
        }
        defaultNetworkLostJob?.cancel()
        if (!changed || !connectionState.value.isTerminal) return

        // Network route genuinely changed while disconnected: drop stale cache immediately
        // and debounce refresh so rapid cellular/Wi-Fi handoff settles cleanly.
        invalidatePublicIpLookup(clearCache = true)
        if (!newIdentity.hasVpnTransport) {
            preTunnelDirectIp = null
        }
        defaultNetworkDebounceJob?.cancel()
        defaultNetworkDebounceJob = viewModelScope.launch {
            delay(500L)
            if (isActive && connectionState.value.isTerminal) {
                fetchInitialNetworkInfo(forceRefresh = true)
            }
        }
    }

    private fun schedulePostDisconnectIpRefresh(sessionAtStop: Long) {
        postDisconnectRefreshJob?.cancel()
        postDisconnectRefreshJob = viewModelScope.launch {
            if (sessionAtStop > 0L && lastCompletedTeardownSessionId.value < sessionAtStop) {
                withTimeoutOrNull(2_500L) {
                    lastCompletedTeardownSessionId.first { it >= sessionAtStop }
                }
            }
            if (!isActive || !connectionState.value.isTerminal) return@launch

            // Allow ConnectivityManager brief settle time after TUN FD closes before probing.
            val settleDeadline = System.currentTimeMillis() + 1_500L
            while (isActive && connectionState.value.isTerminal) {
                val (net, _) = snapshotEffectiveDefaultRoute()
                if (net != null || System.currentTimeMillis() >= settleDeadline) break
                delay(150L)
            }
            if (isActive && connectionState.value.isTerminal) {
                fetchInitialNetworkInfo(forceRefresh = true)
            }
        }
    }

    fun fetchInitialNetworkInfo(
        initialDelayMs: Long = 0L,
        forceRefresh: Boolean = false
    ) {
        if (!connectionState.value.isTerminal) return
        val (_, identity) = snapshotEffectiveDefaultRoute()
        if (identity == null) {
            invalidatePublicIpLookup(clearCache = true)
            VpnStateManager.updateNetworkInfo(NetworkInfo.unavailable())
            return
        }
        val key = LookupRouteKey.Disconnected(identity)
        publicIpCoordinator.requestLookup(
            key = key,
            forceRefresh = forceRefresh,
            unavailableLocation = "Unavailable",
            preDelayMs = initialDelayMs,
            canAttemptRoute = { k ->
                val disc = k as? LookupRouteKey.Disconnected ?: return@requestLookup false
                val (net, curId) = snapshotEffectiveDefaultRoute()
                net != null && curId == disc.networkIdentity
            },
            isContextStillValid = {
                connectionState.value.isTerminal &&
                    synchronized(defaultNetworkLock) { currentDefaultNetworkIdentity == identity }
            }
        )
    }

    private fun fetchCurrentNetworkInfo(forceRefresh: Boolean = false) {
        if (connectionState.value != ConnectionState.CONNECTED) return
        val sessionAtStart = VpnStateManager.currentSessionId
        val detailedState = VpnStateManager.detailedConnectionStateFlow.value
        val detailedProto = (detailedState as? DetailedState.Connected)?.activeProtocol?.title
        val profileAtStart = activeProfile.value
        val activeProto = when {
            profileAtStart?.protocol == "WireGuard" || detailedProto == "WireGuard" -> "WireGuard"
            profileAtStart?.protocol == "v2rayNG" || detailedProto == "v2rayNG" -> "v2rayNG"
            profileAtStart?.protocol == "OpenConnect" || detailedProto == "OpenConnect" -> "OpenConnect"
            else -> _selectedProtocol.value
        }
        val key = LookupRouteKey.ConnectedVpn(
            sessionId = sessionAtStart,
            protocol = activeProto,
            profileId = profileAtStart?.id
        )

        publicIpCoordinator.requestLookup(
            key = key,
            forceRefresh = forceRefresh,
            unavailableLocation = "VPN exit unavailable",
            canAttemptRoute = { routeKey ->
                val vpnKey = routeKey as? LookupRouteKey.ConnectedVpn ?: return@requestLookup false
                if (vpnKey.protocol == "v2rayNG" || vpnKey.protocol == "WireGuard") {
                    true
                } else {
                    val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                        ?: return@requestLookup false
                    var vpnNet = findVpnNetwork(cm)
                    var waitCount = 0
                    while (vpnNet == null &&
                        waitCount < 5 &&
                        connectionState.value == ConnectionState.CONNECTED &&
                        VpnStateManager.currentSessionId == vpnKey.sessionId
                    ) {
                        delay(400L)
                        vpnNet = findVpnNetwork(cm)
                        waitCount++
                    }
                    if (vpnNet == null) {
                        android.util.Log.w("DashboardViewModel", "vpnNetwork unavailable for OpenConnect exit check (no direct fallback)")
                    }
                    vpnNet != null
                }
            },
            rejectCandidate = { _, candidate ->
                val knownDirect = preTunnelDirectIp ?: VpnStateManager.lastKnownRealIp
                val candidateCanonical = GeoIpLookup.normalizePublicIp(candidate.ip)?.canonical ?: candidate.ip
                val knownCanonical = knownDirect?.let { GeoIpLookup.normalizePublicIp(it)?.canonical ?: it }
                val matchesPreTunnel = !knownCanonical.isNullOrBlank() &&
                    candidateCanonical.equals(knownCanonical, ignoreCase = true)
                if (matchesPreTunnel) {
                    android.util.Log.w("DashboardViewModel", "Rejected pre-tunnel IP leak match during CONNECTED check")
                }
                matchesPreTunnel
            },
            isContextStillValid = {
                connectionState.value == ConnectionState.CONNECTED &&
                    VpnStateManager.currentSessionId == sessionAtStart
            }
        )
    }

    private fun isValidIpv4(ip: String): Boolean = GeoIpLookup.isValidIpv4(ip)

    private fun parseIpResponse(url: String, response: String): GeoIpResult? {
        return GeoIpLookup.parseResponse(url, response)
    }

    /**
     * Early refusal check mirroring RoutingPolicyResolver: an allow-mode policy with
     * no usable selected apps must NEVER start a connection (it would either fail at
     * establish() or silently widen). Surface the reason BEFORE any service intent.
     */
    private fun routingRefusalReason(): String? {
        val policy = settingsRepository.snapshotRoutingPolicy()
        if (!policy.enabled) return null
        val pm = getApplication<Application>().packageManager
        val installed = pm.getInstalledApplications(0).asSequence().map { it.packageName }.toSet()
        return when (val decision = RoutingPolicyResolver.resolveForTunnelStart(policy, installed)) {
            is RoutingDecision.Refused -> decision.reason
            else -> null
        }
    }

    private suspend fun awaitTeardownAfterStop(
        timeoutMs: Long = 3_000L,
        expectedSessionId: Long = VpnStateManager.currentSessionId,
        dispatchStop: suspend () -> Unit
    ): Long? {
        val teardownDeferred = CompletableDeferred<Long>()
        val collectorJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            VpnActionBus.teardownComplete.collect { completedSessionId ->
                if (expectedSessionId == 0L || completedSessionId == expectedSessionId) {
                    teardownDeferred.complete(completedSessionId)
                }
            }
        }
        return try {
            dispatchStop()
            withTimeoutOrNull(timeoutMs) { teardownDeferred.await() }
        } finally {
            collectorJob.cancel()
        }
    }

    /** Explicit user-triggered reconnect so saved routing edits take effect. */
    fun reconnectWithLatestPolicy(context: Context) {
        if (connectionState.value != ConnectionState.CONNECTED &&
            connectionState.value != ConnectionState.RECONNECTING
        ) return
        cancelAllBackgroundServerPings()
        clearLivePing()
        showToast("Reconnecting with updated routing settings…")
        viewModelScope.launch {
            try {
                // Full teardown (native engine included) before re-establishing, so the
                // new TUN is built from the latest policy snapshot.
                isIntentionalReconnect = true
                VpnStateManager.updateState(ConnectionState.RECONNECTING)
                val sessionAtStop = VpnStateManager.currentSessionId
                val completed = awaitTeardownAfterStop(
                    timeoutMs = 10_000L,
                    expectedSessionId = sessionAtStop
                ) {
                    // Send the authoritative stop ONCE. The service ignores duplicate stop
                    // requests per session, so re-sending FORCE_STOP later would be a no-op
                    // at best and a fresh-service-spawn at worst — do not do it.
                    val forceStopIntent = Intent(context, HybridVpnService::class.java).apply {
                        action = "ACTION_FORCE_STOP"
                        putExtra(HybridVpnService.EXTRA_IS_RECONNECT, true)
                        if (sessionAtStop > 0L) {
                            putExtra(HybridVpnService.EXTRA_STOP_TARGET_SESSION_ID, sessionAtStop)
                        }
                    }
                    try {
                        context.startService(forceStopIntent)
                    } catch (_: Throwable) {
                        try {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                context.startForegroundService(forceStopIntent)
                            } else {
                                context.startService(forceStopIntent)
                            }
                        } catch (_: Throwable) {}
                    }
                }
                if (!isActive || VpnStateManager.currentSessionId != sessionAtStop) return@launch
                if (completed == null) {
                    android.util.Log.w("DashboardViewModel", "Teardown completion was unconfirmed. The service will check engine release before restarting.")
                }

                // If allow mode became empty, refuse to reconnect into global mode.
                routingRefusalReason()?.let { reason ->
                    isIntentionalReconnect = false
                    dispatchVpnStop(context, isReconnect = false)
                    showToast(reason)
                    VpnStateManager.updateState(ConnectionState.ERROR)
                    return@launch
                }
                startVpn(context, explicitProfile = activeProfile.value, isReconnect = true)
            } catch (e: Exception) {
                isIntentionalReconnect = false
                dispatchVpnStop(context, isReconnect = false)
                android.util.Log.e("DashboardViewModel", LogRedactor.redact("reconnectWithLatestPolicy failed: ${e.javaClass.simpleName}: ${e.message}"))
                VpnStateManager.updateState(ConnectionState.ERROR)
            }
        }
    }

    fun startVpn(
        context: Context,
        explicitProfile: VpnProfile? = null,
        isReconnect: Boolean = false
    ) {
        if (v2rayPingCoordinator.isSingleLinksCleanupInProgress()) return
        invalidatePendingSingleLinksCleanupDialog()
        cancelAllBackgroundServerPings()
        clearLivePing()
        val currentProfile = explicitProfile ?: activeProfile.value
        if (currentProfile == null || currentProfile.protocol != _selectedProtocol.value) {
            if (isReconnect) {
                isIntentionalReconnect = false
                dispatchVpnStop(context, isReconnect = false)
                VpnStateManager.updateState(ConnectionState.DISCONNECTED)
            }
            return
        }
        routingRefusalReason()?.let { reason ->
            if (isReconnect) {
                isIntentionalReconnect = false
                dispatchVpnStop(context, isReconnect = false)
            }
            showToast(reason)
            VpnStateManager.updateState(ConnectionState.ERROR)
            return
        }

        invalidatePublicIpLookup(clearCache = true)
        postDisconnectRefreshJob?.cancel()
        postConnectCheckJob?.cancel()
        cancelJob?.cancel()
        VpnStateManager.updateState(if (isReconnect) ConnectionState.RECONNECTING else ConnectionState.CONNECTING)

        viewModelScope.launch {
            try {
                val intent = Intent(context, HybridVpnService::class.java).apply {
                    action = HybridVpnService.ACTION_START_VPN
                    putExtra(HybridVpnService.EXTRA_PROTOCOL, currentProfile.protocol)
                    putExtra(HybridVpnService.EXTRA_IS_RECONNECT, isReconnect)
                }
                context.startService(intent)
            } catch (e: Exception) {
                isIntentionalReconnect = false
                VpnStateManager.updateState(ConnectionState.ERROR)
            }
        }
    }

    fun dispatchVpnStop(
        context: Context,
        isReconnect: Boolean = false,
        targetSessionId: Long = -1L
    ) {
        val appContext = context.applicationContext
        val intent = Intent(appContext, HybridVpnService::class.java).apply {
            action = "ACTION_STOP_VPN"
            if (isReconnect) {
                putExtra(HybridVpnService.EXTRA_IS_RECONNECT, true)
            }
            if (targetSessionId > 0L) {
                putExtra(HybridVpnService.EXTRA_STOP_TARGET_SESSION_ID, targetSessionId)
            }
        }
        try {
            appContext.startService(intent)
        } catch (_: Throwable) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appContext.startForegroundService(intent)
                } else {
                    appContext.startService(intent)
                }
            } catch (_: Throwable) {}
        }
    }

    /**
     * User tapped "Disconnect" while already connecting. This is the correct
     * behaviour: the tunnel is still being established, so we cancel the
     * in-flight connection attempt — NOT a normal graceful disconnect from
     * CONNECTED. The notification action currently maps to the same path
     * (ACTION_STOP_VPN) so both UI and notification behave consistently. If in
     * future you want notification-Disconnect to do a clean CONNECTED
     * disconnect vs. a cancel, branch on VpnStateManager.connectionState here.
     */
    fun cancelConnection(context: Context) {
        isIntentionalReconnect = false
        serverSwitchJob?.cancel()
        serverSwitchJob = null
        clearLivePing()
        val targetSessionId = VpnStateManager.currentSessionId
        val current = VpnStateManager.connectionState.value
        if (current == ConnectionState.CANCELING || current == ConnectionState.DISCONNECTED) {
            android.util.Log.d("DashboardViewModel", "cancelConnection: already $current, ignoring re-entrant call")
            return
        }
        android.util.Log.d("DashboardViewModel", "cancelConnection from $current via graceful cancel")
        invalidatePublicIpLookup(clearCache = true)
        postDisconnectRefreshJob?.cancel()
        postConnectCheckJob?.cancel()
        VpnStateManager.beginIntentionalCancel()
        VpnStateManager.stopEngine(context)
        VpnStateManager.updateState(ConnectionState.CANCELING)

        cancelJob?.cancel()
        cancelJob = viewModelScope.launch {
            try {
                val completed = awaitTeardownAfterStop(
                    timeoutMs = 3_000L,
                    expectedSessionId = targetSessionId
                ) {
                    dispatchVpnStop(context, targetSessionId = targetSessionId)
                }
                if (!isActive || VpnStateManager.currentSessionId != targetSessionId) return@launch
                if (completed == null) {
                    VpnStateManager.reportUnconfirmedStop(targetSessionId)
                }
                // Only force DISCONNECTED if teardown hasn't already completed
                // and no newer session has started.
                val stateAfterWait = VpnStateManager.connectionState.value
                if (!isActive || VpnStateManager.currentSessionId != targetSessionId ||
                    (stateAfterWait != ConnectionState.CANCELING && stateAfterWait != ConnectionState.CANCELLED)
                ) {
                    android.util.Log.d("DashboardViewModel", "cancelConnection: state already $stateAfterWait; skipping forced DISCONNECTED")
                    return@launch
                }
                VpnStateManager.stopEngine(context)
                VpnStateManager.updateState(ConnectionState.DISCONNECTED)
                _fallbackUptimeStart.value = 0L
            } catch (_: CancellationException) {
            } catch (_: Exception) {
                VpnStateManager.reportUnconfirmedStop(targetSessionId)
            }
        }
    }

    /**
     * User tapped "Disconnect" while CONNECTED (the normal case, both from UI
     * and Notification). Performs a graceful disconnect: DISCONNECTING so the
     * UI shows "Disconnecting" instead of an immediate jump to DISCONNECTED.
     * The service's teardown path will eventually broadcast the terminal state;
     * we do NOT force DISCONNECTED here — the explicit cancel path above does.
     * This addresses the report that the button "immediately shuts down the
     * VPN state as if doing a force stop".
     */
    fun initiateDisconnect(context: Context = getApplication(), onActualStop: (Context) -> Unit = {}) {
        isIntentionalReconnect = false
        serverSwitchJob?.cancel()
        serverSwitchJob = null
        clearLivePing()
        android.util.Log.d("DashboardViewModel", "initiateDisconnect via DisconnectCoordinator from ${VpnStateManager.connectionState.value}")
        invalidatePublicIpLookup(clearCache = true)
        postDisconnectRefreshJob?.cancel()
        postConnectCheckJob?.cancel()
        cancelJob?.cancel()
        _fallbackUptimeStart.value = 0L
        if (VpnStateManager.connectionState.value.isConnectingState) {
            cancelConnection(context)
        } else {
            disconnectCoordinator.requestDisconnect()
        }
        onActualStop(context)
    }

    fun resetState() {
        isIntentionalReconnect = false
        VpnStateManager.updateStateFromNative(0)
    }

    fun addServer(name: String, serverAddress: String, user: String, pass: String, protocol: String, countryCode: String = "un") {
        invalidatePendingSingleLinksCleanupDialog()
        val cName = name.trim(); val cAddr = serverAddress.trim()
        val cUser = user.trim(); val cPass = pass.trim()
        
        viewModelScope.launch(Dispatchers.IO) {
            val endpoint = if (protocol == "v2rayNG") validSubscriptionUrl(cAddr) else null
            if (protocol == "v2rayNG" && cAddr.substringBefore(':').lowercase() in setOf("http", "https") && endpoint == null) {
                withContext(Dispatchers.Main) { showToast("Invalid subscription link") }
                return@launch
            }
            dao.deactivateAll()
            if (protocol == "v2rayNG") {
                if (endpoint != null) {
                    try {
                        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                            connectTimeout = SubscriptionUpdatePolicy.CONNECT_TIMEOUT_MS
                            readTimeout = SubscriptionUpdatePolicy.READ_TIMEOUT_MS
                            instanceFollowRedirects = true
                            val ua = settingsRepository.getSubUserAgent().trim()
                            if (ua.isNotEmpty()) setRequestProperty("User-Agent", ua)
                        }
                        val (headerMeta, response) = try {
                            val body = connection.inputStream.bufferedReader().use { it.readText() }
                            val headers = SubscriptionParser.parseHeaders(connection.headerFields)
                            headers to body
                        } finally {
                            connection.disconnect()
                        }

                        val resolvedSubName = cName.ifBlank { headerMeta?.profileTitle.orEmpty() }
                        val parsedItems = SubscriptionParser.parseBody(
                            rawBody = response,
                            fallbackNamePrefix = resolvedSubName.ifBlank { "V2Ray Sub" }
                        )
                        if (parsedItems.isEmpty()) {
                            withContext(Dispatchers.Main) { showToast("Invalid subscription!") }
                            return@launch
                        }

                        if (headerMeta != null) {
                            settingsRepository.saveSubscriptionMeta(endpoint, headerMeta)
                            _subscriptionHeaderMetas.value = settingsRepository.getAllSubscriptionMeta()
                        }

                        val subKey = "sub:$cAddr"
                        val currentProfiles = dao.getAllProfiles().firstOrNull() ?: allProfiles.value
                        val currentSubKeys = currentProfiles
                            .filter { it.protocol == "v2rayNG" && it.username.startsWith("sub:") }
                            .map { it.username }
                            .distinct()
                        val persistedOrder = V2rayTabOrderResolver.snapshotOrderBeforeMutation(
                            savedOrder = _v2rayTabOrder.value,
                            currentAvailableSubKeys = currentSubKeys,
                            addedSubKey = subKey
                        )
                        _v2rayTabOrder.value = persistedOrder
                        settingsRepository.setV2rayTabOrder(persistedOrder)

                        parsedItems.forEachIndexed { index, item ->
                            dao.insertProfile(
                                VpnProfile(
                                    name = item.name,
                                    protocol = protocol,
                                    serverAddress = item.serverAddress,
                                    username = subKey,
                                    password = endpoint,
                                    isActive = index == 0,
                                    subName = resolvedSubName
                                )
                            )
                        }
                        withContext(Dispatchers.Main) { showToast("Subscription added (${parsedItems.size} configs)") }
                    } catch (e: Exception) {
                        val subKey = "sub:$cAddr"
                        val currentProfiles = dao.getAllProfiles().firstOrNull() ?: allProfiles.value
                        val currentSubKeys = currentProfiles
                            .filter { it.protocol == "v2rayNG" && it.username.startsWith("sub:") }
                            .map { it.username }
                            .distinct()
                        val persistedOrder = V2rayTabOrderResolver.snapshotOrderBeforeMutation(
                            savedOrder = _v2rayTabOrder.value,
                            currentAvailableSubKeys = currentSubKeys,
                            addedSubKey = subKey
                        )
                        _v2rayTabOrder.value = persistedOrder
                        settingsRepository.setV2rayTabOrder(persistedOrder)

                        dao.insertProfile(VpnProfile(name = cName.ifBlank { "V2Ray Sub Link" }, protocol = protocol, serverAddress = cAddr, username = subKey, password = endpoint, isActive = true, subName = cName))
                        withContext(Dispatchers.Main) { showToast("Failed to fetch subscription") }
                    }
                } else {
                    val parsedItems = SubscriptionParser.parseBody(
                        rawBody = cAddr,
                        fallbackNamePrefix = cName
                    )
                    if (parsedItems.isEmpty()) {
                        withContext(Dispatchers.Main) { showToast("Invalid configuration!") }
                        return@launch
                    }
                    parsedItems.forEachIndexed { index, item ->
                        dao.insertProfile(
                            VpnProfile(
                                name = item.name,
                                protocol = protocol,
                                serverAddress = item.serverAddress,
                                username = "single",
                                password = "",
                                isActive = index == 0
                            )
                        )
                    }
                    withContext(Dispatchers.Main) {
                        showToast(if (parsedItems.size == 1) "Config added successfully" else "${parsedItems.size} configs added")
                    }
                }
            } else if (protocol == "WireGuard") {
                try {
                    val parsed = WireGuardConfig.fromConfig(cAddr)
                    parsed.requireValid()
                    val country = if (countryCode != "un") countryCode else resolveHostCountryCode(parsed.endpointHost)
                    val finalName = if (cName.isNotBlank()) cName else parsed.remark
                    dao.insertProfile(
                        VpnProfile(
                            name = finalName,
                            protocol = "WireGuard",
                            serverAddress = parsed.toUri(),
                            username = "single",
                            password = "",
                            isActive = true,
                            countryCode = country
                        )
                    )
                    withContext(Dispatchers.Main) { showToast("Config added successfully") }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) { showToast(e.message ?: "Invalid WireGuard configuration") }
                }
            } else {
                dao.insertProfile(VpnProfile(name = cName, protocol = protocol, serverAddress = cAddr, username = cUser, password = cPass, isActive = true, countryCode = countryCode))
                withContext(Dispatchers.Main) { showToast("Server added successfully") }
            }
            val newActive = dao.getActiveProfile().firstOrNull()
            if (newActive != null) {
                settingsRepository.setLastServerId(newActive.protocol, newActive.id)
            }
        }
    }

    /**
     * Resolves country code from a hostname or IP address.
     */
    suspend fun resolveHostCountryCode(host: String): String {
        val tld = host.substringAfterLast('.').lowercase(java.util.Locale.US)
        if (tld.length == 2 && BundledFlags.isSupported(tld)) {
            return tld
        }
        return withContext(Dispatchers.IO) {
            try {
                val ip = java.net.InetAddress.getByName(host).hostAddress ?: return@withContext "un"
                val client = buildFreshHttpClient()
                try {
                    val primaryUrls = GeoIpLookup.primaryHostLookupUrls(ip)
                    val primaryResults = coroutineScope {
                        primaryUrls.map { url ->
                            async(Dispatchers.IO) {
                                withTimeoutOrNull(2500L) {
                                    executeIpLookupRequest(client, url)
                                }
                            }
                        }.awaitAll().filterNotNull()
                    }

                    val consensusResult = if (primaryResults.size == 2) {
                        val code0 = primaryResults[0].countryCode.trim().lowercase(java.util.Locale.US)
                        val code1 = primaryResults[1].countryCode.trim().lowercase(java.util.Locale.US)
                        val valid0 = code0.length == 2 && code0 != "un" && code0 != "xx"
                        val valid1 = code1.length == 2 && code1 != "un" && code1 != "xx"
                        if (valid0 && valid1 && code0 == code1) {
                            GeoIpLookup.selectConsensusResult(primaryResults)
                        } else {
                            var tieBreaker: GeoIpResult? = null
                            for (fallbackUrl in GeoIpLookup.fallbackHostLookupUrls(ip)) {
                                val candidate = withTimeoutOrNull(2500L) {
                                    executeIpLookupRequest(client, fallbackUrl)
                                }
                                if (candidate != null) {
                                    tieBreaker = candidate
                                    break
                                }
                            }
                            val pool = if (tieBreaker != null) primaryResults + tieBreaker else primaryResults
                            GeoIpLookup.selectConsensusResult(pool)
                        }
                    } else if (primaryResults.size == 1) {
                        primaryResults.first()
                    } else {
                        var fallbackResult: GeoIpResult? = null
                        for (fallbackUrl in GeoIpLookup.fallbackHostLookupUrls(ip)) {
                            val candidate = withTimeoutOrNull(2500L) {
                                executeIpLookupRequest(client, fallbackUrl)
                            }
                            if (candidate != null) {
                                fallbackResult = candidate
                                break
                            }
                        }
                        fallbackResult
                    }

                    val code = consensusResult?.countryCode?.let { BundledFlags.normalizeCode(it) }
                    if (code != null && code != "un") {
                        code
                    } else {
                        "un"
                    }
                } finally {
                    try { client.connectionPool.evictAll() } catch (_: Throwable) {}
                }
            } catch (_: Exception) {
                "un"
            }
        }
    }

    /**
     * Imports one or more WireGuard configs from raw text (either wireguard:// URIs or .conf text).
     */
    fun importWireGuardConfig(configText: String, nameOverride: String? = null): Boolean {
        val trimmed = configText.trim()
        if (trimmed.isBlank()) return false
        try {
            val configs = if (trimmed.startsWith("[Interface]", ignoreCase = true) || trimmed.contains("\n[Interface]", ignoreCase = true)) {
                listOf(WireGuardConfig.fromConfig(trimmed))
            } else {
                val lines = trimmed.lines().map { it.trim() }.filter { it.startsWith("wireguard://", ignoreCase = true) }
                if (lines.isEmpty() && WireGuardConfig.isWireGuardConfig(trimmed)) {
                    listOf(WireGuardConfig.fromConfig(trimmed))
                } else if (lines.isNotEmpty()) {
                    lines.map { WireGuardConfig.fromConfig(it) }
                } else {
                    return false
                }
            }
            if (configs.isEmpty()) return false

            viewModelScope.launch(Dispatchers.IO) {
                configs.forEachIndexed { index, parsed ->
                    parsed.requireValid()
                    val countryCode = resolveHostCountryCode(parsed.endpointHost)
                    val finalName = if (!nameOverride.isNullOrBlank()) {
                        if (configs.size > 1) "$nameOverride ${index + 1}" else nameOverride
                    } else {
                        parsed.remark
                    }
                    val profile = VpnProfile(
                        name = finalName,
                        protocol = "WireGuard",
                        serverAddress = parsed.toUri(),
                        username = "single",
                        password = "",
                        isActive = index == 0 && activeProfile.value == null,
                        countryCode = countryCode
                    )
                    dao.insertProfile(profile)
                }
            }
            return true
        } catch (e: Exception) {
            android.util.Log.e("DashboardViewModel", "importWireGuardConfig failed (${e.javaClass.simpleName})")
            return false
        }
    }

    /**
     * Imports one or more WireGuard profiles from a file (.conf) or an archive (.zip) URI.
     */
    fun importWireGuardFromUri(context: Context, uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            var importedCount = 0
            try {
                var displayName: String? = null
                runCatching {
                    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) displayName = cursor.getString(idx)
                        }
                    }
                }
                if (displayName.isNullOrBlank()) {
                    displayName = uri.lastPathSegment ?: "wireguard.conf"
                }

                val inputStream = context.contentResolver.openInputStream(uri)
                if (inputStream == null) {
                    withContext(Dispatchers.Main) { showToast("Unable to open file") }
                    return@launch
                }

                val buffered = java.io.BufferedInputStream(inputStream)
                buffered.mark(4)
                val header = ByteArray(4)
                val bytesRead = buffered.read(header)
                buffered.reset()

                val isZip = (bytesRead == 4 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() && header[2] == 0x03.toByte() && header[3] == 0x04.toByte())
                    || displayName.endsWith(".zip", ignoreCase = true)

                val parsedConfigs = mutableListOf<WireGuardParsedConfig>()

                if (isZip) {
                    val zipStream = java.util.zip.ZipInputStream(buffered)
                    var entry = zipStream.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        val isDir = entry.isDirectory
                        val isMacMeta = name.contains("__MACOSX") || java.io.File(name).name.startsWith(".")
                        if (!isDir && !isMacMeta && (name.endsWith(".conf", ignoreCase = true) || name.endsWith(".txt", ignoreCase = true))) {
                            val baseFileName = java.io.File(name).name.substringBeforeLast('.')
                            val baos = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(4096)
                            var len: Int
                            var total = 0
                            while (zipStream.read(buffer).also { len = it } > 0) {
                                baos.write(buffer, 0, len)
                                total += len
                                if (total > 65536) break
                            }
                            val text = baos.toString("UTF-8").trim()
                            if (WireGuardConfig.isWireGuardConfig(text)) {
                                runCatching {
                                    val parsed = WireGuardConfig.parse(text, defaultRemark = baseFileName)
                                    parsed.requireValid()
                                    parsedConfigs.add(parsed)
                                }
                            }
                        }
                        zipStream.closeEntry()
                        entry = zipStream.nextEntry
                    }
                    zipStream.close()
                } else {
                    val baseFileName = displayName.substringBeforeLast('.')
                    val text = buffered.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
                    if (WireGuardConfig.isWireGuardConfig(text)) {
                        if (text.startsWith("[Interface]", ignoreCase = true) || text.contains("\n[Interface]", ignoreCase = true)) {
                            runCatching {
                                val parsed = WireGuardConfig.parse(text, defaultRemark = baseFileName)
                                parsed.requireValid()
                                parsedConfigs.add(parsed)
                            }
                        } else {
                            val lines = text.lines().map { it.trim() }.filter { it.startsWith("wireguard://", ignoreCase = true) }
                            if (lines.isNotEmpty()) {
                                lines.forEachIndexed { idx, line ->
                                    runCatching {
                                        val overrideName = if (lines.size > 1) "$baseFileName ${idx + 1}" else baseFileName
                                        val parsed = WireGuardConfig.parse(line, defaultRemark = overrideName)
                                        parsed.requireValid()
                                        parsedConfigs.add(parsed)
                                    }
                                }
                            } else {
                                runCatching {
                                    val parsed = WireGuardConfig.parse(text, defaultRemark = baseFileName)
                                    parsed.requireValid()
                                    parsedConfigs.add(parsed)
                                }
                            }
                        }
                    }
                    buffered.close()
                }

                if (parsedConfigs.isEmpty()) {
                    withContext(Dispatchers.Main) { showToast("No valid WireGuard configuration found") }
                    return@launch
                }

                for (parsed in parsedConfigs) {
                    val canonicalUri = parsed.toUri()
                    val isDuplicate = allProfiles.value.any { it.protocol == "WireGuard" && it.serverAddress == canonicalUri }
                    if (!isDuplicate) {
                        val countryCode = resolveHostCountryCode(parsed.endpointHost)
                        val profile = VpnProfile(
                            name = parsed.remark,
                            protocol = "WireGuard",
                            serverAddress = canonicalUri,
                            username = "single",
                            password = "",
                            isActive = (importedCount == 0 && activeProfile.value == null),
                            countryCode = countryCode
                        )
                        dao.insertProfile(profile)
                        importedCount++
                    }
                }

                withContext(Dispatchers.Main) {
                    if (importedCount > 0) {
                        showToast("Imported $importedCount WireGuard profile(s)")
                    } else {
                        showToast("All imported configuration(s) already exist")
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("DashboardViewModel", "importWireGuardFromUri failed (${e.javaClass.simpleName})")
                withContext(Dispatchers.Main) {
                    showToast(e.message ?: "Failed to import WireGuard profile(s)")
                }
            }
        }
    }

    /**
     * Saves or updates a manual WireGuard profile from structured form fields.
     */
    fun saveWireGuardProfile(
        name: String,
        endpointHost: String,
        endpointPort: Int,
        secretKey: String,
        publicKey: String,
        localAddress: String = "10.0.0.2/32",
        preSharedKey: String? = null,
        mtu: Int = 1420,
        reserved: String? = null,
        keepAlive: Int = 0,
        dns: String? = null,
        listenPort: Int? = null,
        allowedIps: String? = null,
        editingProfileId: Int? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val addrs = localAddress.split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .ifEmpty { listOf("10.0.0.2/32") }
                val parsedAllowedIps = allowedIps?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.ifEmpty { listOf("0.0.0.0/0") }
                    ?: listOf("0.0.0.0/0")
                val parsedReserved = reserved?.trim()?.takeIf { it.isNotEmpty() }?.let { WireGuardConfig.parseReserved(it) }
                val parsed = WireGuardParsedConfig(
                    remark = name.trim().ifEmpty { "WireGuard Server" },
                    secretKey = secretKey.trim(),
                    publicKey = publicKey.trim(),
                    preSharedKey = preSharedKey?.trim()?.ifEmpty { null },
                    endpointHost = endpointHost.trim(),
                    endpointPort = endpointPort.coerceIn(1, 65535),
                    localAddresses = addrs,
                    mtu = mtu.coerceIn(1280, 1500),
                    keepAlive = keepAlive.coerceAtLeast(0),
                    reserved = parsedReserved,
                    dns = dns?.trim()?.ifEmpty { null },
                    listenPort = listenPort,
                    allowedIps = parsedAllowedIps
                )
                parsed.requireValid()
                val countryCode = resolveHostCountryCode(parsed.endpointHost)
                val canonicalUri = parsed.toUri()

                if (editingProfileId != null) {
                    val existing = dao.getProfileById(editingProfileId)
                    if (existing != null) {
                        dao.updateProfile(
                            existing.copy(
                                name = parsed.remark,
                                serverAddress = canonicalUri,
                                protocol = "WireGuard",
                                countryCode = if (existing.countryCode != "un") existing.countryCode else countryCode
                            )
                        )
                        return@launch
                    }
                }
                dao.insertProfile(
                    VpnProfile(
                        name = parsed.remark,
                        protocol = "WireGuard",
                        serverAddress = canonicalUri,
                        username = "single",
                        password = "",
                        isActive = activeProfile.value == null,
                        countryCode = countryCode
                    )
                )
            } catch (e: Exception) {
                android.util.Log.e("DashboardViewModel", "saveWireGuardProfile failed (${e.javaClass.simpleName})")
                showToast(e.message ?: "Failed to save WireGuard profile")
            }
        }
    }

    fun updateServer(profile: VpnProfile, expectedServerAddress: String? = null) {
        if (!canMutateServerOrTab(connectionState.value)) return
        if (profile.protocol == "v2rayNG" && V2rayPingTargetPolicy.isSingleLinksProfile(profile)) {
            invalidatePendingSingleLinksCleanupDialog()
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (!canMutateServerOrTab(connectionState.value)) return@launch
            if (profile.protocol != "v2rayNG") {
                dao.updateProfile(profile)
                return@launch
            }
            if (V2rayPingTargetPolicy.isSingleLinksProfile(profile) &&
                v2rayPingCoordinator.isSingleLinksCleanupInProgress()
            ) {
                return@launch
            }
            v2rayPingCoordinator.updateV2rayProfile(
                editedProfile = profile,
                expectedServerAddress = expectedServerAddress,
                loadCurrent = { id -> dao.getProfileById(id) },
                updateNameOnly = { id, name, expectedUsername, expectedAddress ->
                    dao.updateV2rayProfileName(
                        id = id,
                        name = name,
                        expectedUsername = expectedUsername,
                        expectedServerAddress = expectedAddress
                    )
                },
                updateConfigAndResetPing = { id, name, newAddress, expectedUsername, expectedAddress ->
                    dao.updateV2rayProfileConfigAndResetPing(
                        id = id,
                        name = name,
                        newServerAddress = newAddress,
                        expectedUsername = expectedUsername,
                        expectedServerAddress = expectedAddress
                    )
                }
            )
        }
    }

    fun selectServer(profileId: Int, context: Context) {
        val currentState = connectionState.value
        if (currentState.isConnectingState ||
            currentState == ConnectionState.DISCONNECTING ||
            currentState == ConnectionState.CANCELING ||
            serverSwitchJob?.isActive == true ||
            v2rayPingCoordinator.isSingleLinksCleanupInProgress()
        ) {
            return
        }
        invalidatePendingSingleLinksCleanupDialog()
        cancelAllBackgroundServerPings()
        _pendingRestoredProfile.value = null
        serverSwitchJob = viewModelScope.launch(Dispatchers.IO) {
            var shouldReconnect = false
            var reconnectLaunchStarted = false
            try {
                val isConnected = connectionState.value == ConnectionState.CONNECTED
                val newProfile = dao.getProfileById(profileId) ?: return@launch
                val currentProfile = activeProfile.value
                if (isConnected) {
                    val stopTargetSessionId = VpnStateManager.currentSessionId
                    if (currentProfile?.protocol == newProfile.protocol) {
                        if (currentProfile.id == newProfile.id) {
                            return@launch
                        }
                        shouldReconnect = true
                        awaitTeardownAfterStop(
                            timeoutMs = 4_500L,
                            expectedSessionId = stopTargetSessionId
                        ) {
                            withContext(Dispatchers.Main) {
                                clearLivePing()
                                isIntentionalReconnect = true
                                VpnStateManager.stopEngine(context)
                                VpnStateManager.updateState(ConnectionState.RECONNECTING)
                                dispatchVpnStop(
                                    context = context,
                                    isReconnect = true,
                                    targetSessionId = stopTargetSessionId
                                )
                            }
                        }
                        if (!isActive || !isIntentionalReconnect ||
                            VpnStateManager.currentSessionId != stopTargetSessionId
                        ) {
                            return@launch
                        }
                    } else {
                        awaitTeardownAfterStop(
                            timeoutMs = 4_500L,
                            expectedSessionId = stopTargetSessionId
                        ) {
                            withContext(Dispatchers.Main) { initiateDisconnect(context) { } }
                        }
                        if (!isActive || VpnStateManager.currentSessionId != stopTargetSessionId) {
                            return@launch
                        }
                    }
                }
                activateProfileAndRemember(newProfile)
                if (isConnected) {
                    reconnectLaunchStarted = true
                    withContext(Dispatchers.Main) {
                        startVpn(
                            context = context,
                            explicitProfile = newProfile,
                            isReconnect = shouldReconnect
                        )
                    }
                }
            } catch (ce: CancellationException) {
                if (shouldReconnect && !reconnectLaunchStarted) {
                    isIntentionalReconnect = false
                    if (VpnStateManager.connectionState.value == ConnectionState.RECONNECTING) {
                        dispatchVpnStop(context, isReconnect = false)
                        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
                    }
                }
                throw ce
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isIntentionalReconnect = false
                    if (shouldReconnect && !reconnectLaunchStarted) {
                        dispatchVpnStop(context, isReconnect = false)
                        VpnStateManager.updateState(ConnectionState.DISCONNECTED)
                    } else {
                        VpnStateManager.updateState(ConnectionState.ERROR)
                    }
                }
            }
        }
    }

    fun deleteServer(profile: VpnProfile) {
        if (!canMutateServerOrTab(connectionState.value)) return
        if (V2rayPingTargetPolicy.isSingleLinksProfile(profile)) {
            if (v2rayPingCoordinator.isSingleLinksCleanupInProgress()) return
            invalidatePendingSingleLinksCleanupDialog()
        }
        if (_pendingRestoredProfile.value?.id == profile.id) {
            _pendingRestoredProfile.value = null
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (!canMutateServerOrTab(connectionState.value)) return@launch
            if (settingsRepository.getLastServerId(profile.protocol) == profile.id) {
                settingsRepository.clearLastServerId(profile.protocol)
            }
            dao.deleteProfile(profile)
        }
    }

    fun deleteSubscriptionGroup(subKey: String) {
        if (!canModifySubscriptionGroup(subKey)) return
        stopV2rayPing(subKey)
        if (_pendingRestoredProfile.value?.username == subKey) {
            _pendingRestoredProfile.value = null
        }
        viewModelScope.launch(Dispatchers.IO) {
            val removed = database.withTransaction {
                if (!canModifySubscriptionGroup(subKey)) return@withTransaction null
                val profiles = dao.getAllProfiles().first()
                val targets = profiles.filter { it.belongsToSubscriptionGroup(subKey) }
                if (targets.isEmpty()) return@withTransaction null
                dao.deleteProfiles(targets)
                profiles to targets
            } ?: return@launch
            val (profiles, targets) = removed
            val savedId = settingsRepository.getLastServerId("v2rayNG")
            if (savedId != null && targets.any { it.id == savedId }) {
                settingsRepository.clearLastServerId("v2rayNG")
            }
            val updatedOrder = V2rayTabOrderResolver.removeTabFromSavedOrder(_v2rayTabOrder.value, subKey)
            _v2rayTabOrder.value = updatedOrder
            settingsRepository.setV2rayTabOrder(updatedOrder)
            resolveSubscriptionEndpoint(subKey, targets).verified?.metadataKey?.let { metadataKey ->
                val remainingGroups = profiles.filter {
                    it.protocol == "v2rayNG" && it.username != subKey && isSubscriptionGroupKey(it.username)
                }.groupBy { it.username }
                if (remainingGroups.none { (key, rows) ->
                    resolveSubscriptionEndpoint(key, rows).verified?.metadataKey == metadataKey
                }) {
                    settingsRepository.removeSubscriptionMeta(metadataKey)
                    _subscriptionHeaderMetas.value = settingsRepository.getAllSubscriptionMeta()
                }
            }
            if (_v2raySelectedTab.value == subKey) {
                _v2raySelectedTab.value = V2rayTabOrderResolver.SINGLE_LINKS_TAB
                settingsRepository.setV2rayLastSelectedTab(V2rayTabOrderResolver.SINGLE_LINKS_TAB)
            }
        }
    }
    fun renameSubscriptionGroup(subKey: String, newName: String) {
        if (newName.isBlank() || !canModifySubscriptionGroup(subKey)) return
        viewModelScope.launch(Dispatchers.IO) {
            database.withTransaction {
                if (!canModifySubscriptionGroup(subKey)) return@withTransaction
                dao.getAllProfiles().first()
                    .mapNotNull { it.renamedSubscriptionGroup(subKey, newName) }
                    .forEach { dao.updateProfile(it) }
            }
        }
    }

    fun saveSubscriptionEdits(
        subKey: String,
        newName: String?,
        newVisibleOrder: List<String>?
    ) {
        if (!canModifySubscriptionGroup(subKey)) return
        if (!newVisibleOrder.isNullOrEmpty()) {
            val merged = V2rayTabOrderResolver.mergeMovedOrderIntoSaved(_v2rayTabOrder.value, newVisibleOrder)
            if (merged != _v2rayTabOrder.value) {
                _v2rayTabOrder.value = merged
                settingsRepository.setV2rayTabOrder(merged)
            }
        }
        if (!newName.isNullOrBlank()) {
            renameSubscriptionGroup(subKey, newName)
        }
    }

    fun useOriginalSubscriptionEndpoint(groupKey: String) {
        val original = resolveOriginalSubscriptionUrl(groupKey) ?: return
        if (!canModifySubscriptionGroup(groupKey)) return
        viewModelScope.launch(Dispatchers.IO) {
            database.withTransaction {
                if (!canModifySubscriptionGroup(groupKey)) return@withTransaction
                val rows = dao.getAllProfiles().first().filter { it.belongsToSubscriptionGroup(groupKey) }
                val endpoint = resolveSubscriptionEndpoint(groupKey, rows)
                if (endpoint is SubscriptionEndpoint.Conflict && endpoint.canUseOriginal) {
                    rows.filter { it.password != original }.forEach { dao.updateProfile(it.copy(password = original)) }
                }
            }
        }
    }

    private fun canModifySubscriptionGroup(subKey: String): Boolean =
        canModifySubscriptionGroup(subKey, connectionState.value, subscriptionUpdateLock.get())

    private fun extractHostPort(config: String): Pair<String, Int>? {
        return try {
            if (config.startsWith("vless://", true) || config.startsWith("trojan://", true)) {
                val uri = android.net.Uri.parse(config.replace("vless://", "http://", true).replace("trojan://", "http://", true))
                Pair(uri.host!!, uri.port)
            } else if (config.startsWith("vmess://", true)) {
                val b64 = config.substringAfter("://")
                val json = JSONObject(String(android.util.Base64.decode(b64, android.util.Base64.DEFAULT)))
                Pair(json.getString("add"), json.getInt("port"))
            } else null
        } catch (e: Exception) { null }
    }

    // Legacy TCP check kept only for diagnostics; real ping must go through the
    // full Xray stack (TLS, REALITY, XHTTP/splithttp, etc.) or we mismatch v2rayNG.
    @Deprecated("Use measureOutboundDelay via Xray core instead")
    private suspend fun tcpPing(host: String, port: Int): Long {
        return withContext(Dispatchers.IO) {
            try {
                val socket = java.net.Socket()
                val start = System.currentTimeMillis()
                socket.connect(java.net.InetSocketAddress(host, port), 2000)
                val time = System.currentTimeMillis() - start
                socket.close()
                time
            } catch (e: Exception) { -1L }
        }
    }

    fun stopV2rayPing(
        groupName: String = V2rayTabOrderResolver.SINGLE_LINKS_TAB,
        emitToast: Boolean = true
    ) {
        val wasActive = v2rayPingCoordinator.stopBatch(groupName)
        if (wasActive && emitToast) {
            _subscriptionToast.tryEmit("Ping stopped")
        }
    }

    private fun cancelAllBackgroundServerPings(emitStoppedToast: Boolean = false) {
        v2rayPingCoordinator.pingTabs.value.toList().forEach { groupName ->
            stopV2rayPing(groupName, emitToast = emitStoppedToast)
        }
        v2rayPingCoordinator.cancelAll()
        wireGuardPingJob?.cancel()
        wireGuardPingJob = null
        _isWireGuardBatchPinging.value = false
    }

    /**
     * True v2rayNG-style "Test real delay": builds each profile's full Xray
     * JSON (inbounds stripped internally by MeasureOutboundDelay) and dials
     * through core.Dial. A profile with bad UUID / wrong Reality pbk / bad
     * XHTTP path etc. will correctly return -1 even if the TCP port is open.
     * Matches v2rayNG behavior where impossible configs show -1ms.
     *
     * v2rayNG runs this with limited concurrency (pref_real_ping_concurrency,
     * default 3-5) instead of sequentially — previously each profile blocked
     * up to ~12s, making bulk tests extremely slow. This implementation
     * mirrors that concurrency model.
     */
    fun testV2rayRealDelay(
        groupName: String,
        scope: V2rayPingScope = V2rayPingScope.ALL
    ) {
        if (scope == V2rayPingScope.FAILED_ONLY && groupName != V2rayTabOrderResolver.SINGLE_LINKS_TAB) {
            return
        }
        if (groupName == V2rayTabOrderResolver.SINGLE_LINKS_TAB) {
            invalidatePendingSingleLinksCleanupDialog()
            if (v2rayPingCoordinator.isSingleLinksCleanupInProgress()) {
                return
            }
        }
        if (v2rayPingCoordinator.isBatchActive(groupName)) {
            return
        }
        // Scope to the selected tab: "SingleLinks" pings only non-subscription
        // servers; a sub key (sub:<url>) pings only that group.
        val targets = V2rayPingTargetPolicy.selectBatchTargets(
            profiles = allProfiles.value,
            groupName = groupName,
            scope = scope,
            activeProfileIds = v2rayPingCoordinator.pingingProfileIds.value
        )
        if (targets.isEmpty()) {
            if (scope == V2rayPingScope.FAILED_ONLY) {
                _subscriptionToast.tryEmit("No failed configs to retest")
            }
            return
        }
        v2rayPingCoordinator.startBatch(groupName, targets)
    }

    private fun currentProtectedV2rayProfileIds(): Set<Int> {
        val protected = HashSet<Int>()
        activeProfile.value?.id?.let { protected.add(it) }
        settingsRepository.getLastServerId("v2rayNG")?.let { protected.add(it) }
        _pendingRestoredProfile.value?.id?.let { protected.add(it) }
        return protected
    }

    private fun currentSingleLinksProfileIds(): Set<Int> {
        val ids = HashSet<Int>()
        for (profile in allProfiles.value) {
            if (V2rayPingTargetPolicy.isSingleLinksProfile(profile)) {
                ids.add(profile.id)
            }
        }
        return ids
    }

    private fun invalidatePendingSingleLinksCleanupDialog() {
        synchronized(singleLinksCleanupStateLock) {
            val currentDialog = _singleLinksCleanupDialog.value
            if (currentDialog != null && !currentDialog.isExecuting) {
                pendingSingleLinksCleanupSnapshot = null
                _singleLinksCleanupDialog.value = null
            }
        }
    }

    fun requestSingleLinksFailedCleanup() {
        if (ConnectionLockGuard.evaluateControlTap(connectionState.value) != LockActionOutcome.ALLOW ||
            serverSwitchJob?.isActive == true ||
            _isSingleLinksCleanupRunning.value ||
            v2rayPingCoordinator.hasActiveSingleLinksWork(currentSingleLinksProfileIds())
        ) {
            _subscriptionToast.tryEmit("Finish active connection, ping, or edit before deleting configs")
            return
        }
        val snapshot = synchronized(singleLinksCleanupStateLock) {
            val generation = singleLinksCleanupGeneration.incrementAndGet()
            val built = SingleLinksCleanupPolicy.buildSnapshot(
                generation = generation,
                profiles = allProfiles.value,
                protectedProfileIds = currentProtectedV2rayProfileIds(),
                activeMeasuringProfileIds = v2rayPingCoordinator.pingingProfileIds.value,
                editingProfileIds = v2rayPingCoordinator.activeEditingProfileIds()
            )
            if (built.candidateIds.isEmpty()) {
                null
            } else {
                pendingSingleLinksCleanupSnapshot = built
                _singleLinksCleanupDialog.value = built.dialogState
                built
            }
        }
        if (snapshot == null) {
            _subscriptionToast.tryEmit("No eligible failed configs to delete")
        }
    }

    fun dismissSingleLinksCleanupDialog() {
        invalidatePendingSingleLinksCleanupDialog()
    }

    fun confirmSingleLinksFailedCleanup(generation: Long) {
        val snapshot = synchronized(singleLinksCleanupStateLock) {
            val pending = pendingSingleLinksCleanupSnapshot
            val dialog = _singleLinksCleanupDialog.value
            if (pending == null ||
                dialog == null ||
                pending.generation != generation ||
                dialog.generation != generation ||
                dialog.isExecuting
            ) {
                return
            }
            _singleLinksCleanupDialog.value = dialog.copy(isExecuting = true)
            _isSingleLinksCleanupRunning.value = true
            pending
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val singleLinksIds = currentSingleLinksProfileIds()
                var abortedReason: String? = null
                val deletedCount = v2rayPingCoordinator.runExclusiveSingleLinksCleanup(singleLinksIds) {
                    if (ConnectionLockGuard.evaluateControlTap(connectionState.value) != LockActionOutcome.ALLOW ||
                        serverSwitchJob?.isActive == true
                    ) {
                        abortedReason = "Cannot delete configs while VPN or server switch is active"
                        return@runExclusiveSingleLinksCleanup -1
                    }
                    val freshProtectedIds = currentProtectedV2rayProfileIds()
                    dao.deleteEligibleFailedSingleLinks(
                        candidateIds = snapshot.candidateIds,
                        protectedIds = freshProtectedIds,
                        expectedConfigDigests = snapshot.candidateConfigDigests
                    )
                }

                synchronized(singleLinksCleanupStateLock) {
                    if (pendingSingleLinksCleanupSnapshot?.generation == generation) {
                        pendingSingleLinksCleanupSnapshot = null
                        _singleLinksCleanupDialog.value = null
                    }
                }

                when {
                    deletedCount == null ->
                        _subscriptionToast.tryEmit("Cleanup skipped because another operation is running")
                    deletedCount < 0 ->
                        _subscriptionToast.tryEmit(abortedReason ?: "Cleanup cancelled")
                    else ->
                        _subscriptionToast.tryEmit(SingleLinksCleanupPolicy.deletedToastMessage(deletedCount))
                }
            } catch (ce: CancellationException) {
                synchronized(singleLinksCleanupStateLock) {
                    if (pendingSingleLinksCleanupSnapshot?.generation == generation) {
                        pendingSingleLinksCleanupSnapshot = null
                        _singleLinksCleanupDialog.value = null
                    }
                }
                throw ce
            } catch (e: Exception) {
                android.util.Log.w(
                    "DashboardViewModel",
                    LogRedactor.redact("Failed SingleLinks cleanup transaction: ${e.message}")
                )
                synchronized(singleLinksCleanupStateLock) {
                    if (pendingSingleLinksCleanupSnapshot?.generation == generation) {
                        pendingSingleLinksCleanupSnapshot = null
                        _singleLinksCleanupDialog.value = null
                    }
                }
                _subscriptionToast.tryEmit("Failed to delete configs. No changes were made.")
            } finally {
                _isSingleLinksCleanupRunning.value = false
            }
        }
    }

    /**
     * Toggle sorted-by-test-results for exactly one tab ([groupName]). The tab key
     * is captured at tap time so switching tabs mid-operation can't redirect it.
     */
    fun sortV2rayByTestResults(groupName: String) {
        _sortedV2rayTabs.value =
            if (_sortedV2rayTabs.value.contains(groupName)) _sortedV2rayTabs.value - groupName
            else _sortedV2rayTabs.value + groupName
    }

    fun testServerPing(profile: VpnProfile) {
        if (V2rayPingTargetPolicy.isSingleLinksProfile(profile)) {
            invalidatePendingSingleLinksCleanupDialog()
        }
        v2rayPingCoordinator.startSingle(profile)
    }

    fun testSingleV2rayPing(profile: VpnProfile) = testServerPing(profile)

    fun testActiveServerPing() = testPing()

    fun testAllWireGuardPing() {
        if (wireGuardPingJob?.isActive == true) return
        val job = viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            _isWireGuardBatchPinging.value = true
            try {
                val targets = allProfiles.value.filter { it.protocol == "WireGuard" }
                if (targets.isEmpty()) return@launch
                try {
                    V2RayManager.ensureCoreEnvReady(getApplication())
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: XrayRuntimeInitializationException) {
                    android.util.Log.w("DashboardViewModel", "Xray runtime initialization failed before WireGuard ping: ${e.message}")
                    return@launch
                }
                ensureActive()
                for (target in targets) {
                    ensureActive()
                    dao.updatePingIfConfigMatchesAndChanged(
                        id = target.id,
                        expectedProtocol = target.protocol,
                        expectedServerAddress = target.serverAddress,
                        ping = 0L
                    )
                }
                val nextIndex = AtomicInteger(0)
                val workerCount = minOf(5, targets.size)
                coroutineScope {
                    repeat(workerCount) {
                        launch(Dispatchers.IO) {
                            while (isActive) {
                                val index = nextIndex.getAndIncrement()
                                if (index >= targets.size) break
                                val profile = targets[index]
                                val ping = try {
                                    measureProfileDelay(profile)
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (e: XrayRuntimeInitializationException) {
                                    android.util.Log.w("DashboardViewModel", "Xray runtime initialization failed during WireGuard ping: ${e.message}")
                                    return@launch
                                }
                                if (isActive) {
                                    dao.updatePingIfConfigMatchesAndChanged(
                                        id = profile.id,
                                        expectedProtocol = profile.protocol,
                                        expectedServerAddress = profile.serverAddress,
                                        ping = ping
                                    )
                                }
                            }
                        }
                    }
                }
            } finally {
                if (wireGuardPingJob === currentJob || wireGuardPingJob == null) {
                    wireGuardPingJob = null
                    _isWireGuardBatchPinging.value = false
                }
            }
        }
        wireGuardPingJob = job
        job.start()
    }

    fun testAllServersPing(protocol: String = _selectedProtocol.value) {
        if (protocol == "WireGuard") {
            testAllWireGuardPing()
        } else if (protocol == "v2rayNG") {
            testV2rayRealDelay(V2rayTabOrderResolver.SINGLE_LINKS_TAB)
        }
    }

    private fun measureProfileDelay(profile: VpnProfile): Long {
        return try {
            // Dedicated test config: no session DNS module / mux (see
            // XrayConfigGenerator.generatePingConfig). Must run off the main
            // thread; blocks up to ~12s with 2 attempts internally.
            val configJson = dev.rouzbeh.hybridvpn.core.vpn.v2ray.XrayConfigGenerator.generatePingConfig(profile)
            val testUrl = settingsRepository.getPingTestUrl().ifBlank { "https://www.google.com/generate_204" }
            V2RayManager.measureOutboundDelay(
                getApplication(),
                configJson,
                testUrl
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: XrayRuntimeInitializationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("DashboardViewModel", "Profile delay measurement failed (${e.javaClass.simpleName})")
            -1L
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is XrayRuntimeInitializationException) throw t
            android.util.Log.w("DashboardViewModel", "Profile delay measurement failed (${t.javaClass.simpleName})")
            -1L
        }
    }

    fun cancelSubscriptionUpdate() {
        val ownerJob = subscriptionUpdateJob ?: return
        if (!subscriptionUpdateCancelled.compareAndSet(false, true)) return
        val conn = activeSubscriptionConnection.getAndSet(null)
        if (conn != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { conn.disconnect() }
            }
        }
        ownerJob.cancel()
    }

    /**
     * Refreshes exactly one subscription group (the one matching [groupName]).
     * Reconciles that group's rows in a single transaction and keeps matching IDs.
     *
     * Protected by an atomic lock and full-screen interaction guard to prevent
     * spamming or concurrent mutations.
     */
    fun updateSubscription(groupName: String) {
        if (!SubscriptionUpdatePolicy.canStartUpdate(_subscriptionUpdateState.value, groupName)) {
            return
        }

        if ((connectionState.value == ConnectionState.CONNECTED || ConnectionLockGuard.isLocked(connectionState.value)) && activeProfile.value?.protocol == "v2rayNG") {
            viewModelScope.launch(Dispatchers.Main) { _subscriptionToast.emit("Please disconnect V2Ray before updating subscription.") }
            return
        }

        if (!subscriptionUpdateLock.compareAndSet(false, true)) {
            return
        }

        subscriptionUpdateCancelled.set(false)
        val initialProfile = allProfiles.value.firstOrNull { it.username == groupName && it.protocol == "v2rayNG" }
        val initialDisplayName = SubscriptionUpdatePolicy.safeDisplayName(initialProfile?.subName, groupName)

        _subscriptionUpdateState.value = SubscriptionUpdateState(
            phase = SubscriptionUpdatePhase.UPDATING,
            targetGroupName = groupName,
            targetDisplayName = initialDisplayName,
            detailText = "Syncing servers...",
            canCancel = false
        )

        val refreshJob = viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val cancelRevealJob = launch {
                delay(SubscriptionUpdatePolicy.CANCEL_BUTTON_DELAY_MS)
                if (!subscriptionUpdateCancelled.get() &&
                    _subscriptionUpdateState.value.phase == SubscriptionUpdatePhase.UPDATING
                ) {
                    _subscriptionUpdateState.update { it.copy(canCancel = true) }
                }
            }
            try {
                val startNano = System.nanoTime()
                var updatedCount = 0
                var succeeded = false
                var resolvedDisplayName = initialDisplayName
                var refreshFailure = "Could not refresh subscription"

                try {
                    stopV2rayPing(groupName, emitToast = false)

                    val existingProfiles = dao.getSubscriptionGroup(groupName)
                    if (existingProfiles.isNotEmpty()) {
                        val endpoint = resolveSubscriptionEndpoint(groupName, existingProfiles)
                        val verified = endpoint.verified
                        val preservedSubName = existingProfiles.first().subName
                        resolvedDisplayName = SubscriptionUpdatePolicy.safeDisplayName(preservedSubName, groupName)

                        if (verified != null) {
                            val url = verified.url

                            if (subscriptionUpdateCancelled.get() || !isActive) {
                                throw CancellationException("User canceled subscription update")
                            }

                            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                                connectTimeout = SubscriptionUpdatePolicy.CONNECT_TIMEOUT_MS
                                readTimeout = SubscriptionUpdatePolicy.READ_TIMEOUT_MS
                                instanceFollowRedirects = true
                                val ua = settingsRepository.getSubUserAgent().trim()
                                if (ua.isNotEmpty()) setRequestProperty("User-Agent", ua)
                            }
                            activeSubscriptionConnection.set(connection)

                            val (headerMeta, response) = try {
                                val body = connection.inputStream.bufferedReader().use { it.readText() }
                                val headers = SubscriptionParser.parseHeaders(connection.headerFields)
                                headers to body
                            } finally {
                                activeSubscriptionConnection.compareAndSet(connection, null)
                                runCatching { connection.disconnect() }
                            }

                            if (subscriptionUpdateCancelled.get() || !isActive) {
                                throw CancellationException("User canceled subscription update")
                            }

                            val effectiveSubName = preservedSubName.ifBlank { headerMeta?.profileTitle.orEmpty() }
                            val parsedItems = SubscriptionParser.validatedRefreshItems(
                                rawBody = response,
                                fallbackNamePrefix = effectiveSubName.ifBlank { "SubLink" }
                            )

                            if (parsedItems.isNotEmpty()) {
                                cancelRevealJob.cancel()
                                _subscriptionUpdateState.update { it.copy(canCancel = false) }
                                if (subscriptionUpdateCancelled.get() || !isActive) {
                                    throw CancellationException("User canceled subscription update")
                                }

                                val savedId = settingsRepository.getLastServerId("v2rayNG")
                                val refreshed = database.replaceSubscriptionGroup(
                                    groupKey = groupName,
                                    previousRows = existingProfiles,
                                    endpoint = verified.url,
                                    candidates = parsedItems,
                                    fallbackTitle = headerMeta?.profileTitle.orEmpty(),
                                    connectionLocked = { ConnectionLockGuard.isLocked(connectionState.value) },
                                    cancelled = subscriptionUpdateCancelled::get
                                )
                                if (refreshed == null) {
                                    refreshFailure = "Subscription changed while syncing. Try again."
                                } else {
                                    val (groupLabel, rows) = refreshed
                                    resolvedDisplayName = SubscriptionUpdatePolicy.safeDisplayName(groupLabel, groupName)

                                    // SQLite owns selection. A process death before these preference updates
                                    // can leave an older advisory header or a stale remembered row ID.
                                    // Startup already drops missing remembered IDs and resolves tabs by group.
                                    if (settingsRepository.getLastServerId("v2rayNG") == savedId) {
                                        existingProfiles.firstOrNull { it.id == savedId }?.let { previous ->
                                            val replacement = compatibleSubscriptionSelection(previous, rows)
                                            if (replacement == null) settingsRepository.clearLastServerId("v2rayNG")
                                            else settingsRepository.setLastServerId("v2rayNG", replacement.id)
                                        }
                                    }
                                    if (headerMeta != null) {
                                        settingsRepository.saveSubscriptionMeta(verified.metadataKey, headerMeta)
                                        _subscriptionHeaderMetas.value = settingsRepository.getAllSubscriptionMeta()
                                    }
                                    updatedCount = rows.size
                                    succeeded = true
                                }
                            } else {
                                refreshFailure = "Subscription returned no usable servers."
                            }
                        } else {
                            refreshFailure = endpoint.recoveryMessage
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (subscriptionUpdateCancelled.get()) {
                        throw CancellationException("User canceled subscription update")
                    }
                    android.util.Log.e(
                        "DashboardViewModel",
                        "Subscription update failed: ${e.javaClass.simpleName}"
                    )
                    succeeded = false
                } finally {
                    cancelRevealJob.cancel()
                }

                if (subscriptionUpdateCancelled.get() || !isActive) {
                    throw CancellationException("User canceled subscription update")
                }

                val elapsedMs = (System.nanoTime() - startNano) / 1_000_000L
                val waitMs = SubscriptionUpdatePolicy.remainingAnimationDelayMs(elapsedMs)
                if (waitMs > 0L) {
                    delay(waitMs)
                }

                _subscriptionUpdateState.update { it.copy(canCancel = false) }
                if (succeeded) {
                    val countDetail = if (updatedCount == 1) "1 server synced" else "$updatedCount servers synced"
                    _subscriptionUpdateState.value = SubscriptionUpdateState(
                        phase = SubscriptionUpdatePhase.SUCCESS,
                        targetGroupName = groupName,
                        targetDisplayName = resolvedDisplayName,
                        detailText = countDetail,
                        canCancel = false
                    )
                    delay(SubscriptionUpdatePolicy.SUCCESS_DISPLAY_MS)
                } else {
                    _subscriptionUpdateState.value = SubscriptionUpdateState(
                        phase = SubscriptionUpdatePhase.FAILED,
                        targetGroupName = groupName,
                        targetDisplayName = resolvedDisplayName,
                        detailText = refreshFailure,
                        canCancel = false
                    )
                    delay(SubscriptionUpdatePolicy.FAILURE_DISPLAY_MS)
                }
            } catch (ce: CancellationException) {
                if (subscriptionUpdateCancelled.get()) {
                    _subscriptionToast.tryEmit("Subscription update canceled")
                }
                throw ce
            } catch (_: Exception) {
            } finally {
                cancelRevealJob.cancel()
                val leftover = activeSubscriptionConnection.getAndSet(null)
                if (leftover != null) {
                    runCatching { leftover.disconnect() }
                }
            }
        }
        subscriptionUpdateJob = refreshJob
        refreshJob.invokeOnCompletion {
            _subscriptionUpdateState.value = SubscriptionUpdateState()
            subscriptionUpdateCancelled.set(false)
            subscriptionUpdateJob = null
            subscriptionUpdateLock.set(false)
        }
        refreshJob.start()
    }

    fun selectV2rayTab(tabKey: String) {
        if (tabKey.isNotBlank()) {
            _v2raySelectedTab.value = tabKey
            settingsRepository.setV2rayLastSelectedTab(tabKey)
        }
    }

    fun exportAllProfilesToJson(onExportReady: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val profiles = dao.getAllProfiles().first()
            val rootJson = JSONObject().apply {
                put("app", "HybridNest")
                put("version", 1)
                put("exportedAt", System.currentTimeMillis())
                val arr = JSONArray()
                profiles.forEach { p ->
                    arr.put(JSONObject().apply {
                        put("name", p.name)
                        put("protocol", p.protocol)
                        put("serverAddress", p.serverAddress)
                        put("username", p.username)
                        put("password", p.password)
                        put("countryCode", p.countryCode)
                        put("subName", p.subName)
                    })
                }
                put("profiles", arr)
            }
            val exportString = rootJson.toString(2)
            withContext(Dispatchers.Main) {
                onExportReady(exportString)
                showToast("Exported ${profiles.size} profiles to clipboard")
            }
        }
    }

    fun restoreProfilesFromBackupJson(rawJson: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val root = JSONObject(rawJson)
                val profilesArray = root.optJSONArray("profiles")
                if (profilesArray == null) {
                    withContext(Dispatchers.Main) {
                        showToast("Invalid backup data in clipboard")
                    }
                    return@launch
                }

                val currentProfiles = dao.getAllProfiles().first()
                val existingKeys = currentProfiles.mapTo(mutableSetOf()) {
                    backupProfileIdentity(it.protocol, it.serverAddress, it.name, it.username)
                }

                var importedCount = 0
                var skippedCount = 0

                for (i in 0 until profilesArray.length()) {
                    val obj = profilesArray.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    val protocol = obj.optString("protocol").trim()
                    val serverAddress = obj.optString("serverAddress").trim()
                    val username = obj.optString("username", "")
                    val password = obj.optString("password", "")
                    val countryCode = obj.optString("countryCode", "un").ifBlank { "un" }
                    val subName = obj.optString("subName", "")

                    if (name.isBlank() || protocol.isBlank() || serverAddress.isBlank()) {
                        skippedCount++
                        continue
                    }

                    val key = backupProfileIdentity(protocol, serverAddress, name, username)
                    if (!existingKeys.add(key)) {
                        skippedCount++
                    } else {
                        dao.insertProfile(
                            VpnProfile(
                                name = name,
                                protocol = protocol,
                                serverAddress = serverAddress,
                                username = username,
                                password = password,
                                countryCode = countryCode,
                                subName = subName,
                                isActive = false
                            )
                        )
                        importedCount++
                    }
                }

                withContext(Dispatchers.Main) {
                    showToast("Restored $importedCount profiles ($skippedCount duplicates skipped)")
                }
            } catch (e: Exception) {
                android.util.Log.e("DashboardViewModel", "Profile restore failed: ${e.javaClass.simpleName}")
                withContext(Dispatchers.Main) {
                    showToast("Invalid backup data in clipboard")
                }
            }
        }
    }

    fun retryFetchIp() {
        if (connectionState.value == ConnectionState.CONNECTED) {
            fetchCurrentNetworkInfo(forceRefresh = true)
        } else if (connectionState.value.isTerminal) {
            fetchInitialNetworkInfo(forceRefresh = true)
        }
    }

    override fun onCleared() {
        super.onCleared()
        _fallbackUptimeStart.value = 0L
        postDisconnectRefreshJob?.cancel()
        postDisconnectRefreshJob = null
        defaultNetworkDebounceJob?.cancel()
        defaultNetworkDebounceJob = null
        defaultNetworkLostJob?.cancel()
        defaultNetworkLostJob = null
        publicIpCoordinator.invalidate(clearCache = true)
        offlineNetworkCallback?.let { cb ->
            try {
                val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {}
        }
        offlineNetworkCallback = null
        disconnectCoordinator.cancel()
        clearLivePing()
        cancelAllBackgroundServerPings()
        cancelSubscriptionUpdate()
        serverSwitchJob?.cancel()
        serverSwitchJob = null
    }
}

internal fun resolveFilteredProfiles(
    profiles: List<VpnProfile>,
    protocol: String,
    sortedTabs: Set<String>,
    onSortInvoked: (() -> Unit)? = null
): List<VpnProfile> {
    val filtered = profiles.filter { it.protocol == protocol }
    if (protocol != "v2rayNG") return filtered
    val grouped = filtered.groupBy { if (it.username.startsWith("sub:")) it.username else "SingleLinks" }
    val result = ArrayList<VpnProfile>(filtered.size)
    for ((groupKey, group) in grouped) {
        if (sortedTabs.contains(groupKey) && group.size > 1 && !isSortedByPing(group)) {
            onSortInvoked?.invoke()
            result.addAll(group.sortedBy { pingSortKey(it.ping) })
        } else {
            result.addAll(group)
        }
    }
    return result
}

private fun pingSortKey(ping: Long): Long = if (ping > 0L) ping else Long.MAX_VALUE

private fun isSortedByPing(group: List<VpnProfile>): Boolean {
    var prevKey = pingSortKey(group[0].ping)
    for (i in 1 until group.size) {
        val currentKey = pingSortKey(group[i].ping)
        if (currentKey < prevKey) return false
        prevKey = currentKey
    }
    return true
}
