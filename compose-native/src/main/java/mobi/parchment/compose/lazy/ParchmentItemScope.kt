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
import mobi.parchment.compose.lazy.internal.core.ParchmentItemMeasure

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
     *
     * @param fadeInSpec animation for appearing items, or null to skip the fade
     * @param placementSpec animation for position changes, or null for immediate placement
     * @param fadeOutSpec animation for disappearing items, or null to skip the fade
     * @return a modifier that animates changes to the keyed item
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

internal class ParchmentItemAnimationSpec(
    @JvmField val fadeInSpec: FiniteAnimationSpec<Float>?,
    @JvmField val placementSpec: FiniteAnimationSpec<IntOffset>?,
    @JvmField val fadeOutSpec: FiniteAnimationSpec<Float>?,
) {
    val isEnabled: Boolean
        get() = fadeInSpec != null || placementSpec != null || fadeOutSpec != null

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentItemAnimationSpec &&
            fadeInSpec == other.fadeInSpec &&
            placementSpec == other.placementSpec &&
            fadeOutSpec == other.fadeOutSpec
    }

    override fun hashCode(): Int {
        var result = fadeInSpec?.hashCode() ?: 0
        result = ELEMENT_HASH_MULTIPLIER * result + (placementSpec?.hashCode() ?: 0)
        return ELEMENT_HASH_MULTIPLIER * result + (fadeOutSpec?.hashCode() ?: 0)
    }
}

internal fun interface ParchmentZIndexProvider {
    fun resolveZIndex(): Float
}

internal class ParchmentZIndexParentData(
    @JvmField val provider: ParchmentZIndexProvider,
    @JvmField val previous: Any,
)

internal class ParchmentCompositeParentData(
    @JvmField val animationSpec: ParchmentItemAnimationSpec,
    @JvmField val previous: Any,
)

internal fun chainZIndexParentData(
    parentData: Any?,
    provider: ParchmentZIndexProvider,
): Any =
    when (parentData) {
        null, is ParchmentZIndexProvider -> provider
        is ParchmentZIndexParentData -> ParchmentZIndexParentData(provider, parentData.previous)
        else -> ParchmentZIndexParentData(provider, parentData)
    }

internal fun extractItemAnimationSpec(parentData: Any?): ParchmentItemAnimationSpec? {
    var cursor = parentData
    var found: ParchmentItemAnimationSpec? = null
    while (cursor != null && found == null) {
        when (cursor) {
            is ParchmentItemMeasure -> return cursor.animationSpec
            is ParchmentItemAnimationSpec -> found = cursor
            is ParchmentCompositeParentData -> found = cursor.animationSpec
            is ParchmentZIndexParentData -> cursor = cursor.previous
            else -> cursor = null
        }
    }
    return found
}

internal fun extractZIndexProvider(parentData: Any?): ParchmentZIndexProvider? {
    var cursor = parentData
    var found: ParchmentZIndexProvider? = null
    while (cursor != null && found == null) {
        when (cursor) {
            is ParchmentZIndexProvider -> found = cursor
            is ParchmentZIndexParentData -> found = cursor.provider
            is ParchmentCompositeParentData -> cursor = cursor.previous
            else -> cursor = null
        }
    }
    return found
}

private const val ELEMENT_HASH_MULTIPLIER = 31

internal class ParchmentItemAnimationElement(
    private val fadeInSpec: FiniteAnimationSpec<Float>?,
    private val placementSpec: FiniteAnimationSpec<IntOffset>?,
    private val fadeOutSpec: FiniteAnimationSpec<Float>?,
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

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentItemAnimationElement &&
            fadeInSpec == other.fadeInSpec &&
            placementSpec == other.placementSpec &&
            fadeOutSpec == other.fadeOutSpec
    }

    override fun hashCode(): Int {
        var result = fadeInSpec?.hashCode() ?: 0
        result = ELEMENT_HASH_MULTIPLIER * result + (placementSpec?.hashCode() ?: 0)
        return ELEMENT_HASH_MULTIPLIER * result + (fadeOutSpec?.hashCode() ?: 0)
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
