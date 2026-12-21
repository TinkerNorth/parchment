// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView

@Composable
public fun ParchmentList(
    listId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    val binding = CollectionBinding<ListView<Adapter>>(listId, adapter, state)
    binding.Content(modifier, ::createList)
}

private fun createList(context: Context): ListView<Adapter> =
    View.inflate(context, R.layout.parchment_compose_list, null).findViewById(R.id.parchment_compose_list)
