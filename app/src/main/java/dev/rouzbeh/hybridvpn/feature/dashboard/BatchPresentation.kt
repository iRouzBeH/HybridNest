package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coalesces rapid non-structural updates while [isBatching] is true, while preserving:
 * - Immediate delivery when not batching (e.g., single-profile ping retries)
 * - Immediate delivery of structural changes (add/delete/selection/rename/endpoint change)
 * - Periodic progress updates during long batches via [coalesceMs] fixed-window flushing
 * - Immediate flush of the newest pending snapshot as soon as [isBatching] flips to false
 */
internal fun <T> Flow<T>.batchPresentation(
    isBatching: Flow<Boolean>,
    coalesceMs: Long = 100L,
    isStructuralChange: (previous: T, current: T) -> Boolean = { _, _ -> false }
): Flow<T> = channelFlow {
    val none = Any()
    val stateMutex = Mutex()
    var lastEmitted: Any? = none
    var pending: Any? = none
    var batchActive = false
    var flushJob: Job? = null

    suspend fun emitNowLocked(value: T) {
        flushJob?.cancel()
        flushJob = null
        pending = none
        lastEmitted = value as Any?
        send(value)
    }

    fun scheduleFlushLocked() {
        if (flushJob?.isActive == true) return
        flushJob = launch {
            delay(coalesceMs)
            stateMutex.withLock {
                val toFlush = pending
                if (toFlush !== none) {
                    @Suppress("UNCHECKED_CAST")
                    emitNowLocked(toFlush as T)
                } else {
                    flushJob = null
                }
            }
        }
    }

    val batchingJob = launch(start = CoroutineStart.UNDISPATCHED) {
        isBatching.distinctUntilChanged().collect { active ->
            stateMutex.withLock {
                batchActive = active
                if (!active && pending !== none) {
                    @Suppress("UNCHECKED_CAST")
                    emitNowLocked(pending as T)
                }
            }
        }
    }

    try {
        this@batchPresentation.collect { value ->
            stateMutex.withLock {
                @Suppress("UNCHECKED_CAST")
                val structural = lastEmitted === none || isStructuralChange(lastEmitted as T, value)
                if (!batchActive || structural || coalesceMs <= 0L) {
                    emitNowLocked(value)
                } else {
                    pending = value as Any?
                    scheduleFlushLocked()
                }
            }
        }
        stateMutex.withLock {
            val remaining = pending
            if (remaining !== none) {
                @Suppress("UNCHECKED_CAST")
                emitNowLocked(remaining as T)
            }
        }
    } finally {
        batchingJob.cancel()
        flushJob?.cancel()
    }
}

/**
 * Returns true if any profile identity, selection state, order, or configuration changed
 * (ignoring [VpnProfile.ping] changes so ping bursts can be coalesced).
 */
internal fun isProfileListStructuralChange(
    previous: List<VpnProfile>,
    current: List<VpnProfile>
): Boolean {
    if (previous === current) return false
    if (previous.size != current.size) return true
    for (i in previous.indices) {
        val a = previous[i]
        val b = current[i]
        if (a.id != b.id ||
            a.isActive != b.isActive ||
            a.name != b.name ||
            a.protocol != b.protocol ||
            a.serverAddress != b.serverAddress ||
            a.username != b.username ||
            a.password != b.password ||
            a.countryCode != b.countryCode ||
            a.subName != b.subName ||
            a.mAllowedAppsVpn != b.mAllowedAppsVpn ||
            a.mAllowedAppsVpnAreDisallowed != b.mAllowedAppsVpnAreDisallowed
        ) {
            return true
        }
    }
    return false
}
