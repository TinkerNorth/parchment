// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.Modifier
import mobi.parchment.compose.lazy.internal.motion.CardSurfaceDrawElement
import mobi.parchment.compose.lazy.internal.motion.CardTransformElement
import mobi.parchment.compose.lazy.internal.motion.DirectLayerTransformPolicy

/**
 * Applies a [ParchmentCardTransformPolicy] to an item inside its graphics layer and z-order during
 * placement without recomposing item content. Cuts cleanly to [ParchmentTransformResult.Identity]
 * when `MotionDurationScale == 0f`.
 *
 * When [cullOffscreen] is `true`, items whose projected 3D bounds via [ParchmentProjectedBounds]
 * lie completely outside the viewport (or evaluate to `alpha <= 0f`) skip layer placement cleanly.
 *
 * @param state scroll position and measured viewport of the host layout
 * @param itemIndex zero-based index of the item in the current data set
 * @param policy transform to evaluate for the current item pose
 * @param candidateOverscanPx extra candidate range on each side of the viewport in pixels
 * @param cullOffscreen whether to skip transparent, hidden or fully clipped projections
 * @return a modifier that applies the layer transform and sibling drawing order
 */
public fun Modifier.parchmentCardTransform(
    state: ParchmentState,
    itemIndex: Int,
    policy: ParchmentCardTransformPolicy,
    candidateOverscanPx: Int = 0,
    cullOffscreen: Boolean = false,
): Modifier {
    require(candidateOverscanPx >= 0) { "candidateOverscanPx must be nonnegative." }
    val transform = this.then(CardTransformElement(state, itemIndex, policy, candidateOverscanPx, cullOffscreen))
    return if (policy is DirectLayerTransformPolicy) {
        transform
    } else {
        transform.then(CardSurfaceDrawElement(state, itemIndex, policy))
    }
}
