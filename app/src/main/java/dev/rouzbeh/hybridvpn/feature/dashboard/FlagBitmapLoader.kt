package dev.rouzbeh.hybridvpn.feature.dashboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Resolution tiers separating the large Dashboard [HERO] flag from compact
 * server-list [BADGE] thumbnails so small rows never decode full 1280px bitmaps.
 */
enum class FlagRenderTier(
    val defaultWidthDp: Float,
    val defaultHeightDp: Float,
    val maxWidthPx: Int,
    val maxHeightPx: Int
) {
    HERO(
        defaultWidthDp = 360f,
        defaultHeightDp = 185f,
        maxWidthPx = 1280,
        maxHeightPx = 960
    ),
    BADGE(
        defaultWidthDp = 44f,
        defaultHeightDp = 29f,
        maxWidthPx = 256,
        maxHeightPx = 192
    )
}

/**
 * Resolved density-aware target dimensions for a [FlagRenderTier].
 */
data class FlagTargetSpec(
    val tier: FlagRenderTier,
    val targetWidthPx: Int,
    val targetHeightPx: Int
)

/**
 * Cache key isolating normalized country identity, rendering tier, and effective pixel bucket.
 */
data class FlagCacheKey(
    val normalizedCode: String,
    val tier: FlagRenderTier,
    val targetWidthPx: Int,
    val targetHeightPx: Int
)

/**
 * Loaded flag bitmap paired with its normalized code to prevent stale cross-state display.
 */
data class LoadedFlagBitmap(
    val normalizedCode: String,
    val bitmap: ImageBitmap
)

data class FlagCacheStats(
    val entryCount: Int,
    val currentBytes: Long,
    val maxBytes: Long
)

/**
 * Pure-Kotlin planning and sizing math for bundled flag decoding and memory budgeting.
 */
object FlagDecodePlanner {
    const val MIN_CACHE_BUDGET_BYTES: Long = 16L * 1024L * 1024L
    const val MAX_CACHE_BUDGET_BYTES: Long = 32L * 1024L * 1024L
    private const val MIN_DENSITY = 0.75f
    private const val MAX_DENSITY = 4.5f
    private const val PIXEL_BUCKET_STEP = 8

    fun resolveTargetSpec(
        tier: FlagRenderTier,
        density: Float,
        widthDp: Float = tier.defaultWidthDp,
        heightDp: Float = tier.defaultHeightDp
    ): FlagTargetSpec {
        val safeDensity = if (density.isFinite()) density.coerceIn(MIN_DENSITY, MAX_DENSITY) else 1f
        val safeWidthDp = if (widthDp.isFinite() && widthDp > 0f) widthDp else tier.defaultWidthDp
        val safeHeightDp = if (heightDp.isFinite() && heightDp > 0f) heightDp else tier.defaultHeightDp

        val rawWidthPx = (safeWidthDp * safeDensity).roundToInt()
        val rawHeightPx = (safeHeightDp * safeDensity).roundToInt()

        val bucketedWidth = quantizeUp(rawWidthPx, PIXEL_BUCKET_STEP).coerceIn(32, tier.maxWidthPx)
        val bucketedHeight = quantizeUp(rawHeightPx, PIXEL_BUCKET_STEP).coerceIn(24, tier.maxHeightPx)

        return FlagTargetSpec(
            tier = tier,
            targetWidthPx = bucketedWidth,
            targetHeightPx = bucketedHeight
        )
    }

    fun buildCacheKey(rawCode: String?, spec: FlagTargetSpec): FlagCacheKey? {
        val normalized = BundledFlags.normalizeCode(rawCode) ?: return null
        return FlagCacheKey(
            normalizedCode = normalized,
            tier = spec.tier,
            targetWidthPx = spec.targetWidthPx,
            targetHeightPx = spec.targetHeightPx
        )
    }

