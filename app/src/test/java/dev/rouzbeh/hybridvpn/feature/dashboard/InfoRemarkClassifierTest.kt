package dev.rouzbeh.hybridvpn.feature.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class InfoRemarkClassifierTest {

    @Test
    fun `prefixed server remark with remaining traffic and compound duration parses accurately`() {
        val raw = "DE-8871468216-5290-4.70 GB 📊 -25D,9H ⌛"
        val piece = InfoRemarkClassifier.classify(raw)
        assertNotNull(piece)
        piece!!
        assertEquals(listOf("4.70 GB"), piece.volumeValues)
        assertEquals(25, piece.timeAmount)
        assertEquals("day", piece.timeUnit)
        assertEquals(9, piece.extraHours)
        assertTrue(piece.isRemainingOnly)

        assertEquals("Traffic & Expiry Config", InfoRemarkClassifier.formatInfoConfigDisplayName(raw))

        val banner = InfoRemarkClassifier.resolveSubscriptionBannerMeta(
            headerMeta = null,
            profileNames = listOf(raw, "🇩🇪 Frankfurt 2")
        )
        assertNotNull(banner)
        banner!!
        assertEquals("4.70 GB", banner.remainingStr)
        assertNull(banner.usedStr)
        assertNull(banner.totalStr)
        assertNull(banner.usageFraction)
        assertEquals("25d 9h", banner.timeDisplay)
        assertEquals(SubscriptionBannerSource.REMARK_FALLBACK, banner.source)
    }

    @Test
    fun `used over total and days remarks produce Traffic Info Config, Expiry Info Config, and fraction`() {
        val volRaw = "🔋 40.49 GB / 100.0 GB"
        val timeRaw = "⏳ 17 Days"
        assertEquals("Traffic Info Config", InfoRemarkClassifier.formatInfoConfigDisplayName(volRaw))
        assertEquals("Expiry Info Config", InfoRemarkClassifier.formatInfoConfigDisplayName(timeRaw))

        val banner = InfoRemarkClassifier.resolveSubscriptionBannerMeta(
            headerMeta = null,
            profileNames = listOf("🇩🇪 Real Server First", volRaw, timeRaw)
        )
        assertNotNull(banner)
        banner!!
        assertEquals("40.49 GB", banner.usedStr)
        assertEquals("100.0 GB", banner.totalStr)
        assertNotNull(banner.usageFraction)
        assertEquals(0.4049f, banner.usageFraction!!, 0.001f)
        assertEquals("17 Days", banner.timeDisplay)
        assertFalse(banner.isExpired)
    }

    @Test
    fun `clover 20 GB and calendar 31 remark parses remaining volume, 31 Days, and combined name`() {
        val raw = "🍀 20.0 GB • 📅 31"
        assertEquals("Traffic & Expiry Config", InfoRemarkClassifier.formatInfoConfigDisplayName(raw))

        val banner = InfoRemarkClassifier.resolveSubscriptionBannerMeta(
            headerMeta = null,
            profileNames = listOf("🇬🇧🇮🇷 London | Crown", raw)
        )
        assertNotNull(banner)
        banner!!
        assertEquals("20.0 GB", banner.remainingStr)
        assertEquals("31 Days", banner.timeDisplay)
    }

    @Test
    fun `mixed unit used over total and ISO date remark compute accurate fraction and expiry`() {
        val banner = InfoRemarkClassifier.resolveSubscriptionBannerMeta(
            headerMeta = null,
            profileNames = listOf("329.4 KB / 20.0 GB | 2027-01-02"),
            nowEpochSec = 1_760_000_000L
        )
        assertNotNull(banner)
        banner!!
        assertEquals("329.4 KB", banner.usedStr)
        assertEquals("20.0 GB", banner.totalStr)
        assertNotNull(banner.usageFraction)
        assertTrue(banner.usageFraction!! > 0f && banner.usageFraction!! < 0.001f)
        assertEquals("2027-01-02", banner.timeDisplay)
        assertFalse(banner.isExpired)
    }

    @Test
    fun `HTTP header metadata takes priority over remark fallback`() {
        val nowSec = 1_700_000_000L
        val header = SubscriptionHeaderMeta(
            uploadBytes = 100_000L,
            downloadBytes = 237_305L, // total used = 337,305 B -> 329.4 KB
            totalBytes = 21_474_836_480L, // 20.00 GB
            expireEpochSec = nowSec + (120L * 86400L), // > 90 days -> ISO UTC date
            profileTitle = "ECO-6293392523-86161"
        )
        val banner = InfoRemarkClassifier.resolveSubscriptionBannerMeta(
            headerMeta = header,
            profileNames = listOf("🍀 99.0 GB • 📅 5"),
            nowEpochSec = nowSec
        )
        assertNotNull(banner)
        banner!!
        assertEquals(SubscriptionBannerSource.HTTP_HEADER, banner.source)
        assertEquals("329.4 KB", banner.usedStr)
        assertEquals("20.00 GB", banner.totalStr)
        assertTrue(banner.timeDisplay!!.matches(Regex("""20\d{2}-\d{2}-\d{2}""")))
        assertFalse(banner.isExpired)
    }

    @Test
    fun `HTTP header handles unlimited total=0 and expired timestamp`() {
        val nowSec = 1_700_000_000L
        val header = SubscriptionHeaderMeta(
            uploadBytes = 0L,
            downloadBytes = 1_073_741_824L,
            totalBytes = 0L,
            expireEpochSec = nowSec - 100L
        )
        val banner = InfoRemarkClassifier.resolveSubscriptionBannerMeta(
            headerMeta = header,
            profileNames = emptyList(),
            nowEpochSec = nowSec
        )
        assertNotNull(banner)
        banner!!
        assertTrue(banner.isUnlimitedTraffic)
        assertEquals("1.00 GB", banner.usedStr)
        assertNull(banner.usageFraction)
        assertEquals("Expired", banner.timeDisplay)
        assertTrue(banner.isExpired)
    }

    @Test
    fun `normal server names are never misclassified as info configs`() {
        val normalNames = listOf(
            "Germany | Fast1",
            "London | Crown",
            "VIP 20",
            "Germany 5 GB",
            "Server 2026",
            "TUNNEL- 1/2",
            "▪Frankfurt",
            "🇩🇪 DE-8871468216"
        )
        for (name in normalNames) {
            assertNull("Expected null for normal server '$name'", InfoRemarkClassifier.classify(name))
            assertNull("Expected null display name for '$name'", InfoRemarkClassifier.formatInfoConfigDisplayName(name))
        }
    }

    @Test
    fun `formatting produces ASCII digits and units under fa-IR and tr-TR locales`() {
        val previous = Locale.getDefault()
        try {
            for (loc in listOf(Locale("fa", "IR"), Locale("tr", "TR"))) {
                Locale.setDefault(loc)
                val formatted = InfoRemarkClassifier.formatTrafficBytes(337_305L)
                assertEquals("329.4 KB", formatted)
                val header = SubscriptionHeaderMeta(
                    uploadBytes = 0L,
                    downloadBytes = 337_305L,
                    totalBytes = 21_474_836_480L,
                    expireEpochSec = 1_800_000_000L
                )
                val banner = InfoRemarkClassifier.resolveSubscriptionBannerMeta(
                    headerMeta = header,
                    profileNames = emptyList(),
                    nowEpochSec = 1_700_000_000L
                )!!
                assertEquals("329.4 KB", banner.usedStr)
                assertEquals("20.00 GB", banner.totalStr)
                assertTrue(banner.timeDisplay!!.matches(Regex("""20\d{2}-\d{2}-\d{2}""")))
            }
        } finally {
            Locale.setDefault(previous)
        }
    }
}
