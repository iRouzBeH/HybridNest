package dev.rouzbeh.hybridvpn.service

/**
 * Pure-Kotlin ownership state machine modeling single-owner TUN FileDescriptor
 * lifecycles for AnyConnect (duplicate transferred to JNI worker) and Xray /
 * WireGuard (duplicate retained by service across native startup and stop).
 */
internal sealed interface TunHandoffResult<out D> {
    data class Acquired<D>(val descriptor: D, val nativeFd: Int) : TunHandoffResult<D>
    data object RejectedStaleSession : TunHandoffResult<Nothing>
    data object DuplicationFailed : TunHandoffResult<Nothing>
    data object NonblockingPreflightFailed : TunHandoffResult<Nothing>
}

internal class TunSessionOwner<P, D>(
    private val closeOriginal: (P) -> Unit,
    private val duplicateDescriptor: (P) -> D,
    private val detachDuplicate: (D) -> Int,
    private val closeDuplicate: (D) -> Unit,
    private val borrowDuplicateFd: (D) -> Int,
    private val ensureNonblocking: (D) -> Unit
) {
    private val lock = Any()
    private var activeSessionId: Long = 0L
    private var stoppingSessionId: Long? = null
    private var intentionalDisconnect: Boolean = false
    private var originalTun: P? = null
    private var originalTunSessionId: Long = 0L
    private var borrowedDuplicate: D? = null
    private var borrowedDuplicateSessionId: Long = 0L

    fun beginSession(sessionId: Long) {
        synchronized(lock) {
            activeSessionId = sessionId
            stoppingSessionId = null
            intentionalDisconnect = false
        }
    }

    fun markIntentionalDisconnect(sessionId: Long) {
        synchronized(lock) {
            if (activeSessionId == sessionId) {
                intentionalDisconnect = true
            }
        }
    }

    fun canPublish(forSessionId: Long): Boolean = synchronized(lock) {
        activeSessionId == forSessionId &&
            stoppingSessionId == null &&
            !intentionalDisconnect &&
            originalTun == null
    }

    fun acquireForAnyConnect(
        forSessionId: Long,
        original: P,
        onBeforeTransfer: () -> Unit = {}
    ): TunHandoffResult<D> {
        synchronized(lock) {
            if (!canPublish(forSessionId)) {
                runCatching { closeOriginal(original) }
                return TunHandoffResult.RejectedStaleSession
            }
            val duplicate = try {
                duplicateDescriptor(original)
            } catch (_: Exception) {
                runCatching { closeOriginal(original) }
                return TunHandoffResult.DuplicationFailed
            }
            try {
                onBeforeTransfer()
                val nativeFd = detachDuplicate(duplicate)
                originalTun = original
                originalTunSessionId = forSessionId
                return TunHandoffResult.Acquired(duplicate, nativeFd)
            } catch (t: Throwable) {
                runCatching { closeDuplicate(duplicate) }
                runCatching { closeOriginal(original) }
                throw t
            }
        }
    }

    fun acquireForXray(
        forSessionId: Long,
        original: P,
        onBeforePublish: () -> Unit = {}
    ): TunHandoffResult<D> {
        synchronized(lock) {
            if (!canPublish(forSessionId)) {
                runCatching { closeOriginal(original) }
                return TunHandoffResult.RejectedStaleSession
            }
            val duplicate = try {
                duplicateDescriptor(original)
            } catch (_: Exception) {
                runCatching { closeOriginal(original) }
                return TunHandoffResult.DuplicationFailed
            }
            try {
                ensureNonblocking(duplicate)
            } catch (_: Exception) {
                runCatching { closeDuplicate(duplicate) }
                runCatching { closeOriginal(original) }
                return TunHandoffResult.NonblockingPreflightFailed
            }
            try {
                onBeforePublish()
                val fd = borrowDuplicateFd(duplicate)
                originalTun = original
                originalTunSessionId = forSessionId
                borrowedDuplicate = duplicate
                borrowedDuplicateSessionId = forSessionId
                return TunHandoffResult.Acquired(duplicate, fd)
            } catch (t: Throwable) {
                runCatching { closeDuplicate(duplicate) }
                runCatching { closeOriginal(original) }
                throw t
            }
        }
    }

    /**
     * Releases the Android TUN immediately so blocked reads unblock, while
     * holding the borrowed Xray duplicate until [stopEngine] finishes.
     * Idempotent across repeated teardown calls.
     */
    fun teardown(forSessionId: Long, stopEngine: () -> Boolean): Boolean {
        val originalToClose: P?
        val duplicateToClose: D?
        val duplicateOwnerSessionId: Long
        synchronized(lock) {
            val ownsOriginal = originalTun != null && originalTunSessionId <= forSessionId
            val ownsDuplicate = borrowedDuplicate != null && borrowedDuplicateSessionId <= forSessionId
            if (!ownsOriginal && !ownsDuplicate) {
                return true
            }
            if (stoppingSessionId == forSessionId) {
                return false
            }
            stoppingSessionId = forSessionId
            if (ownsOriginal) {
                originalToClose = originalTun
                originalTun = null
                originalTunSessionId = 0L
            } else {
                originalToClose = null
            }
            if (ownsDuplicate) {
                duplicateToClose = borrowedDuplicate
                duplicateOwnerSessionId = borrowedDuplicateSessionId
                borrowedDuplicate = null
                borrowedDuplicateSessionId = 0L
            } else {
                duplicateToClose = null
                duplicateOwnerSessionId = 0L
            }
        }
        if (originalToClose != null) {
            runCatching { closeOriginal(originalToClose) }
        }
        val stopped = try {
            stopEngine()
        } catch (_: Throwable) {
            false
        }
        if (stopped && duplicateToClose != null) {
            runCatching { closeDuplicate(duplicateToClose) }
        } else if (!stopped && duplicateToClose != null) {
            // Retain ownership on shutdown timeout so FD number cannot be reused
            // while native code may still reference it.
            synchronized(lock) {
                if (borrowedDuplicate == null) {
                    borrowedDuplicate = duplicateToClose
                    borrowedDuplicateSessionId = duplicateOwnerSessionId
                }
            }
        }
        synchronized(lock) {
            if (stoppingSessionId == forSessionId) {
                stoppingSessionId = null
            }
        }
        return stopped
    }

    fun hasOriginal(): Boolean = synchronized(lock) { originalTun != null }
    fun hasBorrowedDuplicate(): Boolean = synchronized(lock) { borrowedDuplicate != null }
}
