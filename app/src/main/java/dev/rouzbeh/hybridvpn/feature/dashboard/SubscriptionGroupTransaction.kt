package dev.rouzbeh.hybridvpn.feature.dashboard

import androidx.room.withTransaction
import dev.rouzbeh.hybridvpn.data.local.AppDatabase
import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal suspend fun AppDatabase.replaceSubscriptionGroup(
    groupKey: String,
    previousRows: List<VpnProfile>,
    endpoint: String,
    candidates: List<ParsedSubscriptionItem>,
    fallbackTitle: String,
    connectionLocked: () -> Boolean,
    cancelled: () -> Boolean
): Pair<String, List<VpnProfile>>? = withTransaction {
    val dao = vpnProfileDao()
    fun checkStillRequested() {
        if (cancelled()) throw CancellationException("Subscription refresh cancelled")
    }
    checkStillRequested()
    val current = dao.getSubscriptionGroup(groupKey)
    if (!sameRefreshTargets(previousRows, current) ||
        resolveSubscriptionEndpoint(groupKey, current).verified?.url != endpoint ||
        (connectionLocked() && dao.getActiveProfileSnapshot()?.protocol == "v2rayNG")
    ) {
        return@withTransaction null
    }

    val title = current.first().subName.ifBlank { fallbackTitle }
    val plan = planSubscriptionRefresh(current, candidates, endpoint, title)
    val selected = plan.removed.firstOrNull { it.isActive }
    dao.deleteProfiles(plan.removed)
    dao.updateRefreshedSubscriptionRows(plan.retained)
    val inserted = dao.insertRefreshedSubscriptionRows(plan.added)
    val rows = plan.retained + plan.added.zip(inserted) { row, id -> row.copy(id = id.toInt()) }
    if (selected != null) {
        val replacement = compatibleSubscriptionSelection(selected, rows) ?: rows.first()
        dao.setExclusiveActiveProfile(replacement.id)
    }
    check(!connectionLocked() || dao.getActiveProfileSnapshot()?.protocol != "v2rayNG") {
        "VPN connection changed during subscription refresh"
    }
    currentCoroutineContext().ensureActive()
    checkStillRequested()
    title to rows
}
