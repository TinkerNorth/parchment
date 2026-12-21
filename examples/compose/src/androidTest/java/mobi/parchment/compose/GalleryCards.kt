// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.widget.BaseAdapter
import android.widget.TextView
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios
import kotlin.math.roundToInt

internal class GalleryCards(
    private val layout: GalleryLayout,
    private val backdrop: Boolean = false,
) : BaseAdapter(),
    MasonryItemAspectRatios {
    private val colors = intArrayOf(0x235D62, 0xA54531, 0x453F76, 0x995620, 0x345687, 0x854563, 0x4A653C)
    private val ratios = floatArrayOf(0.8f, 1.4f, 1.1f, 0.7f, 1.6f)

    override fun getCount() = 48

    override fun hasStableIds() = true

    override fun getItemId(position: Int) = position.toLong()

    override fun getItem(position: Int) = getItemId(position)

    override fun getItemAspectRatio(position: Int) = ratios[position % ratios.size]

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val card = convertView as? TextView ?: createCard(parent)
        val fill = (card.background as InsetDrawable).drawable as GradientDrawable
        fill.setColor(Color.BLACK or colors[position % colors.size])
        if (!backdrop) card.text = parent.context.getString(R.string.gallery_card, position + 1)
        return card
    }

    private fun createCard(parent: ViewGroup): TextView {
        val density = parent.resources.displayMetrics.density
        val width = if (layout == GalleryLayout.SHELF) (168 * density).roundToInt() else LayoutParams.MATCH_PARENT
        val height =
            when (layout) {
                GalleryLayout.LIST, GalleryLayout.FIXED -> (88 * density).roundToInt()
                GalleryLayout.PARALLAX -> ((if (backdrop) 96 else 160) * density).roundToInt()
                else -> LayoutParams.MATCH_PARENT
            }
        val inset = if (layout == GalleryLayout.PARALLAX && !backdrop) 24 else 4
        val fill = GradientDrawable().apply { cornerRadius = density * 12 }
        return TextView(parent.context).apply {
            layoutParams = LayoutParams(width, height)
            background = InsetDrawable(fill, (inset * density).roundToInt())
            gravity = Gravity.CENTER
            textSize = 17f
            setTextColor(Color.WHITE)
            if (backdrop) {
                alpha = 0.35f
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }
    }
}
