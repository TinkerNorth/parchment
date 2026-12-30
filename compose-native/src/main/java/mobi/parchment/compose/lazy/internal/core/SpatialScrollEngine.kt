// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import mobi.parchment.compose.lazy.ParchmentSnapshot
import kotlin.math.roundToLong

private const val MIN_VELOCITY_DT_NANOS = 1_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val MAX_VELOCITY_PX_PER_SEC = 50_000f
private const val VELOCITY_STALE_NANOS = 100_000_000L

internal fun interface StateFrameCache {
    fun clear()
}

internal interface IndexedExtentSource {
    fun estimatedItemExtent(index: Int): Int?
}

@JvmDefaultWithoutCompatibility
internal interface CarouselPageSource {
    val carouselStep: Int
    val carouselItemCount: Int
    val carouselMaxScroll: Long
    val carouselIsCircular: Boolean
    val usesFocalAlignment: Boolean
        get() = true
}

@JvmDefaultWithoutCompatibility
internal interface ScrollTargetResolver {
    val viewportExtent: Int
    val itemCount: Int
    val activeSnapshot: ParchmentSnapshot?
        get() = null
    val needsRemeasure: Boolean
        get() = false
    val isCircular: Boolean
        get() = false
    val circularPeriod: Long
        get() = 0L

    fun indexForKey(key: Any): Int = -1

    fun onDetached() {}

    fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long?
}

internal class PendingScrollTarget(
    @JvmField val index: Int,
    @JvmField val scrollOffset: Int,
)

internal class ScrollVelocityTracker {
    var velocityPxPerSec: Float = 0f
        private set
    var clockNanos: (() -> Long)? = null
    private var lastVelocityNanos: Long = 0L
    private var pendingDeltaPx: Float = 0f
    private var wasScrollInProgress: Boolean = false

    fun record(
        deltaPx: Float,
        nowNanos: Long = clockNanos?.invoke() ?: System.nanoTime(),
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
        nowNanos: Long = clockNanos?.invoke() ?: System.nanoTime(),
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

internal fun interface ScrollDeltaObserver {
    fun onScroll(delta: Long)
}

// Bounds updates and anchor compensation are geometry changes, never scroll gestures.
internal fun SpatialScrollEngine.observeScroll(observer: ScrollDeltaObserver): Disposal {
    val list = observers ?: ArrayList<ScrollDeltaObserver>(1).also { observers = it }
    list.add(observer)
    return Disposal { list.remove(observer) }
}

/**
 * 64-bit pixel scroll engine with double-precision subpixel accumulation.
 */
internal class SpatialScrollEngine : RemeasurementModifier {
    var offset: Long by mutableLongStateOf(0L)
        private set
    var maximum: Long by mutableLongStateOf(0L)
        private set
    var fraction: Double by mutableDoubleStateOf(0.0)
        private set
    var viewportAvailable: Boolean by mutableStateOf(true)
    var host: Remeasurement? by mutableStateOf(null)
        private set
    var lastScrolledForward: Boolean by mutableStateOf(false)
        private set
    var lastScrolledBackward: Boolean by mutableStateOf(false)
        private set
    var lastConsumedPixels: Long = 0L
        private set(pixels) {
            field = pixels
            if (pixels == 0L) return
            lastScrolledForward = pixels > 0L
            lastScrolledBackward = pixels < 0L
            val list = observers ?: return
            for (index in list.indices) list[index].onScroll(pixels)
        }

    @JvmField internal var layoutDirection: LayoutDirection = LayoutDirection.Ltr
    var zOrderRevision: Int by mutableIntStateOf(0)
        private set

    @JvmField internal val velocityTracker: ScrollVelocityTracker = ScrollVelocityTracker()

    @JvmField internal var motionFrameCache: StateFrameCache? = null

    // The mutex can hand scrolling to a drag before the cancelled animation's caller resumes.
    @JvmField internal var animationOwner: Job? = null

    val scrollVelocityPxPerSec: Float
        get() = velocityTracker.velocityPxPerSec
    internal var velocityClockNanos: (() -> Long)?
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
        motionFrameCache?.clear()
    }

    fun canScrollForward(): Boolean = viewportAvailable && host != null && (offset < maximum || fraction < 0.0)

    fun canScrollBackward(): Boolean = viewportAvailable && host != null && (offset > 0L || fraction > 0.0)

    @JvmField internal var observers: MutableList<ScrollDeltaObserver>? = null

    fun consume(delta: Float): Float {
        val attached = if (viewportAvailable && delta.isFinite()) host else null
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
        if (actualPixels != 0L) offset = nextOffset
        lastConsumedPixels = actualPixels
        val consumedPx = consumed.toFloat()
        if (actualPixels != 0L) {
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
        val restored = savedOffset.coerceAtLeast(0L)
        maximum = maxOf(maximum, restored)
        offset = restored
        fraction = 0.0
        velocityTracker.clear()
    }
}

internal class ResolvedContentPadding(
    @JvmField val beforePx: Int,
    @JvmField val afterPx: Int,
    @JvmField val crossStartPx: Int,
    @JvmField val crossEndPx: Int,
) {
    val crossTotalPx: Int
        get() = crossStartPx + crossEndPx
}

internal class ScrollSurfaceOptions(
    @JvmField val orientation: Orientation,
    @JvmField val reverseLayout: Boolean,
    @JvmField val flingBehavior: FlingBehavior,
    @JvmField val userScrollEnabled: Boolean,
    @JvmField val overscrollEffect: OverscrollEffect?,
    @JvmField val clipToPadding: Boolean,
)
