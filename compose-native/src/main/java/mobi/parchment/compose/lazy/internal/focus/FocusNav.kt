// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.focus

import android.view.SoundEffectConstants
import androidx.compose.foundation.clipScrollableContainer
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.overscroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.modifier.modifierLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.Disposal
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import mobi.parchment.compose.lazy.internal.core.ScrollSurfaceOptions
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.core.SemanticsCore
import mobi.parchment.compose.lazy.internal.core.acceptsInput
import mobi.parchment.compose.lazy.internal.core.pageExtent
import mobi.parchment.compose.lazy.internal.core.refreshForInput
import mobi.parchment.compose.lazy.internal.core.scrollFromInput
import kotlin.math.abs

@JvmDefaultWithoutCompatibility
internal interface BeyondBoundsNavigator {
    fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T?

    fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? = searchBeyondBounds(forward, focusedBounds) { block(false) }
}

internal class CircularFocusWrapTracker {
    var index: Int = -1
        private set
    var forward: Boolean = true
        private set
    var startOffset: Long = 0L
        private set

    fun record(
        targetIndex: Int,
        isForward: Boolean,
        offset: Long,
    ) {
        index = targetIndex
        forward = isForward
        startOffset = offset
    }

    fun clear() {
        index = -1
    }

    fun preferredForwardFor(
        targetIndex: Int,
        currentOffset: Long,
        clearDistancePx: Long,
    ): Boolean? {
        val matches = index == targetIndex || index == FocusNav.WRAP_ANY_INDEX
        val expired = matches && clearDistancePx > 0L && abs(currentOffset - startOffset) >= clearDistancePx
        if (expired) index = -1
        return if (matches && !expired) forward else null
    }

    fun resolvePinnedMainCoord(
        period: Long,
        deltaInPeriod: Long,
        itemMainExtent: Int,
        viewportMain: Int,
        preferredForward: Boolean?,
    ): Int {
        val fwdMain = Math.floorMod(deltaInPeriod, period)
        val bwdMain = fwdMain - period
        val useForward =
            preferredForward ?: run {
                val fwdDist = (fwdMain - viewportMain.toLong()).coerceAtLeast(0L)
                val bwdDist = (-(bwdMain + itemMainExtent.toLong())).coerceAtLeast(0L)
                fwdDist <= bwdDist
            }
        val chosen =
            if (useForward) {
                maxOf(fwdMain, viewportMain.toLong())
            } else {
                minOf(bwdMain, -itemMainExtent.toLong())
            }
        return chosen.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }
}

internal object FocusNav {
    const val MAX_BEYOND_BOUNDS_STEPS: Int = 8
    const val WRAP_ANY_INDEX: Int = -2
    val EMPTY_PINNED_INDICES: IntArray = IntArray(0)

    fun mapDirectionKeyToFocus(key: Key): FocusDirection? =
        when (key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            else -> null
        }

    fun collectPinnedIndices(
        state: ParchmentState,
        resolver: ScrollTargetResolver,
    ): IntArray {
        val pinnedItems = state.pinnedItems
        val restoredKey = state.focusMemory.key
        val count = resolver.itemCount
        if (state.suppressOffscreenPinned || count <= 0) return EMPTY_PINNED_INDICES
        val restoreIndex = if (restoredKey != null) resolver.indexForKey(restoredKey) else -1
        val restore = restoreIndex in 0 until count
        return when {
            restore && (pinnedItems.isEmpty() || pinnedItems.singleOrNull()?.key == restoredKey) ->
                state.focusMemory.pin(restoreIndex)
            !restore && pinnedItems.isEmpty() -> EMPTY_PINNED_INDICES
            else -> combinePins(state, resolver, if (restore) restoreIndex else -1)
        }
    }

    private fun containsIntPrefix(
        array: IntArray,
        count: Int,
        value: Int,
    ): Boolean {
        for (i in 0 until count) {
            if (array[i] == value) return true
        }
        return false
    }

    private fun combinePins(
        state: ParchmentState,
        resolver: ScrollTargetResolver,
        restoreIndex: Int,
    ): IntArray {
        val count = resolver.itemCount
        val pinnedItems = state.pinnedItems
        val size = pinnedItems.size + if (restoreIndex >= 0) 1 else 0
        val out = IntArray(size)
        var outCount = 0
        if (restoreIndex >= 0) out[outCount++] = restoreIndex
        for (i in pinnedItems.indices) {
            val item = pinnedItems[i]
            val key = item.key
            val resolved = if (key != null) resolver.indexForKey(key) else item.index
            if (resolved in 0 until count && !containsIntPrefix(out, outCount, resolved)) {
                out[outCount++] = resolved
            }
        }
        return when (outCount) {
            0 -> EMPTY_PINNED_INDICES
            size -> out
            else -> out.copyOf(outCount)
        }
    }

