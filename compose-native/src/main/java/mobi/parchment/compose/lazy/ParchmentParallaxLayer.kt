// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxPlaneStrip
import mobi.parchment.widget.adapterview.ParallaxPoseResult
import mobi.parchment.widget.adapterview.ParallaxSceneEntry
import mobi.parchment.widget.adapterview.ParallaxSurface
import kotlin.math.roundToLong

private const val LAYER_HASH_MULTIPLIER = 31

/**
 * Immutable passive background layer descriptor for multi-layer [ParchmentParallaxStage].
 *
 * Each layer is driven by the same foreground scroll generation and reduced-motion gate, scaling
 * its projected foreground offset by [depthFactor] (`0f` = fixed backdrop, `1f` = full projection)
 * and cutting cleanly to the active isolated scene when reduced motion is enabled.
 */
@Immutable
public class ParchmentParallaxLayer(
    public val layerId: Int,
    public val depthFactor: Float,
    public val scenes: ParchmentSceneList,
    public val spacing: Dp = 0.dp,
    public val content: @Composable (sceneId: Long) -> Unit,
) {
    init {
        require(depthFactor.isFinite() && depthFactor >= 0f) {
            "Parallax layer depthFactor must be finite and nonnegative."
        }
        require(spacing >= 0.dp) { "Parallax layer spacing must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentParallaxLayer) return false
        return layerId == other.layerId &&
            depthFactor == other.depthFactor &&
            scenes == other.scenes &&
            spacing == other.spacing &&
            content == other.content
    }

    override fun hashCode(): Int {
        var result = layerId
        result = LAYER_HASH_MULTIPLIER * result + depthFactor.hashCode()
        result = LAYER_HASH_MULTIPLIER * result + scenes.hashCode()
        result = LAYER_HASH_MULTIPLIER * result + spacing.hashCode()
        result = LAYER_HASH_MULTIPLIER * result + content.hashCode()
        return result
    }

    override fun toString(): String = "ParchmentParallaxLayer(id=$layerId, depth=$depthFactor, size=${scenes.size})"
}

/**
 * Immutable validated list of passive [ParchmentParallaxLayer] strips drawn back-to-front behind
 * the foreground plane in [ParchmentParallaxStage].
 */
@Immutable
public class ParchmentParallaxLayerList(
    layers: List<ParchmentParallaxLayer>,
) {
    private val copied: List<ParchmentParallaxLayer> = layers.toList()

    init {
        val seenIds = HashSet<Int>(copied.size)
        for (layer in copied) {
            require(seenIds.add(layer.layerId)) { "Duplicate parallax layerId ${layer.layerId}." }
        }
    }

    /** Ordered immutable list of passive background layers. */
    public val layers: List<ParchmentParallaxLayer>
        get() = copied

    /** Number of passive background layers in this list. */
    public val size: Int
        get() = copied.size

    /** Returns the [ParchmentParallaxLayer] at [index]. */
    public operator fun get(index: Int): ParchmentParallaxLayer = copied[index]

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentParallaxLayerList && copied == other.copied
    }

    override fun hashCode(): Int = copied.hashCode()

    override fun toString(): String = "ParchmentParallaxLayerList(size=${copied.size})"

    public companion object {
        /** Creates a validated [ParchmentParallaxLayerList] from ordered [layers]. */
        public fun of(vararg layers: ParchmentParallaxLayer): ParchmentParallaxLayerList {
            val items = layers.asList()
            return ParchmentParallaxLayerList(items)
        }
    }
}

internal fun resolveLayerProjectionOffset(
    foregroundOffsetPx: Long,
    maximumForegroundScrollPx: Long,
    depthFactor: Float,
    reducedMotion: Boolean,
): Long {
    val maxScroll = maximumForegroundScrollPx.coerceAtLeast(0L)
    val raw =
        when {
            reducedMotion -> foregroundOffsetPx
            depthFactor == 0f -> 0L
            else -> (foregroundOffsetPx.toDouble() * depthFactor.toDouble()).roundToLong()
        }
    return raw.coerceIn(0L, maxScroll)
}

