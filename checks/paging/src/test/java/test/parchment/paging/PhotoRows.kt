// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.Button
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import mobi.parchment.widget.adapterview.IncrementalAdapter

internal class PhotoRows : IncrementalAdapter() {
    val pages = Photos(this)

    override fun getCount(): Int = pages.size

    override fun getItem(position: Int): Long? = pages.peek(position)

    override fun getItemId(position: Int): Long = AdapterView.INVALID_ROW_ID

    override fun areAllItemsEnabled(): Boolean = false

    override fun isEnabled(position: Int): Boolean = getItem(position) != null

    override fun getView(
        position: Int,
        convert: View?,
        parent: ViewGroup,
    ): PhotoButton {
        val button = convert as? PhotoButton ?: PhotoButton(parent.context)
        button.bind(pages[position])
        return button
    }
}

internal class Photos(
    private val rows: PhotoRows,
) : PagingDataPresenter<Long>() {
    override suspend fun presentPagingDataEvent(event: PagingDataEvent<Long>) {
        if (event is PagingDataEvent.Append && event.replacesPlaceholders()) {
            rows.notifyItemRangeChanged(event.startIndex, event.inserted.size, null)
        } else {
            rows.notifyDataSetChanged()
        }
    }

    private fun PagingDataEvent.Append<Long>.replacesPlaceholders(): Boolean {
        val replaced = oldPlaceholdersAfter - newPlaceholdersAfter
        return replaced == inserted.size
    }
}

internal class PhotoButton(
    context: Context,
) : Button(context),
    View.OnClickListener {
    var photo: Long? = null
        private set
    var opened: Long? = null
        private set

    init {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 60)
    }

    fun bind(key: Long?) {
        photo = key
        opened = null
        text = if (key == null) "Loading" else "Photo $key"
        setOnClickListener(if (key == null) null else this)
        isEnabled = key != null
        isClickable = key != null
        isFocusable = key != null
    }

    override fun onClick(view: View) {
        opened = photo
    }
}
