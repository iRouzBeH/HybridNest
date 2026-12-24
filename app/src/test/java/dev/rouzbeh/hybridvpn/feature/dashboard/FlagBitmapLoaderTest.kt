package dev.rouzbeh.hybridvpn.feature.dashboard

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class FlagBitmapLoaderTest {

    @Test
    fun `normalizeCode remains locale safe for IR under tr-TR and fa-IR`() {
        val previous = Locale.getDefault()
        try {
            for (locale in listOf(Locale("tr", "TR"), Locale("fa", "IR"))) {
                Locale.setDefault(locale)
                assertEquals("ir", BundledFlags.normalizeCode("IR"))
                assertEquals("ir", BundledFlags.normalizeCode(" ir "))
                assertEquals("gb", BundledFlags.normalizeCode("UK"))
                assertEquals("es", BundledFlags.normalizeCode("IC"))
                assertNull(BundledFlags.normalizeCode("UN"))
                assertNull(BundledFlags.normalizeCode("__loading__"))
            }
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `resolveTargetSpec scales density cleanly and separates HERO from BADGE`() {
        val badgeMdpi = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.BADGE, density = 1.0f)
        val badgeXxhdpi = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.BADGE, density = 3.0f)
        val badgeXxxhdpi = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.BADGE, density = 4.0f)

        assertEquals(FlagRenderTier.BADGE, badgeMdpi.tier)
        assertEquals(48, badgeMdpi.targetWidthPx)
        assertEquals(32, badgeMdpi.targetHeightPx)
        assertEquals(136, badgeXxhdpi.targetWidthPx)
        assertEquals(88, badgeXxhdpi.targetHeightPx)
        assertEquals(176, badgeXxxhdpi.targetWidthPx)
        assertEquals(120, badgeXxxhdpi.targetHeightPx)

        val heroMdpi = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.HERO, density = 1.0f)
        val heroXxhdpi = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.HERO, density = 3.0f)
        assertEquals(360, heroMdpi.targetWidthPx)
        assertEquals(192, heroMdpi.targetHeightPx)
        assertEquals(1080, heroXxhdpi.targetWidthPx)
        assertEquals(560, heroXxhdpi.targetHeightPx)

        assertTrue(badgeXxhdpi.targetWidthPx < heroXxhdpi.targetWidthPx)
        assertTrue(badgeXxhdpi.targetHeightPx < heroXxhdpi.targetHeightPx)
    }

    @Test
    fun `calculateInSampleSize chooses power-of-two downsampling preserving crop sharpness`() {
        val badge3x = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.BADGE, density = 3.0f)
        // Standard 1280x853 flag (e.g. de, fr, gb) -> 1280/8 = 160 >= 136, 853/8 = 106 >= 88
        assertEquals(
            8,
            FlagDecodePlanner.calculateInSampleSize(1280, 853, badge3x.targetWidthPx, badge3x.targetHeightPx)
        )
        // Iran flag 1280x731 -> 1280/8 = 160 >= 136, 731/8 = 91 >= 88
        assertEquals(
            8,
            FlagDecodePlanner.calculateInSampleSize(1280, 731, badge3x.targetWidthPx, badge3x.targetHeightPx)
        )
        // Wide US flag 1280x673 -> 673/8 = 84 < 88, so sampleSize 4 (320x168) preserves height sharpness
        assertEquals(
            4,
            FlagDecodePlanner.calculateInSampleSize(1280, 673, badge3x.targetWidthPx, badge3x.targetHeightPx)
        )
        // Square Switzerland 1280x1280 and tall Nepal 1280x1546 -> sampleSize 8
        assertEquals(
            8,
            FlagDecodePlanner.calculateInSampleSize(1280, 1280, badge3x.targetWidthPx, badge3x.targetHeightPx)
        )
        assertEquals(
            8,
            FlagDecodePlanner.calculateInSampleSize(1280, 1546, badge3x.targetWidthPx, badge3x.targetHeightPx)
        )

        // HERO on high-density (3x: 1080x560) keeps full native resolution (sampleSize = 1)
        val hero3x = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.HERO, density = 3.0f)
        assertEquals(
            1,
            FlagDecodePlanner.calculateInSampleSize(1280, 731, hero3x.targetWidthPx, hero3x.targetHeightPx)
        )

        // HERO on low-density (1.5x: 544x280) safely halves dimensions (sampleSize = 2 -> 640x426)
        val hero15x = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.HERO, density = 1.5f)
        assertEquals(
            2,
            FlagDecodePlanner.calculateInSampleSize(1280, 853, hero15x.targetWidthPx, hero15x.targetHeightPx)
        )

        // Invalid dimensions fall back safely to 1
        assertEquals(1, FlagDecodePlanner.calculateInSampleSize(0, 853, 136, 88))
        assertEquals(1, FlagDecodePlanner.calculateInSampleSize(1280, -1, 136, 88))
        assertEquals(1, FlagDecodePlanner.calculateInSampleSize(1280, 853, 0, 88))
    }

    @Test
    fun `cache keys isolate tiers and canonicalize aliases`() {
        val heroSpec = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.HERO, 3.0f)
        val badgeSpec = FlagDecodePlanner.resolveTargetSpec(FlagRenderTier.BADGE, 3.0f)

        val heroDe = FlagDecodePlanner.buildCacheKey("DE", heroSpec)
        val badgeDe = FlagDecodePlanner.buildCacheKey("de", badgeSpec)
        assertNotNull(heroDe)
        assertNotNull(badgeDe)
        assertNotEquals(heroDe, badgeDe)

        val ukBadge = FlagDecodePlanner.buildCacheKey("UK", badgeSpec)
        val gbBadge = FlagDecodePlanner.buildCacheKey("gb", badgeSpec)
        assertEquals(gbBadge, ukBadge)

        assertNull(FlagDecodePlanner.buildCacheKey("un", heroSpec))
        assertNull(FlagDecodePlanner.buildCacheKey("__loading__", heroSpec))
        assertNull(FlagDecodePlanner.buildCacheKey("invalid", badgeSpec))
    }

    @Test
    fun `estimateDecodedBytes and computeCacheBudgetBytes remain bounded`() {
        val fullBytes = FlagDecodePlanner.estimateDecodedBytes(1280, 853, sampleSize = 1)
        val badgeBytes = FlagDecodePlanner.estimateDecodedBytes(1280, 853, sampleSize = 8)
        assertEquals(1280 * 853 * 4, fullBytes)
        assertEquals(160 * 106 * 4, badgeBytes)
        assertTrue("Badge decode should be >50x smaller than full decode", fullBytes / badgeBytes >= 50)

        assertEquals(
            FlagDecodePlanner.MIN_CACHE_BUDGET_BYTES,
            FlagDecodePlanner.computeCacheBudgetBytes(128L * 1024L * 1024L)
        )
        assertEquals(
            FlagDecodePlanner.MIN_CACHE_BUDGET_BYTES,
            FlagDecodePlanner.computeCacheBudgetBytes(256L * 1024L * 1024L)
        )
        assertEquals(
            24L * 1024L * 1024L,
            FlagDecodePlanner.computeCacheBudgetBytes(384L * 1024L * 1024L)
        )
        assertEquals(
            FlagDecodePlanner.MAX_CACHE_BUDGET_BYTES,
            FlagDecodePlanner.computeCacheBudgetBytes(1024L * 1024L * 1024L)
        )
    }

    @Test
    fun `ByteBudgetedLruCache enforces byte cap and LRU eviction order`() {
        val cache = ByteBudgetedLruCache<String, Int>(maxBytes = 1000L) { _, byteSize -> byteSize }

        assertTrue(cache.put("a", 400))
        assertTrue(cache.put("b", 400))
        assertEquals(800L, cache.stats().currentBytes)
        assertEquals(2, cache.stats().entryCount)

        // Access "a" so "b" becomes least recently used
        assertEquals(400, cache.get("a"))

        // Adding "c" (400 bytes) must evict "b", preserving "a" and "c" (800 <= 1000)
        assertTrue(cache.put("c", 400))
        assertNotNull(cache.get("a"))
        assertNull(cache.get("b"))
        assertNotNull(cache.get("c"))
        assertEquals(800L, cache.stats().currentBytes)

        // Oversized single entry is rejected without breaking existing entries
        assertFalse(cache.put("huge", 1500))
        assertNull(cache.get("huge"))
        assertTrue(cache.stats().currentBytes <= cache.maxBytes)

        // Replacing an existing key updates byte count accurately
        assertTrue(cache.put("a", 500))
        assertEquals(900L, cache.stats().currentBytes)
    }

    @Test
    fun `SingleFlightDecodeCoordinator coalesces identical concurrent requests`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SingleFlightDecodeCoordinator<String, String>(scope, maxConcurrency = 4)
            val decodeCount = AtomicInteger(0)
            val gate = CompletableDeferred<Unit>()

            val jobs = (1..8).map {
                async {
                    coordinator.load(
                        key = "de:badge",
                        checkCache = { null },
                        decode = { k ->
                            decodeCount.incrementAndGet()
                            gate.await()
                            "decoded:$k"
                        }
                    )
                }
            }

            delay(40)
            gate.complete(Unit)
            val results = jobs.awaitAll()

            assertEquals(1, decodeCount.get())
            assertTrue(results.all { it == "decoded:de:badge" })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `SingleFlightDecodeCoordinator bounds concurrency across distinct keys`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val maxAllowed = 4
            val coordinator = SingleFlightDecodeCoordinator<String, String>(scope, maxConcurrency = maxAllowed)
            val inFlightNow = AtomicInteger(0)
            val peakConcurrency = AtomicInteger(0)

            val jobs = (1..24).map { idx ->
                async {
                    coordinator.load(
                        key = "flag_$idx",
                        checkCache = { null },
                        decode = { k ->
                            val current = inFlightNow.incrementAndGet()
                            peakConcurrency.accumulateAndGet(current, Math::max)
                            delay(25)
                            inFlightNow.decrementAndGet()
                            "ok:$k"
                        }
                    )
                }
            }

            val results = jobs.awaitAll()
            assertEquals(24, results.size)
            assertTrue(
                "Peak concurrency ${peakConcurrency.get()} exceeded bound $maxAllowed",
                peakConcurrency.get() <= maxAllowed
            )
            assertTrue("Expected concurrent utilization > 1", peakConcurrency.get() >= 2)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `SingleFlightDecodeCoordinator preserves shared decode when only one waiter cancels`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = SingleFlightDecodeCoordinator<String, String>(scope, maxConcurrency = 4)
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val decodeCalls = AtomicInteger(0)

            val waiter1 = launch {
                try {
                    coordinator.load(
                        key = "ir:hero",
                        checkCache = { null },
                        decode = {
                            decodeCalls.incrementAndGet()
                            started.complete(Unit)
                            release.await()
                            "iran-hero"
                        }
                    )
                } catch (_: CancellationException) {
                    // Expected on waiter1 cancel
                }
            }
            val waiter2 = async {
                started.await()
                coordinator.load(
                    key = "ir:hero",
                    checkCache = { null },
                    decode = {
                        decodeCalls.incrementAndGet()
                        "should-not-run-second-time"
                    }
                )
            }

            started.await()
            delay(30) // Allow waiter2 to attach to the same flight
            waiter1.cancel()
            waiter1.join()

            release.complete(Unit)
            assertEquals("iran-hero", waiter2.await())
            assertEquals(1, decodeCalls.get())
        } finally {
            scope.cancel()
        }
    }
}
