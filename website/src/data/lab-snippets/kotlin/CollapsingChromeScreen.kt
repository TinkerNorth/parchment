// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentCollapsingHeader
import mobi.parchment.compose.lazy.rememberParchmentChromeScrollState
import mobi.parchment.compose.lazy.rememberParchmentState

@Composable
internal fun CollapsingChromeScreen(
    sections: ParchmentSectionList,
    rowIds: List<Long>,
    banner: @Composable (Modifier) -> Unit,
    row: @Composable (Long) -> Unit,
) {
    val state = rememberParchmentState()
    val chrome =
        rememberParchmentChromeScrollState(
            state = state,
            collapseRange = 160.dp,
            hideThreshold = 24.dp,
            showThreshold = 16.dp,
        )

    Box {
        LazyParchmentList(state = state, contentPadding = PaddingValues(top = 160.dp)) {
            items(rowIds, key = { it }) { id -> row(id) }
        }
        banner(Modifier.parchmentCollapsingHeader(chrome, parallaxFactor = 0.5f))
        ParchmentSectionScrubber(
            sections = sections,
            state = state,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}
