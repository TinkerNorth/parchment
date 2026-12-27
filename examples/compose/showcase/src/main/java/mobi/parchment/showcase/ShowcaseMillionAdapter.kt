// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val MILLION_ID_BASE: Long = 10_000_000L
private const val MILLION_PAD_H_DP: Int = 8
private const val MILLION_PAD_V_DP: Int = 6
private const val MILLION_GUTTER_V_DP: Int = 2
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
        val view = (convertView as? TextView) ?: createRowView(context)
        view.text = context.getString(R.string.showcase_archive_row, position + 1, SHOWCASE_MILLION_ROWS)
        val existingParams = view.layoutParams
        if (existingParams == null || existingParams.height != rowHeightPx) {
            view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeightPx)
        }
        return view
    }

    private fun createRowView(context: Context): TextView {
        val padH = millionDpToPx(context, MILLION_PAD_H_DP)
        val padV = millionDpToPx(context, MILLION_PAD_V_DP)
        val gutterV = millionDpToPx(context, MILLION_GUTTER_V_DP)
        val shape =
            GradientDrawable().apply {
                cornerRadius = millionDpToPx(context, SHOWCASE_CORNER_DP).toFloat()
                setColor(COLOR_SURFACE.toInt())
                setStroke(millionDpToPx(context, SHOWCASE_BORDER_DP), COLOR_BORDER.toInt())
            }
        return TextView(context).apply {
            setTextColor(COLOR_INK.toInt())
            textSize = MILLION_TEXT_SP
            gravity = Gravity.CENTER_VERTICAL
            background = InsetDrawable(shape, 0, gutterV, 0, gutterV)
            setPadding(padH, padV + gutterV, padH, padV + gutterV)
        }
    }
}

private fun millionDpToPx(
    context: Context,
    dp: Int,
): Int = (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
