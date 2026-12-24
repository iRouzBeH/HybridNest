package dev.rouzbeh.hybridvpn.feature.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseSummaryExtractorTest {

    @Test
    fun extract_representativeZeroDragRelease_returnsExactTitleAndIntroBody() {
        val rawBody = """
            ## ⚡ Zero Drag

            A major performance, battery, and weak-network resilience release — introducing true 0-FPS idle rendering, screen-off background pausing, Xray hotspot & congestion tuning, rock-solid server switching, and a refreshed 3D liquid glass icon with a custom native launch animation.

            > **Upgrade-safe:** Install right over `v1.2` — all your saved servers, subscriptions, and settings stay intact.

            ## What's New

            Additional technical release details follow here.
        """.trimIndent()

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertEquals("⚡ Zero Drag", summary!!.title)
        assertEquals(
            "A major performance, battery, and weak-network resilience release — introducing true 0-FPS idle rendering, screen-off background pausing, Xray hotspot & congestion tuning, rock-solid server switching, and a refreshed 3D liquid glass icon with a custom native launch animation.",
            summary.body
        )
        assertEquals(
            "⚡ Zero Drag\n\nA major performance, battery, and weak-network resilience release — introducing true 0-FPS idle rendering, screen-off background pausing, Xray hotspot & congestion tuning, rock-solid server switching, and a refreshed 3D liquid glass icon with a custom native launch animation.",
            summary.toDisplayText()
        )
    }

    @Test
    fun extract_quotedBoldUpgradeSafeBoundary_excludesNoticeAndFollowingSections() {
        val rawBody = """
            ### 🚀 Fast Handover

            Improves tunnel teardown synchronization and keeps reconnects deterministic across Wi-Fi and cellular switches.

            > **Upgrade-safe:** No profile migration is required when upgrading from `v1.3`.

            ### Technical Changelog
            - Fixed teardown race
        """.trimIndent()

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertEquals("🚀 Fast Handover", summary!!.title)
        assertEquals(
            "Improves tunnel teardown synchronization and keeps reconnects deterministic across Wi-Fi and cellular switches.",
            summary.body
        )
        assertFalse(summary.toDisplayText().contains("Upgrade-safe", ignoreCase = true))
        assertFalse(summary.toDisplayText().contains("Technical Changelog"))
    }

    @Test
    fun extract_upgradeSafeWithoutBlankLine_stopsBeforeBoundary() {
        val rawQuoted = """
            ## 🛡️ Clean Routing
            Introductory summary that ends cleanly before the notice.
            > **Upgrade-safe:** Install directly over any previous build.
            ## Details
            More text.
        """.trimIndent()

        val summaryQuoted = ReleaseSummaryExtractor.extract(rawQuoted)
        assertEquals("🛡️ Clean Routing", summaryQuoted?.title)
        assertEquals("Introductory summary that ends cleanly before the notice.", summaryQuoted?.body)

        val rawUnquoted = """
            ## 🛡️ Clean Routing
            Introductory summary without a blank line before plain notice.
            Upgrade-safe: All saved profiles are preserved.
        """.trimIndent()

        val summaryUnquoted = ReleaseSummaryExtractor.extract(rawUnquoted)
        assertEquals("🛡️ Clean Routing", summaryUnquoted?.title)
        assertEquals("Introductory summary without a blank line before plain notice.", summaryUnquoted?.body)
    }

    @Test
    fun extract_upgradeSafeCaseAndSpacingVariations_recognizedAtBoundary() {
        val variants = listOf(
            "Upgrade Safe: Keeps all profiles.",
            "UPGRADE-SAFE — Keep your database.",
            "> **Upgrade Safe:** Direct APK install supported.",
            "### ✅ Upgrade-Safe",
            "**Upgrade-safe**: Your settings remain intact."
        )

        variants.forEach { boundary ->
            val raw = "## ✨ Polish\n\nComplete introductory paragraph.\n\n$boundary\n\n## More\nDetails"
            val summary = ReleaseSummaryExtractor.extract(raw)
            assertEquals("Failed for boundary: $boundary", "✨ Polish", summary?.title)
            assertEquals("Failed for boundary: $boundary", "Complete introductory paragraph.", summary?.body)
        }
    }

    @Test
    fun extract_crlfAndLeadingWhitespace_normalizedCleanly() {
        val rawBody = "\r\n   \r\n  <!-- release header -->\r\n   ## ⚡ Zero Drag  \r\n\r\n  First line of intro  \r\n  continued on second line.  \r\n\r\n> **Upgrade-safe:** Keep settings.\r\n"

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertEquals("⚡ Zero Drag", summary!!.title)
        assertEquals("First line of intro continued on second line.", summary.body)
    }

    @Test
    fun extract_unicodeAndEmojiPreservation_intact() {
        val rawBody = """
            # 🌐 Multi-Region & Café Edition ✨

            Supports naïve UTF-8 remarks, arrows →, em-dashes —, and CJK / Persian labels (تست شبکه) seamlessly.

            ---
            ### Details
            - Extra item
        """.trimIndent()

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertEquals("🌐 Multi-Region & Café Edition ✨", summary!!.title)
        assertEquals(
            "Supports naïve UTF-8 remarks, arrows →, em-dashes —, and CJK / Persian labels (تست شبکه) seamlessly.",
            summary.body
        )
    }

    @Test
    fun extract_multipleMarkdownSectionsWithoutUpgradeSafe_capturesOnlyIntro() {
        val rawBody = """
            ## 🔧 Core Stability

            Replaces legacy DNS fallback behavior and tightens connection state transitions during network loss.

            ## What's New
            - Xray-core updated
            - WireGuard MTU clamping

            ### Bug Fixes
            - Resolved ping pill flicker
        """.trimIndent()

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertEquals("🔧 Core Stability", summary!!.title)
        assertEquals(
            "Replaces legacy DNS fallback behavior and tightens connection state transitions during network loss.",
            summary.body
        )
    }

    @Test
    fun extract_horizontalSeparators_stopIntroductionAtBoundary() {
        listOf("---", "***", "___", "- - -").forEach { hr ->
            val raw = """
                ## 🧭 Precision

                Introductory paragraph before separator.
                $hr
                Secondary changelog paragraph.
            """.trimIndent()

            val summary = ReleaseSummaryExtractor.extract(raw)
            assertEquals("Failed for separator: $hr", "🧭 Precision", summary?.title)
            assertEquals("Failed for separator: $hr", "Introductory paragraph before separator.", summary?.body)
        }
    }

    @Test
    fun extract_plainTextIntroduction_withoutMarkdown_extractsFirstParagraph() {
        val rawBody = """
            This maintenance release improves tunnel recovery after airplane mode and reduces idle battery usage.

            Additional technical notes on the second paragraph are excluded by the deterministic first-paragraph fallback.
        """.trimIndent()

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertNull(summary!!.title)
        assertEquals(
            "This maintenance release improves tunnel recovery after airplane mode and reduces idle battery usage.",
            summary.body
        )
    }

    @Test
    fun extract_missingUpgradeSafeNotice_preservesCompleteIntroductionParagraph() {
        val rawBody = """
            ## 🛰️ Horizon Build

            Introduces deterministic split-tunneling profile switching and explicit save validation across all routing modes.

            Second paragraph explaining internal refactoring.
        """.trimIndent()

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertEquals("🛰️ Horizon Build", summary!!.title)
        assertEquals(
            "Introduces deterministic split-tunneling profile switching and explicit save validation across all routing modes.",
            summary.body
        )
    }

    @Test
    fun extract_emptyNullOrBoundaryOnlyInput_returnsNull() {
        assertNull(ReleaseSummaryExtractor.extract(null))
        assertNull(ReleaseSummaryExtractor.extract(""))
        assertNull(ReleaseSummaryExtractor.extract("   \n\r\t  "))
        assertNull(ReleaseSummaryExtractor.extract("<!-- comment only -->\n\n"))
        assertNull(ReleaseSummaryExtractor.extract("---"))
        assertNull(ReleaseSummaryExtractor.extract("> **Upgrade-safe:** Install over v1.2."))
        assertNull(ReleaseSummaryExtractor.extract("Upgrade-safe: All data kept."))
    }

    @Test
    fun extract_inlineUpgradeWordingInIntroSentence_notTreatedAsBoundary() {
        val rawBody = """
            ## 📦 Seamless Updates

            This upgrade-safe release preserves all saved configurations while upgrade-safe migration runs automatically on first launch.

            > **Upgrade-safe:** Install directly over `v1.3`.
        """.trimIndent()

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertEquals("📦 Seamless Updates", summary!!.title)
        assertEquals(
            "This upgrade-safe release preserves all saved configurations while upgrade-safe migration runs automatically on first launch.",
            summary.body
        )
    }

    @Test
    fun extract_introductionLongerThan420Chars_preservesCompleteFinalSentence() {
        val longIntro = "A major performance, battery, and weak-network resilience release — introducing true 0-FPS idle rendering, screen-off background pausing, Xray hotspot & congestion tuning, rock-solid server switching, deterministic split-tunneling profile management, route-scoped IPv4 public IP corroboration, live redacted log replay, and a refreshed 3D liquid glass icon with a custom native launch animation. Every component was verified end to end so the final sentence of this introduction arrives completely intact without mid-sentence truncation."
        assertTrue(longIntro.length > 520)

        val rawBody = """
            ## ⚡ Long Intro Release

            $longIntro

            > **Upgrade-safe:** Install right over `v1.3`.

            ## What's New
            - Item 1
        """.trimIndent()

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertEquals("⚡ Long Intro Release", summary!!.title)
        assertEquals(longIntro, summary.body)
        assertFalse(summary.body!!.endsWith("..."))
        assertTrue(summary.body!!.endsWith("without mid-sentence truncation."))
    }

    @Test
    fun extract_differentTitlesVersionsAndInlineMarkdownWrappers_cleanedWithoutBreakingIdentifiers() {
        val rawBody = """
            # Release `v2.4.0` — **Phoenix** Edition

            Adds **faster** handshake recovery, [protocol docs](https://github.com/iRouzBeH/HybridNest), and preserves `my_snake_case_flag` alongside ~~legacy~~ tuned defaults.

            ## Changelog
            - Removed legacy path
        """.trimIndent()

        val summary = ReleaseSummaryExtractor.extract(rawBody)

        assertNotNull(summary)
        assertEquals("Release v2.4.0 — Phoenix Edition", summary!!.title)
        assertEquals(
            "Adds faster handshake recovery, protocol docs, and preserves my_snake_case_flag alongside legacy tuned defaults.",
            summary.body
        )
    }
}
