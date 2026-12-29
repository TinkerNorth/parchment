// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.focus

import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.focus.saveFocusedChild
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.BeyondBoundsLayout
import androidx.compose.ui.layout.BeyondBoundsLayout.BeyondBoundsScope
import androidx.compose.ui.layout.BeyondBoundsLayout.LayoutDirection
import androidx.compose.ui.layout.BeyondBoundsLayoutProviderModifierNode
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics
import androidx.compose.ui.unit.LayoutDirection as ComposeLayoutDirection

private const val FOCUS_HASH_MULTIPLIER = 31

internal class ParchmentBeyondBoundsElement(
    private val navigator: BeyondBoundsNavigator,
    private val orientation: Orientation,
    private val reverseLayout: Boolean,
) : ModifierNodeElement<ParchmentBeyondBoundsNode>() {
    override fun create(): ParchmentBeyondBoundsNode = ParchmentBeyondBoundsNode(navigator, orientation, reverseLayout)

    override fun update(node: ParchmentBeyondBoundsNode) {
        node.navigator = navigator
        node.orientation = orientation
        node.reverseLayout = reverseLayout
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentBeyondBounds"
        properties["orientation"] = orientation
        properties["reverseLayout"] = reverseLayout
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentBeyondBoundsElement) return false
        return navigator == other.navigator &&
            orientation == other.orientation &&
            reverseLayout == other.reverseLayout
    }

    override fun hashCode(): Int {
        var result = navigator.hashCode()
        result = FOCUS_HASH_MULTIPLIER * result + orientation.hashCode()
        result = FOCUS_HASH_MULTIPLIER * result + reverseLayout.hashCode()
        return result
    }
}

internal class ParchmentBeyondBoundsNode(
    var navigator: BeyondBoundsNavigator,
    var orientation: Orientation,
    var reverseLayout: Boolean,
) : Modifier.Node(),
    BeyondBoundsLayoutProviderModifierNode,
    BeyondBoundsLayout,
    FocusPropertiesModifierNode,
    FocusRequesterModifierNode {
    override val beyondBoundsLayout: BeyondBoundsLayout
        get() = this

    override fun applyFocusProperties(focusProperties: FocusProperties) {
        focusProperties.onExit = {
            val saved = saveFocusedChild()
            if (!saved) {
                // No focused child to save for nested focusRestorer() containers.
            }
        }
    }

    override fun <T> layout(
        direction: LayoutDirection,
        block: BeyondBoundsScope.() -> T?,
    ): T? {
        val forward = resolveForward(direction, requireLayoutDirection()) ?: return null
        return navigator.searchBeyondBounds(
            forward = forward,
            focusedBounds = { null },
            maxSteps = FocusNav.MAX_BEYOND_BOUNDS_STEPS,
        ) { hasMore ->
            val scope = if (hasMore) MoreContentScope else ExhaustedScope
            block(scope)
        }
    }

    internal fun resolveForward(
        direction: LayoutDirection,
        layoutDirection: ComposeLayoutDirection,
    ): Boolean? =
        when (direction) {
            LayoutDirection.After -> true
            LayoutDirection.Before -> false
            LayoutDirection.Below -> if (orientation == Orientation.Vertical) !reverseLayout else null
            LayoutDirection.Above -> if (orientation == Orientation.Vertical) reverseLayout else null
            LayoutDirection.Right -> resolveHorizontalDirection(right = true, layoutDirection = layoutDirection)
            LayoutDirection.Left -> resolveHorizontalDirection(right = false, layoutDirection = layoutDirection)
            else -> null
        }

    private fun resolveHorizontalDirection(
        right: Boolean,
        layoutDirection: ComposeLayoutDirection,
    ): Boolean? {
        if (orientation != Orientation.Horizontal) return null
        val effectiveReverse = (layoutDirection == ComposeLayoutDirection.Rtl) xor reverseLayout
        return if (effectiveReverse) !right else right
    }

    private object MoreContentScope : BeyondBoundsScope {
        override val hasMoreContent: Boolean = true
    }

    private object ExhaustedScope : BeyondBoundsScope {
        override val hasMoreContent: Boolean = false
    }
}

