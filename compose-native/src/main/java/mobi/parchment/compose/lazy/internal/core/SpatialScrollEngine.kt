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
import mobi.parchment.compose.lazy.discardRestore
import mobi.parchment.compose.lazy.interruptForInput
import kotlin.math.roundToLong
import kotlin.math.withSign

private const val MIN_VELOCITY_DT_NANOS = 1_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val MAX_VELOCITY_PX_PER_SEC = 50_000f
private const val VELOCITY_STALE_NANOS = 100_000_000L

internal fun interface StateFrameCache {
    fun clear()
}

internal interface IndexedExtentSource {
    val itemSpacingPx: Int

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
    val deferredJumps: DeferredJumps?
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

// An aspect ratio callback can replace a jump while the kernel is extending its packed prefix.
// Finish the current lookup and resolve the latest command before entering the host again.
internal class DeferredJumps(
    private val state: ParchmentState,
) {
    private var pending: PendingScrollTarget? = null
    private var interruption = 0
    private var generation = 0
    var resolving = false
        private set

    fun defer(
        index: Int,
        offset: Int,
    ): Boolean {
        if (!state.interruptForInput(jump = true)) return false
        pending = PendingScrollTarget(index, offset)
        interruption = state.scrollMutations.interruption
        generation = state.scrollCommandGeneration
        return true
    }

    private fun isCurrent(
        owner: ScrollTargetResolver?,
        host: Remeasurement?,
    ): Boolean =
        state.targetResolver === owner &&
            state.scrollEngine.host === host &&
            interruption == state.scrollMutations.interruption &&
            generation == state.scrollCommandGeneration

    inline fun resolve(
        index: Int,
        offset: Int,
        lookup: (Int, Int) -> Long?,
    ): Long? {
        // Animated scroll and key reveal own their mutation. Allow one nested lookup
        // and leave synchronous replacements for the outermost request.
        if (resolving) return lookup(index, offset)
        val owner = state.targetResolver
        val host = state.scrollEngine.host
        var next: PendingScrollTarget? = null
        var destination: Long? = null
        val result: Long?
        resolving = true
        try {
            result = lookup(index, offset)
            while (pending != null && isCurrent(owner, host)) {
                next = checkNotNull(pending)
                pending = null
                destination = if (owner?.needsRemeasure == true) null else lookup(next.index, next.scrollOffset)
            }
        } finally {
            resolving = false
            pending = null
        }
        if (next != null && isCurrent(owner, host)) {
            state.applyScrollRequest(next.index, next.scrollOffset, destination, animate = false)
            if (destination == null) host?.forceRemeasure()
        }
        return result
    }
}

internal class ScrollVelocityTracker {
    var velocityPxPerSec: Float = 0f
        private set

