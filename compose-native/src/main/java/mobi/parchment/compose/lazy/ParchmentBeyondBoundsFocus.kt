// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.SoundEffectConstants
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.saveFocusedChild
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.layout.BeyondBoundsLayout
import androidx.compose.ui.layout.BeyondBoundsLayout.BeyondBoundsScope
import androidx.compose.ui.layout.BeyondBoundsLayout.LayoutDirection
import androidx.compose.ui.layout.BeyondBoundsLayoutProviderModifierNode
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import kotlin.math.abs
import androidx.compose.ui.unit.LayoutDirection as ComposeLayoutDirection

internal const val MAX_BEYOND_BOUNDS_STEPS: Int = 8
internal const val MIN_NAV_KEY_REPEAT_INTERVAL_MS: Long = 120L
internal const val WRAP_ANY_INDEX: Int = -2
internal const val NAV_ACTION_NONE: Int = 0
internal const val NAV_ACTION_PAGE_FORWARD: Int = 1
internal const val NAV_ACTION_PAGE_BACKWARD: Int = 2
internal const val NAV_ACTION_HOME: Int = 3
internal const val NAV_ACTION_END: Int = 4
internal val EMPTY_PINNED_INDICES: IntArray = IntArray(0)

private const val DEFAULT_TV_PIVOT_FRACTION = 0.3f
private const val HASH_MULTIPLIER = 31

/**
 * Leanback-style TV focus-pivot [BringIntoViewSpec] aligning the focused item to a fixed fraction
 * of the scrollable viewport while respecting an optional leading inset (such as pinned sticky
 * headers or floating top chrome).
 *
 * By default, the leading edge of the focused item ([itemFraction] `= 0f`) aligns to 30% of the
 * unobstructed viewport extent ([pivotFraction] `= 0.3f`), matching Android TV and Google TV
 * browse-row alignment. When an item fits within the unobstructed viewport and aligning to the
 * pivot would clip its trailing edge, the target position is clamped so the entire item remains
 * visible.
 *
 * Provide this spec via `LocalBringIntoViewSpec` around any native Parchment lazy layout to opt
 * into TV pivot scrolling.
 *
 * @param pivotFraction fraction in `[0f, 1f]` of the unobstructed viewport extent where the
 *   focused item aligns
 * @param itemFraction fraction in `[0f, 1f]` of the focused item's extent anchored to the pivot
 *   line (`0f` aligns the leading edge, `0.5f` centers the item)
 * @param leadingInsetPx provider returning the leading occluded inset in pixels subtracted from
 *   the available viewport before computing the pivot line
 */
@Stable
public class ParchmentPivotBringIntoViewSpec(
    public val pivotFraction: Float = DEFAULT_TV_PIVOT_FRACTION,
    public val itemFraction: Float = 0f,
    public val leadingInsetPx: () -> Float = { 0f },
) : BringIntoViewSpec {
    init {
        require(pivotFraction.isFinite() && pivotFraction in 0f..1f) {
            "pivotFraction must be finite and in [0f, 1f]."
        }
        require(itemFraction.isFinite() && itemFraction in 0f..1f) {
            "itemFraction must be finite and in [0f, 1f]."
        }
    }

    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        if (!isValidBringIntoViewInput(offset, size, containerSize)) return 0f
        val rawInset = leadingInsetPx()
        val inset = if (rawInset.isFinite()) rawInset.coerceIn(0f, containerSize) else 0f
        val available = (containerSize - inset).coerceAtLeast(0f)
        val itemExtent = abs(size)
        val rawTarget = inset + pivotFraction * available - itemFraction * itemExtent
        val clampedTarget =
            if (itemExtent <= available) {
                rawTarget.coerceIn(inset, containerSize - itemExtent)
            } else {
                rawTarget.coerceAtLeast(inset)
            }
        return offset - clampedTarget
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentPivotBringIntoViewSpec) return false
        return pivotFraction == other.pivotFraction &&
            itemFraction == other.itemFraction &&
            leadingInsetPx == other.leadingInsetPx
    }

    override fun hashCode(): Int {
        var result = pivotFraction.hashCode()
        result = HASH_MULTIPLIER * result + itemFraction.hashCode()
        result = HASH_MULTIPLIER * result + leadingInsetPx.hashCode()
        return result
    }

    override fun toString(): String = "ParchmentPivotBringIntoViewSpec(pivot=$pivotFraction, item=$itemFraction)"
}

