// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.ViewRowSpec
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.SHOWCASE_CARD_CORNER_DP
import mobi.parchment.showcase.ui.kit.SHOWCASE_GAP_SM_DP
import mobi.parchment.widget.adapterview.RowLifecycle

private const val VIEW_CARD_PAD_H_DP: Int = 12
private const val VIEW_CARD_PAD_TOP_DP: Int = 28
private const val VIEW_CARD_PAD_BOTTOM_DP: Int = 10
private const val VIEW_BADGE_PAD_H_DP: Int = 8
private const val VIEW_BADGE_PAD_V_DP: Int = 3
private const val VIEW_BADGE_CORNER_DP: Int = 8
private const val VIEW_BADGE_SP: Float = 11f
private const val VIEW_TITLE_SP: Float = 15f
private const val VIEW_SUBTITLE_SP: Float = 13f
private const val VIEW_SELECTED_STROKE_DP: Int = 2
private const val VIEW_MAX_TITLE_LINES: Int = 2

internal interface CoastalPlateCard : RowLifecycle {
    val view: FrameLayout

    fun bind(
        spec: ViewRowSpec,
        badgeText: String = "",
    )
}

internal fun createCoastalPlateCardView(
    context: Context,
    cache: CoastalArtworkCache? = null,
): CoastalPlateCard = CoastalPlateCardView(context, cache)

private class CoastalPlateCardView(
    context: Context,
    cache: CoastalArtworkCache?,
) : FrameLayout(context),
    CoastalPlateCard {
    constructor(context: Context) : this(context, null)

    override val view: FrameLayout
        get() = this

    private val imageView = createCoastalPlateImageView(context, cache)
    private val badgeView: TextView = createBadgeView(context)
    private val titleView: TextView = createTitleView(context)
    private val subtitleView: TextView = createSubtitleView(context)
    private val borderOverlay: View = View(context)

    init {
        applyCoastalRoundedOutline(this, SHOWCASE_CARD_CORNER_DP)
        setBackgroundColor(context.getColor(R.color.coastal_surface))

        val match = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        addView(imageView.view, match)
        addView(badgeView, createBadgeLayoutParams(context))
        addView(createCaptionOverlay(context, titleView, subtitleView), createOverlayLayoutParams())
        addView(borderOverlay, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun bind(
        spec: ViewRowSpec,
        badgeText: String,
    ) {
        if (spec.artworkRes != 0) {
            imageView.view.visibility = View.VISIBLE
            imageView.bindArtwork(spec.artworkRes, spec.framing)
        } else {
            imageView.onRowUnbound()
            imageView.view.visibility = View.GONE
        }
        if (badgeText.isNotEmpty()) {
            badgeView.visibility = View.VISIBLE
            badgeView.text = badgeText
        } else {
            badgeView.visibility = View.GONE
        }
        titleView.text = spec.label
        if (spec.subtitle.isNotEmpty()) {
            subtitleView.visibility = View.VISIBLE
            subtitleView.text = spec.subtitle
        } else {
            subtitleView.visibility = View.GONE
        }
        val strokeDp = if (spec.selected) VIEW_SELECTED_STROKE_DP else SHOWCASE_BORDER_DP
        val strokeColor = context.getColor(if (spec.selected) R.color.coastal_accent else R.color.coastal_outline)
        borderOverlay.background =
            createCoastalRoundedBackground(
                context = context,
                fillColor = 0,
                strokeColor = strokeColor,
                cornerDp = SHOWCASE_CARD_CORNER_DP,
                strokeDp = strokeDp,
            )
        contentDescription =
            listOf(spec.label, spec.subtitle, badgeText).filter(String::isNotEmpty).joinToString(". ")
    }

    override fun onRowUnbound() {
        imageView.onRowUnbound()
        badgeView.text = null
        titleView.text = null
        subtitleView.text = null
        contentDescription = null
    }

    override fun onRowReleased() = onRowUnbound()

    companion object {
        private fun createBadgeView(context: Context): TextView {
            val padH = coastalDpToPx(context, VIEW_BADGE_PAD_H_DP)
            val padV = coastalDpToPx(context, VIEW_BADGE_PAD_V_DP)
            return TextView(context).apply {
                typeface = Typeface.MONOSPACE
                setTextColor(context.getColor(R.color.coastal_canvas))
                textSize = VIEW_BADGE_SP
                setPadding(padH, padV, padH, padV)
                background =
                    createCoastalRoundedBackground(
                        context = context,
                        fillColor = context.getColor(R.color.coastal_accent),
                        strokeColor = context.getColor(R.color.coastal_accent),
                        cornerDp = VIEW_BADGE_CORNER_DP,
                    )
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
            }
        }

        private fun createTitleView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(context.getColor(R.color.coastal_text))
                textSize = VIEW_TITLE_SP
                setTypeface(null, Typeface.BOLD)
                maxLines = VIEW_MAX_TITLE_LINES
                ellipsize = TextUtils.TruncateAt.END
            }

        private fun createSubtitleView(context: Context): TextView =
            TextView(context).apply {
                setTextColor(context.getColor(R.color.coastal_muted))
                textSize = VIEW_SUBTITLE_SP
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

        private fun createBadgeLayoutParams(context: Context): LayoutParams =
            LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.START
                val margin = coastalDpToPx(context, SHOWCASE_GAP_SM_DP)
                setMargins(margin, margin, margin, margin)
            }

        private fun createOverlayLayoutParams(): LayoutParams =
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM
            }

        private fun createCaptionOverlay(
            context: Context,
            titleView: TextView,
            subtitleView: TextView,
        ): LinearLayout =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = createCoastalScrimDrawable()
                val padH = coastalDpToPx(context, VIEW_CARD_PAD_H_DP)
                val padTop = coastalDpToPx(context, VIEW_CARD_PAD_TOP_DP)
                val padBottom = coastalDpToPx(context, VIEW_CARD_PAD_BOTTOM_DP)
                setPadding(padH, padTop, padH, padBottom)
                val rowParams =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                addView(titleView, rowParams)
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
