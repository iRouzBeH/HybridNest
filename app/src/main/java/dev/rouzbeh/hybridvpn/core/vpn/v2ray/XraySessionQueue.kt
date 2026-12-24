package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import java.util.concurrent.Executor

/** Serializes native Xray calls and retains an unfinished controller across stop timeouts. */
internal class XraySessionQueue(private val executor: Executor) {
    private class Session(
        val id: Long,
        val stopNative: () -> Unit
    ) {
        val startup = CompletableDeferred<Boolean>()
        var stopping: CompletableDeferred<Boolean>? = null
        val releases = mutableListOf<() -> Unit>()
    }

    private val lock = Any()
    private var current: Session? = null

    fun ownsSession(): Boolean = synchronized(lock) { current != null }

    fun start(id: Long, startNative: (() -> Unit) -> Unit, stopNative: () -> Unit): Deferred<Boolean>? =
        synchronized(lock) {
            if (current != null) return null
            val session = Session(id, stopNative)
            current = session
            executor.execute {
                if (!synchronized(lock) { session.stopping != null }) {
                    try {
                        startNative {
                            synchronized(lock) {
                                if (current === session && session.stopping == null) {
                                    session.startup.complete(true)
                                }
                            }
                        }
                    } catch (_: Throwable) {
                        session.startup.complete(false)
                    }
                }
                session.startup.complete(false)
            }
            session.startup
        }

    fun stopThrough(id: Long, release: (() -> Unit)? = null): Deferred<Boolean> = synchronized(lock) {
        val session = current
        if (session == null || session.id > id) {
            release?.let { runCatching(it) }
            return CompletableDeferred(true)
        }
        if (release != null) {
            session.releases.add(release)
        }
        session.startup.complete(false)
        session.stopping?.let { return it }

        val completion = CompletableDeferred<Boolean>()
        session.stopping = completion
        executor.execute {
            try {
                session.stopNative()
            } catch (_: Throwable) {
                synchronized(lock) {
                    session.stopping = null
                    completion.complete(false)
                }
                return@execute
            }
            val toRelease = synchronized(lock) {
                val pending = session.releases.toList()
                session.releases.clear()
                current = null
                pending
            }
            toRelease.forEach { runCatching(it) }
            completion.complete(true)
        }
        completion
    }
}
