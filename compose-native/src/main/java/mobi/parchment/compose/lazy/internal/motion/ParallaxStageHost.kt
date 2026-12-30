// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnableItem
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Density
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.inputJump
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.core.ScrollSurfaceOptions
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.focus.BeyondBoundsNavigator
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.focus.ParchmentBeyondBoundsElement
import mobi.parchment.compose.lazy.internal.focus.parchmentItemFocusAndSemantics
import mobi.parchment.widget.adapterview.ParallaxOptions

internal class StageLayoutParams(
    @JvmField val foreground: StageForeground,
    @JvmField val bgEntries: List<ParallaxSceneEntry>,
    @JvmField val bgGapPx: Int,
    @JvmField val options: ParallaxOptions,
    @JvmField val isInspection: Boolean,
) {
    @JvmField var hingeBounds: ParchmentHingeBounds = ParchmentHingeBounds.None

    fun withHingeBounds(bounds: ParchmentHingeBounds): StageLayoutParams {
        hingeBounds = bounds
        return this
    }
}

internal class StageRenderers(
    @JvmField val reducedMotion: Boolean,
    @JvmField val backgroundContent: @Composable (Long) -> Unit,
    @JvmField val foregroundContent: @Composable (Long) -> Unit,
)

internal class PreparedParallaxLayer(
    @JvmField val layerId: Int,
    @JvmField val depthFactor: Float,
    @JvmField val entries: List<ParallaxSceneEntry>,
    @JvmField val gapPx: Int,
    @JvmField val content: @Composable (Long) -> Unit,
)

internal class MultiLayerStageParams(
    @JvmField val foreground: StageForeground,
    @JvmField val layers: List<PreparedParallaxLayer>,
    @JvmField val options: ParallaxOptions,
    @JvmField val isInspection: Boolean,
    @JvmField val reducedMotion: Boolean,
)

internal class StagePlacedChild(
    @JvmField val placeable: Placeable,
    @JvmField val y: Int,
    @JvmField val subpixel: Float,
    @JvmField val x: Int = 0,
)

@Composable
internal fun rememberStageResolver(
    state: ParchmentState,
    foreground: StageForeground,
): ParallaxStageResolver {
    val latest = rememberUpdatedState(foreground)
    return remember(state) { ParallaxStageResolver(state, latest) }
}

internal class ParallaxStageResolver(
    private val state: ParchmentState,
    private val latest: State<StageForeground>? = null,
) : ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    private var foreground: ParallaxPlaneStrip? by mutableStateOf(null)
    private var measured: StageForeground? = null
    private val pendingForeground: Boolean
        get() = latest != null && measured !== latest.value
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

    private var measuredCount by mutableIntStateOf(0)

    override val itemCount: Int
        get() = latest?.value?.entries?.size ?: measuredCount

    override val needsRemeasure: Boolean
        get() = pendingForeground

    override val scrollOffset: Long
        get() = state.scrollOffsetPixels

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

    override val isCircular: Boolean
        get() = false

    override val circularPeriod: Long
        get() = 0L

    val currentForegroundStrip: ParallaxPlaneStrip?
        get() = foreground

    val pendingFocusSceneIndex: Int
        get() = extraFocusIndex

    fun update(
        strip: ParallaxPlaneStrip,
        viewportPx: Int,
        source: StageForeground? = null,
    ) {
        measured = source
        foreground = strip
        measuredCount = strip.entries.size
        measuredViewportHeight = viewportPx
    }

    fun clearViewport(count: Int) {
        measured = null
        foreground = null
        measuredCount = count
        measuredViewportHeight = 0
    }

    override fun indexForKey(key: Any): Int =
        if (key is Long) {
            (latest?.value?.entries ?: foreground?.entries)?.indexOfFirst { it.id == key } ?: -1
        } else {
            -1
        }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        // A launch after composition can target an appended scene before the new strip is measured.
        if (pendingForeground) state.scrollEngine.host?.forceRemeasure()
        val strip = foreground
        return when {
            strip == null || pendingForeground -> null
            strip.entries.isEmpty() -> 0L
            else -> {
                val idx = index.coerceIn(0, strip.entries.lastIndex)
                (strip.starts[idx] + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
            }
        }
    }

    override fun scrollToIndex(position: Int): Boolean {
        val attached = state.scrollEngine.host != null && measuredViewportHeight > 0
        val inBounds = foreground != null && position in 0 until itemCount
        return attached && inBounds && state.inputJump(this, position)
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
        return FocusNav.runBeyondBoundsFocusSearch(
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

@Composable
internal fun Modifier.parchmentParallaxSurface(
    state: ParchmentState,
    resolver: ParallaxStageResolver,
    scrollOptions: ScrollSurfaceOptions,
    contentPadding: PaddingValues,
): Modifier {
    FocusNav.BindResolver(state, resolver)
    val withBeyond = this.then(ParchmentBeyondBoundsElement(resolver, Orientation.Vertical, reverseLayout = false))
    return with(FocusNav) {
        withBeyond
            .applyScrollSurface(
                state = state,
                contentPadding = contentPadding,
                options = scrollOptions,
            ).applySemantics(resolver)
    }
}

@Composable
internal fun rememberSceneEntries(
    scenes: ParchmentSceneList,
    density: Density,
): List<ParallaxSceneEntry> =
    remember(scenes, density) {
        scenes.scenes.map { spec ->
            ParallaxSceneEntry(spec.id, with(density) { spec.height.roundToPx().coerceAtLeast(1) })
        }
    }

@Composable
internal fun rememberPreparedLayers(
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

@Composable
internal fun StageSceneBox(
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
            val foreground = modifier.parchmentItemFocusAndSemantics(sceneId, index)
            Box(modifier = foreground, propagateMinConstraints = true) { content(sceneId) }
        }
    } else {
        Box(modifier = modifier, propagateMinConstraints = true) { content(sceneId) }
    }
}
