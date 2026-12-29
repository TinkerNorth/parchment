// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.animation.animateBounds
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.delay
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.Disposal
import mobi.parchment.compose.lazy.internal.core.PendingScrollTarget

private const val MORPH_SETTLE_DELAY_MS = 300L
private const val SUBPIXEL_ROUND_LIMIT = 0.5
private const val SUBPIXEL_EPSILON = 1e-4

/**
 * Target layout mode for live cross-layout morphing inside [ParchmentMorphContainer].
 */
@Immutable
public enum class ParchmentMorphMode {
    /** Single-column vertical or horizontal list layout. */
    LIST,

    /** Fixed or adaptive multi-lane grid layout. */
    GRID,

    /** Variable-height staggered masonry grid layout. */
    MASONRY,

    /** Balanced full-width justified row grid layout. */
    JUSTIFIED,

    /** Masked Material-style horizontal or vertical carousel layout. */
    CAROUSEL,
}

internal class MorphTransitionState(
    initialMode: ParchmentMorphMode,
) {
    var currentMode: ParchmentMorphMode by mutableStateOf(initialMode)
    var isTransitioning: Boolean by mutableStateOf(false)

    @JvmField var containerHasFocus: Boolean = false
}

internal class MorphAnchorSnapshot(
    @JvmField val anchor: ParchmentAnchor?,
    @JvmField val subpixelFraction: Double,
    @JvmField val focusKey: Any?,
    @JvmField val ordinal: PendingScrollTarget?,
)

/**
 * Receiver scope provided inside [ParchmentMorphContainer] for observing live morph state and
 * applying lookahead bounds animations that snap instantaneously when reduced motion or preview
 * inspection mode is active.
 *
 * @param lookaheadScope shared Compose [LookaheadScope] coordinating cross-layout bounds motion
 * @param isReducedMotion `true` when preview inspection mode or `MotionDurationScale == 0f`
 *   disables animations
 * @param transitionState internal snapshot-backed transition state exposing [currentMode] and
 *   [isTransitioning]
 */
@Stable
public class ParchmentMorphScope internal constructor(
    private val lookaheadScope: LookaheadScope,
    public val isReducedMotion: Boolean,
    private val transitionState: MorphTransitionState = MorphTransitionState(ParchmentMorphMode.LIST),
) {
    /** Currently active [ParchmentMorphMode] hosted inside this [ParchmentMorphContainer]. */
    public val currentMode: ParchmentMorphMode
        get() = transitionState.currentMode

    /**
     * `true` while a live cross-layout morph transition is animating toward [currentMode], and
     * `false` once settled or whenever [isReducedMotion] is `true`.
     */
    public val isTransitioning: Boolean
        get() = transitionState.isTransitioning && !isReducedMotion

    /**
     * Animates layout bounds across morph switches, or snaps instantaneously under
     * [isReducedMotion].
     *
     * @return a [Modifier] applying shared lookahead bounds animation when motion is enabled
     */
    public fun Modifier.animateMorphBounds(): Modifier =
        if (isReducedMotion) {
            this
        } else {
            this.animateBounds(lookaheadScope = lookaheadScope)
        }
}

