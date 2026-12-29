// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.app.ActivityManager
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

private const val ATLAS_LIGHT_WIDTH: Int = 480
private const val ATLAS_ARCH_WIDTH: Int = 510
private const val ATLAS_SPRUCE_WIDTH: Int = 470
private const val ATLAS_WHARF_WIDTH: Int = 570
private const val ATLAS_STACKS_WIDTH: Int = 482
private const val ATLAS_STANDARD_HEIGHT: Int = 724
private const val ATLAS_POOL_WIDTH: Int = 724
private const val ATLAS_POOL_HEIGHT: Int = 2172

private const val FRAMING_HALF: Float = 0.5f
private const val FRAMING_STANDARD_PRIMARY_DOWN: Float = 0.4f
private const val FRAMING_STANDARD_ZOOM: Float = 1.65f
private const val FRAMING_STANDARD_UPPER_DOWN: Float = 0.17f
private const val FRAMING_STANDARD_LOWER_DOWN: Float = 0.75f
private const val FRAMING_CLOSEUP_ZOOM: Float = 2.75f

private const val CLOSEUP_LIGHT_A_X: Float = 0.10f
private const val CLOSEUP_LIGHT_A_Y: Float = 0.26f
private const val CLOSEUP_LIGHT_B_X: Float = 0.87f
private const val CLOSEUP_LIGHT_B_Y: Float = 0.63f
private const val CLOSEUP_ARCH_A_X: Float = 0.04f
private const val CLOSEUP_ARCH_A_Y: Float = 0.43f
private const val CLOSEUP_ARCH_B_X: Float = 0.77f
private const val CLOSEUP_ARCH_B_Y: Float = 0.93f
private const val CLOSEUP_SPRUCE_A_X: Float = 0.10f
private const val CLOSEUP_SPRUCE_A_Y: Float = 0.44f
private const val CLOSEUP_SPRUCE_B_X: Float = 0.65f
private const val CLOSEUP_SPRUCE_B_Y: Float = 0.95f
private const val CLOSEUP_WHARF_A_X: Float = 0.10f
private const val CLOSEUP_WHARF_A_Y: Float = 0.56f
private const val CLOSEUP_WHARF_B_X: Float = 0.78f
private const val CLOSEUP_WHARF_B_Y: Float = 0.74f
private const val CLOSEUP_STACKS_A_X: Float = 0f
private const val CLOSEUP_STACKS_A_Y: Float = 0.66f
private const val CLOSEUP_STACKS_B_X: Float = 0.84f
private const val CLOSEUP_STACKS_B_Y: Float = 0.50f

private const val MAX_CACHE_KB: Int = 16_384
private const val LOW_RAM_MAX_CACHE_KB: Int = 8_192
private const val MIN_CACHE_KB: Int = 2_048
private const val HEAP_CACHE_DIVISOR: Int = 8
private const val BYTES_PER_KB: Int = 1024
private const val INITIAL_PEEK_SAMPLE: Int = 16
private const val ULTRA_HD_DENSITY_THRESHOLD: Float = 3f
private const val ULTRA_HD_MAX_DECODE_DIM_PX: Int = 1080
private const val ULTRA_HD_PREWARM_MAX_DENSITY: Float = 2.5f

private const val HOME_HERO_WIDTH_DP: Int = 360
private const val HOME_HERO_HEIGHT_DP: Int = 184
private const val HOME_SPOTLIGHT_WIDTH_DP: Int = 180
private const val HOME_SPOTLIGHT_HEIGHT_DP: Int = 116
private const val HOME_THUMB_DP: Int = 56
private const val ATLAS_PRINT_ID_BASE: Long = 4800L
private const val DOUBLE_DIGIT_THRESHOLD: Int = 10

@Immutable
internal data class CoastalPlateMeta(
    val resId: Int,
    val widthPx: Int,
    val heightPx: Int,
    val title: String,
    val caption: String,
) {
    val aspectRatio: Float
        get() = widthPx.toFloat() / heightPx.toFloat()
}

