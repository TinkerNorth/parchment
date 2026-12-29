// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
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
 * Draw-phase decoration state describing an individual item slot's scroll progress,
 * visibility fraction, and focus state.
 *
 * Reused across draw frames by [Modifier.parchmentSlotDecoration] to avoid per-frame allocations.
 *
 * @param index zero-based item index within the layout
 * @param key stable 64-bit item key
 * @param progress clamped normalized viewport progress in `[-1f, 1f]`
 * @param isFocused whether the slot or a descendant currently holds Compose focus
 * @param visibleFraction fraction of the slot overlapping the viewport in `[0f, 1f]`
 */
@Stable
public class ParchmentSlotDecorationState(
    index: Int,
    key: Long,
    progress: Float,
    isFocused: Boolean,
    visibleFraction: Float,
) {
    private var _index: Int = index
    private var _key: Long = key
    private var _progress: Float = progress
    private var _isFocused: Boolean = isFocused
    private var _visibleFraction: Float = visibleFraction

    /** Zero-based item index within the layout. */
    public val index: Int
        get() = _index

    /** Stable 64-bit item key. */
    public val key: Long
        get() = _key

    /** Clamped normalized viewport progress in `[-1f, 1f]` where `0f` is centered. */
    public val progress: Float
        get() = _progress

    /** Whether the slot or one of its descendants currently holds Compose focus. */
    public val isFocused: Boolean
        get() = _isFocused

    /** Fraction of the slot currently overlapping the viewport in `[0f, 1f]`. */
    public val visibleFraction: Float
        get() = _visibleFraction

    internal fun update(
        index: Int,
        key: Long,
        progress: Float,
        isFocused: Boolean,
        visibleFraction: Float,
    ) {
        _index = index
        _key = key
        _progress = progress
        _isFocused = isFocused
        _visibleFraction = visibleFraction
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentSlotDecorationState) return false
        val identityMatches = _index == other._index && _key == other._key && _isFocused == other._isFocused
        return identityMatches && _progress == other._progress && _visibleFraction == other._visibleFraction
    }

    override fun hashCode(): Int {
        var result = _index
        result = HASH_MULTIPLIER * result + _key.hashCode()
        result = HASH_MULTIPLIER * result + _progress.hashCode()
        result = HASH_MULTIPLIER * result + _isFocused.hashCode()
        result = HASH_MULTIPLIER * result + _visibleFraction.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentSlotDecorationState(index=$_index, key=$_key, " +
            "progress=$_progress, isFocused=$_isFocused)"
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
    private val reusablePose: MutableSpatialPose = MutableSpatialPose()
    private val reusableSlotState: ParchmentSlotDecorationState =
        ParchmentSlotDecorationState(itemIndex, itemKey, 0f, false, 0f)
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
        val info = state.layoutInfo
        val item = info.findVisibleItem(itemIndex)
        val isRtl = requireLayoutDirection() == LayoutDirection.Rtl
        if (item != null) {
            populateSpatialPose(info, item, 0f, reusablePose, isRtl = isRtl)
            reusableSlotState.update(
                index = itemIndex,
                key = itemKey,
                progress = reusablePose.normalizedProgress,
                isFocused = isFocused,
                visibleFraction = reusablePose.visibleFraction,
            )
        } else {
            reusableSlotState.update(
                index = itemIndex,
                key = itemKey,
                progress = 0f,
                isFocused = isFocused,
                visibleFraction = 0f,
            )
        }
        with(decoration) {
            drawSlot(reusableSlotState)
        }
    }
}
