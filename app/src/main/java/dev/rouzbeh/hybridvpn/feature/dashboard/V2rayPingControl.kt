package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import java.util.Collections

data class PingProgress(val completed: Int, val total: Int) {
    val safeTotal: Int get() = total.coerceAtLeast(0)
    val safeCompleted: Int get() = completed.coerceIn(0, safeTotal)
    val fraction: Float get() = if (safeTotal <= 0) 0f else (safeCompleted.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    val isComplete: Boolean get() = safeTotal > 0 && safeCompleted >= safeTotal
}

data class V2rayTabMenuState(
    val showUpdateSubscription: Boolean,
    val showStopPingAction: Boolean,
    val showStopPingBanner: Boolean,
    val showRetestFailedAction: Boolean = false,
    val showDeleteFailedAction: Boolean = false
)

enum class V2rayPingScope {
    ALL,
    FAILED_ONLY
}

object V2rayTabMenuPolicy {
    fun isSingleLinksTab(tabKey: String): Boolean = tabKey == V2rayTabOrderResolver.SINGLE_LINKS_TAB

    fun resolveMenuState(
        selectedTab: String,
        activePingTabs: Set<String>,
        isDeleteFailedBlocked: Boolean = false
    ): V2rayTabMenuState {
        val isSingleLinks = isSingleLinksTab(selectedTab)
        val isSingleLinksPinging = isSingleLinks && activePingTabs.contains(V2rayTabOrderResolver.SINGLE_LINKS_TAB)
        return V2rayTabMenuState(
            showUpdateSubscription = !isSingleLinks,
            showStopPingAction = isSingleLinksPinging,
            showStopPingBanner = isSingleLinksPinging,
            showRetestFailedAction = isSingleLinks && !isSingleLinksPinging,
            showDeleteFailedAction = isSingleLinks && !isSingleLinksPinging && !isDeleteFailedBlocked
        )
    }
}

object V2rayPingTargetPolicy {
    fun isSubscriptionUsername(username: String): Boolean =
        username.trim().startsWith("sub:", ignoreCase = true)

    fun isSingleLinksProfile(profile: VpnProfile): Boolean =
        profile.protocol == "v2rayNG" && !isSubscriptionUsername(profile.username)

    fun selectBatchTargets(
        profiles: List<VpnProfile>,
        groupName: String,
        scope: V2rayPingScope,
        activeProfileIds: Set<Int> = emptySet()
    ): List<VpnProfile> {
        return when (scope) {
            V2rayPingScope.ALL -> {
                if (groupName == V2rayTabOrderResolver.SINGLE_LINKS_TAB) {
                    profiles.filter(::isSingleLinksProfile)
                } else {
                    profiles.filter { it.protocol == "v2rayNG" && it.username == groupName }
                }
            }
            V2rayPingScope.FAILED_ONLY -> {
                if (groupName != V2rayTabOrderResolver.SINGLE_LINKS_TAB) {
                    emptyList()
                } else {
                    profiles.filter { profile ->
                        isSingleLinksProfile(profile) &&
                            profile.ping == -1L &&
                            profile.id !in activeProfileIds
                    }
                }
            }
        }
    }
}

data class V2rayPingProgressState(
    val batchByGroup: Map<String, Set<Int>> = emptyMap(),
    val singleIds: Set<Int> = emptySet()
) {
    val activeBatchGroups: Set<String>
        get() = if (batchByGroup.isEmpty()) emptySet() else Collections.unmodifiableSet(batchByGroup.keys)

    val activeProfileIds: Set<Int>
        get() {
            if (batchByGroup.isEmpty()) {
                return if (singleIds.isEmpty()) emptySet() else Collections.unmodifiableSet(singleIds)
            }
            if (singleIds.isEmpty() && batchByGroup.size == 1) {
                val groupActive = batchByGroup.values.first()
                return if (groupActive.isEmpty()) emptySet() else Collections.unmodifiableSet(groupActive)
            }
            var totalSize = singleIds.size
            for (set in batchByGroup.values) {
                totalSize += set.size
            }
            if (totalSize == 0) return emptySet()
            val all = HashSet<Int>(totalSize)
            all.addAll(singleIds)
            for (set in batchByGroup.values) {
                all.addAll(set)
            }
            return Collections.unmodifiableSet(all)
        }

    fun startBatch(groupName: String): V2rayPingProgressState {
        if (batchByGroup.containsKey(groupName)) return this
        return copy(batchByGroup = batchByGroup + (groupName to emptySet()))
    }

    fun startProfileInBatch(groupName: String, profileId: Int): V2rayPingProgressState {
        val currentGroupIds = batchByGroup[groupName] ?: return this
        if (currentGroupIds.contains(profileId)) return this
        return copy(batchByGroup = batchByGroup + (groupName to (currentGroupIds + profileId)))
    }

    fun finishProfileInBatch(groupName: String, profileId: Int): V2rayPingProgressState {
        val currentGroupIds = batchByGroup[groupName] ?: return this
        if (!currentGroupIds.contains(profileId)) return this
        return copy(batchByGroup = batchByGroup + (groupName to (currentGroupIds - profileId)))
    }

    fun clearBatch(groupName: String): V2rayPingProgressState {
        if (!batchByGroup.containsKey(groupName)) return this
        return copy(batchByGroup = batchByGroup - groupName)
    }

    fun startSingle(profileId: Int): V2rayPingProgressState {
        if (singleIds.contains(profileId)) return this
        return copy(singleIds = singleIds + profileId)
    }

    fun finishSingle(profileId: Int): V2rayPingProgressState {
        if (!singleIds.contains(profileId)) return this
        return copy(singleIds = singleIds - profileId)
    }
}

enum class V2rayPingPillStatus {
    MEASURING,
    UNTESTED,
    MEASURED,
    RETRY
}

data class V2rayPingPillState(
    val status: V2rayPingPillStatus,
    val label: String,
    val contentDescription: String,
    val isClickable: Boolean
)

object V2rayPingPillStateResolver {
    fun resolve(pingMs: Long, isMeasuring: Boolean): V2rayPingPillState {
        if (isMeasuring) {
            return V2rayPingPillState(
                status = V2rayPingPillStatus.MEASURING,
                label = "",
                contentDescription = "Testing server latency",
                isClickable = false
            )
        }
        return when {
            pingMs > 0L -> V2rayPingPillState(
                status = V2rayPingPillStatus.MEASURED,
                label = "$pingMs ms",
                contentDescription = "Server latency $pingMs milliseconds. Tap to retest",
                isClickable = true
            )
            pingMs == 0L -> V2rayPingPillState(
                status = V2rayPingPillStatus.UNTESTED,
                label = "Test",
                contentDescription = "Test server latency",
                isClickable = true
            )
            else -> V2rayPingPillState(
                status = V2rayPingPillStatus.RETRY,
                label = "-1",
                contentDescription = "Ping failed, tap to retest",
                isClickable = true
            )
        }
    }
}

