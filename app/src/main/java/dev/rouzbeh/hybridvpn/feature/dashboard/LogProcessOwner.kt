package dev.rouzbeh.hybridvpn.feature.dashboard

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs a blocking line-oriented subprocess reader with strict single-owner teardown:
 * coroutine cancellation immediately invokes [destroyProcess] once to unblock I/O pipes,
 * and normal completion or errors also guarantee single-shot cleanup.
 */
internal suspend fun readOwnedLogProcess(
    startProcess: () -> Process,
    destroyProcess: (Process) -> Unit,
    onLine: suspend (String) -> Unit
) {
    currentCoroutineContext().ensureActive()
    var process: Process? = null
    val destroyed = AtomicBoolean(false)

    fun destroyOnce() {
        val target = process ?: return
        if (destroyed.compareAndSet(false, true)) {
            destroyProcess(target)
        }
    }

    coroutineScope {
        process = startProcess()
        val ownedProcess = process!!
        if (!isActive) {
            destroyOnce()
            ensureActive()
        }
        val cancellationWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                destroyOnce()
            }
        }
        try {
            ownedProcess.inputStream.bufferedReader().use { reader: BufferedReader ->
                while (isActive) {
                    val line = reader.readLine() ?: break
                    ensureActive()
                    onLine(line)
                }
            }
        } catch (ce: CancellationException) {
            destroyOnce()
            throw ce
        } catch (t: Throwable) {
            destroyOnce()
            if (!isActive) {
                throw CancellationException("Log process cancelled", t)
            }
            throw t
        } finally {
            cancellationWatcher.cancel()
            destroyOnce()
        }
    }
}
