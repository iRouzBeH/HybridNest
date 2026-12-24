package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelDraft
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelProfileOperations
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelValidationResult
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelingValidator
import dev.rouzbeh.hybridvpn.data.model.AppInfo
import java.util.Locale

/**
 * Filter mode for the Split Tunneling app list.
 */
enum class SplitAppFilter {
    ALL,
    SELECTED
}

/**
 * Pure Kotlin data holder for apps in Split Tunneling, enabling fast JVM unit testing
 * without requiring Android framework or Drawable mocks.
 */
data class SplitAppFilterEntry(
    val appName: String,
    val packageName: String,
    val isSystemApp: Boolean,
    val isSelected: Boolean
)

/**
 * Dashboard Split Tunneling card summary split so long profile names ellipsize cleanly
 * while keeping the mode and count suffix readable.
 */
data class DashboardRoutingSummary(
    val fullText: String,
    val profileName: String?,
    val suffixText: String?
)

/**
 * Generic filtering helper for Split Tunneling app lists.
 *
 * Rules:
 * - If [showSystemApps] is false, system apps are excluded UNLESS they are already selected ([isSelectedOf] == true).
 * - If [filter] is [SplitAppFilter.SELECTED], only selected apps are kept.
 * - If [query] (after trimming) is non-empty, matches case-insensitively (Locale.ROOT) against app name OR package name.
 */
fun <T> filterApps(
    items: List<T>,
    query: String,
    filter: SplitAppFilter = SplitAppFilter.ALL,
    showSystemApps: Boolean = false,
    nameOf: (T) -> String,
    packageOf: (T) -> String,
    isSystemOf: (T) -> Boolean,
    isSelectedOf: (T) -> Boolean
): List<T> {
    val normalizedQuery = query.trim().lowercase(Locale.ROOT)
    return items.filter { item ->
        val isSystem = isSystemOf(item)
        val isSelected = isSelectedOf(item)

        // Preserves system app rule: if !showSystemApps, exclude system apps UNLESS already selected
        val matchesSystem = showSystemApps || !isSystem || isSelected
        if (!matchesSystem) return@filter false

        // Filter chip rule: SELECTED keeps only isSelected == true
        if (filter == SplitAppFilter.SELECTED && !isSelected) return@filter false

        // Search query rule: Locale.ROOT case-insensitive trimmed query match against name OR package
        if (normalizedQuery.isNotEmpty()) {
            val nameMatches = nameOf(item).lowercase(Locale.ROOT).contains(normalizedQuery)
            val pkgMatches = packageOf(item).lowercase(Locale.ROOT).contains(normalizedQuery)
            if (!nameMatches && !pkgMatches) return@filter false
        }

        true
    }
}

/**
 * Convenience filter overload for [SplitAppFilterEntry] lists.
 */
fun filterAppEntries(
    items: List<SplitAppFilterEntry>,
    query: String,
    filter: SplitAppFilter = SplitAppFilter.ALL,
    showSystemApps: Boolean = false
): List<SplitAppFilterEntry> = filterApps(
    items = items,
    query = query,
    filter = filter,
    showSystemApps = showSystemApps,
    nameOf = { it.appName },
    packageOf = { it.packageName },
    isSystemOf = { it.isSystemApp },
    isSelectedOf = { it.isSelected }
)

/**
 * Calculates the number of apps visible under the current system-app visibility setting.
 */
fun <T> countVisibleApps(
    items: List<T>,
    showSystemApps: Boolean,
    isSystemOf: (T) -> Boolean,
    isSelectedOf: (T) -> Boolean
): Int = items.count { showSystemApps || !isSystemOf(it) || isSelectedOf(it) }

/**
 * Calculates the total number of selected apps.
 */
fun <T> countSelectedApps(
    items: List<T>,
    isSelectedOf: (T) -> Boolean
): Int = items.count { isSelectedOf(it) }

fun formatRoutingModeLabel(mode: RoutingPolicy.Mode): String =
    if (mode == RoutingPolicy.Mode.BYPASS) "Bypass Mode" else "Allow Mode"

