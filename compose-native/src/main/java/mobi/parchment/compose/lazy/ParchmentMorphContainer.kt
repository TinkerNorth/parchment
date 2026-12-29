// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.collection.MutableLongObjectMap
import androidx.compose.animation.animateBounds
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.delay
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ParchmentItemDecorator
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

    @JvmField var pendingSubpixelFraction: Double = 0.0

    @JvmField var containerHasFocus: Boolean = false

    @JvmField var containerAttached: Boolean = false

    @JvmField var lastFocusedKey: Long? = null

    @JvmField var pendingFocusRestoreKey: Long? = null

    @JvmField var shouldRestoreFocus: Boolean = false

    @JvmField val containerFocusRequester: FocusRequester = FocusRequester()
    private val itemRequesters: MutableLongObjectMap<FocusRequester> = MutableLongObjectMap()

    fun registerRequester(
        key: Long,
        requester: FocusRequester,
    ) {
        itemRequesters[key] = requester
    }

    fun unregisterRequester(
        key: Long,
        requester: FocusRequester,
    ) {
        if (itemRequesters[key] === requester) {
            itemRequesters.remove(key)
        }
    }

    fun requesterFor(key: Long): FocusRequester? = itemRequesters[key]
}

@Composable
internal fun MorphFocusItemSlot(
    registry: MorphTransitionState,
    key: Any,
    content: @Composable () -> Unit,
) {
    val longKey = key as? Long ?: return content()
    val requester = remember(longKey) { FocusRequester() }
    DisposableEffect(registry, longKey, requester) {
        registry.registerRequester(longKey, requester)
        onDispose { registry.unregisterRequester(longKey, requester) }
    }
    Box(
        modifier =
            Modifier
                .onFocusChanged { focusState ->
                    if (focusState.isFocused || focusState.hasFocus) {
                        registry.lastFocusedKey = longKey
                    }
                }.focusRequester(requester)
                .focusGroup(),
        propagateMinConstraints = true,
    ) {
        content()
    }
}

internal class MorphAnchorSnapshot(
    @JvmField val anchor: ParchmentAnchor?,
    @JvmField val subpixelFraction: Double,
)

private class MorphItemDecorator(
    private val transitionState: MorphTransitionState,
) : ParchmentItemDecorator {
    @Composable
    override fun Decorate(
        key: Any,
        content: @Composable () -> Unit,
    ) {
        MorphFocusItemSlot(transitionState, key, content)
    }
}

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

internal fun preserveMorphAnchorOnModeSwitch(
    state: ParchmentState,
    transitionState: MorphTransitionState,
    nextMode: ParchmentMorphMode,
    reducedMotion: Boolean,
): MorphAnchorSnapshot {
    val resolvedAnchor = state.anchor ?: synthesizeLeadingAnchor(state.layoutInfo, state.scrollEngine.layoutDirection)
    val rawFraction = state.scrollEngine.fraction
    val safeFraction = if (rawFraction.isFinite()) rawFraction else 0.0
    if (resolvedAnchor != null) {
        state.anchor = resolvedAnchor
    } else if (state.pendingTarget == null) {
        val preserveOrdinal = state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset != 0
        if (preserveOrdinal) {
            state.pendingTarget = PendingScrollTarget(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        }
    }
    transitionState.currentMode = nextMode
    transitionState.pendingSubpixelFraction = safeFraction
    transitionState.isTransitioning = !reducedMotion
    return MorphAnchorSnapshot(resolvedAnchor, safeFraction)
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
 * [LookaheadScope] while preserving [state]'s exact leading item anchor key, signed edge, and
 * sub-pixel scroll offset across live mode transitions.
 *
 * @param mode active [ParchmentMorphMode] determining which layout is currently displayed
 * @param state hoistable [ParchmentState] shared across all layout modes in the container
 * @param modifier layout modifier applied to the morph container
 * @param content composable receiving [ParchmentMorphScope] and the active [ParchmentMorphMode]
 */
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
    MorphContainerEffects(state, mode, reduced, transitionState)
    val itemDecorator = remember(transitionState) { MorphItemDecorator(transitionState) }
    Box(
        modifier =
            modifier
                .onFocusChanged { focusState ->
                    transitionState.containerHasFocus = focusState.isFocused || focusState.hasFocus
                }.focusRequester(transitionState.containerFocusRequester)
                .focusGroup(),
    ) {
        CompositionLocalProvider(LayoutPlacementCore.LocalItemDecorator provides itemDecorator) {
            LookaheadScope {
                val morphScope =
                    remember(this, reduced, transitionState) {
                        ParchmentMorphScope(this, reduced, transitionState)
                    }
                morphScope.content(mode)
            }
        }
    }
}

@Composable
private fun MorphContainerEffects(
    state: ParchmentState,
    mode: ParchmentMorphMode,
    reduced: Boolean,
    transitionState: MorphTransitionState,
) {
    val layoutDirection = LocalLayoutDirection.current
    DisposableEffect(transitionState) {
        transitionState.containerAttached = true
        onDispose {
            transitionState.containerAttached = false
            transitionState.containerHasFocus = false
        }
    }
    LaunchedEffect(state, mode, reduced) {
        val fraction = transitionState.pendingSubpixelFraction
        val restoreFocus = transitionState.shouldRestoreFocus
        if (fraction != 0.0 || restoreFocus) {
            withFrameNanos { }
            if (fraction != 0.0) {
                restoreMorphSubpixelOffset(state, fraction)
                transitionState.pendingSubpixelFraction = 0.0
            }
            if (restoreFocus) {
                transitionState.shouldRestoreFocus = false
                val targetKey = transitionState.pendingFocusRestoreKey
                transitionState.pendingFocusRestoreKey = null
                restoreMorphFocusToKey(state, transitionState, targetKey)
            }
        }
        if (transitionState.isTransitioning) {
            if (!reduced) delay(MORPH_SETTLE_DELAY_MS)
            transitionState.isTransitioning = false
        }
    }
    SideEffect {
        state.scrollEngine.layoutDirection = layoutDirection
        if (transitionState.currentMode != mode) {
            val hadFocus = transitionState.containerHasFocus || state.hasFocusedDescendant
            val pinnedKey = state.pinnedItems.lastOrNull()?.key as? Long
            val snapshot = preserveMorphAnchorOnModeSwitch(state, transitionState, mode, reduced)
            check(snapshot.subpixelFraction.isFinite())
            if (hadFocus) {
                transitionState.pendingFocusRestoreKey =
                    transitionState.lastFocusedKey ?: pinnedKey ?: snapshot.anchor?.itemId
                transitionState.shouldRestoreFocus = true
            }
        } else if (reduced && transitionState.isTransitioning) {
            transitionState.isTransitioning = false
        }
    }
}

private suspend fun restoreMorphFocusToKey(
    state: ParchmentState,
    transitionState: MorphTransitionState,
    targetKey: Long?,
) {
    if (targetKey != null && transitionState.requesterFor(targetKey)?.requestFocus() == true) {
        return
    }
    if (targetKey != null) {
        val targetIndex = state.targetResolver?.indexForKey(targetKey) ?: -1
        if (targetIndex >= 0) {
            state.scrollToItem(targetIndex)
            withFrameNanos { }
            if (transitionState.requesterFor(targetKey)?.requestFocus() == true) {
                return
            }
        }
    }
    if (transitionState.containerAttached) {
        val focused = transitionState.containerFocusRequester.requestFocus()
        transitionState.containerHasFocus = focused
    }
}
