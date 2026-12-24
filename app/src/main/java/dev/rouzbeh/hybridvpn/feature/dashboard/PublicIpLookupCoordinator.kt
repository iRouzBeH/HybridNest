package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.service.CountryConfidence
import dev.rouzbeh.hybridvpn.service.IpConfidence
import dev.rouzbeh.hybridvpn.service.NetworkInfo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Comparable snapshot of Android's effective network route excluding volatile radio metrics.
 */
data class NetworkIdentity(
    val networkHandle: Long,
    val transportSummary: String,
    val hasVpnTransport: Boolean,
    val hasHttpProxy: Boolean,
    val linkSignature: String
)

/**
 * Scope key isolating cached and in-flight IP lookups across network changes and VPN sessions.
 */
sealed class LookupRouteKey {
    data class Disconnected(val networkIdentity: NetworkIdentity) : LookupRouteKey()
    data class ConnectedVpn(
        val sessionId: Long,
        val protocol: String,
        val profileId: Int?
    ) : LookupRouteKey()
}

/** Displays only a bundled flag backed by a current, resolved country observation. */
object NetworkInfoFlagResolver {
    fun resolveFlagCode(networkInfo: NetworkInfo): String {
        if (networkInfo.countryConfidence == CountryConfidence.UNKNOWN) return "un"
        if (networkInfo.ipConfidence !in setOf(IpConfidence.CONFIRMED, IpConfidence.UNCONFIRMED)) return "un"
        return BundledFlags.normalizeCode(networkInfo.flagCode) ?: "un"
    }
}

internal fun networkLocationConfidenceExplanation(info: NetworkInfo, displayedIp: IpConfidence): String =
    when {
        info.countryConfidence == CountryConfidence.UNCONFIRMED ->
            "One provider reported this country. Its location estimate has not been independently confirmed."
        info.countryConfidence == CountryConfidence.CONFIRMED && displayedIp == IpConfidence.UNCONFIRMED ->
            "Providers agreed on the country. One provider reported the displayed IPv4 address."
        info.countryConfidence == CountryConfidence.CONFIRMED ->
            "Multiple providers agreed on the country for this connection."
        else -> "A reliable country estimate is unavailable for this connection."
    }

data class ObservedIpv4(
    val ip: String,
    val confidence: IpConfidence
)

data class PublicIpEvaluationResult(
    val networkInfo: NetworkInfo,
    val observedIpv4: ObservedIpv4? = null
)

data class RouteScopedIpv4Observation(
    val routeKey: LookupRouteKey,
    val sourceInfo: NetworkInfo,
    val ipv4: String,
    val ipv4Confidence: IpConfidence
)

enum class IpDisplayKind {
    DETECTING,
    IPV4,
    IPV4_UNAVAILABLE_PLACEHOLDER,
    UNCERTAIN,
    UNAVAILABLE
}

data class IpPresentationState(
    val kind: IpDisplayKind,
    val displayText: String,
    val contentDescription: String,
    val effectiveIpConfidence: IpConfidence,
    val canToggleVisibility: Boolean,
    val isMasked: Boolean
)

/**
 * Presentation-only policy that displays verified/observed IPv4 addresses exclusively
 * in human-facing IP fields without altering internal dual-stack detection or IPv6 networking.
 */
object NetworkInfoIpPresentationResolver {
    const val EM_DASH_PLACEHOLDER = "\u2014"

    fun maskIpv4(ipv4: String): String = ipv4.replace(Regex("[A-Za-z0-9]"), "*")

