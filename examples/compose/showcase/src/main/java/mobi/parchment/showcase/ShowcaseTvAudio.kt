// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.provider.Settings
import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.graphics.drawable.toDrawable
import kotlin.math.roundToInt

private const val VIEW_FOCUS_SCALE: Float = 1.04f
private const val VIEW_FOCUS_ANIM_MS: Long = 140L
private const val VIEW_FOCUS_ELEVATION_DP: Int = 6

/**
 * Toggleable TV audio cue controller honoring both Android's system sound-effects preference
 * (`View.isSoundEffectsEnabled`) and the showcase's on-screen Sound toggle.
 */
@Stable
internal class ShowcaseTvAudioController(
    initialEnabled: Boolean = true,
) {
    var enabled: Boolean by mutableStateOf(initialEnabled)

    fun toggle() {
        enabled = !enabled
    }

    fun playNavigation(
        view: View?,
        effect: Int = SoundEffectConstants.NAVIGATION_DOWN,
    ) {
        if (enabled && view != null && view.isSoundEffectsEnabled) {
            view.playSoundEffect(effect)
        }
    }

    fun playClick(view: View?) {
        if (enabled && view != null && view.isSoundEffectsEnabled) {
            view.playSoundEffect(SoundEffectConstants.CLICK)
        }
    }
}

internal val LocalShowcaseTvAudio: ProvidableCompositionLocal<ShowcaseTvAudioController> =
    staticCompositionLocalOf { ShowcaseTvAudioController(initialEnabled = true) }

internal fun createCoastalFocusRingDrawable(
    context: Context,
    cornerDp: Int,
): StateListDrawable {
    val resources = context.resources
    val density = resources.displayMetrics.density
    val strokeDp = (resources.getDimension(R.dimen.coastal_tv_focus_stroke) / density).roundToInt()
    val focused =
        createCoastalRoundedBackground(
            context = context,
            fillColor = COASTAL_FOCUS_HEX.toInt(),
            strokeColor = COASTAL_ACCENT_HEX.toInt(),
            cornerDp = cornerDp,
            strokeDp = strokeDp,
        )
    val pressed =
        createCoastalRoundedBackground(
            context = context,
            fillColor = COASTAL_FOCUS_HEX.toInt(),
            strokeColor = COASTAL_GOLD_HEX.toInt(),
            cornerDp = cornerDp,
            strokeDp = strokeDp,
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
) {
    view.isFocusable = true
    view.isFocusableInTouchMode = false
    updateCoastalViewFocusForeground(view, cornerDp, insetHorizontalPx, insetVerticalPx)
    view.onFocusChangeListener =
        View.OnFocusChangeListener { target, hasFocus ->
            animateCoastalViewFocusScale(target, hasFocus)
            if (hasFocus && target.isSoundEffectsEnabled) {
                target.playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN)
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
