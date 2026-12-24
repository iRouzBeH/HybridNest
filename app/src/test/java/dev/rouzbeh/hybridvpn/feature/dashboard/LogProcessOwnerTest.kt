package dev.rouzbeh.hybridvpn.feature.dashboard

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class LogProcessOwnerTest {

    private class FakeStreamProcess(
        private val input: InputStream,
        private val destroyCount: AtomicInteger = AtomicInteger(0),
        private val onDestroy: () -> Unit = {}
    ) : Process() {
        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getInputStream(): InputStream = input
        override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun waitFor(): Int = 0
        override fun exitValue(): Int = 0
        override fun destroy() {
            destroyCount.incrementAndGet()
            onDestroy()
        }
    }

    @Test
    fun `cancellation immediately destroys blocked log process exactly once`() = runBlocking {
        val pipeOut = PipedOutputStream()
        val pipeIn = PipedInputStream(pipeOut)
        pipeOut.write("first line\n".toByteArray())
        pipeOut.flush()

        val firstLineSeen = CountDownLatch(1)
        val destroyedLatch = CountDownLatch(1)
        val destroyCalls = AtomicInteger(0)

        val proc = FakeStreamProcess(
            input = pipeIn,
            destroyCount = destroyCalls,
            onDestroy = {
                try {
                    pipeOut.close()
                } catch (_: Throwable) {}
                try {
                    pipeIn.close()
                } catch (_: Throwable) {}
                destroyedLatch.countDown()
            }
        )

        val lines = mutableListOf<String>()
        val job = launch(Dispatchers.IO) {
            readOwnedLogProcess(
                startProcess = { proc },
                destroyProcess = { p -> p.destroy() }
            ) { line ->
                lines.add(line)
                firstLineSeen.countDown()
            }
        }

        assertTrue(firstLineSeen.await(2, TimeUnit.SECONDS))
        delay(20)
        job.cancel()
        assertTrue(destroyedLatch.await(2, TimeUnit.SECONDS))
        job.join()

        assertEquals(listOf("first line"), lines)
        assertEquals(1, destroyCalls.get())
    }

    @Test
    fun `normal completion and stream errors destroy process once`() = runBlocking {
        val normalDestroy = AtomicInteger(0)
        val normalProc = FakeStreamProcess(
            input = ByteArrayInputStream("alpha\nbeta\n".toByteArray()),
            destroyCount = normalDestroy
        )
        val seen = mutableListOf<String>()
        readOwnedLogProcess(
            startProcess = { normalProc },
            destroyProcess = { p -> p.destroy() }
        ) { line ->
            seen.add(line)
        }
        assertEquals(listOf("alpha", "beta"), seen)
        assertEquals(1, normalDestroy.get())

        val errorDestroy = AtomicInteger(0)
        val failingInput = object : InputStream() {
            override fun read(): Int = throw IOException("broken pipe")
        }
        val failingProc = FakeStreamProcess(input = failingInput, destroyCount = errorDestroy)
        try {
            readOwnedLogProcess(
                startProcess = { failingProc },
                destroyProcess = { p -> p.destroy() }
            ) {}
            fail("Expected IOException when process fails while active")
        } catch (_: IOException) {
            // Expected
        }
        assertEquals(1, errorDestroy.get())
    }

    @Test
    fun `pre-cancelled coroutine does not start process`() = runBlocking {
        val startCalls = AtomicInteger(0)
        val cancelled = AtomicBoolean(false)
        val job = launch {
            kotlinx.coroutines.CoroutineScope(coroutineContext).coroutineContext[kotlinx.coroutines.Job]?.cancel()
            try {
                readOwnedLogProcess(
                    startProcess = {
                        startCalls.incrementAndGet()
                        FakeStreamProcess(ByteArrayInputStream(ByteArray(0)))
                    },
                    destroyProcess = { p -> p.destroy() }
                ) {}
            } catch (_: CancellationException) {
                cancelled.set(true)
            }
        }
        job.join()
        assertTrue(cancelled.get())
        assertEquals(0, startCalls.get())
    }
}
