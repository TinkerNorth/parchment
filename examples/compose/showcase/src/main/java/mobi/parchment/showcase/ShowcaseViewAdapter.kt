// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider

private const val VIEW_TYPE_ROW: Int = 0
private const val VIEW_TYPE_FULL_BLEED: Int = 1
private const val VIEW_TYPE_COUNT: Int = 2
private const val VIEW_PADDING_DP: Int = 10
private const val VIEW_THUMBNAIL_DP: Int = 48
private const val VIEW_THUMBNAIL_CORNER_DP: Int = 10
private const val VIEW_TITLE_SP: Float = 15f
private const val VIEW_SUBTITLE_SP: Float = 13f
private const val VIEW_DEFAULT_HEIGHT_DP: Int = 72
private const val VIEW_DEFAULT_INSET_DP: Int = 3
private const val VIEW_SELECTED_BORDER_DP: Int = 2
private const val VIEW_TITLE_MAX_LINES: Int = 2
private const val VIEW_BADGE_PAD_H_DP: Int = 8
private const val VIEW_BADGE_PAD_V_DP: Int = 4
private const val VIEW_BADGE_CORNER_DP: Int = 8
private const val VIEW_BADGE_SP: Float = 11f

@Stable
internal class ShowcaseViewAdapter(
    rows: ViewRowSpecList,
    private val artworkCache: CoastalArtworkCache? = null,
    private val fixedWidthPx: Int = 0,
    private val fixedHeightPx: Int = 0,
    private val horizontalInsetDp: Int = VIEW_DEFAULT_INSET_DP,
    private val verticalInsetDp: Int = VIEW_DEFAULT_INSET_DP,
) : BaseAdapter(),
    ItemAspectRatios,
    ItemExtentProvider {
    var rows: ViewRowSpecList = rows
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): Any = rows[position]

    override fun getItemId(position: Int): Long = rows[position].id

    override fun hasStableIds(): Boolean = true

    override fun getViewTypeCount(): Int = VIEW_TYPE_COUNT

    override fun getItemViewType(position: Int): Int =
        if (rows[position].fullBleedArtwork && rows[position].artworkRes != 0) {
            VIEW_TYPE_FULL_BLEED
        } else {
            VIEW_TYPE_ROW
        }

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
        val cache = artworkCache ?: resolveSharedArtworkCache(context)
        val width = if (fixedWidthPx > 0) fixedWidthPx else ViewGroup.LayoutParams.MATCH_PARENT
        val height = if (fixedHeightPx > 0) fixedHeightPx else coastalDpToPx(context, VIEW_DEFAULT_HEIGHT_DP)
        return if (getItemViewType(position) == VIEW_TYPE_FULL_BLEED) {
            val layout = FullBleedCardLayout(ViewGroup.LayoutParams(width, height), horizontalInsetDp, verticalInsetDp)
            bindFullBleedCard(convertView, parent, cache, spec, layout)
        } else {
            val holder =
                (convertView?.tag as? CoastalRowViewHolder)
                    ?: CoastalRowViewHolder.create(context, cache)
            holder.bind(spec, horizontalInsetDp, verticalInsetDp, width, height)
            holder.root
        }
    }
}

@Immutable
private data class FullBleedCardLayout(
    val targetParams: ViewGroup.LayoutParams,
    val horizontalInsetDp: Int,
    val verticalInsetDp: Int,
)