    fun <T> runBeyondBoundsFocusSearch(
        host: Remeasurement?,
        maxSteps: Int,
        hasTarget: (step: Int) -> Boolean,
        onStep: (step: Int) -> Unit,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        if (host == null) return null
        return try {
            runBeyondBoundsSteps(
                maxSteps = maxSteps,
                hasTarget = hasTarget,
                evaluate = { step, hasMore ->
                    onStep(step)
                    host.forceRemeasure()
                    block(hasMore)
                },
            )
        } finally {
            onStep(0)
            host.forceRemeasure()
        }
    }

    inline fun <T> runBeyondBoundsSteps(
        maxSteps: Int,
        hasTarget: (step: Int) -> Boolean,
        evaluate: (step: Int, hasMoreContent: Boolean) -> T?,
    ): T? {
        val limit = maxSteps.coerceAtLeast(1)
        var result: T? = null
        var step = 1
        while (step <= limit && result == null && hasTarget(step)) {
            val hasMore = step < limit && hasTarget(step + 1)
            result = evaluate(step, hasMore)
            step++
        }
        return result
    }

    /**
     * Attaches both pure TalkBack accessibility semantics (`internal.core.ParchmentSemanticsNode`)
     * and keyboard/TV navigation + focus observation (`internal.focus.ParchmentKeyboardNavNode`).
     */
    fun Modifier.applySemantics(
        surface: ParchmentSemantics,
        layoutDirection: LayoutDirection? = null,
        isCircular: Boolean? = null,
    ): Modifier =
        with(SemanticsCore) {
            this@applySemantics
                .parchmentSemanticsOnly(surface, layoutDirection, isCircular)
                .then(ParchmentKeyboardNavElement(surface, layoutDirection))
        }

    @Composable
    fun BindResolver(
        state: ParchmentState,
        resolver: ScrollTargetResolver,
    ) {
        DisposableEffect(state, resolver) {
            state.attach(resolver, resolver)
            Disposal {
                resolver.onDetached()
                state.detach(resolver)
            }
        }
    }

    @Composable
    fun Modifier.applyScrollSurface(
        state: ParchmentState,
        contentPadding: PaddingValues,
        options: ScrollSurfaceOptions,
        bringIntoViewSpec: BringIntoViewSpec? = null,
        leadingInsetPx: (() -> Float)? = null,
    ): Modifier {
        val layoutDirection = LocalLayoutDirection.current
        state.scrollEngine.layoutDirection = layoutDirection
        val reverseDirection =
            ScrollableDefaults.reverseDirection(
                layoutDirection = layoutDirection,
                orientation = options.orientation,
                reverseScrolling = options.reverseLayout,
            )
        val clipped =
            if (options.clipToPadding) {
                this
                    .clipScrollableContainer(options.orientation)
                    .clipToContentPadding(contentPadding, layoutDirection)
            } else {
                this.clipScrollableContainer(options.orientation)
            }
        val withOverscroll =
            if (options.overscrollEffect != null) {
                clipped.overscroll(options.overscrollEffect)
            } else {
                clipped
            }
        val baseSpec = bringIntoViewSpec ?: LocalBringIntoViewSpec.current
        val effectiveBringIntoViewSpec =
            remember(baseSpec, state, leadingInsetPx) {
                ViewportInsetBringIntoViewSpec(baseSpec, state, leadingInsetPx)
            }
        val viewportProvider =
            remember(effectiveBringIntoViewSpec) {
                Modifier.modifierLocalProvider(LocalFocusViewport) { effectiveBringIntoViewSpec }
            }
        return withOverscroll
            .then(viewportProvider)
            .then(state.scrollEngine)
            .retargetTvFocusGroup(state)
            .scrollable(
                state = state,
                orientation = options.orientation,
                overscrollEffect = options.overscrollEffect,
                enabled = options.userScrollEnabled,
                reverseDirection = reverseDirection,
                flingBehavior = options.flingBehavior,
                interactionSource = state.interactionSource,
                bringIntoViewSpec = effectiveBringIntoViewSpec,
            )
    }

    private fun Modifier.clipToContentPadding(
        contentPadding: PaddingValues,
        layoutDirection: LayoutDirection,
    ): Modifier =
        drawWithContent {
            val left = contentPadding.calculateLeftPadding(layoutDirection).toPx().coerceAtLeast(0f)
            val top = contentPadding.calculateTopPadding().toPx().coerceAtLeast(0f)
            val right = (size.width - contentPadding.calculateRightPadding(layoutDirection).toPx()).coerceAtLeast(left)
            val bottom = (size.height - contentPadding.calculateBottomPadding().toPx()).coerceAtLeast(top)
            clipRect(left = left, top = top, right = right, bottom = bottom) {
                this@drawWithContent.drawContent()
            }
        }
}

