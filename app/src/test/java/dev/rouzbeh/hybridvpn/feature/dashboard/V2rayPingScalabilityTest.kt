package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class V2rayPingScalabilityTest {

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

    private fun testProfiles(count: Int, username: String = ""): List<VpnProfile> =
        List(count) { idx ->
            val id = idx + 1
            VpnProfile(
                id = id,
                name = "Node $id",
                protocol = "v2rayNG",
                serverAddress = "198.51.100.${(id % 250) + 1}",
                username = username,
                ping = 0L
            )
        }

    private fun newCoordinator(
        store: ConcurrentHashMap<Int, Long>,
        concurrencyLimit: Int = 5,
        ensureRuntimeReady: suspend () -> Unit = {},
        measureDelay: suspend (VpnProfile) -> Long,
        persistPing: suspend (Int, Long) -> Unit = { id, ping -> store[id] = ping }
    ): V2rayPingCoordinator = V2rayPingCoordinator(
        scope = scope,
        ioDispatcher = executor.asCoroutineDispatcher(),
        concurrencyLimit = concurrencyLimit,
        ensureRuntimeReady = ensureRuntimeReady,
        measureDelay = measureDelay,
        persistPing = { profile, ping -> persistPing(profile.id, ping) }
    )

    private fun recordMax(maxHolder: AtomicInteger, candidate: Int) {
        while (true) {
            val prev = maxHolder.get()
            if (candidate <= prev || maxHolder.compareAndSet(prev, candidate)) break
        }
    }

    @Test
    fun emptyBatchCreatesNoWorkersOrMeasurements() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val measureCount = AtomicInteger(0)
        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                measureCount.incrementAndGet()
                10L
            }
        )

        val job = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, emptyList())
        assertNull(job)
        assertEquals(0, coordinator.totalBatchWorkersLaunched())
        assertEquals(0, coordinator.activeBatchWorkerCount())
        assertEquals(0, measureCount.get())
        assertTrue(coordinator.pingTabs.value.isEmpty())
        assertNull(coordinator.singleLinksProgress.value)
    }

    @Test
    fun oneTargetCreatesOnlyOneWorker() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val coordinator = newCoordinator(store = store, measureDelay = { 42L })

        withTimeout(5_000) {
            coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, testProfiles(1))!!.join()
        }

        assertEquals(1, coordinator.totalBatchWorkersLaunched())
        assertEquals(0, coordinator.activeBatchWorkerCount())
        assertEquals(42L, store[1])
    }

    @Test
    fun threeTargetsCreateAtMostThreeWorkersAndRunConcurrently() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val barrier = CyclicBarrier(3)
        val current = AtomicInteger(0)
        val peak = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = { profile ->
                val inFlight = current.incrementAndGet()
                recordMax(peak, inFlight)
                try {
                    barrier.await(5, TimeUnit.SECONDS)
                    50L + profile.id
                } finally {
                    current.decrementAndGet()
                }
            }
        )

        withTimeout(5_000) {
            coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, testProfiles(3))!!.join()
        }

        assertEquals(3, coordinator.totalBatchWorkersLaunched())
        assertEquals(3, peak.get())
        assertEquals(3, store.size)
    }

    @Test
    fun fiveTargetsCanExecuteAllFiveWorkersConcurrently() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val barrier = CyclicBarrier(5)
        val current = AtomicInteger(0)
        val peak = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = { profile ->
                val inFlight = current.incrementAndGet()
                recordMax(peak, inFlight)
                try {
                    barrier.await(5, TimeUnit.SECONDS)
                    20L + profile.id
                } finally {
                    current.decrementAndGet()
                }
            }
        )

        withTimeout(5_000) {
            coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, testProfiles(5))!!.join()
        }

        assertEquals(5, coordinator.totalBatchWorkersLaunched())
        assertEquals(5, peak.get())
        assertEquals(5, store.size)
    }

    @Test
    fun largeBatchesBoundWorkersToFiveAndCompleteEveryTargetExactlyOnce() = runBlocking {
        for (size in listOf(100, 1_000, 3_000, 10_000)) {
            val store = ConcurrentHashMap<Int, Long>(size)
            val measuredCounts = ConcurrentHashMap<Int, AtomicInteger>(size)
            val persistCount = AtomicInteger(0)
            val inFlight = AtomicInteger(0)
            val peakInFlight = AtomicInteger(0)
            val maxActiveIds = AtomicInteger(0)
            val completedSnapshots = Collections.synchronizedList(mutableListOf<Int>())

            lateinit var coordinator: V2rayPingCoordinator
            coordinator = newCoordinator(
                store = store,
                measureDelay = { profile ->
                    val currentInFlight = inFlight.incrementAndGet()
                    recordMax(peakInFlight, currentInFlight)
                    recordMax(maxActiveIds, coordinator.pingingProfileIds.value.size)
                    try {
                        measuredCounts.getOrPut(profile.id) { AtomicInteger(0) }.incrementAndGet()
                        50L + (profile.id % 200)
                    } finally {
                        inFlight.decrementAndGet()
                    }
                },
                persistPing = { id, ping ->
                    persistCount.incrementAndGet()
                    store[id] = ping
                }
            )

            val collectorJob = scope.launch {
                coordinator.singleLinksProgress.collect { progress ->
                    if (progress != null) {
                        completedSnapshots.add(progress.completed)
                    }
                }
            }

            val startNs = System.nanoTime()
            withTimeout(30_000) {
                coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, testProfiles(size))!!.join()
            }
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
            collectorJob.cancel()

            assertEquals("Expected 5 bounded workers for size=$size", 5, coordinator.totalBatchWorkersLaunched())
            assertTrue("Peak concurrency exceeded 5 for size=$size: ${peakInFlight.get()}", peakInFlight.get() <= 5)
            assertTrue("Peak active batch IDs exceeded 5 for size=$size: ${maxActiveIds.get()}", maxActiveIds.get() <= 5)
            assertEquals("Expected all $size profiles measured once", size, measuredCounts.size)
            assertTrue("Some profile measured multiple times for size=$size", measuredCounts.values.all { it.get() == 1 })
            assertEquals("Expected $size DB persists for size=$size", size, persistCount.get())
            assertEquals("Expected $size stored results for size=$size", size, store.size)
            assertTrue(completedSnapshots.zipWithNext().all { (a, b) -> a <= b })
            assertTrue(completedSnapshots.all { it in 0..size })
            assertEquals(0, coordinator.activeProfileOwnerCount())
            assertEquals(0, coordinator.activeBatchEntryCount())
            assertEquals(0, coordinator.activeBatchWorkerCount())
            assertEquals(0, coordinator.activePublishSlotCount())
            assertTrue(coordinator.pingTabs.value.isEmpty())
            assertTrue(coordinator.pingingProfileIds.value.isEmpty())
            assertNull(coordinator.singleLinksProgress.value)

            println(
                "SYNTHETIC_BENCH size=$size workers=${coordinator.totalBatchWorkersLaunched()} " +
                    "peakInFlight=${peakInFlight.get()} peakActiveIds=${maxActiveIds.get()} " +
                    "persists=${persistCount.get()} elapsedMs=$elapsedMs"
            )
        }
    }

    @Test
    fun supersededQueuedProfileIsSkippedAndDoesNotExceedProgressTotal() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val targetCount = 25
        val targets = testProfiles(targetCount)
        val supersededProfile = targets.last()
        val fiveWorkersBlocked = CountDownLatch(5)
        val releaseFourWorkers = CountDownLatch(1)
        val releaseFinalWorker = CountDownLatch(1)
        val heldCount = AtomicInteger(0)
        val firstHeldId = AtomicInteger(-1)
        val measureCountById = ConcurrentHashMap<Int, AtomicInteger>()

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 5,
            measureDelay = { profile ->
                if (profile.id != supersededProfile.id) {
                    val slot = heldCount.incrementAndGet()
                    if (slot <= 5) {
                        fiveWorkersBlocked.countDown()
                        if (slot == 1) {
                            firstHeldId.set(profile.id)
                            releaseFinalWorker.await(5, TimeUnit.SECONDS)
                        } else {
                            releaseFourWorkers.await(5, TimeUnit.SECONDS)
                        }
                    }
                }
                measureCountById.getOrPut(profile.id) { AtomicInteger(0) }.incrementAndGet()
                65L
            }
        )

        val progressObserved = Collections.synchronizedList(mutableListOf<PingProgress>())
        val progressCollector = scope.launch {
            coordinator.singleLinksProgress.collect { p ->
                if (p != null) progressObserved.add(p)
            }
        }

        val batchJob = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, targets)!!
        assertTrue(fiveWorkersBlocked.await(5, TimeUnit.SECONDS))

        // Profile 25 has not been picked up by any of the 5 held workers yet; supersede it explicitly
        withTimeout(5_000) { coordinator.startSingle(supersededProfile).join() }
        assertEquals(65L, store[supersededProfile.id])

        // Release 4 workers so 23 measured targets + 1 superseded skip reach 24 / 25
        // while 1 held worker stays blocked inside measureDelay
        releaseFourWorkers.countDown()
        val penultimateProgress = withTimeout(5_000) {
            coordinator.singleLinksProgress.first { it != null && it.completed == targetCount - 1 }
        }
        assertEquals(PingProgress(targetCount - 1, targetCount), penultimateProgress)

        releaseFinalWorker.countDown()
        withTimeout(10_000) { batchJob.join() }
        progressCollector.cancel()

        // Only the explicit single ping measured profile 25 (skipped by the batch worker)
        assertEquals(1, measureCountById[supersededProfile.id]?.get())
        assertTrue(firstHeldId.get() in 1 until targetCount)
        assertTrue(progressObserved.isNotEmpty())
        assertTrue(progressObserved.all { it.completed in 0..targetCount && it.total == targetCount })
        assertTrue(progressObserved.zipWithNext().all { (a, b) -> a.completed <= b.completed })
        assertNull(coordinator.singleLinksProgress.value)
    }

    @Test
    fun cancellingLargeBatchStopsWorkAcquisitionAndPreservesUntouchedLatencies() = runBlocking {
        val total = 3_000
        val originalLatencies = HashMap<Int, Long>(total)
        val profiles = List(total) { idx ->
            val id = idx + 1
            val latency = when (idx % 3) {
                0 -> 140L + idx
                1 -> -1L
                else -> 0L
            }
            originalLatencies[id] = latency
            VpnProfile(
                id = id,
                name = "Node $id",
                protocol = "v2rayNG",
                serverAddress = "198.51.100.${(id % 250) + 1}",
                ping = latency
            )
        }
        val store = ConcurrentHashMap<Int, Long>(originalLatencies)
        val fiveWorkersBlocked = CountDownLatch(5)
        val releaseWorkers = CountDownLatch(1)
        val startedMeasurements = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 5,
            measureDelay = {
                startedMeasurements.incrementAndGet()
                fiveWorkersBlocked.countDown()
                releaseWorkers.await(5, TimeUnit.SECONDS)
                99L
            }
        )

        val batchJob = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, profiles)!!
        assertTrue(fiveWorkersBlocked.await(5, TimeUnit.SECONDS))

        assertTrue(coordinator.stopBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB))
        releaseWorkers.countDown()
        withTimeout(5_000) { batchJob.join() }

        assertEquals(5, coordinator.totalBatchWorkersLaunched())
        assertEquals(5, startedMeasurements.get())
        assertEquals(originalLatencies, store)
        assertEquals(0, coordinator.activeProfileOwnerCount())
        assertEquals(0, coordinator.activeBatchEntryCount())
        assertEquals(0, coordinator.activeBatchWorkerCount())
        assertTrue(coordinator.pingTabs.value.isEmpty())
        assertTrue(coordinator.pingingProfileIds.value.isEmpty())
    }

    @Test
    fun immediateBatchRestartDoesNotInheritStaleWorkerOrProgressState() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val batch1Blocked = CountDownLatch(2)
        val allowBatch1Exit = CountDownLatch(1)
        val batch2Started = CountDownLatch(2)
        val allowBatch2Exit = CountDownLatch(1)
        val phase = AtomicInteger(1)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 2,
            measureDelay = {
                if (phase.get() == 1) {
                    batch1Blocked.countDown()
                    allowBatch1Exit.await(5, TimeUnit.SECONDS)
                    -1L
                } else {
                    batch2Started.countDown()
                    allowBatch2Exit.await(5, TimeUnit.SECONDS)
                    88L
                }
            }
        )

        val job1 = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, testProfiles(4))!!
        assertTrue(batch1Blocked.await(5, TimeUnit.SECONDS))

        assertTrue(coordinator.stopBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB))
        phase.set(2)
        val job2 = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, testProfiles(2))!!
        assertTrue(batch2Started.await(5, TimeUnit.SECONDS))

        allowBatch1Exit.countDown()
        withTimeout(5_000) { job1.join() }

        assertTrue(V2rayTabOrderResolver.SINGLE_LINKS_TAB in coordinator.pingTabs.value)
        assertEquals(PingProgress(0, 2), coordinator.singleLinksProgress.value)

        allowBatch2Exit.countDown()
        withTimeout(5_000) { job2.join() }

        assertEquals(88L, store[1])
        assertEquals(88L, store[2])
        assertTrue(coordinator.pingTabs.value.isEmpty())
        assertNull(coordinator.singleLinksProgress.value)
        assertEquals(0, coordinator.activeBatchWorkerCount())
    }

    @Test
    fun individualMeasurementFailureDoesNotPreventRemainingWorkersFromFinishing() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val persistFailedIds = ConcurrentHashMap.newKeySet<Int>()

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 5,
            measureDelay = { profile ->
                if (profile.id % 5 == 0) {
                    throw IllegalStateException("synthetic probe error")
                }
                70L + profile.id
            },
            persistPing = { id, ping ->
                if (id == 3) {
                    persistFailedIds.add(id)
                    throw IllegalStateException("synthetic persist failure")
                }
                store[id] = ping
            }
        )

        withTimeout(10_000) {
            coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, testProfiles(20))!!.join()
        }

        assertEquals(1, persistFailedIds.size)
        assertEquals(19, store.size)
        assertEquals(-1L, store[5])
        assertEquals(-1L, store[10])
        assertEquals(71L, store[1])
        assertEquals(89L, store[19])
        assertEquals(-1L, store[20])
        assertEquals(0, coordinator.activeProfileOwnerCount())
        assertEquals(0, coordinator.activeBatchWorkerCount())
    }

    @Test
    fun multipleIndependentGroupsRespectOwnConcurrencyLimitsAndDoNotStarveEachOther() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val groupAProfiles = List(6) { idx ->
            VpnProfile(id = 100 + idx, name = "A$idx", protocol = "v2rayNG", serverAddress = "198.51.100.1")
        }
        val groupBProfiles = List(6) { idx ->
            VpnProfile(id = 200 + idx, name = "B$idx", protocol = "v2rayNG", serverAddress = "198.51.100.2", username = "sub:groupB")
        }
        val groupABlocked = CountDownLatch(5)
        val releaseGroupA = CountDownLatch(1)
        val groupBInFlight = AtomicInteger(0)
        val groupBPeak = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 5,
            measureDelay = { profile ->
                if (profile.id < 200) {
                    groupABlocked.countDown()
                    releaseGroupA.await(5, TimeUnit.SECONDS)
                    50L
                } else {
                    val cur = groupBInFlight.incrementAndGet()
                    recordMax(groupBPeak, cur)
                    try {
                        80L
                    } finally {
                        groupBInFlight.decrementAndGet()
                    }
                }
            }
        )

        val jobA = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, groupAProfiles)!!
        assertTrue(groupABlocked.await(5, TimeUnit.SECONDS))

        // Group B must complete all 6 targets without being blocked by Group A's 5 stalled workers
        val jobB = coordinator.startBatch("sub:groupB", groupBProfiles)!!
        withTimeout(5_000) { jobB.join() }

        assertTrue(groupBPeak.get() <= 5)
        for (p in groupBProfiles) {
            assertEquals(80L, store[p.id])
        }
        assertFalse("sub:groupB" in coordinator.pingTabs.value)
        assertTrue(V2rayTabOrderResolver.SINGLE_LINKS_TAB in coordinator.pingTabs.value)

        // Stopping Group A cleans up remaining Group A state without affecting Group B's persisted results
        assertTrue(coordinator.stopBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB))
        releaseGroupA.countDown()
        withTimeout(5_000) { jobA.join() }

        assertEquals(0, coordinator.activeBatchEntryCount())
        assertEquals(0, coordinator.activeProfileOwnerCount())
        assertEquals(0, coordinator.activeBatchWorkerCount())
    }

    @Test
    fun sixTargetsLaunchFiveWorkersAndCapConcurrencyAtFive() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val inFlight = AtomicInteger(0)
        val peakInFlight = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 5,
            measureDelay = { profile ->
                val active = inFlight.incrementAndGet()
                recordMax(peakInFlight, active)
                try {
                    30L + profile.id
                } finally {
                    inFlight.decrementAndGet()
                }
            }
        )

        withTimeout(5_000) {
            coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, testProfiles(6))!!.join()
        }

        assertEquals(5, coordinator.totalBatchWorkersLaunched())
        assertTrue(peakInFlight.get() in 1..5)
        assertEquals(6, store.size)
    }

    @Test
    fun independentSingleRetryRetainsLoadingAndPersistenceAlongsideActiveBatch() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val batchBlocked = CountDownLatch(5)
        val releaseBatch = CountDownLatch(1)
        val singleStarted = CountDownLatch(1)
        val releaseSingle = CountDownLatch(1)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 5,
            measureDelay = { profile ->
                if (profile.id == 999) {
                    singleStarted.countDown()
                    releaseSingle.await(5, TimeUnit.SECONDS)
                    44L
                } else {
                    batchBlocked.countDown()
                    releaseBatch.await(5, TimeUnit.SECONDS)
                    75L
                }
            }
        )

        val batchJob = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, testProfiles(5))!!
        assertTrue(batchBlocked.await(5, TimeUnit.SECONDS))

        val singleJob = coordinator.startSingle(
            VpnProfile(id = 999, name = "Single", protocol = "v2rayNG", serverAddress = "198.51.100.99", username = "sub:other")
        )
        assertTrue(singleStarted.await(5, TimeUnit.SECONDS))
        assertTrue(999 in coordinator.pingingProfileIds.value)

        // Finishing/stopping batch must not clear the independent single retry's loading indicator
        assertTrue(coordinator.stopBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB))
        releaseBatch.countDown()
        withTimeout(5_000) { batchJob.join() }

        assertTrue(999 in coordinator.pingingProfileIds.value)
        assertFalse(V2rayTabOrderResolver.SINGLE_LINKS_TAB in coordinator.pingTabs.value)

        releaseSingle.countDown()
        withTimeout(5_000) { singleJob.join() }

        assertEquals(44L, store[999])
        assertFalse(999 in coordinator.pingingProfileIds.value)
        assertEquals(0, coordinator.activeProfileOwnerCount())
        assertEquals(0, coordinator.activeSingleEntryCount())
        assertEquals(0, coordinator.activePublishSlotCount())
    }
}
