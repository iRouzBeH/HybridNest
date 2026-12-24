package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import java.security.MessageDigest
import java.text.NumberFormat
import java.util.Collections
import java.util.Locale

internal const val SINGLE_LINKS_CLEANUP_CHUNK_SIZE = 500

data class SingleLinksCleanupDialogState(
    val generation: Long,
    val eligibleCount: Int,
    val successfulCount: Int,
    val untestedCount: Int,
    val protectedCount: Int,
    val otherExcludedCount: Int,
    val allMeasuredFailed: Boolean,
    val isExecuting: Boolean = false
)

internal data class SingleLinksCleanupSnapshot(
    val generation: Long,
    val candidateIds: List<Int>,
    val candidateConfigDigests: Map<Int, String>,
    val dialogState: SingleLinksCleanupDialogState
)

data class SingleLinksCleanupCandidateRow(
    val id: Int,
    val protocol: String,
    val username: String,
    val serverAddress: String,
    val ping: Long,
    val isActive: Boolean
)

internal object SingleLinksCleanupPolicy {

    fun configFingerprint(serverAddress: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(serverAddress.toByteArray(Charsets.UTF_8))
        val chars = CharArray(digest.size * 2)
        val hex = "0123456789abcdef"
        for (i in digest.indices) {
            val b = digest[i].toInt() and 0xFF
            chars[i * 2] = hex[b ushr 4]
            chars[i * 2 + 1] = hex[b and 0x0F]
        }
        return String(chars)
    }

    fun formatCount(count: Int): String =
        NumberFormat.getIntegerInstance(Locale.US).format(count.coerceAtLeast(0))

    fun dialogTitle(eligibleCount: Int): String =
        if (eligibleCount == 1) {
            "Delete 1 config?"
        } else {
            "Delete ${formatCount(eligibleCount)} configs?"
        }

    fun confirmButtonLabel(eligibleCount: Int): String =
        "Delete ${formatCount(eligibleCount)}"

    fun deletedToastMessage(deletedCount: Int): String = when {
        deletedCount <= 0 -> "No eligible failed configs to delete"
        deletedCount == 1 -> "Deleted 1 failed config"
        else -> "Deleted ${formatCount(deletedCount)} failed configs"
    }

    fun buildSnapshot(
        generation: Long,
        profiles: List<VpnProfile>,
        protectedProfileIds: Set<Int>,
        activeMeasuringProfileIds: Set<Int> = emptySet(),
        editingProfileIds: Set<Int> = emptySet()
    ): SingleLinksCleanupSnapshot {
        val candidateIds = ArrayList<Int>()
        val candidateDigests = HashMap<Int, String>()
        val seenIds = HashSet<Int>()

        var successfulCount = 0
        var untestedCount = 0
        var protectedCount = 0
        var otherExcludedCount = 0

        for (profile in profiles) {
            if (!V2rayPingTargetPolicy.isSingleLinksProfile(profile)) continue
            if (!seenIds.add(profile.id)) continue

            when {
                profile.ping > 0L -> successfulCount++
                profile.ping == 0L -> untestedCount++
                profile.ping != -1L -> otherExcludedCount++
                profile.isActive || profile.id in protectedProfileIds -> protectedCount++
                profile.id in activeMeasuringProfileIds || profile.id in editingProfileIds -> otherExcludedCount++
                else -> {
                    candidateIds.add(profile.id)
                    candidateDigests[profile.id] = configFingerprint(profile.serverAddress)
                }
            }
        }

        val immutableIds = Collections.unmodifiableList(candidateIds)
        val immutableDigests = Collections.unmodifiableMap(candidateDigests)
        val eligibleCount = immutableIds.size
        val dialogState = SingleLinksCleanupDialogState(
            generation = generation,
            eligibleCount = eligibleCount,
            successfulCount = successfulCount,
            untestedCount = untestedCount,
            protectedCount = protectedCount,
            otherExcludedCount = otherExcludedCount,
            allMeasuredFailed = eligibleCount > 0 && successfulCount == 0,
            isExecuting = false
        )
        return SingleLinksCleanupSnapshot(
            generation = generation,
            candidateIds = immutableIds,
            candidateConfigDigests = immutableDigests,
            dialogState = dialogState
        )
    }

    fun isRowEligibleForDeletion(
        row: SingleLinksCleanupCandidateRow,
        protectedIds: Set<Int>,
        expectedConfigDigest: String?
    ): Boolean {
        if (row.protocol != "v2rayNG") return false
        if (V2rayPingTargetPolicy.isSubscriptionUsername(row.username)) return false
        if (row.ping != -1L) return false
        if (row.isActive) return false
        if (row.id in protectedIds) return false
        if (expectedConfigDigest != null && configFingerprint(row.serverAddress) != expectedConfigDigest) {
            return false
        }
        return true
    }

    suspend fun executeChunkedDeletion(
        candidateIds: List<Int>,
        protectedIds: Set<Int>,
        expectedConfigDigests: Map<Int, String>,
        chunkSize: Int = SINGLE_LINKS_CLEANUP_CHUNK_SIZE,
        loadRowsByIds: suspend (List<Int>) -> List<SingleLinksCleanupCandidateRow>,
        deleteChunkByIds: suspend (List<Int>) -> Int
    ): Int {
        if (candidateIds.isEmpty()) return 0
        val effectiveChunkSize = chunkSize.coerceAtLeast(1)
        val deduplicatedIds = candidateIds.asSequence()
            .filter { it !in protectedIds }
            .distinct()
            .toList()
        if (deduplicatedIds.isEmpty()) return 0

        var totalDeleted = 0
        for (chunk in deduplicatedIds.chunked(effectiveChunkSize)) {
            val currentRows = loadRowsByIds(chunk)
            if (currentRows.isEmpty()) continue
            val eligibleIds = currentRows
                .filter { row ->
                    isRowEligibleForDeletion(
                        row = row,
                        protectedIds = protectedIds,
                        expectedConfigDigest = expectedConfigDigests[row.id]
                    )
                }
                .map { it.id }
            if (eligibleIds.isNotEmpty()) {
                totalDeleted += deleteChunkByIds(eligibleIds)
            }
        }
        return totalDeleted
    }
}
