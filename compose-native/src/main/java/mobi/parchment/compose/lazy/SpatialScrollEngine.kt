// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.overscroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToLong

private const val MIN_VELOCITY_DT_NANOS = 1_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val MAX_VELOCITY_PX_PER_SEC = 50_000f
private const val VELOCITY_STALE_NANOS = 100_000_000L

/**
 * 64-bit pixel scroll engine with double-precision subpixel accumulation.
 *
 * Only local gesture deltas are rounded to whole pixels, preventing float precision loss on
 * sparse multi-million-pixel virtual surfaces.
 */
internal class SpatialScrollEngine : RemeasurementModifier {
    var offset: Long by mutableLongStateOf(0L)
        private set
    var maximum: Long by mutableLongStateOf(0L)
        private set
    var fraction: Double by mutableDoubleStateOf(0.0)
        private set
    var host: Remeasurement? by mutableStateOf(null)
        private set
    var lastScrolledForward: Boolean by mutableStateOf(false)
        private set
    var lastScrolledBackward: Boolean by mutableStateOf(false)
        private set
    var lastConsumedPixels: Long = 0L
        private set
    internal var layoutDirection: LayoutDirection = LayoutDirection.Ltr
    var zOrderRevision: Int by mutableIntStateOf(0)
        private set
    internal val velocityTracker: ScrollVelocityTracker = ScrollVelocityTracker()
    val scrollVelocityPxPerSec: Float
        get() = velocityTracker.velocityPxPerSec
    internal var velocityClockNanos: () -> Long
        get() = velocityTracker.clockNanos
        set(value) {
            velocityTracker.clockNanos = value
        }

    override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
        host = remeasurement
    }

    fun detachHost() {
        host = null
        velocityTracker.clear()
    }

    fun canScrollForward(): Boolean = host != null && (offset < maximum || fraction < 0.0)

    fun canScrollBackward(): Boolean = host != null && (offset > 0L || fraction > 0.0)

    fun consume(delta: Float): Float {
        val attached = if (delta.isFinite()) host else null
        if (attached == null) return 0f
        val minMove = (-offset).toDouble()
        val maxMove = (maximum - offset).toDouble()
        val movement = (fraction + delta.toDouble()).coerceIn(minMove, maxMove)
        val consumed = movement - fraction
        val pixels = movement.roundToLong()
        val nextOffset =
            if (pixels > 0L && offset > maximum - pixels) {
                maximum
            } else if (pixels < 0L && offset < -pixels) {
                0L
            } else {
                offset + pixels
            }
        val actualPixels = nextOffset - offset
        fraction = movement - actualPixels.toDouble()
        lastConsumedPixels = actualPixels
        val consumedPx = consumed.toFloat()
        if (actualPixels != 0L) {
            offset = nextOffset
            lastScrolledForward = actualPixels > 0L
            lastScrolledBackward = actualPixels < 0L
            velocityTracker.record(consumedPx)
            attached.forceRemeasure()
        } else if (consumedPx != 0f) {
            velocityTracker.record(consumedPx)
        } else {
            velocityTracker.clear()
        }
        return consumedPx
    }

    fun updateBounds(nextMaximum: Long) {
        val clampedMax = nextMaximum.coerceAtLeast(0L)
        maximum = clampedMax
        if (offset > clampedMax || (offset == clampedMax && fraction > 0.0)) {
            offset = clampedMax
            fraction = 0.0
        }
    }

    fun jumpTo(target: Long) {
        val clamped = target.coerceIn(0L, maximum)
        val delta = clamped - offset
        offset = clamped
        fraction = 0.0
        lastConsumedPixels = delta
        velocityTracker.clear()
        if (delta != 0L) {
            lastScrolledForward = delta > 0L
            lastScrolledBackward = delta < 0L
        }
        host?.forceRemeasure()
    }

    fun setOffsetSilently(target: Long) {
        offset = target.coerceIn(0L, maximum)
        fraction = 0.0
        velocityTracker.clear()
    }

    fun notifyZOrderChanged() {
        zOrderRevision++
    }

    fun restoreSavedOffset(savedOffset: Long) {
        offset = savedOffset.coerceAtLeast(0L)
        fraction = 0.0
        velocityTracker.clear()
    }
}

internal class ScrollVelocityTracker {
    var velocityPxPerSec: Float = 0f
        private set
    var clockNanos: () -> Long = System::nanoTime
    private var lastVelocityNanos: Long = 0L
    private var pendingDeltaPx: Float = 0f
    private var wasScrollInProgress: Boolean = false

