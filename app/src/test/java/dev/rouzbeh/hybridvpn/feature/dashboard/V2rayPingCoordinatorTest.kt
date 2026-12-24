package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.core.vpn.v2ray.XrayRuntimeInitializationException
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class V2rayPingCoordinatorTest {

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

    private fun testProfile(
        id: Int,
        ping: Long = 0L,
        username: String = "",
        protocol: String = "v2rayNG"
    ): VpnProfile = VpnProfile(
        id = id,
        name = "Node $id",
        protocol = protocol,
        serverAddress = "198.51.100.$id",
        username = username,
        ping = ping
    )

    private fun newCoordinator(
        store: ConcurrentHashMap<Int, Long>,
        concurrencyLimit: Int = 5,
        ensureRuntimeReady: suspend () -> Unit = {},
        measureDelay: suspend (VpnProfile) -> Long,
        persistPing: suspend (Int, Long) -> Unit = { id, ping -> store[id] = ping },
        warnings: MutableList<String> = Collections.synchronizedList(mutableListOf())
    ): V2rayPingCoordinator {
        return V2rayPingCoordinator(
            scope = scope,
            ioDispatcher = executor.asCoroutineDispatcher(),
            concurrencyLimit = concurrencyLimit,
            ensureRuntimeReady = ensureRuntimeReady,
            measureDelay = measureDelay,
            persistPing = { profile, ping -> persistPing(profile.id, ping) },
            onWarning = { warnings.add(it) }
        )
    }

    @Test
    fun failedMeasurementFollowedBySuccessfulRetry() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        store[1] = 0L
        val calls = AtomicInteger(0)
        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                if (calls.incrementAndGet() == 1) -1L else 84L
            }
        )
        val profile = testProfile(id = 1, ping = 0L)

        withTimeout(5_000) {
            coordinator.startSingle(profile).join()
        }
        assertEquals(-1L, store[1])

        withTimeout(5_000) {
            coordinator.startSingle(profile.copy(ping = -1L)).join()
        }
        assertEquals(84L, store[1])
        assertEquals(2, calls.get())
    }

    @Test
    fun consecutiveFailedAttemptsBothExecuteIndependently() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        store[1] = -1L
        val calls = AtomicInteger(0)
        val persistCalls = AtomicInteger(0)
        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                calls.incrementAndGet()
                -1L
            },
            persistPing = { id, ping ->
                persistCalls.incrementAndGet()
                store[id] = ping
            }
        )
        val profile = testProfile(id = 1, ping = -1L)

        withTimeout(5_000) { coordinator.startSingle(profile).join() }
        withTimeout(5_000) { coordinator.startSingle(profile).join() }

        assertEquals(2, calls.get())
        assertEquals(2, persistCalls.get())
        assertEquals(-1L, store[1])
    }

    @Test
    fun olderCancelledSingleCannotClearNewerLoadingState() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val releaseSecond = CountDownLatch(1)
        val attempt = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                if (attempt.incrementAndGet() == 1) {
                    firstStarted.countDown()
                    releaseFirst.await(5, TimeUnit.SECONDS)
                    -1L
                } else {
                    secondStarted.countDown()
                    releaseSecond.await(5, TimeUnit.SECONDS)
                    55L
                }
            }
        )
        val profile = testProfile(id = 7)

        val firstJob = coordinator.startSingle(profile)
        assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
        assertTrue(profile.id in coordinator.pingingProfileIds.value)

        val secondJob = coordinator.startSingle(profile)
        assertTrue(secondStarted.await(5, TimeUnit.SECONDS))
        releaseFirst.countDown()
        withTimeout(5_000) { firstJob.join() }

        assertTrue(
            "Older cancelled attempt must not clear newer active loading indicator",
            profile.id in coordinator.pingingProfileIds.value
        )

        releaseSecond.countDown()
        withTimeout(5_000) { secondJob.join() }

        assertFalse(profile.id in coordinator.pingingProfileIds.value)
        assertEquals(55L, store[profile.id])
    }

    @Test
    fun olderFailedMeasurementCannotOverwriteNewerSuccess() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val firstInMeasure = CountDownLatch(1)
        val releaseFirstAfterSecondDone = CountDownLatch(1)
        val attempt = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                if (attempt.incrementAndGet() == 1) {
                    firstInMeasure.countDown()
                    releaseFirstAfterSecondDone.await(5, TimeUnit.SECONDS)
                    -1L
                } else {
                    42L
                }
            }
        )
        val profile = testProfile(id = 10)

        val firstJob = coordinator.startSingle(profile)
        assertTrue(firstInMeasure.await(5, TimeUnit.SECONDS))

        val secondJob = coordinator.startSingle(profile)
        withTimeout(5_000) { secondJob.join() }
        assertEquals(42L, store[10])

        releaseFirstAfterSecondDone.countDown()
        withTimeout(5_000) { firstJob.join() }
        assertEquals(42L, store[10])
    }

    @Test
    fun staleBatchResultCannotOverwriteNewerSingleResult() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        store[1] = 100L
        val batchEnteredMeasure = CountDownLatch(1)
        val releaseBatchMeasure = CountDownLatch(1)
        val callCount = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                if (callCount.incrementAndGet() == 1) {
                    batchEnteredMeasure.countDown()
                    releaseBatchMeasure.await(5, TimeUnit.SECONDS)
                    -1L
                } else {
                    63L
                }
            }
        )
        val profile = testProfile(id = 1, ping = 100L)

        val batchJob = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, listOf(profile))!!
        assertTrue(batchEnteredMeasure.await(5, TimeUnit.SECONDS))

        val singleJob = coordinator.startSingle(profile)
        withTimeout(5_000) { singleJob.join() }
        assertEquals(63L, store[1])

        releaseBatchMeasure.countDown()
        withTimeout(5_000) { batchJob.join() }
        assertEquals(63L, store[1])
    }

    @Test
    fun queuedBatchItemCannotReclaimOwnershipFromNewerSingleRetry() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val firstBatchId = CompletableDeferred<Int>()
        val releaseFirstBatchItem = CountDownLatch(1)
        val singleOverrideId = AtomicInteger(-1)
        val overrideMeasurements = AtomicInteger(0)

        val p1 = testProfile(id = 1)
        val p2 = testProfile(id = 2)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 1,
            measureDelay = { profile ->
                if (firstBatchId.complete(profile.id)) {
                    releaseFirstBatchItem.await(5, TimeUnit.SECONDS)
                    30L
                } else {
                    if (profile.id == singleOverrideId.get()) {
                        overrideMeasurements.incrementAndGet()
                    }
                    77L
                }
            }
        )

        val batchJob = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, listOf(p1, p2))!!
        val runningBatchId = withTimeout(5_000) { firstBatchId.await() }
        val queuedProfile = if (runningBatchId == p1.id) p2 else p1
        singleOverrideId.set(queuedProfile.id)

        // queuedProfile is waiting behind concurrencyLimit=1 in the batch; explicit retry supersedes it
        val retryJob = coordinator.startSingle(queuedProfile)
        withTimeout(5_000) { retryJob.join() }
        assertEquals(77L, store[queuedProfile.id])
        assertEquals(1, overrideMeasurements.get())

        // Unblock the running batch item so batch drains to queuedProfile; batch must skip measuring it
        releaseFirstBatchItem.countDown()
        withTimeout(5_000) { batchJob.join() }
        assertEquals(1, overrideMeasurements.get())
        assertEquals(30L, store[runningBatchId])
        assertEquals(77L, store[queuedProfile.id])
    }

    @Test
    fun cancellingBatchPreservesExistingPositiveLatencies() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        store[1] = 150L
        store[2] = 220L
        val bothStarted = CountDownLatch(2)
        val cancelledGate = CountDownLatch(1)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 2,
            measureDelay = {
                bothStarted.countDown()
                cancelledGate.await(5, TimeUnit.SECONDS)
                111L
            }
        )

        val batchJob = coordinator.startBatch(
            V2rayTabOrderResolver.SINGLE_LINKS_TAB,
            listOf(testProfile(1, 150L), testProfile(2, 220L))
        )!!
        assertTrue(bothStarted.await(5, TimeUnit.SECONDS))

        assertTrue(coordinator.stopBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB))
        cancelledGate.countDown()
        withTimeout(5_000) { batchJob.join() }

        assertEquals(150L, store[1])
        assertEquals(220L, store[2])
    }

    @Test
    fun cancellingBatchPreservesPreExistingZeroAndNegativeLatencies() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        store[1] = 0L
        store[2] = -1L
        val bothStarted = CountDownLatch(2)
        val stopGate = CountDownLatch(1)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 2,
            measureDelay = {
                bothStarted.countDown()
                stopGate.await(5, TimeUnit.SECONDS)
                60L
            }
        )

        val batchJob = coordinator.startBatch(
            "sub:example",
            listOf(testProfile(1, 0L, "sub:example"), testProfile(2, -1L, "sub:example"))
        )!!
        assertTrue(bothStarted.await(5, TimeUnit.SECONDS))

        assertTrue(coordinator.stopBatch("sub:example"))
        stopGate.countDown()
        withTimeout(5_000) { batchJob.join() }

        assertEquals(0L, store[1])
        assertEquals(-1L, store[2])
    }

    @Test
    fun completedMeasurementsRemainPersistedAfterBatchCancellation() = runBlocking {
        val originalLatencies = mapOf(1 to 0L, 2 to 500L, 3 to -1L)
        val store = ConcurrentHashMap<Int, Long>(originalLatencies)
        val firstMeasuredId = CompletableDeferred<Int>()
        val firstPersistedId = CompletableDeferred<Int>()
        val secondStarted = CompletableDeferred<Unit>()
        val allowSecondFinish = CountDownLatch(1)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 1,
            measureDelay = { profile ->
                if (firstMeasuredId.complete(profile.id)) {
                    88L
                } else {
                    secondStarted.complete(Unit)
                    allowSecondFinish.await(5, TimeUnit.SECONDS)
                    99L
                }
            },
            persistPing = { id, ping ->
                store[id] = ping
                firstPersistedId.complete(id)
            }
        )

        val batchJob = coordinator.startBatch(
            V2rayTabOrderResolver.SINGLE_LINKS_TAB,
            listOf(testProfile(1, 0L), testProfile(2, 500L), testProfile(3, -1L))
        )!!
        val completedId = withTimeout(5_000) { firstPersistedId.await() }
        withTimeout(5_000) { secondStarted.await() }
        assertEquals(88L, store[completedId])

        coordinator.stopBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB)
        allowSecondFinish.countDown()
        withTimeout(5_000) { batchJob.join() }

        assertEquals(88L, store[completedId])
        for ((id, original) in originalLatencies) {
            if (id != completedId) {
                assertEquals(original, store[id])
            }
        }
    }

    @Test
    fun cancelledNativeMeasurementReturningLateCannotPublishResult() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        store[1] = 310L
        val enteredBlockingNative = CountDownLatch(1)
        val releaseNativeAfterCancel = CountDownLatch(1)
        val persistAttempted = AtomicBoolean(false)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                enteredBlockingNative.countDown()
                // Simulate non-cancellable JNI blocking call returning late
                releaseNativeAfterCancel.await(5, TimeUnit.SECONDS)
                45L
            },
            persistPing = { id, ping ->
                persistAttempted.set(true)
                store[id] = ping
            }
        )

        val job = coordinator.startSingle(testProfile(1, 310L))
        assertTrue(enteredBlockingNative.await(5, TimeUnit.SECONDS))

        coordinator.cancelAll()
        releaseNativeAfterCancel.countDown()
        withTimeout(5_000) { job.join() }

        assertFalse(persistAttempted.get())
        assertEquals(310L, store[1])
    }

    @Test
    fun runtimeInitializationFailureDoesNotPersistSyntheticFailedPingAndRecovers() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        store[1] = 250L
        store[2] = 0L
        val warnings = Collections.synchronizedList(mutableListOf<String>())
        val shouldFailInit = AtomicBoolean(true)

        val coordinator = newCoordinator(
            store = store,
            ensureRuntimeReady = {
                if (shouldFailInit.get()) {
                    throw XrayRuntimeInitializationException("asset staging failed", null)
                }
            },
            measureDelay = { 71L },
            warnings = warnings
        )

        withTimeout(5_000) {
            coordinator.startBatch(
                V2rayTabOrderResolver.SINGLE_LINKS_TAB,
                listOf(testProfile(1, 250L), testProfile(2, 0L))
            )!!.join()
        }
        assertEquals(250L, store[1])
        assertEquals(0L, store[2])
        assertTrue(warnings.isNotEmpty())

        withTimeout(5_000) {
            coordinator.startSingle(testProfile(1, 250L)).join()
        }
        assertEquals(250L, store[1])

        // Recovery after transient init failure
        shouldFailInit.set(false)
        withTimeout(5_000) {
            coordinator.startSingle(testProfile(1, 250L)).join()
        }
        assertEquals(71L, store[1])
    }

    @Test
    fun independentProfilesMeasureConcurrently() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val barrier = CyclicBarrier(2)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = { profile ->
                barrier.await(5, TimeUnit.SECONDS)
                100L + profile.id
            }
        )

        val job1 = coordinator.startSingle(testProfile(1))
        val job2 = coordinator.startSingle(testProfile(2))

        withTimeout(5_000) {
            job1.join()
            job2.join()
        }

        assertEquals(101L, store[1])
        assertEquals(102L, store[2])
    }

    @Test
    fun cancellingOlderBatchCannotClearNewerBatchProgress() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val batch1Started = CountDownLatch(1)
        val allowBatch1Cleanup = CountDownLatch(1)
        val batch2Started = CountDownLatch(1)
        val allowBatch2Finish = CountDownLatch(1)
        val calls = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                if (calls.incrementAndGet() == 1) {
                    batch1Started.countDown()
                    try {
                        allowBatch1Cleanup.await(5, TimeUnit.SECONDS)
                    } finally {
                        // hold cleanup until batch2 has started if needed
                    }
                    -1L
                } else {
                    batch2Started.countDown()
                    allowBatch2Finish.await(5, TimeUnit.SECONDS)
                    95L
                }
            }
        )

        val p1 = testProfile(1)
        val job1 = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, listOf(p1))!!
        assertTrue(batch1Started.await(5, TimeUnit.SECONDS))

        assertTrue(coordinator.stopBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB))
        val job2 = coordinator.startBatch(V2rayTabOrderResolver.SINGLE_LINKS_TAB, listOf(p1))!!
        assertTrue(batch2Started.await(5, TimeUnit.SECONDS))

        // Let old batch1 finish its finally block while batch2 is active
        allowBatch1Cleanup.countDown()
        withTimeout(5_000) { job1.join() }

        assertTrue(V2rayTabOrderResolver.SINGLE_LINKS_TAB in coordinator.pingTabs.value)
        assertEquals(PingProgress(0, 1), coordinator.singleLinksProgress.value)
        assertTrue(1 in coordinator.pingingProfileIds.value)

        allowBatch2Finish.countDown()
        withTimeout(5_000) { job2.join() }

        assertFalse(V2rayTabOrderResolver.SINGLE_LINKS_TAB in coordinator.pingTabs.value)
        assertNull(coordinator.singleLinksProgress.value)
        assertEquals(95L, store[1])
    }

    @Test
    fun suspendedPersistWriteFromOlderAttemptCannotLeaveStaleResult() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val olderEnteredPersist = CompletableDeferred<Unit>()
        val newerMeasured = CompletableDeferred<Unit>()
        val allowOlderPersistFinish = CompletableDeferred<Unit>()
        val measureAttempt = AtomicInteger(0)
        val persistOrder = Collections.synchronizedList(mutableListOf<Long>())

        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                if (measureAttempt.incrementAndGet() == 1) {
                    -1L
                } else {
                    64L.also { newerMeasured.complete(Unit) }
                }
            },
            persistPing = { id, ping ->
                if (ping == -1L) {
                    withContext(NonCancellable) {
                        olderEnteredPersist.complete(Unit)
                        // Simulate an already-in-flight DAO write that finishes after newer retry arrives
                        allowOlderPersistFinish.await()
                        persistOrder.add(ping)
                        store[id] = ping
                    }
                } else {
                    persistOrder.add(ping)
                    store[id] = ping
                }
            }
        )
        val profile = testProfile(1)

        val olderJob = coordinator.startSingle(profile)
        withTimeout(5_000) { olderEnteredPersist.await() }

        val newerJob = coordinator.startSingle(profile)
        withTimeout(5_000) { newerMeasured.await() }
        // Even with newer attempt waiting to persist, per-profile mutex serializes writes
        // so older finishes first and newer overwrites afterward with the winning result.
        allowOlderPersistFinish.complete(Unit)

        withTimeout(5_000) {
            olderJob.join()
            newerJob.join()
        }

        assertEquals(64L, store[1])
        assertEquals(listOf(-1L, 64L), persistOrder)
    }

    @Test
    fun ownershipAndPublishSlotsReleasedAfterCompletionAndCancellation() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        val blockingStarted = CountDownLatch(1)
        val blockingRelease = CountDownLatch(1)

        val coordinator = newCoordinator(
            store = store,
            measureDelay = { profile ->
                if (profile.id == 2) {
                    blockingStarted.countDown()
                    blockingRelease.await(5, TimeUnit.SECONDS)
                }
                50L + profile.id
            }
        )

        withTimeout(5_000) {
            coordinator.startSingle(testProfile(1)).join()
        }

        val cancelledJob = coordinator.startSingle(testProfile(2))
        assertTrue(blockingStarted.await(5, TimeUnit.SECONDS))
        coordinator.cancelAll()
        blockingRelease.countDown()
        withTimeout(5_000) { cancelledJob.join() }

        withTimeout(5_000) {
            coordinator.startBatch("sub:clean", listOf(testProfile(3, username = "sub:clean")))!!.join()
        }

        assertEquals(0, coordinator.activeProfileOwnerCount())
        assertEquals(0, coordinator.activeSingleEntryCount())
        assertEquals(0, coordinator.activeBatchEntryCount())
        assertEquals(0, coordinator.activePublishSlotCount())
    }

    @Test
    fun batchDoesNotResetUntestedOrStoredLatenciesUpfront() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        store[1] = 120L
        store[2] = -1L
        store[3] = 0L
        val persistCountBeforeFirstMeasure = AtomicInteger(-1)
        val persistTotal = AtomicInteger(0)

        val coordinator = newCoordinator(
            store = store,
            concurrencyLimit = 1,
            measureDelay = { profile ->
                persistCountBeforeFirstMeasure.compareAndSet(-1, persistTotal.get())
                90L + profile.id
            },
            persistPing = { id, ping ->
                persistTotal.incrementAndGet()
                store[id] = ping
            }
        )

        withTimeout(5_000) {
            coordinator.startBatch(
                V2rayTabOrderResolver.SINGLE_LINKS_TAB,
                listOf(testProfile(1, 120L), testProfile(2, -1L), testProfile(3, 0L))
            )!!.join()
        }

        assertEquals(0, persistCountBeforeFirstMeasure.get())
        assertEquals(91L, store[1])
        assertEquals(92L, store[2])
        assertEquals(93L, store[3])
    }

    @Test
    fun cancellationExceptionFromMeasureIsRethrownNotConvertedToNegativeOne() = runBlocking {
        val store = ConcurrentHashMap<Int, Long>()
        store[1] = 200L
        val coordinator = newCoordinator(
            store = store,
            measureDelay = {
                throw CancellationException("caller cancelled")
            }
        )

        withTimeout(5_000) {
            coordinator.startSingle(testProfile(1, 200L)).join()
        }

        assertEquals(200L, store[1])
    }
}
