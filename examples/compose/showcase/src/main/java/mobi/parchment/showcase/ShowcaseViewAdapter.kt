// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val VIEW_PADDING_DP: Int = 10
private const val VIEW_CORNER_DP: Int = 8
private const val VIEW_TEXT_SP: Float = 13f
private const val VIEW_DEFAULT_HEIGHT_DP: Int = 68

internal class ShowcaseViewAdapter(
    private val rows: List<ViewRowSpec>,
    private val fixedWidthPx: Int = 0,
    private val fixedHeightPx: Int = 0,
) : BaseAdapter(),
    ItemAspectRatios,
    ItemExtentProvider {
    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): Any = rows[position]

    override fun getItemId(position: Int): Long = rows[position].id

    override fun hasStableIds(): Boolean = true

    override fun getItemAspectRatio(position: Int): Float = rows[position].aspectRatio

    override fun getItemExtent(
        position: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Int = if (vertical) fixedHeightPx else fixedWidthPx

    override fun getItemExtentPrefix(
        exclusiveEnd: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Long {
        val extent = if (vertical) fixedHeightPx else fixedWidthPx
        return if (extent > 0) exclusiveEnd.toLong() * extent.toLong() else -1L
    }

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val spec = rows[position]
        val context = parent.context
        val label = (convertView as? TextView) ?: createRowView(context)
        label.text = spec.label
        label.contentDescription = spec.label
        val background = GradientDrawable()
        background.cornerRadius = dpToPx(context, VIEW_CORNER_DP).toFloat()
        background.setColor(spec.tint.toInt())
        background.setStroke(dpToPx(context, SHOWCASE_BORDER_DP), COLOR_BORDER.toInt())
        label.background = background
        val height = if (fixedHeightPx > 0) fixedHeightPx else dpToPx(context, VIEW_DEFAULT_HEIGHT_DP)
        val width = if (fixedWidthPx > 0) fixedWidthPx else ViewGroup.LayoutParams.MATCH_PARENT
        label.layoutParams = ViewGroup.LayoutParams(width, height)
        return label
    }

    private fun createRowView(context: Context): TextView {
        val pad = dpToPx(context, VIEW_PADDING_DP)
        return TextView(context).apply {
            setTextColor(COLOR_INK.toInt())
            textSize = VIEW_TEXT_SP
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad, pad, pad)
        }
    }
}

private fun dpToPx(
    context: Context,
    dp: Int,
): Int = (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