internal object KeyboardNav {
    const val MIN_NAV_KEY_REPEAT_INTERVAL_MS: Long = 120L
    const val NAV_ACTION_NONE: Int = 0
    const val NAV_ACTION_PAGE_FORWARD: Int = 1
    const val NAV_ACTION_PAGE_BACKWARD: Int = 2
    const val NAV_ACTION_HOME: Int = 3
    const val NAV_ACTION_END: Int = 4

    fun isAutoPlayInteractionKey(key: Key): Boolean =
        when (key) {
            Key.DirectionUp,
            Key.DirectionDown,
            Key.DirectionLeft,
            Key.DirectionRight,
            Key.DirectionCenter,
            Key.Enter,
            Key.NumPadEnter,
            Key.PageUp,
            Key.PageDown,
            Key.ChannelUp,
            Key.ChannelDown,
            Key.MoveHome,
            Key.MoveEnd,
            Key.Tab,
            Key.ButtonA,
            Key.ButtonL1,
            Key.ButtonR1,
            -> true
            else -> false
        }

    fun classifyNavigationKey(
        key: Key,
        type: KeyEventType,
    ): Int =
        if (type != KeyEventType.KeyDown) {
            NAV_ACTION_NONE
        } else {
            when (key) {
                Key.PageDown, Key.ChannelDown, Key.ButtonR1 -> NAV_ACTION_PAGE_FORWARD
                Key.PageUp, Key.ChannelUp, Key.ButtonL1 -> NAV_ACTION_PAGE_BACKWARD
                Key.MoveHome -> NAV_ACTION_HOME
                Key.MoveEnd -> NAV_ACTION_END
                else -> NAV_ACTION_NONE
            }
        }

    fun shouldThrottleRepeat(
        action: Int,
        repeatCount: Int,
        eventTimeMs: Long,
        lastHandledTimeMs: Long,
    ): Boolean =
        when {
            repeatCount <= 0 -> false
            action == NAV_ACTION_HOME || action == NAV_ACTION_END -> true
            lastHandledTimeMs == Long.MIN_VALUE -> false
            else -> (eventTimeMs - lastHandledTimeMs) in 0L until MIN_NAV_KEY_REPEAT_INTERVAL_MS
        }

    fun resolveSoundEffect(
        surface: ParchmentSemantics,
        action: Int,
        layoutDirection: LayoutDirection,
    ): Int {
        val forward = action == NAV_ACTION_PAGE_FORWARD || action == NAV_ACTION_END
        val effectiveReverse =
            CircularVirtualSpace.isEffectiveReverseScrolling(
                surface.orientation,
                surface.reverseLayout,
                layoutDirection,
            )
        val physicalForward = forward xor effectiveReverse
        return if (surface.orientation == Orientation.Vertical) {
            if (physicalForward) SoundEffectConstants.NAVIGATION_DOWN else SoundEffectConstants.NAVIGATION_UP
        } else {
            if (physicalForward) SoundEffectConstants.NAVIGATION_RIGHT else SoundEffectConstants.NAVIGATION_LEFT
        }
    }

    fun handleNavigationKey(
        surface: ParchmentSemantics,
        key: Key,
        type: KeyEventType,
    ): Boolean = executeNavigationAction(surface, classifyNavigationKey(key, type))

    internal fun executeNavigationAction(
        surface: ParchmentSemantics,
        action: Int,
        layoutDirection: LayoutDirection = surface.scrollHostState.scrollEngine.layoutDirection,
    ): Boolean =
        when (action) {
            NAV_ACTION_PAGE_FORWARD -> scrollSurfaceByPage(surface, layoutDirection, forward = true)
            NAV_ACTION_PAGE_BACKWARD -> scrollSurfaceByPage(surface, layoutDirection, forward = false)
            NAV_ACTION_HOME -> surface.itemCount > 0 && surface.scrollToIndex(0)
            NAV_ACTION_END -> surface.itemCount > 0 && surface.scrollToIndex(surface.itemCount - 1)
            else -> false
        }

    private fun scrollSurfaceByPage(
        surface: ParchmentSemantics,
        layoutDirection: LayoutDirection,
        forward: Boolean,
    ): Boolean {
        val ready = surface.acceptsInput && surface.scrollHostState.refreshForInput()
        val pageExtent = surface.pageExtent.toFloat()
        val valid = ready && surface.itemCount > 0 && pageExtent > 0f
        if (!valid) return false
        val raw = if (forward) pageExtent else -pageExtent
        val reversed =
            CircularVirtualSpace.isEffectiveReverseScrolling(
                surface.orientation,
                surface.reverseLayout,
                layoutDirection,
            )
        val signed = if (reversed) -raw else raw
        val state = surface.scrollHostState
        val possible = if (signed > 0f) state.canScrollForward else state.canScrollBackward
        return if (possible) {
            surface.scrollFromInput(signed, byPage = true) != 0f
        } else {
            surface.maxScrollOffset > 0L && (state.canScrollForward || state.canScrollBackward)
        }
    }
}
