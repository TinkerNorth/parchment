// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.internal.motion.populateSpatialPose

private const val HASH_MULTIPLIER = 31

/**
 * Read-only view of a slot during [ParchmentSlotDecoration.drawSlot]. The node reuses this
 * scope across draws. Copy any values needed later instead of retaining the scope.
 */
public interface ParchmentSlotDecorationScope {
    /** Zero-based item index within the layout. */
    public val index: Int

    /** Stable 64-bit item key. */
    public val key: Long

    /** Normalized viewport progress in `[-1f, 1f]`, centered at `0f`. */
    public val progress: Float

    /** Whether the slot or a descendant currently holds focus. */
    public val isFocused: Boolean

    /** Fraction of the slot overlapping the viewport, or zero when absent. */
    public val visibleFraction: Float
}

/**
 * Draw-phase per-slot decoration hook (for progress tints, focus rings, or custom slot framing)
 * that executes without recomposing item content.
 */
@Immutable
public fun interface ParchmentSlotDecoration {
    /**
     * Draws a slot. Call `drawContent()` to include its contents.
     *
     * @param scope Slot metrics valid only for this call.
     */
    public fun ContentDrawScope.drawSlot(scope: ParchmentSlotDecorationScope)
}

/**
 * Attaches an opt-in draw-phase [ParchmentSlotDecoration] to an item slot without recomposing the
 * item when scroll progress or focus state updates.
 *
 * @param state Scroll state of the containing layout.
 * @param itemIndex Current zero-based item index.
 * @param itemKey Stable key of the item at [itemIndex].
 * @param decoration Draw callback, or null to disable decoration.
 * @return This modifier with the requested decoration attached.
 */
public fun Modifier.parchmentSlotDecoration(
    state: ParchmentState,
    itemIndex: Int,
    itemKey: Long,
    decoration: ParchmentSlotDecoration?,
): Modifier =
    if (decoration == null) {
        this
    } else {
        this.then(SlotDecorationElement(state, itemIndex, itemKey, decoration))
    }

private class SlotDecorationElement(
    private val state: ParchmentState,
    private val itemIndex: Int,
    private val itemKey: Long,
    private val decoration: ParchmentSlotDecoration,
) : ModifierNodeElement<SlotDecorationNode>() {
    override fun create(): SlotDecorationNode = SlotDecorationNode(state, itemIndex, itemKey, decoration)

    override fun update(node: SlotDecorationNode) {
        node.updateTarget(state, itemIndex, itemKey, decoration)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentSlotDecoration"
        properties["itemIndex"] = itemIndex
        properties["itemKey"] = itemKey
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SlotDecorationElement) return false
        return state == other.state &&
            itemIndex == other.itemIndex &&
            itemKey == other.itemKey &&
            decoration == other.decoration
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = HASH_MULTIPLIER * result + itemIndex
        result = HASH_MULTIPLIER * result + itemKey.hashCode()
        result = HASH_MULTIPLIER * result + decoration.hashCode()
        return result
    }
}

private class SlotDecorationNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var itemKey: Long,
    private var decoration: ParchmentSlotDecoration,
) : Modifier.Node(),
    DrawModifierNode,
    FocusEventModifierNode,
    ParchmentSlotDecorationScope {
    private val reusablePose: MutableSpatialPose = MutableSpatialPose()
    override val index get() = itemIndex
    override val key get() = itemKey
    override val progress get() = reusablePose.normalizedProgress
    override val visibleFraction get() = reusablePose.visibleFraction
    override var isFocused = false
        private set

    override fun onDetach() {
        isFocused = false
    }

    fun updateTarget(
        nextState: ParchmentState,
        nextIndex: Int,
        nextKey: Long,
        nextDecoration: ParchmentSlotDecoration,
    ) {
        state = nextState
        itemIndex = nextIndex
        itemKey = nextKey
        decoration = nextDecoration
        invalidateDraw()
    }

    override fun onFocusEvent(focusState: FocusState) {
        val nextFocused = focusState.isFocused || focusState.hasFocus
        if (isFocused != nextFocused) {
            isFocused = nextFocused
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val info = state.layoutInfo
        val item = info.findVisibleItem(itemIndex)
        if (item != null && item.key == itemKey) {
            val isRtl = requireLayoutDirection() == LayoutDirection.Rtl
            populateSpatialPose(info, item, 0f, reusablePose, isRtl = isRtl)
        } else {
            reusablePose.normalizedProgress = 0f
            reusablePose.visibleFraction = 0f
        }
        with(decoration) {
            drawSlot(this@SlotDecorationNode)
        }
    }
}
