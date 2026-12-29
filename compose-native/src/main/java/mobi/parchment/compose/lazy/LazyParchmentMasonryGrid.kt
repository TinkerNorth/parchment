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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.core.ScrollSurfaceOptions
import mobi.parchment.compose.lazy.internal.layout.ParchmentLazyHost
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.widget.adapterview.ItemAspectRatios

/**
 * Native Compose staggered masonry grid backed by Parchment's zero-allocation `SpatialIndexEngine`
 * and [ItemAspectRatios], supporting fixed or adaptive lane breakpoints with anchor preservation
 * across width changes, zero-jump top prepend anchoring, 64-bit scrolling, and item animations.
 *
 * @param columns fixed or adaptive lane sizing strategy
 * @param aspectRatios [ItemAspectRatios] supplying width-to-height aspect ratios per position
 * @param modifier layout modifier applied to the masonry grid surface
 * @param state hoistable, saveable [ParchmentState] owning scroll position and reading anchor
 * @param contentPadding outer padding applied around masonry content
 * @param reverseLayout whether tiles are laid out and scrolled in reverse direction
 * @param horizontalSpacing nonnegative horizontal gap in `Dp` between adjacent columns
 * @param verticalSpacing nonnegative vertical gap in `Dp` between stacked tiles
 * @param flingBehavior fling physics applied after touch drags
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this grid
 * @param overscrollEffect edge overscroll effect
 * @param clipToPadding whether visible tiles are clipped inside [contentPadding]
 * @param prependAnchorPolicy policy governing scroll anchoring across top prepends
 * @param onPrepend optional callback invoked with [ParchmentPrependEvent] when a top prepend holds
 *   the viewport anchored to an existing item
 * @param content item builder DSL declaring keyed masonry items or snapshots
 */
@Composable
public fun LazyParchmentMasonryGrid(
    columns: ParchmentGridCells,
    aspectRatios: ItemAspectRatios,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    horizontalSpacing: Dp = 0.dp,
    verticalSpacing: Dp = 0.dp,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
    prependAnchorPolicy: ParchmentPrependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
    onPrepend: ((ParchmentPrependEvent) -> Unit)? = null,
    content: ParchmentPatternScope.() -> Unit,
) {
    require(horizontalSpacing >= 0.dp && verticalSpacing >= 0.dp) { "Masonry spacing must be nonnegative." }
    val density = LocalDensity.current
    val config =
        SpatialGridConfig(
            isMasonry = true,
            aspectRatios = aspectRatios,
            fixedLanes = if (columns is ParchmentGridCells.Fixed) columns.count else 0,
            minLaneOrTargetRowPx =
                if (columns is ParchmentGridCells.Adaptive) {
                    with(density) { columns.minSize.roundToPx().coerceAtLeast(1) }
                } else {
                    0
                },
            horizontalSpacingPx = with(density) { horizontalSpacing.roundToPx() },
            verticalSpacingPx = with(density) { verticalSpacing.roundToPx() },
        )
    SpatialGridLayout(
        config = config,
        modifier = modifier,
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = overscrollEffect,
        clipToPadding = clipToPadding,
        prependOptions = PrependAnchorOptions(prependAnchorPolicy, onPrepend),
        content = content,
    )
}

/**
 * Native Compose justified photo grid backed by Parchment's Knuth-Plass `SpatialIndexEngine` and
 * [ItemAspectRatios], preserving the reading anchor across resizes, zero-jump top prepends, and
 * incremental appends.
 *
 * @param targetRowHeight positive preferred row height in `Dp`
 * @param aspectRatios [ItemAspectRatios] supplying width-to-height aspect ratios per position
 * @param modifier layout modifier applied to the justified grid surface
 * @param state hoistable, saveable [ParchmentState] owning scroll position and reading anchor
 * @param contentPadding outer padding applied around justified grid content
 * @param reverseLayout whether tiles are laid out and scrolled in reverse direction
 * @param spacing nonnegative gap in `Dp` between adjacent tiles and rows
 * @param flingBehavior fling physics applied after touch drags
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this grid
 * @param overscrollEffect edge overscroll effect
 * @param clipToPadding whether visible tiles are clipped inside [contentPadding]
 * @param prependAnchorPolicy policy governing scroll anchoring across top prepends
 * @param onPrepend optional callback invoked with [ParchmentPrependEvent] when a top prepend holds
 *   the viewport anchored to an existing item
 * @param content item builder DSL declaring keyed justified items or snapshots
 */
@Composable
public fun LazyParchmentJustifiedGrid(
    targetRowHeight: Dp,
    aspectRatios: ItemAspectRatios,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    spacing: Dp = 0.dp,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
    prependAnchorPolicy: ParchmentPrependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
    onPrepend: ((ParchmentPrependEvent) -> Unit)? = null,
    content: ParchmentPatternScope.() -> Unit,
) {
    require(targetRowHeight > 0.dp) { "Justified targetRowHeight must be positive." }
    require(spacing >= 0.dp) { "Justified spacing must be nonnegative." }
    val density = LocalDensity.current
    val gapPx = with(density) { spacing.roundToPx() }
    val config =
        SpatialGridConfig(
            isMasonry = false,
            aspectRatios = aspectRatios,
            fixedLanes = 0,
            minLaneOrTargetRowPx = with(density) { targetRowHeight.roundToPx().coerceAtLeast(1) },
            horizontalSpacingPx = gapPx,
            verticalSpacingPx = gapPx,
        )
    SpatialGridLayout(
        config = config,
        modifier = modifier,
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = overscrollEffect,
        clipToPadding = clipToPadding,
        prependOptions = PrependAnchorOptions(prependAnchorPolicy, onPrepend),
        content = content,
    )
}

@Composable
private fun SpatialGridLayout(
    config: SpatialGridConfig,
    modifier: Modifier,
    state: ParchmentState,
    contentPadding: PaddingValues,
    reverseLayout: Boolean,
    flingBehavior: FlingBehavior,
    userScrollEnabled: Boolean,
    overscrollEffect: OverscrollEffect?,
    clipToPadding: Boolean,
    prependOptions: PrependAnchorOptions,
    content: ParchmentPatternScope.() -> Unit,
) {
    val isInspection = LocalInspectionMode.current
    val coroutineScope = rememberCoroutineScope()
    val graphicsContext = LocalGraphicsContext.current
    val motionScale = coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val animationsDisabled = isInspection || motionScale == 0f
    val latestContent = rememberUpdatedState(content)
    val providerState =
        remember(latestContent, state) {
            derivedStateOf { PatternItemProvider.collect(state.pinnedItems, latestContent.value) }
        }
    val controller =
        remember(state, providerState) {
            SpatialGridController(state, providerState, coroutineScope, graphicsContext)
        }
    val flags =
        SpatialGridFlags(
            contentPadding = contentPadding,
            reverseLayout = reverseLayout,
            clipToPadding = clipToPadding,
            isInspection = isInspection,
            animationsDisabled = animationsDisabled,
            prependOptions = prependOptions,
        )
    controller.sync(config, flags)

    val scrollOptions =
        ScrollSurfaceOptions(
            Orientation.Vertical,
            reverseLayout,
            flingBehavior,
            userScrollEnabled,
            overscrollEffect,
            clipToPadding,
        )
    ParchmentLazyHost(state, controller, modifier, contentPadding, scrollOptions)
}