fun formatRoutingModeLabel(isBypassMode: Boolean): String =
    if (isBypassMode) "Bypass Mode" else "Allow Mode"

fun formatRoutingModeDescription(mode: RoutingPolicy.Mode): String =
    if (mode == RoutingPolicy.Mode.BYPASS) {
        "Selected apps bypass the VPN."
    } else {
        "Only selected apps use the VPN."
    }

fun selectAllVisiblePackages(
    currentSelected: Set<String>,
    visiblePackages: Collection<String>,
    ownPackageName: String? = null
): Set<String> =
    SplitTunnelingValidator.sanitizePackages(currentSelected + visiblePackages, ownPackageName)

fun countUninstalledSelectedPackages(
    selectedPackages: Set<String>,
    installedPackages: Set<String>,
    ownPackageName: String? = null
): Int {
    val sanitized = SplitTunnelingValidator.sanitizePackages(selectedPackages, ownPackageName)
    if (sanitized.isEmpty()) return 0
    return (sanitized - installedPackages).size
}

fun sortAppsForSession(
    apps: List<AppInfo>,
    selectedPackages: Set<String>
): List<AppInfo> = apps.sortedWith(
    compareByDescending<AppInfo> { selectedPackages.contains(it.packageName) }
        .thenBy { it.normalizedName }
        .thenBy { it.normalizedPackage }
)

/**
 * Resolves the Dashboard Split Tunneling card summary strictly from committed [SplitTunnelState].
 */
fun resolveDashboardRoutingSummary(
    state: SplitTunnelState,
    installedPackages: Set<String>? = null,
    ownPackageName: String? = null
): DashboardRoutingSummary {
    if (!state.isEnabled) {
        return DashboardRoutingSummary(
            fullText = "All apps use VPN",
            profileName = null,
            suffixText = null
        )
    }
    val active = state.activeProfile
    if (active != null) {
        val modeLabel = formatRoutingModeLabel(active.mode)
        val effectiveCount = if (installedPackages != null) {
            SplitTunnelingValidator.effectiveInstalledPackages(
                active.packages,
                installedPackages,
                ownPackageName
            ).size
        } else {
            SplitTunnelingValidator.sanitizePackages(active.packages, ownPackageName).size
        }
        val countLabel = if (effectiveCount == 1) "1 App" else "$effectiveCount Apps"
        val suffix = " · $modeLabel · $countLabel"
        return DashboardRoutingSummary(
            fullText = "${active.name}$suffix",
            profileName = active.name,
            suffixText = suffix
        )
    }
    val recovery = state.legacyRecovery
    if (recovery != null) {
        val modeLabel = formatRoutingModeLabel(recovery.mode)
        return DashboardRoutingSummary(
            fullText = "$modeLabel · 0 Apps",
            profileName = null,
            suffixText = null
        )
    }
    return DashboardRoutingSummary(
        fullText = "Allow Mode · 0 Apps",
        profileName = null,
        suffixText = null
    )
}

fun formatDashboardRoutingSummary(
    state: SplitTunnelState,
    installedPackages: Set<String>? = null,
    ownPackageName: String? = null
): String = resolveDashboardRoutingSummary(state, installedPackages, ownPackageName).fullText

/**
 * Formats the live subtitle text displayed in the Split Tunneling header bar.
 */
fun formatRoutingSubtitle(
    isPerAppEnabled: Boolean,
    isBypassMode: Boolean,
    selectedCount: Int,
    totalLoadedCount: Int
): String {
    if (totalLoadedCount == 0) return "Loading installed apps..."
    if (!isPerAppEnabled) return "All apps use VPN"
    return if (isBypassMode) {
        when (selectedCount) {
            0 -> "Bypass Mode · Select at least 1 app"
            1 -> "Bypassing 1 app"
            else -> "Bypassing $selectedCount apps"
        }
    } else {
        when (selectedCount) {
            0 -> "Allow Mode · Select at least 1 app"
            1 -> "VPN active for 1 app"
            else -> "VPN active for $selectedCount apps"
        }
    }
}

/**
 * Explicit Save action states for the Split Tunneling editor.
 */
