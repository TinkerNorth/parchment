// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import androidx.compose.runtime.Composable
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.rememberParchmentState

@Composable
internal fun PrependAnchorScreen(
    dispatchIds: List<Long>,
    onNewItems: (Int) -> Unit,
    row: @Composable (Long) -> Unit,
) {
    val state = rememberParchmentState()
    LazyParchmentList(
        state = state,
        prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
        onPrepend = { event -> onNewItems(event.prependedCount) },
    ) {
        items(dispatchIds, key = { it }) { id -> row(id) }
    }
}
