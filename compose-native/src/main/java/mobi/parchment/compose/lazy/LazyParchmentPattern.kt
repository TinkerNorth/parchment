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
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags

/**
 * Native Compose vertical pattern grid backed by Parchment's spatial geometry, 64-bit scroll
 * engine, O(1) stable-ID anchor restoration, zero-jump top prepend anchoring, lookahead prefetch,
 * semantics, and item animations.
 *
 * @param pattern vertical [ParchmentPattern] defining repeating tile groups
 * @param modifier layout modifier applied to the pattern grid surface
 * @param state hoistable, saveable [ParchmentState] owning scroll position and reading anchor
 * @param contentPadding outer padding applied around pattern content
 * @param reverseLayout whether tiles are laid out and scrolled in reverse direction
 * @param spacing nonnegative gap in `Dp` between adjacent tiles
 * @param ratio positive tile height-to-width aspect ratio multiplier
 * @param circular whether the grid wraps infinitely at both boundaries
 * @param flingBehavior fling physics applied after touch drags
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this grid
 * @param overscrollEffect edge overscroll effect (suppressed when [circular] is `true`)
 * @param clipToPadding whether visible tiles are clipped inside [contentPadding]
 * @param prependAnchorPolicy policy governing scroll anchoring across top prepends
 * @param onPrepend optional callback invoked with [ParchmentPrependEvent] when a top prepend holds
 *   the viewport anchored to an existing item
 * @param content item builder DSL declaring keyed pattern items or snapshots
 */
@Composable
public fun LazyParchmentPattern(
    pattern: ParchmentPattern,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    spacing: Dp = 0.dp,
    ratio: Float = 1f,
    circular: Boolean = false,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
    prependAnchorPolicy: ParchmentPrependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
    onPrepend: ((ParchmentPrependEvent) -> Unit)? = null,
    content: ParchmentPatternScope.() -> Unit,
) {
    require(pattern.orientation == Orientation.Vertical) {
        "LazyParchmentPattern requires a vertical ParchmentPattern."
    }
    ParchmentPatternLayout(
        pattern = pattern,
        modifier = modifier,
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        spacing = spacing,
        ratio = ratio,
        circular = circular,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = if (circular) null else overscrollEffect,
        clipToPadding = clipToPadding,
        prependOptions = PrependAnchorOptions(prependAnchorPolicy, onPrepend),
        content = content,
    )
}

/**
 * Native Compose horizontal pattern grid supporting LTR/RTL layout direction, `reverseLayout`,
 * opt-in circular wrapping, zero-jump leading prepend anchoring, 64-bit pixel scrolling, anchor
 * restoration, lookahead prefetch, semantics, and item animations.
 *
 * @param pattern horizontal [ParchmentPattern] defining repeating tile groups
 * @param modifier layout modifier applied to the pattern grid surface
 * @param state hoistable, saveable [ParchmentState] owning scroll position and reading anchor
 * @param contentPadding outer padding applied around pattern content
 * @param reverseLayout whether tiles are laid out and scrolled in reverse direction
 * @param spacing nonnegative gap in `Dp` between adjacent tiles
 * @param ratio positive tile width-to-height aspect ratio multiplier
 * @param circular whether the grid wraps infinitely at both boundaries
 * @param flingBehavior fling physics applied after touch drags
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this grid
 * @param overscrollEffect edge overscroll effect (suppressed when [circular] is `true`)
 * @param clipToPadding whether visible tiles are clipped inside [contentPadding]
 * @param prependAnchorPolicy policy governing scroll anchoring across leading prepends
 * @param onPrepend optional callback invoked with [ParchmentPrependEvent] when a leading prepend holds
 *   the viewport anchored to an existing item
 * @param content item builder DSL declaring keyed pattern items or snapshots
 */
@Composable
public fun LazyHorizontalParchmentPattern(
    pattern: ParchmentPattern,
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    spacing: Dp = 0.dp,
    ratio: Float = 1f,
    circular: Boolean = false,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    clipToPadding: Boolean = false,
    prependAnchorPolicy: ParchmentPrependAnchorPolicy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
    onPrepend: ((ParchmentPrependEvent) -> Unit)? = null,
    content: ParchmentPatternScope.() -> Unit,
) {
    require(pattern.orientation == Orientation.Horizontal) {
        "LazyHorizontalParchmentPattern requires a horizontal ParchmentPattern."
    }
    ParchmentPatternLayout(
        pattern = pattern,
        modifier = modifier,
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        spacing = spacing,
        ratio = ratio,
        circular = circular,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = if (circular) null else overscrollEffect,
        clipToPadding = clipToPadding,
        prependOptions = PrependAnchorOptions(prependAnchorPolicy, onPrepend),
        content = content,
    )
}

@Composable
private fun ParchmentPatternLayout(
    pattern: ParchmentPattern,
    modifier: Modifier,
    state: ParchmentState,
    contentPadding: PaddingValues,
    reverseLayout: Boolean,
    spacing: Dp,
    ratio: Float,
    circular: Boolean,
    flingBehavior: FlingBehavior,
    userScrollEnabled: Boolean,
    overscrollEffect: OverscrollEffect?,
    clipToPadding: Boolean,
    prependOptions: PrependAnchorOptions,
    content: ParchmentPatternScope.() -> Unit,
) {
    require(spacing >= 0.dp) { "Pattern spacing must be nonnegative." }
    require(ratio.isFinite() && ratio > 0f) { "Pattern aspect ratio must be finite and positive." }

    val spacingPx = with(LocalDensity.current) { spacing.roundToPx() }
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
            PatternLayoutController(state, providerState, coroutineScope, graphicsContext)
        }
    val flags = PatternLayoutFlags(reverseLayout, clipToPadding, circular, prependOptions)
    val config = PatternLayoutConfig(pattern, spacingPx, ratio, contentPadding, flags)
    controller.sync(config, isInspection, animationsDisabled)

    val scrollOptions =
        ScrollSurfaceOptions(
            pattern.orientation,
            reverseLayout,
            flingBehavior,
            userScrollEnabled,
            overscrollEffect,
            clipToPadding,
        )
    ParchmentLazyHost(state, controller, modifier, contentPadding, scrollOptions)
}