enum class SplitSaveButtonState(
    val isVisible: Boolean,
    val isEnabled: Boolean,
    val label: String
) {
    HIDDEN(isVisible = false, isEnabled = false, label = "Save"),
    LOADING(isVisible = true, isEnabled = false, label = "Save"),
    SAVING(isVisible = true, isEnabled = false, label = "Saving"),
    INVALID_EMPTY(isVisible = true, isEnabled = false, label = "Save"),
    SAVE_ENABLED(isVisible = true, isEnabled = true, label = "Save"),
    SAVED(isVisible = true, isEnabled = false, label = "Saved")
}

/**
 * Categorizes the active destination shown inside the Split Tunneling editor.
 */
enum class SplitEditorContextKind {
    GLOBAL,
    SAVED_PROFILE,
    NEW_DRAFT
}

/**
 * Tracks profile-context transitions so filter/search/scroll state reset strictly when
 * entering the editor or switching to a genuinely different profile context.
 */
data class SplitTunnelEditorContext(
    val transitionId: Long = 0L,
    val stableKey: String = "__global__",
    val kind: SplitEditorContextKind = SplitEditorContextKind.GLOBAL,
    val initialFilter: SplitAppFilter = SplitAppFilter.ALL,
    val explicitSaveVersion: Long? = null
)

fun hasMeaningfulSplitDraftChanges(
    draft: SplitTunnelDraft,
    committedState: SplitTunnelState,
    ownPackageName: String? = null
): Boolean {
    if (!draft.isEnabled) return false
    val profileId = draft.profileId ?: return true
    val baseline = committedState.profiles.firstOrNull { it.id == profileId } ?: return true
    if (!committedState.isEnabled || committedState.activeProfileId != baseline.id) return true
    if (draft.mode != baseline.mode) return true
    if (SplitTunnelProfileOperations.normalizeName(draft.profileName) !=
        SplitTunnelProfileOperations.normalizeName(baseline.name)
    ) {
        return true
    }
    val draftPkgs = SplitTunnelingValidator.sanitizePackages(draft.selectedPackages, ownPackageName)
    val baselinePkgs = SplitTunnelingValidator.sanitizePackages(baseline.packages, ownPackageName)
    return draftPkgs != baselinePkgs
}

fun resolveSplitSaveButtonState(
    draft: SplitTunnelDraft,
    committedState: SplitTunnelState,
    installedPackages: Set<String>?,
    appsLoaded: Boolean,
    isSaving: Boolean,
    ownPackageName: String? = null
): SplitSaveButtonState {
    if (!draft.isEnabled) return SplitSaveButtonState.HIDDEN
    if (isSaving) return SplitSaveButtonState.SAVING
    if (!hasMeaningfulSplitDraftChanges(draft, committedState, ownPackageName)) return SplitSaveButtonState.HIDDEN
    if (draft.profileId == null && draft.selectedPackages.isEmpty()) return SplitSaveButtonState.INVALID_EMPTY
    if (!appsLoaded || installedPackages == null) return SplitSaveButtonState.LOADING
    val validation = SplitTunnelingValidator.validateSelection(
        isEnabled = true,
        mode = draft.mode,
        selectedPackages = draft.selectedPackages,
        installedPackages = installedPackages,
        appsLoaded = true,
        ownPackageName = ownPackageName
    )
    if (validation !is SplitTunnelValidationResult.Valid) {
        return SplitSaveButtonState.INVALID_EMPTY
    }
    return SplitSaveButtonState.SAVE_ENABLED
}

internal fun splitSaveAcknowledgement(
    state: SplitSaveButtonState,
    editorContext: SplitTunnelEditorContext,
    profileId: String?
): Long? = editorContext.explicitSaveVersion?.takeIf {
    state == SplitSaveButtonState.HIDDEN &&
        editorContext.kind == SplitEditorContextKind.SAVED_PROFILE &&
        editorContext.stableKey == profileId
}