    /**
     * Computes the largest power-of-two [BitmapFactory.Options.inSampleSize] >= 1 such that
     * the sampled image still covers both [reqWidth] and [reqHeight] for sharp [ContentScale.Crop].
     */
    fun calculateInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) {
            return 1
        }
        var sampleSize = 1
        while (
            (srcWidth / (sampleSize * 2)) >= reqWidth &&
            (srcHeight / (sampleSize * 2)) >= reqHeight
        ) {
            sampleSize *= 2
        }
        return sampleSize
    }

    fun estimateDecodedBytes(
        srcWidth: Int,
        srcHeight: Int,
        sampleSize: Int,
        bytesPerPixel: Int = 4
    ): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || bytesPerPixel <= 0) return 0
        val safeSample = sampleSize.coerceAtLeast(1)
        val decodedW = (srcWidth / safeSample).coerceAtLeast(1).toLong()
        val decodedH = (srcHeight / safeSample).coerceAtLeast(1).toLong()
        return (decodedW * decodedH * bytesPerPixel.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun computeCacheBudgetBytes(maxHeapBytes: Long): Long {
        if (maxHeapBytes <= 0L) return MIN_CACHE_BUDGET_BYTES
        return (maxHeapBytes / 16L).coerceIn(MIN_CACHE_BUDGET_BYTES, MAX_CACHE_BUDGET_BYTES)
    }

    private fun quantizeUp(value: Int, step: Int): Int {
        if (value <= 0) return step
        val rem = value % step
        return if (rem == 0) value else value + (step - rem)
    }
}

/**
 * Pure-Kotlin thread-safe byte-budgeted LRU memory cache.
 *
 * Never recycles evicted bitmaps so Compose draw passes holding a previous reference
 * remain safe while unreferenced bitmaps are collected normally by GC.
 */
class ByteBudgetedLruCache<K, V>(
    val maxBytes: Long,
    private val sizeOf: (K, V) -> Int
) {
    init {
        require(maxBytes > 0L) { "maxBytes must be positive" }
    }

    private val lock = Any()
    private val map = LinkedHashMap<K, Entry<V>>(32, 0.75f, true)
    private var currentBytes: Long = 0L

    private data class Entry<V>(val value: V, val byteSize: Int)

    fun get(key: K): V? = synchronized(lock) {
        map[key]?.value
    }

    fun put(key: K, value: V): Boolean {
        val itemBytes = sizeOf(key, value)
        if (itemBytes <= 0 || itemBytes.toLong() > maxBytes) {
            return false
        }
        synchronized(lock) {
            val existing = map.remove(key)
            if (existing != null) {
                currentBytes = (currentBytes - existing.byteSize).coerceAtLeast(0L)
            }
            val iterator = map.entries.iterator()
            while (iterator.hasNext() && currentBytes + itemBytes > maxBytes) {
                val eldest = iterator.next()
                currentBytes = (currentBytes - eldest.value.byteSize).coerceAtLeast(0L)
                iterator.remove()
            }
            if (currentBytes + itemBytes <= maxBytes) {
                map[key] = Entry(value, itemBytes)
                currentBytes += itemBytes
                return true
            }
            return false
        }
    }

    fun clear() = synchronized(lock) {
        map.clear()
        currentBytes = 0L
    }

    fun stats(): FlagCacheStats = synchronized(lock) {
        FlagCacheStats(
            entryCount = map.size,
            currentBytes = currentBytes,
            maxBytes = maxBytes
        )
    }
}

/**
 * Reference-counted single-flight decode coordinator with bounded concurrency.
 *
 * - Coalesces concurrent requests for the same key into one decode operation.
 * - Cancels a queued or in-flight decode only when all callers waiting on that key cancel.
 * - Caps simultaneous decode executions via [Semaphore] during fast list scrolling.
 */
class SingleFlightDecodeCoordinator<K, V>(
    private val scope: CoroutineScope,
    maxConcurrency: Int = 4
) {
    private val mutex = Mutex()
    private val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
    private val inFlight = HashMap<K, Flight<V>>()

    private class Flight<V>(
        val result: CompletableDeferred<V?>,
        var job: Job? = null,
        var waiters: Int = 0
    )

    suspend fun load(
        key: K,
        checkCache: (K) -> V?,
        decode: suspend (K) -> V?
    ): V? {
        checkCache(key)?.let { return it }

        val flight: Flight<V> = mutex.withLock {
            checkCache(key)?.let { return it }
            val existing = inFlight[key]
            if (existing != null) {
                existing.waiters += 1
                existing
            } else {
                val created = Flight<V>(result = CompletableDeferred(), waiters = 1)
                inFlight[key] = created
                created.job = scope.launch {
                    try {
                        val decoded = semaphore.withPermit {
                            if (!isActive) return@withPermit null
                            checkCache(key) ?: decode(key)
                        }
                        created.result.complete(decoded)
                    } catch (ce: CancellationException) {
                        created.result.cancel(ce)
                        throw ce
                    } catch (_: Throwable) {
                        created.result.complete(null)
                    } finally {
                        mutex.withLock {
                            if (inFlight[key] === created) {
                                inFlight.remove(key)
                            }
                        }
                    }
                }
                created
            }
        }

        return try {
            flight.result.await()
        } catch (ce: CancellationException) {
            var jobToCancel: Job? = null
            mutex.withLock {
                flight.waiters = (flight.waiters - 1).coerceAtLeast(0)
                if (flight.waiters == 0 && inFlight[key] === flight && !flight.result.isCompleted) {
                    inFlight.remove(key)
                    jobToCancel = flight.job
                }
            }
            jobToCancel?.cancel()
            throw ce
        }
    }
}

