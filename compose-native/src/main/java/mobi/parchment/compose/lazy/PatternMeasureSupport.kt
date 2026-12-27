// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.gridpatternview.PatternViewportSurface
import mobi.parchment.widget.adapterview.gridpatternview.PatternVisibleTile

private const val DEFAULT_PREVIEW_WIDTH_DP = 360
private const val DEFAULT_PREVIEW_HEIGHT_DP = 640

internal class PatternLayoutFlags(
    val reverseLayout: Boolean,
    val clipToPadding: Boolean,
    val circular: Boolean = false,
)

internal class PatternLayoutConfig(
    val pattern: ParchmentPattern,
    val spacingPx: Int,
    val ratio: Float,
    val contentPadding: PaddingValues,
    val flags: PatternLayoutFlags,
) {
    val reverseLayout: Boolean
        get() = flags.reverseLayout

    val clipToPadding: Boolean
        get() = flags.clipToPadding

    val circular: Boolean
        get() = flags.circular

    fun matchesLayout(other: PatternLayoutConfig): Boolean =
        pattern == other.pattern &&
            spacingPx == other.spacingPx &&
            ratio == other.ratio &&
            contentPadding == other.contentPadding &&
            reverseLayout == other.reverseLayout &&
            clipToPadding == other.clipToPadding &&
            circular == other.circular
}

internal class MeasuredTilePlacement(
    val key: Long,
    val placeable: Placeable,
    val offset: IntOffset,
    val extraPlaceables: List<Placeable>? = null,
)

internal class SafeMeasuredContent(
    val primary: Placeable?,
    val extras: List<Placeable>?,
    val width: Int,
    val height: Int,
    val animationSpec: ParchmentItemAnimationSpec?,
) {
    companion object {
        val Empty: SafeMeasuredContent = SafeMeasuredContent(null, null, 0, 0, null)

        fun fromMeasurables(
            measurables: List<Measurable>,
            constraints: Constraints,
        ): SafeMeasuredContent =
            when (measurables.size) {
                0 -> Empty
                1 -> {
                    val placeable = measurables[0].measure(constraints)
                    SafeMeasuredContent(
                        primary = placeable,
                        extras = null,
                        width = placeable.width,
                        height = placeable.height,
                        animationSpec = placeable.parentData as? ParchmentItemAnimationSpec,
                    )
                }
                else -> measureMultiple(measurables, constraints)
            }

        private fun measureMultiple(
            measurables: List<Measurable>,
            constraints: Constraints,
        ): SafeMeasuredContent {
            val first = measurables[0].measure(constraints)
            val extras = ArrayList<Placeable>(measurables.size - 1)
            var maxW = first.width
            var maxH = first.height
            var spec = first.parentData as? ParchmentItemAnimationSpec
            for (index in 1 until measurables.size) {
                val placeable = measurables[index].measure(constraints)
                extras.add(placeable)
                if (placeable.width > maxW) maxW = placeable.width
                if (placeable.height > maxH) maxH = placeable.height
                if (spec == null) {
                    spec = placeable.parentData as? ParchmentItemAnimationSpec
                }
            }
            return SafeMeasuredContent(first, extras, maxW, maxH, spec)
        }
    }
}

internal class ViewportAxis(
    val orientation: Orientation,
    val reverseLayout: Boolean,
    val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
)

internal fun LazyLayoutMeasureScope.measureItemSafely(
    position: Int,
    constraints: Constraints,
): SafeMeasuredContent = SafeMeasuredContent.fromMeasurables(compose(position), constraints)

internal fun Placeable.PlacementScope.placeMeasuredTiles(
    placed: List<MeasuredTilePlacement>,
    animator: ParchmentItemAnimator,
) {
    if (!animator.hasActiveAnimations) {
        for (i in placed.indices) {
            val item = placed[i]
            val z = resolvePlacedZIndex(item.placeable)
            item.placeable.place(item.offset, zIndex = z)
            val extras = item.extraPlaceables ?: continue
            for (j in extras.indices) {
                extras[j].place(item.offset, zIndex = z)
            }
        }
        return
    }
    val revision = animator.frameRevision
    check(revision >= 0)
    for (i in placed.indices) {
        val item = placed[i]
        val z = resolvePlacedZIndex(item.placeable)
        val animated = animator.placementFor(item.key, item.offset)
        val layer = animated.layer
        if (layer != null) {
            layer.alpha = animated.alpha
            item.placeable.placeWithLayer(animated.offset, layer, zIndex = z)
        } else if (animated.alpha < 1f) {
            item.placeable.placeWithLayer(animated.offset, zIndex = z) { alpha = animated.alpha }
        } else {
            item.placeable.place(animated.offset, zIndex = z)
        }
        val extras = item.extraPlaceables ?: continue
        for (index in extras.indices) {
            val extra = extras[index]
            if (animated.alpha < 1f) {
                extra.placeWithLayer(animated.offset, zIndex = z) { alpha = animated.alpha }
            } else {
                extra.place(animated.offset, zIndex = z)
            }
        }
    }
}

