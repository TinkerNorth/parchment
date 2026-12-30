// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.focus

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.ui.modifier.modifierLocalOf
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ViewportItemMetrics
import kotlin.math.abs

internal val LocalFocusViewport = modifierLocalOf<ViewportInsetBringIntoViewSpec?> { null }

/** Compose reports physical coordinates. Resolve the logical insets from the latest measure on each request. */
internal class ViewportInsetBringIntoViewSpec(
    private val delegate: BringIntoViewSpec,
    private val state: ParchmentState,
    private val stickyInsetPx: (() -> Float)? = null,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        if (!isValidBringIntoViewInput(offset, size, containerSize)) return 0f
        val info = state.layoutInfo
        val mirrored =
            CircularVirtualSpace.isEffectiveReverseScrolling(
                info.orientation,
                info.reverseLayout,
                state.scrollEngine.layoutDirection,
            )
        val pivot = delegate as? ParchmentPivotBringIntoViewSpec
        val leading = leadingInset(info)
        val trailing = info.afterContentPadding.toFloat()
        val start = if (mirrored) trailing else leading
        val end = if (mirrored) leading else trailing
        val limit = (containerSize - 1f).coerceAtLeast(0f)
        val scale = if (start + end > limit) limit / (start + end) else 1f
        val available = containerSize - (start + end).coerceAtMost(limit)
        val relative = offset - start * scale
        return when {
            pivot == null -> delegate.calculateScrollDistance(relative, size, available)
            mirrored -> -pivot.distanceInViewport(available - relative - abs(size), size, available)
            else -> pivot.distanceInViewport(relative, size, available)
        }
    }

    fun availableExtent(): Float {
        val info = state.layoutInfo
        val size = ViewportItemMetrics.viewportMainExtent(info).toFloat()
        return (size - leadingInset(info) - info.afterContentPadding).coerceAtLeast(0f)
    }

    private fun leadingInset(info: ParchmentLayoutInfo): Float {
        val sticky = stickyInsetPx?.invoke() ?: 0f
        val chrome = (delegate as? ParchmentPivotBringIntoViewSpec)?.leadingInsetPx?.invoke() ?: 0f
        val before = info.beforeContentPadding.toFloat() + info.viewportOriginPx
        return maxOf(before, sticky.validInset(), chrome.validInset())
    }

    private fun Float.validInset(): Float = if (isFinite() && this > 0f) this else 0f
}

internal fun isValidBringIntoViewInput(
    offset: Float,
    size: Float,
    containerSize: Float,
): Boolean = offset.isFinite() && size.isFinite() && containerSize.isFinite() && containerSize > 0f
