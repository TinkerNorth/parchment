// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnableItem
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxPlaneStrip
import mobi.parchment.widget.adapterview.ParallaxPoseResult
import mobi.parchment.widget.adapterview.ParallaxSceneEntry
import mobi.parchment.widget.adapterview.ParallaxSurface

private const val HASH_MULTIPLIER = 31
private const val PREVIEW_STAGE_WIDTH_DP = 360
private const val PREVIEW_STAGE_HEIGHT_DP = 640

/**
 * Immutable scene descriptor for one foreground or background scene inside [ParchmentParallaxStage].
 */
@Immutable
public class ParchmentSceneSpec(
    public val id: Long,
    public val height: Dp,
) {
    init {
        require(height > 0.dp) { "Scene height must be positive." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentSceneSpec) return false
        return id == other.id && height == other.height
    }

    override fun hashCode(): Int = HASH_MULTIPLIER * id.hashCode() + height.hashCode()

    override fun toString(): String = "ParchmentSceneSpec(id=$id, height=$height)"
}

/**
 * Immutable list of [ParchmentSceneSpec] entries ensuring stable recomposition skipping for
 * [ParchmentParallaxStage].
 */
@Immutable
public class ParchmentSceneList(
    scenes: List<ParchmentSceneSpec>,
) {
    private val copied: List<ParchmentSceneSpec> = scenes.toList()

    /** Ordered immutable list of scene specifications. */
    public val scenes: List<ParchmentSceneSpec>
        get() = copied

    /** Number of scenes in this list. */
    public val size: Int
        get() = copied.size

    /** Returns the [ParchmentSceneSpec] at [index]. */
    public operator fun get(index: Int): ParchmentSceneSpec = copied[index]

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentSceneList && copied == other.copied
    }

    override fun hashCode(): Int = copied.hashCode()

    override fun toString(): String = "ParchmentSceneList(size=${copied.size})"

    public companion object {
        /** Creates an immutable [ParchmentSceneList] from ordered [scenes]. */
        public fun of(vararg scenes: ParchmentSceneSpec): ParchmentSceneList = ParchmentSceneList(scenes.asList())
    }
}

/**
 * Native Compose two-plane parallax stage backed by Parchment's `ParallaxProjection`.
 *
 * The foreground drives scroll and accessibility while the passive background plane is hidden from
 * focus and accessibility, cutting automatically to isolated scene poses when `MotionDurationScale`
 * is `0f` (reduced motion).
 */
