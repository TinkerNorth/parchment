// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.getScrollViewportLength
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.indexForKey
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.scrollByOffset
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ItemAnimationPlacement
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentItemAnimator
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.extractItemAnimationSpec
import mobi.parchment.compose.lazy.extractZIndexProvider
import mobi.parchment.compose.lazy.interruptForInput

private const val SEMANTICS_HASH_MULTIPLIER = 31

internal object ParchmentA11y {
    fun string(
        resources: Resources?,
        @StringRes resId: Int,
        fallback: String,
    ): String =
        if (resources != null) {
            runCatching { resources.getString(resId) }.getOrDefault(fallback)
        } else {
            fallback
        }

    fun formattedString(
        resources: Resources?,
        @StringRes resId: Int,
        firstArg: Int,
        secondArg: Int,
        fallback: String,
    ): String =
        if (resources != null) {
            runCatching { resources.getString(resId, firstArg, secondArg) }.getOrDefault(fallback)
        } else {
            fallback
        }

    fun quantityString(
        resources: Resources?,
        @PluralsRes resId: Int,
        quantity: Int,
        fallback: String,
    ): String =
        if (resources != null) {
            runCatching { resources.getQuantityString(resId, quantity, quantity) }.getOrDefault(fallback)
        } else {
            fallback
        }
}

@JvmDefaultWithoutCompatibility
internal interface ParchmentSemantics {
    val scrollHostState: ParchmentState
    val orientation: Orientation
    val reverseLayout: Boolean
    val lineCount: Int
    val itemCount: Int
        get() = lineCount
    val breadthUnits: Int
    val viewportExtent: Int
    val scrollOffset: Long
    val maxScrollOffset: Long
    val isCircular: Boolean
        get() = false
    val circularPeriod: Long
        get() = 0L

    fun collectionItemInfo(index: Int): CollectionItemInfo =
        if (orientation == Orientation.Vertical) {
            CollectionItemInfo(index, 1, 0, 1)
        } else {
            CollectionItemInfo(0, 1, index, 1)
        }

    fun isHeading(index: Int): Boolean = false

    fun onFocusedItemRemoved() = Unit

    fun indexForKey(key: Any): Int

    fun scrollToIndex(position: Int): Boolean
}

internal val ParchmentSemantics.pageExtent: Int
    get() {
        val extent = viewportExtent
        val axis = scrollHostState.layoutInfo.axisConfig
        return if (axis.clipToPadding && extent > 0) {
            (extent - axis.beforeContentPadding - axis.afterContentPadding).coerceAtLeast(0)
        } else {
            extent
        }
    }

internal val ParchmentSemantics.acceptsInput: Boolean
    get() =
        scrollHostState.scrollMutations.interruptible &&
            (this !is ScrollTargetResolver || scrollHostState.targetResolver === this)

internal fun ParchmentSemantics.scrollFromInput(
    delta: Float,
    byPage: Boolean,
): Float {
    val state = scrollHostState
    // Page keys already refreshed the surface before checking its directional bounds.
    val ready = acceptsInput && (byPage || state.refreshForInput())
    val possible = if (delta > 0f) state.canScrollForward else state.canScrollBackward
    if (!ready || !possible || !acceptsInput) return 0f
    return if (state.interruptForInput(jump = false) && acceptsInput) state.scrollEngine.consume(delta, byPage) else 0f
}

internal object SemanticsCore {
    fun resolveCircularSemanticsPeriod(surface: ParchmentSemantics): Long {
        val explicit = surface.circularPeriod
        val maxOffset = surface.maxScrollOffset
        val cycles = CircularVirtualSpace.CIRCULAR_EPOCH_CYCLES
        return when {
            explicit > 0L -> explicit
            maxOffset <= 0L -> 0L
            maxOffset >= cycles -> (maxOffset / cycles).coerceAtLeast(1L)
            else -> maxOffset
        }
    }

    fun createScrollAxisRange(
        surface: ParchmentSemantics,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        isCircular: Boolean = surface.isCircular,
    ): ScrollAxisRange = createScrollAxisRange(surface, layoutDirection) { isCircular }

    internal fun createScrollAxisRange(
        surface: ParchmentSemantics,
        layoutDirection: LayoutDirection,
        circularProvider: () -> Boolean,
    ): ScrollAxisRange {
        val reverseScrolling =
            CircularVirtualSpace.isEffectiveReverseScrolling(
                orientation = surface.orientation,
                reverseLayout = surface.reverseLayout,
                layoutDirection = layoutDirection,
            )
        return ScrollAxisRange(
            value = {
                if (circularProvider()) {
                    val period = resolveCircularSemanticsPeriod(surface)
                    if (period > 0L) {
                        CircularVirtualSpace.wrapCircularPosition(surface.scrollOffset, period).toFloat()
                    } else {
                        0f
                    }
                } else {
                    surface.scrollOffset.toFloat()
                }
            },
            maxValue = {
                if (circularProvider()) {
                    resolveCircularSemanticsPeriod(surface).toFloat()
                } else {
                    surface.maxScrollOffset.toFloat()
                }
            },
            reverseScrolling = reverseScrolling,
        )
    }

