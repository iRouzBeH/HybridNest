package dev.rouzbeh.hybridvpn.core.routing

/**
 * In-memory editing draft for Split Tunneling.
 * Intermediate invalid selections (such as temporarily deselecting every app) remain
 * here and are never persisted as an active policy until validated.
 */
data class SplitTunnelDraft(
    val isEnabled: Boolean,
    val profileId: String?,
    val profileName: String,
    val mode: RoutingPolicy.Mode,
    val selectedPackages: Set<String>,
    val isDirty: Boolean = false
)

sealed class SplitTunnelValidationResult {
    object Valid : SplitTunnelValidationResult()
    object AppsStillLoading : SplitTunnelValidationResult()
    data class InvalidEmptySelection(
        val mode: RoutingPolicy.Mode,
        val uninstalledSelectedCount: Int
    ) : SplitTunnelValidationResult()
}

sealed class SplitTunnelExitDecision {
    data class CommitAndExit(val shouldCommit: Boolean) : SplitTunnelExitDecision()
    object ExitPreservingCommitted : SplitTunnelExitDecision()
    data class PromptInvalidEmptySelection(
        val mode: RoutingPolicy.Mode,
        val uninstalledSelectedCount: Int,
        val canDiscardToValidCommitted: Boolean,
        val committedWasEnabled: Boolean
    ) : SplitTunnelExitDecision()
}

/**
 * Pure Kotlin validation engine for Split Tunneling selections, drafts, and exits.
 */
object SplitTunnelingValidator {

    fun sanitizePackages(
        packages: Set<String>,
        ownPackageName: String? = null
    ): Set<String> {
        val own = ownPackageName?.trim()?.takeIf { it.isNotEmpty() }
        if (packages.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>(packages.size)
        for (raw in packages) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            if (own != null && trimmed == own) continue
            out.add(trimmed)
        }
        return if (out.isEmpty()) emptySet() else out.toSet()
    }

    /**
     * Computes installed packages that are actively selected, operating over the
     * full installed package set so hidden system apps count and search filters
     * never affect validation.
     */
    fun effectiveInstalledPackages(
        selectedPackages: Set<String>,
        installedPackages: Set<String>,
        ownPackageName: String? = null
    ): Set<String> {
        val sanitized = sanitizePackages(selectedPackages, ownPackageName)
        if (sanitized.isEmpty() || installedPackages.isEmpty()) return emptySet()
        return sanitized.intersect(installedPackages)
    }

    fun validateSelection(
        isEnabled: Boolean,
        mode: RoutingPolicy.Mode,
        selectedPackages: Set<String>,
        installedPackages: Set<String>,
        appsLoaded: Boolean = true,
        ownPackageName: String? = null
    ): SplitTunnelValidationResult {
        if (!isEnabled) return SplitTunnelValidationResult.Valid
        if (!appsLoaded) return SplitTunnelValidationResult.AppsStillLoading

        val sanitized = sanitizePackages(selectedPackages, ownPackageName)
        val effective = if (installedPackages.isEmpty()) emptySet() else sanitized.intersect(installedPackages)
        return if (effective.isNotEmpty()) {
            SplitTunnelValidationResult.Valid
        } else {
            SplitTunnelValidationResult.InvalidEmptySelection(
                mode = mode,
                uninstalledSelectedCount = sanitized.size
            )
        }
    }

    fun isCommittedStateValid(
        committedState: SplitTunnelState,
        installedPackages: Set<String>,
        ownPackageName: String? = null
    ): Boolean {
        if (!committedState.isEnabled) return true
        val tuple = committedState.toEffectiveRoutingTuple()
        return validateSelection(
            isEnabled = true,
            mode = tuple.mode,
            selectedPackages = tuple.packages,
            installedPackages = installedPackages,
            appsLoaded = true,
            ownPackageName = ownPackageName
        ) is SplitTunnelValidationResult.Valid
    }

    fun evaluateExit(
        draft: SplitTunnelDraft,
        committedState: SplitTunnelState,
        installedPackages: Set<String>,
        appsLoaded: Boolean,
        ownPackageName: String? = null
    ): SplitTunnelExitDecision {
        return when (
            val validation = validateSelection(
                isEnabled = draft.isEnabled,
                mode = draft.mode,
                selectedPackages = draft.selectedPackages,
                installedPackages = installedPackages,
                appsLoaded = appsLoaded,
                ownPackageName = ownPackageName
            )
        ) {
            is SplitTunnelValidationResult.AppsStillLoading -> SplitTunnelExitDecision.ExitPreservingCommitted
            is SplitTunnelValidationResult.Valid -> {
                val draftTuple = draftEffectiveTuple(draft, ownPackageName)
                val committedTuple = committedState.toEffectiveRoutingTuple()
                val profileChanged = draft.isEnabled && draft.profileId != committedState.activeProfileId
                SplitTunnelExitDecision.CommitAndExit(
                    shouldCommit = draft.isDirty || profileChanged || draftTuple != committedTuple
                )
            }
            is SplitTunnelValidationResult.InvalidEmptySelection -> {
                val canDiscard = isCommittedStateValid(committedState, installedPackages, ownPackageName)
                SplitTunnelExitDecision.PromptInvalidEmptySelection(
                    mode = validation.mode,
                    uninstalledSelectedCount = validation.uninstalledSelectedCount,
                    canDiscardToValidCommitted = canDiscard,
                    committedWasEnabled = committedState.isEnabled
                )
            }
        }
    }

    private fun draftEffectiveTuple(
        draft: SplitTunnelDraft,
        ownPackageName: String?
    ): EffectiveRoutingTuple {
        if (!draft.isEnabled) {
            return EffectiveRoutingTuple(
                enabled = false,
                mode = RoutingPolicy.Mode.BYPASS,
                packages = emptySet()
            )
        }
        return EffectiveRoutingTuple(
            enabled = true,
            mode = draft.mode,
            packages = sanitizePackages(draft.selectedPackages, ownPackageName)
        )
    }
}
