package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile

internal data class SubscriptionRefreshPlan(
    val removed: List<VpnProfile>,
    val retained: List<VpnProfile>,
    val added: List<VpnProfile>
)

/** Ignore display and probe updates while fencing membership and connection settings. */
internal fun sameRefreshTargets(before: List<VpnProfile>, current: List<VpnProfile>): Boolean =
    before.isNotEmpty() && before.size == current.size &&
        before.associateBy { it.id }.let { snapshot ->
            current.all { row ->
                val prior = snapshot[row.id] ?: return@all false
                row.protocol == prior.protocol &&
                    row.username == prior.username &&
                    row.serverAddress == prior.serverAddress &&
                    row.password == prior.password
            }
        }

internal fun planSubscriptionRefresh(
    current: List<VpnProfile>,
    candidates: List<ParsedSubscriptionItem>,
    endpoint: String,
    title: String
): SubscriptionRefreshPlan {
    require(current.isNotEmpty() && candidates.isNotEmpty())
    require(candidates.all { it.name.isNotBlank() && it.serverAddress.isNotBlank() })
    val available = current.groupBy { it.serverAddress }.mapValues { (_, rows) -> ArrayDeque(rows) }
    val retained = mutableListOf<VpnProfile>()
    val added = mutableListOf<VpnProfile>()
    for (candidate in candidates) {
        val existing = available[candidate.serverAddress]?.removeFirstOrNull()
        if (existing != null) {
            retained += existing.copy(
                name = candidate.name.trim(),
                password = endpoint,
                subName = title,
                ping = 0L
            )
        } else {
            added += VpnProfile(
                name = candidate.name.trim(),
                protocol = "v2rayNG",
                serverAddress = candidate.serverAddress,
                username = current.first().username,
                password = endpoint,
                subName = title
            )
        }
    }
    return SubscriptionRefreshPlan(available.values.flatMap { it }, retained, added)
}

internal fun compatibleSubscriptionSelection(previous: VpnProfile, fresh: List<VpnProfile>): VpnProfile? =
    fresh.firstOrNull { it.id == previous.id }
        ?: fresh.firstOrNull { it.serverAddress == previous.serverAddress }
        ?: fresh.firstOrNull { it.name == previous.name }
