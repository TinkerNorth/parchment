// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val MILLION_ID_BASE: Long = 10_000_000L
private const val MILLION_PAD_DP: Int = 8
private const val MILLION_TEXT_SP: Float = 13f

internal class ShowcaseMillionAdapter(
    private val rowHeightPx: Int,
) : BaseAdapter(),
    ItemExtentProvider {
    override fun getCount(): Int = SHOWCASE_MILLION_ROWS

    override fun getItem(position: Int): Any = position

    override fun getItemId(position: Int): Long = MILLION_ID_BASE + position.toLong()

    override fun hasStableIds(): Boolean = true

    override fun getItemExtent(
        position: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = rowHeightPx

    override fun getItemExtentPrefix(
        exclusiveEnd: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Long = exclusiveEnd.toLong() * rowHeightPx.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val context = parent.context
        val pad = (MILLION_PAD_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val view =
            (convertView as? TextView)
                ?: TextView(context).apply {
                    setTextColor(COLOR_INK.toInt())
                    textSize = MILLION_TEXT_SP
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(pad, pad, pad, pad)
                }
        val bg = GradientDrawable()
        bg.setColor(COLOR_SURFACE.toInt())
        bg.setStroke(SHOWCASE_BORDER_DP, COLOR_BORDER.toInt())
        view.background = bg
        view.text = context.getString(R.string.showcase_archive_row, position + 1, SHOWCASE_MILLION_ROWS)
        view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeightPx)
        return view
    }
}
