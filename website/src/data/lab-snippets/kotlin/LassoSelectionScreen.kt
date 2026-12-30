// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import mobi.parchment.compose.lazy.rememberParchmentSelectionState
import mobi.parchment.compose.lazy.rememberParchmentState

@Composable
internal fun LassoSelectionScreen(
    orderedKeys: List<Long>,
    tile: @Composable (id: Long, selected: Boolean) -> Unit,
) {
    val state = rememberParchmentState()
    val selection = rememberParchmentSelectionState(maxSavedKeys = 512)

    LazyParchmentGrid(
        columns = ParchmentGridCells.Fixed(4),
        state = state,
        modifier =
            Modifier.parchmentDragRangeSelect(
                state = state,
                selectionState = selection,
                orderedKeys = { orderedKeys },
            ),
    ) {
        items(orderedKeys, key = { it }) { id -> tile(id, selection.isSelected(id)) }
    }
}
