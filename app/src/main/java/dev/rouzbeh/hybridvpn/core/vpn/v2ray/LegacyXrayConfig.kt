package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import java.io.File

/** Removes the single legacy configuration cache file written by previous app versions. */
internal fun removeLegacyXrayConfig(cacheDir: File): Boolean {
    val obsolete = File(cacheDir, "xray_config.json")
    return !obsolete.isFile || obsolete.delete()
}