internal class PlacementContext(
    val vertical: Boolean,
    val reverseLayout: Boolean,
    val layoutDirection: LayoutDirection,
    val viewportSize: IntSize,
    val padding: ResolvedContentPadding,
    val clipToPadding: Boolean,
) {
    val mirrorHorizontal: Boolean = (layoutDirection == LayoutDirection.Rtl) xor reverseLayout

    fun tileOffset(slot: PatternVisibleTile): IntOffset {
        val mainCoord = if (clipToPadding) slot.mainEdge + padding.beforePx else slot.mainEdge
        return if (vertical) {
            val x =
                if (layoutDirection == LayoutDirection.Rtl) {
                    viewportSize.width - padding.crossStartPx - slot.crossEdge - slot.width
                } else {
                    padding.crossStartPx + slot.crossEdge
                }
            val y = if (reverseLayout) viewportSize.height - mainCoord - slot.height else mainCoord
            IntOffset(x, y)
        } else {
            val x = if (mirrorHorizontal) viewportSize.width - mainCoord - slot.width else mainCoord
            val y = padding.crossStartPx + slot.crossEdge
            IntOffset(x, y)
        }
    }

    fun scrollShift(scrollDelta: Long): IntOffset {
        val clamped = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        return if (vertical) {
            IntOffset(0, if (reverseLayout) clamped else -clamped)
        } else {
            IntOffset(if (mirrorHorizontal) clamped else -clamped, 0)
        }
    }
}

internal fun isSurfaceReusable(
    existing: PatternViewportSurface,
    surfacePattern: ParchmentPattern?,
    config: PatternLayoutConfig,
    itemCount: Int,
    breadth: Int,
): Boolean {
    if (surfacePattern != config.pattern) return false
    val geometryMatches = existing.breadth == breadth && existing.spacing == config.spacingPx
    return geometryMatches && existing.itemCount == itemCount && existing.ratio == config.ratio
}

internal fun restorePendingOrAnchor(
    state: ParchmentState,
    provider: PatternItemProvider,
    window: PatternViewportSurface,
    reusable: Boolean,
) {
    val pending = state.pendingTarget
    if (pending != null) {
        state.pendingTarget = null
        state.scrollEngine.setOffsetSilently(window.tileStart(pending.index) + pending.scrollOffset.toLong())
    } else if (!reusable) {
        if (provider.itemCount == 0) {
            state.scrollEngine.setOffsetSilently(0L)
            state.anchor = null
        } else {
            val savedAnchor = state.anchor
            val resolved = savedAnchor?.positionIn(provider)
            if (savedAnchor != null && resolved != null && resolved >= 0) {
                state.scrollEngine.setOffsetSilently(window.tileStart(resolved) - savedAnchor.edgeFromPadding.toLong())
            }
        }
    }
}

internal fun recordLayoutState(
    state: ParchmentState,
    provider: PatternItemProvider,
    tiles: List<PatternVisibleTile>,
    infos: List<ParchmentItemInfo>,
    placement: PlacementContext,
) {
    val firstTile = tiles.firstOrNull()
    val firstEdgeFromPadding =
        if (firstTile != null) {
            val mainCoord =
                if (placement.clipToPadding) {
                    firstTile.mainEdge + placement.padding.beforePx
                } else {
                    firstTile.mainEdge
                }
            mainCoord - placement.padding.beforePx
        } else {
            0
        }
    val anchor =
        firstTile?.let { tile ->
            ParchmentAnchor(provider.idAt(tile.position), tile.position, firstEdgeFromPadding)
        }
    val orientation = if (placement.vertical) Orientation.Vertical else Orientation.Horizontal
    val viewportMain = if (placement.vertical) placement.viewportSize.height else placement.viewportSize.width
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = infos,
            viewportStartOffset = state.scrollEngine.offset,
            viewportEndOffset = state.scrollEngine.offset + viewportMain.toLong(),
            totalItemsCount = provider.itemCount,
            viewportSize = placement.viewportSize,
            axisConfig =
                ParchmentAxisConfig(
                    orientation = orientation,
                    reverseLayout = placement.reverseLayout,
                    beforeContentPadding = placement.padding.beforePx,
                    afterContentPadding = placement.padding.afterPx,
                ),
        )
    state.applyMeasureResult(
        info = info,
        firstIndex = firstTile?.position ?: 0,
        firstOffset = (-firstEdgeFromPadding).coerceAtLeast(0),
        nextAnchor = anchor,
    )
}

