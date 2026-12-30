// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.runtime.Composable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.constrainPackedSize
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import kotlin.math.roundToLong

private const val PREVIEW_STAGE_WIDTH_DP = 360
private const val PREVIEW_STAGE_HEIGHT_DP = 640

internal class PlaneMeasureSpec(
    @JvmField val strip: ParallaxPlaneStrip,
    @JvmField val poseSceneIndex: Int,
    @JvmField val poseStartPx: Long,
    @JvmField val poseSubpixel: Double,
    @JvmField val poseIsolated: Boolean,
    val viewport: IntSize,
) {
    @JvmField var decorative: Boolean = false
    private var leftPx: Int = 0
    private var topPx: Int = 0

    @JvmField var layerId: Int = 0

    @JvmField var extraFocusIndex: Int = -1

    @JvmField var pinnedItems: LazyLayoutPinnedItemList? = null

    @JvmField var pinnedIndices: IntArray = LayoutPlacementCore.EmptyIntArray

    @JvmField var outInfos: MutableList<ParchmentItemInfo>? = null

    @JvmField var paneWindow: TabletopPaneWindow? = null

    fun configureBackground(
        layerId: Int = 0,
        paneWindow: TabletopPaneWindow? = null,
    ): PlaneMeasureSpec {
        decorative = true
        this.layerId = layerId
        this.paneWindow = paneWindow
        return this
    }

    fun configureForeground(
        resolver: ParallaxStageResolver,
        state: ParchmentState,
        infos: MutableList<ParchmentItemInfo>,
        content: StageViewport,
        paneWindow: TabletopPaneWindow? = null,
    ): PlaneMeasureSpec {
        decorative = false
        leftPx = content.leftPx
        topPx = content.axis.beforeContentPadding
        extraFocusIndex = resolver.pendingFocusSceneIndex
        pinnedItems = state.pinnedItems
        pinnedIndices = FocusNav.collectPinnedIndices(state, resolver)
        outInfos = infos
        this.paneWindow = paneWindow
        return this
    }

    fun measurePlane(
        scope: SubcomposeMeasureScope,
        content: @Composable (Long) -> Unit,
        out: MutableList<StagePlacedChild>,
    ) {
        if (strip.entries.isEmpty() || viewport.width <= 0 || viewport.height <= 0) return
        val origin = strip.starts[poseSceneIndex] - poseStartPx
        val range =
            if (poseIsolated) {
                poseSceneIndex..poseSceneIndex
            } else {
                findVisibleParallaxSceneRange(strip, origin, poseSubpixel, viewport.height)
            }
        for (index in range) {
            scope.measureSceneAt(index, origin, content, out, recordInfo = true)
        }
        if (!decorative) {
            val indices = strip.entries.indices
            if (extraFocusIndex in indices && extraFocusIndex !in range) {
                scope.measureSceneAt(extraFocusIndex, origin, content, out, recordInfo = false)
            }
            for (i in pinnedIndices.indices) {
                val pinnedIdx = pinnedIndices[i]
                if (pinnedIdx in indices && pinnedIdx !in range && pinnedIdx != extraFocusIndex) {
                    scope.measureSceneAt(pinnedIdx, origin, content, out, recordInfo = false)
                }
            }
        }
    }

    private fun SubcomposeMeasureScope.measureSceneAt(
        index: Int,
        origin: Long,
        content: @Composable (Long) -> Unit,
        out: MutableList<StagePlacedChild>,
        recordInfo: Boolean,
    ) {
        val window = paneWindow
        val placedY =
            (strip.starts[index] - origin + topPx + (window?.yOffsetPx ?: 0))
                .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                .toInt()
        val extent = strip.entries[index].heightPx
        val sceneId = strip.entries[index].id
        val slot = StageSlotKey(decorative, sceneId, layerId)
        val subpixel = poseSubpixel.toFloat()
        val paneClip = window?.updateClip(slot, placedY, subpixel, extent)
        val pinned = if (decorative) null else pinnedItems
        val measurables =
            subcompose(slot) { StageSceneBox(decorative, sceneId, index, pinned, paneClip, content) }
        if (measurables.isEmpty()) return
        val childConstraints = Constraints.fixed(viewport.width, extent)
        for (i in measurables.indices) {
            val placeable = measurables[i].measure(childConstraints)
            out.add(StagePlacedChild(placeable, placedY, subpixel, leftPx))
        }
        val infos = if (recordInfo) outInfos else null
        infos?.add(ParchmentItemInfo(index, sceneId, IntOffset(leftPx, placedY), IntSize(viewport.width, extent)))
    }
}

