package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import java.net.URI
import java.util.Locale

internal fun isSubscriptionGroupKey(key: String) = key.startsWith("sub:")

internal fun VpnProfile.belongsToSubscriptionGroup(key: String): Boolean =
    protocol == "v2rayNG" && isSubscriptionGroupKey(key) && username == key

internal sealed interface SubscriptionEndpoint {
    class Verified(val url: String) : SubscriptionEndpoint {
        val metadataKey: String get() = url
    }

    class Conflict(val canUseOriginal: Boolean) : SubscriptionEndpoint
    data object Unavailable : SubscriptionEndpoint

    val verified: Verified?
        get() = this as? Verified

    val recoveryMessage: String
        get() = when (this) {
            is Verified -> ""
            is Conflict -> if (canUseOriginal) {
                "Saved links disagree. Verify the original link with your provider, then confirm it in Edit Subscription."
            } else {
                "Saved links disagree. Add a verified link from your provider as a new subscription. This group stays saved."
            }
            Unavailable -> "Subscription link unavailable. Add a verified link from your provider as a new subscription."
        }
}

internal fun validSubscriptionUrl(input: String): String? {
    val uri = runCatching { URI(input) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) && !uri.scheme.equals("http", ignoreCase = true)) return null
    return input.takeIf { uri.host != null && uri.rawUserInfo == null && uri.port in -1..65535 }
}

internal fun resolveOriginalSubscriptionUrl(groupKey: String): String? =
    groupKey.takeIf(::isSubscriptionGroupKey)?.removePrefix("sub:")?.let(::validSubscriptionUrl)

private fun endpointComparisonKey(url: String): String =
    url.substringBefore(':').lowercase(Locale.ROOT) + ":" + url.substringAfter(':')

internal fun resolveSubscriptionEndpoint(groupKey: String, profiles: List<VpnProfile>): SubscriptionEndpoint {
    val rows = profiles.filter { it.belongsToSubscriptionGroup(groupKey) }
    if (rows.isEmpty()) return SubscriptionEndpoint.Unavailable
    val original = resolveOriginalSubscriptionUrl(groupKey)
    val rawValues = rows.map { it.password.trim() }
    val observed = rawValues.filter(String::isNotEmpty).map(::validSubscriptionUrl)
    val keys = observed.filterNotNull().map(::endpointComparisonKey).toSet()
    if (original != null) {
        return if (null in observed || keys.any { it != endpointComparisonKey(original) }) {
            SubscriptionEndpoint.Conflict(canUseOriginal = true)
        } else {
            SubscriptionEndpoint.Verified(original)
        }
    }

    val suffix = groupKey.removePrefix("sub:")
    if (suffix.isBlank() || ':' in suffix || suffix.any(Char::isWhitespace)) return SubscriptionEndpoint.Unavailable
    if (keys.size > 1 || (keys.isNotEmpty() && null in observed)) {
        return SubscriptionEndpoint.Conflict(canUseOriginal = false)
    }
    val candidate = observed.filterNotNull().minOrNull() ?: return SubscriptionEndpoint.Unavailable
    // A legacy row must corroborate its source through the failed-import placeholder
    // or through agreement with the other persisted members of the same subscription.
    val corroborated = rows.size > 1 || rows.single().serverAddress.trim() == candidate
    return if (observed.size == rows.size && null !in observed && corroborated) {
        SubscriptionEndpoint.Verified(candidate)
    } else {
        SubscriptionEndpoint.Unavailable
    }
}

internal data class BackupProfileIdentity(
    val protocol: String,
    val serverAddress: String,
    val name: String,
    val subscriptionGroup: String?
)

internal fun backupProfileIdentity(protocol: String, address: String, name: String, username: String): BackupProfileIdentity =
    BackupProfileIdentity(
        protocol.lowercase(Locale.ROOT),
        address.trim(),
        name.trim(),
        username.takeIf { protocol == "v2rayNG" && isSubscriptionGroupKey(it) }
    )
