package dev.rouzbeh.hybridvpn.core.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class SplitTunnelProfileStoreTest {

    private class InMemorySplitTunnelStore(
        var failNextCommit: Boolean = false
    ) : SplitTunnelKeyValueStore {
        private val map = LinkedHashMap<String, Any?>()

        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            map[key] as? Boolean ?: defaultValue

        override fun getLong(key: String, defaultValue: Long): Long =
            map[key] as? Long ?: defaultValue

        override fun getString(key: String, defaultValue: String?): String? =
            map[key] as? String ?: defaultValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String): Set<String> =
            (map[key] as? Set<String>)?.toSet() ?: emptySet()

        override fun contains(key: String): Boolean = map.containsKey(key)

        override fun commitTransaction(block: SplitTunnelTransaction.() -> Unit): Boolean {
            if (failNextCommit) {
                failNextCommit = false
                return false
            }
            val staged = LinkedHashMap<String, Any?>()
            val tx = object : SplitTunnelTransaction {
                override fun putBoolean(key: String, value: Boolean) {
                    staged[key] = value
                }

                override fun putLong(key: String, value: Long) {
                    staged[key] = value
                }

                override fun putString(key: String, value: String) {
                    staged[key] = value
                }

                override fun putStringSet(key: String, values: Set<String>) {
                    staged[key] = HashSet(values)
                }
            }
            tx.block()
            map.putAll(staged)
            return true
        }

        fun seedRaw(key: String, value: Any?) {
            map[key] = value
        }
    }

    private val ownPkg = "dev.rouzbeh.hybridvpn"
    private val installed = setOf(
        ownPkg,
        "org.telegram.messenger",
        "com.android.chrome",
        "com.google.android.apps.maps",
        "ir.divar"
    )

    @Test
    fun `profile serialization round-trips multiple profiles and independent selections`() {
        val state = SplitTunnelState(
            schemaVersion = 1,
            isEnabled = true,
            activeProfileId = "id-gaming",
            profiles = listOf(
                SplitTunnelProfile(
                    id = "id-iran",
                    name = "Iranian Apps",
                    mode = RoutingPolicy.Mode.BYPASS,
                    packages = setOf("ir.divar"),
                    createdAtMs = 1000L,
                    updatedAtMs = 1100L
                ),
                SplitTunnelProfile(
                    id = "id-gaming",
                    name = "Gaming",
                    mode = RoutingPolicy.Mode.ALLOW,
                    packages = setOf("org.telegram.messenger", "com.android.chrome"),
                    createdAtMs = 2000L,
                    updatedAtMs = 2200L
                )
            )
        )

        val json = SplitTunnelStoreCodec.encode(state)
        val decoded = SplitTunnelStoreCodec.decode(json, ownPkg)
        assertTrue(decoded is SplitTunnelStoreCodec.DecodeResult.Success)
        val restored = (decoded as SplitTunnelStoreCodec.DecodeResult.Success).state
        assertEquals(state, restored)

        // Editing one profile never mutates another
        val edited = SplitTunnelProfileOperations.editProfileSelections(
            state = restored,
            profileId = "id-iran",
            mode = RoutingPolicy.Mode.ALLOW,
            packages = setOf("ir.divar", "com.google.android.apps.maps", ownPkg),
            installedPackages = installed,
            ownPackageName = ownPkg,
            nowMs = 3000L
        ) as SplitTunnelOperationResult.Success

        assertFalse("Editing inactive profile must not mark effective routing changed", edited.effectiveRoutingChanged)
        val iran = edited.state.profiles.first { it.id == "id-iran" }
        val gaming = edited.state.profiles.first { it.id == "id-gaming" }
        assertEquals(RoutingPolicy.Mode.ALLOW, iran.mode)
        assertEquals(setOf("ir.divar", "com.google.android.apps.maps"), iran.packages)
        assertEquals(RoutingPolicy.Mode.ALLOW, gaming.mode)
        assertEquals(setOf("org.telegram.messenger", "com.android.chrome"), gaming.packages)
    }

    @Test
    fun `name validation enforces trimmed non-empty max-40 chars and case-insensitive uniqueness under Turkish locale`() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            val existing = listOf(
                SplitTunnelProfile(
                    id = "p1",
                    name = "IRANIAN APPS",
                    mode = RoutingPolicy.Mode.BYPASS,
                    packages = setOf("ir.divar")
                )
            )

            assertEquals(SplitTunnelError.NAME_BLANK, SplitTunnelProfileOperations.validateProfileName("   \n ", existing))
            assertEquals(
                SplitTunnelError.NAME_TOO_LONG,
                SplitTunnelProfileOperations.validateProfileName("A".repeat(41), existing)
            )
            assertNull(SplitTunnelProfileOperations.validateProfileName("A".repeat(40), existing))
            assertEquals(
                SplitTunnelError.NAME_DUPLICATE,
                SplitTunnelProfileOperations.validateProfileName("  iranian apps  ", existing)
            )
            // Renaming the same profile to different casing of its own name is allowed
            assertNull(
                SplitTunnelProfileOperations.validateProfileName("Iranian Apps", existing, excludeProfileId = "p1")
            )
        } finally {
            Locale.setDefault(prev)
        }
    }

    @Test
    fun `previously copied profiles keep stable identity and independent selections through persistence`() {
        val store = InMemorySplitTunnelStore()
        val engine = SplitTunnelRepositoryEngine(store, ownPkg)
        val original = SplitTunnelProfile("original", "Gaming", RoutingPolicy.Mode.ALLOW, setOf("com.android.chrome"))
        val copy = SplitTunnelProfile("copy", "Gaming (Copy)", RoutingPolicy.Mode.ALLOW, setOf("com.android.chrome"))
        val committed = engine.commitState(SplitTunnelState(isEnabled = true, activeProfileId = original.id, profiles = listOf(original, copy)))
                as SplitTunnelCommitResult.Success
        val renamed = SplitTunnelProfileOperations.renameProfile(committed.state, copy.id, "Travel")
                as SplitTunnelOperationResult.Success
        assertFalse(renamed.effectiveRoutingChanged)
        engine.commitState(renamed.state)

        val restored = engine.readState()
        assertEquals(original.id, restored.activeProfileId)
        assertEquals(original, restored.profiles.first())
        assertEquals(copy.id, restored.profiles.last().id)
        assertEquals("Travel", restored.profiles.last().name)
        assertEquals(copy.packages, restored.profiles.last().packages)
    }

    @Test
    fun `legacy migration handles enabled, disabled, fresh install, empty enabled recovery, and idempotency`() {
        // 1. Enabled non-empty BYPASS -> Default profile, preserves packages & excludes self
        val storeEnabled = InMemorySplitTunnelStore()
        storeEnabled.seedRaw(SplitTunnelRepositoryEngine.KEY_PER_APP_ENABLED, true)
        storeEnabled.seedRaw(SplitTunnelRepositoryEngine.KEY_BYPASS_MODE, true)
        storeEnabled.seedRaw(SplitTunnelRepositoryEngine.KEY_SELECTED_APPS, setOf("ir.divar", ownPkg))
        storeEnabled.seedRaw(SplitTunnelRepositoryEngine.KEY_ROUTING_REVISION, 5L)

        val engineEnabled = SplitTunnelRepositoryEngine(
            store = storeEnabled,
            ownPackageName = ownPkg,
            nowMs = { 1000L },
            idGenerator = { "migrated-uuid" }
        )
        val migrated1 = engineEnabled.migrateIfNeeded()
        assertTrue(migrated1.isEnabled)
        assertEquals("migrated-uuid", migrated1.activeProfileId)
        assertEquals(1, migrated1.profiles.size)
        assertEquals("Default", migrated1.profiles.single().name)
        assertEquals(RoutingPolicy.Mode.BYPASS, migrated1.profiles.single().mode)
        assertEquals(setOf("ir.divar"), migrated1.profiles.single().packages)
        assertEquals(5L, storeEnabled.getLong(SplitTunnelRepositoryEngine.KEY_ROUTING_REVISION, 0L))

        // Idempotent second call must not create another profile
        val migrated1Again = engineEnabled.migrateIfNeeded()
        assertEquals(migrated1, migrated1Again)
        assertEquals(1, migrated1Again.profiles.size)

        // 2. Disabled non-empty ALLOW -> preserves Default profile in disabled (Global) state
        val storeDisabled = InMemorySplitTunnelStore()
        storeDisabled.seedRaw(SplitTunnelRepositoryEngine.KEY_PER_APP_ENABLED, false)
        storeDisabled.seedRaw(SplitTunnelRepositoryEngine.KEY_BYPASS_MODE, false)
        storeDisabled.seedRaw(SplitTunnelRepositoryEngine.KEY_SELECTED_APPS, setOf("com.android.chrome"))
        val engineDisabled = SplitTunnelRepositoryEngine(storeDisabled, ownPkg, { 1000L }, { "m2" })
        val migratedDisabled = engineDisabled.migrateIfNeeded()
        assertFalse(migratedDisabled.isEnabled)
        assertEquals("m2", migratedDisabled.activeProfileId)
        assertEquals(1, migratedDisabled.profiles.size)
        assertEquals(RoutingPolicy.Mode.ALLOW, migratedDisabled.profiles.single().mode)

        // 3. Fresh install (disabled + empty) -> Global Mode with 0 profiles
        val storeFresh = InMemorySplitTunnelStore()
        val engineFresh = SplitTunnelRepositoryEngine(storeFresh, ownPkg, { 1000L }, { "m3" })
        val migratedFresh = engineFresh.migrateIfNeeded()
        assertFalse(migratedFresh.isEnabled)
        assertNull(migratedFresh.activeProfileId)
        assertTrue(migratedFresh.profiles.isEmpty())

        // 4. Legacy enabled ALLOW with empty selections -> preserves recovery, never widens to Global
        val storeEmptyAllow = InMemorySplitTunnelStore()
        storeEmptyAllow.seedRaw(SplitTunnelRepositoryEngine.KEY_PER_APP_ENABLED, true)
        storeEmptyAllow.seedRaw(SplitTunnelRepositoryEngine.KEY_BYPASS_MODE, false)
        storeEmptyAllow.seedRaw(SplitTunnelRepositoryEngine.KEY_SELECTED_APPS, emptySet<String>())
        val engineEmptyAllow = SplitTunnelRepositoryEngine(storeEmptyAllow, ownPkg, { 1000L }, { "m4" })
        val migratedEmptyAllow = engineEmptyAllow.migrateIfNeeded()
        assertTrue(migratedEmptyAllow.isEnabled)
        assertNull(migratedEmptyAllow.activeProfileId)
        assertTrue(migratedEmptyAllow.profiles.isEmpty())
        assertNotNull(migratedEmptyAllow.legacyRecovery)
        val snapshot = engineEmptyAllow.snapshotRoutingPolicy()
        assertTrue(snapshot.enabled)
        assertEquals(RoutingPolicy.Mode.ALLOW, snapshot.mode)
        assertTrue(snapshot.packages.isEmpty())
        assertTrue(RoutingPolicyResolver.resolveForTunnelStart(snapshot, installed) is RoutingDecision.Refused)
    }

    @Test
    fun `corrupt or unsupported JSON recovers from legacy keys without overwriting stored data`() {
        val store = InMemorySplitTunnelStore()
        val corruptJson = "{not-valid-json"
        store.seedRaw(SplitTunnelRepositoryEngine.KEY_SPLIT_PROFILES_V1, corruptJson)
        store.seedRaw(SplitTunnelRepositoryEngine.KEY_SPLIT_PROFILES_MIGRATED_V1, true)
        store.seedRaw(SplitTunnelRepositoryEngine.KEY_PER_APP_ENABLED, true)
        store.seedRaw(SplitTunnelRepositoryEngine.KEY_BYPASS_MODE, false)
        store.seedRaw(SplitTunnelRepositoryEngine.KEY_SELECTED_APPS, setOf("org.telegram.messenger"))
        store.seedRaw(SplitTunnelRepositoryEngine.KEY_ROUTING_REVISION, 9L)

        val engine = SplitTunnelRepositoryEngine(store, ownPkg, { 5000L }, { "recovered-id" })
        val recovered = engine.readState()
        assertTrue(recovered.isEnabled)
        assertEquals(RoutingPolicy.Mode.ALLOW, recovered.activeProfile?.mode)
        assertEquals(setOf("org.telegram.messenger"), recovered.activeProfile?.packages)
        // Corrupt raw key must NOT be overwritten with an empty default
        assertEquals(corruptJson, store.getString(SplitTunnelRepositoryEngine.KEY_SPLIT_PROFILES_V1, null))

        // Unsupported schemaVersion also triggers safe legacy recovery
        store.seedRaw(SplitTunnelRepositoryEngine.KEY_SPLIT_PROFILES_V1, """{"schemaVersion":99,"isEnabled":false,"profiles":[]}""")
        val unsupportedRecovered = engine.readState()
        assertTrue(unsupportedRecovered.isEnabled)
        assertEquals(setOf("org.telegram.messenger"), unsupportedRecovered.activeProfile?.packages)
    }

    @Test
    fun `deleting active vs inactive profiles enforces confirmation and never silently switches to another profile`() {
        val state = SplitTunnelState(
            isEnabled = true,
            activeProfileId = "p1",
            profiles = listOf(
                SplitTunnelProfile("p1", "Work", RoutingPolicy.Mode.ALLOW, setOf("com.android.chrome")),
                SplitTunnelProfile("p2", "Iranian Apps", RoutingPolicy.Mode.BYPASS, setOf("ir.divar"))
            )
        )

        // Inactive delete succeeds without confirmation and does not affect routing
        val inactiveDelete = SplitTunnelProfileOperations.deleteProfile(state, "p2", confirmActiveDeletion = false)
            as SplitTunnelOperationResult.Success
        assertFalse(inactiveDelete.effectiveRoutingChanged)
        assertEquals(1, inactiveDelete.state.profiles.size)
        assertEquals("p1", inactiveDelete.state.activeProfileId)
        assertTrue(inactiveDelete.state.isEnabled)

        // Active delete without confirmation is rejected
        val unconfirmedActive = SplitTunnelProfileOperations.deleteProfile(state, "p1", confirmActiveDeletion = false)
            as SplitTunnelOperationResult.Failure
        assertEquals(SplitTunnelError.ACTIVE_PROFILE_DELETE_REQUIRES_CONFIRMATION, unconfirmedActive.error)

        // Confirmed active delete transitions explicitly to Global Mode, never activating p2
        val confirmedActive = SplitTunnelProfileOperations.deleteProfile(state, "p1", confirmActiveDeletion = true)
            as SplitTunnelOperationResult.Success
        assertTrue(confirmedActive.effectiveRoutingChanged)
        assertFalse(confirmedActive.state.isEnabled)
        assertNull(confirmedActive.state.activeProfileId)
        assertEquals(listOf("p2"), confirmedActive.state.profiles.map { it.id })
    }

    @Test
    fun `routing_revision increments only on effective routing changes and failed writes do not advance state`() {
        val store = InMemorySplitTunnelStore()
        val engine = SplitTunnelRepositoryEngine(store, ownPkg, { 100L }, { "id-1" })

        val p1 = SplitTunnelProfile("id-1", "Work", RoutingPolicy.Mode.ALLOW, setOf("com.android.chrome"))
        val p2 = SplitTunnelProfile("id-2", "Iran", RoutingPolicy.Mode.BYPASS, setOf("ir.divar"))

        // Initial commit enabling p1 -> rev 1
        val c1 = engine.commitState(
            SplitTunnelState(isEnabled = true, activeProfileId = "id-1", profiles = listOf(p1, p2))
        ) as SplitTunnelCommitResult.Success
        assertTrue(c1.revisionBumped)
        assertEquals(1L, c1.revision)

        // Renaming active profile -> effective routing unchanged -> rev stays 1
        val renamed = SplitTunnelProfileOperations.renameProfile(c1.state, "id-1", "Office") as SplitTunnelOperationResult.Success
        val c2 = engine.commitState(renamed.state) as SplitTunnelCommitResult.Success
        assertFalse(c2.revisionBumped)
        assertEquals(1L, c2.revision)

        // Activating p2 -> rev bumps to 2 and legacy keys stay synchronized
        val activated = SplitTunnelProfileOperations.activateProfile(c2.state, "id-2", installed, ownPkg) as SplitTunnelOperationResult.Success
        val c4 = engine.commitState(activated.state) as SplitTunnelCommitResult.Success
        assertTrue(c4.revisionBumped)
        assertEquals(2L, c4.revision)
        assertTrue(store.getBoolean(SplitTunnelRepositoryEngine.KEY_PER_APP_ENABLED, false))
        assertTrue(store.getBoolean(SplitTunnelRepositoryEngine.KEY_BYPASS_MODE, false))
        assertEquals(setOf("ir.divar"), store.getStringSet(SplitTunnelRepositoryEngine.KEY_SELECTED_APPS))

        // Failed durable write returns WriteFailed and leaves revision and stored state untouched
        store.failNextCommit = true
        val toGlobal = SplitTunnelProfileOperations.switchToGlobalMode(c4.state) as SplitTunnelOperationResult.Success
        val failed = engine.commitState(toGlobal.state)
        assertTrue(failed is SplitTunnelCommitResult.WriteFailed)
        assertEquals(2L, store.getLong(SplitTunnelRepositoryEngine.KEY_ROUTING_REVISION, -1L))
        assertTrue(engine.snapshotRoutingPolicy().enabled)
        assertEquals("id-2", engine.readState().activeProfileId)
    }

    @Test
    fun `uninstalled packages are preserved in profile while own package is stripped`() {
        val state = SplitTunnelState(
            isEnabled = true,
            activeProfileId = "p1",
            profiles = listOf(
                SplitTunnelProfile("p1", "Work", RoutingPolicy.Mode.ALLOW, setOf("com.android.chrome"))
            )
        )
        val edited = SplitTunnelProfileOperations.editProfileSelections(
            state = state,
            profileId = "p1",
            mode = RoutingPolicy.Mode.ALLOW,
            packages = setOf("com.android.chrome", "com.temp.uninstalled", ownPkg),
            installedPackages = installed,
            ownPackageName = ownPkg
        ) as SplitTunnelOperationResult.Success

        val savedPackages = edited.state.activeProfile!!.packages
        assertTrue(savedPackages.contains("com.temp.uninstalled"))
        assertFalse(savedPackages.contains(ownPkg))

        // Later reinstallation immediately makes the retained package effective again
        val afterReinstall = installed + "com.temp.uninstalled"
        val decision = RoutingPolicyResolver.resolveForTunnelStart(
            RoutingPolicy(enabled = true, mode = RoutingPolicy.Mode.ALLOW, packages = savedPackages, revision = 1L),
            afterReinstall
        ) as RoutingDecision.Allow
        assertEquals(setOf("com.android.chrome", "com.temp.uninstalled"), decision.allowedPackages)
    }

    @Test
    fun `rapid sequential profile switches maintain consistent revision and snapshot before UI load`() {
        val store = InMemorySplitTunnelStore()
        val idGen = AtomicInteger(1)
        val engine = SplitTunnelRepositoryEngine(store, idGenerator = { "id-${idGen.getAndIncrement()}" })

        val work = SplitTunnelProfileOperations.createProfile(
            state = SplitTunnelState(isEnabled = false),
            rawName = "Work",
            mode = RoutingPolicy.Mode.ALLOW,
            packages = setOf("com.android.chrome"),
            installedPackages = installed,
            ownPackageName = ownPkg,
            idGenerator = { "p-work" },
            nowMs = 100L
        ) as SplitTunnelOperationResult.Success

        val gaming = SplitTunnelProfileOperations.createProfile(
            state = work.state,
            rawName = "Gaming",
            mode = RoutingPolicy.Mode.BYPASS,
            packages = setOf("ir.divar"),
            installedPackages = installed,
            ownPackageName = ownPkg,
            idGenerator = { "p-game" },
            nowMs = 200L
        ) as SplitTunnelOperationResult.Success

        // 1. Activate Work
        val actWork = SplitTunnelProfileOperations.activateProfile(gaming.state, "p-work", installed, ownPkg) as SplitTunnelOperationResult.Success
        val c1 = engine.commitState(actWork.state) as SplitTunnelCommitResult.Success
        assertEquals(1L, c1.revision)
        val snap1 = engine.snapshotRoutingPolicy()
        assertEquals(RoutingPolicy.Mode.ALLOW, snap1.mode)
        assertEquals(setOf("com.android.chrome"), snap1.packages)

        // 2. Switch immediately to Gaming
        val actGame = SplitTunnelProfileOperations.activateProfile(c1.state, "p-game", installed, ownPkg) as SplitTunnelOperationResult.Success
        val c2 = engine.commitState(actGame.state) as SplitTunnelCommitResult.Success
        assertEquals(2L, c2.revision)
        val snap2 = engine.snapshotRoutingPolicy()
        assertEquals(RoutingPolicy.Mode.BYPASS, snap2.mode)
        assertEquals(setOf("ir.divar"), snap2.packages)

        // 3. Switch to Global
        val toGlobal = SplitTunnelProfileOperations.switchToGlobalMode(c2.state) as SplitTunnelOperationResult.Success
        val c3 = engine.commitState(toGlobal.state) as SplitTunnelCommitResult.Success
        assertEquals(3L, c3.revision)
        val snap3 = engine.snapshotRoutingPolicy()
        assertFalse(snap3.enabled)

        // RoutingPolicyResolver resolves all snapshots without depending on UI app metadata
        assertTrue(RoutingPolicyResolver.resolveForTunnelStart(snap1, installed) is RoutingDecision.Allow)
        assertTrue(RoutingPolicyResolver.resolveForTunnelStart(snap2, installed) is RoutingDecision.Bypass)
        assertTrue(RoutingPolicyResolver.resolveForTunnelStart(snap3, installed) is RoutingDecision.Global)
    }

    @Test
    fun `valid dirty draft commits before activating another profile`() {
        val store = InMemorySplitTunnelStore()
        val engine = SplitTunnelRepositoryEngine(store)

        val initial = SplitTunnelState(
            isEnabled = true,
            activeProfileId = "p1",
            profiles = listOf(
                SplitTunnelProfile("p1", "Work", RoutingPolicy.Mode.ALLOW, setOf("com.android.chrome")),
                SplitTunnelProfile("p2", "Bypass", RoutingPolicy.Mode.BYPASS, setOf("ir.divar"))
            )
        )
        engine.commitState(initial)

        val draft = SplitTunnelDraft(
            isEnabled = true,
            profileId = "p1",
            profileName = "Work",
            mode = RoutingPolicy.Mode.ALLOW,
            selectedPackages = setOf("com.android.chrome", "org.telegram.messenger"),
            isDirty = true
        )
        val committedDraft = SplitTunnelProfileOperations.commitDraft(
            state = engine.readState(),
            draft = draft,
            installedPackages = installed,
            appsLoaded = true,
            ownPackageName = ownPkg
        ) as SplitTunnelOperationResult.Success
        val switched = SplitTunnelProfileOperations.activateProfile(
            state = committedDraft.state,
            profileId = "p2",
            installedPackages = installed,
            ownPackageName = ownPkg
        ) as SplitTunnelOperationResult.Success
        val persisted = engine.commitState(switched.state) as SplitTunnelCommitResult.Success

        assertEquals("p2", persisted.state.activeProfileId)
        assertEquals(
            setOf("com.android.chrome", "org.telegram.messenger"),
            persisted.state.profiles.first { it.id == "p1" }.packages
        )
    }
}
