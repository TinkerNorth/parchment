// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListAdapter
import android.widget.TextView
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.SHOWCASE_MILLION_ROWS
import mobi.parchment.showcase.ui.kit.SHOWCASE_CORNER_DP
import mobi.parchment.showcase.ui.kit.SHOWCASE_GAP_SM_DP
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val MILLION_ID_BASE: Long = 10_000_000L
private const val MILLION_PAD_H_DP: Int = 12
private const val MILLION_PAD_V_DP: Int = 8
private const val MILLION_GUTTER_V_DP: Int = 2
private const val MILLION_BADGE_PAD_H_DP: Int = 8
private const val MILLION_BADGE_PAD_V_DP: Int = 3
private const val MILLION_BADGE_CORNER_DP: Int = 8
private const val MILLION_INDEX_SP: Float = 11f
private const val MILLION_TEXT_SP: Float = 14f

internal fun createShowcaseMillionAdapter(rowHeightPx: Int): ListAdapter = ShowcaseMillionAdapter(rowHeightPx)

private class ShowcaseMillionAdapter(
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
        val holder =
            (convertView?.tag as? MillionRowViewHolder)
                ?: MillionRowViewHolder.create(context)
        holder.bind(context, position, rowHeightPx)
        return holder.root
    }
}

private class MillionRowViewHolder(
    val root: LinearLayout,
    private val indexView: TextView,
    private val titleView: TextView,
) {
    fun bind(
        context: Context,
        position: Int,
        rowHeightPx: Int,
    ) {
        val ordinal = position + 1
        indexView.text = context.getString(R.string.showcase_archive_index, ordinal)
        val rowLabel = context.getString(R.string.showcase_archive_row, ordinal, SHOWCASE_MILLION_ROWS)
        titleView.text = rowLabel
        root.contentDescription = rowLabel
        resetCoastalViewFocusVisual(root)
        val existingParams = root.layoutParams
        if (existingParams == null || existingParams.height != rowHeightPx) {
            root.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeightPx)
        }
    }

    companion object {
        fun create(context: Context): MillionRowViewHolder {
            val padH = coastalDpToPx(context, MILLION_PAD_H_DP)
            val padV = coastalDpToPx(context, MILLION_PAD_V_DP)
            val gutterV = coastalDpToPx(context, MILLION_GUTTER_V_DP)
            val card =
                createCoastalRoundedBackground(
                    context = context,
                    fillColor = context.getColor(R.color.coastal_surface),
                    strokeColor = context.getColor(R.color.coastal_outline),
                    cornerDp = SHOWCASE_CORNER_DP,
                )
            val root =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = InsetDrawable(card, 0, gutterV, 0, gutterV)
                    setPadding(padH, padV + gutterV, padH, padV + gutterV)
                    installCoastalViewTvFocus(
                        view = this,
                        cornerDp = SHOWCASE_CORNER_DP,
                        insetHorizontalPx = 0,
                        insetVerticalPx = gutterV,
                    )
                }
            val indexView = createIndexView(context)
            val titleView = createTitleView(context)
            val indexParams =
                LinearLayout
                    .LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        marginEnd = coastalDpToPx(context, SHOWCASE_GAP_SM_DP)
                    }
            root.addView(indexView, indexParams)
            root.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val holder = MillionRowViewHolder(root, indexView, titleView)
            root.tag = holder
            return holder
        }

        private fun createIndexView(context: Context): TextView {
            val padH = coastalDpToPx(context, MILLION_BADGE_PAD_H_DP)
            val padV = coastalDpToPx(context, MILLION_BADGE_PAD_V_DP)
            return TextView(context).apply {
                typeface = Typeface.MONOSPACE
                setTextColor(context.getColor(R.color.coastal_accent))
                textSize = MILLION_INDEX_SP
                setPadding(padH, padV, padH, padV)
                background =
                    createCoastalRoundedBackground(
                        context = context,
                        fillColor = context.getColor(R.color.coastal_raised),
                        strokeColor = context.getColor(R.color.coastal_outline),
                        cornerDp = MILLION_BADGE_CORNER_DP,
                    )
                maxLines = 1
            }
        }

        private fun createTitleView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(context.getColor(R.color.coastal_text))
                textSize = MILLION_TEXT_SP
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
    }
}
