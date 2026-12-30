// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.itemsIndexed
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentState

internal data class Print(
    val id: Long,
    val title: String,
)

@Composable
internal fun SpatialGalleryScreen(
    prints: List<Print>,
    card: @Composable (Print, Modifier) -> Unit,
) {
    val state = rememberParchmentState()
    val deckState = rememberParchmentCardDeckState()
    val coverFlow = remember { ParchmentMotionPresets.coverFlow3D() }
    val shape = remember { RoundedCornerShape(16.dp) }

    // Bound the column inside a scrolling parent and share the space in shorter windows.
    Column(modifier = Modifier.height(480.dp)) {
        LazyParchmentShelf(state = state, spacing = 12.dp, modifier = Modifier.weight(1f)) {
            itemsIndexed(prints, key = { _, print -> print.id }) { index, print ->
                val motion =
                    Modifier.parchmentSpatialMotion(
                        state = state,
                        itemIndex = index,
                        policy = coverFlow,
                        clipShape = shape,
                    )
                card(print, motion)
            }
        }
        LazyParchmentCardDeck(
            state = deckState,
            modifier = Modifier.weight(1f),
            cardShape = shape,
        ) {
            items(count = prints.size, key = { prints[it].id }) { index ->
                card(prints[index], Modifier)
            }
        }
    }
}