    fun scrollSurfaceByDelta(
        surface: ParchmentSemantics,
        x: Float,
        y: Float,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ): Boolean {
        val raw = if (surface.orientation == Orientation.Vertical) y else x
        if (!raw.isFinite() || raw == 0f) return false
        val effectiveReverse =
            CircularVirtualSpace.isEffectiveReverseScrolling(
                surface.orientation,
                surface.reverseLayout,
                layoutDirection,
            )
        val signed = if (effectiveReverse) -raw else raw
        val consumed = surface.scrollFromInput(signed, byPage = false)
        return consumed != 0f
    }

    suspend fun scrollSurfaceByOffset(
        surface: ParchmentSemantics,
        delta: Offset,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ): Offset {
        val vertical = surface.orientation == Orientation.Vertical
        val raw = if (vertical) delta.y else delta.x
        if (!raw.isFinite() || raw == 0f || !surface.acceptsInput) return Offset.Zero
        val effectiveReverse =
            CircularVirtualSpace.isEffectiveReverseScrolling(
                surface.orientation,
                surface.reverseLayout,
                layoutDirection,
            )
        val signed = if (effectiveReverse) -raw else raw
        var consumedSigned = 0f
        surface.scrollHostState.scroll {
            consumedSigned = scrollBy(signed)
        }
        val consumedLogical = if (effectiveReverse) -consumedSigned else consumedSigned
        return if (vertical) Offset(0f, consumedLogical) else Offset(consumedLogical, 0f)
    }

    fun Modifier.parchmentSemanticsOnly(
        surface: ParchmentSemantics,
        layoutDirection: LayoutDirection? = null,
        isCircular: Boolean? = null,
    ): Modifier =
        this.then(
            ParchmentSemanticsElement(
                surface = surface,
                orientation = surface.orientation,
                reverseLayout = surface.reverseLayout,
                circular = isCircular ?: surface.isCircular,
                explicitLayoutDirection = layoutDirection,
                explicitCircular = isCircular,
            ),
        )
}

private class ParchmentSemanticsElement(
    private val surface: ParchmentSemantics,
    private val orientation: Orientation,
    private val reverseLayout: Boolean,
    private val circular: Boolean,
    private val explicitLayoutDirection: LayoutDirection?,
    private val explicitCircular: Boolean?,
) : ModifierNodeElement<ParchmentSemanticsNode>() {
    override fun create(): ParchmentSemanticsNode =
        ParchmentSemanticsNode(
            surface = surface,
            explicitLayoutDirection = explicitLayoutDirection,
            explicitCircular = explicitCircular,
        ).also {
            it.lastOrientation = orientation
            it.lastReverseLayout = reverseLayout
            it.lastCircular = circular
        }

    override fun update(node: ParchmentSemanticsNode) {
        val surfaceChanged =
            node.surface !== surface ||
                node.explicitLayoutDirection != explicitLayoutDirection ||
                node.explicitCircular != explicitCircular
        val configChanged =
            node.lastOrientation != orientation ||
                node.lastReverseLayout != reverseLayout ||
                node.lastCircular != circular
        node.surface = surface
        node.lastOrientation = orientation
        node.lastReverseLayout = reverseLayout
        node.lastCircular = circular
        node.explicitLayoutDirection = explicitLayoutDirection
        node.explicitCircular = explicitCircular
        if (surfaceChanged || configChanged) {
            node.invalidateSemantics()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentSemantics"
        properties["orientation"] = orientation
        properties["reverseLayout"] = reverseLayout
        properties["isCircular"] = circular
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentSemanticsElement) return false
        return surface == other.surface &&
            orientation == other.orientation &&
            reverseLayout == other.reverseLayout &&
            circular == other.circular &&
            explicitLayoutDirection == other.explicitLayoutDirection &&
            explicitCircular == other.explicitCircular
    }

    override fun hashCode(): Int {
        var result = surface.hashCode()
        result = SEMANTICS_HASH_MULTIPLIER * result + orientation.hashCode()
        result = SEMANTICS_HASH_MULTIPLIER * result + reverseLayout.hashCode()
        result = SEMANTICS_HASH_MULTIPLIER * result + circular.hashCode()
        result = SEMANTICS_HASH_MULTIPLIER * result + (explicitLayoutDirection?.hashCode() ?: 0)
        return SEMANTICS_HASH_MULTIPLIER * result + (explicitCircular?.hashCode() ?: 0)
    }
}