@Composable
public fun ParchmentParallaxStage(
    foregroundScenes: ParchmentSceneList,
    backgroundScenes: ParchmentSceneList,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    options: ParallaxOptions = ParallaxOptions.DEFAULT,
    foregroundSpacing: Dp = 0.dp,
    backgroundSpacing: Dp = 0.dp,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    backgroundContent: @Composable (sceneId: Long) -> Unit,
    foregroundContent: @Composable (sceneId: Long) -> Unit,
) {
    require(foregroundSpacing >= 0.dp && backgroundSpacing >= 0.dp) { "Parallax spacing must be nonnegative." }
    val density = LocalDensity.current
    val hingeBounds = LocalParchmentHingeBounds.current
    val stageParams =
        StageLayoutParams(
            fgEntries = rememberSceneEntries(foregroundScenes, density),
            bgEntries = rememberSceneEntries(backgroundScenes, density),
            fgGapPx = with(density) { foregroundSpacing.roundToPx() },
            bgGapPx = with(density) { backgroundSpacing.roundToPx() },
            options = options,
            environment = StageEnvironment(LocalInspectionMode.current, hingeBounds),
        )
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = (coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val host = remember(state) { TwoPlaneStageHost(state, ParallaxStageResolver(state), TwoPlaneParallaxCache()) }

    val scrollOptions =
        ScrollSurfaceOptions(Orientation.Vertical, false, flingBehavior, userScrollEnabled, overscrollEffect, false)
    val surfaceModifier = modifier.parchmentParallaxSurface(state, host.resolver, scrollOptions)

    SubcomposeLayout(modifier = surfaceModifier) { constraints ->
        measureParallaxStage(
            constraints = constraints,
            params = stageParams,
            host = host,
            renderers = StageRenderers(reducedMotion, backgroundContent, foregroundContent),
        )
    }
}

internal class StageEnvironment(
    @JvmField val isInspection: Boolean,
    @JvmField val hingeBounds: ParchmentHingeBounds = ParchmentHingeBounds.None,
)

internal class StageLayoutParams(
    @JvmField val fgEntries: List<ParallaxSceneEntry>,
    @JvmField val bgEntries: List<ParallaxSceneEntry>,
    @JvmField val fgGapPx: Int,
    @JvmField val bgGapPx: Int,
    @JvmField val options: ParallaxOptions,
    @JvmField val environment: StageEnvironment,
)

internal class StageRenderers(
    @JvmField val reducedMotion: Boolean,
    @JvmField val backgroundContent: @Composable (Long) -> Unit,
    @JvmField val foregroundContent: @Composable (Long) -> Unit,
)

internal class ParallaxPlaneConfig(
    val viewportHeight: Int,
    val gapPx: Int,
    val entries: List<ParallaxSceneEntry>,
)

internal class ParallaxStripCache {
    private var strip: ParallaxPlaneStrip? = null
    private var viewportHeight: Int = -1
    private var gapPx: Int = -1
    private var entries: List<ParallaxSceneEntry>? = null

    fun resolve(
        viewportHeight: Int,
        gapPx: Int,
        entries: List<ParallaxSceneEntry>,
    ): ParallaxPlaneStrip {
        val current = strip
        val geometryMatches = this.viewportHeight == viewportHeight && this.gapPx == gapPx
        if (current != null && geometryMatches && parallaxEntriesMatch(this.entries, entries)) {
            this.entries = entries
            return current
        }
        val built = ParallaxPlaneStrip(viewportHeight, gapPx, entries)
        strip = built
        this.viewportHeight = viewportHeight
        this.gapPx = gapPx
        this.entries = entries
        return built
    }
}

internal class ParallaxSurfaceCache {
    private val backgroundCache = ParallaxStripCache()
    private var surface: ParallaxSurface? = null
    private var foregroundStrip: ParallaxPlaneStrip? = null
    private var backgroundStrip: ParallaxPlaneStrip? = null
    private var options: ParallaxOptions? = null

    fun resolve(
        fgStrip: ParallaxPlaneStrip,
        bgConfig: ParallaxPlaneConfig,
        options: ParallaxOptions,
    ): ParallaxSurface {
        val bgStrip = backgroundCache.resolve(bgConfig.viewportHeight, bgConfig.gapPx, bgConfig.entries)
        val current = surface
        val stripsMatch = foregroundStrip === fgStrip && backgroundStrip === bgStrip
        if (current != null && stripsMatch && this.options == options) {
            return current
        }
        val built = ParallaxSurface(fgStrip, bgStrip, options)
        surface = built
        foregroundStrip = fgStrip
        backgroundStrip = bgStrip
        this.options = options
        return built
    }
}

internal class TwoPlaneParallaxCache {
    val foregroundCache = ParallaxStripCache()
    val surfaceCache = ParallaxSurfaceCache()
    val tabletopBgEntriesCache = TabletopBgEntriesCache()
    val paneClips = HashMap<StageSlotKey, ScenePaneClip>()
}

internal class TwoPlaneStageHost(
    @JvmField val state: ParchmentState,
    @JvmField val resolver: ParallaxStageResolver,
    @JvmField val cache: TwoPlaneParallaxCache,
)

private fun parallaxEntriesMatch(
    previous: List<ParallaxSceneEntry>?,
    next: List<ParallaxSceneEntry>,
): Boolean {
    if (previous === next) return true
    var matches = false
    if (previous != null && previous.size == next.size) {
        matches = true
        for (i in previous.indices) {
            if (previous[i].id != next[i].id || previous[i].heightPx != next[i].heightPx) {
                matches = false
                break
            }
        }
    }
    return matches
}

internal class StageSlotKey(
    @JvmField val decorative: Boolean,
    @JvmField val sceneId: Long,
    @JvmField val layerId: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is StageSlotKey &&
            decorative == other.decorative &&
            sceneId == other.sceneId &&
            layerId == other.layerId
    }

    override fun hashCode(): Int {
        var result = decorative.hashCode()
        result = HASH_MULTIPLIER * result + sceneId.hashCode()
        return HASH_MULTIPLIER * result + layerId
    }
}

internal class StagePlacedChild(
    @JvmField val placeable: Placeable,
    @JvmField val y: Int,
    @JvmField val subpixel: Float,
)

