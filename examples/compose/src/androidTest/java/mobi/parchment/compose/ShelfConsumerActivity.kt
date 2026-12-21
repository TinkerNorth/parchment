// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.AbstractComposeView
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.listview.ListView
import java.util.Locale

class ShelfConsumerActivity : ComponentActivity() {
    private val shelfId = mutableLongStateOf(1L)
    private val visible = mutableStateOf(true)
    private val first = Cards(1000L)
    private val second = Cards(2000L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val host = ShelfScreen(this)
        host.id = android.R.id.widget_frame
        setContentView(host)
    }

    fun selectFirstShelf() {
        shelfId.longValue = 1L
    }

    fun selectSecondShelf() {
        shelfId.longValue = 2L
    }

    fun hideShelf() {
        visible.value = false
    }

    fun showShelf() {
        visible.value = true
    }

    fun shelf(): ListView<Adapter> = findViewById(R.id.compose_shelf)

    private inner class ShelfScreen(
        context: Context,
    ) : AbstractComposeView(context) {
        @Composable
        override fun Content() {
            val state = rememberShelfStateStore()
            val key = shelfId.longValue
            if (visible.value) ParchmentShelf(key, if (key == 1L) first else second, state)
        }
    }

    private class Cards(
        private val start: Long,
    ) : BaseAdapter() {
        override fun getCount() = 40

        override fun hasStableIds() = true

        override fun getItemId(position: Int) = start + position

        override fun getItem(position: Int) = getItemId(position)

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val card = convertView as? TextView ?: TextView(parent.context)
            card.layoutParams = ViewGroup.LayoutParams(160, ViewGroup.LayoutParams.MATCH_PARENT)
            card.text = String.format(Locale.getDefault(), "%d", getItemId(position))
            return card
        }
    }
}
