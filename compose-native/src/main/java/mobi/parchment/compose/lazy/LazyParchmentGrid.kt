// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup

/**
 * Native Compose fixed or adaptive multi-lane grid backed by Parchment's `GridLaneSizing` and
 * `GridSpanIndex`, supporting variable item spans, anchor preservation across width breakpoints,
 * zero-jump top prepend anchoring, 64-bit scrolling, and item animations.
 *
 * @param columns fixed or adaptive lane sizing strategy
 * @param modifier layout modifier applied to the grid surface
 * @param state hoistable, saveable [ParchmentState] owning scroll position and reading anchor
 * @param contentPadding outer padding applied around grid content
 * @param reverseLayout whether grid rows are laid out and scrolled in reverse direction
 * @param verticalSpacing nonnegative vertical gap in `Dp` between adjacent rows
 * @param horizontalSpacing nonnegative horizontal gap in `Dp` between adjacent lanes
 * @param spanSizeLookup optional [GridSpanSizeLookup] assigning multi-lane spans per position
 * @param flingBehavior fling physics applied after touch drags
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this grid
 * @param overscrollEffect edge overscroll effect
 * @param clipToPadding whether visible tiles are clipped inside [contentPadding]
 * @param prependAnchorPolicy policy governing scroll anchoring across top prepends
 * @param onPrepend optional callback invoked with [ParchmentPrependEvent] when a top prepend holds
 *   the viewport anchored to an existing item
 * @param content item builder DSL declaring keyed grid items or snapshots
 */
@Composable
public fun LazyParchmentGrid(
    columns: ParchmentGridCells,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalSpacing: Dp = 0.dp,
    horizontalSpacing: Dp = 0.dp,
    spanSizeLookup: GridSpanSizeLookup? = null,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
    prependAnchorPolicy: ParchmentPrependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
    onPrepend: ((ParchmentPrependEvent) -> Unit)? = null,
    content: ParchmentPatternScope.() -> Unit,
) {
    require(verticalSpacing >= 0.dp && horizontalSpacing >= 0.dp) {
        "Grid spacing must be nonnegative."
    }
    val density = LocalDensity.current
    val vSpacingPx = with(density) { verticalSpacing.roundToPx() }
    val hSpacingPx = with(density) { horizontalSpacing.roundToPx() }
    val fixedLanes = if (columns is ParchmentGridCells.Fixed) columns.count else 1
    val minLanePx = with(density) { resolveGridMinLanePx(columns) }

    val isInspection = LocalInspectionMode.current
    val coroutineScope = rememberCoroutineScope()
    val graphicsContext = LocalGraphicsContext.current
    val motionScale = coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val animationsDisabled = isInspection || motionScale == 0f
    val latestContent = rememberUpdatedState(content)
    val providerState = remember(latestContent) { derivedStateOf { PatternItemProvider.collect(latestContent.value) } }
    val controller =
        remember(state, providerState) {
            GridLayoutController(state, providerState, coroutineScope, graphicsContext)
        }
    val hingeBounds = LocalParchmentHingeBounds.current
    val config =
        GridLayoutConfig(fixedLanes, minLanePx, hSpacingPx, vSpacingPx, spanSizeLookup, contentPadding)
            .withHingeBounds(hingeBounds)
    val prependOptions = PrependAnchorOptions(prependAnchorPolicy, onPrepend)
    val flags = GridLayoutFlags(reverseLayout, clipToPadding, isInspection, animationsDisabled, prependOptions)
    controller.sync(config, flags)

    DisposableEffect(state, controller) {
        state.attach(controller, controller)
        onDispose {
            controller.dispose()
            state.detach(controller)
        }
    }

    val scrollOptions =
        ScrollSurfaceOptions(
            Orientation.Vertical,
            reverseLayout,
            flingBehavior,
            userScrollEnabled,
            overscrollEffect,
            clipToPadding,
        )
    val surfaceModifier =
        modifier
            .parchmentScrollSurface(state, state.scrollEngine, state.interactionSource, contentPadding, scrollOptions)
            .then(ParchmentBeyondBoundsElement(controller, Orientation.Vertical, reverseLayout))
            .parchmentSemantics(controller)
            .drawWithContent {
                check(controller.animator.frameRevision >= 0)
                drawContent()
                controller.animator.drawDisappearing(this)
            }
    LazyLayout({ controller.currentProvider }, surfaceModifier, controller.prefetcher.prefetchState, controller)
}

private fun Density.resolveGridMinLanePx(columns: ParchmentGridCells): Int =
    if (columns is ParchmentGridCells.Adaptive) columns.minSize.roundToPx().coerceAtLeast(1) else 0

/**
 * Binary-compatibility overload forwarding precompiled callers to [LazyParchmentGrid] with
 * [ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START].
 *
 * @param columns fixed or adaptive lane sizing strategy
 * @param modifier layout modifier applied to the grid surface
 * @param state hoistable, saveable [ParchmentState] owning scroll position
 * @param contentPadding outer padding applied around grid content
 * @param reverseLayout whether grid rows are laid out and scrolled in reverse direction
 * @param verticalSpacing nonnegative vertical gap in `Dp` between adjacent rows
 * @param horizontalSpacing nonnegative horizontal gap in `Dp` between adjacent lanes
 * @param spanSizeLookup optional [GridSpanSizeLookup] assigning multi-lane spans per position
 * @param flingBehavior fling physics applied after touch drags
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this grid
 * @param overscrollEffect edge overscroll effect
 * @param clipToPadding whether visible tiles are clipped inside [contentPadding]
 * @param content item builder DSL declaring keyed grid items or snapshots
 */
@Deprecated(
    message = "Binary compatibility overload for callers compiled before prependAnchorPolicy was added.",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun LazyParchmentGrid(
    columns: ParchmentGridCells,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalSpacing: Dp = 0.dp,
    horizontalSpacing: Dp = 0.dp,
    spanSizeLookup: GridSpanSizeLookup? = null,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
    content: ParchmentPatternScope.() -> Unit,
) {
    LazyParchmentGrid(
        columns = columns,
        modifier = modifier,
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        verticalSpacing = verticalSpacing,
        horizontalSpacing = horizontalSpacing,
        spanSizeLookup = spanSizeLookup,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = overscrollEffect,
        clipToPadding = clipToPadding,
        prependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
        onPrepend = null,
        content = content,
    )
}
