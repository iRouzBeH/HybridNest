package dev.rouzbeh.hybridvpn.feature.dashboard

internal class BuildDiagnostics(
    val versionName: String?,
    val versionCode: Long?,
    val targetSdk: Int?,
    deviceAbis: List<String>
) {
    val versionLabel = versionName?.let { "v$it" } ?: "Unavailable"
    val buildLabel = versionCode?.let { "Build $it" } ?: "Build unavailable"
    val targetLabel = targetSdk?.let { "SDK $it" } ?: "Unavailable"
    val preferredDeviceAbi = deviceAbis.firstOrNull { it.isNotBlank() } ?: "Unavailable"

    // This screen has no artifact verifier. Device and package metadata cannot prove ELF alignment.
    val nativeAlignmentLabel = "Not verified"
}
