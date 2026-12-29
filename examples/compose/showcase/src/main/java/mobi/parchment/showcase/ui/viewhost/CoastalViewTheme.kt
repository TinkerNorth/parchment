// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import mobi.parchment.showcase.R
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP

private class RoundedRectOutlineProvider(
    private val radiusPx: Float,
) : ViewOutlineProvider() {
    override fun getOutline(
        view: View,
        outline: Outline,
    ) {
        outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
    }
}

internal fun coastalDpToPx(
    context: Context,
    dp: Int,
): Int = (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

internal fun createCoastalRoundedBackground(
    context: Context,
    fillColor: Int,
    strokeColor: Int,
    cornerDp: Int,
    strokeDp: Int = SHOWCASE_BORDER_DP,
): GradientDrawable {
    val widthPx = coastalDpToPx(context, strokeDp)
    return createCoastalRoundedBackgroundPx(context, fillColor, strokeColor, cornerDp, widthPx)
}

internal fun createCoastalRoundedBackgroundPx(
    context: Context,
    fillColor: Int,
    strokeColor: Int,
    cornerDp: Int,
    strokePx: Int,
): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = coastalDpToPx(context, cornerDp).toFloat()
        setColor(fillColor)
        setStroke(strokePx, strokeColor)
    }

internal fun View.createCoastalScrimDrawable(): GradientDrawable =
    GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(
            context.getColor(R.color.coastal_scrim_top),
            context.getColor(R.color.coastal_scrim_mid),
            context.getColor(R.color.coastal_scrim_bottom),
        ),
    )

internal fun applyCoastalRoundedOutline(
    view: View,
    cornerDp: Int,
) {
    view.outlineProvider = RoundedRectOutlineProvider(coastalDpToPx(view.context, cornerDp).toFloat())
    view.clipToOutline = true
}
