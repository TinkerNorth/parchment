// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.layout.Placeable

internal fun Placeable.PlacementScope.placeAnimatedItems(
    placed: List<MeasuredTilePlacement>,
    animator: ParchmentItemAnimator,
) {
    if (!animator.hasActiveAnimations) {
        for (index in placed.indices) {
            val item = placed[index]
            item.placeable.place(item.offset)
            val extras = item.extraPlaceables ?: continue
            for (i in extras.indices) {
                extras[i].place(item.offset)
            }
        }
        return
    }
    val revision = animator.frameRevision
    check(revision >= 0)
    for (index in placed.indices) {
        val item = placed[index]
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
        val extras = item.extraPlaceables ?: continue
        for (i in extras.indices) {
            val extra = extras[i]
            if (animated.alpha < 1f) {
                extra.placeWithLayer(animated.offset) { alpha = animated.alpha }
            } else {
                extra.place(animated.offset)
            }
        }
    }
}
