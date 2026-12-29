// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.internal.core.ScrollSurfaceOptions
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PagerLayoutController
import mobi.parchment.compose.lazy.internal.layout.ParchmentLazyHost
import mobi.parchment.compose.lazy.internal.layout.rememberPatternController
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
    val controller =
        rememberPatternController(state, content) { owner, provider, scope, graphics ->
            PagerLayoutController(owner, provider, scope, graphics)
        }
    controller.sync(PagerLayoutConfig(orientation, circular, spacingPx, contentPadding, isInspection))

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
    ParchmentLazyHost(state, controller, modifier, contentPadding, scrollOptions)
}
