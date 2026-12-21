// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.shelf

import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ShelfStateStore

@Composable
fun Reader(
    id: Long,
    adapter: Adapter,
    modifier: Modifier = Modifier,
) {
    val state: ShelfStateStore = rememberShelfStateStore()
    ParchmentShelf(id, adapter, state, modifier)
}
