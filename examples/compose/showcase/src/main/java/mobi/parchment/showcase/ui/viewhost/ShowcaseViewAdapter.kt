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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListAdapter
import android.widget.TextView
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.ViewRowSpec
import mobi.parchment.showcase.data.ViewRowSpecList
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.SHOWCASE_CARD_CORNER_DP
import mobi.parchment.showcase.ui.kit.SHOWCASE_CORNER_DP
import mobi.parchment.showcase.ui.kit.SHOWCASE_GAP_SM_DP
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.RowLifecycle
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

internal data class ViewRowLayout(
    val fixedWidthPx: Int = 0,
    val fixedHeightPx: Int = 0,
    val horizontalInsetDp: Int = VIEW_DEFAULT_INSET_DP,
    val verticalInsetDp: Int = VIEW_DEFAULT_INSET_DP,
) {
    val widthPx: Int
        get() = if (fixedWidthPx > 0) fixedWidthPx else ViewGroup.LayoutParams.MATCH_PARENT
}

internal interface ShowcaseViewAdapter :
    ListAdapter,
    ItemAspectRatios,
    ItemExtentProvider {
    var rows: ViewRowSpecList

    companion object {
        operator fun invoke(
            rows: ViewRowSpecList,
            artworkCache: CoastalArtworkCache? = null,
            layout: ViewRowLayout = ViewRowLayout(),
        ): ShowcaseViewAdapter = CoastalListAdapter(rows, artworkCache, layout)
    }
}

private class CoastalListAdapter(
    rows: ViewRowSpecList,
    private val artworkCache: CoastalArtworkCache?,
    private val layout: ViewRowLayout,
) : BaseAdapter(),
    ShowcaseViewAdapter {
    override var rows: ViewRowSpecList = rows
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
    ): Int = if (vertical) layout.fixedHeightPx else layout.fixedWidthPx

    override fun getItemExtentPrefix(
        exclusiveEnd: Int,
        viewport: ViewGroup?,
        vertical: Boolean,
    ): Long {
        val extent = if (vertical) layout.fixedHeightPx else layout.fixedWidthPx
        return if (extent > 0) exclusiveEnd.toLong() * extent.toLong() else -1L
    }

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val spec = rows[position]
        val context = parent.context
        return if (getItemViewType(position) == VIEW_TYPE_FULL_BLEED) {
            bindFullBleedCard(convertView, parent, artworkCache, spec, layout)
        } else {
            val holder =
                (convertView?.tag as? CoastalRowViewHolder)
                    ?: CoastalRowViewHolder.create(context, artworkCache)
            val height = if (layout.fixedHeightPx > 0) layout.fixedHeightPx else ViewGroup.LayoutParams.WRAP_CONTENT
            holder.bind(spec, layout.horizontalInsetDp, layout.verticalInsetDp, layout.widthPx, height)
            holder.root
        }
    }
}

