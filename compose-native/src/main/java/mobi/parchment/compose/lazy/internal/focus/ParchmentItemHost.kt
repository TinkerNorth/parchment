// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.focus

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.toComposeRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.modifier.ModifierLocalModifierNode
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.Density
import mobi.parchment.compose.lazy.internal.core.ParchmentItemMeasure
import mobi.parchment.compose.lazy.internal.core.ParchmentSemantics

internal val LocalParchmentSurface = staticCompositionLocalOf<ParchmentSemantics?> { null }

@Composable
internal fun Modifier.parchmentItemFocusAndSemantics(
    key: Any,
    index: Int,
    measure: ParchmentItemMeasure? = null,
): Modifier {
    val surface = LocalParchmentSurface.current ?: return this
    return then(ItemElement(surface, key, index, measure))
}

internal class ItemElement(
    @JvmField val surface: ParchmentSemantics,
    @JvmField val key: Any,
    @JvmField val index: Int,
    @JvmField val measure: ParchmentItemMeasure?,
) : ModifierNodeElement<ItemNode>() {
    override fun equals(other: Any?): Boolean =
        other is ItemElement &&
            surface === other.surface &&
            key == other.key &&
            index == other.index &&
            measure === other.measure

    override fun hashCode(): Int = key.hashCode() xor surface.hashCode()

    override fun create(): ItemNode = ItemNode(this)

    override fun update(node: ItemNode) {
        node.update(this)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentItem"
        properties["key"] = key
        properties["index"] = index
    }
}

internal interface SpatialCellSemanticsHost {
    fun syncCellSemantics(
        node: ItemNode,
        attached: Boolean,
    ): CollectionItemInfo?
}

internal class ItemNode(
    @JvmField internal var item: ItemElement,
) : Modifier.Node(),
    CompositionLocalConsumerModifierNode,
    FocusEventModifierNode,
    FocusPropertiesModifierNode,
    FocusRequesterModifierNode,
    LayoutAwareModifierNode,
    ModifierLocalModifierNode,
    ParentDataModifierNode,
    SemanticsModifierNode {
    private var readingEditorBounds = false

    @JvmField internal var semanticsSlot: Int = -1

    @JvmField internal var reportedRow: Int = -1

    @JvmField internal var reportedColumn: Int = -1

    override fun onPlaced(coordinates: LayoutCoordinates) {
        val focus = memory
        if (focus.hasActivePlacementWatch) {
            focus.onPlaced(item.key, this)
        }
    }

    override fun onReset() {
        if (semanticsSlot >= 0) {
            (item.surface as? SpatialCellSemanticsHost)?.syncCellSemantics(this, attached = false)
        }
        memory.detach(this)
    }

    override fun onDetach() {
        if (semanticsSlot >= 0) {
            (item.surface as? SpatialCellSemanticsHost)?.syncCellSemantics(this, attached = false)
        }
        memory.detach(this)
    }

    fun update(next: ItemElement) {
        val surfaceChanged = item.surface !== next.surface
        val indexChanged = item.index != next.index
        if (surfaceChanged && semanticsSlot >= 0) {
            (item.surface as? SpatialCellSemanticsHost)?.syncCellSemantics(this, attached = false)
        }
        if (surfaceChanged || item.key != next.key) memory.detach(this)
        item = next
        if (isAttached && (surfaceChanged || indexChanged)) invalidateSemantics()
    }

    override fun Density.modifyParentData(parentData: Any?): Any? = item.measure ?: parentData

    fun onFocusedItemRemoved() {
        item.surface.onFocusedItemRemoved()
    }

    override fun onFocusEvent(focusState: FocusState) {
        memory.onFocusChanged(item.key, this, focusState.hasFocus)
    }

    // Text fields report the caret for focus navigation. For a padding change, ask Compose for
    // the focused descendant's full layout bounds without changing ordinary focus requests.
    override fun applyFocusProperties(focusProperties: FocusProperties) {
        if (readingEditorBounds) focusProperties.focusRect = FocusProperties.UnsetFocusRect
    }

    fun focusedBounds(
        bounds: android.graphics.Rect,
        transform: Matrix,
    ): Rect? {
        val view = currentValueOf(LocalView)
        bounds.setEmpty()
        readingEditorBounds = true
        try {
            view.getFocusedRect(bounds)
        } finally {
            readingEditorBounds = false
        }
        val info = item.surface.scrollHostState.layoutInfo
        val available = LocalFocusViewport.current?.availableExtent() ?: 0f
        val extent = if (info.orientation == Orientation.Vertical) bounds.height() else bounds.width()
        // For an oversized field only the caret can be brought fully into view.
        if (extent > available) view.getFocusedRect(bounds)
        if (bounds.isEmpty) return null
        val coordinates = requireLayoutCoordinates()
        coordinates.transformFrom(coordinates.findRootCoordinates(), transform)
        return transform.map(bounds.toComposeRect())
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val surface = item.surface
        if (item.index in 0 until surface.itemCount) {
            collectionItemInfo =
                (surface as? SpatialCellSemanticsHost)?.syncCellSemantics(this@ItemNode, attached = true)
                    ?: surface.collectionItemInfo(item.index)
            if (surface.isHeading(item.index)) heading()
        } else if (semanticsSlot >= 0) {
            (surface as? SpatialCellSemanticsHost)?.syncCellSemantics(this@ItemNode, attached = false)
        }
    }
}

internal val ItemNode.memory: ParchmentFocusMemory
    get() = item.surface.scrollHostState.focusMemory
