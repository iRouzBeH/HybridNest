package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import android.content.Context
import android.util.Log
import go.Seq
import kotlinx.coroutines.CancellationException
import libv2ray.Libv2ray
import java.io.File
import java.util.concurrent.CountDownLatch

class XrayRuntimeInitializationException(
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

/**
 * Single-flight, recoverable coordinator for Xray asset preparation and native runtime init.
 * Keeps all blocking I/O and JNI initialization outside [stateLock].
 */
internal class XrayRuntimeCoordinator(
    private val prepareAssets: (((String) -> Unit)?) -> XrayAssetPreparationReport,
    private val setGomobileContext: () -> Unit,
    private val initNativeCoreEnv: () -> Unit,
    private val readCoreVersion: () -> String? = { null },
    private val logInfo: (String) -> Unit = {},
    private val logWarn: (String, Throwable?) -> Unit = { _, _ -> }
) {
    private val stateLock = Any()

    @Volatile
    private var ready: Boolean = false
    private var inFlight: Attempt? = null

    private class Attempt {
        val done = CountDownLatch(1)

        @Volatile
        var failure: Throwable? = null
    }

    fun isReady(): Boolean = ready

    fun ensureReady(onDiagnostic: ((String) -> Unit)? = null) {
        if (ready) return

        var leaderAttempt: Attempt? = null
        var waiterAttempt: Attempt? = null

        synchronized(stateLock) {
            if (ready) return
            val existing = inFlight
            if (existing != null) {
                waiterAttempt = existing
            } else {
                val created = Attempt()
                inFlight = created
                leaderAttempt = created
            }
        }

        val waiter = waiterAttempt
        if (waiter != null) {
            try {
                waiter.done.await()
            } catch (ie: InterruptedException) {
                Thread.currentThread().interrupt()
                throw CancellationException("Interrupted while awaiting Xray runtime initialization")
                    .apply { initCause(ie) }
            }
            waiter.failure?.let { throw it }
            if (!ready) {
                throw XrayRuntimeInitializationException("Xray runtime initialization did not complete")
            }
            return
        }

        val leader = leaderAttempt!!
        try {
            prepareAssets(onDiagnostic)
            setGomobileContext()
            initNativeCoreEnv()
            val version = runCatching { readCoreVersion() }.getOrNull()
            if (!version.isNullOrBlank()) {
                logInfo("Xray version: $version")
            }
            synchronized(stateLock) {
                ready = true
                inFlight = null
            }
        } catch (t: Throwable) {
            val publishedError = when (t) {
                is CancellationException -> t
                is XrayRuntimeInitializationException -> t
                else -> XrayRuntimeInitializationException(
                    "Xray runtime initialization failed: ${t.javaClass.simpleName}",
                    t
                )
            }
            if (publishedError !is CancellationException) {
                logWarn("Xray runtime initialization failed (${t.javaClass.simpleName})", null)
            }
            synchronized(stateLock) {
                ready = false
                inFlight = null
                leader.failure = publishedError
            }
            throw publishedError
        } finally {
            leader.done.countDown()
        }
    }

    fun <T> runAfterReady(onDiagnostic: ((String) -> Unit)? = null, block: () -> T): T {
        ensureReady(onDiagnostic)
        if (Thread.currentThread().isInterrupted) {
            throw CancellationException("Operation interrupted after Xray runtime initialization")
        }
        return block()
    }
}

/**
 * Process-scoped owner for Xray runtime readiness shared by VPN startup and delay probes.
 */
object XrayRuntimeInitializer {
    private const val TAG = "XrayRuntimeInitializer"

    private val coordinatorLock = Any()

    @Volatile
    private var coordinator: XrayRuntimeCoordinator? = null

    fun isReady(): Boolean = coordinator?.isReady() == true

    private fun getOrCreateCoordinator(context: Context): XrayRuntimeCoordinator {
        coordinator?.let { return it }
        val appContext = context.applicationContext
        return synchronized(coordinatorLock) {
            coordinator ?: XrayRuntimeCoordinator(
                prepareAssets = { onLog ->
                    XrayAssetPreparer.prepareFromApk(
                        targetDir = appContext.filesDir,
                        baseApk = File(appContext.applicationInfo.sourceDir),
                        onLog = onLog
                    )
                },
                setGomobileContext = { Seq.setContext(appContext) },
                initNativeCoreEnv = { Libv2ray.initCoreEnv(appContext.filesDir.absolutePath, "") },
                readCoreVersion = { Libv2ray.checkVersionX() },
                logInfo = { msg -> Log.i(TAG, msg) },
                logWarn = { msg, err -> Log.w(TAG, msg, err) }
            ).also { coordinator = it }
        }
    }

    fun ensureReady(context: Context, onDiagnostic: ((String) -> Unit)? = null) {
        getOrCreateCoordinator(context).ensureReady(onDiagnostic)
    }

    fun <T> runAfterReady(
        context: Context,
        onDiagnostic: ((String) -> Unit)? = null,
        block: () -> T
    ): T {
        return getOrCreateCoordinator(context).runAfterReady(onDiagnostic, block)
    }
}
