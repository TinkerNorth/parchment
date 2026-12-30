// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentAutoPlayFocusPause
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.rememberParchmentState

@Composable
internal fun CoastalCarouselScreen(
    printIds: List<Long>,
    card: @Composable (Long) -> Unit,
) {
    val state = rememberParchmentState()
    val autoPlay =
        rememberParchmentAutoPlayController(
            state = state,
            intervalMillis = 4_000L,
        )

    Column {
        LazyParchmentCarousel(
            state = state,
            preset = ParchmentCarouselPreset.HERO,
            modifier = Modifier.height(240.dp).parchmentAutoPlayFocusPause(autoPlay),
            cornerRadius = 16.dp,
            options =
                ParchmentCarouselOptions(
                    circular = true,
                    itemMaskParallaxFactor = 0.5f,
                    tapToFocus = true,
                ),
        ) {
            items(printIds, key = { it }) { id -> card(id) }
        }
        ParchmentPageIndicator(
            state = state,
            style = ParchmentIndicatorStyle.EXPANDING_PILL,
            circular = true,
            autoPlayProgress = { autoPlay.progress },
        )
    }
}
