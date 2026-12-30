// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

internal fun resolveDepthBackdropTranslation(
    travelPx: Float,
    orientation: Orientation,
    reverseLayout: Boolean,
    layoutDirection: LayoutDirection,
): Float {
    val invertSign =
        if (orientation == Orientation.Vertical) {
            reverseLayout
        } else {
            (layoutDirection == LayoutDirection.Rtl) xor reverseLayout
        }
    return if (invertSign) travelPx else -travelPx
}

/**
 * Multi-layer parallax backdrop driven by [state]'s 64-bit consumed scroll offset during
 * drawing without recomposing layer content. Freezes cleanly when `MotionDurationScale == 0f`.
 *
 * @param state collection whose scroll offset drives the layers
 * @param layers ordered depth and travel limits for each layer
 * @param modifier modifier for the clipped backdrop
 * @param orientation scroll axis used for translation
 * @param layerContent content to draw for the supplied layer index
 */
@Composable
public fun ParchmentDepthBackdrop(
    state: ParchmentState,
    layers: ParchmentDepthLayerList,
    modifier: Modifier = Modifier,
    orientation: Orientation = Orientation.Vertical,
    layerContent: @Composable (layerIndex: Int) -> Unit,
) {
    val layoutDirection = LocalLayoutDirection.current
    val durationScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    Box(modifier = modifier.clipToBounds()) {
        for (index in 0 until layers.size) {
            val layer = layers[index]
            Box(
                modifier =
                    Modifier.matchParentSize().graphicsLayer {
                        val travel = layer.resolveOffsetPx(state.scrollOffsetPixels, durationScale?.scaleFactor == 0f)
                        val signedOffset =
                            resolveDepthBackdropTranslation(
                                travelPx = travel,
                                orientation = orientation,
                                reverseLayout = state.layoutInfo.reverseLayout,
                                layoutDirection = layoutDirection,
                            )
                        translationY = if (orientation == Orientation.Vertical) signedOffset else 0f
                        translationX = if (orientation == Orientation.Horizontal) signedOffset else 0f
                    },
            ) {
                layerContent(index)
            }
        }
    }
}
