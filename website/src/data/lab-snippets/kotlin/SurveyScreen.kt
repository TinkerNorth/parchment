// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.rememberParchmentState

@Composable
internal fun SurveyScreen() {
    val state = rememberParchmentState()
    val rowHeight = 64.dp
    val rowHeightPx = with(LocalDensity.current) { rowHeight.roundToPx() }
    val extentProvider =
        remember(rowHeightPx) {
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = rowHeightPx

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = count.toLong() * rowHeightPx
            }
        }

    LazyParchmentList(state = state, extentProvider = extentProvider) {
        items(count = 1_000_000, key = { it.toLong() }) { index ->
            BasicText("Station $index", modifier = Modifier.height(rowHeight))
        }
    }
}
