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
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.JustifiedItems
import mobi.parchment.widget.adapterview.MasonryItems
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color as ComposeColor

internal const val PRINT_HEIGHT_DP = 88
internal const val SHELF_PRINT_WIDTH_DP = 168

internal class GalleryCards(
    val layout: GalleryLayout,
    private val backdrop: Boolean = false,
    override val itemCount: Int = 48,
) : BaseAdapter(),
    JustifiedItems,
    MasonryItems,
    MasonryItemAspectRatios {
    private val colors = intArrayOf(0x235D62, 0xA54531, 0x453F76, 0x995620, 0x345687, 0x854563, 0x4A653C)
    private val ratios = floatArrayOf(0.8f, 1.4f, 1.1f, 0.7f, 1.6f)

    val sceneHeight = if (backdrop) 96 else 160
    private val inset = if (layout == GalleryLayout.PARALLAX && !backdrop) 24 else 4

    override fun getCount() = itemCount

    override fun hasStableIds() = true

    override fun getItemId(position: Int) = position.toLong()

    override fun idAt(position: Int) = getItemId(position)

    override fun positionForStableId(id: Long): Int = if (id in 0L until itemCount.toLong()) id.toInt() else -1

    override fun getItem(position: Int) = getItemId(position)

    override fun getItemAspectRatio(position: Int) = ratios[position % ratios.size]

    private fun colorAt(position: Int): Int = Color.BLACK or colors[position % colors.size]

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        val print =
            if (backdrop) {
                Modifier.alpha(0.35f)
            } else {
                Modifier.semantics(mergeDescendants = true) { testTag = "$itemCount/$key" }
            }
        val card =
            print
                .fillMaxSize()
                .carouselFocus()
                .padding(inset.dp)
                .background(ComposeColor(colorAt(index)), RoundedCornerShape(12.dp))
        Box(card, contentAlignment = Alignment.Center) {
            if (!backdrop) {
                BasicText(
                    stringResource(R.string.gallery_card, index + 1),
                    style = TextStyle(color = ComposeColor.White, fontSize = 17.sp, textAlign = TextAlign.Center),
                )
            }
        }
    }

    @Composable
    private fun Modifier.carouselFocus(): Modifier {
        if (backdrop || layout != GalleryLayout.CAROUSEL) return this
        val focused = remember { mutableStateOf(false) }
        return this
            .onFocusChanged { focused.value = it.isFocused }
            .focusable()
            .drawWithContent {
                drawContent()
                val gap = 8.dp.toPx()
                if (focused.value && size.minDimension > 2 * gap) {
                    inset(gap) {
                        drawRoundRect(ComposeColor.White, cornerRadius = CornerRadius(gap), style = Stroke(3.dp.toPx()))
                    }
                }
            }
    }

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val card = convertView as? TextView ?: createCard(parent)
        val fill = (card.background as InsetDrawable).drawable as GradientDrawable
        fill.setColor(colorAt(position))
        if (!backdrop) card.text = parent.context.getString(R.string.gallery_card, position + 1)
        return card
    }

    private fun createCard(parent: ViewGroup): TextView {
        val density = parent.resources.displayMetrics.density
        val width =
            if (layout == GalleryLayout.SHELF) {
                (SHELF_PRINT_WIDTH_DP * density).roundToInt()
            } else {
                LayoutParams.MATCH_PARENT
            }
        val height =
            when (layout) {
                GalleryLayout.LIST, GalleryLayout.FIXED -> (PRINT_HEIGHT_DP * density).roundToInt()
                GalleryLayout.PARALLAX -> (sceneHeight * density).roundToInt()
                else -> LayoutParams.MATCH_PARENT
            }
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