// Parchment delivers lifecycle events only to the row returned by the adapter.
private class FullBleedRow(
    context: Context,
    val card: CoastalPlateCard,
) : FrameLayout(context),
    RowLifecycle {
    constructor(context: Context) : this(context, createCoastalPlateCardView(context, null))

    init {
        addView(card.view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onRowUnbound() {
        card.onRowUnbound()
        contentDescription = null
    }

    override fun onRowReleased() = onRowUnbound()
}

private class ThumbnailRow(
    context: Context,
) : LinearLayout(context),
    RowLifecycle {
    override fun onRowUnbound() {
        (tag as? CoastalRowViewHolder)?.unbind()
    }

    override fun onRowReleased() = onRowUnbound()
}

private fun bindFullBleedCard(
    convertView: View?,
    parent: ViewGroup,
    cache: CoastalArtworkCache?,
    spec: ViewRowSpec,
    layout: ViewRowLayout,
): View {
    val context = parent.context
    val insetH = if (layout.horizontalInsetDp > 0) coastalDpToPx(context, layout.horizontalInsetDp) else 0
    val insetV = if (layout.verticalInsetDp > 0) coastalDpToPx(context, layout.verticalInsetDp) else 0
    val container =
        (convertView as? FullBleedRow)
            ?: FullBleedRow(context, createCoastalPlateCardView(context, cache)).apply {
                installCoastalViewTvFocus(this, SHOWCASE_CARD_CORNER_DP, insetH, insetV)
            }
    container.card.bind(spec, spec.badge)
    if (container.paddingLeft != insetH || container.paddingTop != insetV) {
        updateCoastalViewFocusForeground(container, SHOWCASE_CARD_CORNER_DP, insetH, insetV)
    }
    container.setPadding(insetH, insetV, insetH, insetV)
    container.contentDescription = container.card.view.contentDescription
    resetCoastalViewFocusVisual(container)
    val existing = container.layoutParams
    val height = if (layout.fixedHeightPx > 0) layout.fixedHeightPx else coastalDpToPx(context, VIEW_DEFAULT_HEIGHT_DP)
    if (existing == null || existing.width != layout.widthPx || existing.height != height) {
        container.layoutParams = ViewGroup.LayoutParams(layout.widthPx, height)
    }
    return container
}

internal interface CoastalRowViewHolder {
    val root: LinearLayout

    fun bind(
        spec: ViewRowSpec,
        horizontalInsetDp: Int,
        verticalInsetDp: Int,
        widthPx: Int,
        heightPx: Int,
    )

    fun bindStatus(
        spec: ViewRowSpec,
        horizontalInsetDp: Int,
        verticalInsetDp: Int,
    )

    fun unbind()

    companion object {
        fun create(
            context: Context,
            cache: CoastalArtworkCache?,
        ): CoastalRowViewHolder = ThumbnailBinding.create(context, cache)
    }
}

private class ThumbnailBinding private constructor(
    override val root: LinearLayout,
    private val thumbnail: CoastalPlateImage,
    private val titleView: TextView,
    private val subtitleView: TextView,
    private val badgeView: TextView,
) : CoastalRowViewHolder {
    override fun bind(
        spec: ViewRowSpec,
        horizontalInsetDp: Int,
        verticalInsetDp: Int,
        widthPx: Int,
        heightPx: Int,
    ) {
        if (spec.artworkRes != 0) {
            thumbnail.view.visibility = View.VISIBLE
            thumbnail.bindArtwork(spec.artworkRes, spec.framing)
        } else {
            thumbnail.onRowUnbound()
            thumbnail.view.visibility = View.GONE
        }
        titleView.text = spec.label
        if (spec.subtitle.isNotEmpty()) {
            subtitleView.visibility = View.VISIBLE
            subtitleView.text = spec.subtitle
        } else {
            subtitleView.visibility = View.GONE
        }
        bindStatus(spec, horizontalInsetDp, verticalInsetDp)
        resetCoastalViewFocusVisual(root)
        val existing = root.layoutParams
        if (existing == null || existing.width != widthPx || existing.height != heightPx) {
            root.layoutParams = ViewGroup.LayoutParams(widthPx, heightPx)
        }
    }

    override fun unbind() {
        thumbnail.onRowUnbound()
        titleView.text = null
        subtitleView.text = null
        badgeView.text = null
        root.contentDescription = null
    }

    override fun bindStatus(
        spec: ViewRowSpec,
        horizontalInsetDp: Int,
        verticalInsetDp: Int,
    ) {
        val context = root.context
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
        val fillColor =
            if (spec.selected && spec.tint.toInt() == context.getColor(R.color.coastal_surface)) {
                context.getColor(R.color.coastal_raised)
            } else {
                spec.tint.toInt()
            }
        val borderDp = if (spec.selected) VIEW_SELECTED_BORDER_DP else SHOWCASE_BORDER_DP
        val borderColor = context.getColor(if (spec.selected) R.color.coastal_accent else R.color.coastal_outline)
        val card =
            createCoastalRoundedBackground(
                context = context,
                fillColor = fillColor,
                strokeColor = borderColor,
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
            cache: CoastalArtworkCache?,
        ): CoastalRowViewHolder {
            val root =
                ThumbnailRow(context).apply {
                    minimumHeight = coastalDpToPx(context, VIEW_DEFAULT_HEIGHT_DP)
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    installCoastalViewTvFocus(this, SHOWCASE_CORNER_DP)
                }
            val thumbSize = coastalDpToPx(context, VIEW_THUMBNAIL_DP)
            val thumbnail =
                createCoastalPlateImageView(context, cache).apply {
                    applyCoastalRoundedOutline(view, VIEW_THUMBNAIL_CORNER_DP)
                }
            val thumbParams =
                LinearLayout.LayoutParams(thumbSize, thumbSize).apply {
                    marginEnd = coastalDpToPx(context, SHOWCASE_GAP_SM_DP)
                }
            val titleView = createRowTitleView(context)
            val subtitleView = createRowSubtitleView(context)
            val badgeView = createRowBadgeView(context)
            val textColumn = createTextColumn(context, titleView, subtitleView)
            root.addView(thumbnail.view, thumbParams)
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
            val holder = ThumbnailBinding(root, thumbnail, titleView, subtitleView, badgeView)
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
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
            }
        }

        private fun createRowTitleView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(context.getColor(R.color.coastal_text))
                textSize = VIEW_TITLE_SP
                setTypeface(null, Typeface.BOLD)
                maxLines = VIEW_TITLE_MAX_LINES
                ellipsize = TextUtils.TruncateAt.END
            }

        private fun createRowSubtitleView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(context.getColor(R.color.coastal_muted))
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