    fun resolve(
        networkInfo: NetworkInfo,
        isIpVisible: Boolean,
        isLoading: Boolean = false,
        ipv4Observation: RouteScopedIpv4Observation? = null,
        expectedRouteKey: LookupRouteKey? = null
    ): IpPresentationState {
        val rawIp = networkInfo.ip.trim()
        val isDetecting = isLoading ||
            networkInfo.ipConfidence == IpConfidence.DETECTING ||
            rawIp == "Detecting..." ||
            (networkInfo.location == "Detecting..." &&
                (rawIp == "Unknown" || rawIp == "0.0.0.0" || rawIp.isBlank()))
        if (isDetecting) {
            return IpPresentationState(
                kind = IpDisplayKind.DETECTING,
                displayText = "Detecting...",
                contentDescription = "Detecting IP address",
                effectiveIpConfidence = IpConfidence.DETECTING,
                canToggleVisibility = false,
                isMasked = false
            )
        }

        val isUncertain = networkInfo.ipConfidence == IpConfidence.UNCERTAIN ||
            rawIp.equals("Uncertain", ignoreCase = true)
        if (isUncertain) {
            return IpPresentationState(
                kind = IpDisplayKind.UNCERTAIN,
                displayText = "Uncertain",
                contentDescription = "IP address uncertain",
                effectiveIpConfidence = IpConfidence.UNCERTAIN,
                canToggleVisibility = false,
                isMasked = false
            )
        }

        val isUnavailable = networkInfo.ipConfidence == IpConfidence.UNAVAILABLE ||
            rawIp.equals("Unavailable", ignoreCase = true) ||
            rawIp.equals("Unknown", ignoreCase = true) ||
            rawIp.equals("Error", ignoreCase = true) ||
            rawIp == "0.0.0.0" ||
            rawIp == "127.0.0.1" ||
            rawIp.isBlank()
        if (isUnavailable) {
            return IpPresentationState(
                kind = IpDisplayKind.UNAVAILABLE,
                displayText = "Unavailable",
                contentDescription = "IP address unavailable",
                effectiveIpConfidence = IpConfidence.UNAVAILABLE,
                canToggleVisibility = false,
                isMasked = false
            )
        }

        val normalized = GeoIpLookup.normalizePublicIp(rawIp)
        return when (normalized?.family) {
            IpFamily.IPV4 -> {
                val canonical = normalized.canonical
                IpPresentationState(
                    kind = IpDisplayKind.IPV4,
                    displayText = if (isIpVisible) canonical else maskIpv4(canonical),
                    contentDescription = if (isIpVisible) canonical else "IP address hidden",
                    effectiveIpConfidence = networkInfo.ipConfidence,
                    canToggleVisibility = true,
                    isMasked = !isIpVisible
                )
            }
            IpFamily.IPV6 -> {
                val eligibleIpv4 = ipv4Observation?.takeIf { obs ->
                    (expectedRouteKey == null || obs.routeKey == expectedRouteKey) &&
                        obs.sourceInfo == networkInfo &&
                        (obs.ipv4Confidence == IpConfidence.CONFIRMED ||
                            obs.ipv4Confidence == IpConfidence.UNCONFIRMED)
                }?.let { obs ->
                    GeoIpLookup.normalizePublicIp(obs.ipv4)
                        ?.takeIf { it.family == IpFamily.IPV4 }
                        ?.let { normV4 -> normV4.canonical to obs.ipv4Confidence }
                }

                if (eligibleIpv4 != null) {
                    val (canonicalV4, v4Confidence) = eligibleIpv4
                    IpPresentationState(
                        kind = IpDisplayKind.IPV4,
                        displayText = if (isIpVisible) canonicalV4 else maskIpv4(canonicalV4),
                        contentDescription = if (isIpVisible) canonicalV4 else "IP address hidden",
                        effectiveIpConfidence = v4Confidence,
                        canToggleVisibility = true,
                        isMasked = !isIpVisible
                    )
                } else {
                    IpPresentationState(
                        kind = IpDisplayKind.IPV4_UNAVAILABLE_PLACEHOLDER,
                        displayText = EM_DASH_PLACEHOLDER,
                        contentDescription = "IPv4 address unavailable",
                        effectiveIpConfidence = networkInfo.ipConfidence,
                        canToggleVisibility = false,
                        isMasked = false
                    )
                }
            }
            null -> IpPresentationState(
                kind = IpDisplayKind.UNAVAILABLE,
                displayText = "Unavailable",
                contentDescription = "IP address unavailable",
                effectiveIpConfidence = IpConfidence.UNAVAILABLE,
                canToggleVisibility = false,
                isMasked = false
            )
        }
    }
}

/**
 * Deterministic IPv4/IPv6-aware corroboration across independent HTTPS GeoIP observations.
 */
object PublicIpConsensus {

    private sealed class FamilyEvaluation {
        data class Confirmed(val info: NetworkInfo) : FamilyEvaluation()
        data class Single(val info: NetworkInfo) : FamilyEvaluation()
        object Conflicting : FamilyEvaluation()
        object Empty : FamilyEvaluation()
    }

    fun isConclusive(info: NetworkInfo): Boolean =
        info.ipConfidence == IpConfidence.CONFIRMED &&
            info.countryConfidence == CountryConfidence.CONFIRMED

    fun evaluate(
        rawObservations: List<GeoIpResult>,
        unavailableLocation: String = "Unavailable"
    ): NetworkInfo = evaluateWithIpv4(rawObservations, unavailableLocation).networkInfo