@Immutable
internal data class CoastFraming(
    val zoom: Float,
    val across: Float,
    val down: Float,
) {
    companion object {
        val Center: CoastFraming = CoastFraming(1f, FRAMING_HALF, FRAMING_HALF)
        val Top: CoastFraming = CoastFraming(1f, FRAMING_HALF, 0f)
        val StandardPrimary: CoastFraming = CoastFraming(1f, FRAMING_HALF, FRAMING_STANDARD_PRIMARY_DOWN)
        val StandardUpper: CoastFraming =
            CoastFraming(FRAMING_STANDARD_ZOOM, FRAMING_HALF, FRAMING_STANDARD_UPPER_DOWN)
        val StandardLower: CoastFraming =
            CoastFraming(FRAMING_STANDARD_ZOOM, FRAMING_HALF, FRAMING_STANDARD_LOWER_DOWN)

        val Standard: List<CoastFraming>
            get() = standardFramings

        val Closeups: List<List<CoastFraming>>
            get() = closeupFramings

        fun standardAt(cropIndex: Int): CoastFraming = standardFramings[cropIndex.mod(standardFramings.size)]

        fun sceneMember(
            sceneIndex: Int,
            memberIndex: Int,
        ): CoastFraming =
            if (memberIndex < standardFramings.size) {
                standardFramings[memberIndex.coerceAtLeast(0)]
            } else {
                val scene = closeupFramings[sceneIndex.mod(closeupFramings.size)]
                scene[(memberIndex - standardFramings.size).mod(scene.size)]
            }
    }
}

private val standardFramings: List<CoastFraming> =
    listOf(
        CoastFraming.StandardPrimary,
        CoastFraming.StandardUpper,
        CoastFraming.StandardLower,
    )

private val closeupFramings: List<List<CoastFraming>> =
    listOf(
        listOf(
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_LIGHT_A_X, CLOSEUP_LIGHT_A_Y),
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_LIGHT_B_X, CLOSEUP_LIGHT_B_Y),
        ),
        listOf(
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_ARCH_A_X, CLOSEUP_ARCH_A_Y),
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_ARCH_B_X, CLOSEUP_ARCH_B_Y),
        ),
        listOf(
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_SPRUCE_A_X, CLOSEUP_SPRUCE_A_Y),
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_SPRUCE_B_X, CLOSEUP_SPRUCE_B_Y),
        ),
        listOf(
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_WHARF_A_X, CLOSEUP_WHARF_A_Y),
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_WHARF_B_X, CLOSEUP_WHARF_B_Y),
        ),
        listOf(
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_STACKS_A_X, CLOSEUP_STACKS_A_Y),
            CoastFraming(FRAMING_CLOSEUP_ZOOM, CLOSEUP_STACKS_B_X, CLOSEUP_STACKS_B_Y),
        ),
    )

private val signalPointMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_light,
        widthPx = ATLAS_LIGHT_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Signal Point",
        caption = "A light above the breakers.",
    )

private val fogArchMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_arch,
        widthPx = ATLAS_ARCH_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Fog Arch",
        caption = "Mist slips beneath a bridge of stone.",
    )

private val spruceReachMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_spruce,
        widthPx = ATLAS_SPRUCE_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Spruce Reach",
        caption = "Spruce roots hold the headland.",
    )

private val redWharfMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_wharf,
        widthPx = ATLAS_WHARF_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Red Wharf",
        caption = "A skiff waits for the turn of the tide.",
    )

private val needleSoundMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_stacks,
        widthPx = ATLAS_STACKS_WIDTH,
        heightPx = ATLAS_STANDARD_HEIGHT,
        title = "Needle Sound",
        caption = "Gulls wheel above a row of sea stacks.",
    )

private val tidePoolMeta: CoastalPlateMeta =
    CoastalPlateMeta(
        resId = R.drawable.atlas_pool,
        widthPx = ATLAS_POOL_WIDTH,
        heightPx = ATLAS_POOL_HEIGHT,
        title = "The tide pool",
        caption = "Sea stars shelter beneath the kelp.",
    )

private val allCoastalPlateMetas: List<CoastalPlateMeta> =
    listOf(
        signalPointMeta,
        fogArchMeta,
        spruceReachMeta,
        redWharfMeta,
        needleSoundMeta,
        tidePoolMeta,
    )

@Immutable
internal object CoastalPlates {
    val SignalPoint: CoastalPlateMeta
        get() = signalPointMeta

    val FogArch: CoastalPlateMeta
        get() = fogArchMeta

    val SpruceReach: CoastalPlateMeta
        get() = spruceReachMeta

    val RedWharf: CoastalPlateMeta
        get() = redWharfMeta

    val NeedleSound: CoastalPlateMeta
        get() = needleSoundMeta

    val TidePool: CoastalPlateMeta
        get() = tidePoolMeta

    val AllMeta: List<CoastalPlateMeta>
        get() = allCoastalPlateMetas

    fun metaFor(resId: Int): CoastalPlateMeta =
        when (resId) {
            R.drawable.atlas_light -> signalPointMeta
            R.drawable.atlas_arch -> fogArchMeta
            R.drawable.atlas_spruce -> spruceReachMeta
            R.drawable.atlas_wharf -> redWharfMeta
            R.drawable.atlas_stacks -> needleSoundMeta
            R.drawable.atlas_pool -> tidePoolMeta
            else -> signalPointMeta
        }