internal class ParchmentKeyboardNavElement(
    private val surface: ParchmentSemantics,
    private val explicitLayoutDirection: ComposeLayoutDirection?,
) : ModifierNodeElement<ParchmentKeyboardNavNode>() {
    override fun create(): ParchmentKeyboardNavNode = ParchmentKeyboardNavNode(surface, explicitLayoutDirection)

    override fun update(node: ParchmentKeyboardNavNode) {
        node.surface = surface
        node.explicitLayoutDirection = explicitLayoutDirection
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentKeyboardNav"
        properties["orientation"] = surface.orientation
        properties["reverseLayout"] = surface.reverseLayout
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentKeyboardNavElement) return false
        return surface == other.surface && explicitLayoutDirection == other.explicitLayoutDirection
    }

    override fun hashCode(): Int {
        val dirHash = explicitLayoutDirection?.hashCode() ?: 0
        return FOCUS_HASH_MULTIPLIER * surface.hashCode() + dirHash
    }
}

/**
 * Dedicated keyboard/TV page/channel/shoulder/Home/End navigation, sound feedback, auto-play key
 * snooping, and descendant focus observation node decoupled from TalkBack semantics.
 */
internal class ParchmentKeyboardNavNode(
    var surface: ParchmentSemantics,
    var explicitLayoutDirection: ComposeLayoutDirection?,
) : Modifier.Node(),
    KeyInputModifierNode,
    FocusEventModifierNode,
    FocusRequesterModifierNode,
    CompositionLocalConsumerModifierNode {
    private var lastNavKeyTimeMs: Long = Long.MIN_VALUE
    private var pendingFocusView: View? = null
    private var pendingFocusRunnable: Runnable? = null

    override fun onFocusEvent(focusState: FocusState) {
        surface.scrollHostState.hasFocusedDescendant = focusState.isFocused || focusState.hasFocus
    }

    override fun onDetach() {
        cancelPendingFocus()
        surface.scrollHostState.hasFocusedDescendant = false
        surface.scrollHostState.suppressOffscreenPinned = false
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        if (event.type == KeyEventType.KeyDown && KeyboardNav.isAutoPlayInteractionKey(event.key)) {
            surface.scrollHostState.keyInteractionEpoch++
        }
        return false
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val action = KeyboardNav.classifyNavigationKey(event.key, event.type)
        val native = event.nativeKeyEvent
        val eventTimeMs = if (native.eventTime > 0L) native.eventTime else SystemClock.uptimeMillis()
        val throttled =
            action != KeyboardNav.NAV_ACTION_NONE &&
                KeyboardNav.shouldThrottleRepeat(action, native.repeatCount, eventTimeMs, lastNavKeyTimeMs)
        return when {
            action == KeyboardNav.NAV_ACTION_NONE -> false
            throttled -> true
            else -> dispatchNavigationKey(action, eventTimeMs)
        }
    }

    private fun dispatchNavigationKey(
        action: Int,
        eventTimeMs: Long,
    ): Boolean {
        val resolvedDirection =
            explicitLayoutDirection ?: if (isAttached) requireLayoutDirection() else ComposeLayoutDirection.Ltr
        val state = surface.scrollHostState
        val previousOffset = surface.scrollOffset
        state.suppressOffscreenPinned = true
        val handled = KeyboardNav.executeNavigationAction(surface, action)
        if (!handled) {
            state.suppressOffscreenPinned = false
            return false
        }
        lastNavKeyTimeMs = eventTimeMs
        val view = if (isAttached) currentValueOf(LocalView) else null
        if (view != null && view.isSoundEffectsEnabled) {
            view.playSoundEffect(KeyboardNav.resolveSoundEffect(surface, action, resolvedDirection))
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
}
