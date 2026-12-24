package dev.rouzbeh.hybridvpn.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunDescriptorOwnershipTest {

    private class FakeDescriptor(val fd: Int) {
        var closeCount = 0
        var nonblocking = false
        fun close() {
            closeCount++
        }
    }

    private fun newOwner(
        dupAction: (FakeDescriptor) -> FakeDescriptor = { FakeDescriptor(it.fd + 100) },
        nonblockAction: (FakeDescriptor) -> Unit = { it.nonblocking = true },
        detachAction: (FakeDescriptor) -> Int = { it.fd }
    ) = TunSessionOwner(
        closeOriginal = { it.close() },
        duplicateDescriptor = dupAction,
        detachDuplicate = detachAction,
        closeDuplicate = { it.close() },
        borrowDuplicateFd = { it.fd },
        ensureNonblocking = nonblockAction
    )

    @Test
    fun successfulStartupAndCleanTeardownCloseEachDescriptorOnce() {
        val owner = newOwner()
        owner.beginSession(1L)
        val original = FakeDescriptor(10)
        val result = owner.acquireForXray(1L, original)
        assertTrue(result is TunHandoffResult.Acquired)
        val dup = (result as TunHandoffResult.Acquired).descriptor
        assertTrue(dup.nonblocking)
        assertTrue(owner.hasOriginal())
        assertTrue(owner.hasBorrowedDuplicate())
        assertEquals(0, original.closeCount)
        assertEquals(0, dup.closeCount)

        var originalClosedBeforeStop = false
        assertTrue(owner.teardown(1L) {
            originalClosedBeforeStop = original.closeCount == 1 && dup.closeCount == 0
            true
        })
        assertTrue(originalClosedBeforeStop)
        assertEquals(1, original.closeCount)
        assertEquals(1, dup.closeCount)
        assertFalse(owner.hasOriginal())
        assertFalse(owner.hasBorrowedDuplicate())
    }

    @Test
    fun descriptorDuplicationFailureClosesOriginalAndLeavesNoOwner() {
        val owner = newOwner(dupAction = { throw java.io.IOException("dup failed") })
        owner.beginSession(1L)
        val original = FakeDescriptor(11)

        val anyConnectResult = owner.acquireForAnyConnect(1L, original)
        assertEquals(TunHandoffResult.DuplicationFailed, anyConnectResult)
        assertEquals(1, original.closeCount)
        assertFalse(owner.hasOriginal())

        val original2 = FakeDescriptor(12)
        val xrayResult = owner.acquireForXray(1L, original2)
        assertEquals(TunHandoffResult.DuplicationFailed, xrayResult)
        assertEquals(1, original2.closeCount)
        assertFalse(owner.hasOriginal())
    }

    @Test
    fun nativeInitializationFailureReleasesOriginalAndBorrowedDescriptors() {
        val owner = newOwner()
        owner.beginSession(1L)
        val original = FakeDescriptor(13)
        val result = owner.acquireForXray(1L, original) as TunHandoffResult.Acquired

        // Simulate Xray native init returning failure before CONNECTED -> teardown runs.
        assertTrue(owner.teardown(1L) { true })
        assertEquals(1, original.closeCount)
        assertEquals(1, result.descriptor.closeCount)

        // Also verify nonblocking preflight failure cleans up both before native init.
        val failingOwner = newOwner(nonblockAction = { throw IllegalStateException("fcntl failed") })
        failingOwner.beginSession(2L)
        val original2 = FakeDescriptor(14)
        assertEquals(TunHandoffResult.NonblockingPreflightFailed, failingOwner.acquireForXray(2L, original2))
        assertEquals(1, original2.closeCount)
        assertFalse(failingOwner.hasBorrowedDuplicate())
    }

    @Test
    fun nativeExceptionDuringTransferClosesDuplicateAndOriginalExactlyOnce() {
        lateinit var createdDup: FakeDescriptor
        val owner = newOwner(
            dupAction = {
                FakeDescriptor(it.fd + 100).also { d -> createdDup = d }
            },
            detachAction = { throw RuntimeException("detach failed") }
        )
        owner.beginSession(1L)
        val original = FakeDescriptor(15)
        val thrown = runCatching { owner.acquireForAnyConnect(1L, original) }.exceptionOrNull()
        assertTrue(thrown is RuntimeException)
        assertEquals(1, original.closeCount)
        assertEquals(1, createdDup.closeCount)
        assertFalse(owner.hasOriginal())
    }

    @Test
    fun cancellationDuringHandoffRejectsPublicationAndClosesOriginal() {
        val owner = newOwner()
        owner.beginSession(10L)
        owner.markIntentionalDisconnect(10L)
        val original = FakeDescriptor(16)
        assertEquals(TunHandoffResult.RejectedStaleSession, owner.acquireForXray(10L, original))
        assertEquals(1, original.closeCount)
        assertFalse(owner.hasOriginal())
        assertFalse(owner.hasBorrowedDuplicate())
    }

    @Test
    fun repeatedTeardownNeverDoubleClosesDescriptors() {
        val owner = newOwner()
        owner.beginSession(20L)
        val original = FakeDescriptor(17)
        val acquired = owner.acquireForXray(20L, original) as TunHandoffResult.Acquired

        assertTrue(owner.teardown(20L) { true })
        assertTrue(owner.teardown(20L) { true })
        assertTrue(owner.teardown(20L) { true })
        assertEquals(1, original.closeCount)
        assertEquals(1, acquired.descriptor.closeCount)
    }

    @Test
    fun shutdownTimeoutRetainsBorrowedDuplicateUntilNativeEngineFinishes() {
        val owner = newOwner()
        owner.beginSession(30L)
        val original = FakeDescriptor(18)
        val acquired = owner.acquireForXray(30L, original) as TunHandoffResult.Acquired

        // First stop times out (returns false): original is closed to unblock reads,
        // but borrowed duplicate MUST remain open so FD number is not reused prematurely.
        assertFalse(owner.teardown(30L) { false })
        assertEquals(1, original.closeCount)
        assertEquals(0, acquired.descriptor.closeCount)
        assertTrue(owner.hasBorrowedDuplicate())

        // Subsequent successful stop closes the retained duplicate once.
        assertTrue(owner.teardown(30L) { true })
        assertEquals(1, original.closeCount)
        assertEquals(1, acquired.descriptor.closeCount)
        assertFalse(owner.hasBorrowedDuplicate())
    }

    @Test
    fun rapidReconnectClosesPreviousSessionBeforePublishingReplacement() {
        val owner = newOwner()
        owner.beginSession(40L)
        val orig1 = FakeDescriptor(20)
        val dup1 = (owner.acquireForXray(40L, orig1) as TunHandoffResult.Acquired).descriptor

        assertTrue(owner.teardown(40L) { true })
        owner.beginSession(41L)
        val orig2 = FakeDescriptor(21)
        val dup2 = (owner.acquireForAnyConnect(41L, orig2) as TunHandoffResult.Acquired).descriptor

        assertEquals(1, orig1.closeCount)
        assertEquals(1, dup1.closeCount)
        assertEquals(0, orig2.closeCount)
        assertEquals(0, dup2.closeCount)
    }

    @Test
    fun staleCallbacksCannotAcquireOrCloseNewerSession() {
        val owner = newOwner()
        owner.beginSession(50L)
        owner.beginSession(51L)

        val staleOriginal = FakeDescriptor(22)
        assertEquals(TunHandoffResult.RejectedStaleSession, owner.acquireForAnyConnect(50L, staleOriginal))
        assertEquals(1, staleOriginal.closeCount)

        val liveOriginal = FakeDescriptor(23)
        val liveAcquired = owner.acquireForXray(51L, liveOriginal) as TunHandoffResult.Acquired
        assertTrue(owner.teardown(50L) { true })
        assertEquals(0, liveOriginal.closeCount)
        assertEquals(0, liveAcquired.descriptor.closeCount)
    }

    @Test
    fun descriptorNumberReuseAcrossSessionsIsNeverClosedByStaleTeardown() {
        val owner = newOwner(dupAction = { FakeDescriptor(42) })
        owner.beginSession(60L)
        val orig1 = FakeDescriptor(24)
        val dup1 = (owner.acquireForXray(60L, orig1) as TunHandoffResult.Acquired).descriptor
        assertTrue(owner.teardown(60L) { true })
        assertEquals(1, dup1.closeCount)

        owner.beginSession(61L)
        val orig2 = FakeDescriptor(25)
        val dup2 = (owner.acquireForXray(61L, orig2) as TunHandoffResult.Acquired).descriptor
        assertEquals(42, dup2.fd)
        // Re-running teardown for stale session 60 must not touch session 61's fd 42.
        assertTrue(owner.teardown(60L) { true })
        assertEquals(0, dup2.closeCount)
        assertEquals(1, dup1.closeCount)
    }
}
