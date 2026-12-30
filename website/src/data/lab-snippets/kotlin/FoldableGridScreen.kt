// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import android.graphics.Rect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.items

@Composable
internal fun FoldableGridScreen(
    localBounds: Rect,
    vertical: Boolean,
    separating: Boolean,
    printIds: List<Long>,
    tile: @Composable (Long) -> Unit,
) {
    val hinge =
        ParchmentHingeBounds(
            leftPx = localBounds.left,
            topPx = localBounds.top,
            rightPx = localBounds.right,
            bottomPx = localBounds.bottom,
            isVerticalHinge = vertical,
            isSeparating = separating,
        )

    CompositionLocalProvider(LocalParchmentHingeBounds provides hinge) {
        LazyParchmentGrid(columns = ParchmentGridCells.Fixed(4)) {
            items(printIds, key = { it }) { id -> tile(id) }
        }
    }
}