/**
 * Asynchronous, resolution-aware loader and byte-budgeted LRU cache for bundled WebP flags.
 */
object FlagBitmapLoader {

    private const val MAX_CONCURRENT_DECODES = 4

    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val bitmapCache = ByteBudgetedLruCache<FlagCacheKey, CachedFlagEntry>(
        maxBytes = FlagDecodePlanner.computeCacheBudgetBytes(Runtime.getRuntime().maxMemory()),
        sizeOf = { _, entry -> entry.byteSize }
    )

    // Bundled flag assets are immutable within an app install (<= 251 entries).
    private val boundsCache = ConcurrentHashMap<String, Pair<Int, Int>>()

    private val coordinator = SingleFlightDecodeCoordinator<FlagCacheKey, CachedFlagEntry>(
        scope = decodeScope,
        maxConcurrency = MAX_CONCURRENT_DECODES
    )

    private data class CachedFlagEntry(
        val imageBitmap: ImageBitmap,
        val byteSize: Int
    )

    fun cacheStats(): FlagCacheStats = bitmapCache.stats()

    fun getCached(key: FlagCacheKey): ImageBitmap? = bitmapCache.get(key)?.imageBitmap

    fun getCached(rawCode: String?, spec: FlagTargetSpec): ImageBitmap? {
        val key = FlagDecodePlanner.buildCacheKey(rawCode, spec) ?: return null
        return bitmapCache.get(key)?.imageBitmap
    }

    suspend fun loadFlag(
        context: Context,
        rawCode: String?,
        spec: FlagTargetSpec,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): ImageBitmap? {
        val key = FlagDecodePlanner.buildCacheKey(rawCode, spec) ?: return null
        bitmapCache.get(key)?.let { return it.imageBitmap }
        val appContext = context.applicationContext ?: context
        val entry = coordinator.load(
            key = key,
            checkCache = { bitmapCache.get(it) },
            decode = { k ->
                kotlinx.coroutines.withContext(ioDispatcher) {
                    decodeAndCache(appContext, k)
                }
            }
        )
        return entry?.imageBitmap
    }

    /**
     * Legacy synchronous fallback retained only for direct callers of [BundledFlags.getFlagBitmap].
     * UI composables must use [rememberFlagBitmap] or [rememberBadgeFlagBitmaps].
     */
    internal fun getOrDecodeBlocking(
        context: Context,
        rawCode: String?,
        tier: FlagRenderTier = FlagRenderTier.HERO
    ): ImageBitmap? {
        val appContext = context.applicationContext ?: context
        val density = runCatching { appContext.resources.displayMetrics.density }.getOrDefault(2f)
        val spec = FlagDecodePlanner.resolveTargetSpec(tier, density)
        val key = FlagDecodePlanner.buildCacheKey(rawCode, spec) ?: return null
        bitmapCache.get(key)?.let { return it.imageBitmap }
        return decodeAndCache(appContext, key)?.imageBitmap
    }

