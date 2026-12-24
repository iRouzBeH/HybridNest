package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.CRC32
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport

class XrayRuntimeInitializerTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("xray-runtime-init-test-").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun validReport(): XrayAssetPreparationReport =
        XrayAssetPreparationReport(
            copiedAssets = listOf("geoip.dat", "geosite.dat"),
            reusedAssets = emptyList(),
            optionalFailures = emptyList()
        )

    @Test
    fun `first measurement initializes assets, gomobile context, and native core env in order before probe`() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val coordinator = XrayRuntimeCoordinator(
            prepareAssets = {
                events.add("prepareAssets")
                validReport()
            },
            setGomobileContext = { events.add("setContext") },
            initNativeCoreEnv = { events.add("initCoreEnv") },
            readCoreVersion = {
                events.add("checkVersionX")
                "Lib v40, Xray-core v26.11.9"
            },
            logInfo = { events.add("log:$it") }
        )

        assertFalse(coordinator.isReady())
        val rtt = coordinator.runAfterReady {
            events.add("measureOutboundDelay")
            42L
        }

        assertEquals(42L, rtt)
        assertTrue(coordinator.isReady())
        assertEquals(
            listOf(
                "prepareAssets",
                "setContext",
                "initCoreEnv",
                "checkVersionX",
                "log:Xray version: Lib v40, Xray-core v26.11.9",
                "measureOutboundDelay"
            ),
            events
        )
    }

    @Test
    fun `repeated successful calls initialize exactly once`() {
        val assetCalls = AtomicInteger(0)
        val contextCalls = AtomicInteger(0)
        val envCalls = AtomicInteger(0)

        val coordinator = XrayRuntimeCoordinator(
            prepareAssets = {
                assetCalls.incrementAndGet()
                validReport()
            },
            setGomobileContext = { contextCalls.incrementAndGet() },
            initNativeCoreEnv = { envCalls.incrementAndGet() }
        )

        repeat(5) { idx ->
            val result = coordinator.runAfterReady { idx.toLong() + 10L }
            assertEquals(idx.toLong() + 10L, result)
        }

        assertEquals(1, assetCalls.get())
        assertEquals(1, contextCalls.get())
        assertEquals(1, envCalls.get())
    }

    @Test
    fun `concurrent callers share one in-flight initialization and wait until preparation completes`() {
        val callerCount = 6
        val workerThreads = Collections.synchronizedList(mutableListOf<Thread>())
        val barrier = CyclicBarrier(callerCount)
        val afterBarrier = CountDownLatch(callerCount)
        val initEntered = CountDownLatch(1)
        val releaseInit = CountDownLatch(1)
        val initCompleted = AtomicBoolean(false)
        val initCalls = AtomicInteger(0)
        val observedReadyDuringProbe = Collections.synchronizedList(mutableListOf<Boolean>())

        val coordinator = XrayRuntimeCoordinator(
            prepareAssets = {
                initCalls.incrementAndGet()
                initEntered.countDown()
                assertTrue("Timed out waiting for test release", releaseInit.await(5, TimeUnit.SECONDS))
                validReport()
            },
            setGomobileContext = {},
            initNativeCoreEnv = { initCompleted.set(true) }
        )

        val pool = Executors.newFixedThreadPool(callerCount)
        try {
            val futures = (0 until callerCount).map { idx ->
                pool.submit<Long> {
                    workerThreads.add(Thread.currentThread())
                    assertTrue(barrier.await(5, TimeUnit.SECONDS) >= 0)
                    afterBarrier.countDown()
                    coordinator.runAfterReady {
                        observedReadyDuringProbe.add(initCompleted.get() && coordinator.isReady())
                        100L + idx
                    }
                }
            }

            assertTrue("Leader must enter initialization", initEntered.await(5, TimeUnit.SECONDS))
            assertTrue(afterBarrier.await(5, TimeUnit.SECONDS))
            awaitAllThreadsWaiting(workerThreads, callerCount)
            assertTrue(
                "No waiter may enter probe before initialization completes",
                observedReadyDuringProbe.isEmpty()
            )
            releaseInit.countDown()

            val results = futures.map { it.get(5, TimeUnit.SECONDS) }
            assertEquals(listOf(100L, 101L, 102L, 103L, 104L, 105L), results)
            assertEquals(1, initCalls.get())
            assertEquals(callerCount, observedReadyDuringProbe.size)
            assertTrue(observedReadyDuringProbe.all { it })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `concurrent callers during failed initialization share single failed attempt without retry storm and do not poison readiness`() {
        val callerCount = 4
        val workerThreads = Collections.synchronizedList(mutableListOf<Thread>())
        val barrier = CyclicBarrier(callerCount)
        val afterBarrier = CountDownLatch(callerCount)
        val initEntered = CountDownLatch(1)
        val releaseFailure = CountDownLatch(1)
        val initCalls = AtomicInteger(0)
        val probeCalls = AtomicInteger(0)

        val coordinator = XrayRuntimeCoordinator(
            prepareAssets = {
                initCalls.incrementAndGet()
                initEntered.countDown()
                assertTrue(releaseFailure.await(5, TimeUnit.SECONDS))
                throw XrayRuntimeInitializationException("Simulated missing asset")
            },
            setGomobileContext = {},
            initNativeCoreEnv = {}
        )

        val pool = Executors.newFixedThreadPool(callerCount)
        try {
            val futures = (0 until callerCount).map {
                pool.submit<Throwable?> {
                    workerThreads.add(Thread.currentThread())
                    assertTrue(barrier.await(5, TimeUnit.SECONDS) >= 0)
                    afterBarrier.countDown()
                    try {
                        coordinator.runAfterReady {
                            probeCalls.incrementAndGet()
                            1L
                        }
                        null
                    } catch (t: Throwable) {
                        t
                    }
                }
            }

            assertTrue(initEntered.await(5, TimeUnit.SECONDS))
            assertTrue(afterBarrier.await(5, TimeUnit.SECONDS))
            awaitAllThreadsWaiting(workerThreads, callerCount)
            releaseFailure.countDown()

            val failures = futures.map { it.get(5, TimeUnit.SECONDS) }
            assertTrue(failures.all { it is XrayRuntimeInitializationException })
            assertEquals("Failed concurrent callers must share single attempt", 1, initCalls.get())
            assertEquals("Probe must not run after initialization failure", 0, probeCalls.get())
            assertFalse(coordinator.isReady())
        } finally {
            pool.shutdownNow()
        }
    }

    private fun awaitAllThreadsWaiting(threads: List<Thread>, expectedCount: Int) {
        val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadlineNanos) {
            val snapshot = synchronized(threads) { threads.toList() }
            if (snapshot.size == expectedCount &&
                snapshot.count { it.state == Thread.State.WAITING } == expectedCount - 1 &&
                snapshot.count { it.state == Thread.State.TIMED_WAITING } == 1
            ) {
                return
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1))
        }
        val states = synchronized(threads) { threads.map { "${it.name}:${it.state}" } }
        fail("Timed out waiting for $expectedCount worker threads to park on in-flight latch: $states")
    }

    @Test
    fun `subsequent request recovers and succeeds after an initial failure`() {
        val attempts = AtomicInteger(0)
        val probeCalls = AtomicInteger(0)

        val coordinator = XrayRuntimeCoordinator(
            prepareAssets = {
                if (attempts.incrementAndGet() == 1) {
                    throw XrayRuntimeInitializationException("Transient I/O error")
                }
                validReport()
            },
            setGomobileContext = {},
            initNativeCoreEnv = {}
        )

        try {
            coordinator.runAfterReady {
                probeCalls.incrementAndGet()
                10L
            }
            fail("First attempt must fail")
        } catch (_: XrayRuntimeInitializationException) {
        }
        assertFalse(coordinator.isReady())
        assertEquals(0, probeCalls.get())

        val recovered = coordinator.runAfterReady {
            probeCalls.incrementAndGet()
            88L
        }
        assertEquals(88L, recovered)
        assertTrue(coordinator.isReady())
        assertEquals(2, attempts.get())
        assertEquals(1, probeCalls.get())
    }

    @Test
    fun `failed asset preparation or initCoreEnv does not mark ready and does not invoke native measurement`() {
        val envInitAttempt = AtomicInteger(0)
        val probeCalls = AtomicInteger(0)

        val coordinator = XrayRuntimeCoordinator(
            prepareAssets = { validReport() },
            setGomobileContext = {},
            initNativeCoreEnv = {
                if (envInitAttempt.incrementAndGet() == 1) {
                    throw UnsatisfiedLinkError("Simulated native failure")
                }
            }
        )

        try {
            coordinator.runAfterReady {
                probeCalls.incrementAndGet()
                55L
            }
            fail("Expected XrayRuntimeInitializationException")
        } catch (expected: XrayRuntimeInitializationException) {
            assertTrue(expected.cause is UnsatisfiedLinkError)
        }
        assertFalse(coordinator.isReady())
        assertEquals(0, probeCalls.get())

        val recovered = coordinator.runAfterReady {
            probeCalls.incrementAndGet()
            55L
        }
        assertEquals(55L, recovered)
        assertTrue(coordinator.isReady())
        assertEquals(1, probeCalls.get())
    }

    @Test
    fun `new coordinator simulating process recreation re-initializes env while reusing valid assets on disk`() {
        val payloads = mapOf(
            "geoip.dat" to "geoip-bytes".toByteArray(),
            "geosite.dat" to "geosite-bytes".toByteArray(),
            "geoip-only-cn-private.dat" to "cn-bytes".toByteArray()
        )
        val streamOpens = AtomicInteger(0)
        val contextCalls = AtomicInteger(0)
        val envCalls = AtomicInteger(0)

        fun createProcessCoordinator(): XrayRuntimeCoordinator {
            return XrayRuntimeCoordinator(
                prepareAssets = { onLog ->
                    XrayAssetPreparer.prepareAssets(
                        targetDir = tempDir,
                        bundled = payloads.mapValues { (_, bytes) ->
                            BundledGeoAsset(bytes.size.toLong(), CRC32().apply { update(bytes) }.value) {
                                streamOpens.incrementAndGet()
                                ByteArrayInputStream(bytes)
                            }
                        },
                        onLog = onLog
                    )
                },
                setGomobileContext = { contextCalls.incrementAndGet() },
                initNativeCoreEnv = { envCalls.incrementAndGet() }
            )
        }

        val firstProcess = createProcessCoordinator()
        firstProcess.ensureReady()
        assertEquals(3, streamOpens.get())
        assertEquals(1, contextCalls.get())
        assertEquals(1, envCalls.get())

        val recreatedProcess = createProcessCoordinator()
        assertFalse(recreatedProcess.isReady())
        val rtt = recreatedProcess.runAfterReady { 73L }
        assertEquals(73L, rtt)
        assertTrue(recreatedProcess.isReady())
        assertEquals("Assets on disk must be reused without copying again", 3, streamOpens.get())
        assertEquals(2, contextCalls.get())
        assertEquals(2, envCalls.get())
    }

    @Test
    fun `concurrent measurements execute in parallel after readiness without serialization`() {
        val coordinator = XrayRuntimeCoordinator(
            prepareAssets = { validReport() },
            setGomobileContext = {},
            initNativeCoreEnv = {}
        )
        coordinator.ensureReady()

        val parallelCount = 3
        val bothInProbeBarrier = CyclicBarrier(parallelCount)
        val pool = Executors.newFixedThreadPool(parallelCount)
        try {
            val futures = (0 until parallelCount).map { idx ->
                pool.submit<Long> {
                    coordinator.runAfterReady {
                        // Deadlocks/times out if runAfterReady holds any lock across block().
                        assertTrue(bothInProbeBarrier.await(5, TimeUnit.SECONDS) >= 0)
                        200L + idx
                    }
                }
            }
            val results = futures.map { it.get(5, TimeUnit.SECONDS) }
            assertEquals(listOf(200L, 201L, 202L), results)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `cancellation during initialization propagates cleanly without poisoning future initialization`() {
        val attempts = AtomicInteger(0)
        val coordinator = XrayRuntimeCoordinator(
            prepareAssets = {
                if (attempts.incrementAndGet() == 1) {
                    throw CancellationException("Caller canceled")
                }
                validReport()
            },
            setGomobileContext = {},
            initNativeCoreEnv = {}
        )

        try {
            coordinator.ensureReady()
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
        }
        assertFalse(coordinator.isReady())

        coordinator.ensureReady()
        assertTrue(coordinator.isReady())
        assertEquals(2, attempts.get())
    }
}