internal class ParallaxStageResolver(
    private val state: ParchmentState,
) : ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    private var foreground: ParallaxPlaneStrip? by mutableStateOf(null)
    private var extraFocusIndex: Int = -1
    private var measuredViewportHeight: Int by mutableIntStateOf(0)

    override val scrollHostState: ParchmentState
        get() = state

    override val orientation: Orientation
        get() = Orientation.Vertical

    override val reverseLayout: Boolean
        get() = false

    override val lineCount: Int
        get() = itemCount

    override val breadthUnits: Int
        get() = 1

    override val viewportExtent: Int
        get() = measuredViewportHeight

    override val itemCount: Int
        get() = foreground?.entries?.size ?: 0

    override val scrollOffset: Long
        get() = state.scrollOffsetPixels

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

    val currentForegroundStrip: ParallaxPlaneStrip?
        get() = foreground

    val pendingFocusSceneIndex: Int
        get() = extraFocusIndex

    fun update(
        strip: ParallaxPlaneStrip,
        viewportPx: Int,
    ) {
        foreground = strip
        measuredViewportHeight = viewportPx
    }

    override fun indexForKey(key: Any): Int =
        if (key is Long) {
            foreground?.entries?.indexOfFirst { it.id == key } ?: -1
        } else {
            -1
        }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        val strip = foreground ?: return null
        return if (strip.entries.isEmpty()) {
            0L
        } else {
            val idx = index.coerceIn(0, strip.entries.lastIndex)
            (strip.starts[idx] + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
        }
    }

    override fun scrollToIndex(position: Int): Boolean {
        val strip = foreground
        val attached = state.scrollEngine.host != null && measuredViewportHeight > 0
        val inBounds = strip != null && position in strip.entries.indices
        val target = if (attached && inBounds) scrollOffsetForItem(position, 0) else null
        if (target != null) {
            state.scrollEngine.jumpTo(target)
        }
        return target != null
    }

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T? = searchBeyondBounds(forward, focusedBounds, 1) { block() }

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val strip = foreground
        val visible = state.layoutInfo.visibleItemsInfo
        if (strip == null || visible.isEmpty() || strip.entries.isEmpty()) return null
        val baseIndex = if (forward) visible.last().index else visible.first().index
        return runBeyondBoundsFocusSearch(
            host = state.scrollEngine.host,
            maxSteps = maxSteps,
            hasTarget = { step ->
                val candidate = if (forward) baseIndex + step else baseIndex - step
                candidate in strip.entries.indices
            },
            onStep = { step ->
                extraFocusIndex =
                    if (step == 0) {
                        -1
                    } else if (forward) {
                        baseIndex + step
                    } else {
                        baseIndex - step
                    }
            },
            block = block,
        )
    }
}

internal fun restoreParallaxScrollOffset(
    state: ParchmentState,
    fgStrip: ParallaxPlaneStrip,
    geometryChanged: Boolean,
) {
    val pending = state.pendingTarget
    when {
        pending != null && fgStrip.entries.isNotEmpty() -> {
            state.pendingTarget = null
            val idx = pending.index.coerceIn(0, fgStrip.entries.lastIndex)
            state.scrollEngine.setOffsetSilently(fgStrip.starts[idx] + pending.scrollOffset.toLong())
        }
        !geometryChanged -> Unit
        fgStrip.entries.isEmpty() -> {
            state.scrollEngine.setOffsetSilently(0L)
            state.anchor = null
        }
        else -> restoreSavedParallaxAnchor(state, fgStrip)
    }
}

private fun restoreSavedParallaxAnchor(
    state: ParchmentState,
    fgStrip: ParallaxPlaneStrip,
) {
    val saved = state.anchor ?: return
    val byId = fgStrip.entries.indexOfFirst { it.id == saved.itemId }
    val resolved = if (byId >= 0) byId else minOf(saved.position, fgStrip.entries.lastIndex)
    if (resolved >= 0) {
        state.scrollEngine.setOffsetSilently(fgStrip.starts[resolved] - saved.edgeFromPadding.toLong())
    }
}