internal fun LazyLayoutMeasureScope.resolveViewportSize(
    constraints: Constraints,
    isInspection: Boolean,
): IntSize {
    if (!isInspection) {
        require(constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
            "LazyParchmentPattern requires bounded width and height constraints."
        }
        return IntSize(constraints.maxWidth, constraints.maxHeight)
    }
    val width =
        if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            DEFAULT_PREVIEW_WIDTH_DP.dp.roundToPx().coerceAtLeast(constraints.minWidth)
        }
    val height =
        if (constraints.hasBoundedHeight) {
            constraints.maxHeight
        } else {
            DEFAULT_PREVIEW_HEIGHT_DP.dp.roundToPx().coerceAtLeast(constraints.minHeight)
        }
    return IntSize(width, height)
}

internal fun buildEmptyInfo(
    config: PatternLayoutConfig,
    padding: ResolvedContentPadding,
    viewportSize: IntSize,
): ParchmentLayoutInfo =
    ParchmentLayoutInfo(
        visibleItemsInfo = emptyList(),
        viewportStartOffset = 0L,
        viewportEndOffset = 0L,
        totalItemsCount = 0,
        viewportSize = viewportSize,
        axisConfig =
            ParchmentAxisConfig(
                orientation = config.pattern.orientation,
                reverseLayout = config.reverseLayout,
                beforeContentPadding = padding.beforePx,
                afterContentPadding = padding.afterPx,
            ),
    )

internal fun isBeyondViewport(
    bounds: Rect,
    axis: ViewportAxis,
    viewportExtent: Int,
    forward: Boolean,
): Boolean {
    val vertical = axis.orientation == Orientation.Vertical
    val leading = if (vertical) bounds.top else bounds.left
    val trailing = if (vertical) bounds.bottom else bounds.right
    val rtlHorizontal = !vertical && axis.layoutDirection == LayoutDirection.Rtl
    val inverted = axis.reverseLayout xor rtlHorizontal
    val physicalForward = if (inverted) !forward else forward
    return if (physicalForward) leading >= viewportExtent else trailing <= 0f
}

internal fun queryCircularPatternTiles(
    window: PatternViewportSurface,
    period: Long,
    queryOffset: Long,
    queryExtent: Int,
): List<PatternVisibleTile> {
    val valid = queryExtent > 0 && window.itemCount > 0 && period > 0L
    if (!valid) return emptyList()
    val wrapped = wrapCircularPosition(queryOffset, period)
    val primary = window.visible(wrapped, queryExtent)
    val overflow = (wrapped + queryExtent.toLong() - period).toInt()
    val seamTiles = if (overflow > 0) window.visible(0L, overflow) else emptyList()
    return if (seamTiles.isEmpty()) {
        primary
    } else {
        val seen = HashSet<Int>(primary.size + seamTiles.size)
        val merged = ArrayList<PatternVisibleTile>(primary.size + seamTiles.size)
        for (tile in primary) {
            seen.add(tile.position)
            merged.add(tile)
        }
        val seamShift = (period - wrapped).toInt()
        for (tile in seamTiles) {
            if (seen.add(tile.position)) {
                val shifted =
                    PatternVisibleTile(
                        position = tile.position,
                        width = tile.width,
                        height = tile.height,
                        mainEdge = tile.mainEdge + seamShift,
                        crossEdge = tile.crossEdge,
                    )
                merged.add(shifted)
            }
        }
        merged
    }
}

internal fun appendFocusTiles(
    visible: List<PatternVisibleTile>,
    window: PatternViewportSurface,
    queryOffset: Long,
    extraFocusEdge: Long?,
): List<PatternVisibleTile> {
    val extra = if (extraFocusEdge != null) window.visible(extraFocusEdge, 1) else emptyList()
    if (extraFocusEdge == null || extra.isEmpty()) return visible
    val seen = HashSet<Int>(visible.size + extra.size)
    val merged = ArrayList<PatternVisibleTile>(visible.size + extra.size)
    for (slot in visible) {
        seen.add(slot.position)
        merged.add(slot)
    }
    for (slot in extra) {
        if (seen.add(slot.position)) {
            val adjustedMain = (extraFocusEdge - queryOffset + slot.mainEdge.toLong()).toInt()
            merged.add(PatternVisibleTile(slot.position, slot.width, slot.height, adjustedMain, slot.crossEdge))
        }
    }
    return merged
}
