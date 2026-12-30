// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentDepthBackdrop
import mobi.parchment.compose.lazy.ParchmentDepthLayer
import mobi.parchment.compose.lazy.ParchmentDepthLayerList
import mobi.parchment.compose.lazy.itemsIndexed
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.rememberParchmentState

@Composable
internal fun DepthParallaxScreen(
    printIds: List<Long>,
    backdrop: @Composable (Int) -> Unit,
    photo: @Composable (Long, Modifier) -> Unit,
) {
    val state = rememberParchmentState()
    val depthLayers =
        remember {
            ParchmentDepthLayerList.of(
                ParchmentDepthLayer(speed = 0.25f),
                ParchmentDepthLayer(speed = 0.55f),
            )
        }

    Box {
        ParchmentDepthBackdrop(
            state = state,
            layers = depthLayers,
            orientation = Orientation.Horizontal,
            layerContent = backdrop,
        )
        LazyParchmentShelf(state = state) {
            itemsIndexed(printIds, key = { _, id -> id }) { i, id ->
                photo(id, Modifier.parchmentImageParallax(state, i, speed = 0.55f))
            }
        }
    }
}
