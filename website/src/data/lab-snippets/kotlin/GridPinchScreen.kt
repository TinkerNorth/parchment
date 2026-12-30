// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.rememberParchmentPinchZoomState
import mobi.parchment.compose.lazy.rememberParchmentState

@Composable
internal fun GridPinchScreen(
    printIds: List<Long>,
    onTierChanged: (Int) -> Unit,
    tile: @Composable (Long) -> Unit,
) {
    val state = rememberParchmentState()
    val zoomState =
        rememberParchmentPinchZoomState(
            columnTiers = remember { ParchmentPinchColumnTiers(1, 2, 3, 4) },
            initialColumns = 3,
        )

    LazyParchmentGrid(
        columns = ParchmentGridCells.Fixed(zoomState.columnCount),
        state = state,
        modifier =
            Modifier.parchmentPinchToZoom(
                state = state,
                zoomState = zoomState,
                onTierChanged = onTierChanged,
            ),
    ) {
        items(printIds, key = { it }) { id -> tile(id) }
    }
}
