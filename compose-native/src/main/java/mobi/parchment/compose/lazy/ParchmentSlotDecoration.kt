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

private const val HASH_MULTIPLIER = 31

/**
 * Immutable draw-phase decoration state describing an individual item slot's scroll progress,
 * visibility fraction, and focus state.
 */
@Immutable
public class ParchmentSlotDecorationState(
    public val index: Int,
    public val key: Long,
    public val progress: Float,
    public val isFocused: Boolean,
    public val visibleFraction: Float,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentSlotDecorationState) return false
        val identityMatches = index == other.index && key == other.key && isFocused == other.isFocused
        return identityMatches && progress == other.progress && visibleFraction == other.visibleFraction
    }

    override fun hashCode(): Int {
        var result = index
        result = HASH_MULTIPLIER * result + key.hashCode()
        result = HASH_MULTIPLIER * result + progress.hashCode()
        result = HASH_MULTIPLIER * result + isFocused.hashCode()
        result = HASH_MULTIPLIER * result + visibleFraction.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentSlotDecorationState(index=$index, key=$key, " +
            "progress=$progress, isFocused=$isFocused)"
}

/**
 * Draw-phase per-slot decoration hook (for progress tints, focus rings, or custom slot framing)
 * that executes without recomposing item content.
 */
@Immutable
public fun interface ParchmentSlotDecoration {
    public fun ContentDrawScope.drawSlot(state: ParchmentSlotDecorationState)
}

/**
 * Attaches an opt-in draw-phase [ParchmentSlotDecoration] to an item slot without recomposing the
 * item when scroll progress or focus state updates.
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

internal fun computeSlotDecorationState(
    state: ParchmentState,
    itemIndex: Int,
    itemKey: Long,
    isFocused: Boolean,
    isRtl: Boolean,
): ParchmentSlotDecorationState {
    val pose = ParchmentMotionPose.compute(state.layoutInfo, itemIndex, reducedMotion = false, isRtl = isRtl)
    return ParchmentSlotDecorationState(
        index = itemIndex,
        key = itemKey,
        progress = pose?.normalizedProgress ?: 0f,
        isFocused = isFocused,
        visibleFraction = pose?.visibleFraction ?: 0f,
    )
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
    FocusEventModifierNode {
    private var isFocused: Boolean = false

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
        val isRtl = requireLayoutDirection() == LayoutDirection.Rtl
        val slotState = computeSlotDecorationState(state, itemIndex, itemKey, isFocused, isRtl)
        with(decoration) {
            drawSlot(slotState)
        }
    }
}