internal fun captureMorphAnchor(
    state: ParchmentState,
    transition: MorphTransitionState,
): MorphAnchorSnapshot {
    val memory = state.focusMemory
    val hadFocus = transition.containerHasFocus || state.hasFocusedDescendant || memory.pendingMorphHandoff != null
    val leading = state.anchor ?: synthesizeLeadingAnchor(state.layoutInfo, state.scrollEngine.layoutDirection)
    val focusKey =
        if (hadFocus) {
            memory.focusedKey ?: memory.pendingMorphHandoff ?: state.pinnedItems.lastOrNull()?.key ?: leading?.itemId
        } else {
            null
        }
    val anchor = focusKey?.let { state.focusedAnchor(it) } ?: leading
    val ordinal =
        if (anchor == null && (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset != 0)) {
            PendingScrollTarget(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        } else {
            null
        }
    val fraction = state.scrollEngine.fraction
    return MorphAnchorSnapshot(anchor, if (fraction.isFinite()) fraction else 0.0, focusKey, ordinal)
}

private fun ParchmentState.focusedAnchor(key: Any): ParchmentAnchor? {
    val position = targetResolver?.indexForKey(key) ?: -1
    return if (position >= 0) ParchmentAnchor(parchmentStableKey(key), position, 0) else null
}

internal fun preserveMorphAnchorOnModeSwitch(
    state: ParchmentState,
    transitionState: MorphTransitionState,
    nextMode: ParchmentMorphMode,
    reducedMotion: Boolean,
    snapshot: MorphAnchorSnapshot = captureMorphAnchor(state, transitionState),
): MorphAnchorSnapshot {
    state.focusMemory.cancelMorphHandoff()
    if (state.pendingTarget == null) {
        state.anchor = snapshot.anchor
        state.pendingTarget = snapshot.ordinal
        state.focusMemory.pendingMorphHandoff = snapshot.focusKey
    }
    transitionState.currentMode = nextMode
    transitionState.isTransitioning = !reducedMotion
    return snapshot
}

internal fun restoreMorphSubpixelOffset(
    state: ParchmentState,
    fraction: Double,
) {
    if (!fraction.isFinite() || fraction == 0.0) return
    val maxMagnitude = SUBPIXEL_ROUND_LIMIT - SUBPIXEL_EPSILON
    val clamped = fraction.coerceIn(-maxMagnitude, maxMagnitude)
    if (state.scrollEngine.fraction == 0.0 && state.scrollEngine.host != null) {
        val consumed = state.dispatchRawDelta(clamped.toFloat())
        check(consumed.isFinite())
    }
}

internal fun synthesizeLeadingAnchor(
    info: ParchmentLayoutInfo,
    layoutDirection: LayoutDirection,
): ParchmentAnchor? {
    val first = info.visibleItemsInfo.firstOrNull() ?: return null
    val vertical = info.orientation == Orientation.Vertical
    val viewportMain = if (vertical) info.viewportSize.height else info.viewportSize.width
    val itemCoord = if (vertical) first.offset.y else first.offset.x
    val itemExtent = if (vertical) first.size.height else first.size.width
    val mirrored =
        CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, layoutDirection)
    val mainCoord = if (mirrored) viewportMain - itemCoord - itemExtent else itemCoord
    val edgeFromPadding = mainCoord - info.beforeContentPadding
    return ParchmentAnchor(itemId = first.key, position = first.index, edgeFromPadding = edgeFromPadding)
}

/**
 * Wraps cross-layout switches (`LIST`, `GRID`, `MASONRY`, `JUSTIFIED`, `CAROUSEL`) in a shared
 * [LookaheadScope]. A focused item anchors the destination layout so it can regain focus after
 * placement. Otherwise the leading key, signed edge and sub-pixel scroll offset are preserved.
 *
 * @param mode active [ParchmentMorphMode] determining which layout is currently displayed
 * @param state hoistable [ParchmentState] shared across all layout modes in the container
 * @param modifier layout modifier applied to the morph container
 * @param content composable receiving [ParchmentMorphScope] and the active [ParchmentMorphMode]
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
public fun ParchmentMorphContainer(
    mode: ParchmentMorphMode,
    state: ParchmentState,
    modifier: Modifier = Modifier,
    content: @Composable ParchmentMorphScope.(ParchmentMorphMode) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val reduced = LocalInspectionMode.current || coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val transitionState = remember(state) { MorphTransitionState(mode) }
    val memory = state.focusMemory
    val direction = LocalLayoutDirection.current
    // The old focus targets detach before SideEffect runs. A discarded composition must change nothing.
    val snapshot = if (transitionState.currentMode != mode) captureMorphAnchor(state, transitionState) else null
    SideEffect {
        state.scrollEngine.layoutDirection = direction
        if (snapshot != null) {
            preserveMorphAnchorOnModeSwitch(state, transitionState, mode, reduced, snapshot)
        } else if (reduced) {
            transitionState.isTransitioning = false
        }
    }
    DisposableEffect(memory) {
        Disposal { memory.cancelMorphHandoff() }
    }
    LaunchedEffect(state, mode, reduced) {
        if (snapshot != null || memory.pendingMorphHandoff != null) {
            withFrameNanos {}
            if (snapshot != null) restoreMorphSubpixelOffset(state, snapshot.subpixelFraction)
            if (!memory.finishMorphHandoff() && memory.pendingMorphHandoff != null) {
                withFrameNanos {}
                if (!memory.finishMorphHandoff()) memory.cancelMorphHandoff()
            }
        }
        if (transitionState.isTransitioning) {
            if (!reduced) delay(MORPH_SETTLE_DELAY_MS)
            transitionState.isTransitioning = false
        }
    }
    Box(
        modifier =
            modifier
                .motionEventSpy { memory.cancelMorphHandoff() }
                .onPreviewKeyEvent {
                    memory.cancelMorphHandoff()
                    false
                }.onFocusChanged { transitionState.containerHasFocus = it.hasFocus }
                .focusGroup(),
    ) {
        LookaheadScope {
            val morphScope =
                remember(this, reduced, transitionState) {
                    ParchmentMorphScope(this, reduced, transitionState)
                }
            morphScope.content(mode)
        }
    }
}