    fun allAtlasPrints(): CoastalPlateList =
        CoastalPlateList(
            allCoastalPlateMetas.mapIndexed { idx, meta ->
                val ordinal = idx + 1
                val indexLabel = if (ordinal < DOUBLE_DIGIT_THRESHOLD) "0$ordinal" else "$ordinal"
                CoastalPlateSpec(
                    id = ATLAS_PRINT_ID_BASE + idx,
                    title = meta.title,
                    note = meta.caption,
                    indexLabel = indexLabel,
                    artworkRes = meta.resId,
                    framing = CoastFraming.Center,
                    aspectRatio = meta.aspectRatio,
                )
            },
        )
}

@Immutable
internal data class CoastalDecodeKey(
    val resId: Int,
    val sampleSize: Int,
)

@Immutable
internal data class CachedCoastalPlate(
    val bitmap: Bitmap,
    val imageBitmap: ImageBitmap,
)

@Immutable
internal data class CoastalCropGeometry(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
    val srcLeft: Float,
    val srcTop: Float,
    val srcWidth: Float,
    val srcHeight: Float,
)

internal fun computeInSampleSize(
    srcWidth: Int,
    srcHeight: Int,
    framing: CoastFraming,
    targetWidthPx: Int,
    targetHeightPx: Int,
): Int {
    val hasSource = srcWidth > 0 && srcHeight > 0
    val hasTarget = targetWidthPx > 0 && targetHeightPx > 0
    if (!hasSource || !hasTarget) {
        return 1
    }
    val zoom = framing.zoom.coerceAtLeast(1f)
    val reqWidth = ceil((targetWidthPx * zoom).toDouble()).toInt().coerceAtLeast(1)
    val reqHeight = ceil((targetHeightPx * zoom).toDouble()).toInt().coerceAtLeast(1)
    val fit = minOf(srcWidth / reqWidth, srcHeight / reqHeight)
    return maxOf(1, Integer.highestOneBit(fit))
}

internal fun computeCoastalCropRect(
    srcWidth: Float,
    srcHeight: Float,
    dstWidth: Float,
    dstHeight: Float,
    framing: CoastFraming,
): CoastalCropGeometry {
    val hasSource = srcWidth > 0f && srcHeight > 0f
    val hasTarget = dstWidth > 0f && dstHeight > 0f
    if (!hasSource || !hasTarget) {
        return CoastalCropGeometry(0f, 0f, 0f, 0f, 0f, 0f, 0f)
    }
    val cover = maxOf(dstWidth / srcWidth, dstHeight / srcHeight)
    val scale = cover * framing.zoom.coerceAtLeast(1f)
    val offsetX = (dstWidth - srcWidth * scale) * framing.across
    val offsetY = (dstHeight - srcHeight * scale) * framing.down
    val srcLeft = (-offsetX / scale).coerceIn(0f, srcWidth)
    val srcTop = (-offsetY / scale).coerceIn(0f, srcHeight)
    val cropW = (dstWidth / scale).coerceIn(0f, srcWidth - srcLeft)
    val cropH = (dstHeight / scale).coerceIn(0f, srcHeight - srcTop)
    return CoastalCropGeometry(
        scale = scale,
        offsetX = offsetX,
        offsetY = offsetY,
        srcLeft = srcLeft,
        srcTop = srcTop,
        srcWidth = cropW,
        srcHeight = cropH,
    )
}

