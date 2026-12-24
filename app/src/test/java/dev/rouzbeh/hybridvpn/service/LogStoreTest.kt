package dev.rouzbeh.hybridvpn.service

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class LogStoreTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun epochUtc(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int, ms: Int = 0): Long {
        val cal = Calendar.getInstance(utc).apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, ms)
        }
        return cal.timeInMillis
    }

    @Before
    fun setUp() {
        LogStore.resetForTest()
    }

    @After
    fun tearDown() {
        LogStore.resetForTest()
    }

    @Test
    fun `parseLogcatTimeLine extracts original time tag pid message and year boundary`() {
        val refJan = epochUtc(2027, 1, 1, 0, 5, 0)
        val raw = "12-31 23:59:58.321 W/GoLog( 5432): 2026/12/31 23:59:58 [Warning] core: Xray started"
        val parsed = LogStore.parseLogcatTimeLine(raw, referenceTimeMs = refJan, timeZone = utc)

        assertNotNull(parsed)
        parsed!!
        assertEquals("23:59:58", parsed.timeText)
        assertEquals('W', parsed.level)
        assertEquals("GoLog", parsed.tag)
        assertEquals(5432, parsed.pid)
        assertEquals("2026/12/31 23:59:58 [Warning] core: Xray started", parsed.message)
        assertEquals(epochUtc(2026, 12, 31, 23, 59, 58, 321), parsed.epochMs)
    }

    @Test
    fun `historical logcat entries preserve original timestamps and sort before teardown events`() {
        var nowMs = epochUtc(2026, 12, 14, 4, 47, 0)
        LogStore.resetForTest(timeZoneProvider = { utc }) { nowMs }

        // User disconnects at 04:53:54 and service logs teardown.
        nowMs = epochUtc(2026, 12, 14, 4, 53, 54)
        LogStore.append("v2rayNG", "[7] Stop action received; teardown complete")

        // User reopens Live Logs at 04:55:00; logcat replays an 04:47:57 GoLog startup warning.
        nowMs = epochUtc(2026, 12, 14, 4, 55, 0)
        val rawHistorical = "12-14 04:47:57.250 W/GoLog( 1001): [Warning] core: Xray 26.11.9 started"
        val parsed = LogStore.parseLogcatTimeLine(rawHistorical, referenceTimeMs = nowMs, timeZone = utc)!!

        val added = LogStore.appendHistorical(
            protocol = "v2rayNG",
            rawLine = parsed.message,
            eventEpochMs = parsed.epochMs,
            timestampText = parsed.timeText,
            hasMillis = parsed.hasMillis,
            sourceTag = parsed.tag
        )

        assertTrue(added)
        val entries = LogStore.v2rayLogs.value
        assertEquals(2, entries.size)
        // Must retain [04:47:57], NOT [04:55:00], and appear BEFORE [04:53:54] teardown.
        assertTrue(entries[0].startsWith("[04:47:57] "))
        assertTrue(entries[1].startsWith("[04:53:54] "))
    }

    @Test
    fun `entries older than process start or clear cutoff are ignored`() {
        var nowMs = epochUtc(2026, 12, 14, 5, 0, 0)
        LogStore.resetForTest(timeZoneProvider = { utc }) { nowMs }

        // Pre-launch entry at 04:59:50 must be rejected.
        val preLaunchTs = epochUtc(2026, 12, 14, 4, 59, 50)
        assertFalse(
            LogStore.appendHistorical("v2rayNG", "stale line", preLaunchTs, "04:59:50")
        )

        // Entry at 05:00:10 is accepted.
        val validTs = epochUtc(2026, 12, 14, 5, 0, 10)
        assertTrue(
            LogStore.appendHistorical("v2rayNG", "session line", validTs, "05:00:10")
        )

        // User clears logs / starts new connection at 05:01:00; earlier line cannot replay.
        nowMs = epochUtc(2026, 12, 14, 5, 1, 0)
        LogStore.clear("v2rayNG")
        assertFalse(
            LogStore.appendHistorical("v2rayNG", "session line", validTs, "05:00:10")
        )
    }

    @Test
    fun `markLogcatLineIfNew deduplicates replayed lines across reopenings while keeping distinct failures`() {
        val line1 = "12-14 04:48:00.100 E/GoLog( 1001): dial tcp 198.51.100.1:443: i/o timeout"
        val line2 = "12-14 04:48:05.200 E/GoLog( 1001): dial tcp 198.51.100.1:443: i/o timeout"

        assertTrue(LogStore.markLogcatLineIfNew("v2rayNG", line1))
        assertFalse("Identical replayed line must be skipped", LogStore.markLogcatLineIfNew("v2rayNG", line1))
        assertTrue("Distinct timestamped failure must be preserved", LogStore.markLogcatLineIfNew("v2rayNG", line2))
    }
}
