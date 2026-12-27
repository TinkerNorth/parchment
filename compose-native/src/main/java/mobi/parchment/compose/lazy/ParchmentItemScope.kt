// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset

/**
 * Receiver scope for item content rendered inside native Parchment lazy layouts.
 */
@Stable
public interface ParchmentItemScope {
    /**
     * Animates item appearance, placement changes (reorder/prepend/delete), and removal fade-out.
     *
     * Pure scrolling never triggers placement animations. Under inspection mode (`@Preview`) or
     * reduced motion, items snap immediately without animating.
     */
    public fun Modifier.animateItem(
        fadeInSpec: FiniteAnimationSpec<Float>? = spring(stiffness = Spring.StiffnessMediumLow),
        placementSpec: FiniteAnimationSpec<IntOffset>? =
            spring(
                stiffness = Spring.StiffnessMediumLow,
                visibilityThreshold = IntOffset.VisibilityThreshold,
            ),
        fadeOutSpec: FiniteAnimationSpec<Float>? = spring(stiffness = Spring.StiffnessMediumLow),
    ): Modifier
}

internal object ParchmentItemScopeImpl : ParchmentItemScope {
    override fun Modifier.animateItem(
        fadeInSpec: FiniteAnimationSpec<Float>?,
        placementSpec: FiniteAnimationSpec<IntOffset>?,
        fadeOutSpec: FiniteAnimationSpec<Float>?,
    ): Modifier = this.then(ParchmentItemAnimationElement(fadeInSpec, placementSpec, fadeOutSpec))
}

internal data class ParchmentItemAnimationSpec(
    val fadeInSpec: FiniteAnimationSpec<Float>?,
    val placementSpec: FiniteAnimationSpec<IntOffset>?,
    val fadeOutSpec: FiniteAnimationSpec<Float>?,
) {
    val isEnabled: Boolean
        get() = fadeInSpec != null || placementSpec != null || fadeOutSpec != null
}

internal class ParchmentCompositeParentData(
    val animationSpec: ParchmentItemAnimationSpec,
    val previous: Any,
)

internal fun extractItemAnimationSpec(parentData: Any?): ParchmentItemAnimationSpec? =
    when (parentData) {
        is ParchmentItemAnimationSpec -> parentData
        is ParchmentCompositeParentData -> parentData.animationSpec
        else -> null
    }

internal data class ParchmentItemAnimationElement(
    val fadeInSpec: FiniteAnimationSpec<Float>?,
    val placementSpec: FiniteAnimationSpec<IntOffset>?,
    val fadeOutSpec: FiniteAnimationSpec<Float>?,
) : ModifierNodeElement<ParchmentItemAnimationNode>() {
    override fun create(): ParchmentItemAnimationNode =
        ParchmentItemAnimationNode(ParchmentItemAnimationSpec(fadeInSpec, placementSpec, fadeOutSpec))

    override fun update(node: ParchmentItemAnimationNode) {
        node.spec = ParchmentItemAnimationSpec(fadeInSpec, placementSpec, fadeOutSpec)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "animateItem"
        properties["fadeInSpec"] = fadeInSpec
        properties["placementSpec"] = placementSpec
        properties["fadeOutSpec"] = fadeOutSpec
    }
}

internal class ParchmentItemAnimationNode(
    var spec: ParchmentItemAnimationSpec,
) : Modifier.Node(),
    ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any =
        when (parentData) {
            null, is ParchmentItemAnimationSpec -> spec
            is ParchmentCompositeParentData -> ParchmentCompositeParentData(spec, parentData.previous)
            else -> ParchmentCompositeParentData(spec, parentData)
        }
}
