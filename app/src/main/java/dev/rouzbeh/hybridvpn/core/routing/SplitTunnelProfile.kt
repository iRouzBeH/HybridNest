package dev.rouzbeh.hybridvpn.core.routing

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * Reusable named Split Tunneling profile with a stable UUID independent of display name.
 */
data class SplitTunnelProfile(
    val id: String,
    val name: String,
    val mode: RoutingPolicy.Mode,
    val packages: Set<String>,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

/**
 * Preserves legacy enabled-but-empty routing state for recovery without silently
 * widening an active ALLOW policy to Global Mode or creating an invalid named profile.
 */
data class SplitTunnelLegacyRecovery(
    val mode: RoutingPolicy.Mode,
    val packages: Set<String> = emptySet()
)

/**
 * Canonical routing-effective projection used to determine whether a state change
 * affects tunnel behavior and therefore requires bumping [routing_revision].
 */
data class EffectiveRoutingTuple(
    val enabled: Boolean,
    val mode: RoutingPolicy.Mode,
    val packages: Set<String>
)

/**
 * Authoritative Split Tunneling profile store state.
 * Global Mode is represented separately by [isEnabled] == false so it is never
 * stored as a user profile.
 */
data class SplitTunnelState(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val isEnabled: Boolean = false,
    val activeProfileId: String? = null,
    val profiles: List<SplitTunnelProfile> = emptyList(),
    val legacyRecovery: SplitTunnelLegacyRecovery? = null
) {
    val activeProfile: SplitTunnelProfile?
        get() = activeProfileId?.let { targetId -> profiles.firstOrNull { it.id == targetId } }

    fun toEffectiveRoutingTuple(): EffectiveRoutingTuple {
        if (!isEnabled) {
            return EffectiveRoutingTuple(
                enabled = false,
                mode = RoutingPolicy.Mode.BYPASS,
                packages = emptySet()
            )
        }
        val active = activeProfile
        if (active != null) {
            return EffectiveRoutingTuple(
                enabled = true,
                mode = active.mode,
                packages = active.packages
            )
        }
        val recovery = legacyRecovery
        if (recovery != null) {
            return EffectiveRoutingTuple(
                enabled = true,
                mode = recovery.mode,
                packages = recovery.packages
            )
        }
        // Fail-closed defensive fallback: never widen an enabled state to Global.
        return EffectiveRoutingTuple(
            enabled = true,
            mode = RoutingPolicy.Mode.ALLOW,
            packages = emptySet()
        )
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val MAX_NAME_LENGTH = 40
        const val DEFAULT_PROFILE_NAME = "Default"
    }
}

enum class SplitTunnelError {
    NAME_BLANK,
    NAME_TOO_LONG,
    NAME_DUPLICATE,
    PROFILE_NOT_FOUND,
    EMPTY_SELECTION_INVALID,
    ACTIVE_PROFILE_DELETE_REQUIRES_CONFIRMATION,
    APPS_STILL_LOADING,
    PERSISTENCE_FAILED
}

sealed class SplitTunnelOperationResult {
    data class Success(
        val state: SplitTunnelState,
        val effectiveRoutingChanged: Boolean,
        val affectedProfileId: String? = null
    ) : SplitTunnelOperationResult()

    data class Failure(val error: SplitTunnelError) : SplitTunnelOperationResult()
}

/**
 * Pure Kotlin operations on [SplitTunnelState] enforcing name uniqueness,
 * non-empty installed selections, independent profile state, and explicit
 * confirmation for active profile deletion.
 */
object SplitTunnelProfileOperations {

    fun normalizeName(raw: String): String =
        raw.trim().replace(Regex("[\\r\\n]+"), " ")

    fun validateProfileName(
        rawName: String,
        existingProfiles: List<SplitTunnelProfile>,
        excludeProfileId: String? = null
    ): SplitTunnelError? {
        val normalized = normalizeName(rawName)
        if (normalized.isEmpty()) return SplitTunnelError.NAME_BLANK
        if (normalized.length > SplitTunnelState.MAX_NAME_LENGTH) return SplitTunnelError.NAME_TOO_LONG
        val key = normalized.lowercase(Locale.ROOT)
        val duplicate = existingProfiles.any { profile ->
            profile.id != excludeProfileId &&
                normalizeName(profile.name).lowercase(Locale.ROOT) == key
        }
        return if (duplicate) SplitTunnelError.NAME_DUPLICATE else null
    }

    fun generateUniqueName(
        preferredName: String,
        existingProfiles: List<SplitTunnelProfile>
    ): String {
        val base = normalizeName(preferredName)
            .ifEmpty { SplitTunnelState.DEFAULT_PROFILE_NAME }
            .take(SplitTunnelState.MAX_NAME_LENGTH)
        if (validateProfileName(base, existingProfiles) == null) return base
        var index = 2
        while (true) {
            val suffix = " $index"
            val maxBaseLen = (SplitTunnelState.MAX_NAME_LENGTH - suffix.length).coerceAtLeast(1)
            val candidate = base.take(maxBaseLen).trimEnd() + suffix
            if (validateProfileName(candidate, existingProfiles) == null) {
                return candidate
            }
            index++
        }
    }

    fun createDraft(
        rawName: String,
        mode: RoutingPolicy.Mode,
        packages: Set<String> = emptySet(),
        ownPackageName: String? = null,
        existingProfiles: List<SplitTunnelProfile> = emptyList()
    ): SplitTunnelDraft {
        val uniqueName = generateUniqueName(rawName, existingProfiles)
        return SplitTunnelDraft(
            isEnabled = true,
            profileId = null,
            profileName = uniqueName,
            mode = mode,
            selectedPackages = SplitTunnelingValidator.sanitizePackages(packages, ownPackageName),
            isDirty = true
        )
    }

    fun commitDraft(
        state: SplitTunnelState,
        draft: SplitTunnelDraft,
        installedPackages: Set<String>,
        appsLoaded: Boolean,
        ownPackageName: String? = null,
        nowMs: Long = System.currentTimeMillis(),
        idGenerator: () -> String = { UUID.randomUUID().toString() }
    ): SplitTunnelOperationResult {
        if (!draft.isEnabled) {
            return switchToGlobalMode(state)
        }
        return when (
            SplitTunnelingValidator.validateSelection(
                isEnabled = true,
                mode = draft.mode,
                selectedPackages = draft.selectedPackages,
                installedPackages = installedPackages,
                appsLoaded = appsLoaded,
                ownPackageName = ownPackageName
            )
        ) {
            is SplitTunnelValidationResult.AppsStillLoading ->
                SplitTunnelOperationResult.Failure(SplitTunnelError.APPS_STILL_LOADING)
            is SplitTunnelValidationResult.InvalidEmptySelection ->
                SplitTunnelOperationResult.Failure(SplitTunnelError.EMPTY_SELECTION_INVALID)
            is SplitTunnelValidationResult.Valid -> {
                val sanitized = SplitTunnelingValidator.sanitizePackages(draft.selectedPackages, ownPackageName)
                val existing = draft.profileId?.let { id -> state.profiles.firstOrNull { it.id == id } }
                val newState: SplitTunnelState
                val targetId: String
                if (existing != null) {
                    val updated = existing.copy(
                        mode = draft.mode,
                        packages = sanitized,
                        updatedAtMs = nowMs
                    )
                    newState = state.copy(
                        isEnabled = true,
                        activeProfileId = updated.id,
                        profiles = state.profiles.map { if (it.id == existing.id) updated else it },
                        legacyRecovery = null
                    )
                    targetId = updated.id
                } else {
                    val newId = idGenerator()
                    val resolvedName = generateUniqueName(
                        draft.profileName.ifBlank { SplitTunnelState.DEFAULT_PROFILE_NAME },
                        state.profiles
                    )
                    val created = SplitTunnelProfile(
                        id = newId,
                        name = resolvedName,
                        mode = draft.mode,
                        packages = sanitized,
                        createdAtMs = nowMs,
                        updatedAtMs = nowMs
                    )
                    newState = state.copy(
                        isEnabled = true,
                        activeProfileId = newId,
                        profiles = state.profiles + created,
                        legacyRecovery = null
                    )
                    targetId = newId
                }
                val changed = state.toEffectiveRoutingTuple() != newState.toEffectiveRoutingTuple()
                SplitTunnelOperationResult.Success(
                    state = newState,
                    effectiveRoutingChanged = changed,
                    affectedProfileId = targetId
                )
            }
        }
    }

    fun createProfile(
        state: SplitTunnelState,
        rawName: String,
        mode: RoutingPolicy.Mode,
        packages: Set<String>,
        installedPackages: Set<String>,
        ownPackageName: String? = null,
        activate: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
        idGenerator: () -> String = { UUID.randomUUID().toString() }
    ): SplitTunnelOperationResult {
        validateProfileName(rawName, state.profiles)?.let { error ->
            return SplitTunnelOperationResult.Failure(error)
        }
        val validation = SplitTunnelingValidator.validateSelection(
            isEnabled = true,
            mode = mode,
            selectedPackages = packages,
            installedPackages = installedPackages,
            appsLoaded = true,
            ownPackageName = ownPackageName
        )
        if (validation !is SplitTunnelValidationResult.Valid) {
            return SplitTunnelOperationResult.Failure(SplitTunnelError.EMPTY_SELECTION_INVALID)
        }

        val sanitized = SplitTunnelingValidator.sanitizePackages(packages, ownPackageName)
        val newId = idGenerator()
        val created = SplitTunnelProfile(
            id = newId,
            name = normalizeName(rawName),
            mode = mode,
            packages = sanitized,
            createdAtMs = nowMs,
            updatedAtMs = nowMs
        )
        val newState = if (activate) {
            state.copy(
                isEnabled = true,
                activeProfileId = newId,
                profiles = state.profiles + created,
                legacyRecovery = null
            )
        } else {
            state.copy(profiles = state.profiles + created)
        }
        val changed = state.toEffectiveRoutingTuple() != newState.toEffectiveRoutingTuple()
        return SplitTunnelOperationResult.Success(
            state = newState,
            effectiveRoutingChanged = changed,
            affectedProfileId = newId
        )
    }

    fun renameProfile(
        state: SplitTunnelState,
        profileId: String,
        newRawName: String,
        nowMs: Long = System.currentTimeMillis()
    ): SplitTunnelOperationResult {
        val existing = state.profiles.firstOrNull { it.id == profileId }
            ?: return SplitTunnelOperationResult.Failure(SplitTunnelError.PROFILE_NOT_FOUND)
        validateProfileName(newRawName, state.profiles, excludeProfileId = profileId)?.let { error ->
            return SplitTunnelOperationResult.Failure(error)
        }
        val renamed = existing.copy(
            name = normalizeName(newRawName),
            updatedAtMs = nowMs
        )
        val newState = state.copy(
            profiles = state.profiles.map { if (it.id == profileId) renamed else it }
        )
        return SplitTunnelOperationResult.Success(
            state = newState,
            effectiveRoutingChanged = false,
            affectedProfileId = profileId
        )
    }

    fun editProfileSelections(
        state: SplitTunnelState,
        profileId: String,
        mode: RoutingPolicy.Mode,
        packages: Set<String>,
        installedPackages: Set<String>,
        ownPackageName: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): SplitTunnelOperationResult {
        val existing = state.profiles.firstOrNull { it.id == profileId }
            ?: return SplitTunnelOperationResult.Failure(SplitTunnelError.PROFILE_NOT_FOUND)
        val validation = SplitTunnelingValidator.validateSelection(
            isEnabled = true,
            mode = mode,
            selectedPackages = packages,
            installedPackages = installedPackages,
            appsLoaded = true,
            ownPackageName = ownPackageName
        )
        if (validation !is SplitTunnelValidationResult.Valid) {
            return SplitTunnelOperationResult.Failure(SplitTunnelError.EMPTY_SELECTION_INVALID)
        }
        val sanitized = SplitTunnelingValidator.sanitizePackages(packages, ownPackageName)
        val updated = existing.copy(
            mode = mode,
            packages = sanitized,
            updatedAtMs = nowMs
        )
        val newState = state.copy(
            profiles = state.profiles.map { if (it.id == profileId) updated else it }
        )
        val changed = state.toEffectiveRoutingTuple() != newState.toEffectiveRoutingTuple()
        return SplitTunnelOperationResult.Success(
            state = newState,
            effectiveRoutingChanged = changed,
            affectedProfileId = profileId
        )
    }

    fun activateProfile(
        state: SplitTunnelState,
        profileId: String,
        installedPackages: Set<String>,
        ownPackageName: String? = null
    ): SplitTunnelOperationResult {
        val target = state.profiles.firstOrNull { it.id == profileId }
            ?: return SplitTunnelOperationResult.Failure(SplitTunnelError.PROFILE_NOT_FOUND)
        val validation = SplitTunnelingValidator.validateSelection(
            isEnabled = true,
            mode = target.mode,
            selectedPackages = target.packages,
            installedPackages = installedPackages,
            appsLoaded = true,
            ownPackageName = ownPackageName
        )
        if (validation !is SplitTunnelValidationResult.Valid) {
            return SplitTunnelOperationResult.Failure(SplitTunnelError.EMPTY_SELECTION_INVALID)
        }
        val newState = state.copy(
            isEnabled = true,
            activeProfileId = profileId,
            legacyRecovery = null
        )
        val changed = state.toEffectiveRoutingTuple() != newState.toEffectiveRoutingTuple()
        return SplitTunnelOperationResult.Success(
            state = newState,
            effectiveRoutingChanged = changed,
            affectedProfileId = profileId
        )
    }

    fun switchToGlobalMode(state: SplitTunnelState): SplitTunnelOperationResult {
        val newState = state.copy(
            isEnabled = false,
            legacyRecovery = null
        )
        val changed = state.toEffectiveRoutingTuple() != newState.toEffectiveRoutingTuple()
        return SplitTunnelOperationResult.Success(
            state = newState,
            effectiveRoutingChanged = changed
        )
    }

    fun deleteProfile(
        state: SplitTunnelState,
        profileId: String,
        confirmActiveDeletion: Boolean = false
    ): SplitTunnelOperationResult {
        if (state.profiles.none { it.id == profileId }) {
            return SplitTunnelOperationResult.Failure(SplitTunnelError.PROFILE_NOT_FOUND)
        }
        val isActiveAndEnabled = state.isEnabled && state.activeProfileId == profileId
        if (isActiveAndEnabled && !confirmActiveDeletion) {
            return SplitTunnelOperationResult.Failure(
                SplitTunnelError.ACTIVE_PROFILE_DELETE_REQUIRES_CONFIRMATION
            )
        }
        val remaining = state.profiles.filterNot { it.id == profileId }
        val newState = if (isActiveAndEnabled) {
            // Explicit transition to Global Mode; never silently activate another profile.
            state.copy(
                isEnabled = false,
                activeProfileId = null,
                profiles = remaining,
                legacyRecovery = null
            )
        } else {
            state.copy(
                activeProfileId = if (state.activeProfileId == profileId) null else state.activeProfileId,
                profiles = remaining
            )
        }
        val changed = state.toEffectiveRoutingTuple() != newState.toEffectiveRoutingTuple()
        return SplitTunnelOperationResult.Success(
            state = newState,
            effectiveRoutingChanged = changed,
            affectedProfileId = profileId
        )
    }
}

/**
 * Versioned JSON codec and idempotent legacy migration for [SplitTunnelState].
 */
object SplitTunnelStoreCodec {

    sealed class DecodeResult {
        data class Success(val state: SplitTunnelState) : DecodeResult()
        object MalformedOrUnsupported : DecodeResult()
    }

    fun encode(state: SplitTunnelState): String {
        val root = JSONObject()
        root.put("schemaVersion", SplitTunnelState.CURRENT_SCHEMA_VERSION)
        root.put("isEnabled", state.isEnabled)
        if (state.activeProfileId != null) {
            root.put("activeProfileId", state.activeProfileId)
        } else {
            root.put("activeProfileId", JSONObject.NULL)
        }

        val profilesArray = JSONArray()
        for (profile in state.profiles) {
            val obj = JSONObject()
            obj.put("id", profile.id)
            obj.put("name", profile.name)
            obj.put("mode", profile.mode.name)
            val pkgsArray = JSONArray()
            for (pkg in profile.packages.sorted()) {
                pkgsArray.put(pkg)
            }
            obj.put("packages", pkgsArray)
            obj.put("createdAtMs", profile.createdAtMs)
            obj.put("updatedAtMs", profile.updatedAtMs)
            profilesArray.put(obj)
        }
        root.put("profiles", profilesArray)

        state.legacyRecovery?.let { recovery ->
            val recObj = JSONObject()
            recObj.put("mode", recovery.mode.name)
            val recPkgs = JSONArray()
            for (pkg in recovery.packages.sorted()) {
                recPkgs.put(pkg)
            }
            recObj.put("packages", recPkgs)
            root.put("legacyRecovery", recObj)
        }

        return root.toString()
    }

    fun decode(rawJson: String, ownPackageName: String? = null): DecodeResult {
        if (rawJson.isBlank()) return DecodeResult.MalformedOrUnsupported
        return try {
            val root = JSONObject(rawJson)
            if (!root.has("schemaVersion")) return DecodeResult.MalformedOrUnsupported
            val version = root.optInt("schemaVersion", -1)
            if (version != SplitTunnelState.CURRENT_SCHEMA_VERSION) {
                return DecodeResult.MalformedOrUnsupported
            }
            if (!root.has("isEnabled")) return DecodeResult.MalformedOrUnsupported
            val isEnabled = root.getBoolean("isEnabled")

            val activeProfileId = if (!root.has("activeProfileId") || root.isNull("activeProfileId")) {
                null
            } else {
                root.getString("activeProfileId").trim().takeIf { it.isNotEmpty() }
            }

            val profilesArray = root.optJSONArray("profiles") ?: return DecodeResult.MalformedOrUnsupported
            val profiles = ArrayList<SplitTunnelProfile>(profilesArray.length())
            val seenIds = HashSet<String>(profilesArray.length())
            val seenNames = HashSet<String>(profilesArray.length())

            for (i in 0 until profilesArray.length()) {
                val obj = profilesArray.optJSONObject(i) ?: return DecodeResult.MalformedOrUnsupported
                val id = obj.optString("id", "").trim()
                val rawName = obj.optString("name", "")
                val name = SplitTunnelProfileOperations.normalizeName(rawName)
                if (id.isEmpty() || name.isEmpty() || name.length > SplitTunnelState.MAX_NAME_LENGTH) {
                    return DecodeResult.MalformedOrUnsupported
                }
                if (!seenIds.add(id)) return DecodeResult.MalformedOrUnsupported
                if (!seenNames.add(name.lowercase(Locale.ROOT))) return DecodeResult.MalformedOrUnsupported

                val mode = parseMode(obj.optString("mode", "")) ?: return DecodeResult.MalformedOrUnsupported
                val pkgArray = obj.optJSONArray("packages") ?: return DecodeResult.MalformedOrUnsupported
                val rawPackages = LinkedHashSet<String>(pkgArray.length())
                for (j in 0 until pkgArray.length()) {
                    val pkg = pkgArray.optString(j, "").trim()
                    if (pkg.isNotEmpty()) rawPackages.add(pkg)
                }
                val packages = SplitTunnelingValidator.sanitizePackages(rawPackages, ownPackageName)
                val createdAtMs = obj.optLong("createdAtMs", 0L)
                val updatedAtMs = obj.optLong("updatedAtMs", 0L)

                profiles.add(
                    SplitTunnelProfile(
                        id = id,
                        name = name,
                        mode = mode,
                        packages = packages,
                        createdAtMs = createdAtMs,
                        updatedAtMs = updatedAtMs
                    )
                )
            }

            val legacyRecovery = if (!root.has("legacyRecovery") || root.isNull("legacyRecovery")) {
                null
            } else {
                val recObj = root.optJSONObject("legacyRecovery") ?: return DecodeResult.MalformedOrUnsupported
                val recMode = parseMode(recObj.optString("mode", "")) ?: return DecodeResult.MalformedOrUnsupported
                val recPkgsArr = recObj.optJSONArray("packages")
                val rawRecPkgs = LinkedHashSet<String>()
                if (recPkgsArr != null) {
                    for (k in 0 until recPkgsArr.length()) {
                        val pkg = recPkgsArr.optString(k, "").trim()
                        if (pkg.isNotEmpty()) rawRecPkgs.add(pkg)
                    }
                }
                SplitTunnelLegacyRecovery(
                    mode = recMode,
                    packages = SplitTunnelingValidator.sanitizePackages(rawRecPkgs, ownPackageName)
                )
            }

            if (activeProfileId != null && profiles.none { it.id == activeProfileId }) {
                return DecodeResult.MalformedOrUnsupported
            }
            if (isEnabled && activeProfileId == null && legacyRecovery == null) {
                return DecodeResult.MalformedOrUnsupported
            }

            DecodeResult.Success(
                SplitTunnelState(
                    schemaVersion = SplitTunnelState.CURRENT_SCHEMA_VERSION,
                    isEnabled = isEnabled,
                    activeProfileId = activeProfileId,
                    profiles = profiles.toList(),
                    legacyRecovery = legacyRecovery
                )
            )
        } catch (_: Exception) {
            DecodeResult.MalformedOrUnsupported
        }
    }

    fun migrateFromLegacy(
        legacyEnabled: Boolean,
        legacyBypassMode: Boolean,
        legacySelectedApps: Set<String>,
        ownPackageName: String? = null,
        nowMs: Long = 0L,
        idGenerator: () -> String = { UUID.randomUUID().toString() }
    ): SplitTunnelState {
        val mode = if (legacyBypassMode) RoutingPolicy.Mode.BYPASS else RoutingPolicy.Mode.ALLOW
        val sanitized = SplitTunnelingValidator.sanitizePackages(legacySelectedApps, ownPackageName)

        return when {
            sanitized.isNotEmpty() -> {
                val id = idGenerator()
                val defaultProfile = SplitTunnelProfile(
                    id = id,
                    name = SplitTunnelState.DEFAULT_PROFILE_NAME,
                    mode = mode,
                    packages = sanitized,
                    createdAtMs = nowMs,
                    updatedAtMs = nowMs
                )
                SplitTunnelState(
                    schemaVersion = SplitTunnelState.CURRENT_SCHEMA_VERSION,
                    isEnabled = legacyEnabled,
                    activeProfileId = id,
                    profiles = listOf(defaultProfile),
                    legacyRecovery = null
                )
            }
            legacyEnabled -> {
                // Legacy enabled state with empty selection: keep fail-closed recovery state
                // without silently widening ALLOW to Global or fabricating an empty profile.
                SplitTunnelState(
                    schemaVersion = SplitTunnelState.CURRENT_SCHEMA_VERSION,
                    isEnabled = true,
                    activeProfileId = null,
                    profiles = emptyList(),
                    legacyRecovery = SplitTunnelLegacyRecovery(
                        mode = mode,
                        packages = emptySet()
                    )
                )
            }
            else -> {
                SplitTunnelState(
                    schemaVersion = SplitTunnelState.CURRENT_SCHEMA_VERSION,
                    isEnabled = false,
                    activeProfileId = null,
                    profiles = emptyList(),
                    legacyRecovery = null
                )
            }
        }
    }

    private fun parseMode(raw: String): RoutingPolicy.Mode? = when (raw.trim().uppercase(Locale.ROOT)) {
        "ALLOW" -> RoutingPolicy.Mode.ALLOW
        "BYPASS" -> RoutingPolicy.Mode.BYPASS
        else -> null
    }
}

interface SplitTunnelTransaction {
    fun putBoolean(key: String, value: Boolean)
    fun putLong(key: String, value: Long)
    fun putString(key: String, value: String)
    fun putStringSet(key: String, values: Set<String>)
}

interface SplitTunnelKeyValueStore {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun getLong(key: String, defaultValue: Long): Long
    fun getString(key: String, defaultValue: String?): String?
    fun getStringSet(key: String): Set<String>
    fun contains(key: String): Boolean
    fun commitTransaction(block: SplitTunnelTransaction.() -> Unit): Boolean
}

sealed class SplitTunnelCommitResult {
    data class Success(
        val state: SplitTunnelState,
        val revision: Long,
        val revisionBumped: Boolean
    ) : SplitTunnelCommitResult()

    object WriteFailed : SplitTunnelCommitResult()
}

/**
 * Pure Kotlin atomic storage coordinator bridging versioned profile JSON,
 * synchronized legacy routing keys, idempotent migration, and corrupt-JSON recovery.
 */
class SplitTunnelRepositoryEngine(
    private val store: SplitTunnelKeyValueStore,
    private val ownPackageName: String? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    fun readState(): SplitTunnelState {
        if (store.contains(KEY_SPLIT_PROFILES_V1)) {
            val raw = store.getString(KEY_SPLIT_PROFILES_V1, null)
            if (raw != null) {
                when (val decoded = SplitTunnelStoreCodec.decode(raw, ownPackageName)) {
                    is SplitTunnelStoreCodec.DecodeResult.Success -> return decoded.state
                    SplitTunnelStoreCodec.DecodeResult.MalformedOrUnsupported -> Unit
                }
            }
        }
        return recoverFromLegacyKeys()
    }

    fun migrateIfNeeded(): SplitTunnelState {
        if (store.getBoolean(KEY_SPLIT_PROFILES_MIGRATED_V1, false) ||
            store.contains(KEY_SPLIT_PROFILES_V1)
        ) {
            return readState()
        }
        val migrated = recoverFromLegacyKeys()
        val encoded = SplitTunnelStoreCodec.encode(migrated)
        val effective = migrated.toEffectiveRoutingTuple()
        store.commitTransaction {
            putString(KEY_SPLIT_PROFILES_V1, encoded)
            putBoolean(KEY_SPLIT_PROFILES_MIGRATED_V1, true)
            putBoolean(KEY_PER_APP_ENABLED, effective.enabled)
            putBoolean(KEY_BYPASS_MODE, effective.mode == RoutingPolicy.Mode.BYPASS)
            putStringSet(KEY_SELECTED_APPS, HashSet(effective.packages))
        }
        return migrated
    }

    fun commitState(newState: SplitTunnelState): SplitTunnelCommitResult {
        val previous = readState()
        val effectiveChanged = previous.toEffectiveRoutingTuple() != newState.toEffectiveRoutingTuple()
        val currentRevision = store.getLong(KEY_ROUTING_REVISION, 0L)
        val nextRevision = if (effectiveChanged) currentRevision + 1L else currentRevision
        val effective = newState.toEffectiveRoutingTuple()
        val encoded = SplitTunnelStoreCodec.encode(newState)

        val committed = store.commitTransaction {
            putString(KEY_SPLIT_PROFILES_V1, encoded)
            putBoolean(KEY_SPLIT_PROFILES_MIGRATED_V1, true)
            putBoolean(KEY_PER_APP_ENABLED, effective.enabled)
            putBoolean(KEY_BYPASS_MODE, effective.mode == RoutingPolicy.Mode.BYPASS)
            putStringSet(KEY_SELECTED_APPS, HashSet(effective.packages))
            if (effectiveChanged) {
                putLong(KEY_ROUTING_REVISION, nextRevision)
            }
        }

        return if (committed) {
            SplitTunnelCommitResult.Success(
                state = newState,
                revision = nextRevision,
                revisionBumped = effectiveChanged
            )
        } else {
            SplitTunnelCommitResult.WriteFailed
        }
    }

    fun snapshotRoutingPolicy(): RoutingPolicy {
        val state = readState()
        val effective = state.toEffectiveRoutingTuple()
        val revision = store.getLong(KEY_ROUTING_REVISION, 0L)
        return RoutingPolicy(
            enabled = effective.enabled,
            mode = effective.mode,
            packages = effective.packages,
            revision = revision
        )
    }

    private fun recoverFromLegacyKeys(): SplitTunnelState =
        SplitTunnelStoreCodec.migrateFromLegacy(
            legacyEnabled = store.getBoolean(KEY_PER_APP_ENABLED, false),
            legacyBypassMode = store.getBoolean(KEY_BYPASS_MODE, false),
            legacySelectedApps = store.getStringSet(KEY_SELECTED_APPS),
            ownPackageName = ownPackageName,
            nowMs = nowMs(),
            idGenerator = idGenerator
        )

    companion object {
        const val KEY_SPLIT_PROFILES_V1 = "split_tunnel_profiles_v1"
        const val KEY_SPLIT_PROFILES_MIGRATED_V1 = "split_tunnel_profiles_migrated_v1"
        const val KEY_PER_APP_ENABLED = "per_app_enabled"
        const val KEY_BYPASS_MODE = "bypass_mode"
        const val KEY_SELECTED_APPS = "selected_apps"
        const val KEY_ROUTING_REVISION = "routing_revision"
    }
}