    fun record(
        deltaPx: Float,
        nowNanos: Long = clockNanos(),
    ) {
        if (!deltaPx.isFinite() || deltaPx == 0f) return
        val previous = lastVelocityNanos
        if (previous == 0L) {
            lastVelocityNanos = nowNanos
            pendingDeltaPx = 0f
        } else {
            pendingDeltaPx += deltaPx
            val dtNanos = nowNanos - previous
            if (dtNanos >= MIN_VELOCITY_DT_NANOS) {
                val velocity = pendingDeltaPx * NANOS_PER_SECOND / dtNanos.toFloat()
                velocityPxPerSec = velocity.coerceIn(-MAX_VELOCITY_PX_PER_SEC, MAX_VELOCITY_PX_PER_SEC)
                lastVelocityNanos = nowNanos
                pendingDeltaPx = 0f
            }
        }
    }

    fun clear() {
        velocityPxPerSec = 0f
        lastVelocityNanos = 0L
        pendingDeltaPx = 0f
        wasScrollInProgress = false
    }

    fun current(
        scrollInProgress: Boolean,
        nowNanos: Long = clockNanos(),
    ): Float {
        if (scrollInProgress) {
            wasScrollInProgress = true
        } else if (wasScrollInProgress) {
            clear()
        }
        val previous = lastVelocityNanos
        if (previous != 0L && nowNanos - previous > VELOCITY_STALE_NANOS) {
            velocityPxPerSec = 0f
            pendingDeltaPx = 0f
        }
        return velocityPxPerSec
    }
}

internal class ResolvedContentPadding(
    val beforePx: Int,
    val afterPx: Int,
    val crossStartPx: Int,
    val crossEndPx: Int,
) {
    val crossTotalPx: Int
        get() = crossStartPx + crossEndPx
}

internal fun Density.resolveContentPadding(
    paddingValues: PaddingValues,
    orientation: Orientation,
    layoutDirection: LayoutDirection,
    reverseLayout: Boolean,
): ResolvedContentPadding {
    val topPx = paddingValues.calculateTopPadding().roundToPx().coerceAtLeast(0)
    val bottomPx = paddingValues.calculateBottomPadding().roundToPx().coerceAtLeast(0)
    val startPx = paddingValues.calculateStartPadding(layoutDirection).roundToPx().coerceAtLeast(0)
    val endPx = paddingValues.calculateEndPadding(layoutDirection).roundToPx().coerceAtLeast(0)
    return if (orientation == Orientation.Vertical) {
        ResolvedContentPadding(
            beforePx = if (reverseLayout) bottomPx else topPx,
            afterPx = if (reverseLayout) topPx else bottomPx,
            crossStartPx = startPx,
            crossEndPx = endPx,
        )
    } else {
        ResolvedContentPadding(
            beforePx = if (reverseLayout) endPx else startPx,
            afterPx = if (reverseLayout) startPx else endPx,
            crossStartPx = topPx,
            crossEndPx = bottomPx,
        )
    }
}

internal class ScrollSurfaceOptions(
    val orientation: Orientation,
    val reverseLayout: Boolean,
    val flingBehavior: FlingBehavior,
    val userScrollEnabled: Boolean,
    val overscrollEffect: OverscrollEffect?,
    val clipToPadding: Boolean,
)

@Composable
internal fun Modifier.parchmentScrollSurface(
    state: ScrollableState,
    engine: SpatialScrollEngine,
    interactionSource: MutableInteractionSource,
    contentPadding: PaddingValues,
    options: ScrollSurfaceOptions,
): Modifier {
    val layoutDirection = LocalLayoutDirection.current
    engine.layoutDirection = layoutDirection
    val reverseDirection =
        ScrollableDefaults.reverseDirection(
            layoutDirection = layoutDirection,
            orientation = options.orientation,
            reverseScrolling = options.reverseLayout,
        )
    val clipped =
        if (options.clipToPadding) {
            clipToBounds().clipToContentPadding(contentPadding, layoutDirection)
        } else {
            clipToBounds()
        }
    val withOverscroll =
        if (options.overscrollEffect != null) {
            clipped.overscroll(options.overscrollEffect)
        } else {
            clipped
        }
    return withOverscroll
        .then(engine)
        .scrollable(
            state = state,
            orientation = options.orientation,
            overscrollEffect = options.overscrollEffect,
            enabled = options.userScrollEnabled,
            reverseDirection = reverseDirection,
            flingBehavior = options.flingBehavior,
            interactionSource = interactionSource,
        )
}

private fun Modifier.clipToContentPadding(
    contentPadding: PaddingValues,
    layoutDirection: LayoutDirection,
): Modifier =
    drawWithContent {
        val left = contentPadding.calculateLeftPadding(layoutDirection).toPx().coerceAtLeast(0f)
        val top = contentPadding.calculateTopPadding().toPx().coerceAtLeast(0f)
        val right = (size.width - contentPadding.calculateRightPadding(layoutDirection).toPx()).coerceAtLeast(left)
        val bottom = (size.height - contentPadding.calculateBottomPadding().toPx()).coerceAtLeast(top)
        clipRect(left = left, top = top, right = right, bottom = bottom) {
            this@drawWithContent.drawContent()
        }
    }