internal class ParchmentSemanticsNode(
    var surface: ParchmentSemantics,
    var explicitLayoutDirection: LayoutDirection?,
    var explicitCircular: Boolean?,
) : Modifier.Node(),
    SemanticsModifierNode {
    var lastOrientation: Orientation = surface.orientation
    var lastReverseLayout: Boolean = surface.reverseLayout
    var lastCircular: Boolean = explicitCircular ?: surface.isCircular

    override fun SemanticsPropertyReceiver.applySemantics() {
        val resolvedDirection = explicitLayoutDirection ?: requireLayoutDirection()
        isTraversalGroup = true
        val vertical = surface.orientation == Orientation.Vertical
        collectionInfo =
            if (vertical) {
                CollectionInfo(rowCount = surface.lineCount, columnCount = surface.breadthUnits)
            } else {
                CollectionInfo(rowCount = surface.breadthUnits, columnCount = surface.lineCount)
            }
        val axisRange =
            SemanticsCore.createScrollAxisRange(
                surface = surface,
                layoutDirection = resolvedDirection,
                circularProvider = { explicitCircular ?: surface.isCircular },
            )
        if (vertical) {
            verticalScrollAxisRange = axisRange
        } else {
            horizontalScrollAxisRange = axisRange
        }
        getScrollViewportLength { surface.pageExtent.toFloat() }
        indexForKey { key -> surface.indexForKey(key) }
        scrollToIndex { position -> surface.scrollToIndex(position) }
        scrollBy { x, y ->
            val currentDirection =
                explicitLayoutDirection ?: if (isAttached) requireLayoutDirection() else resolvedDirection
            SemanticsCore.scrollSurfaceByDelta(surface, x, y, currentDirection)
        }
        scrollByOffset { delta ->
            val currentDirection =
                explicitLayoutDirection ?: if (isAttached) requireLayoutDirection() else resolvedDirection
            SemanticsCore.scrollSurfaceByOffset(surface, delta, currentDirection)
        }
    }
}

internal class MeasuredTilePlacement(
    @JvmField val key: Long,
    @JvmField val placeable: Placeable,
    val offset: IntOffset,
    @JvmField val extraPlaceables: List<Placeable>? = null,
)

internal class SafeMeasuredContent(
    @JvmField val primary: Placeable?,
    @JvmField val extras: List<Placeable>?,
    @JvmField val width: Int,
    @JvmField val height: Int,
    @JvmField val animationSpec: ParchmentItemAnimationSpec?,
)

internal object LayoutPlacementCore {
    private const val DEFAULT_PREVIEW_WIDTH_DP = 360
    private const val DEFAULT_PREVIEW_HEIGHT_DP = 640
    val EmptyMeasuredContent: SafeMeasuredContent = SafeMeasuredContent(null, null, 0, 0, null)
    val EmptyIntArray: IntArray = IntArray(0)

    fun resolveContentPadding(
        density: Density,
        paddingValues: PaddingValues,
        orientation: Orientation,
        layoutDirection: LayoutDirection,
        reverseLayout: Boolean,
    ): ResolvedContentPadding =
        with(density) {
            val topPx = paddingValues.calculateTopPadding().roundToPx().coerceAtLeast(0)
            val bottomPx = paddingValues.calculateBottomPadding().roundToPx().coerceAtLeast(0)
            val startPx = paddingValues.calculateStartPadding(layoutDirection).roundToPx().coerceAtLeast(0)
            val endPx = paddingValues.calculateEndPadding(layoutDirection).roundToPx().coerceAtLeast(0)
            if (orientation == Orientation.Vertical) {
                ResolvedContentPadding(
                    beforePx = if (reverseLayout) bottomPx else topPx,
                    afterPx = if (reverseLayout) topPx else bottomPx,
                    crossStartPx = startPx,
                    crossEndPx = endPx,
                )
            } else {
                ResolvedContentPadding(
                    beforePx = if (reverseLayout) endPx else startPx,
                    afterPx = if (reverseLayout) startPx else endPx,
                    crossStartPx = topPx,
                    crossEndPx = bottomPx,
                )
            }
        }

    fun measureItemSafely(
        scope: LazyLayoutMeasureScope,
        position: Int,
        constraints: Constraints,
    ): SafeMeasuredContent {
        val measurables = scope.compose(position)
        return when (measurables.size) {
            0 -> EmptyMeasuredContent
            1 -> {
                val placeable = measurables[0].measure(constraints)
                if ((placeable.parentData as? ParchmentItemMeasure)?.empty == true) return EmptyMeasuredContent
                SafeMeasuredContent(
                    primary = placeable,
                    extras = null,
                    width = placeable.width,
                    height = placeable.height,
                    animationSpec = extractItemAnimationSpec(placeable.parentData),
                )
            }
            else -> measureMultiple(measurables, constraints)
        }
    }