    private fun decodeAndCache(appContext: Context, key: FlagCacheKey): CachedFlagEntry? {
        val assetPath = "flags/${key.normalizedCode}.webp"
        return try {
            val (srcWidth, srcHeight) = resolveAssetBounds(appContext, key.normalizedCode, assetPath)
                ?: return null
            val sampleSize = FlagDecodePlanner.calculateInSampleSize(
                srcWidth = srcWidth,
                srcHeight = srcHeight,
                reqWidth = key.targetWidthPx,
                reqHeight = key.targetHeightPx
            )
            val decodeOptions = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
                inSampleSize = sampleSize
            }
            val decodedBitmap = appContext.assets.open(assetPath).use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return null

            val byteSize = runCatching { decodedBitmap.allocationByteCount }
                .getOrElse {
                    FlagDecodePlanner.estimateDecodedBytes(srcWidth, srcHeight, sampleSize)
                }
                .coerceAtLeast(1)

            val entry = CachedFlagEntry(
                imageBitmap = decodedBitmap.asImageBitmap(),
                byteSize = byteSize
            )
            bitmapCache.put(key, entry)
            entry
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveAssetBounds(
        appContext: Context,
        normalizedCode: String,
        assetPath: String
    ): Pair<Int, Int>? {
        boundsCache[normalizedCode]?.let { return it }
        val boundsOpts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        appContext.assets.open(assetPath).use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val w = boundsOpts.outWidth
        val h = boundsOpts.outHeight
        if (w <= 0 || h <= 0) return null
        val dims = w to h
        boundsCache.putIfAbsent(normalizedCode, dims)
        return dims
    }
}

/**
 * Lifecycle-aware asynchronous flag loader for a single flag (e.g., [NetworkInfoCard]).
 *
 * Uses keyed [remember] state so changing [rawCode] immediately clears any previous
 * country's bitmap on cache miss and never flashes a stale flag for even one frame.
 */
@Composable
fun rememberFlagBitmap(
    rawCode: String?,
    tier: FlagRenderTier = FlagRenderTier.HERO
): LoadedFlagBitmap? {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val density = LocalDensity.current.density

    val targetSpec = remember(tier, density) {
        FlagDecodePlanner.resolveTargetSpec(tier = tier, density = density)
    }
    val cacheKey = remember(rawCode, targetSpec) {
        FlagDecodePlanner.buildCacheKey(rawCode, targetSpec)
    }

    var loadedState by remember(cacheKey) {
        val immediate = cacheKey?.let { key ->
            FlagBitmapLoader.getCached(key)?.let { LoadedFlagBitmap(key.normalizedCode, it) }
        }
        mutableStateOf(immediate)
    }

    LaunchedEffect(cacheKey) {
        val key = cacheKey ?: return@LaunchedEffect
        if (loadedState != null) return@LaunchedEffect
        val decoded = FlagBitmapLoader.loadFlag(
            context = appContext,
            rawCode = key.normalizedCode,
            spec = targetSpec
        )
        if (isActive && decoded != null) {
            loadedState = LoadedFlagBitmap(key.normalizedCode, decoded)
        }
    }

    return loadedState
}

/**
 * Lifecycle-aware asynchronous badge flag loader for server list rows (up to 2 flags).
 *
 * Keyed [remember] guarantees fast-scrolled reused rows immediately display either the
 * new row's cached badge(s) or an empty placeholder—never a previous row's flag.
 */
@Composable
fun rememberBadgeFlagBitmaps(
    rawCodes: List<String>
): List<ImageBitmap> {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val density = LocalDensity.current.density

    val targetSpec = remember(density) {
        FlagDecodePlanner.resolveTargetSpec(tier = FlagRenderTier.BADGE, density = density)
    }
    val cacheKeys = remember(rawCodes, targetSpec) {
        rawCodes.take(2).mapNotNull { code ->
            FlagDecodePlanner.buildCacheKey(code, targetSpec)
        }
    }

    var bitmaps by remember(cacheKeys) {
        val immediate = if (cacheKeys.isEmpty()) {
            emptyList()
        } else {
            val hits = cacheKeys.mapNotNull { FlagBitmapLoader.getCached(it) }
            if (hits.size == cacheKeys.size) hits else emptyList()
        }
        mutableStateOf(immediate)
    }

    LaunchedEffect(cacheKeys) {
        if (cacheKeys.isEmpty() || bitmaps.size == cacheKeys.size) return@LaunchedEffect
        val resolved = ArrayList<ImageBitmap>(cacheKeys.size)
        for (key in cacheKeys) {
            val bmp = FlagBitmapLoader.loadFlag(
                context = appContext,
                rawCode = key.normalizedCode,
                spec = targetSpec
            )
            if (bmp != null) {
                resolved.add(bmp)
            }
        }
        if (isActive && resolved.isNotEmpty()) {
            bitmaps = resolved
        }
    }

    return bitmaps
}
