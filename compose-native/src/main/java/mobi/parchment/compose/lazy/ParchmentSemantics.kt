// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.getScrollViewportLength
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.indexForKey
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.scrollByOffset
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.LayoutDirection

private const val CIRCULAR_FALLBACK_CYCLES = 2048L

internal interface ParchmentSemantics {
    val scrollHostState: ParchmentState
    val orientation: Orientation
    val reverseLayout: Boolean
    val lineCount: Int
    val itemCount: Int
        get() = lineCount
    val breadthUnits: Int
    val viewportExtent: Int
    val scrollOffset: Long
    val maxScrollOffset: Long
    val isCircular: Boolean
        get() = false
    val circularPeriod: Long
        get() = 0L

    fun indexForKey(key: Any): Int

    fun scrollToIndex(position: Int): Boolean
}

internal fun isEffectiveReverseScrolling(
    orientation: Orientation,
    reverseLayout: Boolean,
    layoutDirection: LayoutDirection,
): Boolean = reverseLayout xor (orientation == Orientation.Horizontal && layoutDirection == LayoutDirection.Rtl)

internal fun resolveCircularSemanticsPeriod(surface: ParchmentSemantics): Long {
    val explicit = surface.circularPeriod
    val maxOffset = surface.maxScrollOffset
    return when {
        explicit > 0L -> explicit
        maxOffset <= 0L -> 0L
        maxOffset >= CIRCULAR_FALLBACK_CYCLES -> (maxOffset / CIRCULAR_FALLBACK_CYCLES).coerceAtLeast(1L)
        else -> maxOffset
    }
}

internal fun createScrollAxisRange(
    surface: ParchmentSemantics,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    isCircular: Boolean = surface.isCircular,
): ScrollAxisRange = createScrollAxisRange(surface, layoutDirection) { isCircular }

private fun createScrollAxisRange(
    surface: ParchmentSemantics,
    layoutDirection: LayoutDirection,
    circularProvider: () -> Boolean,
): ScrollAxisRange {
    val reverseScrolling =
        isEffectiveReverseScrolling(
            orientation = surface.orientation,
            reverseLayout = surface.reverseLayout,
            layoutDirection = layoutDirection,
        )
    return ScrollAxisRange(
        value = {
            if (circularProvider()) {
                val period = resolveCircularSemanticsPeriod(surface)
                if (period > 0L) wrapCircularPosition(surface.scrollOffset, period).toFloat() else 0f
            } else {
                surface.scrollOffset.toFloat()
            }
        },
        maxValue = {
            if (circularProvider()) {
                resolveCircularSemanticsPeriod(surface).toFloat()
            } else {
                surface.maxScrollOffset.toFloat()
            }
        },
        reverseScrolling = reverseScrolling,
    )
}

internal fun scrollSurfaceByDelta(
    surface: ParchmentSemantics,
    x: Float,
    y: Float,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): Boolean {
    val raw = if (surface.orientation == Orientation.Vertical) y else x
    if (!raw.isFinite() || raw == 0f) return false
    val effectiveReverse = isEffectiveReverseScrolling(surface.orientation, surface.reverseLayout, layoutDirection)
    val signed = if (effectiveReverse) -raw else raw
    val consumed = surface.scrollHostState.dispatchRawDelta(signed)
    return consumed != 0f
}

internal suspend fun scrollSurfaceByOffset(
    surface: ParchmentSemantics,
    delta: Offset,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): Offset {
    val vertical = surface.orientation == Orientation.Vertical
    val raw = if (vertical) delta.y else delta.x
    if (!raw.isFinite() || raw == 0f) return Offset.Zero
    val effectiveReverse = isEffectiveReverseScrolling(surface.orientation, surface.reverseLayout, layoutDirection)
    val signed = if (effectiveReverse) -raw else raw
    var consumedSigned = 0f
    surface.scrollHostState.scroll {
        consumedSigned = scrollBy(signed)
    }
    val consumedLogical = if (effectiveReverse) -consumedSigned else consumedSigned
    return if (vertical) Offset(0f, consumedLogical) else Offset(consumedLogical, 0f)
}

internal fun handleParchmentNavigationKey(
    surface: ParchmentSemantics,
    key: Key,
    type: KeyEventType,
    @Suppress("UNUSED_PARAMETER") layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): Boolean = executeNavigationAction(surface, classifyParchmentNavigationKey(key, type))