/**
 * Multi-layer native Compose parallax stage rendering ordered passive [backgroundLayers] behind a
 * single interactive foreground plane. All layers share one foreground scroll generation and one
 * reduced-motion gate, and every background layer is hidden from focus and accessibility.
 */
@Composable
public fun ParchmentParallaxStage(
    foregroundScenes: ParchmentSceneList,
    backgroundLayers: ParchmentParallaxLayerList,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    options: ParallaxOptions = ParallaxOptions.DEFAULT,
    foregroundSpacing: Dp = 0.dp,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    foregroundContent: @Composable (sceneId: Long) -> Unit,
) {
    require(foregroundSpacing >= 0.dp) { "Parallax foreground spacing must be nonnegative." }
    val density = LocalDensity.current
    val fgEntries = rememberSceneEntries(foregroundScenes, density)
    val preparedLayers = rememberPreparedLayers(backgroundLayers, density)
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = (coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val params =
        MultiLayerStageParams(
            fgEntries = fgEntries,
            fgGapPx = with(density) { foregroundSpacing.roundToPx() },
            layers = preparedLayers,
            options = options,
            flags = MultiLayerFlags(LocalInspectionMode.current, reducedMotion),
        )
    val host =
        remember(state) {
            MultiLayerStageHost(state, ParallaxStageResolver(state), MultiLayerParallaxCache())
        }

    DisposableEffect(state, host.resolver) {
        state.attach(host.resolver, host.resolver)
        onDispose { state.detach(host.resolver) }
    }

    val scrollOptions =
        ScrollSurfaceOptions(Orientation.Vertical, false, flingBehavior, userScrollEnabled, overscrollEffect, false)
    val surfaceModifier =
        modifier
            .parchmentScrollSurface(
                state = state,
                engine = state.scrollEngine,
                interactionSource = state.interactionSource,
                contentPadding = PaddingValues(0.dp),
                options = scrollOptions,
            ).then(ParchmentBeyondBoundsElement(host.resolver, Orientation.Vertical, false))
            .parchmentSemantics(host.resolver)

    SubcomposeLayout(modifier = surfaceModifier) { constraints ->
        measureMultiLayerStage(constraints, params, host, foregroundContent)
    }
}

@Composable
private fun rememberSceneEntries(
    scenes: ParchmentSceneList,
    density: Density,
): List<ParallaxSceneEntry> =
    remember(scenes, density) {
        scenes.scenes.map { spec ->
            ParallaxSceneEntry(spec.id, with(density) { spec.height.roundToPx().coerceAtLeast(1) })
        }
    }

@Composable
private fun rememberPreparedLayers(
    backgroundLayers: ParchmentParallaxLayerList,
    density: Density,
): List<PreparedParallaxLayer> =
    remember(backgroundLayers, density) {
        backgroundLayers.layers.map { layer ->
            PreparedParallaxLayer(
                layerId = layer.layerId,
                depthFactor = layer.depthFactor,
                entries =
                    layer.scenes.scenes.map { spec ->
                        ParallaxSceneEntry(spec.id, with(density) { spec.height.roundToPx().coerceAtLeast(1) })
                    },
                gapPx = with(density) { layer.spacing.roundToPx() },
                content = layer.content,
            )
        }
    }

internal class MultiLayerParallaxCache {
    val foregroundCache: ParallaxStripCache = ParallaxStripCache()
    private val layerCaches = HashMap<Int, ParallaxSurfaceCache>()

    val cachedLayerCount: Int
        get() = layerCaches.size

    fun resolveLayerSurface(
        layerId: Int,
        fgStrip: ParallaxPlaneStrip,
        bgConfig: ParallaxPlaneConfig,
        options: ParallaxOptions,
    ): ParallaxSurface {
        val surfaceCache = layerCaches.getOrPut(layerId) { ParallaxSurfaceCache() }
        return surfaceCache.resolve(fgStrip, bgConfig, options)
    }

    fun pruneInactive(activeLayerIds: Set<Int>) {
        if (layerCaches.size <= activeLayerIds.size) return
        val iterator = layerCaches.keys.iterator()
        while (iterator.hasNext()) {
            if (iterator.next() !in activeLayerIds) {
                iterator.remove()
            }
        }
    }
}

private class MultiLayerStageHost(
    val state: ParchmentState,
    val resolver: ParallaxStageResolver,
    val cache: MultiLayerParallaxCache,
)

private class PreparedParallaxLayer(
    val layerId: Int,
    val depthFactor: Float,
    val entries: List<ParallaxSceneEntry>,
    val gapPx: Int,
    val content: @Composable (Long) -> Unit,
)

private class MultiLayerFlags(
    val isInspection: Boolean,
    val reducedMotion: Boolean,
)

private class MultiLayerStageParams(
    val fgEntries: List<ParallaxSceneEntry>,
    val fgGapPx: Int,
    val layers: List<PreparedParallaxLayer>,
    val options: ParallaxOptions,
    val flags: MultiLayerFlags,
)

private fun SubcomposeMeasureScope.measureMultiLayerStage(
    constraints: Constraints,
    params: MultiLayerStageParams,
    host: MultiLayerStageHost,
    foregroundContent: @Composable (Long) -> Unit,
): MeasureResult {
    val size = resolveStageSize(constraints, params.flags.isInspection)
    val previousFg = host.resolver.currentForegroundStrip
    val fgStrip = host.cache.foregroundCache.resolve(size.height, params.fgGapPx, params.fgEntries)
    val geometryChanged = fgStrip !== previousFg
    host.resolver.update(fgStrip, size.height)
    host.state.scrollEngine.updateBounds(fgStrip.maximumScroll)
    restoreParallaxScrollOffset(host.state, fgStrip, geometryChanged)
    val offset = host.state.scrollEngine.offset
    val children = ArrayList<StagePlacedChild>()
    measureBackgroundLayers(params, host, fgStrip, size, children)
    val fgSpec =
        PlaneMeasureSpec(
            strip = fgStrip,
            pose = ParallaxPoseResult(0, -offset, 0.0, false),
            viewport = size,
            decorative = false,
            extraFocusIndex = host.resolver.pendingFocusSceneIndex,
        )
    val fgInfos = ArrayList<ParchmentItemInfo>()
    measurePlane(fgSpec, foregroundContent, children, fgInfos)
    publishParallaxForegroundState(host.state, fgStrip, fgInfos, offset, size)
    return layout(size.width, size.height) {
        for (child in children) {
            if (child.subpixel == 0f) {
                child.placeable.place(0, child.y)
            } else {
                child.placeable.placeWithLayer(0, child.y) { translationY = child.subpixel }
            }
        }
    }
}

private fun SubcomposeMeasureScope.measureBackgroundLayers(
    params: MultiLayerStageParams,
    host: MultiLayerStageHost,
    fgStrip: ParallaxPlaneStrip,
    size: IntSize,
    children: MutableList<StagePlacedChild>,
) {
    val offset = host.state.scrollEngine.offset
    for (layer in params.layers) {
        val bgConfig = ParallaxPlaneConfig(size.height, layer.gapPx, layer.entries)
        val surface = host.cache.resolveLayerSurface(layer.layerId, fgStrip, bgConfig, params.options)
        val layerOffset =
            resolveLayerProjectionOffset(offset, fgStrip.maximumScroll, layer.depthFactor, params.flags.reducedMotion)
        val bgPose = surface.resolve(layerOffset, params.flags.reducedMotion)
        if (bgPose != null) {
            val spec =
                PlaneMeasureSpec(
                    strip = surface.background,
                    pose = bgPose,
                    viewport = size,
                    decorative = true,
                    layerId = layer.layerId,
                )
            measurePlane(spec, layer.content, children)
        }
    }
    if (host.cache.cachedLayerCount > params.layers.size) {
        val activeIds = HashSet<Int>(params.layers.size)
        for (layer in params.layers) {
            val added = activeIds.add(layer.layerId)
            check(added)
        }
        host.cache.pruneInactive(activeIds)
    }
}