    @JvmField var clockNanos: (() -> Long)? = null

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

internal fun ParchmentState.refreshForInput(): Boolean {
    val resolver = targetResolver
    val input = resolver?.pageInput ?: return true
    val previousMeasure = input.measureCount
    val attached = scrollEngine.host
    val generation = scrollCommandGeneration
    val stale = resolver.needsRemeasure
    val current = targetResolver === resolver && generation == scrollCommandGeneration
    if (stale && current && attached === scrollEngine.host) attached?.forceRemeasure()
    // A reading-position change can invalidate the provider again during the same measurement.
    val measured = !stale || input.measureCount != previousMeasure
    val active = attached != null && scrollEngine.host === attached && scrollEngine.viewportAvailable
    return measured && active && targetResolver === resolver && scrollCommandGeneration == generation
}

// The host may now be ready to measure a shorter end before we report any movement.
// An observer reentering during publication already has a measurement queued.
private fun ParchmentState.resolvePendingTarget(attached: Remeasurement): Boolean {
    val deferred = pendingJumpIndex >= 0 && scrollEngine.awaitingMeasure == null
    if (pendingTarget == null && !deferred) {
        // Only finite lists and grids record a bounded scroll window.
        val queued = scrollEngine.awaitingMeasure != null
        val bounded = scrollEngine.forwardThreshold != Long.MAX_VALUE
        return !bounded || queued || (!scrollEngine.refreshingInput && refreshScrollWindow(attached))
    }
    val generation = scrollCommandGeneration
    attached.forceRemeasure()
    val ready = pendingTarget == null && scrollEngine.host === attached && scrollEngine.viewportAvailable
    return ready && generation == scrollCommandGeneration
}

// Resolve a changed snapshot before clamping movement. Reading the provider
// can run user code, and a layout may itself invalidate the snapshot again.
private fun ParchmentState.refreshScrollWindow(attached: Remeasurement): Boolean {
    val resolver = targetResolver ?: return true
    val generation = scrollCommandGeneration

    fun current(): Boolean =
        targetResolver === resolver &&
            scrollEngine.host === attached &&
            scrollEngine.viewportAvailable &&
            generation == scrollCommandGeneration

    scrollEngine.refreshingInput = true
    try {
        val stale = resolver.needsRemeasure
        if (stale && current()) attached.forceRemeasure()
        // Check ownership on both sides of a second provider callback.
        val refreshed = !stale || (current() && !resolver.needsRemeasure)
        return refreshed && current()
    } finally {
        scrollEngine.refreshingInput = false
    }
}

// The requested edge can be outside the scrolling range. An accepted drag starts
// at the reachable edge, including when a saved jump waits for its first layout.
internal fun SpatialScrollEngine.setJumpOffset(target: Long) {
    val start = target.coerceIn(0L, maximum)
    val movement = postJumpPixels.coerceIn(-start, maximum - start)
    val clipped = movement != postJumpPixels
    if (clipped) postJumpFraction = 0.0
    setOffsetSilently(start + movement)
    val resize = measuringPixels != 0L && measuringPixels == postJumpPixels
    if (resize && (clipped || fraction != postJumpFraction)) pendingMotion?.limit(movement)
}

internal fun interface ScrollConsumptionObserver {
    fun onConsumed(amount: Float)
}

internal fun interface ScrollDeltaObserver {
    fun onScroll(delta: Long)
}

// Bounds updates and anchor compensation are geometry changes, never scroll gestures.
internal fun SpatialScrollEngine.observeScroll(observer: ScrollDeltaObserver): Disposal {
    // Copy on subscription changes so reentrant dispatch can use the current list without allocating.
    observers = observers + observer
    return Disposal { observers = observers - observer }
}

// A previously unknown end can be closer than its estimate. Only the steps that
// may need correction defer their observer delivery until synchronous measurement.
internal class PendingMotion(
    @JvmField var pixels: Long,
    @JvmField var amount: Float,
    private val fractionBefore: Double,
    @JvmField val nanos: Long,
) {
    @JvmField var shifted = false

    fun limit(actual: Long) {
        pixels = actual
        amount = (actual - fractionBefore).toFloat().coerceIn(minOf(0f, amount), maxOf(0f, amount))
    }
}

// Clear the queued layout before an observer starts another movement. A modifier
// can change the child breadth during this measurement. A deferred layout must
// not apply the same drag again.
private fun SpatialScrollEngine.measureInput(attached: Remeasurement?) {
    if (attached == null) return
    awaitingMeasure = null
    val previous = measuringPixels
    measuringPixels = lastConsumedPixels
    try {
        attached.forceRemeasure()
    } finally {
        measuringPixels = previous
    }
}

private inline fun SpatialScrollEngine.publishThenMeasure(
    attached: Remeasurement?,
    publish: () -> Unit,
) {
    awaitingMeasure = attached
    try {
        publish()
    } finally {
        measureInput(awaitingMeasure)
    }
}

private inline fun SpatialScrollEngine.finishMotion(publish: (Long) -> Unit) {
    val pending = pendingMotion ?: return
    pendingMotion = null
    if (pending.amount == 0f || pending.shifted) {
        velocityTracker.clear()
    } else {
        velocityTracker.record(pending.amount, pending.nanos)
    }
    publish(pending.pixels)
}

private inline fun SpatialScrollEngine.measureMotion(
    attached: Remeasurement,
    pixels: Long,
    amount: Float,
    previousFraction: Double,
    publish: (Long) -> Unit,
): Float {
    if (pixels < forwardThreshold && pixels > backwardThreshold) {
        velocityTracker.record(amount)
        publishThenMeasure(attached) { publish(pixels) }
        return amount
    }
    val pending = PendingMotion(pixels, amount, previousFraction, velocityClockNanos?.invoke() ?: System.nanoTime())
    pendingMotion = pending
    try {
        measureInput(attached)
    } finally {
        finishMotion(publish)
    }
    return pending.amount
}

/**
 * 64-bit pixel scroll engine with double-precision subpixel accumulation.
 */
internal class SpatialScrollEngine(
    private val state: ParchmentState? = null,
) : RemeasurementModifier {
    private var measuredPageInput: PageInput? = null
    private var deferredPageInput: PageInput? = null
    private var pageOriginChanged = false

    // Pages can move or change size in the same frame as a gesture. Clamp that step only
    // after resolving the new reading anchor. Publish it once the new layout is visible.
    internal class PageInput(
        private val state: ParchmentState,
    ) {
        private val engine = state.scrollEngine
        private var request = 0f
        private var pageStep = false
        private var consumed = 0f
        private var generation = 0
        private var host: Remeasurement? = null
        var pixels = 0L
            private set
        private var deferredPixels = 0L
        private var deferredFraction = 0.0
        var skippedKeys = 0
            private set
        var measureCount = 0
            private set

        fun measure(
            attached: Remeasurement?,
            delta: Float,
            byPage: Boolean,
        ): Float {
            if (attached == null || host != null || state.targetResolver?.viewportExtent == 0) return 0f
            host = attached
            request = delta
            pageStep = byPage
            consumed = 0f
            pixels = 0L
            generation = state.scrollCommandGeneration
            try {
                if (staysWithinPixel(delta) && state.targetResolver?.needsRemeasure == false) {
                    applyWithoutLayout()
                } else if (host === engine.host && generation == state.scrollCommandGeneration) {
                    attached.forceRemeasure()
                    // Pixel input can use the last layout. A page key requires a measured viewport.
                    if (request != 0f && engine.viewportAvailable && state.targetResolver?.needsRemeasure == false) {
                        applyWithoutLayout()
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
            if (pageStep || state.pendingTarget != null) return false
            val movement = engine.fraction + delta
            val blocked = if (movement > 0.0) engine.offset == engine.maximum else engine.offset == 0L
            return blocked || movement.roundToLong() == 0L
        }

        fun apply(): Long {
            measureCount++
            if (engine.deferredPageInput === this) {
                engine.deferredPageInput = null
                if (engine.pageOriginChanged) {
                    restoreDeferredMovement()
                }
            }
            return applyMovement()
        }

        private fun applyMovement(): Long {
            val resolver = state.targetResolver
            val owner = host != null && host === engine.host && resolver?.pageInput === this
            val ready = request != 0f && state.pendingTarget == null
            if (!owner || generation != state.scrollCommandGeneration || !ready) return 0L
            // A layout modifier can resize a page during this very measurement.
            val delta = if (pageStep) resolver.viewportExtent.toFloat().withSign(request) else request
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
            return pixels
        }

        // The caller and observers receive this movement now. The reading anchor still
        // describes the last layout, so only a change of origin needs compensation.
        private fun applyWithoutLayout() {
            if (pageStep) {
                skippedKeys++
                return
            }
            val movement = applyMovement()
            if (consumed == 0f) return
            if (state.pendingJumpIndex >= 0) {
                // Reapplying the jump replaces the old page anchor. Keep the movement with the jump only.
                engine.postJumpPixels += movement
                engine.postJumpFraction = engine.fraction
            } else {
                val continuing = engine.deferredPageInput === this
                deferredPixels = if (continuing) deferredPixels + movement else movement
                deferredFraction = engine.fraction
                engine.deferredPageInput = this
                engine.pageOriginChanged = false
            }
        }

        // A request can be rejected before it moves anything. An accepted jump
        // replaces movement that is still waiting for its first layout.
        fun discardDeferredMovement() {
            if (engine.deferredPageInput === this) engine.deferredPageInput = null
        }

        private fun restoreDeferredMovement() {
            val start = engine.offset
            val shift = deferredPixels.coerceIn(-start, engine.maximum - start)
            val next = start + shift
            val remainder = if (shift == deferredPixels) deferredFraction else 0.0
            engine.offset = next
            engine.fraction = remainder.coerceIn(-next.toDouble(), (engine.maximum - next).toDouble())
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

    @JvmField internal var measuringPixels = 0L

    @JvmField internal var refreshingInput = false

    @JvmField internal var forwardWindowThreshold: Long = 1L

    @JvmField internal var forwardThreshold: Long = Long.MAX_VALUE

    @JvmField internal var backwardThreshold: Long = Long.MIN_VALUE

    @JvmField internal var postJumpPixels = 0L

    @JvmField internal var postJumpFraction = 0.0

    @JvmField internal var pendingMotion: PendingMotion? = null

    @JvmField internal var awaitingMeasure: Remeasurement? = null

    var lastConsumedPixels: Long = 0L
        get() = measuredPageInput?.pixels ?: pendingMotion?.pixels ?: field
        private set(pixels) {
            field = pixels
            if (pixels == 0L) return
            lastScrolledForward = pixels > 0L
            lastScrolledBackward = pixels < 0L
            val list = observers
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
        if (host !== remeasurement) deferredPageInput = null
        host = remeasurement
    }

    fun detachHost() {
        host = null
        deferredPageInput = null
        awaitingMeasure = null
        forwardWindowThreshold = 1L
        forwardThreshold = Long.MAX_VALUE
        backwardThreshold = Long.MIN_VALUE
        velocityTracker.clear()
        motionFrameCache?.clear()
    }

    val canScrollForward: Boolean
        get() = viewportAvailable && host != null && (offset < maximum || fraction < 0.0)

    val canScrollBackward: Boolean
        get() = viewportAvailable && host != null && (offset > 0L || fraction > 0.0)

    @JvmField internal var observers: List<ScrollDeltaObserver> = emptyList()

    // Nested dispatch can skip this child or deliver only a fraction of a step.
    // Report input after synchronous measurement, excluding any anchor changes.
    @JvmField internal var consumptionObserver: ScrollConsumptionObserver? = null

    fun consume(delta: Float): Float = consume(delta, byPage = false).also { consumptionObserver?.onConsumed(it) }

    fun consume(
        delta: Float,
        byPage: Boolean,
    ): Float {
        val attached = if (viewportAvailable && delta.isFinite()) host else null
        val input = if (delta == 0f) null else state?.targetResolver?.pageInput
        if (attached == null || input != null || state?.resolvePendingTarget(attached) == false) {
            return input?.measure(attached, delta, byPage) ?: 0f
        }
        // A layout callback can enter another scroll before this one returns.
        measureInput(awaitingMeasure)
        finishMotion { lastConsumedPixels = it }
        return resolveMovement(delta) { nextOffset, actualPixels, remainder, consumedPx ->
            if (consumedPx != 0f) state?.discardRestore()
            val previousFraction = fraction
            fraction = remainder
            if (state != null && state.pendingJumpIndex >= 0) {
                postJumpPixels += actualPixels
                postJumpFraction = remainder
            }
            if (actualPixels == 0L) {
                lastConsumedPixels = 0L
                if (consumedPx == 0f) velocityTracker.clear() else velocityTracker.record(consumedPx)
                consumedPx
            } else {
                offset = nextOffset
                measureMotion(attached, actualPixels, consumedPx, previousFraction) { lastConsumedPixels = it }
            }
        }
    }

    fun updateBounds(nextMaximum: Long) {
        val clampedMax = nextMaximum.coerceAtLeast(0L)
        maximum = clampedMax
        if (clampedMax == 0L) deferredPageInput = null
        if (offset > clampedMax || (offset == clampedMax && fraction > 0.0)) {
            offset = clampedMax
            fraction = 0.0
        }
    }

    fun jumpTo(target: Long) {
        measuredPageInput = null
        deferredPageInput = null
        measureInput(awaitingMeasure)
        finishMotion { lastConsumedPixels = it }
        val clamped = target.coerceIn(0L, maximum)
        val delta = clamped - offset
        offset = clamped
        fraction = 0.0
        velocityTracker.clear()
        publishThenMeasure(host) { lastConsumedPixels = delta }
    }

    // Keep the same visible anchor when preceding rows or their estimates change.
    // Keep the fractional gesture unless the corrected start cuts the movement short.
    fun rebaseScroll(
        shift: Long,
        nextMaximum: Long,
    ) {
        val desired = offset + shift
        if (desired < 0L || (desired == 0L && fraction < 0.0)) {
            pendingMotion?.limit((lastConsumedPixels - desired).coerceAtMost(0L))
            fraction = 0.0
        }
        offset = desired.coerceAtLeast(0L)
        updateBounds(nextMaximum)
        pendingMotion?.shifted = true
        velocityTracker.clear()
    }

    fun setOffsetSilently(target: Long) {
        val next = target.coerceIn(0L, maximum)
        // Replaying the same live edge in lookahead is not a movement or a new gesture.
        if (offset != next || state?.predictingPosition != true) {
            pendingMotion?.shifted = true
            velocityTracker.clear()
        }
        if (deferredPageInput != null) pageOriginChanged = true
        offset = next
        fraction = postJumpFraction.coerceIn(-offset.toDouble(), (maximum - offset).toDouble())
    }

    fun notifyZOrderChanged() {
        zOrderRevision++
    }

    fun restoreSavedOffset(savedOffset: Long) {
        val restored = savedOffset.coerceAtLeast(0L)
        maximum = maxOf(maximum, restored)
        offset = restored
        fraction = 0.0
        if (state?.predictingPosition != true) velocityTracker.clear()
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