/**
 * Marks a scrollable row, shelf, or grid container as a TV focus group that automatically saves
 * and restores its last focused child when D-pad focus leaves and re-enters the container.
 *
 * Combines Compose's [focusRestorer] and [focusGroup] modifiers in the required order so moving
 * vertically across nested horizontal browse shelves (such as [LazyParchmentShelf]) returns focus
 * to each shelf's previously focused item rather than resetting to the nearest geometric edge.
 *
 * @param fallback optional [FocusRequester] focused when restoring focus into a group that has no
 *   previously saved child or whose saved child is no longer composed
 * @return a [Modifier] applying focus restoration and focus grouping
 */
public fun Modifier.parchmentTvFocusGroup(fallback: FocusRequester = FocusRequester.Default): Modifier =
    this.focusRestorer(fallback).focusGroup()

internal class StickyInsetBringIntoViewSpec(
    private val delegate: BringIntoViewSpec,
    private val leadingInsetPx: () -> Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        if (!isValidBringIntoViewInput(offset, size, containerSize)) return 0f
        val rawInset = leadingInsetPx()
        val maxInset = (containerSize - 1f).coerceAtLeast(0f)
        val inset = if (rawInset.isFinite()) rawInset.coerceIn(0f, maxInset) else 0f
        return if (inset <= 0f) {
            delegate.calculateScrollDistance(offset, size, containerSize)
        } else {
            delegate.calculateScrollDistance(
                offset = offset - inset,
                size = size,
                containerSize = containerSize - inset,
            )
        }
    }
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
        val matches = index == targetIndex || index == WRAP_ANY_INDEX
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

internal fun collectPinnedIndices(
    state: ParchmentState,
    resolver: ScrollTargetResolver,
): IntArray {
    val pinnedItems = state.pinnedItems
    val size = pinnedItems.size
    val count = resolver.itemCount
    if (state.suppressOffscreenPinned || size == 0 || count <= 0) return EMPTY_PINNED_INDICES
    val out = IntArray(size)
    var outCount = 0
    for (i in 0 until size) {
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

internal fun <T> runBeyondBoundsFocusSearch(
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

internal fun classifyParchmentNavigationKey(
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

internal fun shouldThrottleNavigationRepeat(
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

internal fun resolveNavigationSoundEffect(
    surface: ParchmentSemantics,
    action: Int,
    layoutDirection: ComposeLayoutDirection,
): Int {
    val forward = action == NAV_ACTION_PAGE_FORWARD || action == NAV_ACTION_END
    val effectiveReverse = isEffectiveReverseScrolling(surface.orientation, surface.reverseLayout, layoutDirection)
    val physicalForward = forward xor effectiveReverse
    return if (surface.orientation == Orientation.Vertical) {
        if (physicalForward) SoundEffectConstants.NAVIGATION_DOWN else SoundEffectConstants.NAVIGATION_UP
    } else {
        if (physicalForward) SoundEffectConstants.NAVIGATION_RIGHT else SoundEffectConstants.NAVIGATION_LEFT
    }
}

private fun isValidBringIntoViewInput(
    offset: Float,
    size: Float,
    containerSize: Float,
): Boolean = offset.isFinite() && size.isFinite() && containerSize.isFinite() && containerSize > 0f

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

internal inline fun <T> runBeyondBoundsSteps(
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
        result = HASH_MULTIPLIER * result + orientation.hashCode()
        result = HASH_MULTIPLIER * result + reverseLayout.hashCode()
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
            maxSteps = MAX_BEYOND_BOUNDS_STEPS,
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