    fun measureMultiple(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): SafeMeasuredContent {
        val first = measurables[0].measure(constraints)
        val extras = ArrayList<Placeable>(measurables.size - 1)
        var maxW = first.width
        var maxH = first.height
        var spec = extractItemAnimationSpec(first.parentData)
        for (index in 1 until measurables.size) {
            val placeable = measurables[index].measure(constraints)
            extras.add(placeable)
            if (placeable.width > maxW) maxW = placeable.width
            if (placeable.height > maxH) maxH = placeable.height
            if (spec == null) {
                spec = extractItemAnimationSpec(placeable.parentData)
            }
        }
        return SafeMeasuredContent(first, extras, maxW, maxH, spec)
    }

    fun resolveViewportSize(
        scope: LazyLayoutMeasureScope,
        constraints: Constraints,
        isInspection: Boolean,
    ): IntSize =
        with(scope) {
            if (!isInspection) {
                require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
                    "Parchment lazy layout requires bounded width and height constraints."
                }
                IntSize(constraints.maxWidth, constraints.maxHeight)
            } else {
                val width =
                    if (constraints.hasBoundedWidth) {
                        constraints.maxWidth
                    } else {
                        DEFAULT_PREVIEW_WIDTH_DP.dp.roundToPx()
                    }
                val height =
                    if (constraints.hasBoundedHeight) {
                        constraints.maxHeight
                    } else {
                        DEFAULT_PREVIEW_HEIGHT_DP.dp.roundToPx()
                    }
                constraints.constrainPackedSize(width, height)
            }
        }

    fun resolvePlacedZIndex(
        placeable: Placeable,
        baseZIndex: Float = 0f,
    ): Float {
        val dynamicZ = extractZIndexProvider(placeable.parentData)?.resolveZIndex() ?: 0f
        return baseZIndex + dynamicZ
    }

    fun placeAnimatedItems(
        scope: Placeable.PlacementScope,
        placed: List<MeasuredTilePlacement>,
        animator: ParchmentItemAnimator,
    ) {
        if (!animator.hasActiveAnimations) {
            placeUnanimatedBatch(scope, placed)
        } else {
            val revision = animator.frameRevision
            check(revision >= 0)
            placeAnimatedBatch(scope, placed, animator)
        }
    }

    private fun placeUnanimatedBatch(
        scope: Placeable.PlacementScope,
        placed: List<MeasuredTilePlacement>,
    ) = with(scope) {
        for (index in placed.indices) {
            val item = placed[index]
            val z = resolvePlacedZIndex(item.placeable)
            item.placeable.place(item.offset, zIndex = z)
            val extras = item.extraPlaceables ?: continue
            for (i in extras.indices) {
                extras[i].place(item.offset, zIndex = z)
            }
        }
    }

    private fun placeAnimatedBatch(
        scope: Placeable.PlacementScope,
        placed: List<MeasuredTilePlacement>,
        animator: ParchmentItemAnimator,
    ) = with(scope) {
        for (index in placed.indices) {
            val item = placed[index]
            val z = resolvePlacedZIndex(item.placeable)
            val animated = animator.placementFor(item.key, item.offset)
            placeSingleAnimated(this, item.placeable, animated, z)
            val extras = item.extraPlaceables ?: continue
            for (i in extras.indices) {
                placeExtraAnimated(this, extras[i], animated, z)
            }
        }
    }

    fun placeSingleAnimated(
        scope: Placeable.PlacementScope,
        placeable: Placeable,
        animated: ItemAnimationPlacement,
        zIndex: Float,
    ) = with(scope) {
        val layer = animated.layer
        if (layer != null) {
            layer.alpha = animated.alpha
            placeable.placeWithLayer(animated.offset, layer, zIndex = zIndex)
        } else if (animated.alpha < 1f) {
            placeable.placeWithLayer(animated.offset, zIndex = zIndex) { alpha = animated.alpha }
        } else {
            placeable.place(animated.offset, zIndex = zIndex)
        }
    }

    fun placeExtraAnimated(
        scope: Placeable.PlacementScope,
        placeable: Placeable,
        animated: ItemAnimationPlacement,
        zIndex: Float,
    ) = with(scope) {
        if (animated.alpha < 1f) {
            placeable.placeWithLayer(animated.offset, zIndex = zIndex) { alpha = animated.alpha }
        } else {
            placeable.place(animated.offset, zIndex = zIndex)
        }
    }
}
