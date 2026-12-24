package dev.rouzbeh.hybridvpn.service

import dev.rouzbeh.hybridvpn.core.utils.LogRedactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong

/**
 * Parsed fields of a single line emitted by `logcat -v time`.
 */
internal data class ParsedLogcatLine(
    val month: Int,
    val day: Int,
    val timeText: String,
    val hasMillis: Boolean,
    val level: Char,
    val tag: String,
    val pid: Int,
    val message: String,
    val epochMs: Long
)

/**
 * Process-scoped log buffer. Survives Activity/ViewModel recreation so
 * Live Log is not wiped when the user exits and re-enters the app while
 * the VPN tunnel remains up. Only cleared explicitly when a new
 * connection is about to be established (CONNECTING) or cleared by the user.
 */
object LogStore {
    private const val MAX_LINES = 500
    private const val MAX_SEEN_LOGCAT_LINES = 1000
    private const val HALF_YEAR_MS = 180L * 86_400_000L

    private data class StoredEntry(
        val epochMs: Long,
        val seq: Long,
        val line: String
    )

    private val lock = Any()
    private val nextSeq = AtomicLong(0L)
    private val logcatTimeRegex = Regex(
        "^(\\d{2})-(\\d{2})\\s+(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d{1,3}))?\\s+([VDIWEFA])/([^\\(:]+?)\\s*\\(\\s*(\\d+)\\s*\\):\\s?(.*)$"
    )

    @Volatile
    internal var nowMsProvider: () -> Long = { System.currentTimeMillis() }

