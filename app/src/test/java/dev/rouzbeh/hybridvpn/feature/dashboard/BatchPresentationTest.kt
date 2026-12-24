package dev.rouzbeh.hybridvpn.feature.dashboard

import dev.rouzbeh.hybridvpn.data.local.VpnProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchPresentationTest {

    private fun syntheticProfiles(count: Int, sortedGroupCount: Int = 1): List<VpnProfile> =
        List(count) { idx ->
            val group = if (idx % 2 == 0) "sub:https://example.com/s${idx % sortedGroupCount}" else "single"
            VpnProfile(
                id = idx + 1,
                name = "Node-${idx + 1}",
                protocol = "v2rayNG",
                serverAddress = "vless://uuid@example.com:${10000 + idx}",
                username = group,
                ping = if (idx % 5 == 0) 0L else (100L + (idx % 300))
            )
        }

    @Test
    fun `single non-batch updates pass through immediately without coalescing delay`() = runBlocking {
        withTimeout(15_000L) {
            val source = MutableSharedFlow<List<VpnProfile>>(extraBufferCapacity = 16)
            val batching = MutableStateFlow(false)
            val emitted = mutableListOf<List<VpnProfile>>()
            val collector = launch {
                source.batchPresentation(
                    isBatching = batching,
                    coalesceMs = 5_000L,
                    isStructuralChange = ::isProfileListStructuralChange
                ).take(2).toList(emitted)
            }
            source.subscriptionCount.first { it > 0 }
            val initial = syntheticProfiles(5)
            val retried = initial.mapIndexed { i, p -> if (i == 2) p.copy(ping = 42L) else p }
            source.emit(initial)
            source.emit(retried)
            collector.join()

            assertEquals(2, emitted.size)
            assertEquals(42L, emitted.last()[2].ping)
        }
    }

    @Test
    fun `batch completion and cancellation flush newest snapshot immediately`() = runBlocking {
        withTimeout(15_000L) {
            val source = MutableSharedFlow<List<VpnProfile>>(extraBufferCapacity = 128)
            val batching = MutableStateFlow(true)
            val emitted = mutableListOf<List<VpnProfile>>()
            val collector = launch {
                source.batchPresentation(
                    isBatching = batching,
                    coalesceMs = 5_000L,
                    isStructuralChange = ::isProfileListStructuralChange
                ).take(2).toList(emitted)
            }
            source.subscriptionCount.first { it > 0 }

            val base = syntheticProfiles(100)
            source.emit(base) // First snapshot arrives immediately
            while (emitted.size < 1) kotlinx.coroutines.yield()

            var current = base
            for (i in 0 until 96) {
                current = current.toMutableList().apply {
                    this[i] = this[i].copy(ping = (i + 1).toLong() * 3L)
                }
                source.emit(current)
            }
            kotlinx.coroutines.yield()
            assertEquals(1, emitted.size)

            // Flip batching=false (simulating completion or cancellation) -> instant flush
            batching.value = false
            collector.join()
            assertEquals(2, emitted.size)
            for (i in 0 until 96) {
                assertEquals((i + 1).toLong() * 3L, emitted.last()[i].ping)
            }
        }
    }

    @Test
    fun `structural changes flush immediately mid-batch`() = runBlocking {
        withTimeout(15_000L) {
            val source = MutableSharedFlow<List<VpnProfile>>(extraBufferCapacity = 16)
            val batching = MutableStateFlow(true)
            val emitted = mutableListOf<List<VpnProfile>>()
            val collector = launch {
                source.batchPresentation(
                    isBatching = batching,
                    coalesceMs = 5_000L,
                    isStructuralChange = ::isProfileListStructuralChange
                ).take(3).toList(emitted)
            }
            source.subscriptionCount.first { it > 0 }

            val base = syntheticProfiles(6)
            source.emit(base)
            while (emitted.size < 1) kotlinx.coroutines.yield()
            source.emit(base.mapIndexed { i, p -> if (i == 0) p.copy(ping = 123L) else p }) // coalesced
            val deleted = base.drop(1).mapIndexed { i, p -> if (i == 0) p.copy(ping = 123L) else p } // structural
            source.emit(deleted)
            while (emitted.size < 2) kotlinx.coroutines.yield()
            assertEquals(2, emitted.size)
            assertEquals(5, emitted.last().size)

            batching.value = false
            source.emit(deleted.mapIndexed { i, p -> if (i == 0) p.copy(isActive = true) else p })
            collector.join()
            assertEquals(3, emitted.size)
            assertTrue(emitted.last().first().isActive)
        }
    }

    @Test
    fun `resolveFilteredProfiles skips sorting when order is unaffected`() {
        val ordered = listOf(
            VpnProfile(id = 1, name = "A", protocol = "v2rayNG", serverAddress = "vless://1", username = "sub:https://ex/a", ping = 40L),
            VpnProfile(id = 2, name = "B", protocol = "v2rayNG", serverAddress = "vless://2", username = "sub:https://ex/a", ping = 80L),
            VpnProfile(id = 3, name = "C", protocol = "v2rayNG", serverAddress = "vless://3", username = "sub:https://ex/a", ping = -1L),
            VpnProfile(id = 4, name = "D", protocol = "v2rayNG", serverAddress = "vless://4", username = "sub:https://ex/a", ping = 0L)
        )
        var sorts = 0
        val out1 = resolveFilteredProfiles(ordered, "v2rayNG", setOf("sub:https://ex/a")) { sorts++ }
        assertEquals(0, sorts)
        assertEquals(listOf(1, 2, 3, 4), out1.map { it.id })

        val out2 = resolveFilteredProfiles(
            ordered.map { if (it.id == 2) it.copy(ping = 85L) else it },
            "v2rayNG",
            setOf("sub:https://ex/a")
        ) { sorts++ }
        assertEquals(0, sorts)
        assertEquals(listOf(1, 2, 3, 4), out2.map { it.id })

        val out3 = resolveFilteredProfiles(
            ordered.map { if (it.id == 3) it.copy(ping = 25L) else it },
            "v2rayNG",
            setOf("sub:https://ex/a")
        ) { sorts++ }
        assertEquals(1, sorts)
        assertEquals(listOf(3, 1, 2, 4), out3.map { it.id })
    }

    @Test
    fun `benchmark 3000 and 10000 profiles with 96 ping updates before vs after coalescing`() = runBlocking {
        // Warm up JIT cleanly before timing
        runBenchmarkScenario(profileCount = 500, pingBurstCount = 16, warmup = true)

        val r3k = runBenchmarkScenario(profileCount = 3_000, pingBurstCount = 96, warmup = false)
        val r10k = runBenchmarkScenario(profileCount = 10_000, pingBurstCount = 96, warmup = false)

        for (r in listOf(r3k, r10k)) {
            assertEquals(97, r.beforeRecomputes)
            assertTrue("Expected <= 3 coalesced recomputations, got ${r.afterRecomputes}", r.afterRecomputes <= 3)
            assertTrue(r.afterRecomputes < r.beforeRecomputes)
            assertTrue(r.afterSorts <= r.beforeSorts)
        }
    }

    private data class BenchmarkResult(
        val profileCount: Int,
        val beforeRecomputes: Int,
        val afterRecomputes: Int,
        val beforeSorts: Int,
        val afterSorts: Int,
        val beforeMs: Double,
        val afterMs: Double
    )

    private suspend fun runBenchmarkScenario(
        profileCount: Int,
        pingBurstCount: Int,
        warmup: Boolean
    ): BenchmarkResult = coroutineScope {
        val sortedTabs = setOf("sub:https://example.com/s0", "SingleLinks")
        val initial = syntheticProfiles(profileCount, sortedGroupCount = 4)
        val burstSnapshots = ArrayList<List<VpnProfile>>(pingBurstCount + 1).apply {
            add(initial)
            var current = initial
            for (i in 0 until pingBurstCount) {
                current = current.toMutableList().apply {
                    val idx = i * (profileCount / pingBurstCount).coerceAtLeast(1)
                    this[idx] = this[idx].copy(ping = (25L + (i % 40) * 7L))
                }
                add(current)
            }
        }

        // BEFORE: raw uncoalesced per-emission combine + unguarded sort per sorted tab
        var beforeRecomputes = 0
        var beforeSorts = 0
        var beforeLast = emptyList<VpnProfile>()
        val beforeStartNs = System.nanoTime()
        for (snapshot in burstSnapshots) {
            beforeRecomputes++
            val filtered = snapshot.filter { it.protocol == "v2rayNG" }
            val grouped = filtered.groupBy { if (it.username.startsWith("sub:")) it.username else "SingleLinks" }
            beforeLast = grouped.entries.flatMap { (groupKey, group) ->
                if (sortedTabs.contains(groupKey)) {
                    beforeSorts++
                    group.sortedBy { if (it.ping > 0) it.ping else Long.MAX_VALUE }
                } else {
                    group
                }
            }
        }
        val beforeMs = (System.nanoTime() - beforeStartNs) / 1_000_000.0

        // AFTER: batchPresentation coalescing + O(n) sorted-order guard inside resolveFilteredProfiles
        val source = MutableSharedFlow<List<VpnProfile>>(extraBufferCapacity = pingBurstCount + 8)
        val batching = MutableStateFlow(true)
        var afterRecomputes = 0
        var afterSorts = 0
        var afterLast = emptyList<VpnProfile>()

        val firstSeen = CompletableDeferred<Unit>()
        val finalSeen = CompletableDeferred<Unit>()
        val markerIdx = (pingBurstCount - 1) * (profileCount / pingBurstCount).coerceAtLeast(1)
        val markerId = initial[markerIdx].id
        val markerPing = burstSnapshots.last()[markerIdx].ping

        val job = launch {
            source.batchPresentation(
                isBatching = batching,
                coalesceMs = 100L,
                isStructuralChange = ::isProfileListStructuralChange
            ).combine(MutableStateFlow(sortedTabs)) { profiles, tabs ->
                afterRecomputes++
                resolveFilteredProfiles(profiles, "v2rayNG", tabs) { afterSorts++ }
            }.collect { emittedList ->
                afterLast = emittedList
                firstSeen.complete(Unit)
                if (afterRecomputes >= 2 && emittedList.any { it.id == markerId && it.ping == markerPing }) {
                    finalSeen.complete(Unit)
                }
            }
        }
        source.subscriptionCount.first { it > 0 }

        val afterStartNs = System.nanoTime()
        for ((idx, snapshot) in burstSnapshots.withIndex()) {
            source.emit(snapshot)
            if (idx == 0) {
                firstSeen.await()
            }
        }
        kotlinx.coroutines.yield()
        batching.value = false
        finalSeen.await()
        val afterMs = (System.nanoTime() - afterStartNs) / 1_000_000.0
        job.cancel()

        assertEquals(
            beforeLast.map { it.id to it.ping },
            afterLast.map { it.id to it.ping }
        )

        val result = BenchmarkResult(
            profileCount = profileCount,
            beforeRecomputes = beforeRecomputes,
            afterRecomputes = afterRecomputes,
            beforeSorts = beforeSorts,
            afterSorts = afterSorts,
            beforeMs = beforeMs,
            afterMs = afterMs
        )
        if (!warmup) {
            println(
                "BENCHMARK_${profileCount}: " +
                    "before_recomputes=${result.beforeRecomputes}, " +
                    "after_recomputes=${result.afterRecomputes}, " +
                    "before_sorts=${result.beforeSorts}, " +
                    "after_sorts=${result.afterSorts}, " +
                    "before_ms=${"%.3f".format(result.beforeMs)}, " +
                    "after_ms=${"%.3f".format(result.afterMs)}"
            )
        }
        return@coroutineScope result
    }
}
