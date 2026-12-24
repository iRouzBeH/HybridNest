package dev.rouzbeh.hybridvpn.feature.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class BuildDiagnosticsTest {
    @Test
    fun formatsReportedPackageAndDeviceMetadataWithoutInferringAlignment() {
        val build = BuildDiagnostics("1.3", 4, 36, listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("v1.3", build.versionLabel)
        assertEquals("Build 4", build.buildLabel)
        assertEquals("SDK 36", build.targetLabel)
        assertEquals("arm64-v8a", build.preferredDeviceAbi)
        assertEquals("Not verified", build.nativeAlignmentLabel)
    }

    @Test
    fun missingMetadataHasNoFabricatedVersionOrAbi() {
        val build = BuildDiagnostics(null, null, null, listOf(""))
        assertEquals("Unavailable", build.versionLabel)
        assertEquals("Build unavailable", build.buildLabel)
        assertEquals("Unavailable", build.targetLabel)
        assertEquals("Unavailable", build.preferredDeviceAbi)
        assertEquals("Not verified", build.nativeAlignmentLabel)
    }
}
