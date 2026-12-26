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

/**
 * Native Compose vertical pattern grid backed by Parchment's spatial geometry, 64-bit scroll
 * engine, O(1) stable-ID anchor restoration, lookahead prefetch, semantics, and item animations.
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
        content = content,
    )
}

/**
 * Native Compose horizontal pattern grid supporting LTR/RTL layout direction, `reverseLayout`,
 * opt-in circular wrapping, 64-bit pixel scrolling, anchor restoration, lookahead prefetch,
 * semantics, and item animations.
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
    val providerState = remember(latestContent) { derivedStateOf { PatternItemProvider.collect(latestContent.value) } }

    val controller =
        remember(state, providerState) {
            PatternLayoutController(state, providerState, coroutineScope, graphicsContext)
        }
    val flags = PatternLayoutFlags(reverseLayout, clipToPadding, circular)
    val config = PatternLayoutConfig(pattern, spacingPx, ratio, contentPadding, flags)
    controller.sync(config, isInspection, animationsDisabled)

    DisposableEffect(state, controller) {
        state.attach(controller, controller)
        onDispose {
            controller.dispose()
            state.detach(controller)
        }
    }

    val scrollOptions =
        ScrollSurfaceOptions(
            pattern.orientation,
            reverseLayout,
            flingBehavior,
            userScrollEnabled,
            overscrollEffect,
            clipToPadding,
        )
    val surfaceModifier =
        modifier
            .parchmentScrollSurface(state, state.scrollEngine, state.interactionSource, contentPadding, scrollOptions)
            .then(ParchmentBeyondBoundsElement(controller, pattern.orientation, reverseLayout))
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
