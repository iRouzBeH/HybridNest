package dev.rouzbeh.hybridvpn.data.repository

import android.content.Context
import android.content.SharedPreferences
import dev.rouzbeh.hybridvpn.core.routing.RoutingPolicy
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelCommitResult
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelKeyValueStore
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelRepositoryEngine
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelState
import dev.rouzbeh.hybridvpn.core.routing.SplitTunnelTransaction
import dev.rouzbeh.hybridvpn.core.utils.LogRedactor
import dev.rouzbeh.hybridvpn.core.vpn.v2ray.V2raySettings
import dev.rouzbeh.hybridvpn.feature.dashboard.SubscriptionHeaderMeta
import dev.rouzbeh.hybridvpn.feature.dashboard.V2rayTabOrderResolver
import org.json.JSONObject
import java.net.IDN
import java.net.URLDecoder
import java.util.Locale

/**
 * Source of truth for user settings and protocol configurations.
 */
class SettingsRepository(private val context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("hybridvpn_settings", Context.MODE_PRIVATE)

    init {
        migrateLegacyShecanDnsDefaultIfNeeded()
        syncRuntimeSettings()
    }

    // --- Per-App Routing & Split Tunneling Profile Settings ---

    private val prefsSplitTunnelStore: SplitTunnelKeyValueStore = object : SplitTunnelKeyValueStore {
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            prefs.getBoolean(key, defaultValue)

        override fun getLong(key: String, defaultValue: Long): Long =
            prefs.getLong(key, defaultValue)

        override fun getString(key: String, defaultValue: String?): String? =
            prefs.getString(key, defaultValue)

        override fun getStringSet(key: String): Set<String> =
            prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()

        override fun contains(key: String): Boolean =
            prefs.contains(key)

        override fun commitTransaction(block: SplitTunnelTransaction.() -> Unit): Boolean {
            val editor = prefs.edit()
            val tx = object : SplitTunnelTransaction {
                override fun putBoolean(key: String, value: Boolean) {
                    editor.putBoolean(key, value)
                }

                override fun putLong(key: String, value: Long) {
                    editor.putLong(key, value)
                }

                override fun putString(key: String, value: String) {
                    editor.putString(key, value)
                }

                override fun putStringSet(key: String, values: Set<String>) {
                    editor.putStringSet(key, HashSet(values))
                }
            }
            tx.block()
            return editor.commit()
        }
    }

    private val splitTunnelEngine = SplitTunnelRepositoryEngine(
        store = prefsSplitTunnelStore,
        ownPackageName = context.packageName
    )

    fun migrateLegacySplitTunnelIfNeeded(): SplitTunnelState = synchronized(routingStateLock) {
        splitTunnelEngine.migrateIfNeeded()
    }

    fun getSplitTunnelState(): SplitTunnelState = synchronized(routingStateLock) {
        splitTunnelEngine.readState()
    }

    fun commitSplitTunnelState(newState: SplitTunnelState): SplitTunnelCommitResult =
        synchronized(routingStateLock) {
            splitTunnelEngine.commitState(newState)
        }

    fun isPerAppEnabled(): Boolean = synchronized(routingStateLock) {
        splitTunnelEngine.snapshotRoutingPolicy().enabled
    }

    fun setPerAppEnabled(enabled: Boolean) = synchronized(routingStateLock) {
        prefs.edit().putBoolean(KEY_PER_APP_ENABLED, enabled).apply()
    }

    fun isBypassMode(): Boolean = synchronized(routingStateLock) {
        val state = splitTunnelEngine.readState()
        val effective = state.toEffectiveRoutingTuple()
        if (state.isEnabled) {
            effective.mode == RoutingPolicy.Mode.BYPASS
        } else {
            state.activeProfile?.mode == RoutingPolicy.Mode.BYPASS ||
                prefs.getBoolean(KEY_BYPASS_MODE, false)
        }
    }

    fun setBypassMode(enabled: Boolean) = synchronized(routingStateLock) {
        prefs.edit().putBoolean(KEY_BYPASS_MODE, enabled).apply()
    }

    fun getSelectedApps(): Set<String> = synchronized(routingStateLock) {
        val state = splitTunnelEngine.readState()
        state.activeProfile?.packages
            ?: state.legacyRecovery?.packages
            ?: (prefs.getStringSet(KEY_SELECTED_APPS, emptySet())?.toSet() ?: emptySet())
    }

    fun setSelectedApps(packageNames: Set<String>) = synchronized(routingStateLock) {
        prefs.edit().putStringSet(KEY_SELECTED_APPS, HashSet(packageNames)).apply()
    }

    /**
     * Monotonic policy revision, bumped on every routing-affecting change.
     * Survives process restarts; establishes session identity for the policy
     * snapshot captured at each connection start.
     */
    fun getRoutingRevision(): Long = synchronized(routingStateLock) {
        prefs.getLong(KEY_ROUTING_REVISION, 0L)
    }

    fun snapshotRoutingPolicy(): RoutingPolicy = synchronized(routingStateLock) {
        splitTunnelEngine.snapshotRoutingPolicy()
    }

    private fun bumpRevisionInternal(editor: SharedPreferences.Editor) {
        val next = prefs.getLong(KEY_ROUTING_REVISION, 0L) + 1
        editor.putLong(KEY_ROUTING_REVISION, next)
    }

    fun bumpRoutingRevision() {
        synchronized(routingStateLock) {
            prefs.edit().let { bumpRevisionInternal(it); it.apply() }
        }
    }

    fun setPerAppEnabledAndBump(enabled: Boolean) {
        synchronized(routingStateLock) {
            prefs.edit().let { bumpRevisionInternal(it); it.putBoolean(KEY_PER_APP_ENABLED, enabled).apply() }
        }
    }

    fun setBypassModeAndBump(enabled: Boolean) {
        synchronized(routingStateLock) {
            prefs.edit().let { bumpRevisionInternal(it); it.putBoolean(KEY_BYPASS_MODE, enabled).apply() }
        }
    }

    fun setSelectedAppsAndBump(packageNames: Set<String>) {
        synchronized(routingStateLock) {
            prefs.edit().let {
                bumpRevisionInternal(it)
                it.putStringSet(KEY_SELECTED_APPS, HashSet(packageNames)).apply()
            }
        }
    }

    // --- AnyConnect (OpenConnect) Settings ---

    fun isOpenConnectDtlsEnabled(): Boolean = prefs.getBoolean(KEY_OC_DTLS_ENABLED, true)
    fun setOpenConnectDtlsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OC_DTLS_ENABLED, enabled).apply()
        syncRuntimeSettings()
    }

    fun getOpenConnectMtu(): Int = prefs.getInt(KEY_OC_MTU, 1400).coerceIn(1280, 1500)
    fun setOpenConnectMtu(mtu: Int) {
        prefs.edit().putInt(KEY_OC_MTU, mtu.coerceIn(1280, 1500)).apply()
        syncRuntimeSettings()
    }

    fun getOpenConnectDpdTimeout(): Int = prefs.getInt(KEY_OC_DPD_TIMEOUT, 300).coerceIn(30, 600)
    fun setOpenConnectDpdTimeout(timeout: Int) {
        prefs.edit().putInt(KEY_OC_DPD_TIMEOUT, timeout.coerceIn(30, 600)).apply()
        syncRuntimeSettings()
    }

    fun getOpenConnectFallbackDns(): String {
        val raw = prefs.getString(KEY_OC_FALLBACK_DNS, DEFAULT_OC_FALLBACK_DNS)?.trim().orEmpty()
        return if (SettingsValidator.isValidIpv4(raw)) raw else DEFAULT_OC_FALLBACK_DNS
    }

    fun setOpenConnectFallbackDns(dns: String) {
        val trimmed = dns.trim()
        if (!SettingsValidator.isValidIpv4(trimmed)) return
        prefs.edit().putString(KEY_OC_FALLBACK_DNS, trimmed).apply()
        syncRuntimeSettings()
    }

    fun resetOpenConnectSettings() {
        prefs.edit()
            .remove(KEY_OC_DTLS_ENABLED)
            .remove(KEY_OC_MTU)
            .remove(KEY_OC_DPD_TIMEOUT)
            .remove(KEY_OC_FALLBACK_DNS)
            .apply()
        syncRuntimeSettings()
    }

    // --- WireGuard Settings ---

    fun getWireGuardMtuOverride(): Int {
        val v = prefs.getInt(KEY_WG_MTU_OVERRIDE, V2raySettings.DEFAULT_WG_MTU_OVERRIDE)
        return if (v <= 0) 0 else v.coerceIn(1280, 1500)
    }
    fun setWireGuardMtuOverride(mtu: Int) {
        val v = if (mtu <= 0) 0 else mtu.coerceIn(1280, 1500)
        prefs.edit().putInt(KEY_WG_MTU_OVERRIDE, v).apply()
        syncRuntimeSettings()
    }

    fun getWireGuardKeepAliveOverride(): Int {
        val v = prefs.getInt(KEY_WG_KEEPALIVE_OVERRIDE, V2raySettings.DEFAULT_WG_KEEPALIVE_OVERRIDE)
        return if (v < 0) -1 else v.coerceIn(0, 300)
    }
    fun setWireGuardKeepAliveOverride(keepAlive: Int) {
        val v = if (keepAlive < 0) -1 else keepAlive.coerceIn(0, 300)
        prefs.edit().putInt(KEY_WG_KEEPALIVE_OVERRIDE, v).apply()
        syncRuntimeSettings()
    }

    fun getWireGuardTunnelDns(): String {
        val raw = prefs.getString(KEY_WG_TUNNEL_DNS, V2raySettings.DEFAULT_WG_TUNNEL_DNS)?.trim().orEmpty()
        return if (SettingsValidator.isValidIpv4(raw)) raw else V2raySettings.DEFAULT_WG_TUNNEL_DNS
    }

    fun setWireGuardTunnelDns(dns: String) {
        val trimmed = dns.trim()
        if (!SettingsValidator.isValidIpv4(trimmed)) return
        prefs.edit().putString(KEY_WG_TUNNEL_DNS, trimmed).apply()
        syncRuntimeSettings()
    }

    fun isWireGuardBootstrapResolveEnabled(): Boolean =
        prefs.getBoolean(KEY_WG_BOOTSTRAP_RESOLVE, V2raySettings.DEFAULT_WG_BOOTSTRAP_RESOLVE)
    fun setWireGuardBootstrapResolveEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WG_BOOTSTRAP_RESOLVE, enabled).apply()
        syncRuntimeSettings()
    }

    fun resetWireGuardSettings() {
        prefs.edit()
            .remove(KEY_WG_MTU_OVERRIDE)
            .remove(KEY_WG_KEEPALIVE_OVERRIDE)
            .remove(KEY_WG_TUNNEL_DNS)
            .remove(KEY_WG_BOOTSTRAP_RESOLVE)
            .apply()
        syncRuntimeSettings()
    }

    // --- v2rayNG (Xray) Settings ---

    fun getV2rayVpnDns(): String {
        val raw = prefs.getString(KEY_V2RAY_VPN_DNS, V2raySettings.DEFAULT_VPN_DNS)?.trim().orEmpty()
        return if (SettingsValidator.isValidIpv4(raw)) raw else V2raySettings.DEFAULT_VPN_DNS
    }

    fun setV2rayVpnDns(dns: String) {
        val trimmed = dns.trim()
        if (!SettingsValidator.isValidIpv4(trimmed)) return
        prefs.edit().putString(KEY_V2RAY_VPN_DNS, trimmed).apply()
        syncRuntimeSettings()
    }

    fun getV2rayRemoteDns(): String {
        val raw = prefs.getString(KEY_V2RAY_REMOTE_DNS, V2raySettings.DEFAULT_REMOTE_DNS)?.trim().orEmpty()
        return if (SettingsValidator.isValidXrayDnsAddress(raw)) raw else V2raySettings.DEFAULT_REMOTE_DNS
    }

    fun setV2rayRemoteDns(dns: String) {
        val trimmed = dns.trim()
        if (!SettingsValidator.isValidXrayDnsAddress(trimmed)) return
        prefs.edit().putString(KEY_V2RAY_REMOTE_DNS, trimmed).apply()
        syncRuntimeSettings()
    }

    fun getV2rayDomesticDns(): String {
        val raw = prefs.getString(KEY_V2RAY_DOMESTIC_DNS, V2raySettings.DEFAULT_DOMESTIC_DNS)?.trim().orEmpty()
        return if (SettingsValidator.isValidXrayDnsAddress(raw)) raw else V2raySettings.DEFAULT_DOMESTIC_DNS
    }

    fun setV2rayDomesticDns(dns: String) {
        val trimmed = dns.trim()
        if (!SettingsValidator.isValidXrayDnsAddress(trimmed)) return
        prefs.edit().putString(KEY_V2RAY_DOMESTIC_DNS, trimmed).apply()
        syncRuntimeSettings()
    }

    fun isV2raySniffingEnabled(): Boolean =
        prefs.getBoolean(KEY_V2RAY_SNIFFING_ENABLED, V2raySettings.DEFAULT_SNIFFING_ENABLED)
    fun setV2raySniffingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_V2RAY_SNIFFING_ENABLED, enabled).apply()
        syncRuntimeSettings()
    }

    fun isV2rayMuxEnabled(): Boolean =
        prefs.getBoolean(KEY_V2RAY_MUX_ENABLED, V2raySettings.DEFAULT_MUX_ENABLED)
    fun setV2rayMuxEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_V2RAY_MUX_ENABLED, enabled).apply()
        syncRuntimeSettings()
    }

    fun getV2rayMuxConcurrency(): Int =
        prefs.getInt(KEY_V2RAY_MUX_CONCURRENCY, V2raySettings.DEFAULT_MUX_CONCURRENCY).coerceIn(1, 64)
    fun setV2rayMuxConcurrency(concurrency: Int) {
        prefs.edit().putInt(KEY_V2RAY_MUX_CONCURRENCY, concurrency.coerceIn(1, 64)).apply()
        syncRuntimeSettings()
    }

    fun getV2rayMuxQuicPolicy(): String {
        val normalized = prefs.getString(KEY_V2RAY_MUX_QUIC_POLICY, V2raySettings.DEFAULT_MUX_XUDP_QUIC)
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        return if (normalized == "reject" || normalized == "allow") normalized else V2raySettings.DEFAULT_MUX_XUDP_QUIC
    }

    fun setV2rayMuxQuicPolicy(policy: String) {
        val normalized = policy.trim().lowercase(Locale.ROOT)
        if (normalized != "reject" && normalized != "allow") return
        prefs.edit().putString(KEY_V2RAY_MUX_QUIC_POLICY, normalized).apply()
        syncRuntimeSettings()
    }

    fun isV2rayBypassLanEnabled(): Boolean =
        prefs.getBoolean(KEY_V2RAY_BYPASS_LAN, V2raySettings.DEFAULT_BYPASS_LAN)
    fun setV2rayBypassLanEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_V2RAY_BYPASS_LAN, enabled).apply()
        syncRuntimeSettings()
    }

    fun resetV2raySettings() {
        prefs.edit()
            .remove(KEY_V2RAY_VPN_DNS)
            .remove(KEY_V2RAY_REMOTE_DNS)
            .remove(KEY_V2RAY_DOMESTIC_DNS)
            .remove(KEY_V2RAY_SNIFFING_ENABLED)
            .remove(KEY_V2RAY_MUX_ENABLED)
            .remove(KEY_V2RAY_MUX_CONCURRENCY)
            .remove(KEY_V2RAY_MUX_QUIC_POLICY)
            .remove(KEY_V2RAY_BYPASS_LAN)
            .apply()
        syncRuntimeSettings()
    }

    // --- General Features Settings ---

    fun isConnectivityCheckEnabled(): Boolean =
        prefs.getBoolean(KEY_CONNECTIVITY_CHECK_ENABLED, true)
    fun setConnectivityCheckEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONNECTIVITY_CHECK_ENABLED, enabled).apply()
        syncRuntimeSettings()
    }

    fun getPingTestUrl(): String {
        val raw = prefs.getString(KEY_PING_TEST_URL, DEFAULT_PING_TEST_URL)?.trim().orEmpty()
        return if (SettingsValidator.isValidHttpUrl(raw)) raw else DEFAULT_PING_TEST_URL
    }

    fun setPingTestUrl(url: String) {
        val trimmed = url.trim()
        if (!SettingsValidator.isValidHttpUrl(trimmed)) return
        prefs.edit().putString(KEY_PING_TEST_URL, trimmed).apply()
        syncRuntimeSettings()
    }

    fun getSubUserAgent(): String {
        val raw = prefs.getString(KEY_SUB_USER_AGENT, DEFAULT_SUB_USER_AGENT).orEmpty()
        return SettingsValidator.sanitizeUserAgent(raw, DEFAULT_SUB_USER_AGENT)
    }

    fun setSubUserAgent(userAgent: String) {
        val sanitized = SettingsValidator.sanitizeUserAgent(userAgent, DEFAULT_SUB_USER_AGENT)
        prefs.edit().putString(KEY_SUB_USER_AGENT, sanitized).apply()
        syncRuntimeSettings()
    }

    fun isStrictLogRedactionEnabled(): Boolean =
        prefs.getBoolean(KEY_STRICT_LOG_REDACTION, true)
    fun setStrictLogRedactionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STRICT_LOG_REDACTION, enabled).apply()
        syncRuntimeSettings()
    }

    fun getBypassedDomains(): Set<String> =
        resolveBypassedDomains(
            hasStoredKey = prefs.contains(KEY_BYPASSED_DOMAINS),
            isConfigured = prefs.getBoolean(KEY_BYPASSED_DOMAINS_CONFIGURED, false),
            storedDomains = prefs.getStringSet(KEY_BYPASSED_DOMAINS, null)
        )

    fun setBypassedDomains(domains: Set<String>) {
        val normalized = domains.flatMap { parseAndNormalizeDomainEntries(it) }
            .filter { it.isNotBlank() }
            .toSet()
        prefs.edit()
            .putStringSet(KEY_BYPASSED_DOMAINS, HashSet(normalized))
            .putBoolean(KEY_BYPASSED_DOMAINS_CONFIGURED, true)
            .apply()
        syncRuntimeSettings()
    }

    fun addBypassedDomain(domain: String) {
        val entries = parseAndNormalizeDomainEntries(domain)
        if (entries.isNotEmpty()) {
            setBypassedDomains(getBypassedDomains() + entries)
        }
    }

    fun removeBypassedDomain(domain: String) {
        setBypassedDomains(getBypassedDomains() - domain)
    }

    fun isAllowLanHotspotEnabled(): Boolean =
        prefs.getBoolean(KEY_ALLOW_LAN_HOTSPOT, false)

    fun setAllowLanHotspotEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_LAN_HOTSPOT, enabled).apply()
        syncRuntimeSettings()
    }

    fun resetFeatureSettings() {
        prefs.edit()
            .remove(KEY_CONNECTIVITY_CHECK_ENABLED)
            .remove(KEY_PING_TEST_URL)
            .remove(KEY_SUB_USER_AGENT)
            .remove(KEY_STRICT_LOG_REDACTION)
            .remove(KEY_BYPASSED_DOMAINS)
            .remove(KEY_BYPASSED_DOMAINS_CONFIGURED)
            .remove(KEY_ALLOW_LAN_HOTSPOT)
            .apply()
        syncRuntimeSettings()
    }

    private fun migrateLegacyShecanDnsDefaultIfNeeded() {
        if (prefs.getBoolean(KEY_MIGRATED_SHECAN_DEFAULT_V13, false)) return
        val editor = prefs.edit().putBoolean(KEY_MIGRATED_SHECAN_DEFAULT_V13, true)
        val storedDomestic = prefs.getString(KEY_V2RAY_DOMESTIC_DNS, null)?.trim()
        if (storedDomestic == LEGACY_SHECAN_DNS) {
            editor.putString(KEY_V2RAY_DOMESTIC_DNS, V2raySettings.DEFAULT_DOMESTIC_DNS)
        }
        editor.apply()
    }

    // --- Runtime Sync Method ---

    fun syncRuntimeSettings() {
        V2raySettings.VPN_DNS = getV2rayVpnDns()
        V2raySettings.REMOTE_DNS = getV2rayRemoteDns()
        V2raySettings.DOMESTIC_DNS = getV2rayDomesticDns()
        V2raySettings.SNIFFING_ENABLED = isV2raySniffingEnabled()
        V2raySettings.MUX_ENABLED = isV2rayMuxEnabled()
        V2raySettings.MUX_CONCURRENCY = getV2rayMuxConcurrency()
        V2raySettings.MUX_XUDP_QUIC = getV2rayMuxQuicPolicy()
        V2raySettings.BYPASS_LAN = isV2rayBypassLanEnabled()
        V2raySettings.BYPASSED_DOMAINS = getBypassedDomains()
        V2raySettings.ALLOW_LAN_HOTSPOT = isAllowLanHotspotEnabled()

        V2raySettings.WG_MTU_OVERRIDE = getWireGuardMtuOverride()
        V2raySettings.WG_KEEPALIVE_OVERRIDE = getWireGuardKeepAliveOverride()
        V2raySettings.WG_TUNNEL_DNS = getWireGuardTunnelDns()
        V2raySettings.WG_BOOTSTRAP_RESOLVE = isWireGuardBootstrapResolveEnabled()

        LogRedactor.strictRedactionEnabled = isStrictLogRedactionEnabled()
    }

    // --- Protocol & Server Persistence ---

    fun getLastSelectedProtocol(): String? {
        val proto = prefs.getString(KEY_LAST_SELECTED_PROTOCOL, null)
        return if (proto in VALID_PROTOCOLS) proto else null
    }

    fun setLastSelectedProtocol(protocol: String) {
        if (protocol in VALID_PROTOCOLS) {
            prefs.edit().putString(KEY_LAST_SELECTED_PROTOCOL, protocol).apply()
        }
    }

    fun getLastServerId(protocol: String): Int? {
        if (protocol !in VALID_PROTOCOLS) return null
        val key = KEY_LAST_SERVER_ID_PREFIX + protocol
        if (!prefs.contains(key)) return null
        val id = prefs.getInt(key, -1)
        return if (id > 0) id else null
    }

    fun setLastServerId(protocol: String, profileId: Int) {
        if (protocol in VALID_PROTOCOLS && profileId > 0) {
            prefs.edit().putInt(KEY_LAST_SERVER_ID_PREFIX + protocol, profileId).apply()
        }
    }

    fun clearLastServerId(protocol: String) {
        prefs.edit().remove(KEY_LAST_SERVER_ID_PREFIX + protocol).apply()
    }

    // --- v2rayNG Tab Persistence & Migration ---

    fun getV2rayTabOrder(): List<String> {
        val raw = prefs.getString(KEY_V2RAY_TAB_ORDER, null)
        return V2rayTabOrderResolver.decodeTabOrder(raw)
    }

    fun setV2rayTabOrder(order: List<String>) {
        val encoded = V2rayTabOrderResolver.encodeTabOrder(order)
        prefs.edit().putString(KEY_V2RAY_TAB_ORDER, encoded).apply()
    }

    fun getV2rayLastSelectedTab(): String? {
        val tab = prefs.getString(KEY_V2RAY_LAST_SELECTED_TAB, null)?.trim()
        return if (!tab.isNullOrBlank()) tab else null
    }

    fun setV2rayLastSelectedTab(tabKey: String) {
        val trimmed = tabKey.trim()
        if (trimmed.isNotBlank()) {
            prefs.edit().putString(KEY_V2RAY_LAST_SELECTED_TAB, trimmed).apply()
        }
    }

    fun migrateLegacyTabPrefsIfNeeded(targetContext: Context = context) {
        if (prefs.getBoolean(KEY_LEGACY_TAB_PREFS_MIGRATED, false)) return
        val legacyPrefs = targetContext.getSharedPreferences("tab_prefs", Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_V2RAY_TAB_ORDER)) {
            val legacyOrderRaw = legacyPrefs.getString("order", null)
            val decoded = V2rayTabOrderResolver.decodeTabOrder(legacyOrderRaw)
            if (decoded.size > 1) {
                setV2rayTabOrder(decoded)
            }
        }
        if (!prefs.contains(KEY_V2RAY_LAST_SELECTED_TAB)) {
            val legacyTab = legacyPrefs.getString("last_selected_tab", null)?.trim()
            if (!legacyTab.isNullOrBlank()) {
                setV2rayLastSelectedTab(legacyTab)
            }
        }
        prefs.edit().putBoolean(KEY_LEGACY_TAB_PREFS_MIGRATED, true).apply()
    }

    // --- v2rayNG Subscription HTTP Metadata ---

    private fun normalizeSubMetaKey(subKeyOrUrl: String): String =
        subKeyOrUrl.trim().removePrefix("sub:").trim()

    fun saveSubscriptionMeta(subUrl: String, meta: SubscriptionHeaderMeta) {
        val key = normalizeSubMetaKey(subUrl)
        if (key.isEmpty()) return
        val root = try {
            val raw = prefs.getString(KEY_SUBSCRIPTION_HEADER_META, null)
            if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
        root.put(key, meta.toJson())
        prefs.edit().putString(KEY_SUBSCRIPTION_HEADER_META, root.toString()).apply()
    }

    fun getSubscriptionMeta(subUrl: String): SubscriptionHeaderMeta? {
        val key = normalizeSubMetaKey(subUrl)
        if (key.isEmpty()) return null
        return getAllSubscriptionMeta()[key]
    }

    fun getAllSubscriptionMeta(): Map<String, SubscriptionHeaderMeta> {
        val raw = prefs.getString(KEY_SUBSCRIPTION_HEADER_META, null)
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val root = JSONObject(raw)
            val result = LinkedHashMap<String, SubscriptionHeaderMeta>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = root.optJSONObject(k) ?: continue
                val parsed = SubscriptionHeaderMeta.fromJson(obj) ?: continue
                if (k.isNotBlank()) {
                    result[k] = parsed
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun removeSubscriptionMeta(subUrl: String) {
        val key = normalizeSubMetaKey(subUrl)
        if (key.isEmpty()) return
        val raw = prefs.getString(KEY_SUBSCRIPTION_HEADER_META, null)
        if (raw.isNullOrBlank()) return
        try {
            val root = JSONObject(raw)
            if (root.has(key)) {
                root.remove(key)
                prefs.edit().putString(KEY_SUBSCRIPTION_HEADER_META, root.toString()).apply()
            }
        } catch (_: Exception) {
            prefs.edit().remove(KEY_SUBSCRIPTION_HEADER_META).apply()
        }
    }

    companion object {
        /**
         * Parses a potentially multi-domain or complex input string (e.g. Google redirect URLs,
         * comma/space/newline separated domains) into a deduplicated list of valid normalized domains.
         */
        fun parseAndNormalizeDomainEntries(rawInput: String): List<String> {
            if (rawInput.isBlank()) return emptyList()

            val initialTokens = rawInput.trim().split(Regex("[\\s;]+")).filter { it.isNotBlank() }
            val candidateTokens = mutableListOf<String>()

            for (token in initialTokens) {
                if (token.startsWith("regexp:", ignoreCase = true)) {
                    val clean = token.trim().trimEnd(',')
                    if (clean.isNotBlank()) candidateTokens.add(clean)
                } else {
                    val subTokens = token.split(',').map { it.trim() }.filter { it.isNotBlank() }
                    candidateTokens.addAll(subTokens)
                }
            }

            return candidateTokens
                .map { normalizeDomainEntry(it) }
                .filter { it.isNotBlank() }
                .distinct()
        }

        /**
         * Normalizes a single domain or URL entry into a clean domain rule (e.g. "shad.ir" or ".ir").
         * Returns an empty string "" if the input is malformed, invalid, or cannot be resolved.
         */
        fun normalizeDomainEntry(entry: String): String {
            return normalizeDomainEntryInternal(entry, depth = 0)
        }

        private fun normalizeDomainEntryInternal(entry: String, depth: Int): String {
            if (depth > 3) return ""
            var s = entry.trim().trim('"', '\'')
            if (s.isEmpty()) return ""

            // 1. Explicit Xray routing prefixes (geosite:, domain:, full:, regexp:)
            val xrayPrefixes = listOf("geosite:", "domain:", "full:", "regexp:")
            for (prefix in xrayPrefixes) {
                if (s.startsWith(prefix, ignoreCase = true)) {
                    val ruleType = prefix.lowercase(Locale.ROOT)
                    val rest = s.substring(prefix.length).trim().lowercase(Locale.ROOT)
                    return if (rest.isNotEmpty() && !rest.any { it.isWhitespace() || it.isISOControl() }) {
                        "$ruleType$rest"
                    } else {
                        ""
                    }
                }
            }

            // Optional percent-decode for direct URL-encoded inputs (e.g. https%3A%2F%2F...)
            if (s.contains('%')) {
                s = try {
                    URLDecoder.decode(s, "UTF-8")
                } catch (_: Exception) {
                    s
                }
            }

            // 2. Google Redirect URL Extraction
            val googleCandidate = s.replace(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://"), "")
            if (googleCandidate.contains('?')) {
                val beforeQuery = googleCandidate.substringBefore('?')
                val query = googleCandidate.substringAfter('?')
                if (beforeQuery.contains('/')) {
                    val rawHost = beforeQuery.substringBefore('/')
                    val hostWithoutCreds = if (rawHost.contains('@')) rawHost.substringAfterLast('@') else rawHost
                    val host = (if (hostWithoutCreds.contains(':')) hostWithoutCreds.substringBefore(':') else hostWithoutCreds).lowercase(Locale.ROOT)
                    val path = "/" + beforeQuery.substringAfter('/').trim('/')

                    val isGoogleHost = host == "google.com" ||
                        host == "www.google.com" ||
                        host.startsWith("google.") ||
                        host.startsWith("www.google.") ||
                        host.contains(".google.")

                    if (isGoogleHost && path == "/url") {
                        val cleanQuery = query.substringBefore('#').replace("&amp;", "&")
                        val params = cleanQuery.split('&').mapNotNull { param ->
                            val eq = param.indexOf('=')
                            if (eq != -1) {
                                val k = param.substring(0, eq).trim()
                                val v = param.substring(eq + 1).trim()
                                k to v
                            } else null
                        }
                        val rawTarget = params.firstOrNull { it.first == "url" && it.second.isNotEmpty() }?.second
                            ?: params.firstOrNull { it.first == "q" && it.second.isNotEmpty() }?.second

                        if (rawTarget.isNullOrBlank()) {
                            return "" // Reject: Google redirect link missing target URL
                        }
                        var decodedTarget = try {
                            URLDecoder.decode(rawTarget, "UTF-8")
                        } catch (_: Exception) {
                            rawTarget
                        }
                        if (decodedTarget.contains('%')) {
                            decodedTarget = try {
                                URLDecoder.decode(decodedTarget, "UTF-8")
                            } catch (_: Exception) {
                                decodedTarget
                            }
                        }
                        return normalizeDomainEntryInternal(decodedTarget, depth + 1)
                    }
                }
            }

            // 3. Scheme removal
            s = s.replace(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://"), "")

            // 4. Credentials removal
            if (s.contains('@')) {
                s = s.substringAfterLast('@')
            }

            // 5. Path, query, fragment removal
            s = s.substringBefore('/').substringBefore('?').substringBefore('#')

            // 6. Port removal (and reject bracketed IPv6)
            if (s.startsWith('[') || s.endsWith(']')) return ""
            if (s.contains(':')) {
                s = s.substringBefore(':')
            }
            s = s.trim()
            if (s.isEmpty()) return ""

            // 7. Case conversion & trailing dots
            s = s.lowercase(Locale.ROOT).trimEnd('.')
            if (s.isEmpty()) return ""

            // 8. Leading dot & www. prefix handling
            val hasLeadingDot = s.startsWith('.')
            var coreDomain = s.trimStart('.')
            if (coreDomain.startsWith("www.") && coreDomain.substringAfter("www.").contains('.')) {
                coreDomain = coreDomain.removePrefix("www.")
            }
            coreDomain = coreDomain.trim()
            if (coreDomain.isEmpty()) return ""

            // 9. IDN / Punycode conversion
            val asciiDomain = try {
                IDN.toASCII(coreDomain, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT)
            } catch (_: Exception) {
                return ""
            }

            // 10. Strict domain validation
            if (asciiDomain.isEmpty() || asciiDomain.length > 253 || asciiDomain.any { it.isWhitespace() || it.isISOControl() }) {
                return ""
            }

            // Reject raw IPv4 literals (4 numeric octets)
            if (asciiDomain.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$"""))) {
                return ""
            }

            val labels = asciiDomain.split('.')

            // Case A: Single-label TLD rule with leading dot (e.g. .ir or .xn--mgba3a4f16a)
            if (hasLeadingDot && labels.size == 1) {
                val tld = labels[0]
                val isValidTld = tld.matches(Regex("^[a-z]{2,63}$")) || tld.matches(Regex("^xn--[a-z0-9-]{1,59}$"))
                return if (isValidTld) ".$tld" else ""
            }

            // Case B: Full domain (requires at least 2 labels)
            if (labels.size < 2) {
                return ""
            }

            for (label in labels) {
                if (label.isEmpty() || label.length > 63) return ""
                if (label.startsWith('-') || label.endsWith('-')) return ""
                if (!label.matches(Regex("^[a-z0-9-]+$"))) return ""
            }

            val tld = labels.last()
            val isValidTld = tld.matches(Regex("^[a-z]{2,63}$")) || tld.matches(Regex("^xn--[a-z0-9-]{1,59}$"))
            if (!isValidTld) return ""

            return asciiDomain
        }

        private val routingStateLock = Any()

        private const val KEY_PER_APP_ENABLED = SplitTunnelRepositoryEngine.KEY_PER_APP_ENABLED
        private const val KEY_BYPASS_MODE = SplitTunnelRepositoryEngine.KEY_BYPASS_MODE
        private const val KEY_SELECTED_APPS = SplitTunnelRepositoryEngine.KEY_SELECTED_APPS
        private const val KEY_ROUTING_REVISION = SplitTunnelRepositoryEngine.KEY_ROUTING_REVISION

        // Protocol & Server Persistence
        private const val KEY_LAST_SELECTED_PROTOCOL = "last_selected_protocol"
        private const val KEY_LAST_SERVER_ID_PREFIX = "last_server_id_"
        private const val KEY_V2RAY_TAB_ORDER = "v2ray_tab_order"
        private const val KEY_V2RAY_LAST_SELECTED_TAB = "v2ray_last_selected_tab"
        private const val KEY_LEGACY_TAB_PREFS_MIGRATED = "legacy_tab_prefs_migrated"
        private const val KEY_SUBSCRIPTION_HEADER_META = "v2ray_sub_header_meta"
        private val VALID_PROTOCOLS = setOf("OpenConnect", "WireGuard", "v2rayNG")

        const val DEFAULT_OC_FALLBACK_DNS = "8.8.8.8"
        const val DEFAULT_PING_TEST_URL = "https://www.google.com/generate_204"
        const val DEFAULT_SUB_USER_AGENT = SettingsValidator.DEFAULT_SUB_USER_AGENT
        private const val KEY_MIGRATED_SHECAN_DEFAULT_V13 = "migrated_shecan_default_v13"
        private const val LEGACY_SHECAN_DNS = "178.22.122.100"

        // AnyConnect
        private const val KEY_OC_DTLS_ENABLED = "oc_dtls_enabled"
        private const val KEY_OC_MTU = "oc_mtu"
        private const val KEY_OC_DPD_TIMEOUT = "oc_dpd_timeout"
        private const val KEY_OC_FALLBACK_DNS = "oc_fallback_dns"

        // WireGuard
        private const val KEY_WG_MTU_OVERRIDE = "wg_mtu_override"
        private const val KEY_WG_KEEPALIVE_OVERRIDE = "wg_keepalive_override"
        private const val KEY_WG_TUNNEL_DNS = "wg_tunnel_dns"
        private const val KEY_WG_BOOTSTRAP_RESOLVE = "wg_bootstrap_resolve"

        // v2rayNG
        private const val KEY_V2RAY_VPN_DNS = "v2ray_vpn_dns"
        private const val KEY_V2RAY_REMOTE_DNS = "v2ray_remote_dns"
        private const val KEY_V2RAY_DOMESTIC_DNS = "v2ray_domestic_dns"
        private const val KEY_V2RAY_SNIFFING_ENABLED = "v2ray_sniffing_enabled"
        private const val KEY_V2RAY_MUX_ENABLED = "v2ray_mux_enabled"
        private const val KEY_V2RAY_MUX_CONCURRENCY = "v2ray_mux_concurrency"
        private const val KEY_V2RAY_MUX_QUIC_POLICY = "v2ray_mux_quic_policy"
        private const val KEY_V2RAY_BYPASS_LAN = "v2ray_bypass_lan"

        // Features
        val DEFAULT_BYPASSED_DOMAINS: Set<String> = setOf(".ir")
        private const val KEY_BYPASSED_DOMAINS_CONFIGURED = "feature_bypassed_domains_configured"
        private const val KEY_CONNECTIVITY_CHECK_ENABLED = "feature_connectivity_check_enabled"
        private const val KEY_PING_TEST_URL = "feature_ping_test_url"
        private const val KEY_SUB_USER_AGENT = "feature_sub_user_agent"
        private const val KEY_STRICT_LOG_REDACTION = "feature_strict_log_redaction"
        private const val KEY_BYPASSED_DOMAINS = "feature_bypassed_domains"
        private const val KEY_ALLOW_LAN_HOTSPOT = "feature_allow_lan_hotspot"

        fun resolveBypassedDomains(
            hasStoredKey: Boolean,
            isConfigured: Boolean,
            storedDomains: Set<String>?
        ): Set<String> {
            if (isConfigured) {
                return storedDomains?.toSet() ?: emptySet()
            }
            if (hasStoredKey && !storedDomains.isNullOrEmpty()) {
                return storedDomains.toSet()
            }
            return DEFAULT_BYPASSED_DOMAINS
        }
    }
}