private fun bindFullBleedCard(
    convertView: View?,
    parent: ViewGroup,
    cache: CoastalArtworkCache,
    spec: ViewRowSpec,
    layout: FullBleedCardLayout,
): View {
    val context = parent.context
    val insetH = if (layout.horizontalInsetDp > 0) coastalDpToPx(context, layout.horizontalInsetDp) else 0
    val insetV = if (layout.verticalInsetDp > 0) coastalDpToPx(context, layout.verticalInsetDp) else 0
    val container =
        (convertView as? FrameLayout)
            ?: FrameLayout(context).apply {
                val card = createCoastalPlateCardView(context, cache)
                addView(
                    card,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                installCoastalViewTvFocus(this, SHOWCASE_CARD_CORNER_DP, insetH, insetV)
            }
    val card = container.getChildAt(0) as? CoastalPlateCardView
    card?.bind(spec)
    if (container.paddingLeft != insetH || container.paddingTop != insetV) {
        updateCoastalViewFocusForeground(container, SHOWCASE_CARD_CORNER_DP, insetH, insetV)
    }
    container.setPadding(insetH, insetV, insetH, insetV)
    container.contentDescription = card?.contentDescription ?: spec.label
    resetCoastalViewFocusVisual(container)
    val existing = container.layoutParams
    val targetParams = layout.targetParams
    if (existing == null || existing.width != targetParams.width || existing.height != targetParams.height) {
        container.layoutParams = targetParams
    }
    return container
}

@Stable
private class CoastalRowViewHolder(
    val root: LinearLayout,
    private val thumbnail: CoastalPlateImageView,
    private val titleView: TextView,
    private val subtitleView: TextView,
    private val badgeView: TextView,
) {
    fun bind(
        spec: ViewRowSpec,
        horizontalInsetDp: Int,
        verticalInsetDp: Int,
        widthPx: Int,
        heightPx: Int,
    ) {
        val context = root.context
        if (spec.artworkRes != 0) {
            thumbnail.visibility = View.VISIBLE
            thumbnail.bindArtwork(spec.artworkRes, spec.framing)
        } else {
            thumbnail.visibility = View.GONE
        }
        titleView.text = spec.label
        if (spec.subtitle.isNotEmpty()) {
            subtitleView.visibility = View.VISIBLE
            subtitleView.text = spec.subtitle
        } else {
            subtitleView.visibility = View.GONE
        }
        bindBadge(context, spec)
        root.contentDescription =
            buildString {
                append(spec.label)
                if (spec.subtitle.isNotEmpty()) {
                    append(". ")
                    append(spec.subtitle)
                }
                if (spec.badge.isNotEmpty()) {
                    append(". ")
                    append(spec.badge)
                }
            }
        applySurface(context, spec, horizontalInsetDp, verticalInsetDp)
        resetCoastalViewFocusVisual(root)
        val existing = root.layoutParams
        if (existing == null || existing.width != widthPx || existing.height != heightPx) {
            root.layoutParams = ViewGroup.LayoutParams(widthPx, heightPx)
        }
    }

    private fun bindBadge(
        context: Context,
        spec: ViewRowSpec,
    ) {
        if (spec.badge.isEmpty()) {
            badgeView.visibility = View.GONE
            return
        }
        badgeView.visibility = View.VISIBLE
        badgeView.text = spec.badge
        badgeView.setTextColor(spec.badgeInkHex.toInt())
        badgeView.background =
            createCoastalRoundedBackground(
                context = context,
                fillColor = spec.badgeFillHex.toInt(),
                strokeColor = spec.badgeBorderHex.toInt(),
                cornerDp = VIEW_BADGE_CORNER_DP,
            )
    }

    private fun applySurface(
        context: Context,
        spec: ViewRowSpec,
        horizontalInsetDp: Int,
        verticalInsetDp: Int,
    ) {
        val fillColor = if (spec.selected && spec.tint == COASTAL_SURFACE_HEX) COASTAL_RAISED_HEX else spec.tint
        val borderDp = if (spec.selected) VIEW_SELECTED_BORDER_DP else SHOWCASE_BORDER_DP
        val borderColor = if (spec.selected) COASTAL_ACCENT_HEX else COASTAL_OUTLINE_HEX
        val card =
            createCoastalRoundedBackground(
                context = context,
                fillColor = fillColor.toInt(),
                strokeColor = borderColor.toInt(),
                cornerDp = SHOWCASE_CORNER_DP,
                strokeDp = borderDp,
            )
        val insetH = if (horizontalInsetDp > 0) coastalDpToPx(context, horizontalInsetDp) else 0
        val insetV = if (verticalInsetDp > 0) coastalDpToPx(context, verticalInsetDp) else 0
        root.background =
            if (insetH > 0 || insetV > 0) {
                InsetDrawable(card, insetH, insetV, insetH, insetV)
            } else {
                card
            }
        val innerPad = coastalDpToPx(context, VIEW_PADDING_DP)
        val targetPadH = innerPad + insetH
        val targetPadV = innerPad + insetV
        if (root.paddingLeft != targetPadH || root.paddingTop != targetPadV) {
            updateCoastalViewFocusForeground(root, SHOWCASE_CORNER_DP, insetH, insetV)
        }
        root.setPadding(targetPadH, targetPadV, targetPadH, targetPadV)
    }

    companion object {
        fun create(
            context: Context,
            cache: CoastalArtworkCache,
        ): CoastalRowViewHolder {
            val root =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    installCoastalViewTvFocus(this, SHOWCASE_CORNER_DP)
                }
            val thumbSize = coastalDpToPx(context, VIEW_THUMBNAIL_DP)
            val thumbnail =
                CoastalPlateImageView(context, cache).apply {
                    applyCoastalRoundedOutline(this, VIEW_THUMBNAIL_CORNER_DP)
                }
            val thumbParams =
                LinearLayout.LayoutParams(thumbSize, thumbSize).apply {
                    marginEnd = coastalDpToPx(context, SHOWCASE_GAP_SM_DP)
                }
            val titleView = createRowTitleView(context)
            val subtitleView = createRowSubtitleView(context)
            val badgeView = createRowBadgeView(context)
            val textColumn = createTextColumn(context, titleView, subtitleView)
            root.addView(thumbnail, thumbParams)
            root.addView(textColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val badgeParams =
                LinearLayout
                    .LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        marginStart = coastalDpToPx(context, SHOWCASE_GAP_SM_DP)
                    }
            root.addView(badgeView, badgeParams)
            val holder = CoastalRowViewHolder(root, thumbnail, titleView, subtitleView, badgeView)
            root.tag = holder
            return holder
        }

        private fun createRowBadgeView(context: Context): TextView {
            val padH = coastalDpToPx(context, VIEW_BADGE_PAD_H_DP)
            val padV = coastalDpToPx(context, VIEW_BADGE_PAD_V_DP)
            return TextView(context).apply {
                typeface = Typeface.MONOSPACE
                textSize = VIEW_BADGE_SP
                setPadding(padH, padV, padH, padV)
                maxLines = 1
                visibility = View.GONE
            }
        }

        private fun createRowTitleView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(COASTAL_TEXT_HEX.toInt())
                textSize = VIEW_TITLE_SP
                setTypeface(null, Typeface.BOLD)
                maxLines = VIEW_TITLE_MAX_LINES
                ellipsize = TextUtils.TruncateAt.END
            }

        private fun createRowSubtitleView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(COASTAL_MUTED_HEX.toInt())
                textSize = VIEW_SUBTITLE_SP
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

        private fun createTextColumn(
            context: Context,
            titleView: TextView,
            subtitleView: TextView,
        ): LinearLayout =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val wrap =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                addView(titleView, wrap)
                addView(
                    subtitleView,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
    }
}
