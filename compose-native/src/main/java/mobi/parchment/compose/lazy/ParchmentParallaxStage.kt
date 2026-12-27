// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.focusProperties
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
    val stageParams =
        StageLayoutParams(
            fgEntries =
                remember(foregroundScenes, density) {
                    foregroundScenes.scenes.map { spec ->
                        ParallaxSceneEntry(spec.id, with(density) { spec.height.roundToPx().coerceAtLeast(1) })
                    }
                },
            bgEntries =
                remember(backgroundScenes, density) {
                    backgroundScenes.scenes.map { spec ->
                        ParallaxSceneEntry(spec.id, with(density) { spec.height.roundToPx().coerceAtLeast(1) })
                    }
                },
            fgGapPx = with(density) { foregroundSpacing.roundToPx() },
            bgGapPx = with(density) { backgroundSpacing.roundToPx() },
            options = options,
            isInspection = LocalInspectionMode.current,
        )
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = (coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val resolver = remember(state) { ParallaxStageResolver(state) }

    DisposableEffect(state, resolver) {
        state.attach(resolver, resolver)
        onDispose { state.detach(resolver) }
    }

    val scrollOptions =
        ScrollSurfaceOptions(Orientation.Vertical, false, flingBehavior, userScrollEnabled, overscrollEffect, false)
    val surfaceModifier =
        modifier.parchmentScrollSurface(
            state = state,
            engine = state.scrollEngine,
            interactionSource = state.interactionSource,
            contentPadding = PaddingValues(0.dp),
            options = scrollOptions,
        )

    SubcomposeLayout(modifier = surfaceModifier) { constraints ->
        measureParallaxStage(
            constraints = constraints,
            params = stageParams,
            state = state,
            resolver = resolver,
            renderers = StageRenderers(reducedMotion, backgroundContent, foregroundContent),
        )
    }
}

private class StageLayoutParams(
    val fgEntries: List<ParallaxSceneEntry>,
    val bgEntries: List<ParallaxSceneEntry>,
    val fgGapPx: Int,
    val bgGapPx: Int,
    val options: ParallaxOptions,
    val isInspection: Boolean,
)

private class StageRenderers(
    val reducedMotion: Boolean,
    val backgroundContent: @Composable (Long) -> Unit,
    val foregroundContent: @Composable (Long) -> Unit,
)

internal data class StageSlotKey(
    val decorative: Boolean,
    val sceneId: Long,
    val layerId: Int = 0,
)

internal class StagePlacedChild(
    val placeable: Placeable,
    val y: Int,
    val subpixel: Float,
)

internal class ParallaxStageResolver(
    private val state: ParchmentState,
) : ScrollTargetResolver {
    private var foreground: ParallaxPlaneStrip? = null
    override var viewportExtent: Int = 0
        private set

    override val itemCount: Int
        get() = foreground?.entries?.size ?: 0

    fun update(
        strip: ParallaxPlaneStrip,
        viewportPx: Int,
    ) {
        foreground = strip
        viewportExtent = viewportPx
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
}

private fun SubcomposeMeasureScope.measureParallaxStage(
    constraints: Constraints,
    params: StageLayoutParams,
    state: ParchmentState,
    resolver: ParallaxStageResolver,
    renderers: StageRenderers,
): MeasureResult {
    val size = resolveStageSize(constraints, params.isInspection)
    val fgStrip = ParallaxPlaneStrip(size.height, params.fgGapPx, params.fgEntries)
    val bgStrip = ParallaxPlaneStrip(size.height, params.bgGapPx, params.bgEntries)
    val stageSurface = ParallaxSurface(fgStrip, bgStrip, params.options)
    resolver.update(fgStrip, size.height)
    state.scrollEngine.updateBounds(fgStrip.maximumScroll)
    val pending = state.pendingTarget
    if (pending != null && fgStrip.entries.isNotEmpty()) {
        state.pendingTarget = null
        val idx = pending.index.coerceIn(0, fgStrip.entries.lastIndex)
        state.scrollEngine.setOffsetSilently(fgStrip.starts[idx] + pending.scrollOffset.toLong())
    }
    val offset = state.scrollEngine.offset
    val children = ArrayList<StagePlacedChild>()
    val bgPose = stageSurface.resolve(offset, renderers.reducedMotion)
    if (bgPose != null) {
        val bgSpec = PlaneMeasureSpec(bgStrip, bgPose, size, decorative = true)
        measurePlane(bgSpec, renderers.backgroundContent, children)
    }
    val fgSpec = PlaneMeasureSpec(fgStrip, ParallaxPoseResult(0, -offset, 0.0, false), size, decorative = false)
    val fgInfos = measurePlane(fgSpec, renderers.foregroundContent, children)
    val firstFg = fgInfos.firstOrNull()
    val info =
        ParchmentLayoutInfo(
            fgInfos,
            offset,
            offset + size.height.toLong(),
            fgStrip.entries.size,
            size,
            ParchmentAxisConfig(Orientation.Vertical),
        )
    state.applyMeasureResult(info, firstFg?.index ?: 0, 0, firstFg?.let { ParchmentAnchor(it.key, it.index, 0) })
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

internal class PlaneMeasureSpec(
    val strip: ParallaxPlaneStrip,
    val pose: ParallaxPoseResult,
    val viewport: IntSize,
    val decorative: Boolean,
    val layerId: Int = 0,
)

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

internal fun SubcomposeMeasureScope.measurePlane(
    spec: PlaneMeasureSpec,
    content: @Composable (Long) -> Unit,
    out: MutableList<StagePlacedChild>,
): List<ParchmentItemInfo> {
    val strip = spec.strip
    if (strip.entries.isEmpty() || spec.viewport.width <= 0 || spec.viewport.height <= 0) return emptyList()
    val origin = strip.starts[spec.pose.sceneIndex] - spec.pose.startPx
    val first = if (spec.pose.isolated) spec.pose.sceneIndex else 0
    val stop = if (spec.pose.isolated) spec.pose.sceneIndex + 1 else strip.entries.size
    val infos = ArrayList<ParchmentItemInfo>()
    for (index in first until stop) {
        val top = strip.starts[index] - origin
        val extent = strip.entries[index].heightPx
        val visible = top + extent + spec.pose.subpixel > 0.0 && top + spec.pose.subpixel < spec.viewport.height
        if (!spec.pose.isolated && !visible) continue
        val sceneId = strip.entries[index].id
        val slot = StageSlotKey(spec.decorative, sceneId, spec.layerId)
        val cell = subcompose(slot) { StageSceneBox(spec.decorative, sceneId, content) }.single()
        val placeable = cell.measure(Constraints.fixed(spec.viewport.width, extent))
        out.add(StagePlacedChild(placeable, top.toInt(), spec.pose.subpixel.toFloat()))
        infos.add(ParchmentItemInfo(index, sceneId, IntOffset(0, top.toInt()), IntSize(spec.viewport.width, extent)))
    }
    return infos
}

@Composable
private fun StageSceneBox(
    decorative: Boolean,
    sceneId: Long,
    content: @Composable (Long) -> Unit,
) {
    val modifier =
        if (decorative) {
            Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { hideFromAccessibility() }
        } else {
            Modifier
        }
    Box(modifier = modifier, propagateMinConstraints = true) { content(sceneId) }
}