fun reconcileDraftAfterSave(
    latestDraft: SplitTunnelDraft?,
    savedSnapshot: SplitTunnelDraft,
    committedState: SplitTunnelState,
    committedProfileId: String?,
    draftEditedSinceSave: Boolean,
    ownPackageName: String? = null
): SplitTunnelDraft {
    val savedProfile = committedProfileId?.let { id ->
        committedState.profiles.firstOrNull { it.id == id }
    } ?: committedState.activeProfile

    if (!draftEditedSinceSave || latestDraft == null) {
        return if (committedState.isEnabled && savedProfile != null) {
            SplitTunnelDraft(
                isEnabled = true,
                profileId = savedProfile.id,
                profileName = savedProfile.name,
                mode = savedProfile.mode,
                selectedPackages = SplitTunnelingValidator.sanitizePackages(savedProfile.packages, ownPackageName),
                isDirty = false
            )
        } else {
            SplitTunnelDraft(
                isEnabled = false,
                profileId = null,
                profileName = "",
                mode = RoutingPolicy.Mode.ALLOW,
                selectedPackages = emptySet(),
                isDirty = false
            )
        }
    }

    val attachedProfileId = if (latestDraft.isEnabled &&
        (latestDraft.profileId == null || latestDraft.profileId == savedProfile?.id)
    ) {
        savedProfile?.id ?: latestDraft.profileId
    } else {
        latestDraft.profileId
    }
    val resolvedName = if (attachedProfileId != null &&
        savedProfile?.id == attachedProfileId &&
        SplitTunnelProfileOperations.normalizeName(latestDraft.profileName) ==
        SplitTunnelProfileOperations.normalizeName(savedSnapshot.profileName)
    ) {
        savedProfile.name
    } else {
        latestDraft.profileName
    }
    val merged = latestDraft.copy(
        profileId = attachedProfileId,
        profileName = resolvedName
    )
    return merged.copy(
        isDirty = hasMeaningfulSplitDraftChanges(merged, committedState, ownPackageName)
    )
}

fun resolveEditorContextForDestination(
    draft: SplitTunnelDraft,
    nextTransitionId: Long
): SplitTunnelEditorContext = when {
    !draft.isEnabled -> SplitTunnelEditorContext(
        transitionId = nextTransitionId,
        stableKey = "__global__",
        kind = SplitEditorContextKind.GLOBAL,
        initialFilter = SplitAppFilter.ALL
    )
    draft.profileId != null -> SplitTunnelEditorContext(
        transitionId = nextTransitionId,
        stableKey = draft.profileId,
        kind = SplitEditorContextKind.SAVED_PROFILE,
        initialFilter = SplitAppFilter.SELECTED
    )
    else -> SplitTunnelEditorContext(
        transitionId = nextTransitionId,
        stableKey = "__draft_$nextTransitionId",
        kind = SplitEditorContextKind.NEW_DRAFT,
        initialFilter = SplitAppFilter.ALL
    )
}

fun preserveEditorContextAfterInPlaceSave(
    current: SplitTunnelEditorContext,
    persistedProfileId: String?,
    explicitSaveVersion: Long? = null
): SplitTunnelEditorContext {
    return if (persistedProfileId != null) {
        current.copy(
            stableKey = persistedProfileId,
            kind = SplitEditorContextKind.SAVED_PROFILE,
            explicitSaveVersion = explicitSaveVersion
        )
    } else {
        current
    }
}

fun formatSplitEditorSubtitle(
    isPerAppEnabled: Boolean,
    profileName: String?,
    isBypassMode: Boolean,
    effectiveSelectedCount: Int,
    isLoadingApps: Boolean
): String {
    if (!isPerAppEnabled) return "Global Mode · All apps use VPN"
    if (isLoadingApps) return "Loading installed apps..."
    val prefix = profileName?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it · " }.orEmpty()
    return if (isBypassMode) {
        when (effectiveSelectedCount) {
            0 -> "${prefix}Bypass Mode · Select at least 1 app"
            1 -> "${prefix}Bypassing 1 app"
            else -> "${prefix}Bypassing $effectiveSelectedCount apps"
        }
    } else {
        when (effectiveSelectedCount) {
            0 -> "${prefix}Allow Mode · Select at least 1 app"
            1 -> "${prefix}VPN active for 1 app"
            else -> "${prefix}VPN active for $effectiveSelectedCount apps"
        }
    }
}
