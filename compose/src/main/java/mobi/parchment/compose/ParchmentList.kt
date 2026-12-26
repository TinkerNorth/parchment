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

private val listHost = CollectionHost<ListView<Adapter>, Unit>(::createList)

@Composable
public fun ParchmentList(
    listId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    listHost.Content(listId, adapter, state, Unit, modifier)
}

private fun createList(context: Context): ListView<Adapter> =
    View.inflate(context, R.layout.parchment_compose_list, null).findViewById(R.id.parchment_compose_list)