    fun evaluateWithIpv4(
        rawObservations: List<GeoIpResult>,
        unavailableLocation: String = "Unavailable"
    ): PublicIpEvaluationResult {
        if (rawObservations.isEmpty()) {
            return PublicIpEvaluationResult(NetworkInfo.unavailable(unavailableLocation))
        }

        // Deduplicate by providerId so one provider can never cast multiple votes.
        val deduped = ArrayList<GeoIpResult>(rawObservations.size)
        val seenProviders = HashSet<String>()
        for (obs in rawObservations) {
            val normalizedIp = GeoIpLookup.normalizePublicIp(obs.ip) ?: continue
            val providerKey = obs.providerId.trim().lowercase(Locale.US)
            if (providerKey.isNotEmpty() && !seenProviders.add(providerKey)) {
                continue
            }
            deduped.add(
                obs.copy(
                    ip = normalizedIp.canonical,
                    ipFamily = normalizedIp.family
                )
            )
        }

        if (deduped.isEmpty()) {
            return PublicIpEvaluationResult(NetworkInfo.unavailable(unavailableLocation))
        }

        val v4Eval = evaluateFamily(deduped.filter { it.ipFamily == IpFamily.IPV4 })
        val v6Eval = evaluateFamily(deduped.filter { it.ipFamily == IpFamily.IPV6 })

        val networkInfo = when {
            v4Eval is FamilyEvaluation.Confirmed -> v4Eval.info
            v6Eval is FamilyEvaluation.Confirmed -> v6Eval.info
            v4Eval is FamilyEvaluation.Single -> v4Eval.info
            v6Eval is FamilyEvaluation.Single -> v6Eval.info
            v4Eval is FamilyEvaluation.Conflicting || v6Eval is FamilyEvaluation.Conflicting ->
                NetworkInfo.uncertain()
            else -> NetworkInfo.unavailable(unavailableLocation)
        }

        // A provisional country must be consistent across all accepted observations on this route,
        // including the other IP family and country codes without a bundled flag.
        val country = if (networkInfo.countryConfidence == CountryConfidence.UNCONFIRMED &&
            deduped.any { observation ->
                val rawCode = observation.countryCode.trim().lowercase(Locale.ROOT)
                rawCode.length == 2 && rawCode.all { it in 'a'..'z' } &&
                    rawCode != "un" && rawCode != "xx" &&
                    (BundledFlags.normalizeCode(rawCode) ?: rawCode) != networkInfo.flagCode
            }
        ) {
            networkInfo.copy(location = "Unknown", flagCode = "un", countryConfidence = CountryConfidence.UNKNOWN)
        } else {
            networkInfo
        }

        val observedIpv4 = when (v4Eval) {
            is FamilyEvaluation.Confirmed -> ObservedIpv4(v4Eval.info.ip, IpConfidence.CONFIRMED)
            is FamilyEvaluation.Single -> ObservedIpv4(v4Eval.info.ip, IpConfidence.UNCONFIRMED)
            FamilyEvaluation.Conflicting, FamilyEvaluation.Empty -> null
        }

        return PublicIpEvaluationResult(
            networkInfo = country,
            observedIpv4 = observedIpv4
        )
    }

    private fun evaluateFamily(observations: List<GeoIpResult>): FamilyEvaluation {
        if (observations.isEmpty()) return FamilyEvaluation.Empty

        val groupedByIp = LinkedHashMap<String, MutableList<GeoIpResult>>()
        for (obs in observations) {
            groupedByIp.getOrPut(obs.ip) { mutableListOf() }.add(obs)
        }

        if (groupedByIp.size == 1) {
            val (ip, matching) = groupedByIp.entries.first()
            if (matching.size == 1) {
                return FamilyEvaluation.Single(buildSingleIpInfo(ip, matching.first()))
            }
            return FamilyEvaluation.Confirmed(buildConfirmedIpInfo(ip, matching))
        }

        val sortedByCount = groupedByIp.entries.sortedByDescending { it.value.size }
        val top = sortedByCount[0]
        val second = sortedByCount[1]
        if (top.value.size >= 2 && top.value.size > second.value.size) {
            return FamilyEvaluation.Confirmed(buildConfirmedIpInfo(top.key, top.value))
        }
        return FamilyEvaluation.Conflicting
    }