@Stable
internal class CoastalArtworkCache(
    appContext: Context,
) {
    private val resources: Resources = appContext.applicationContext.resources
    private val decodeScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight: ConcurrentHashMap<CoastalDecodeKey, Deferred<CachedCoastalPlate?>> = ConcurrentHashMap()
    private val memoryCache: LruCache<CoastalDecodeKey, CachedCoastalPlate> =
        createMemoryCache(computeCacheBudgetKb(appContext.applicationContext))

    fun peek(
        resId: Int,
        requestedSample: Int,
    ): CachedCoastalPlate? {
        var sample = normalizeSampleSize(requestedSample)
        var hit: CachedCoastalPlate? = null
        while (hit == null && sample >= 1) {
            hit = memoryCache.get(CoastalDecodeKey(resId, sample))
            sample = if (sample > 1) sample shr 1 else 0
        }
        return hit
    }

    suspend fun load(
        resId: Int,
        sampleSize: Int,
    ): CachedCoastalPlate? {
        val normalized = normalizeSampleSize(sampleSize)
        val cached = peek(resId, normalized)
        return cached ?: getOrStartDecode(CoastalDecodeKey(resId, normalized)).await()
    }

    fun prewarm(
        resId: Int,
        framing: CoastFraming,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ) {
        val density = resources.displayMetrics.density
        val cappedW = capDecodeExtentForDensity(targetWidthPx, density)
        val cappedH = capDecodeExtentForDensity(targetHeightPx, density)
        val meta = CoastalPlates.metaFor(resId)
        val sample = computeInSampleSize(meta.widthPx, meta.heightPx, framing, cappedW, cappedH)
        if (peek(resId, sample) == null) {
            val deferred = getOrStartDecode(CoastalDecodeKey(resId, sample))
            check(deferred.isActive || deferred.isCompleted || deferred.isCancelled)
        }
    }

    fun prewarmHomePlates(density: Float) {
        val safeDensity =
            if (density >= ULTRA_HD_DENSITY_THRESHOLD) {
                ULTRA_HD_PREWARM_MAX_DENSITY
            } else {
                density.coerceAtLeast(1f)
            }
        val heroW = (HOME_HERO_WIDTH_DP * safeDensity).toInt()
        val heroH = (HOME_HERO_HEIGHT_DP * safeDensity).toInt()
        val spotW = (HOME_SPOTLIGHT_WIDTH_DP * safeDensity).toInt()
        val spotH = (HOME_SPOTLIGHT_HEIGHT_DP * safeDensity).toInt()
        val thumbPx = (HOME_THUMB_DP * safeDensity).toInt()
        prewarm(R.drawable.atlas_light, CoastFraming.Top, heroW, heroH)
        prewarm(R.drawable.atlas_arch, CoastFraming.Center, spotW, spotH)
        prewarm(R.drawable.atlas_wharf, CoastFraming.Center, spotW, spotH)
        for (meta in CoastalPlates.AllMeta) {
            prewarm(meta.resId, CoastFraming.Center, thumbPx, thumbPx)
        }
    }

    fun trimToSize(maxSizeKb: Int) {
        memoryCache.trimToSize(maxSizeKb.coerceAtLeast(0))
    }

    fun clear() {
        memoryCache.evictAll()
    }

    private fun getOrStartDecode(key: CoastalDecodeKey): Deferred<CachedCoastalPlate?> {
        val existing = inFlight[key]
        if (existing != null) return existing
        val ref = AtomicReference<Deferred<CachedCoastalPlate?>?>(null)
        val created =
            decodeScope.async(start = CoroutineStart.LAZY) {
                try {
                    decodeAndStore(key)
                } finally {
                    val target = ref.get()
                    if (target != null) {
                        val removed = inFlight.remove(key, target)
                        check(removed || inFlight[key] !== target)
                    }
                }
            }
        ref.set(created)
        val raced = inFlight.putIfAbsent(key, created)
        val winner =
            if (raced != null) {
                created.cancel()
                raced
            } else {
                val started = created.start()
                check(started || created.isActive || created.isCompleted)
                created
            }
        return winner
    }

    private fun decodeAndStore(key: CoastalDecodeKey): CachedCoastalPlate? {
        val options =
            BitmapFactory.Options().apply {
                inScaled = false
                inSampleSize = key.sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
        val bitmap = BitmapFactory.decodeResource(resources, key.resId, options) ?: return null
        val plate = CachedCoastalPlate(bitmap = bitmap, imageBitmap = bitmap.asImageBitmap())
        val previous = memoryCache.put(key, plate)
        return if (previous != null && previous.bitmap === plate.bitmap) previous else plate
    }

    companion object {
        private fun computeCacheBudgetKb(appContext: Context): Int {
            val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val capKb = if (activityManager?.isLowRamDevice == true) LOW_RAM_MAX_CACHE_KB else MAX_CACHE_KB
            val maxMemoryKb = (Runtime.getRuntime().maxMemory() / BYTES_PER_KB).toInt()
            return minOf(capKb, (maxMemoryKb / HEAP_CACHE_DIVISOR).coerceAtLeast(MIN_CACHE_KB))
        }

        private fun createMemoryCache(budgetKb: Int): LruCache<CoastalDecodeKey, CachedCoastalPlate> =
            object : LruCache<CoastalDecodeKey, CachedCoastalPlate>(budgetKb) {
                override fun sizeOf(
                    key: CoastalDecodeKey,
                    value: CachedCoastalPlate,
                ): Int = (value.bitmap.allocationByteCount / BYTES_PER_KB).coerceAtLeast(1)
            }
    }
}

internal val LocalCoastalArtworkCache: ProvidableCompositionLocal<CoastalArtworkCache?> =
    staticCompositionLocalOf { null }

@Stable
private class MeasuredSizeHolder {
    var size: IntSize = IntSize.Zero
}

@Composable
internal fun CoastalArtworkCanvas(
    resId: Int,
    framing: CoastFraming,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val meta = CoastalPlates.metaFor(resId)
    val densityValue = LocalDensity.current.density
    val sizeHolder = remember { MeasuredSizeHolder() }
    var targetSample by
        remember(resId, framing, densityValue) {
            val current = sizeHolder.size
            val initial =
                if (current.width > 0 && current.height > 0) {
                    val cappedW = capDecodeExtentForDensity(current.width, densityValue)
                    val cappedH = capDecodeExtentForDensity(current.height, densityValue)
                    computeInSampleSize(meta.widthPx, meta.heightPx, framing, cappedW, cappedH)
                } else {
                    0
                }
            mutableIntStateOf(initial)
        }
    val activePlate = rememberCoastalPlate(resId, targetSample)
    val placeholderBrush = LocalCoastalTokens.current.colors.semantic.placeholderBrush
    val semanticsModifier =
        if (contentDescription != null) {
            Modifier.semantics {
                this.contentDescription = contentDescription
                role = Role.Image
            }
        } else {
            Modifier
        }

    Spacer(
        modifier =
            modifier
                .then(semanticsModifier)
                .onSizeChanged { size ->
                    sizeHolder.size = size
                    val computed =
                        if (size.width > 0 && size.height > 0) {
                            val cappedW = capDecodeExtentForDensity(size.width, densityValue)
                            val cappedH = capDecodeExtentForDensity(size.height, densityValue)
                            computeInSampleSize(meta.widthPx, meta.heightPx, framing, cappedW, cappedH)
                        } else {
                            0
                        }
                    if (computed != targetSample) {
                        targetSample = computed
                    }
                }.coastalArtworkDraw(activePlate, framing, placeholderBrush),
    )
}

@Composable
private fun rememberCoastalPlate(
    resId: Int,
    targetSample: Int,
): CachedCoastalPlate? {
    val inspection = LocalInspectionMode.current
    val providedCache = LocalCoastalArtworkCache.current
    val context = LocalContext.current
    val cache =
        if (inspection) {
            null
        } else {
            providedCache ?: remember(context.applicationContext) {
                resolveSharedArtworkCache(context.applicationContext)
            }
        }
    var loadedPlate by remember(cache, resId) { mutableStateOf<CachedCoastalPlate?>(null) }
    val peekSample = if (targetSample > 0) targetSample else INITIAL_PEEK_SAMPLE
    val syncPlate = cache?.peek(resId, peekSample)
    LaunchedEffect(cache, resId, targetSample) {
        if (cache != null && targetSample > 0 && cache.peek(resId, targetSample) == null) {
            val decoded = cache.load(resId, targetSample)
            if (decoded != null) {
                loadedPlate = decoded
            }
        }
    }
    return syncPlate ?: loadedPlate
}

private fun Modifier.coastalArtworkDraw(
    activePlate: CachedCoastalPlate?,
    framing: CoastFraming,
    placeholderBrush: Brush,
): Modifier =
    drawWithCache {
        val geometry =
            if (activePlate != null && size.width > 0f && size.height > 0f) {
                computeCoastalCropRect(
                    srcWidth = activePlate.imageBitmap.width.toFloat(),
                    srcHeight = activePlate.imageBitmap.height.toFloat(),
                    dstWidth = size.width,
                    dstHeight = size.height,
                    framing = framing,
                )
            } else {
                null
            }
        onDrawBehind {
            if (activePlate != null && geometry != null && geometry.scale > 0f) {
                clipRect {
                    translate(left = geometry.offsetX, top = geometry.offsetY) {
                        scale(scaleX = geometry.scale, scaleY = geometry.scale, pivot = Offset.Zero) {
                            drawImage(image = activePlate.imageBitmap, filterQuality = FilterQuality.Low)
                        }
                    }
                }
            } else {
                drawRect(brush = placeholderBrush)
            }
        }
    }

internal fun capDecodeExtentForDensity(
    extentPx: Int,
    density: Float,
): Int = if (density >= ULTRA_HD_DENSITY_THRESHOLD) minOf(extentPx, ULTRA_HD_MAX_DECODE_DIM_PX) else extentPx

private fun normalizeSampleSize(sample: Int): Int = if (sample <= 1) 1 else Integer.highestOneBit(sample)