internal fun publishParallaxForegroundState(
    state: ParchmentState,
    fgStrip: ParallaxPlaneStrip,
    fgInfos: List<ParchmentItemInfo>,
    offset: Long,
    viewportSize: IntSize,
) {
    val firstFg = fgInfos.firstOrNull()
    val edgeFromPadding =
        if (firstFg != null) {
            (fgStrip.starts[firstFg.index] - offset).toInt()
        } else {
            0
        }
    val firstOffset = (-edgeFromPadding).coerceAtLeast(0)
    val anchor = firstFg?.let { ParchmentAnchor(it.key, it.index, edgeFromPadding) }
    val info =
        ParchmentLayoutInfo(
            fgInfos,
            offset,
            offset + viewportSize.height.toLong(),
            fgStrip.entries.size,
            viewportSize,
            ParchmentAxisConfig(Orientation.Vertical),
        )
    state.applyMeasureResult(info, firstFg?.index ?: 0, firstOffset, anchor)
}

internal fun SubcomposeMeasureScope.measureParallaxStage(
    constraints: Constraints,
    params: StageLayoutParams,
    host: TwoPlaneStageHost,
    renderers: StageRenderers,
): MeasureResult {
    val size = resolveStageSize(constraints, params.environment.isInspection)
    val tabletop = resolveTabletopStageSplit(params.environment.hingeBounds, size.height)
    val bgHeight = tabletop?.upperPaneHeightPx ?: size.height
    val fgHeight = tabletop?.lowerPaneHeightPx ?: size.height
    val bgEntries =
        tabletop?.let { host.cache.tabletopBgEntriesCache.resolve(params.bgEntries, bgHeight) } ?: params.bgEntries
    val previousFg = host.resolver.currentForegroundStrip
    val fgStrip = host.cache.foregroundCache.resolve(fgHeight, params.fgGapPx, params.fgEntries)
    val stageSurface =
        host.cache.surfaceCache.resolve(
            fgStrip = fgStrip,
            bgConfig = ParallaxPlaneConfig(bgHeight, params.bgGapPx, bgEntries),
            options = params.options,
        )
    host.resolver.update(fgStrip, fgHeight)
    host.state.scrollEngine.updateBounds(fgStrip.maximumScroll)
    restoreParallaxScrollOffset(host.state, fgStrip, fgStrip !== previousFg)
    val offset = host.state.scrollEngine.offset
    val children = ArrayList<StagePlacedChild>()
    val bgPose = stageSurface.resolve(offset, renderers.reducedMotion)
    if (bgPose != null) {
        val bgSpec = PlaneMeasureSpec(stageSurface.background, bgPose, IntSize(size.width, bgHeight), decorative = true)
        val bgWindow = tabletop?.upperWindow(host.cache.paneClips)
        measurePlane(bgSpec, renderers.backgroundContent, children, paneWindow = bgWindow)
    }
    val fgViewport = IntSize(size.width, fgHeight)
    val fgSpec =
        PlaneMeasureSpec(
            fgStrip,
            ParallaxPoseResult(0, -offset, 0.0, false),
            fgViewport,
            decorative = false,
            extraFocusIndex = host.resolver.pendingFocusSceneIndex,
        ).withPinned(host.state.pinnedItems, collectPinnedIndices(host.state, host.resolver))
    val fgInfos = ArrayList<ParchmentItemInfo>()
    val fgWindow = tabletop?.lowerWindow(size.height, host.cache.paneClips)
    measurePlane(fgSpec, renderers.foregroundContent, children, fgInfos, paneWindow = fgWindow)
    publishParallaxForegroundState(host.state, fgStrip, fgInfos, offset, fgViewport)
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

internal class PlaneMeasureTarget(
    @JvmField val out: MutableList<StagePlacedChild>,
    @JvmField val outInfos: MutableList<ParchmentItemInfo>?,
    @JvmField val paneWindow: TabletopPaneWindow?,
)

internal class PlaneMeasureSpec(
    @JvmField val strip: ParallaxPlaneStrip,
    @JvmField val pose: ParallaxPoseResult,
    val viewport: IntSize,
    @JvmField val decorative: Boolean,
    @JvmField val layerId: Int = 0,
    @JvmField val extraFocusIndex: Int = -1,
) {
    var pinnedItems: LazyLayoutPinnedItemList? = null
        private set

    var pinnedIndices: IntArray = EMPTY_PINNED_INDICES
        private set

    fun withPinned(
        items: LazyLayoutPinnedItemList,
        indices: IntArray,
    ): PlaneMeasureSpec {
        pinnedItems = items
        pinnedIndices = indices
        return this
    }

    fun SubcomposeMeasureScope.measureExtras(
        visibleRange: IntRange,
        origin: Long,
        content: @Composable (Long) -> Unit,
        target: PlaneMeasureTarget,
    ) {
        val indices = strip.entries.indices
        if (extraFocusIndex in indices && extraFocusIndex !in visibleRange) {
            measureSceneAt(extraFocusIndex, origin, content, target)
        }
        for (i in pinnedIndices.indices) {
            val pinnedIdx = pinnedIndices[i]
            if (pinnedIdx in indices && pinnedIdx !in visibleRange && pinnedIdx != extraFocusIndex) {
                measureSceneAt(pinnedIdx, origin, content, target)
            }
        }
    }

    fun SubcomposeMeasureScope.measureSceneAt(
        index: Int,
        origin: Long,
        content: @Composable (Long) -> Unit,
        target: PlaneMeasureTarget,
    ) {
        val yOffset = target.paneWindow?.yOffsetPx ?: 0
        val placedY = (strip.starts[index] - origin).toInt() + yOffset
        val extent = strip.entries[index].heightPx
        val sceneId = strip.entries[index].id
        val slot = StageSlotKey(decorative, sceneId, layerId)
        val subpixel = pose.subpixel.toFloat()
        val paneClip = target.paneWindow?.updateClip(slot, placedY, subpixel, extent)
        val pinned = if (decorative) null else pinnedItems
        val measurables = subcompose(slot) { StageSceneBox(decorative, sceneId, index, pinned, paneClip, content) }
        if (measurables.isEmpty()) return
        val childConstraints = Constraints.fixed(viewport.width, extent)
        for (i in measurables.indices) {
            val placeable = measurables[i].measure(childConstraints)
            target.out.add(StagePlacedChild(placeable, placedY, subpixel))
        }
        val infos = target.outInfos
        if (infos != null) {
            infos.add(ParchmentItemInfo(index, sceneId, IntOffset(0, placedY), IntSize(viewport.width, extent)))
        }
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
    return IntSize(w.coerceAtLeast(constraints.minWidth), h.coerceAtLeast(constraints.minHeight))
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

internal fun SubcomposeMeasureScope.measurePlane(
    spec: PlaneMeasureSpec,
    content: @Composable (Long) -> Unit,
    out: MutableList<StagePlacedChild>,
    outInfos: MutableList<ParchmentItemInfo>? = null,
    paneWindow: TabletopPaneWindow? = null,
) {
    val strip = spec.strip
    if (strip.entries.isEmpty() || spec.viewport.width <= 0 || spec.viewport.height <= 0) return
    val origin = strip.starts[spec.pose.sceneIndex] - spec.pose.startPx
    val range =
        if (spec.pose.isolated) {
            spec.pose.sceneIndex..spec.pose.sceneIndex
        } else {
            findVisibleParallaxSceneRange(strip, origin, spec.pose.subpixel, spec.viewport.height)
        }
    val visibleTarget = PlaneMeasureTarget(out, outInfos, paneWindow)
    for (index in range) {
        with(spec) { measureSceneAt(index, origin, content, visibleTarget) }
    }
    if (!spec.decorative) {
        with(spec) { measureExtras(range, origin, content, PlaneMeasureTarget(out, outInfos = null, paneWindow)) }
    }
}

@Composable
private fun StageSceneBox(
    decorative: Boolean,
    sceneId: Long,
    index: Int,
    pinnedItems: LazyLayoutPinnedItemList?,
    paneClip: ScenePaneClip?,
    content: @Composable (Long) -> Unit,
) {
    val baseModifier =
        if (decorative) {
            Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { hideFromAccessibility() }
        } else {
            Modifier
        }
    val modifier =
        if (paneClip != null) {
            baseModifier.drawWithContent {
                clipRect(top = paneClip.topPx, bottom = paneClip.bottomPx) {
                    this@drawWithContent.drawContent()
                }
            }
        } else {
            baseModifier
        }
    if (pinnedItems != null) {
        LazyLayoutPinnableItem(sceneId, index, pinnedItems) {
            Box(modifier = modifier, propagateMinConstraints = true) { content(sceneId) }
        }
    } else {
        Box(modifier = modifier, propagateMinConstraints = true) { content(sceneId) }
    }
}
