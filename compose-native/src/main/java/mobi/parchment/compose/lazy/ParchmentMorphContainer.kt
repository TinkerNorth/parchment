// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.animation.animateBounds
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalInspectionMode

/**
 * Target layout mode for live cross-layout morphing inside [ParchmentMorphContainer].
 */
@Immutable
public enum class ParchmentMorphMode {
    LIST,
    GRID,
    MASONRY,
    JUSTIFIED,
    CAROUSEL,
}

/**
 * Receiver scope provided inside [ParchmentMorphContainer] for applying lookahead bounds
 * animations that snap instantaneously when reduced motion or preview inspection mode is active.
 */
@Stable
public class ParchmentMorphScope internal constructor(
    private val lookaheadScope: LookaheadScope,
    public val isReducedMotion: Boolean,
) {
    /** Animates layout bounds across morph switches, or snaps instantaneously under [isReducedMotion]. */
    public fun Modifier.animateMorphBounds(): Modifier =
        if (isReducedMotion) {
            this
        } else {
            this.animateBounds(lookaheadScope = lookaheadScope)
        }
}

private class MorphModeTracker(
    var mode: ParchmentMorphMode,
)

/**
 * Wraps cross-layout switches (`LIST`, `GRID`, `MASONRY`, `JUSTIFIED`, `CAROUSEL`) in a shared
 * [LookaheadScope] while preserving [state]'s leading item anchor across live mode transitions.
 */
@Composable
public fun ParchmentMorphContainer(
    mode: ParchmentMorphMode,
    state: ParchmentState,
    modifier: Modifier = Modifier,
    content: @Composable ParchmentMorphScope.(ParchmentMorphMode) -> Unit,
) {
    val tracker = remember(state) { MorphModeTracker(mode) }
    if (tracker.mode != mode) {
        tracker.mode = mode
        val preserveAnchor = state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset != 0
        if (state.pendingTarget == null && preserveAnchor) {
            state.pendingTarget = PendingScrollTarget(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        }
    }
    val coroutineScope = rememberCoroutineScope()
    val reduced = LocalInspectionMode.current || coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    Box(modifier = modifier) {
        LookaheadScope {
            val morphScope = remember(this, reduced) { ParchmentMorphScope(this, reduced) }
            morphScope.content(mode)
        }
    }
}
