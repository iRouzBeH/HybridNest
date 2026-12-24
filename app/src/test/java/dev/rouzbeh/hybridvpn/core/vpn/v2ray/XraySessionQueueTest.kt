package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

class XraySessionQueueTest {
    private val tasks = ArrayDeque<Runnable>()
    private val queue = XraySessionQueue(Executor { tasks.addLast(it) })

    @Test
    fun delayedAndDuplicateAcknowledgementsResolveStartupSafely() = runBlocking {
        var onAck: (() -> Unit)? = null
        val attempt = queue.start(1L, { started ->
            onAck = started
            started()
            started()
        }, {})!!
        // Delayed until the executor runs startNative; never published prematurely.
        assertFalse(attempt.isCompleted)
        tasks.removeFirst().run()
        assertTrue(attempt.await())
        // Late duplicate acknowledgement remains harmless.
        onAck!!()
        assertTrue(queue.ownsSession())
    }

    @Test
    fun immediateFailureResolvesFalseAndReleasesOnStop() = runBlocking {
        var released = 0
        val attempt = queue.start(1L, { error("synthetic immediate failure") }, {})!!
        tasks.removeFirst().run()
        assertFalse(attempt.await())
        val stopping = queue.stopThrough(1L) { released++ }
        tasks.removeFirst().run()
        assertTrue(stopping.await())
        assertEquals(1, released)
        assertFalse(queue.ownsSession())
    }

    @Test
    fun cancellationBeforeStartSuppressesLateStartAndBlocksReplacement() = runBlocking {
        var started = false
        var released = 0
        val pending = queue.start(2L, { started = true; it() }, {})!!
        val stopping = queue.stopThrough(2L) { released++ }
        assertFalse(pending.await())
        assertNull(queue.start(3L, { it() }, {}))
        tasks.removeFirst().run()
        assertFalse(started)
        assertFalse(stopping.isCompleted)
        tasks.removeFirst().run()
        assertTrue(stopping.await())
        assertEquals(1, released)
        assertFalse(queue.ownsSession())
    }

    @Test
    fun acknowledgementAfterStopAdmissionCannotPublishReadiness() = runBlocking {
        var received: (() -> Unit)? = null
        val attempt = queue.start(5L, { callback ->
            received = callback
            queue.stopThrough(5L)
            callback()
        }, {})!!
        tasks.removeFirst().run()
        assertFalse(attempt.await())
        received!!()
        assertFalse(attempt.await())
        tasks.removeFirst().run()
        assertFalse(queue.ownsSession())
    }

    @Test
    fun stopTimeoutRetainsBorrowedDescriptorAndBlocksOverlappingStart() = runBlocking {
        var releases = 0
        var stopFails = true
        val attempt = queue.start(1L, { it() }, {
            if (stopFails) error("synthetic shutdown timeout/failure")
        })!!
        tasks.removeFirst().run()
        assertTrue(attempt.await())

        val stopping = queue.stopThrough(1L) { releases++ }
        assertNull(withTimeoutOrNull(10) { stopping.await() })
        assertEquals(0, releases)
        assertNull(queue.start(2L, { it() }, {}))

        tasks.removeFirst().run()
        assertFalse(stopping.await())
        assertEquals(0, releases)
        assertTrue(queue.ownsSession())

        stopFails = false
        val retry = queue.stopThrough(1L)
        tasks.removeFirst().run()
        assertTrue(retry.await())
        assertEquals(1, releases)
        assertFalse(queue.ownsSession())
    }

    @Test
    fun rapidAToBToCReplacementIsolatesStaleCallbacksAndStops() = runBlocking {
        var ackA: (() -> Unit)? = null
        val a = queue.start(10L, { ackA = it; it() }, {})!!
        tasks.removeFirst().run()
        assertTrue(a.await())

        assertTrue(queue.stopThrough(10L).let { d ->
            tasks.removeFirst().run()
            runBlocking { d.await() }
        })

        val b = queue.start(20L, { it() }, {})!!
        tasks.removeFirst().run()
        assertTrue(b.await())

        assertTrue(queue.stopThrough(20L).let { d ->
            tasks.removeFirst().run()
            runBlocking { d.await() }
        })

        // C starts (e.g. WireGuard -> v2rayNG switch); stale ack or stop from A/B cannot affect C.
        val c = queue.start(30L, { it() }, {})!!
        assertFalse(c.isCompleted)
        ackA!!()
        assertFalse(c.isCompleted)
        assertTrue(queue.stopThrough(20L).await())
        assertTrue(queue.ownsSession())
        tasks.removeFirst().run()
        assertTrue(c.await())
    }

    @Test
    fun repeatedStopRetriesRetainSingleReleaseAndInvokeOutsideQueueLock() = runBlocking {
        var releaseCount = 0
        var ownedDuringRelease = true
        var stopFails = true
        val attempt = queue.start(1L, { it() }, {
            if (stopFails) error("synthetic timeout")
        })!!
        tasks.removeFirst().run()
        assertTrue(attempt.await())

        val firstStop = queue.stopThrough(1L) {
            releaseCount++
            ownedDuringRelease = queue.ownsSession()
        }
        repeat(4) {
            queue.stopThrough(1L, null)
        }
        assertEquals(1, tasks.size)
        tasks.removeFirst().run()
        assertFalse(firstStop.await())
        assertEquals(0, releaseCount)
        assertTrue(queue.ownsSession())

        stopFails = false
        val finalStop = queue.stopThrough(1L, null)
        tasks.removeFirst().run()
        assertTrue(finalStop.await())
        assertEquals(1, releaseCount)
        assertFalse(ownedDuringRelease)
        assertFalse(queue.ownsSession())
        assertTrue(queue.start(2L, { it() }, {}) != null)
    }
}
