package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SingleLinksCleanupTest {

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

    private fun profile(
        id: Int,
        protocol: String = "v2rayNG",
        username: String = "",
        ping: Long = -1L,
        isActive: Boolean = false,
        serverAddress: String = "vless://uuid-$id@example.com:443#N$id"
    ): VpnProfile = VpnProfile(
        id = id,
        name = "Server $id",
        protocol = protocol,
        serverAddress = serverAddress,
        username = username,
        ping = ping,
        isActive = isActive
    )

    private class TransactionalFakeStore(initial: List<VpnProfile>) {
        private val lock = Any()
        private var rows = initial.associateBy { it.id }.toMutableMap()
        val recordedChunkSizes = mutableListOf<Int>()

        fun getAll(): List<VpnProfile> = synchronized(lock) { rows.values.sortedBy { it.id } }

        fun getById(id: Int): VpnProfile? = synchronized(lock) { rows[id] }

        fun mutateRow(id: Int, transform: (VpnProfile) -> VpnProfile) {
            synchronized(lock) {
                rows[id]?.let { rows[id] = transform(it) }
            }
        }

        fun insertRow(p: VpnProfile) {
            synchronized(lock) { rows[p.id] = p }
        }

        suspend fun runTransaction(
            candidateIds: List<Int>,
            protectedIds: Set<Int>,
            expectedDigests: Map<Int, String>,
            failOnChunkIndex: Int? = null
        ): Int {
            val backup = synchronized(lock) { LinkedHashMap(rows) }
            var chunkIndex = 0
            return try {
                SingleLinksCleanupPolicy.executeChunkedDeletion(
                    candidateIds = candidateIds,
                    protectedIds = protectedIds,
                    expectedConfigDigests = expectedDigests,
                    loadRowsByIds = { chunk ->
                        synchronized(lock) {
                            chunk.mapNotNull { id ->
                                rows[id]?.let {
                                    SingleLinksCleanupCandidateRow(
                                        id = it.id,
                                        protocol = it.protocol,
                                        username = it.username,
                                        serverAddress = it.serverAddress,
                                        ping = it.ping,
                                        isActive = it.isActive
                                    )
                                }
                            }
                        }
                    },
                    deleteChunkByIds = { eligibleChunk ->
                        val currentChunk = chunkIndex++
                        recordedChunkSizes.add(eligibleChunk.size)
                        if (failOnChunkIndex != null && currentChunk == failOnChunkIndex) {
                            throw IllegalStateException("Simulated SQLite error on chunk $currentChunk")
                        }
                        synchronized(lock) {
                            var deleted = 0
                            for (id in eligibleChunk) {
                                val r = rows[id] ?: continue
                                if (r.protocol == "v2rayNG" &&
                                    r.ping == -1L &&
                                    !r.isActive &&
                                    !V2rayPingTargetPolicy.isSubscriptionUsername(r.username)
                                ) {
                                    rows.remove(id)
                                    deleted++
                                }
                            }
                            deleted
                        }
                    }
                )
            } catch (e: Throwable) {
                synchronized(lock) { rows = backup }
                throw e
            }
        }
    }

    @Test
    fun eligibilityAndDisjointCountingProtectSelectionsSubscriptionsAndSpecialSentinels() {
        val profiles = listOf(
            profile(id = 1, ping = -1L), // eligible
            profile(id = 2, ping = -1L), // eligible
            profile(id = 3, ping = -1L, isActive = true), // protected (isActive row)
            profile(id = 4, ping = -1L), // protected via remembered last-server ID
            profile(id = 5, ping = -1L), // protected via pending restored ID
            profile(id = 6, ping = 120L), // successful
            profile(id = 7, ping = 0L),   // untested
            profile(id = 8, ping = -2L),  // unknown negative sentinel -> otherExcluded
            profile(id = 9, ping = Long.MIN_VALUE), // unknown negative -> otherExcluded
            profile(id = 10, ping = -1L), // actively measuring -> otherExcluded
            profile(id = 11, ping = -1L), // currently editing -> otherExcluded
            profile(id = 12, username = "sub:https://provider.test/sub", ping = -1L), // ignored (subscription)
            profile(id = 13, username = "  SUB:https://provider.test/sub", ping = -1L), // ignored (legacy caps + whitespace)
            profile(id = 14, username = "\t\nSub:https://provider.test/sub", ping = -1L), // ignored (tab/newline whitespace)
            profile(id = 15, protocol = "WireGuard", ping = -1L), // ignored (other protocol)
            profile(id = 16, protocol = "OpenConnect", ping = -1L) // ignored (other protocol)
        )

        val snapshot = SingleLinksCleanupPolicy.buildSnapshot(
            generation = 1L,
            profiles = profiles,
            protectedProfileIds = setOf(4, 5),
            activeMeasuringProfileIds = setOf(10),
            editingProfileIds = setOf(11)
        )

        assertEquals(listOf(1, 2), snapshot.candidateIds)
        val ds = snapshot.dialogState
        assertEquals(2, ds.eligibleCount)
        assertEquals(1, ds.successfulCount)
        assertEquals(1, ds.untestedCount)
        assertEquals(3, ds.protectedCount)
        assertEquals(4, ds.otherExcludedCount)
        assertFalse(ds.allMeasuredFailed)

        // Zero double-counting: disjoint counts sum strictly to total SingleLinks v2rayNG rows (11)
        val totalSingleLinks = ds.eligibleCount + ds.successfulCount + ds.untestedCount + ds.protectedCount + ds.otherExcludedCount
        assertEquals(11, totalSingleLinks)
    }

    @Test
    fun emptyAndAllFailedSnapshotsProduceAccurateWarningsAndFormatting() {
        val emptySnapshot = SingleLinksCleanupPolicy.buildSnapshot(
            generation = 1L,
            profiles = listOf(profile(1, ping = 100L), profile(2, ping = 0L)),
            protectedProfileIds = emptySet()
        )
        assertTrue(emptySnapshot.candidateIds.isEmpty())
        assertEquals(0, emptySnapshot.dialogState.eligibleCount)
        assertFalse(emptySnapshot.dialogState.allMeasuredFailed)
        assertEquals("No eligible failed configs to delete", SingleLinksCleanupPolicy.deletedToastMessage(0))

        val singleSnapshot = SingleLinksCleanupPolicy.buildSnapshot(
            generation = 2L,
            profiles = listOf(profile(1, ping = -1L), profile(2, ping = 0L)),
            protectedProfileIds = emptySet()
        )
        assertTrue(singleSnapshot.dialogState.allMeasuredFailed)
        assertEquals("Delete 1 config?", SingleLinksCleanupPolicy.dialogTitle(1))
        assertEquals("Delete 1", SingleLinksCleanupPolicy.confirmButtonLabel(1))
        assertEquals("Deleted 1 failed config", SingleLinksCleanupPolicy.deletedToastMessage(1))

        assertEquals("Delete 2,900 configs?", SingleLinksCleanupPolicy.dialogTitle(2_900))
        assertEquals("Delete 2,900", SingleLinksCleanupPolicy.confirmButtonLabel(2_900))
        assertEquals("Deleted 2,900 failed configs", SingleLinksCleanupPolicy.deletedToastMessage(2_900))
        assertEquals("Delete 10,000 configs?", SingleLinksCleanupPolicy.dialogTitle(10_000))
    }

    @Test
    fun editedOrRetestedOrNewlyFailedProfilesBetweenSnapshotAndExecutionAreHandledSafely() = runBlocking {
        val p1 = profile(1, ping = -1L, serverAddress = "vless://v1@host:443") // stays eligible
        val p2 = profile(2, ping = -1L, serverAddress = "vless://v2@host:443") // retested -> 95ms before commit
        val p3 = profile(3, ping = -1L, serverAddress = "vless://v3@host:443") // serverAddress edited while ping stayed -1
        val p4 = profile(4, ping = 150L, serverAddress = "vless://v4@host:443") // fails AFTER snapshot -> must NOT be added
        val store = TransactionalFakeStore(listOf(p1, p2, p3, p4))

        val snapshot = SingleLinksCleanupPolicy.buildSnapshot(
            generation = 10L,
            profiles = store.getAll(),
            protectedProfileIds = emptySet()
        )
        assertEquals(listOf(1, 2, 3), snapshot.candidateIds)

        // Mutate state while dialog is open
        store.mutateRow(2) { it.copy(ping = 95L) }
        store.mutateRow(3) { it.copy(serverAddress = "vless://v3-fixed@host:443") }
        store.mutateRow(4) { it.copy(ping = -1L) }

        val deleted = store.runTransaction(
            candidateIds = snapshot.candidateIds,
            protectedIds = emptySet(),
            expectedDigests = snapshot.candidateConfigDigests
        )

        assertEquals(1, deleted)
        assertNull(store.getById(1))
        assertNotNull(store.getById(2))
        assertNotNull(store.getById(3))
        assertNotNull(store.getById(4))
    }

    @Test
    fun chunkBoundariesProcessExact500RowStatementsAndDeduplicateIds() = runBlocking {
        for (count in listOf(0, 1, 500, 501, 2_900, 10_000)) {
            val profiles = List(count) { idx -> profile(id = idx + 1, ping = -1L) }
            val store = TransactionalFakeStore(profiles)
            val candidateIdsWithDuplicates = profiles.map { it.id } + profiles.take(10).map { it.id }
            val digests = profiles.associate { it.id to SingleLinksCleanupPolicy.configFingerprint(it.serverAddress) }

            val deleted = store.runTransaction(
                candidateIds = candidateIdsWithDuplicates,
                protectedIds = emptySet(),
                expectedDigests = digests
            )

            assertEquals(count, deleted)
            assertTrue(store.getAll().isEmpty())
            assertTrue(store.recordedChunkSizes.all { it in 1..500 })
            val expectedChunkCount = if (count == 0) 0 else (count + 499) / 500
            assertEquals("Chunk count mismatch for $count", expectedChunkCount, store.recordedChunkSizes.size)
        }
    }

    @Test
    fun synthetic3000ProfileScenarioRetains100SuccessfulAndDeletes2900FailedIn6Chunks() = runBlocking {
        val profiles = buildList(3_000) {
            for (i in 1..100) add(profile(id = i, ping = 40L + i))
            for (i in 101..3_000) add(profile(id = i, ping = -1L))
        }
        val store = TransactionalFakeStore(profiles)
        val snapshot = SingleLinksCleanupPolicy.buildSnapshot(
            generation = 1L,
            profiles = store.getAll(),
            protectedProfileIds = emptySet()
        )

        assertEquals(2_900, snapshot.dialogState.eligibleCount)
        assertEquals(100, snapshot.dialogState.successfulCount)
        assertEquals(0, snapshot.dialogState.untestedCount)
        assertFalse(snapshot.dialogState.allMeasuredFailed)

        val deleted = store.runTransaction(
            candidateIds = snapshot.candidateIds,
            protectedIds = emptySet(),
            expectedDigests = snapshot.candidateConfigDigests
        )

        assertEquals(2_900, deleted)
        assertEquals(listOf(500, 500, 500, 500, 500, 400), store.recordedChunkSizes)
        val remaining = store.getAll()
        assertEquals(100, remaining.size)
        assertTrue(remaining.all { it.id in 1..100 && it.ping > 0L })
    }

    @Test
    fun partialTransactionFailureRollsBackAllDeletedChunksAtomically() = runBlocking {
        val profiles = List(1_200) { idx -> profile(id = idx + 1, ping = -1L) }
        val store = TransactionalFakeStore(profiles)
        val snapshot = SingleLinksCleanupPolicy.buildSnapshot(
            generation = 1L,
            profiles = store.getAll(),
            protectedProfileIds = emptySet()
        )

        var threw = false
        try {
            store.runTransaction(
                candidateIds = snapshot.candidateIds,
                protectedIds = emptySet(),
                expectedDigests = snapshot.candidateConfigDigests,
                failOnChunkIndex = 1 // fail inside second chunk after first 500 deleted
            )
        } catch (_: IllegalStateException) {
            threw = true
        }

        assertTrue(threw)
        assertEquals("Partial failure must roll back chunk 0 completely", 1_200, store.getAll().size)
    }

    @Test
    fun coordinatorMutualExclusionPreventsOverlappingCleanupPingsAndEdits() = runBlocking {
        val storeMap = HashMap<Int, Long>()
        val enteredCleanup = CompletableDeferred<Unit>()
        val releaseCleanup = CompletableDeferred<Unit>()
        val measureCount = AtomicInteger(0)

        val coordinator = V2rayPingCoordinator(
            scope = scope,
            ioDispatcher = executor.asCoroutineDispatcher(),
            concurrencyLimit = 5,
            ensureRuntimeReady = {},
            measureDelay = { p ->
                measureCount.incrementAndGet()
                70L + p.id
            },
            persistPing = { p, ping -> storeMap[p.id] = ping }
        )

        val singleLinksIds = setOf(1, 2)
        val cleanupJob = scope.launch {
            val result = coordinator.runExclusiveSingleLinksCleanup(singleLinksIds) {
                enteredCleanup.complete(Unit)
                releaseCleanup.await()
                42
            }
            assertEquals(42, result)
        }
        withTimeout(5_000) { enteredCleanup.await() }
        assertTrue(coordinator.isSingleLinksCleanupInProgress())

        // Conflicting SingleLinks batch, single ping, and SingleLinks edit are rejected during cleanup
        assertNull(coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, listOf(profile(1))))
        val rejectedSingle = coordinator.startSingle(profile(1))
        withTimeout(5_000) { rejectedSingle.join() }

        val p1 = profile(1, serverAddress = "vless://old@host:443")
        val editResult = coordinator.updateV2rayProfile(
            editedProfile = p1.copy(serverAddress = "vless://new@host:443"),
            expectedServerAddress = p1.serverAddress,
            loadCurrent = { p1 },
            updateNameOnly = { _, _, _, _ -> 1 },
            updateConfigAndResetPing = { _, _, _, _, _ -> 1 }
        )
        assertEquals(0, editResult)
        assertEquals(0, measureCount.get())

        // Unrelated subscription batch can still run independently
        val subProfile = profile(99, username = "sub:https://sub.test", ping = 0L)
        withTimeout(5_000) { coordinator.startBatch("sub:https://sub.test", listOf(subProfile))!!.join() }
        assertEquals(169L, storeMap[99])

        releaseCleanup.complete(Unit)
        withTimeout(5_000) { cleanupJob.join() }
        assertFalse(coordinator.isSingleLinksCleanupInProgress())

        // Cleanup cannot start while a SingleLinks batch is running
        val batchBlocked = CountDownLatch(1)
        val releaseBatch = CountDownLatch(1)
        val busyCoordinator = V2rayPingCoordinator(
            scope = scope,
            ioDispatcher = executor.asCoroutineDispatcher(),
            concurrencyLimit = 5,
            ensureRuntimeReady = {},
            measureDelay = {
                batchBlocked.countDown()
                releaseBatch.await(5, TimeUnit.SECONDS)
                50L
            },
            persistPing = { _, _ -> }
        )
        val activeBatch = busyCoordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, listOf(profile(1)))!!
        assertTrue(batchBlocked.await(5, TimeUnit.SECONDS))
        assertNull(busyCoordinator.runExclusiveSingleLinksCleanup(setOf(1)) { 1 })
        releaseBatch.countDown()
        withTimeout(5_000) { activeBatch.join() }
    }

    @Test
    fun synthetic10000ProfileMixedScenarioDeletes9500In20ChunksAndPreservesRest() = runBlocking {
        // 400 positive + 9500 failed (-1L) + 98 untested (0L) + 1 protected (-1L active) + 1 unknown (-2L)
        val profiles = buildList(10_000) {
            for (i in 1..400) add(profile(id = i, ping = 30L + (i % 100)))
            for (i in 401..9_900) add(profile(id = i, ping = -1L))
            for (i in 9_901..9_998) add(profile(id = i, ping = 0L))
            add(profile(id = 9_999, ping = -1L, isActive = true))
            add(profile(id = 10_000, ping = -2L))
        }
        val store = TransactionalFakeStore(profiles)
        val snapshot = SingleLinksCleanupPolicy.buildSnapshot(
            generation = 1L,
            profiles = store.getAll(),
            protectedProfileIds = emptySet()
        )

        assertEquals(9_500, snapshot.dialogState.eligibleCount)
        assertEquals(400, snapshot.dialogState.successfulCount)
        assertEquals(98, snapshot.dialogState.untestedCount)
        assertEquals(1, snapshot.dialogState.protectedCount)
        assertEquals(1, snapshot.dialogState.otherExcludedCount)
        assertFalse(snapshot.dialogState.allMeasuredFailed)

        val deleted = store.runTransaction(
            candidateIds = snapshot.candidateIds,
            protectedIds = emptySet(),
            expectedDigests = snapshot.candidateConfigDigests
        )

        assertEquals(9_500, deleted)
        assertEquals(19, store.recordedChunkSizes.size)
        assertTrue(store.recordedChunkSizes.all { it == 500 })
        assertEquals(500, store.getAll().size)
        assertNotNull(store.getById(9_999))
        assertNotNull(store.getById(10_000))
    }

    @Test
    fun dialogStateHoldsNoPayloadsAndRevalidatesProtectedIdsAtExecution() = runBlocking {
        val secretAddress = "vless://secret-uuid-token@private.host:443#Private"
        val p1 = profile(1, ping = -1L, serverAddress = secretAddress)
        val p2 = profile(2, ping = -1L, serverAddress = "vless://u2@host:443")
        val store = TransactionalFakeStore(listOf(p1, p2))

        val snapshot = SingleLinksCleanupPolicy.buildSnapshot(
            generation = 42L,
            profiles = store.getAll(),
            protectedProfileIds = emptySet()
        )

        // Dialog state contains counts only (no raw address or private payload strings)
        assertFalse(snapshot.dialogState.toString().contains("secret-uuid-token"))
        assertFalse(snapshot.candidateConfigDigests[1] == secretAddress)
        assertEquals(listOf(1, 2), snapshot.candidateIds)

        // Simulate user selecting profile 1 after confirmation dialog opened, before confirm executes
        val deleted = store.runTransaction(
            candidateIds = snapshot.candidateIds,
            protectedIds = setOf(1),
            expectedDigests = snapshot.candidateConfigDigests
        )

        assertEquals(1, deleted)
        assertNotNull(store.getById(1))
        assertNull(store.getById(2))
    }
}
