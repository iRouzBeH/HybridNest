package dev.rouzbeh.hybridvpn.data.model

import androidx.compose.runtime.Immutable
import java.util.Locale

@Immutable
data class AppInfo(
    val appName: String,
    val packageName: String,
    val isSystemApp: Boolean,
    val normalizedName: String = appName.lowercase(Locale.ROOT),
    val normalizedPackage: String = packageName.lowercase(Locale.ROOT)
)