internal fun resolveTabletopStageSplit(
    hingeBounds: ParchmentHingeBounds,
    stageHeightPx: Int,
): TabletopStageSplit? {
    val active = !hingeBounds.isVerticalHinge && hingeBounds.isSeparating && !hingeBounds.isEmpty && stageHeightPx > 0
    if (!active) return null
    val upperHeight = hingeBounds.topPx.coerceIn(0, stageHeightPx)
    val lowerTop = hingeBounds.bottomPx.coerceIn(upperHeight, stageHeightPx)
    val lowerHeight = stageHeightPx - lowerTop
    return if (upperHeight > 0 && lowerHeight > 0) {
        TabletopStageSplit(upperHeight, lowerTop, lowerHeight)
    } else {
        null
    }
}

internal fun constrainBackgroundEntriesToPane(
    entries: List<ParallaxSceneEntry>,
    maxPaneHeightPx: Int,
): List<ParallaxSceneEntry> {
    val safeLimit = maxPaneHeightPx.coerceAtLeast(1)
    var needsClamp = false
    for (i in entries.indices) {
        if (entries[i].heightPx > safeLimit) {
            needsClamp = true
            break
        }
    }
    return if (!needsClamp) {
        entries
    } else {
        List(entries.size) { index ->
            val entry = entries[index]
            val clamped = entry.heightPx.coerceAtMost(safeLimit).coerceAtLeast(1)
            if (clamped == entry.heightPx) entry else ParallaxSceneEntry(entry.id, clamped)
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

private fun SubcomposeMeasureScope.placeStage(
    size: IntSize,
    children: List<StagePlacedChild>,
): MeasureResult =
    layout(size.width, size.height) {
        for (child in children) {
            if (child.subpixel == 0f) {
                child.placeable.place(child.x, child.y)
            } else {
                child.placeable.placeWithLayer(child.x, child.y) { translationY = child.subpixel }
            }
        }
    }

internal fun SubcomposeMeasureScope.measureParallaxStage(
    constraints: Constraints,
    params: StageLayoutParams,
    resolver: ParallaxStageResolver,
    cache: TwoPlaneParallaxCache,
    renderers: StageRenderers,
): MeasureResult {
    val state = resolver.scrollHostState
    val size = resolveStageSize(constraints, params.isInspection)
    val tabletop = resolveTabletopStageSplit(params.hingeBounds, size.height)
    val bgHeight = tabletop?.upperPaneHeightPx ?: size.height
    val fgHeight = tabletop?.lowerPaneHeightPx ?: size.height
    val pane = IntSize(size.width, fgHeight)
    val viewport = stageViewport(pane, params.foreground.padding, tabletop?.lowerPaneTopPx ?: 0)
    val fgStrip = viewport.prepareForeground(resolver, cache.foregroundCache, params.foreground)
    if (fgStrip == null) {
        cache.clearTabletop()
        cache.surfaceCache.clear()
        return layout(size.width, size.height) {}
    }
    if (tabletop == null) cache.clearTabletop()
    val bgEntries =
        tabletop?.let { cache.resolveTabletopBgEntries(params.bgEntries, bgHeight) } ?: params.bgEntries
    val bgViewport = IntSize(size.width, bgHeight)
    val stageSurface = cache.surfaceCache.resolve(fgStrip, bgViewport, params.bgGapPx, bgEntries, params.options)
    val offset = state.scrollEngine.offset
    val children = ArrayList<StagePlacedChild>()
    if (stageSurface.resolve(offset, renderers.reducedMotion)) {
        PlaneMeasureSpec(
            strip = stageSurface.background,
            poseSceneIndex = stageSurface.poseSceneIndex,
            poseStartPx = stageSurface.poseStartPx,
            poseSubpixel = stageSurface.poseSubpixel,
            poseIsolated = stageSurface.poseIsolated,
            viewport = bgViewport,
        ).configureBackground(paneWindow = tabletop?.upperWindow(cache.paneClips))
            .measurePlane(this, renderers.backgroundContent, children)
    }
    val window = tabletop?.lowerWindow(size.height, cache.paneClips)
    measureForeground(viewport, resolver, children, window, renderers.foregroundContent)
    if (tabletop != null) cache.finishTabletopFrame()
    return placeStage(size, children)
}

internal fun SubcomposeMeasureScope.measureMultiLayerStage(
    constraints: Constraints,
    params: MultiLayerStageParams,
    resolver: ParallaxStageResolver,
    cache: MultiLayerParallaxCache,
    foregroundContent: @Composable (Long) -> Unit,
): MeasureResult {
    val size = resolveStageSize(constraints, params.isInspection)
    val viewport = stageViewport(size, params.foreground.padding)
    val strip = viewport.prepareForeground(resolver, cache.foregroundCache, params.foreground)
    if (strip == null) {
        cache.pruneInactive(emptySet())
        return layout(size.width, size.height) {}
    }
    val children = ArrayList<StagePlacedChild>()
    measureBackgroundLayers(params, resolver, cache, size, children)
    measureForeground(viewport, resolver, children, null, foregroundContent)
    return placeStage(size, children)
}

private fun SubcomposeMeasureScope.measureBackgroundLayers(
    params: MultiLayerStageParams,
    resolver: ParallaxStageResolver,
    cache: MultiLayerParallaxCache,
    size: IntSize,
    children: MutableList<StagePlacedChild>,
) {
    val fgStrip = checkNotNull(resolver.currentForegroundStrip)
    val offset = resolver.scrollHostState.scrollEngine.offset
    for (layer in params.layers) {
        val surface = cache.resolveLayerSurface(layer.layerId, fgStrip, size, layer, params.options)
        val layerOffset =
            resolveLayerProjectionOffset(offset, fgStrip.maximumScroll, layer.depthFactor, params.reducedMotion)
        if (surface.resolve(layerOffset, params.reducedMotion)) {
            PlaneMeasureSpec(
                strip = surface.background,
                poseSceneIndex = surface.poseSceneIndex,
                poseStartPx = surface.poseStartPx,
                poseSubpixel = surface.poseSubpixel,
                poseIsolated = surface.poseIsolated,
                viewport = size,
            ).configureBackground(layerId = layer.layerId)
                .measurePlane(this, layer.content, children)
        }
    }
    if (cache.cachedLayerCount > params.layers.size) {
        val activeIds = HashSet<Int>(params.layers.size)
        for (layer in params.layers) {
            val added = activeIds.add(layer.layerId)
            check(added)
        }
        cache.pruneInactive(activeIds)
    }
}

internal fun SubcomposeMeasureScope.resolveStageSize(
    constraints: Constraints,
    isInspection: Boolean,
): IntSize {
    if (!isInspection) {
        require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
            "ParchmentParallaxStage requires bounded width and height constraints."
        }
        return IntSize(constraints.maxWidth, constraints.maxHeight)
    }
    val w = if (constraints.hasBoundedWidth) constraints.maxWidth else PREVIEW_STAGE_WIDTH_DP.dp.roundToPx()
    val h = if (constraints.hasBoundedHeight) constraints.maxHeight else PREVIEW_STAGE_HEIGHT_DP.dp.roundToPx()
    return constraints.constrainPackedSize(w, h)
}

internal fun findVisibleParallaxSceneRange(
    strip: ParallaxPlaneStrip,
    origin: Long,
    subpixel: Double,
    viewportHeight: Int,
): IntRange {
    val count = strip.entries.size
    if (count == 0 || viewportHeight <= 0) return IntRange.EMPTY
    val starts = strip.starts
    val entries = strip.entries

    var low = 0
    var high = count
    while (low < high) {
        val mid = (low + high) ushr 1
        val top = starts[mid] - origin
        if (top + entries[mid].heightPx + subpixel > 0.0) high = mid else low = mid + 1
    }
    val first = low
    low = first
    high = count
    while (low < high) {
        val mid = (low + high) ushr 1
        val top = starts[mid] - origin
        if (top + subpixel < viewportHeight) low = mid + 1 else high = mid
    }
    return if (first < low) first until low else IntRange.EMPTY
}
