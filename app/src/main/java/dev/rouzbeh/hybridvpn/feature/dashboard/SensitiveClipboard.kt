package dev.rouzbeh.hybridvpn.feature.dashboard

import android.content.ClipData
import android.os.PersistableBundle

// Android's documented key for marking sensitive clips, compatible with API 24+ (hides previews on API 33+).
internal const val SENSITIVE_CLIP_KEY = "android.content.extra.IS_SENSITIVE"

internal fun applySensitiveClipExtras(existing: PersistableBundle?): PersistableBundle =
    (existing ?: PersistableBundle()).apply {
        putBoolean(SENSITIVE_CLIP_KEY, true)
    }

internal fun ClipData.markSensitive() {
    description.extras = applySensitiveClipExtras(description.extras)
}