    private fun buildSingleIpInfo(ip: String, obs: GeoIpResult): NetworkInfo {
        val code = BundledFlags.normalizeCode(obs.countryCode)
        val countryName = resolveLocationLabel(code, obs.countryName)
        return if (code != null) {
            NetworkInfo(
                ip = ip,
                location = countryName,
                flagCode = code,
                ipConfidence = IpConfidence.UNCONFIRMED,
                countryConfidence = CountryConfidence.UNCONFIRMED
            )
        } else {
            NetworkInfo(
                ip = ip,
                location = "Unknown",
                flagCode = "un",
                ipConfidence = IpConfidence.UNCONFIRMED,
                countryConfidence = CountryConfidence.UNKNOWN
            )
        }
    }

    private fun buildConfirmedIpInfo(ip: String, matchingIpObs: List<GeoIpResult>): NetworkInfo {
        val votes = LinkedHashMap<String, Int>()
        val nameByCode = LinkedHashMap<String, String>()
        for (obs in matchingIpObs) {
            val code = BundledFlags.normalizeCode(obs.countryCode) ?: continue
            votes[code] = (votes[code] ?: 0) + 1
            if (!nameByCode.containsKey(code)) {
                nameByCode[code] = resolveLocationLabel(code, obs.countryName)
            }
        }

        if (votes.isEmpty()) {
            return NetworkInfo(
                ip = ip,
                location = "Unknown",
                flagCode = "un",
                ipConfidence = IpConfidence.CONFIRMED,
                countryConfidence = CountryConfidence.UNKNOWN
            )
        }

        if (votes.size == 1) {
            val onlyCode = votes.keys.first()
            val count = votes.getValue(onlyCode)
            val confidence = if (count >= 2) CountryConfidence.CONFIRMED else CountryConfidence.UNCONFIRMED
            return NetworkInfo(
                ip = ip,
                location = nameByCode[onlyCode] ?: GeoIpLookup.resolveCountryName(onlyCode).ifBlank { "Unknown" },
                flagCode = onlyCode,
                ipConfidence = IpConfidence.CONFIRMED,
                countryConfidence = confidence
            )
        }

        val sortedVotes = votes.entries.sortedByDescending { it.value }
        val topVote = sortedVotes[0]
        val secondVote = sortedVotes[1]
        return if (topVote.value >= 2 && topVote.value > secondVote.value) {
            val winningCode = topVote.key
            NetworkInfo(
                ip = ip,
                location = nameByCode[winningCode] ?: GeoIpLookup.resolveCountryName(winningCode).ifBlank { "Unknown" },
                flagCode = winningCode,
                ipConfidence = IpConfidence.CONFIRMED,
                countryConfidence = CountryConfidence.CONFIRMED
            )
        } else {
            // Unresolved country disagreement for the same IP: keep IP, hide national flag.
            NetworkInfo(
                ip = ip,
                location = "Unknown",
                flagCode = "un",
                ipConfidence = IpConfidence.CONFIRMED,
                countryConfidence = CountryConfidence.UNKNOWN
            )
        }
    }

    private fun resolveLocationLabel(code: String?, rawName: String): String =
        GeoIpLookup.normalizeCountryName(code, rawName)
}

/**
 * Bounded, route-scoped, generation-fenced public/VPN exit IP lookup coordinator.
 */
