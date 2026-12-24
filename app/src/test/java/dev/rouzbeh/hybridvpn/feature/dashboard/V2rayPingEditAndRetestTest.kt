package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class V2rayPingEditAndRetestTest {

    private lateinit var executor: ExecutorService
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        executor = Executors.newCachedThreadPool()
        scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
    }

    @After
    fun tearDown() {
        scope.cancel()
        executor.shutdownNow()
    }

    /**
     * In-memory store faithfully mirroring the conditional SQL WHERE predicates
     * in VpnProfileDao for JVM regression tests.
     */
    private class FakeVpnProfileStore(initial: List<VpnProfile>) {
        private val lock = Any()
        private val rows = LinkedHashMap<Int, VpnProfile>(initial.size)
        val actualDbWrites = AtomicInteger(0)
        val skippedNoOpWrites = AtomicInteger(0)

        init {
            for (p in initial) {
                rows[p.id] = p
            }
        }

        fun getById(id: Int): VpnProfile? = synchronized(lock) { rows[id] }

        fun snapshotAll(): List<VpnProfile> = synchronized(lock) { rows.values.toList() }

        fun updatePingIfConfigMatchesAndChanged(
            id: Int,
            expectedProtocol: String,
            expectedServerAddress: String,
            ping: Long
        ): Int {
            synchronized(lock) {
                val existing = rows[id] ?: return 0
                if (existing.protocol != expectedProtocol ||
                    existing.serverAddress != expectedServerAddress ||
                    existing.ping == ping
                ) {
                    skippedNoOpWrites.incrementAndGet()
                    return 0
                }
                rows[id] = existing.copy(ping = ping)
                actualDbWrites.incrementAndGet()
                return 1
            }
        }

        fun updateV2rayProfileName(
            id: Int,
            name: String,
            expectedUsername: String,
            expectedServerAddress: String
        ): Int {
            synchronized(lock) {
                val existing = rows[id] ?: return 0
                if (existing.protocol != "v2rayNG" ||
                    existing.username != expectedUsername ||
                    existing.serverAddress != expectedServerAddress
                ) {
                    return 0
                }
                rows[id] = existing.copy(name = name)
                actualDbWrites.incrementAndGet()
                return 1
            }
        }

        fun updateV2rayProfileConfigAndResetPing(
            id: Int,
            name: String,
            newServerAddress: String,
            expectedUsername: String,
            expectedServerAddress: String
        ): Int {
            synchronized(lock) {
                val existing = rows[id] ?: return 0
                if (existing.protocol != "v2rayNG" ||
                    existing.username != expectedUsername ||
                    existing.serverAddress != expectedServerAddress
                ) {
                    return 0
                }
                rows[id] = existing.copy(
                    name = name,
                    serverAddress = newServerAddress,
                    ping = 0L
                )
                actualDbWrites.incrementAndGet()
                return 1
            }
        }
    }

    private fun sampleProfile(
        id: Int,
        name: String = "Node $id",
        protocol: String = "v2rayNG",
        serverAddress: String = "vless://uuid-$id@example.com:443#Node$id",
        username: String = "",
        ping: Long = 0L,
        isActive: Boolean = false,
        countryCode: String = "de",
        subName: String = "",
        mAllowedAppsVpn: String? = "dev.allowed.app"
    ): VpnProfile = VpnProfile(
        id = id,
        name = name,
        protocol = protocol,
        serverAddress = serverAddress,
        username = username,
        ping = ping,
        isActive = isActive,
        countryCode = countryCode,
        subName = subName,
        mAllowedAppsVpn = mAllowedAppsVpn,
        mAllowedAppsVpnAreDisallowed = true
    )

    private fun newCoordinator(
        store: FakeVpnProfileStore,
        concurrencyLimit: Int = 5,
        measureDelay: suspend (VpnProfile) -> Long,
        persistHook: suspend (VpnProfile, Long) -> Unit = { profile, ping ->
            store.updatePingIfConfigMatchesAndChanged(
                id = profile.id,
                expectedProtocol = profile.protocol,
                expectedServerAddress = profile.serverAddress,
                ping = ping
            )
        }
    ): V2rayPingCoordinator = V2rayPingCoordinator(
        scope = scope,
        ioDispatcher = executor.asCoroutineDispatcher(),
        concurrencyLimit = concurrencyLimit,
        ensureRuntimeReady = {},
        measureDelay = measureDelay,
        persistPing = persistHook
    )

    private suspend fun performEdit(
        coordinator: V2rayPingCoordinator,
        store: FakeVpnProfileStore,
        editedProfile: VpnProfile,
        expectedServerAddress: String?
    ): Int = coordinator.updateV2rayProfile(
        editedProfile = editedProfile,
        expectedServerAddress = expectedServerAddress,
        loadCurrent = { store.getById(it) },
        updateNameOnly = { id, name, user, addr ->
            store.updateV2rayProfileName(id, name, user, addr)
        },
        updateConfigAndResetPing = { id, name, newAddr, user, expectedAddr ->
            store.updateV2rayProfileConfigAndResetPing(id, name, newAddr, user, expectedAddr)
        }
    )

    @Test
    fun cosmeticRenamePreservesNewerCommittedLatencyAndUnrelatedFields() = runBlocking {
        val openSnapshot = sampleProfile(
            id = 1,
            name = "Old Name",
            ping = -1L,
            isActive = true,
            countryCode = "nl",
            subName = "CustomGroup",
            mAllowedAppsVpn = "org.app.one"
        )
        val store = FakeVpnProfileStore(listOf(openSnapshot))
        val coordinator = newCoordinator(store, measureDelay = { 92L })

        // Background single ping succeeds while edit dialog is open
        withTimeout(5_000) { coordinator.startSingle(openSnapshot).join() }
        assertEquals(92L, store.getById(1)?.ping)

        // User submits a stale UI snapshot changing only the name
        val rowsUpdated = performEdit(
            coordinator = coordinator,
            store = store,
            editedProfile = openSnapshot.copy(name = "Renamed Node", isActive = false, ping = -1L),
            expectedServerAddress = openSnapshot.serverAddress
        )

        assertEquals(1, rowsUpdated)
        val saved = store.getById(1)!!
        assertEquals("Renamed Node", saved.name)
        assertEquals(92L, saved.ping)
        assertTrue(saved.isActive)
        assertEquals("nl", saved.countryCode)
        assertEquals("CustomGroup", saved.subName)
        assertEquals("org.app.one", saved.mAllowedAppsVpn)
        assertTrue(saved.mAllowedAppsVpnAreDisallowed)
    }

    @Test
    fun materialConfigChangeResetsPositiveAndFailedLatenciesToZero() = runBlocking {
        val positiveProfile = sampleProfile(id = 1, serverAddress = "vless://old1@host:443", ping = 127L, isActive = true)
        val failedProfile = sampleProfile(id = 2, serverAddress = "vless://old2@host:443", ping = -1L)
        val store = FakeVpnProfileStore(listOf(positiveProfile, failedProfile))
        val coordinator = newCoordinator(store, measureDelay = { 50L })

        assertEquals(
            1,
            performEdit(
                coordinator = coordinator,
                store = store,
                editedProfile = positiveProfile.copy(serverAddress = "vless://new1@host:443"),
                expectedServerAddress = positiveProfile.serverAddress
            )
        )
        assertEquals(
            1,
            performEdit(
                coordinator = coordinator,
                store = store,
                editedProfile = failedProfile.copy(serverAddress = "vless://new2@host:443"),
                expectedServerAddress = failedProfile.serverAddress
            )
        )

        val saved1 = store.getById(1)!!
        val saved2 = store.getById(2)!!
        assertEquals(0L, saved1.ping)
        assertTrue(saved1.isActive)
        assertEquals("vless://new1@host:443", saved1.serverAddress)
        assertEquals(0L, saved2.ping)
        assertEquals("Test", V2rayPingPillStateResolver.resolve(saved2.ping, isMeasuring = false).label)
    }

    @Test
    fun staleEditSnapshotAndMissingProfileAreRejectedSafely() = runBlocking {
        val original = sampleProfile(id = 1, name = "A", serverAddress = "vless://v1@host:443", ping = 70L)
        val store = FakeVpnProfileStore(listOf(original))
        val coordinator = newCoordinator(store, measureDelay = { 50L })

        // First edit updates serverAddress to v2
        assertEquals(
            1,
            performEdit(
                coordinator,
                store,
                original.copy(serverAddress = "vless://v2@host:443"),
                expectedServerAddress = "vless://v1@host:443"
            )
        )

        // Older snapshot still expecting v1 must be rejected and must not overwrite v2
        assertEquals(
            0,
            performEdit(
                coordinator,
                store,
                original.copy(name = "Stale", serverAddress = "vless://v1@host:443"),
                expectedServerAddress = "vless://v1@host:443"
            )
        )
        assertEquals("vless://v2@host:443", store.getById(1)?.serverAddress)

        // Non-existent target is rejected cleanly
        assertEquals(
            0,
            performEdit(
                coordinator,
                store,
                sampleProfile(id = 999, serverAddress = "vless://x@host:443"),
                expectedServerAddress = null
            )
        )
    }

    @Test
    fun editedQueuedBatchTargetSkipsObsoleteMeasurementWhileUnrelatedProfilesFinish() = runBlocking {
        val p1 = sampleProfile(id = 1, serverAddress = "vless://host1:443", ping = 50L)
        val p2 = sampleProfile(id = 2, serverAddress = "vless://host2:443", ping = 60L)
        val p3 = sampleProfile(id = 3, serverAddress = "vless://host3:443", ping = 70L)
        val store = FakeVpnProfileStore(listOf(p1, p2, p3))

        val firstStartedId = CompletableDeferred<Int>()
        val releaseFirst = CountDownLatch(1)
        val measuredByAddress = Collections.synchronizedList(mutableListOf<String>())

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 1,
            measureDelay = { profile ->
                measuredByAddress.add(profile.serverAddress)
                if (firstStartedId.complete(profile.id)) {
                    releaseFirst.await(5, TimeUnit.SECONDS)
                }
                110L + profile.id
            }
        )

        val batchJob = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, listOf(p1, p2, p3))!!
        val activeId = withTimeout(5_000) { firstStartedId.await() }
        val targetToEdit = when (activeId) {
            1 -> p2
            2 -> p3
            else -> p1
        }

        // Materially edit one queued target while batch is held on activeId
        val updatedRows = performEdit(
            coordinator = coordinator,
            store = store,
            editedProfile = targetToEdit.copy(serverAddress = "vless://updated-${targetToEdit.id}:443"),
            expectedServerAddress = targetToEdit.serverAddress
        )
        assertEquals(1, updatedRows)
        assertEquals(0L, store.getById(targetToEdit.id)?.ping)

        releaseFirst.countDown()
        withTimeout(10_000) { batchJob.join() }

        // Edited target's old serverAddress must NEVER have been measured after edit invalidation;
        // if targetToEdit wasn't the one currently held, it was skipped in queue.
        assertFalse(targetToEdit.serverAddress in measuredByAddress)
        assertEquals(0L, store.getById(targetToEdit.id)?.ping)

        // All other profiles in the batch completed normally
        for (id in listOf(1, 2, 3)) {
            if (id != targetToEdit.id) {
                assertEquals(110L + id, store.getById(id)?.ping)
            }
        }
        assertEquals(0, coordinator.activeProfileOwnerCount())
        assertEquals(0, coordinator.activeBatchWorkerCount())
    }

    @Test
    fun lateNativeResultAfterMaterialEditCannotPublish() = runBlocking {
        val profile = sampleProfile(id = 1, serverAddress = "vless://old@host:443", ping = -1L)
        val store = FakeVpnProfileStore(listOf(profile))
        val enteredNative = CountDownLatch(1)
        val releaseNative = CountDownLatch(1)
        val writesBeforeEdit = store.actualDbWrites.get()

        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                enteredNative.countDown()
                releaseNative.await(5, TimeUnit.SECONDS)
                85L
            }
        )

        val job = coordinator.startSingle(profile)
        assertTrue(enteredNative.await(5, TimeUnit.SECONDS))

        assertEquals(
            1,
            performEdit(
                coordinator = coordinator,
                store = store,
                editedProfile = profile.copy(serverAddress = "vless://new@host:443"),
                expectedServerAddress = profile.serverAddress
            )
        )
        assertEquals(0L, store.getById(1)?.ping)

        // Old native probe returns 85ms late; coordinator ownership AND SQL predicate reject it
        releaseNative.countDown()
        withTimeout(5_000) { job.join() }

        assertEquals(0L, store.getById(1)?.ping)
        assertEquals("vless://new@host:443", store.getById(1)?.serverAddress)
        // Only the edit write happened (writesBeforeEdit + 1)
        assertEquals(writesBeforeEdit + 1, store.actualDbWrites.get())
    }

    @Test
    fun suspendedPersistOverlappingMaterialEditCompletesBeforeReset() = runBlocking {
        val profile = sampleProfile(id = 1, serverAddress = "vless://old@host:443", ping = 0L)
        val store = FakeVpnProfileStore(listOf(profile))
        val enteredPersist = CompletableDeferred<Unit>()
        val allowPersistFinish = CompletableDeferred<Unit>()

        val coordinator = newCoordinator(
            store = store,
            measureDelay = { 99L },
            persistHook = { p, ping ->
                withContext(NonCancellable) {
                    enteredPersist.complete(Unit)
                    allowPersistFinish.await()
                    store.updatePingIfConfigMatchesAndChanged(p.id, p.protocol, p.serverAddress, ping)
                }
            }
        )

        val pingJob = coordinator.startSingle(profile)
        withTimeout(5_000) { enteredPersist.await() }

        val editDone = AtomicBoolean(false)
        val editJob = scope.launch {
            val updated = performEdit(
                coordinator = coordinator,
                store = store,
                editedProfile = profile.copy(serverAddress = "vless://edited@host:443"),
                expectedServerAddress = profile.serverAddress
            )
            assertEquals(1, updated)
            editDone.set(true)
        }

        // Launch another coroutine or wait slightly? No sleep: finish old persist only after giving editJob slot contention
        // Since editJob acquires slot.mutex only after enteredPersist, releasing allowPersistFinish lets both serialize cleanly.
        allowPersistFinish.complete(Unit)
        withTimeout(5_000) {
            pingJob.join()
            editJob.join()
        }

        assertTrue(editDone.get())
        assertEquals("vless://edited@host:443", store.getById(1)?.serverAddress)
        assertEquals(0L, store.getById(1)?.ping)
    }

    @Test
    fun staleSnapshotCallingStartSingleDuringActiveMaterialEditCannotMeasureOldConfig() = runBlocking {
        val profile = sampleProfile(id = 1, serverAddress = "vless://old@host:443", ping = -1L)
        val store = FakeVpnProfileStore(listOf(profile))
        val enteredEdit = CompletableDeferred<Unit>()
        val allowEditFinish = CompletableDeferred<Unit>()
        val measureCount = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                measureCount.incrementAndGet()
                55L
            }
        )

        val editJob = scope.launch {
            coordinator.updateV2rayProfile(
                editedProfile = profile.copy(serverAddress = "vless://new@host:443"),
                expectedServerAddress = profile.serverAddress,
                loadCurrent = { store.getById(it) },
                updateNameOnly = { id, name, u, a -> store.updateV2rayProfileName(id, name, u, a) },
                updateConfigAndResetPing = { id, name, newAddr, u, oldAddr ->
                    enteredEdit.complete(Unit)
                    allowEditFinish.await()
                    store.updateV2rayProfileConfigAndResetPing(id, name, newAddr, u, oldAddr)
                }
            )
        }
        withTimeout(5_000) { enteredEdit.await() }

        // While material edit holds editingProfileIds, stale snapshot calling startSingle is ignored
        val stalePingJob = coordinator.startSingle(profile)
        withTimeout(5_000) { stalePingJob.join() }

        allowEditFinish.complete(Unit)
        withTimeout(5_000) { editJob.join() }

        assertEquals(0, measureCount.get())
        assertEquals(0L, store.getById(1)?.ping)
    }

    @Test
    fun failedOnlyEligibilityStrictlyFiltersSingleLinksNegativeOneAndExcludesOthers() {
        val profiles = listOf(
            sampleProfile(id = 1, ping = -1L), // eligible
            sampleProfile(id = 2, ping = 0L),  // untested excluded
            sampleProfile(id = 3, ping = 120L), // positive excluded
            sampleProfile(id = 4, ping = -2L), // unknown negative excluded
            sampleProfile(id = 5, ping = Long.MIN_VALUE), // unknown negative excluded
            sampleProfile(id = 6, username = "sub:https://a", ping = -1L), // subscription excluded
            sampleProfile(id = 7, username = "  SUB:https://b", ping = -1L), // uppercase/whitespace sub excluded
            sampleProfile(id = 8, username = "Sub:mixed", ping = -1L), // mixed-case sub excluded
            sampleProfile(id = 9, protocol = "WireGuard", ping = -1L), // WireGuard excluded
            sampleProfile(id = 10, protocol = "OpenConnect", ping = -1L), // OpenConnect excluded
            sampleProfile(id = 11, ping = -1L) // active ID excluded below
        )

        val selected = V2rayPingTargetPolicy.selectBatchTargets(
            profiles = profiles,
            groupName = V2rayTabOrderResolver.SINGLE_LINKS_TAB,
            scope = V2rayPingScope.FAILED_ONLY,
            activeProfileIds = setOf(11)
        )
        assertEquals(listOf(1), selected.map { it.id })

        // Subscription tabs must always return empty for FAILED_ONLY
        val subSelected = V2rayPingTargetPolicy.selectBatchTargets(
            profiles = profiles,
            groupName = "sub:https://a",
            scope = V2rayPingScope.FAILED_ONLY
        )
        assertTrue(subSelected.isEmpty())
    }

    @Test
    fun failedOnlyBatchTracksProgressSupportsStopAndPreventsOverlapWithAllBatch() = runBlocking {
        val p1 = sampleProfile(id = 1, ping = -1L)
        val p2 = sampleProfile(id = 2, ping = 140L)
        val p3 = sampleProfile(id = 3, ping = -1L)
        val store = FakeVpnProfileStore(listOf(p1, p2, p3))
        val started = CountDownLatch(2)
        val release = CountDownLatch(1)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 5,
            measureDelay = { profile ->
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                if (profile.id == 1) 48L else -1L
            }
        )

        val targets = V2rayPingTargetPolicy.selectBatchTargets(
            store.snapshotAll(),
            V2rayTabOrderResolver.SINGLE_LINKS_TAB,
            V2rayPingScope.FAILED_ONLY
        )
        assertEquals(listOf(1, 3), targets.map { it.id })

        val failedBatch = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, targets)
        assertNotNull(failedBatch)
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertTrue(coordinator.isBatchActive(V2rayTabOrderResolver.SINGLE_LINKS_TAB))
        // Attempting overlapping ALL batch while FAILED_ONLY is active is rejected
        assertNull(coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, store.snapshotAll()))

        // Stop preserves untouched values for unfinished profiles
        assertTrue(coordinator.stopBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB))
        release.countDown()
        withTimeout(5_000) { failedBatch!!.join() }

        assertEquals(-1L, store.getById(1)?.ping)
        assertEquals(140L, store.getById(2)?.ping)
        assertEquals(-1L, store.getById(3)?.ping)
    }

    @Test
    fun unchangedResultsSkipRedundantDbWritesWhileExecutingEveryAttempt() = runBlocking {
        val pFailed = sampleProfile(id = 1, ping = -1L)
        val pSuccess = sampleProfile(id = 2, ping = 80L)
        val store = FakeVpnProfileStore(listOf(pFailed, pSuccess))
        val measureCount = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = { profile ->
                measureCount.incrementAndGet()
                if (profile.id == 1) -1L else 80L
            }
        )

        withTimeout(5_000) {
            coordinator.startSingle(pFailed).join()
            coordinator.startSingle(pSuccess).join()
            coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, listOf(pFailed, pSuccess))!!.join()
        }

        // All 4 measurements genuinely executed (2 singles + 2 batch targets)
        assertEquals(4, measureCount.get())
        // Zero DB mutations because values already matched database
        assertEquals(0, store.actualDbWrites.get())
        assertEquals(4, store.skippedNoOpWrites.get())
        assertEquals(-1L, store.getById(1)?.ping)
        assertEquals(80L, store.getById(2)?.ping)
    }

    @Test
    fun synthetic3000ProfileMixedScenarioRetestsOnly1200FailedWith5WorkersAndSkipsUnchangedWrites() = runBlocking {
        // 1000 positive + 1200 failed (-1L) + 500 untested (0L) + 100 unknown negative (-2L) + 200 sub (-1L)
        val initial = buildList(3_000) {
            var nextId = 1
            repeat(1_000) {
                add(sampleProfile(id = nextId, ping = 50L + (nextId % 150)))
                nextId++
            }
            repeat(1_200) {
                add(sampleProfile(id = nextId, ping = -1L))
                nextId++
            }
            repeat(500) {
                add(sampleProfile(id = nextId, ping = 0L))
                nextId++
            }
            repeat(100) {
                add(sampleProfile(id = nextId, ping = -2L))
                nextId++
            }
            repeat(200) {
                add(sampleProfile(id = nextId, username = "sub:https://provider.example/sub", ping = -1L))
                nextId++
            }
        }
        assertEquals(3_000, initial.size)

        val store = FakeVpnProfileStore(initial)
        val targets = V2rayPingTargetPolicy.selectBatchTargets(
            profiles = store.snapshotAll(),
            groupName = V2rayTabOrderResolver.SINGLE_LINKS_TAB,
            scope = V2rayPingScope.FAILED_ONLY
        )
        assertEquals(1_200, targets.size)

        val measuredIds = ConcurrentHashMap.newKeySet<Int>()
        val peakActiveIds = AtomicInteger(0)
        // Make first 400 of the 1,200 eligible failed profiles succeed (change -1L -> 75L)
        // and remaining 800 stay -1L (unchanged -> skipped DB writes).
        val changedIds = targets.take(400).map { it.id }.toHashSet()

        lateinit var coordinator: V2rayPingCoordinator
        coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 5,
            measureDelay = { profile ->
                measuredIds.add(profile.id)
                val activeCount = coordinator.pingingProfileIds.value.size
                while (true) {
                    val prev = peakActiveIds.get()
                    if (activeCount <= prev || peakActiveIds.compareAndSet(prev, activeCount)) break
                }
                if (profile.id in changedIds) 75L else -1L
            }
        )

        val lastCompleted = AtomicInteger(0)
        val collector = scope.launch {
            coordinator.singleLinksProgress.collect { progress ->
                if (progress != null) {
                    assertTrue(progress.completed >= lastCompleted.get())
                    assertTrue(progress.completed <= 1_200)
                    lastCompleted.set(progress.completed)
                }
            }
        }

        withTimeout(20_000) {
            coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, targets)!!.join()
        }
        collector.cancel()

        assertEquals(5, coordinator.totalBatchWorkersLaunched())
        assertTrue(peakActiveIds.get() in 1..5)
        assertEquals(1_200, measuredIds.size)
        assertEquals(400, store.actualDbWrites.get())
        assertEquals(800, store.skippedNoOpWrites.get())

        // Verify non-eligible profiles stayed untouched and changed IDs became 75L
        val finalRows = store.snapshotAll()
        assertEquals(400, finalRows.subList(1_000, 2_200).count { it.ping == 75L })
        assertEquals(800, finalRows.subList(1_000, 2_200).count { it.ping == -1L })
        for (p in finalRows.subList(0, 1_000)) {
            assertEquals(50L + (p.id % 150), p.ping)
        }
        for (p in finalRows.subList(2_200, 2_700)) {
            assertEquals(0L, p.ping)
        }
        for (p in finalRows.subList(2_700, 2_800)) {
            assertEquals(-2L, p.ping)
        }
        for (p in finalRows.subList(2_800, 3_000)) {
            assertEquals(-1L, p.ping)
        }
        assertEquals(0, coordinator.activeProfileOwnerCount())
        assertEquals(0, coordinator.activeBatchEntryCount())
        assertEquals(0, coordinator.activeBatchWorkerCount())
        assertEquals(0, coordinator.activePublishSlotCount())
    }
}
