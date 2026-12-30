// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.items

@Composable
internal fun TvFocusShelf(
    printIds: List<Long>,
    onSelect: (Long) -> Unit,
) {
    val pivot = remember { ParchmentPivotBringIntoViewSpec(pivotFraction = 0.16f) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivot) {
        LazyParchmentShelf(
            modifier = Modifier.height(240.dp),
            spacing = 16.dp,
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 27.dp),
        ) {
            items(printIds, key = { it }) { id ->
                BasicText(
                    text = "Print $id",
                    modifier = Modifier.clickable { onSelect(id) }.padding(16.dp),
                )
            }
        }
    }
}