class PublicIpLookupCoordinator(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val providers: List<String> = GeoIpLookup.PUBLIC_IP_ENDPOINTS,
    private val maxConcurrency: Int = 2,
    private val maxProvidersPerLookup: Int = 4,
    private val perRequestTimeoutMs: Long = 3_500L,
    private val lookupDeadlineMs: Long = 7_000L,
    private val cacheTtlMs: Long = 60_000L,
    private val elapsedRealtimeMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val fetchProvider: suspend (LookupRouteKey, String) -> GeoIpResult?,
    private val onPublish: (LookupRouteKey, NetworkInfo) -> Unit
) {

    private data class CacheEntry(
        val info: NetworkInfo,
        val observedIpv4: ObservedIpv4?,
        val storedAtMs: Long
    )

    private val lock = Any()
    private val activeGeneration = AtomicLong(0L)
    private var inFlightJob: Job? = null
    private var inFlightKey: LookupRouteKey? = null
    private val cache = HashMap<LookupRouteKey, CacheEntry>()
    private val _currentIpv4Observation = MutableStateFlow<RouteScopedIpv4Observation?>(null)
    val currentIpv4Observation: StateFlow<RouteScopedIpv4Observation?> = _currentIpv4Observation.asStateFlow()

    fun invalidate(clearCache: Boolean = true) {
        val jobToCancel: Job?
        synchronized(lock) {
            activeGeneration.incrementAndGet()
            jobToCancel = inFlightJob
            inFlightJob = null
            inFlightKey = null
            _currentIpv4Observation.value = null
            if (clearCache) {
                cache.clear()
            }
        }
        jobToCancel?.cancel()
    }

    fun invalidateKey(key: LookupRouteKey) {
        val jobToCancel: Job?
        synchronized(lock) {
            cache.remove(key)
            if (_currentIpv4Observation.value?.routeKey == key) {
                _currentIpv4Observation.value = null
            }
            if (inFlightKey == key) {
                activeGeneration.incrementAndGet()
                jobToCancel = inFlightJob
                inFlightJob = null
                inFlightKey = null
            } else {
                jobToCancel = null
            }
        }
        jobToCancel?.cancel()
    }

    fun getCachedIfFresh(key: LookupRouteKey): NetworkInfo? {
        synchronized(lock) {
            val entry = cache[key] ?: return null
            val age = elapsedRealtimeMs() - entry.storedAtMs
            if (age in 0 until cacheTtlMs) {
                return entry.info
            }
            cache.remove(key)
            return null
        }
    }

    /**
     * Triggers or coalesces an IP lookup for [key]. Always executes bounded parallel HTTPS
     * waves (`maxConcurrency` <= 2, total providers <= [maxProvidersPerLookup]) and validates
     * [activeGeneration] and [isContextStillValid] before publishing results.
     */
    fun requestLookup(
        key: LookupRouteKey,
        forceRefresh: Boolean = false,
        unavailableLocation: String = if (key is LookupRouteKey.ConnectedVpn) "VPN exit unavailable" else "Unavailable",
        preDelayMs: Long = 0L,
        canAttemptRoute: suspend (LookupRouteKey) -> Boolean = { true },
        rejectCandidate: (LookupRouteKey, GeoIpResult) -> Boolean = { _, _ -> false },
        isContextStillValid: () -> Boolean = { true }
    ): Job? {
        val myGeneration: Long
        val previousJob: Job?

        synchronized(lock) {
            if (!isContextStillValid()) return null

            if (!forceRefresh) {
                val cached = cache[key]
                if (cached != null) {
                    val age = elapsedRealtimeMs() - cached.storedAtMs
                    if (age in 0 until cacheTtlMs) {
                        _currentIpv4Observation.value = cached.observedIpv4?.let {
                            RouteScopedIpv4Observation(key, cached.info, it.ip, it.confidence)
                        }
                        onPublish(key, cached.info)
                        return inFlightJob
                    }
                    cache.remove(key)
                }
                val existing = inFlightJob
                if (existing != null && existing.isActive && inFlightKey == key) {
                    return existing
                }
            } else {
                cache.remove(key)
            }

            myGeneration = activeGeneration.incrementAndGet()
            previousJob = inFlightJob
            inFlightKey = key
            _currentIpv4Observation.value = null
        }

        previousJob?.cancel()
        onPublish(key, NetworkInfo.detecting())

        val launched = scope.launch(ioDispatcher) {
            if (preDelayMs > 0L) {
                kotlinx.coroutines.delay(preDelayMs)
            }
            if (!isStillOwner(myGeneration, key, isContextStillValid)) return@launch

            val routeReady = canAttemptRoute(key)
            if (!isStillOwner(myGeneration, key, isContextStillValid)) return@launch

            val evaluation = if (!routeReady) {
                PublicIpEvaluationResult(NetworkInfo.unavailable(unavailableLocation), observedIpv4 = null)
            } else {
                runBoundedLookupWithIpv4(key, unavailableLocation) { obs ->
                    !rejectCandidate(key, obs)
                }
            }
            val outcome = evaluation.networkInfo

            if (!isStillOwner(myGeneration, key, isContextStillValid)) return@launch

            synchronized(lock) {
                if (activeGeneration.get() == myGeneration && inFlightKey == key && isContextStillValid()) {
                    if (outcome.ipConfidence == IpConfidence.CONFIRMED ||
                        outcome.ipConfidence == IpConfidence.UNCONFIRMED
                    ) {
                        cache[key] = CacheEntry(
                            info = outcome,
                            observedIpv4 = evaluation.observedIpv4,
                            storedAtMs = elapsedRealtimeMs()
                        )
                    }
                    _currentIpv4Observation.value = evaluation.observedIpv4?.let {
                        RouteScopedIpv4Observation(key, outcome, it.ip, it.confidence)
                    }
                    onPublish(key, outcome)
                }
            }
        }

        synchronized(lock) {
            if (activeGeneration.get() == myGeneration) {
                inFlightJob = launched
            } else {
                launched.cancel()
            }
        }
        launched.invokeOnCompletion {
            synchronized(lock) {
                if (activeGeneration.get() == myGeneration && inFlightJob === launched) {
                    inFlightJob = null
                    inFlightKey = null
                }
            }
        }
        return launched
    }

    private fun isStillOwner(
        myGeneration: Long,
        key: LookupRouteKey,
        isContextStillValid: () -> Boolean
    ): Boolean = activeGeneration.get() == myGeneration &&
        synchronized(lock) { inFlightKey == key } &&
        isContextStillValid()

    private suspend fun runBoundedLookup(
        key: LookupRouteKey,
        unavailableLocation: String,
        acceptCandidate: (GeoIpResult) -> Boolean
    ): NetworkInfo = runBoundedLookupWithIpv4(key, unavailableLocation, acceptCandidate).networkInfo

    private suspend fun runBoundedLookupWithIpv4(
        key: LookupRouteKey,
        unavailableLocation: String,
        acceptCandidate: (GeoIpResult) -> Boolean
    ): PublicIpEvaluationResult {
        val boundedProviders = providers
            .filter { it.startsWith("https://", ignoreCase = true) }
            .distinct()
            .take(maxProvidersPerLookup.coerceAtLeast(1))
        if (boundedProviders.isEmpty()) {
            return PublicIpEvaluationResult(NetworkInfo.unavailable(unavailableLocation))
        }

        val collectedLock = Any()
        val collected = mutableListOf<GeoIpResult>()

        withTimeoutOrNull(lookupDeadlineMs) {
            coroutineScope {
                val wave1Count = minOf(maxConcurrency.coerceAtLeast(1), boundedProviders.size)
                val wave1Urls = boundedProviders.take(wave1Count)
                val wave2Urls = boundedProviders.drop(wave1Count)

                val wave1Results = wave1Urls.map { url ->
                    async {
                        withTimeoutOrNull(perRequestTimeoutMs) {
                            fetchProvider(key, url)
                        }
                    }
                }.awaitAll()

                synchronized(collectedLock) {
                    for (res in wave1Results) {
                        if (res != null && acceptCandidate(res)) {
                            collected.add(res)
                        }
                    }
                }

                val wave1Outcome = synchronized(collectedLock) {
                    PublicIpConsensus.evaluate(collected, unavailableLocation)
                }
                if (PublicIpConsensus.isConclusive(wave1Outcome) || wave2Urls.isEmpty()) {
                    return@coroutineScope
                }

                // Launch remaining providers in Wave 2 (bounded concurrency <= maxConcurrency)
                // and cancel any straggler immediately once consensus becomes conclusive.
                val completionSignal = Channel<Unit>(capacity = wave2Urls.size)
                val wave2Concurrency = wave2Urls.chunked(maxConcurrency.coerceAtLeast(1))
                for (chunk in wave2Concurrency) {
                    val chunkJobs = chunk.map { url ->
                        launch {
                            val res = withTimeoutOrNull(perRequestTimeoutMs) {
                                fetchProvider(key, url)
                            }
                            if (res != null && acceptCandidate(res)) {
                                synchronized(collectedLock) {
                                    collected.add(res)
                                }
                            }
                            completionSignal.trySend(Unit)
                        }
                    }
                    var remainingInChunk = chunkJobs.size
                    while (remainingInChunk > 0) {
                        completionSignal.receive()
                        remainingInChunk--
                        val currentOutcome = synchronized(collectedLock) {
                            PublicIpConsensus.evaluate(collected, unavailableLocation)
                        }
                        if (PublicIpConsensus.isConclusive(currentOutcome)) {
                            chunkJobs.forEach { it.cancel() }
                            return@coroutineScope
                        }
                    }
                }
            }
        }

        return synchronized(collectedLock) {
            PublicIpConsensus.evaluateWithIpv4(collected, unavailableLocation)
        }
    }

    /**
     * Exposes synchronous lookup for direct unit testing / suspend callers using the same
     * bounded consensus pipeline.
     */
    suspend fun evaluateBounded(
        key: LookupRouteKey,
        unavailableLocation: String = "Unavailable",
        acceptCandidate: (GeoIpResult) -> Boolean = { true }
    ): NetworkInfo = withContext(ioDispatcher) {
        runBoundedLookup(key, unavailableLocation, acceptCandidate)
    }
}