private fun executeNavigationAction(
    surface: ParchmentSemantics,
    action: Int,
): Boolean =
    when (action) {
        NAV_ACTION_PAGE_FORWARD -> scrollSurfaceByPage(surface, forward = true)
        NAV_ACTION_PAGE_BACKWARD -> scrollSurfaceByPage(surface, forward = false)
        NAV_ACTION_HOME -> surface.itemCount > 0 && surface.scrollToIndex(0)
        NAV_ACTION_END -> surface.itemCount > 0 && surface.scrollToIndex(surface.itemCount - 1)
        else -> false
    }

private fun scrollSurfaceByPage(
    surface: ParchmentSemantics,
    forward: Boolean,
): Boolean {
    val pageExtent = surface.viewportExtent.toFloat()
    val valid = surface.itemCount > 0 && pageExtent.isFinite() && pageExtent > 0f
    if (!valid) return false
    val raw = if (forward) pageExtent else -pageExtent
    val signed = if (surface.reverseLayout) -raw else raw
    val consumed = surface.scrollHostState.dispatchRawDelta(signed)
    val scrollable =
        surface.maxScrollOffset > 0L &&
            (surface.scrollHostState.canScrollForward || surface.scrollHostState.canScrollBackward)
    return consumed != 0f || scrollable
}

internal fun Modifier.parchmentSemantics(
    surface: ParchmentSemantics,
    layoutDirection: LayoutDirection? = null,
    isCircular: Boolean? = null,
): Modifier =
    this.then(
        ParchmentSemanticsElement(
            surface = surface,
            orientation = surface.orientation,
            reverseLayout = surface.reverseLayout,
            circular = isCircular ?: surface.isCircular,
            explicitLayoutDirection = layoutDirection,
            explicitCircular = isCircular,
        ),
    )

private const val HASH_MULTIPLIER = 31

private class ParchmentSemanticsElement(
    private val surface: ParchmentSemantics,
    private val orientation: Orientation,
    private val reverseLayout: Boolean,
    private val circular: Boolean,
    private val explicitLayoutDirection: LayoutDirection?,
    private val explicitCircular: Boolean?,
) : ModifierNodeElement<ParchmentSemanticsNode>() {
    override fun create(): ParchmentSemanticsNode =
        ParchmentSemanticsNode(
            surface = surface,
            explicitLayoutDirection = explicitLayoutDirection,
            explicitCircular = explicitCircular,
        ).also {
            it.lastOrientation = orientation
            it.lastReverseLayout = reverseLayout
            it.lastCircular = circular
        }

    override fun update(node: ParchmentSemanticsNode) {
        val surfaceChanged =
            node.surface !== surface ||
                node.explicitLayoutDirection != explicitLayoutDirection ||
                node.explicitCircular != explicitCircular
        val configChanged =
            node.lastOrientation != orientation ||
                node.lastReverseLayout != reverseLayout ||
                node.lastCircular != circular
        node.surface = surface
        node.lastOrientation = orientation
        node.lastReverseLayout = reverseLayout
        node.lastCircular = circular
        node.explicitLayoutDirection = explicitLayoutDirection
        node.explicitCircular = explicitCircular
        if (surfaceChanged || configChanged) {
            node.invalidateSemantics()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentSemantics"
        properties["orientation"] = orientation
        properties["reverseLayout"] = reverseLayout
        properties["isCircular"] = circular
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentSemanticsElement) return false
        return surface == other.surface &&
            orientation == other.orientation &&
            reverseLayout == other.reverseLayout &&
            circular == other.circular &&
            explicitLayoutDirection == other.explicitLayoutDirection &&
            explicitCircular == other.explicitCircular
    }

    override fun hashCode(): Int {
        var result = surface.hashCode()
        result = HASH_MULTIPLIER * result + orientation.hashCode()
        result = HASH_MULTIPLIER * result + reverseLayout.hashCode()
        result = HASH_MULTIPLIER * result + circular.hashCode()
        result = HASH_MULTIPLIER * result + (explicitLayoutDirection?.hashCode() ?: 0)
        result = HASH_MULTIPLIER * result + (explicitCircular?.hashCode() ?: 0)
        return result
    }
}

