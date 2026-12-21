// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.database.DataSetObserver
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import java.util.Locale

internal class CollectionRows(
    private val start: Long,
) : BaseAdapter() {
    var binds = 0

    var observers = 0

    override fun registerDataSetObserver(observer: DataSetObserver) {
        super.registerDataSetObserver(observer)
        observers++
    }

    override fun unregisterDataSetObserver(observer: DataSetObserver) {
        super.unregisterDataSetObserver(observer)
        observers--
    }

    override fun getCount() = 40

    override fun hasStableIds() = true

    override fun getItemId(position: Int) = start + position

    override fun getItem(position: Int) = getItemId(position)

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        binds++
        val row = convertView as? TextView ?: TextView(parent.context)
        row.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 80)
        row.text = String.format(Locale.getDefault(), "%d", getItemId(position))
        return row
    }
}
