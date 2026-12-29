// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.provider.Settings
import android.view.View
import androidx.core.graphics.drawable.toDrawable
import mobi.parchment.showcase.R
import mobi.parchment.showcase.ui.kit.ShowcaseAudioPort

private const val VIEW_FOCUS_SCALE: Float = 1.04f
private const val VIEW_FOCUS_ANIM_MS: Long = 140L
private const val VIEW_FOCUS_ELEVATION_DP: Int = 6

internal fun createCoastalFocusRingDrawable(
    context: Context,
    cornerDp: Int,
): StateListDrawable {
    val stroke = context.resources.getDimensionPixelSize(R.dimen.coastal_tv_focus_stroke)
    val focused =
        createCoastalRoundedBackgroundPx(
            context = context,
            fillColor = context.getColor(R.color.coastal_focus),
            strokeColor = context.getColor(R.color.coastal_accent),
            cornerDp = cornerDp,
            strokePx = stroke,
        )
    val pressed =
        createCoastalRoundedBackgroundPx(
            context = context,
            fillColor = context.getColor(R.color.coastal_focus),
            strokeColor = context.getColor(R.color.coastal_gold),
            cornerDp = cornerDp,
            strokePx = stroke,
        )
    return StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), pressed)
        addState(intArrayOf(android.R.attr.state_focused), focused)
        addState(intArrayOf(), 0.toDrawable())
    }
}

internal fun installCoastalViewTvFocus(
    view: View,
    cornerDp: Int,
    insetHorizontalPx: Int = 0,
    insetVerticalPx: Int = 0,
    onFocused: ((View) -> Unit)? = null,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        view.defaultFocusHighlightEnabled = false
    }
    view.isFocusable = true
    view.isFocusableInTouchMode = false
    updateCoastalViewFocusForeground(view, cornerDp, insetHorizontalPx, insetVerticalPx)
    view.onFocusChangeListener = CoastalViewFocus(onFocused)
}

internal fun View.showcaseAudio(): ShowcaseAudioPort? = rootView.getTag(R.id.showcase_audio) as? ShowcaseAudioPort

private class CoastalViewFocus(
    private val onFocused: ((View) -> Unit)?,
) : View.OnFocusChangeListener {
    override fun onFocusChange(
        view: View,
        hasFocus: Boolean,
    ) {
        animateCoastalViewFocusScale(view, hasFocus)
        if (hasFocus) {
            view.showcaseAudio()?.playNavigation(view)
            onFocused?.invoke(view)
        }
    }
}

internal fun updateCoastalViewFocusForeground(
    view: View,
    cornerDp: Int,
    insetHorizontalPx: Int = 0,
    insetVerticalPx: Int = 0,
) {
    val ring = createCoastalFocusRingDrawable(view.context, cornerDp)
    view.foreground =
        if (insetHorizontalPx > 0 || insetVerticalPx > 0) {
            InsetDrawable(ring, insetHorizontalPx, insetVerticalPx, insetHorizontalPx, insetVerticalPx)
        } else {
            ring
        }
}

internal fun resetCoastalViewFocusVisual(view: View) {
    val running = view.getTag(R.id.showcase_focus_animator) as? ObjectAnimator
    running?.cancel()
    view.setTag(R.id.showcase_focus_animator, null)
    val focused = view.isFocused
    val scale = if (focused && areViewAnimatorsEnabled(view.context)) VIEW_FOCUS_SCALE else 1f
    view.scaleX = scale
    view.scaleY = scale
    view.translationZ = if (focused) coastalDpToPx(view.context, VIEW_FOCUS_ELEVATION_DP).toFloat() else 0f
}

private fun areViewAnimatorsEnabled(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        ValueAnimator.areAnimatorsEnabled()
    } else {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }

private fun animateCoastalViewFocusScale(
    view: View,
    hasFocus: Boolean,
) {
    val previous = view.getTag(R.id.showcase_focus_animator) as? ObjectAnimator
    previous?.cancel()
    val targetElevation = if (hasFocus) coastalDpToPx(view.context, VIEW_FOCUS_ELEVATION_DP).toFloat() else 0f
    view.translationZ = targetElevation
    if (!areViewAnimatorsEnabled(view.context)) {
        view.scaleX = 1f
        view.scaleY = 1f
        view.setTag(R.id.showcase_focus_animator, null)
        return
    }
    val targetScale = if (hasFocus) VIEW_FOCUS_SCALE else 1f
    val animator =
        ObjectAnimator
            .ofPropertyValuesHolder(
                view,
                PropertyValuesHolder.ofFloat(View.SCALE_X, targetScale),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, targetScale),
            ).apply {
                duration = VIEW_FOCUS_ANIM_MS
            }
    view.setTag(R.id.showcase_focus_animator, animator)
    animator.start()
}
