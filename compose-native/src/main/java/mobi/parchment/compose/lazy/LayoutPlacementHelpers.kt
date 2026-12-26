// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.layout.Placeable

internal fun Placeable.PlacementScope.placeAnimatedItems(
    placed: List<MeasuredTilePlacement>,
    animator: ParchmentItemAnimator,
) {
    val revision = animator.frameRevision
    check(revision >= 0)
    for (item in placed) {
        val animated = animator.placementFor(item.key, item.offset)
        val layer = animated.layer
        if (layer != null) {
            layer.alpha = animated.alpha
            item.placeable.placeWithLayer(animated.offset, layer)
        } else if (animated.alpha < 1f) {
            item.placeable.placeWithLayer(animated.offset) { alpha = animated.alpha }
        } else {
            item.placeable.place(animated.offset)
        }
    }
}
