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
import mobi.parchment.compose.lazy.ParchmentState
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
    val pageInput: SpatialScrollEngine.PageInput?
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

private inline fun SpatialScrollEngine.resolveMovement(
    delta: Float,
    apply: (Long, Long, Double, Float) -> Float,
): Float {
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
    return apply(nextOffset, actualPixels, movement - actualPixels, consumed.toFloat())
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
internal class SpatialScrollEngine(
    private val state: ParchmentState? = null,
) : RemeasurementModifier {
    private var measuredPageInput: PageInput? = null

    // Pages can move or change size in the same frame as a gesture. Clamp that step only
    // after resolving the new reading anchor. Publish it once the new layout is visible.
    internal class PageInput(
        private val state: ParchmentState,
    ) {
        private val engine = state.scrollEngine
        private var request = 0f
        private var consumed = 0f
        private var generation = 0
        private var host: Remeasurement? = null
        var pixels = 0L
            private set

        fun measure(
            attached: Remeasurement?,
            delta: Float,
        ): Float {
            if (attached == null || host != null || state.targetResolver?.viewportExtent == 0) return 0f
            host = attached
            request = delta
            consumed = 0f
            pixels = 0L
            generation = state.scrollCommandGeneration
            try {
                if (staysWithinPixel(delta) && state.targetResolver?.needsRemeasure == false) {
                    apply()
                } else if (host === engine.host && generation == state.scrollCommandGeneration) {
                    attached.forceRemeasure()
                    // A host may defer layout. Only the last measured geometry can take this step.
                    if (request != 0f && engine.viewportAvailable && state.targetResolver?.needsRemeasure == false) {
                        apply()
                    }
                }
            } finally {
                host = null
                engine.measuredPageInput = null
            }
            val result = consumed
            val current = generation == state.scrollCommandGeneration && state.targetResolver?.pageInput === this
            if (current && engine.host === attached) engine.lastConsumedPixels = pixels
            return result
        }

        // Retain subpixel motion without forcing layout. At a bound a data edit can reopen travel.
        private fun staysWithinPixel(delta: Float): Boolean {
            val movement = engine.fraction + delta
            val blocked = if (movement > 0.0) engine.offset == engine.maximum else engine.offset == 0L
            return blocked || movement.roundToLong() == 0L
        }

        fun apply() {
            val owner = host != null && host === engine.host && state.targetResolver?.pageInput === this
            if (!owner || generation != state.scrollCommandGeneration || request == 0f) return
            val delta = request
            request = 0f
            consumed =
                engine.resolveMovement(delta) { next, movement, remainder, amount ->
                    engine.fraction = remainder
                    if (movement != 0L) engine.offset = next
                    if (amount == 0f) engine.velocityTracker.clear() else engine.velocityTracker.record(amount)
                    pixels = movement
                    engine.measuredPageInput = this
                    amount
                }
        }
    }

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
        get() = measuredPageInput?.pixels ?: field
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
        val input = if (delta == 0f) null else state?.targetResolver?.pageInput
        if (attached == null || input != null) return input?.measure(attached, delta) ?: 0f
        return resolveMovement(delta) { nextOffset, actualPixels, remainder, consumedPx ->
            fraction = remainder
            if (actualPixels != 0L) offset = nextOffset
            lastConsumedPixels = actualPixels
            if (actualPixels != 0L) {
                velocityTracker.record(consumedPx)
                attached.forceRemeasure()
            } else if (consumedPx != 0f) {
                velocityTracker.record(consumedPx)
            } else {
                velocityTracker.clear()
            }
            consumedPx
        }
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
        measuredPageInput = null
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
