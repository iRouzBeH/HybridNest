package dev.rouzbeh.hybridvpn.feature.dashboard

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.rouzbeh.hybridvpn.data.local.AppDatabase
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SubscriptionGroupTransactionTest {
    private val endpoint = "https://fixture.invalid/subscription"
    private val group = "sub:$endpoint"
    private val retained = VpnProfile(2, "retained", "v2rayNG", "synthetic:retained", group, endpoint)
    private val removed = retained.copy(id = 1, serverAddress = "synthetic:removed", isActive = true)
    private val unrelated = retained.copy(id = 3, username = "sub:https://unrelated.invalid")
    private val candidates = listOf(
        ParsedSubscriptionItem("updated", retained.serverAddress, false),
        ParsedSubscriptionItem("insert", "synthetic:inserted", false),
        ParsedSubscriptionItem("insert failure", "synthetic:reject", false)
    )

    @Test
    fun sqliteTriggerRollsBackDeletesUpdatesAndEarlierInserts() = runBlocking {
        withDatabase { db ->
            db.openHelper.writableDatabase.execSQL(
                """
                CREATE TRIGGER reject_refresh BEFORE INSERT ON vpn_profiles
                WHEN NEW.serverAddress = 'synthetic:reject'
                BEGIN SELECT RAISE(ABORT, 'synthetic insert failure'); END
                """.trimIndent()
            )
            val result = runCatching { refresh(db) }
            assertTrue(result.isFailure)
            assertRestored(db)
        }
    }

    @Test
    fun cancellationAfterWritesRestoresSelectionAndOriginalRows() = runBlocking {
        withDatabase { db ->
            var cancellationChecks = 0
            val result = runCatching { refresh(db) { ++cancellationChecks >= 2 } }
            assertTrue(result.exceptionOrNull() is CancellationException)
            assertEquals(2, cancellationChecks)
            assertRestored(db)
        }
    }

    @Test
    fun deletedGroupCannotBeResurrectedByLateResult() = runBlocking {
        withDatabase { db ->
            db.vpnProfileDao().deleteProfiles(listOf(removed, retained))
            assertNull(refresh(db))
            assertTrue(db.vpnProfileDao().getSubscriptionGroup(group).isEmpty())
            assertEquals(unrelated, db.vpnProfileDao().getProfileById(unrelated.id))
        }
    }

    @Test
    fun committedRefreshResetsRetainedPingsAndRollbackPreservesThem() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.vpnProfileDao()
            val activeRetained = retained.copy(id = 10, serverAddress = "synthetic:active", isActive = true, ping = 70L)
            val failedRetained = retained.copy(id = 11, serverAddress = "synthetic:failed", isActive = false, ping = -1L)
            listOf(activeRetained, failedRetained).forEach { dao.insertProfile(it) }

            val triggerSql =
                """
                CREATE TRIGGER reject_ping_refresh BEFORE INSERT ON vpn_profiles
                WHEN NEW.serverAddress = 'synthetic:reject'
                BEGIN SELECT RAISE(ABORT, 'synthetic insert failure'); END
                """.trimIndent()
            db.openHelper.writableDatabase.execSQL(triggerSql)

            val failingCandidates = listOf(
                ParsedSubscriptionItem("active-updated", activeRetained.serverAddress, false),
                ParsedSubscriptionItem("failed-updated", failedRetained.serverAddress, false),
                ParsedSubscriptionItem("insert-failure", "synthetic:reject", false)
            )
            val rolledBack = runCatching {
                db.replaceSubscriptionGroup(group, listOf(activeRetained, failedRetained), endpoint, failingCandidates, "", { false }, { false })
            }
            assertTrue(rolledBack.isFailure)
            assertEquals(70L, dao.getProfileById(activeRetained.id)?.ping)
            assertEquals(-1L, dao.getProfileById(failedRetained.id)?.ping)
            assertEquals(true, dao.getProfileById(activeRetained.id)?.isActive)
            assertEquals(false, dao.getProfileById(failedRetained.id)?.isActive)

            db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_ping_refresh")
            val validCandidates = listOf(
                ParsedSubscriptionItem("active-updated", activeRetained.serverAddress, false),
                ParsedSubscriptionItem("failed-updated", failedRetained.serverAddress, false)
            )
            val committed = db.replaceSubscriptionGroup(
                group, listOf(activeRetained, failedRetained), endpoint, validCandidates, "", { false }, { false }
            )
            assertTrue(committed != null)
            val afterActive = dao.getProfileById(activeRetained.id)
            val afterFailed = dao.getProfileById(failedRetained.id)
            assertEquals(0L, afterActive?.ping)
            assertEquals(true, afterActive?.isActive)
            assertEquals(0L, afterFailed?.ping)
            assertEquals(false, afterFailed?.isActive)
        } finally {
            db.close()
        }
    }

    private suspend fun refresh(db: AppDatabase, cancelled: () -> Boolean = { false }) =
        db.replaceSubscriptionGroup(group, listOf(removed, retained), endpoint, candidates, "", { false }, cancelled)

    private suspend fun assertRestored(db: AppDatabase) {
        val dao = db.vpnProfileDao()
        assertEquals(listOf(removed, retained), dao.getSubscriptionGroup(group))
        assertEquals(unrelated, dao.getProfileById(unrelated.id))
        assertEquals(removed, dao.getActiveProfileSnapshot())
    }

    private suspend fun withDatabase(block: suspend (AppDatabase) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.vpnProfileDao()
            listOf(removed, retained, unrelated).forEach { dao.insertProfile(it) }
            block(db)
        } finally {
            db.close()
        }
    }
}