private class ParchmentSemanticsNode(
    var surface: ParchmentSemantics,
    var explicitLayoutDirection: LayoutDirection?,
    var explicitCircular: Boolean?,
) : Modifier.Node(),
    SemanticsModifierNode,
    KeyInputModifierNode,
    FocusEventModifierNode,
    FocusRequesterModifierNode,
    CompositionLocalConsumerModifierNode {
    private var lastNavKeyTimeMs: Long = Long.MIN_VALUE
    private var pendingFocusView: View? = null
    private var pendingFocusRunnable: Runnable? = null

    var lastOrientation: Orientation = surface.orientation
    var lastReverseLayout: Boolean = surface.reverseLayout
    var lastCircular: Boolean = explicitCircular ?: surface.isCircular

    override fun onFocusEvent(focusState: FocusState) {
        surface.scrollHostState.hasFocusedDescendant = focusState.isFocused || focusState.hasFocus
    }

    override fun onDetach() {
        cancelPendingFocus()
        surface.scrollHostState.hasFocusedDescendant = false
        surface.scrollHostState.suppressOffscreenPinned = false
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        if (event.type == KeyEventType.KeyDown && isAutoPlayInteractionKey(event.key)) {
            surface.scrollHostState.keyInteractionEpoch++
        }
        return false
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val action = classifyParchmentNavigationKey(event.key, event.type)
        val native = event.nativeKeyEvent
        val eventTimeMs = if (native.eventTime > 0L) native.eventTime else SystemClock.uptimeMillis()
        val throttled =
            action != NAV_ACTION_NONE &&
                shouldThrottleNavigationRepeat(action, native.repeatCount, eventTimeMs, lastNavKeyTimeMs)
        return when {
            action == NAV_ACTION_NONE -> false
            throttled -> true
            else -> dispatchNavigationKey(action, eventTimeMs)
        }
    }

    private fun dispatchNavigationKey(
        action: Int,
        eventTimeMs: Long,
    ): Boolean {
        val resolvedDirection =
            explicitLayoutDirection ?: if (isAttached) requireLayoutDirection() else LayoutDirection.Ltr
        val state = surface.scrollHostState
        val previousOffset = surface.scrollOffset
        state.suppressOffscreenPinned = true
        val handled = executeNavigationAction(surface, action)
        if (!handled) {
            state.suppressOffscreenPinned = false
            return false
        }
        lastNavKeyTimeMs = eventTimeMs
        val view = if (isAttached) currentValueOf(LocalView) else null
        if (view != null && view.isSoundEffectsEnabled) {
            view.playSoundEffect(resolveNavigationSoundEffect(surface, action, resolvedDirection))
        }
        if (surface.scrollOffset != previousOffset && view != null) {
            retainFocusInViewport(view)
        } else {
            state.suppressOffscreenPinned = false
        }
        return true
    }

    private fun retainFocusInViewport(view: View) {
        val state = surface.scrollHostState
        state.scrollEngine.host?.forceRemeasure()
        val movedNow = requestFocus()
        cancelPendingFocus()
        val callback =
            Runnable {
                pendingFocusRunnable = null
                pendingFocusView = null
                try {
                    if (isAttached && !movedNow) {
                        val refocused = requestFocus()
                        if (!refocused) {
                            state.suppressOffscreenPinned = false
                        }
                    }
                } finally {
                    state.suppressOffscreenPinned = false
                }
            }
        pendingFocusView = view
        pendingFocusRunnable = callback
        if (!view.post(callback)) {
            pendingFocusView = null
            pendingFocusRunnable = null
            state.suppressOffscreenPinned = false
        }
    }

    private fun cancelPendingFocus() {
        val view = pendingFocusView
        val runnable = pendingFocusRunnable
        if (view != null && runnable != null) {
            view.removeCallbacks(runnable)
        }
        pendingFocusView = null
        pendingFocusRunnable = null
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val resolvedDirection = explicitLayoutDirection ?: requireLayoutDirection()
        isTraversalGroup = true
        val vertical = surface.orientation == Orientation.Vertical
        collectionInfo =
            if (vertical) {
                CollectionInfo(rowCount = surface.lineCount, columnCount = surface.breadthUnits)
            } else {
                CollectionInfo(rowCount = surface.breadthUnits, columnCount = surface.lineCount)
            }
        val axisRange =
            createScrollAxisRange(
                surface = surface,
                layoutDirection = resolvedDirection,
                circularProvider = { explicitCircular ?: surface.isCircular },
            )
        if (vertical) {
            verticalScrollAxisRange = axisRange
        } else {
            horizontalScrollAxisRange = axisRange
        }
        getScrollViewportLength { surface.viewportExtent.toFloat() }
        indexForKey { key -> surface.indexForKey(key) }
        scrollToIndex { position -> surface.scrollToIndex(position) }
        scrollBy { x, y ->
            val currentDirection =
                explicitLayoutDirection ?: if (isAttached) requireLayoutDirection() else resolvedDirection
            scrollSurfaceByDelta(surface, x, y, currentDirection)
        }
        scrollByOffset { delta ->
            val currentDirection =
                explicitLayoutDirection ?: if (isAttached) requireLayoutDirection() else resolvedDirection
            scrollSurfaceByOffset(surface, delta, currentDirection)
        }
    }
}
