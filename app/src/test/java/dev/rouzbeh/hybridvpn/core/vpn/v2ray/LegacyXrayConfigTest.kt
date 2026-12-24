package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegacyXrayConfigTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun removesOwnedLegacyEntryAndKeepsUnrelatedFiles() {
        val legacy = folder.newFile("xray_config.json").apply { writeText("synthetic private data") }
        val unrelated = folder.newFile("imported.json").apply { writeText("synthetic imported data") }
        assertTrue(removeLegacyXrayConfig(folder.root))
        assertFalse(legacy.exists())
        assertEquals("synthetic imported data", unrelated.readText())
        assertTrue(removeLegacyXrayConfig(folder.root))
    }

    @Test
    fun neverRemovesAnUnrelatedDirectoryOrItsContents() {
        val directory = folder.newFolder("xray_config.json")
        val unrelated = directory.resolve("keep").apply { writeText("synthetic") }
        assertTrue(removeLegacyXrayConfig(folder.root))
        assertTrue(unrelated.isFile)
    }
}
