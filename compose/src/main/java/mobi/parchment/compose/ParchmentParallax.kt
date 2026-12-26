// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView

@Composable
public fun ParchmentParallax(
    pairId: Long,
    layers: ParallaxLayers,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    val update =
        remember(pairId, layers, state) {
            { stage: ParallaxView -> applyParallaxLayers(stage, pairId, layers, state) }
        }
    AndroidView(
        factory = ::createPair,
        modifier = modifier,
        onReset = ::releasePair,
        onRelease = ::releasePair,
        update = update,
    )
}

private fun createPair(context: Context): ParallaxView =
    View.inflate(context, R.layout.parchment_compose_pair, null).findViewById(R.id.parchment_compose_pair)

private fun releasePair(stage: ParallaxView) {
    stage.isHardwareBackgroundPlaneEnabled = false
    stage.front.adapter = null
    stage.back.adapter = null
    stage.options = ParallaxOptions.DEFAULT
}

private val ParallaxView.front: ListView<Adapter>
    get() = findViewById(R.id.parchment_compose_foreground)

private val ParallaxView.back: ListView<Adapter>
    get() = findViewById(R.id.parchment_compose_background)

private fun applyParallaxLayers(
    stage: ParallaxView,
    pairId: Long,
    layers: ParallaxLayers,
    state: ShelfStateStore,
) {
    stage.options = layers.options
    stage.setMotionEnabled(layers.motionEnabled)
    stage.isHardwareBackgroundPlaneEnabled = layers.hardwareBackgroundPlane
    val back = stage.back
    if (back.adapter !== layers.background) back.adapter = layers.background
    state.bind(pairId, stage.front, layers.foreground)
    if (stage.isAttachedToWindow && stage.isLayoutRequested) {
        stage.postOnAnimation(stage::requestLayout)
    }
}
