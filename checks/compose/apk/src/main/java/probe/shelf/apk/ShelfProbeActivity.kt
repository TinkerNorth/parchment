// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.shelf.apk

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.rememberShelfStateStore

private const val PROBE_SHELF_ID = 1L
private const val PROBE_ITEM_COUNT = 8
private const val PROBE_CARD_WIDTH_PX = 160

class ShelfProbeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val host = ComposeView(this)
        host.setContent { ProbeShelf() }
        setContentView(host)
    }
}

@Composable
private fun ProbeShelf() {
    val state = rememberShelfStateStore()
    val adapter = remember { ProbeAdapter() }
    ParchmentShelf(shelfId = PROBE_SHELF_ID, adapter = adapter, state = state)
}

private class ProbeAdapter : BaseAdapter() {
    override fun getCount(): Int = PROBE_ITEM_COUNT

    override fun getItem(position: Int): Long = position.toLong()

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = true

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val card = convertView as? TextView ?: TextView(parent.context)
        card.layoutParams = ViewGroup.LayoutParams(PROBE_CARD_WIDTH_PX, ViewGroup.LayoutParams.MATCH_PARENT)
        card.text = position.toString()
        return card
    }
}