    @Volatile
    internal var timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() }

    @Volatile
    private var processStartMs: Long = nowMsProvider()

    private val entriesByProtocol = HashMap<String, MutableList<StoredEntry>>()
    private val replayCutoffByProtocol = HashMap<String, Long>()
    private val seenLogcatLinesByProtocol = HashMap<String, LinkedHashSet<String>>()

    private val _openConnectLogs = MutableStateFlow<List<String>>(emptyList())
    private val _v2rayLogs = MutableStateFlow<List<String>>(emptyList())
    private val _wireguardLogs = MutableStateFlow<List<String>>(emptyList())

    val openConnectLogs: StateFlow<List<String>> = _openConnectLogs.asStateFlow()
    val v2rayLogs: StateFlow<List<String>> = _v2rayLogs.asStateFlow()
    val wireguardLogs: StateFlow<List<String>> = _wireguardLogs.asStateFlow()

    private fun protocolKey(protocol: String): String = when (protocol) {
        "OpenConnect" -> "OpenConnect"
        "WireGuard" -> "WireGuard"
        else -> "v2rayNG"
    }

    private fun flowFor(key: String): MutableStateFlow<List<String>> = when (key) {
        "OpenConnect" -> _openConnectLogs
        "WireGuard" -> _wireguardLogs
        else -> _v2rayLogs
    }

    private fun formatTime(epochMs: Long): String {
        val formatter = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = timeZoneProvider()
        }
        return formatter.format(Date(epochMs))
    }

    fun getReplayCutoffMs(protocol: String): Long {
        val key = protocolKey(protocol)
        synchronized(lock) {
            return replayCutoffByProtocol.getOrPut(key) { processStartMs }
        }
    }

    fun markLogcatLineIfNew(protocol: String, rawLine: String): Boolean {
        val key = protocolKey(protocol)
        synchronized(lock) {
            val seen = seenLogcatLinesByProtocol.getOrPut(key) { LinkedHashSet() }
            if (!seen.add(rawLine)) return false
            if (seen.size > MAX_SEEN_LOGCAT_LINES) {
                val it = seen.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
            return true
        }
    }

    fun clear(protocol: String) {
        val key = protocolKey(protocol)
        synchronized(lock) {
            entriesByProtocol.remove(key)
            replayCutoffByProtocol[key] = nowMsProvider()
            seenLogcatLinesByProtocol.remove(key)
            flowFor(key).value = emptyList()
        }
    }

    fun append(protocol: String, rawLine: String) {
        val key = protocolKey(protocol)
        synchronized(lock) {
            val nowMs = nowMsProvider()
            val time = formatTime(nowMs)
            val formatted = "[$time] ${LogRedactor.redact(rawLine)}"
            val list = entriesByProtocol.getOrPut(key) { mutableListOf() }
            list.add(StoredEntry(epochMs = nowMs, seq = nextSeq.incrementAndGet(), line = formatted))
            if (list.size > MAX_LINES) {
                list.subList(0, list.size - MAX_LINES).clear()
            }
            flowFor(key).value = list.map { it.line }
        }
    }

    /**
     * Appends a logcat entry preserving its original [timestampText] (`HH:mm:ss`) and placing it
     * chronologically by [eventEpochMs]. Entries older than the protocol's replay cutoff are ignored
     * so historical logcat entries never appear as newly generated post-teardown events.
     */
    fun appendHistorical(
        protocol: String,
        rawLine: String,
        eventEpochMs: Long,
        timestampText: String,
        hasMillis: Boolean = true,
        sourceTag: String? = null
    ): Boolean {
        val key = protocolKey(protocol)
        synchronized(lock) {
            val cutoff = replayCutoffByProtocol.getOrPut(key) { processStartMs }
            val effectiveCutoff = if (hasMillis) cutoff else (cutoff / 1000L) * 1000L
            if (eventEpochMs < effectiveCutoff) {
                return false
            }
            val formatted = "[$timestampText] ${LogRedactor.redact(rawLine)}"
            val list = entriesByProtocol.getOrPut(key) { mutableListOf() }
            if (sourceTag == "HybridNestVPN" && list.any { it.line == formatted }) {
                return false
            }
            var insertIdx = list.size
            while (insertIdx > 0 && list[insertIdx - 1].epochMs > eventEpochMs) {
                insertIdx--
            }
            list.add(
                insertIdx,
                StoredEntry(epochMs = eventEpochMs, seq = nextSeq.incrementAndGet(), line = formatted)
            )
            if (list.size > MAX_LINES) {
                list.removeAt(0)
            }
            flowFor(key).value = list.map { it.line }
            return true
        }
    }

    /**
     * Parses a line produced by `logcat -v time` into its original timestamp, tag, PID, and message.
     */
    internal fun parseLogcatTimeLine(
        rawLine: String,
        referenceTimeMs: Long = nowMsProvider(),
        timeZone: TimeZone = timeZoneProvider()
    ): ParsedLogcatLine? {
        val match = logcatTimeRegex.matchEntire(rawLine) ?: return null
        val month = match.groupValues[1].toIntOrNull() ?: return null
        val day = match.groupValues[2].toIntOrNull() ?: return null
        val hour = match.groupValues[3].toIntOrNull() ?: return null
        val minute = match.groupValues[4].toIntOrNull() ?: return null
        val second = match.groupValues[5].toIntOrNull() ?: return null
        val millisRaw = match.groupValues[6]
        val millis = if (millisRaw.isEmpty()) 0 else millisRaw.padEnd(3, '0').toIntOrNull() ?: return null
        val level = match.groupValues[7].firstOrNull() ?: return null
        val tag = match.groupValues[8].trim()
        val pid = match.groupValues[9].toIntOrNull() ?: return null
        val message = match.groupValues[10]

        if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
            return null
        }

        val refCal = Calendar.getInstance(timeZone).apply { timeInMillis = referenceTimeMs }
        var year = refCal.get(Calendar.YEAR)

        fun buildEpoch(targetYear: Int): Long {
            val cal = Calendar.getInstance(timeZone).apply {
                clear()
                set(Calendar.YEAR, targetYear)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, second)
                set(Calendar.MILLISECOND, millis)
            }
            return cal.timeInMillis
        }

        var epochMs = buildEpoch(year)
        val diff = epochMs - referenceTimeMs
        if (diff > HALF_YEAR_MS) {
            epochMs = buildEpoch(year - 1)
        } else if (diff < -HALF_YEAR_MS) {
            epochMs = buildEpoch(year + 1)
        }

        val timeText = "${match.groupValues[3]}:${match.groupValues[4]}:${match.groupValues[5]}"
        return ParsedLogcatLine(
            month = month,
            day = day,
            timeText = timeText,
            hasMillis = millisRaw.isNotEmpty(),
            level = level,
            tag = tag,
            pid = pid,
            message = message,
            epochMs = epochMs
        )
    }

    internal fun resetForTest(
        timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() },
        nowProvider: () -> Long = { System.currentTimeMillis() }
    ) {
        synchronized(lock) {
            this.timeZoneProvider = timeZoneProvider
            nowMsProvider = nowProvider
            processStartMs = nowProvider()
            entriesByProtocol.clear()
            replayCutoffByProtocol.clear()
            seenLogcatLinesByProtocol.clear()
            _openConnectLogs.value = emptyList()
            _v2rayLogs.value = emptyList()
            _wireguardLogs.value = emptyList()
        }
    }
}
