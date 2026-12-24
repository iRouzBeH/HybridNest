package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.core.vpn.v2ray.XrayRuntimeInitializationException
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coordinates single-profile and batch v2rayNG ping attempts with monotonic
 * per-profile ownership fencing, bounded batch worker scheduling, and
 * per-profile serialized DB publication.
 *
 * Scheduling and progress model:
 * - Non-empty batches allocate at most `minOf(concurrencyLimit, targets.size)`
 *   worker coroutines pulling indices from a shared [AtomicInteger] cursor,
 *   avoiding per-target coroutine allocations.
 * - Target ownership tokens are assigned upfront in [startBatch] so queued work
 *   can never reclaim ownership from a newer explicit retry.
 * - [progressState] tracks active batch group keys alongside only the currently
 *   executing profile IDs (and active single attempts), avoiding O(N) pending-set
 *   copies per completion.
 * - [publishSlots] provides a per-profile [Mutex] held only around [persistPing]
 *   (never across [ensureRuntimeReady], [measureDelay], or [ownershipLock]).
 */
internal class V2rayPingCoordinator(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val concurrencyLimit: Int = 5,
    private val ensureRuntimeReady: suspend () -> Unit,
    private val measureDelay: suspend (VpnProfile) -> Long,
    private val persistPing: suspend (profile: VpnProfile, ping: Long) -> Unit,
    private val onWarning: (String) -> Unit = {}
) {
    private data class ProfileOwner(
        val token: Long,
        val isBatch: Boolean,
        val batchId: Long?,
        val batchGroup: String?
    )

    private data class SingleEntry(
        val token: Long,
        val job: Job,
        val trackLoadingState: Boolean
    )

    private class BatchEntry(
        val batchId: Long,
        val job: Job,
        val targetIds: IntArray,
        val targetTokens: LongArray,
        var completedCount: Int = 0
    )

    private class PublishSlot {
        val mutex = Mutex()
        var refs: Int = 0
    }

    private enum class BatchTargetClaim {
        MEASURE,
        SUPERSEDED,
        BATCH_STOPPED
    }

    private val ownershipLock = Any()
    private var attemptSequence = 0L
    private var batchSequence = 0L
    private var activeSingleLinksBatchId: Long? = null

    private val profileOwners = HashMap<Int, ProfileOwner>()
    private val singleJobs = HashMap<Int, SingleEntry>()
    private val batches = HashMap<String, BatchEntry>()
    private val publishSlots = HashMap<Int, PublishSlot>()
    private val editingProfileIds = HashSet<Int>()
    private var isSingleLinksCleanupActive = false
    private var progressState = V2rayPingProgressState()

    private val totalBatchWorkersLaunchedCounter = AtomicInteger(0)
    private val activeBatchWorkersCounter = AtomicInteger(0)

    private val _pingTabs = MutableStateFlow<Set<String>>(emptySet())
    val pingTabs: StateFlow<Set<String>> = _pingTabs.asStateFlow()

    private val _singleLinksProgress = MutableStateFlow<PingProgress?>(null)
    val singleLinksProgress: StateFlow<PingProgress?> = _singleLinksProgress.asStateFlow()

    private val _pingingProfileIds = MutableStateFlow<Set<Int>>(emptySet())
    val pingingProfileIds: StateFlow<Set<Int>> = _pingingProfileIds.asStateFlow()

    fun startSingle(
        profile: VpnProfile,
        trackLoadingState: Boolean = profile.protocol == "v2rayNG"
    ): Job {
        var token = 0L
        var previousSingle: SingleEntry? = null
        var accepted = false

        val job = scope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
            try {
                if (!isProfileTokenCurrent(profile.id, token)) return@launch
                ensureActive()

                try {
                    ensureRuntimeReady()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: XrayRuntimeInitializationException) {
                    onWarning("Xray runtime initialization failed before single ping: ${e.message}")
                    return@launch
                }

                if (!isProfileTokenCurrent(profile.id, token)) return@launch
                ensureActive()

                val ping = try {
                    measureDelay(profile)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: XrayRuntimeInitializationException) {
                    onWarning("Xray runtime initialization failed before single ping: ${e.message}")
                    return@launch
                } catch (_: Exception) {
                    -1L
                }

                publishResultIfCurrent(profile, token, ping)
            } finally {
                finishSingleAttempt(profile.id, token)
            }
        }

        synchronized(ownershipLock) {
            val blockedByCleanup =
                isSingleLinksCleanupActive && V2rayPingTargetPolicy.isSingleLinksProfile(profile)
            if (profile.id !in editingProfileIds && !blockedByCleanup) {
                token = ++attemptSequence
                previousSingle = singleJobs.remove(profile.id)
                val previousOwner = profileOwners[profile.id]
                profileOwners[profile.id] = ProfileOwner(
                    token = token,
                    isBatch = false,
                    batchId = null,
                    batchGroup = null
                )
                singleJobs[profile.id] = SingleEntry(
                    token = token,
                    job = job,
                    trackLoadingState = trackLoadingState
                )
                var nextProgress = progressState
                if (previousOwner?.batchGroup != null) {
                    nextProgress = nextProgress.finishProfileInBatch(previousOwner.batchGroup, profile.id)
                }
                if (trackLoadingState) {
                    nextProgress = nextProgress.startSingle(profile.id)
                }
                applyProgressStateLocked(nextProgress)
                accepted = true
            }
        }

        if (!accepted) {
            job.cancel()
            return job
        }

        previousSingle?.job?.cancel()
        job.start()
        return job
    }

    fun startBatch(groupName: String, targets: List<VpnProfile>): Job? {
        val uniqueTargets = targets.distinctBy { it.id }
        if (uniqueTargets.isEmpty()) return null

        var batchId = 0L
        var targetIds = IntArray(0)
        var targetTokens = LongArray(0)
        var replacedInactiveBatch: BatchEntry? = null
        val supersededSingles = mutableListOf<Job>()
        var registered = false

        val job = scope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
            try {
                if (!isBatchCurrent(groupName, batchId)) return@launch
                ensureActive()

                try {
                    ensureRuntimeReady()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: XrayRuntimeInitializationException) {
                    onWarning("Xray runtime initialization failed before batch ping: ${e.message}")
                    return@launch
                }

                if (!isBatchCurrent(groupName, batchId)) return@launch
                ensureActive()

                val workerCount = minOf(concurrencyLimit.coerceAtLeast(1), uniqueTargets.size)
                val nextIndex = AtomicInteger(0)

                coroutineScope {
                    repeat(workerCount) {
                        launch(ioDispatcher) {
                            totalBatchWorkersLaunchedCounter.incrementAndGet()
                            activeBatchWorkersCounter.incrementAndGet()
                            try {
                                while (isActive && isBatchCurrent(groupName, batchId)) {
                                    val idx = nextIndex.getAndIncrement()
                                    if (idx >= uniqueTargets.size) break

                                    val profile = uniqueTargets[idx]
                                    val profileToken = targetTokens[idx]
                                    when (tryBeginBatchProfile(groupName, batchId, profile.id, profileToken)) {
                                        BatchTargetClaim.BATCH_STOPPED -> break
                                        BatchTargetClaim.SUPERSEDED -> {
                                            advanceBatchProgress(groupName, batchId)
                                            continue
                                        }
                                        BatchTargetClaim.MEASURE -> {
                                            try {
                                                executeBatchTarget(groupName, batchId, profile, profileToken)
                                            } finally {
                                                finishBatchProfileAttempt(groupName, batchId, profile.id, profileToken)
                                            }
                                        }
                                    }
                                }
                            } finally {
                                activeBatchWorkersCounter.decrementAndGet()
                            }
                        }
                    }
                }
            } finally {
                finishBatch(groupName, batchId, targetIds, targetTokens)
            }
        }

        synchronized(ownershipLock) {
            val blockedByCleanup =
                isSingleLinksCleanupActive && groupName == V2rayTabOrderResolver.SINGLE_LINKS_TAB
            val existing = batches[groupName]
            if (!blockedByCleanup && (existing == null || !existing.job.isActive)) {
                replacedInactiveBatch = existing
                batchId = ++batchSequence
                val count = uniqueTargets.size
                val ids = IntArray(count)
                val tokens = LongArray(count)
                var nextProgress = progressState
                for (i in 0 until count) {
                    val profileId = uniqueTargets[i].id
                    ids[i] = profileId
                    if (profileId in editingProfileIds) {
                        tokens[i] = 0L
                        continue
                    }
                    val token = ++attemptSequence
                    tokens[i] = token
                    val prevSingle = singleJobs.remove(profileId)
                    if (prevSingle != null) {
                        supersededSingles.add(prevSingle.job)
                        if (prevSingle.trackLoadingState) {
                            nextProgress = nextProgress.finishSingle(profileId)
                        }
                    }
                    profileOwners[profileId] = ProfileOwner(
                        token = token,
                        isBatch = true,
                        batchId = batchId,
                        batchGroup = groupName
                    )
                }
                targetIds = ids
                targetTokens = tokens
                batches[groupName] = BatchEntry(
                    batchId = batchId,
                    job = job,
                    targetIds = ids,
                    targetTokens = tokens
                )
                nextProgress = nextProgress.startBatch(groupName)
                applyProgressStateLocked(nextProgress)
                if (groupName == V2rayTabOrderResolver.SINGLE_LINKS_TAB) {
                    activeSingleLinksBatchId = batchId
                    _singleLinksProgress.value = PingProgress(0, count)
                }
                registered = true
            }
        }

        if (!registered) {
            job.cancel()
            return null
        }

        replacedInactiveBatch?.job?.cancel()
        supersededSingles.forEach { it.cancel() }
        job.start()
        return job
    }

    fun stopBatch(groupName: String): Boolean {
        val removedBatch: BatchEntry?
        val wasActive: Boolean
        synchronized(ownershipLock) {
            removedBatch = batches.remove(groupName)
            wasActive = removedBatch?.job?.isActive == true
            if (removedBatch != null) {
                for (i in removedBatch.targetIds.indices) {
                    val profileId = removedBatch.targetIds[i]
                    val token = removedBatch.targetTokens[i]
                    val owner = profileOwners[profileId]
                    if (owner != null && owner.token == token) {
                        profileOwners.remove(profileId)
                    }
                }
                applyProgressStateLocked(progressState.clearBatch(groupName))
                if (groupName == V2rayTabOrderResolver.SINGLE_LINKS_TAB &&
                    activeSingleLinksBatchId == removedBatch.batchId
                ) {
                    activeSingleLinksBatchId = null
                    _singleLinksProgress.value = null
                }
            }
        }
        removedBatch?.job?.cancel()
        return wasActive
    }

    fun cancelAll() {
        val jobsToCancel = mutableListOf<Job>()
        synchronized(ownershipLock) {
            batches.values.forEach { jobsToCancel.add(it.job) }
            batches.clear()
            singleJobs.values.forEach { jobsToCancel.add(it.job) }
            singleJobs.clear()
            profileOwners.clear()
            activeSingleLinksBatchId = null
            applyProgressStateLocked(V2rayPingProgressState())
            _singleLinksProgress.value = null
        }
        jobsToCancel.forEach { it.cancel() }
    }

    fun isBatchActive(groupName: String): Boolean =
        synchronized(ownershipLock) { batches[groupName]?.job?.isActive == true }

    fun isSingleLinksCleanupInProgress(): Boolean =
        synchronized(ownershipLock) { isSingleLinksCleanupActive }

    fun activeEditingProfileIds(): Set<Int> =
        synchronized(ownershipLock) {
            if (editingProfileIds.isEmpty()) emptySet() else HashSet(editingProfileIds)
        }

    fun hasActiveSingleLinksWork(singleLinksProfileIds: Set<Int>): Boolean =
        synchronized(ownershipLock) {
            isSingleLinksCleanupActive ||
                batches[V2rayTabOrderResolver.SINGLE_LINKS_TAB]?.job?.isActive == true ||
                singleLinksProfileIds.any { it in singleJobs || it in editingProfileIds }
        }

    suspend fun <T> runExclusiveSingleLinksCleanup(
        singleLinksProfileIds: Set<Int>,
        block: suspend () -> T
    ): T? {
        val acquired = synchronized(ownershipLock) {
            val conflict =
                isSingleLinksCleanupActive ||
                    batches[V2rayTabOrderResolver.SINGLE_LINKS_TAB]?.job?.isActive == true ||
                    singleLinksProfileIds.any { it in singleJobs || it in editingProfileIds }
            if (conflict) {
                false
            } else {
                isSingleLinksCleanupActive = true
                true
            }
        }
        if (!acquired) return null
        return try {
            block()
        } finally {
            synchronized(ownershipLock) {
                isSingleLinksCleanupActive = false
            }
        }
    }

    /**
     * Serializes profile edits against per-profile ping result publication.
     * Material config changes invalidate queued/in-flight ownership for [profileId]
     * without cancelling unrelated batch targets and execute [persistEdit] under
     * the profile's [PublishSlot] mutex.
     */
    suspend fun <T> applyProfileEdit(
        profileId: Int,
        isMaterialConfigChange: Boolean,
        blockDuringSingleLinksCleanup: Boolean = false,
        persistEdit: suspend () -> T
    ): T? {
        if (!isMaterialConfigChange) {
            val slot: PublishSlot? = synchronized(ownershipLock) {
                if (blockDuringSingleLinksCleanup && isSingleLinksCleanupActive) return null
                editingProfileIds.add(profileId)
                null
            }
            return try {
                persistEdit()
            } finally {
                synchronized(ownershipLock) {
                    editingProfileIds.remove(profileId)
                }
            }
        }
        var singleJobToCancel: Job? = null
        var slot: PublishSlot? = null
        var allowed = true
        synchronized(ownershipLock) {
            if (blockDuringSingleLinksCleanup && isSingleLinksCleanupActive) {
                allowed = false
                return@synchronized
            }
            editingProfileIds.add(profileId)
            val removedSingle = singleJobs.remove(profileId)
            singleJobToCancel = removedSingle?.job
            val prevOwner = profileOwners.remove(profileId)
            var nextProgress = progressState
            if (removedSingle?.trackLoadingState == true) {
                nextProgress = nextProgress.finishSingle(profileId)
            }
            if (prevOwner?.batchGroup != null) {
                nextProgress = nextProgress.finishProfileInBatch(prevOwner.batchGroup, profileId)
            }
            applyProgressStateLocked(nextProgress)
            slot = publishSlots.getOrPut(profileId) { PublishSlot() }.also { it.refs++ }
        }
        if (!allowed) return null
        val acquiredSlot = slot!!
        singleJobToCancel?.cancel()
        return try {
            acquiredSlot.mutex.withLock {
                persistEdit()
            }
        } finally {
            synchronized(ownershipLock) {
                editingProfileIds.remove(profileId)
                acquiredSlot.refs--
                if (acquiredSlot.refs == 0 && publishSlots[profileId] === acquiredSlot) {
                    publishSlots.remove(profileId)
                }
            }
        }
    }

    suspend fun updateV2rayProfile(
        editedProfile: VpnProfile,
        expectedServerAddress: String?,
        loadCurrent: suspend (Int) -> VpnProfile?,
        updateNameOnly: suspend (id: Int, name: String, expectedUsername: String, expectedServerAddress: String) -> Int,
        updateConfigAndResetPing: suspend (id: Int, name: String, newServerAddress: String, expectedUsername: String, expectedServerAddress: String) -> Int
    ): Int {
        if (editedProfile.protocol != "v2rayNG") return 0
        val current = loadCurrent(editedProfile.id) ?: return 0
        if (current.protocol != "v2rayNG" || current.username != editedProfile.username) {
            return 0
        }
        val baselineAddress = expectedServerAddress ?: current.serverAddress
        if (current.serverAddress != baselineAddress) {
            return 0
        }
        val isMaterialChange = editedProfile.serverAddress != current.serverAddress
        val isSingleLinks = V2rayPingTargetPolicy.isSingleLinksProfile(current)
        return applyProfileEdit(
            profileId = editedProfile.id,
            isMaterialConfigChange = isMaterialChange,
            blockDuringSingleLinksCleanup = isSingleLinks
        ) {
            if (isMaterialChange) {
                updateConfigAndResetPing(
                    editedProfile.id,
                    editedProfile.name,
                    editedProfile.serverAddress,
                    current.username,
                    baselineAddress
                )
            } else {
                updateNameOnly(
                    editedProfile.id,
                    editedProfile.name,
                    current.username,
                    baselineAddress
                )
            }
        } ?: 0
    }

    internal fun activeProfileOwnerCount(): Int = synchronized(ownershipLock) { profileOwners.size }
    internal fun activeSingleEntryCount(): Int = synchronized(ownershipLock) { singleJobs.size }
    internal fun activeBatchEntryCount(): Int = synchronized(ownershipLock) { batches.size }
    internal fun activePublishSlotCount(): Int = synchronized(ownershipLock) { publishSlots.size }
    internal fun totalBatchWorkersLaunched(): Int = totalBatchWorkersLaunchedCounter.get()
    internal fun activeBatchWorkerCount(): Int = activeBatchWorkersCounter.get()

    private suspend fun executeBatchTarget(
        groupName: String,
        batchId: Long,
        profile: VpnProfile,
        profileToken: Long
    ) {
        if (!isBatchProfileCurrent(groupName, batchId, profile.id, profileToken)) {
            advanceBatchProgress(groupName, batchId)
            return
        }
        val ping = try {
            measureDelay(profile)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: XrayRuntimeInitializationException) {
            onWarning("Xray runtime initialization failed during batch ping: ${e.message}")
            advanceBatchProgress(groupName, batchId)
            return
        } catch (_: Exception) {
            -1L
        }

        try {
            publishResultIfCurrent(profile, profileToken, ping)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            onWarning("Failed to persist batch ping result: ${e.message}")
        }
        advanceBatchProgress(groupName, batchId)
    }

    private fun tryBeginBatchProfile(
        groupName: String,
        batchId: Long,
        profileId: Int,
        token: Long
    ): BatchTargetClaim {
        return synchronized(ownershipLock) {
            val batch = batches[groupName]
            if (batch == null || batch.batchId != batchId) {
                BatchTargetClaim.BATCH_STOPPED
            } else if (profileId in editingProfileIds || token == 0L || profileOwners[profileId]?.token != token) {
                BatchTargetClaim.SUPERSEDED
            } else {
                applyProgressStateLocked(progressState.startProfileInBatch(groupName, profileId))
                BatchTargetClaim.MEASURE
            }
        }
    }

    private fun advanceBatchProgress(groupName: String, batchId: Long) {
        synchronized(ownershipLock) {
            val batch = batches[groupName] ?: return
            if (batch.batchId != batchId) return
            val nextCompleted = minOf(batch.completedCount + 1, batch.targetIds.size)
            batch.completedCount = nextCompleted
            if (groupName == V2rayTabOrderResolver.SINGLE_LINKS_TAB &&
                activeSingleLinksBatchId == batchId
            ) {
                _singleLinksProgress.value = PingProgress(nextCompleted, batch.targetIds.size)
            }
        }
    }

    private fun isProfileTokenCurrent(profileId: Int, token: Long): Boolean {
        return synchronized(ownershipLock) {
            token != 0L && profileId !in editingProfileIds && profileOwners[profileId]?.token == token
        }
    }

    private fun isBatchCurrent(groupName: String, batchId: Long): Boolean {
        return synchronized(ownershipLock) {
            batches[groupName]?.batchId == batchId
        }
    }

    private fun isBatchProfileCurrent(
        groupName: String,
        batchId: Long,
        profileId: Int,
        token: Long
    ): Boolean {
        return synchronized(ownershipLock) {
            batches[groupName]?.batchId == batchId &&
                token != 0L &&
                profileId !in editingProfileIds &&
                profileOwners[profileId]?.token == token
        }
    }

    private suspend fun publishResultIfCurrent(
        profile: VpnProfile,
        token: Long,
        ping: Long
    ): Boolean {
        currentCoroutineContext().ensureActive()
        val profileId = profile.id
        val slot = synchronized(ownershipLock) {
            if (token == 0L || profileId in editingProfileIds || profileOwners[profileId]?.token != token) {
                return false
            }
            publishSlots.getOrPut(profileId) { PublishSlot() }.also { it.refs++ }
        }
        try {
            return slot.mutex.withLock {
                currentCoroutineContext().ensureActive()
                if (!isProfileTokenCurrent(profileId, token)) {
                    return@withLock false
                }
                persistPing(profile, ping)
                true
            }
        } finally {
            synchronized(ownershipLock) {
                slot.refs--
                if (slot.refs == 0 && publishSlots[profileId] === slot) {
                    publishSlots.remove(profileId)
                }
            }
        }
    }

    private fun finishSingleAttempt(profileId: Int, token: Long) {
        synchronized(ownershipLock) {
            val currentSingle = singleJobs[profileId]
            if (currentSingle != null && currentSingle.token == token) {
                singleJobs.remove(profileId)
                if (currentSingle.trackLoadingState) {
                    applyProgressStateLocked(progressState.finishSingle(profileId))
                }
            }
            val owner = profileOwners[profileId]
            if (owner != null && owner.token == token) {
                profileOwners.remove(profileId)
            }
        }
    }

    private fun finishBatchProfileAttempt(
        groupName: String,
        batchId: Long,
        profileId: Int,
        token: Long
    ) {
        synchronized(ownershipLock) {
            val owner = profileOwners[profileId]
            if (owner != null && owner.token == token) {
                profileOwners.remove(profileId)
            }
            if (batches[groupName]?.batchId == batchId) {
                applyProgressStateLocked(progressState.finishProfileInBatch(groupName, profileId))
            }
        }
    }

    private fun finishBatch(
        groupName: String,
        batchId: Long,
        targetIds: IntArray,
        targetTokens: LongArray
    ) {
        synchronized(ownershipLock) {
            for (i in targetIds.indices) {
                val profileId = targetIds[i]
                val token = targetTokens[i]
                val owner = profileOwners[profileId]
                if (owner != null && owner.token == token) {
                    profileOwners.remove(profileId)
                }
            }
            if (batches[groupName]?.batchId == batchId) {
                batches.remove(groupName)
                applyProgressStateLocked(progressState.clearBatch(groupName))
                if (groupName == V2rayTabOrderResolver.SINGLE_LINKS_TAB &&
                    activeSingleLinksBatchId == batchId
                ) {
                    activeSingleLinksBatchId = null
                    _singleLinksProgress.value = null
                }
            }
        }
    }

    private fun applyProgressStateLocked(nextState: V2rayPingProgressState) {
        if (nextState === progressState) return
        progressState = nextState
        _pingTabs.value = nextState.activeBatchGroups
        _pingingProfileIds.value = nextState.activeProfileIds
    }
}
