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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.ItemAspectRatios

/**
 * Native Compose staggered masonry grid backed by Parchment's `MasonryIndex` and
 * [ItemAspectRatios], supporting fixed or adaptive lane breakpoints with anchor preservation across
 * width changes, 64-bit scrolling, and item animations.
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
    content: ParchmentPatternScope.() -> Unit,
) {
    require(horizontalSpacing >= 0.dp && verticalSpacing >= 0.dp) { "Masonry spacing must be nonnegative." }
    val density = LocalDensity.current
    val config =
        SpatialGridConfig(
            mode = SpatialGridMode.MASONRY,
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
        content = content,
    )
}

/**
 * Native Compose justified photo grid backed by Parchment's Knuth-Plass `JustifiedIndex` and
 * [ItemAspectRatios], preserving the reading anchor across resizes and incremental appends.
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
    content: ParchmentPatternScope.() -> Unit,
) {
    require(targetRowHeight > 0.dp) { "Justified targetRowHeight must be positive." }
    require(spacing >= 0.dp) { "Justified spacing must be nonnegative." }
    val density = LocalDensity.current
    val gapPx = with(density) { spacing.roundToPx() }
    val config =
        SpatialGridConfig(
            mode = SpatialGridMode.JUSTIFIED,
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
    content: ParchmentPatternScope.() -> Unit,
) {
    val isInspection = LocalInspectionMode.current
    val coroutineScope = rememberCoroutineScope()
    val graphicsContext = LocalGraphicsContext.current
    val motionScale = coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val animationsDisabled = isInspection || motionScale == 0f
    val latestContent = rememberUpdatedState(content)
    val providerState = remember(latestContent) { derivedStateOf { PatternItemProvider.collect(latestContent.value) } }
    val controller =
        remember(state, providerState) {
            SpatialGridController(state, providerState, coroutineScope, graphicsContext)
        }
    val flags = SpatialGridFlags(contentPadding, reverseLayout, clipToPadding, isInspection, animationsDisabled)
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
                val revision = controller.animator.frameRevision
                check(revision >= 0)
                drawContent()
                controller.animator.drawDisappearing(this)
            }

    LazyLayout(
        itemProvider = { controller.currentProvider },
        modifier = surfaceModifier,
        prefetchState = controller.prefetcher.prefetchState,
        measurePolicy = controller,
    )
}
