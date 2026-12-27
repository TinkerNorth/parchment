// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.SnapAlignment

private const val CENTER_FRACTION = 0.5

/**
 * Native Compose viewport-page pager with optional infinite circular wrapping backed by
 * [ParchmentSnapFlingBehavior].
 *
 * When [circular] is `true`, internal virtual slots map onto real finite indices via
 * `Math.floorMod`, exposing real finite keys and finite accessible collection counts while
 * automatically disabling edge overscroll.
 */
@Composable
public fun LazyParchmentPager(
    modifier: Modifier = Modifier,
    state: ParchmentState = rememberParchmentState(),
    orientation: Orientation = Orientation.Horizontal,
    circular: Boolean = false,
    pageSpacing: Dp = 0.dp,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    flingBehavior: FlingBehavior =
        rememberParchmentSnapFlingBehavior(
            state = state,
            alignment = SnapAlignment(CENTER_FRACTION, CENTER_FRACTION),
            maxCellsPerFling = 1,
        ),
    content: ParchmentPatternScope.() -> Unit,
) {
    require(pageSpacing >= 0.dp) { "Pager pageSpacing must be nonnegative." }

    val density = LocalDensity.current
    val spacingPx = with(density) { pageSpacing.roundToPx() }
    val isInspection = LocalInspectionMode.current
    val scope = rememberCoroutineScope()
    val graphicsContext = LocalGraphicsContext.current
    val latestContent = rememberUpdatedState(content)
    val providerState =
        remember(latestContent) {
            derivedStateOf { PatternItemProvider.collect(latestContent.value) }
        }
    val controller =
        remember(state, providerState, scope, graphicsContext) {
            PagerLayoutController(state, providerState, scope, graphicsContext)
        }
    controller.sync(PagerLayoutConfig(orientation, circular, spacingPx, contentPadding, isInspection))

    DisposableEffect(state, controller) {
        state.attach(controller, controller)
        onDispose {
            controller.dispose()
            state.detach(controller)
        }
    }

    val effectiveOverscroll = if (circular) null else overscrollEffect
    val scrollOptions =
        ScrollSurfaceOptions(
            orientation = orientation,
            reverseLayout = false,
            flingBehavior = flingBehavior,
            userScrollEnabled = userScrollEnabled,
            overscrollEffect = effectiveOverscroll,
            clipToPadding = false,
        )
    val surfaceModifier =
        modifier
            .parchmentScrollSurface(state, state.scrollEngine, state.interactionSource, contentPadding, scrollOptions)
            .drawWithContent {
                drawContent()
                controller.drawDisappearing(this)
            }.then(ParchmentBeyondBoundsElement(controller, orientation, false))
            .parchmentSemantics(controller)

    LazyLayout(
        itemProvider = { controller.currentProvider },
        modifier = surfaceModifier,
        prefetchState = controller.prefetcher.prefetchState,
        measurePolicy = controller,
    )
}
