// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import android.view.ViewConfiguration
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.ensureActive
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMagneticSnapPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.CriticalSpringDriver
import mobi.parchment.compose.lazy.internal.core.IndexedExtentSource
import mobi.parchment.compose.lazy.internal.core.ScrollConsumptionObserver
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.core.ViewportItemMetrics
import mobi.parchment.engine.ScrollPhysicsEngine
import mobi.parchment.widget.adapterview.SnapAlignment
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.nextDown
import kotlin.math.nextUp
import kotlin.math.roundToLong

internal const val SNAP_CENTER_FRACTION: Double = 0.5
internal const val SNAP_SETTLE_EPSILON_PX: Double = 0.5

private const val STALL_CONSUMPTION_RATIO = 0.5f
private const val STALL_MIN_INCREMENT_PX = 0.5f
private const val MAX_CIRCULAR_SEARCH_STEPS = 10_000
private const val BOUNDARY_TOLERANCE_PX = 1.5f
private const val MAX_SNAP_STEPS_PER_FRAME = 16

internal class SnapFlingConfig(
    @JvmField val alignment: SnapAlignment = SnapAlignment(SNAP_CENTER_FRACTION, SNAP_CENTER_FRACTION),
    @JvmField val maxCellsPerFling: Int = 0,
    @JvmField val densityDpi: Float = CriticalSpringDriver.DEFAULT_SNAP_DENSITY_DPI,
    @JvmField val magneticPolicy: ParchmentMagneticSnapPolicy? = null,
    @JvmField val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    @JvmField val explicitCircular: Boolean? = null,
) {
    init {
        require(maxCellsPerFling >= 0) { "maxCellsPerFling must be nonnegative." }
    }
}

internal class SnapDeltaOptions(
    @JvmField val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    @JvmField val isCircular: Boolean = false,
    @JvmField val targetResolver: ScrollTargetResolver? = null,
    @JvmField val currentScrollOffset: Long = 0L,
    @JvmField val lastIndex: Int = Int.MAX_VALUE,
) {
    // Finite list alignments are ordered. A hidden key clamped to a provisional
    // end cannot beat a measured neighbor on either side of the projection.
    fun bracketsProjection(outside: Boolean): Boolean = !outside && !isCircular && targetResolver is IndexedExtentSource
}

internal val DEFAULT_SNAP_DELTA_OPTIONS: SnapDeltaOptions = SnapDeltaOptions()

private val ParchmentState.itemSpacingPx: Int
    get() = (targetResolver as? IndexedExtentSource)?.itemSpacingPx ?: 0

internal class SnapAxisMetrics(
    @JvmField val info: ParchmentLayoutInfo,
    @JvmField val alignment: SnapAlignment,
    @JvmField val viewportMain: Int,
    @JvmField val paddedExtent: Int,
    @JvmField val mirrored: Boolean,
) {
    @JvmField var minVisibleDelta: Double = Double.POSITIVE_INFINITY

    @JvmField var maxVisibleDelta: Double = Double.NEGATIVE_INFINITY

    fun startFromPadding(item: ParchmentItemInfo): Double {
        val physicalStart = if (info.orientation == Orientation.Vertical) item.offset.y else item.offset.x
        val logicalMain = if (mirrored) viewportMain - physicalStart - itemMainExtent(item) else physicalStart
        return logicalMain.toDouble() - info.beforeContentPadding
    }

    fun deltaToAlign(item: ParchmentItemInfo): Double {
        val alignedEdge = CriticalSpringDriver.alignedStart(alignment, paddedExtent, itemMainExtent(item).toLong())
        return startFromPadding(item) - alignedEdge
    }

    // The gap is known even before measuring the next item. At END the first
    // pixel after the gap is the earliest a nonempty neighbor can align.
    fun earliestNextDelta(
        last: ParchmentItemInfo,
        spacing: Int,
    ): Double = startFromPadding(last) + itemMainExtent(last) + spacing + edgeFromPadding(1)

    fun edgeFromPadding(extent: Int): Int =
        (-CriticalSpringDriver.alignedStart(alignment, paddedExtent, extent.toLong()))
            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
            .toInt()

    fun itemMainExtent(item: ParchmentItemInfo): Int {
        val vertical = info.orientation == Orientation.Vertical
        return if (vertical) item.size.height else item.size.width
    }

    fun scanVisibleAnchor(
        visible: List<ParchmentItemInfo>,
        projectedDelta: Double,
        maxCellsPerFling: Int,
    ): SnapAnchorCandidate {
        var nearest = SnapAnchorCandidate(visible[0].index, Double.POSITIVE_INFINITY, itemMainExtent(visible[0]))
        var nearestDistance = Double.POSITIVE_INFINITY
        var floor: SnapAnchorCandidate? = null
        var ceil: SnapAnchorCandidate? = null
        var minDelta = Double.POSITIVE_INFINITY
        var maxDelta = Double.NEGATIVE_INFINITY
        for (item in visible) {
            val deltaToAlign = deltaToAlign(item)
            val extent = itemMainExtent(item)
            if (deltaToAlign < minDelta) minDelta = deltaToAlign
            if (deltaToAlign > maxDelta) maxDelta = deltaToAlign
            val distance = abs(deltaToAlign)
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearest = SnapAnchorCandidate(item.index, deltaToAlign, extent)
            }
            if (deltaToAlign <= SNAP_SETTLE_EPSILON_PX && (floor == null || deltaToAlign > floor.delta)) {
                floor = SnapAnchorCandidate(item.index, deltaToAlign, extent)
            }
            if (deltaToAlign >= -SNAP_SETTLE_EPSILON_PX && (ceil == null || deltaToAlign < ceil.delta)) {
                ceil = SnapAnchorCandidate(item.index, deltaToAlign, extent)
            }
        }
        minVisibleDelta = minDelta
        maxVisibleDelta = maxDelta
        return selectAnchor(nearest, floor, ceil, projectedDelta, maxCellsPerFling)
    }

    private fun selectAnchor(
        nearest: SnapAnchorCandidate,
        floor: SnapAnchorCandidate?,
        ceil: SnapAnchorCandidate?,
        projectedDelta: Double,
        maxCellsPerFling: Int,
    ): SnapAnchorCandidate =
        when {
            maxCellsPerFling <= 0 || projectedDelta == 0.0 -> nearest
            projectedDelta > 0.0 -> floor ?: nearest
            else -> ceil ?: nearest
        }

    fun bestVisibleCandidate(
        visible: List<ParchmentItemInfo>,
        anchor: SnapAnchorCandidate,
        projectedDelta: Double,
        maxCellsPerFling: Int,
        isCircular: Boolean,
    ): Double {
        var bestDelta = anchor.delta
        var bestScore = Double.POSITIVE_INFINITY
        val total = info.totalItemsCount
        for (item in visible) {
            val rawStep = abs(item.index - anchor.index)
            val step = if (isCircular && total > 0) minOf(rawStep, abs(total - rawStep)) else rawStep
            if (maxCellsPerFling > 0 && step > maxCellsPerFling) continue
            val deltaToAlign = deltaToAlign(item)
            val score = abs(deltaToAlign - projectedDelta)
            if (score < bestScore) {
                bestScore = score
                bestDelta = deltaToAlign
            }
        }
        return bestDelta
    }
}

internal class SnapAnchorCandidate(
    @JvmField val index: Int,
    @JvmField val delta: Double,
    @JvmField val extent: Int,
)

private class SnapTarget(
    val delta: Double,
    private val index: Int = -1,
) {
    fun isAligned(
        estimate: EstimatedSnap?,
        captured: Boolean,
    ): Boolean = captured && estimate != null && delta == 0.0

    fun reversesProbe(
        probing: Boolean,
        coasted: Double,
    ): Boolean = probing && coasted * delta < 0.0

    fun estimate(
        state: ParchmentState,
        config: SnapFlingConfig,
        coasted: Double,
        circular: Boolean,
    ): EstimatedSnap? {
        val resolver = state.targetResolver
        val snapshot = if (!circular && resolver is IndexedExtentSource) resolver.activeSnapshot else null
        if (snapshot == null) return null
        val selected = if (index >= 0) index else visibleTarget(state, config, coasted)
        return if (selected in 0 until snapshot.itemCount) {
            // The visible key can already be aligned in whole pixels while a
            // preceding coast leaves part of a pixel before the physical edge.
            val travel = if (delta == 0.0) -state.scrollEngine.fraction else delta
            EstimatedSnap(selected, snapshot.idAt(selected), config, travel, coasted)
        } else {
            null
        }
    }

    // A visible cell can need more travel than the provisional trailing bound.
    // A preceding coast can also leave fractional travel to reconcile.
    private fun visibleTarget(
        state: ParchmentState,
        config: SnapFlingConfig,
        coasted: Double,
    ): Int {
        val info = state.layoutInfo
        if (coasted == 0.0 && delta <= state.scrollEngine.maximum - state.scrollOffsetPixels) return -1
        val metrics = snapMetrics(info, config.alignment, config.layoutDirection)
        return info.visibleItemsInfo.firstOrNull { metrics.deltaToAlign(it) == delta }?.index ?: -1
    }
}

private class OffscreenSnapResolver(
    private val metrics: SnapAxisMetrics,
    private val anchor: SnapAnchorCandidate,
    private val options: SnapDeltaOptions,
) {
    private val resolver: ScrollTargetResolver? = options.targetResolver
    private val totalCount: Int = resolver?.itemCount?.takeIf { it > 0 } ?: metrics.info.totalItemsCount
    private val circular: Boolean = options.isCircular && totalCount > 1
    private val period: Long = if (circular) resolver?.circularPeriod ?: 0L else 0L

    fun resolveBestDelta(
        projectedDelta: Double,
        maxCellsPerFling: Int,
    ): SnapTarget? {
        if (resolver == null || totalCount <= 0) return null
        val (lowStep, highStep) = resolveStepBounds(projectedDelta, maxCellsPerFling)
        return searchClosestStep(lowStep, highStep, projectedDelta)
    }

    private fun resolveStepBounds(
        projectedDelta: Double,
        maxCellsPerFling: Int,
    ): Pair<Int, Int> {
        val forward = projectedDelta >= anchor.delta
        val available =
            when {
                circular -> circularAvailableSteps(projectedDelta, maxCellsPerFling)
                forward -> (totalCount - 1 - anchor.index).coerceAtLeast(0)
                else -> anchor.index.coerceAtLeast(0)
            }
        val limit = if (maxCellsPerFling > 0) minOf(maxCellsPerFling, available) else available
        return if (forward) 0 to limit else -limit to 0
    }

    private fun circularAvailableSteps(
        projectedDelta: Double,
        maxCellsPerFling: Int,
    ): Int {
        val halfCount = totalCount / 2
        if (maxCellsPerFling > 0 || period <= 0L) return halfCount
        val avgStep = (period.toDouble() / totalCount.toDouble()).coerceAtLeast(1.0)
        val span = maxOf(abs(projectedDelta), abs(projectedDelta - anchor.delta))
        val projectedSteps =
            ceil(span / avgStep)
                .coerceAtMost(MAX_CIRCULAR_SEARCH_STEPS.toDouble())
                .toInt() + 1
        return maxOf(halfCount, projectedSteps)
    }

    private fun searchClosestStep(
        lowStep: Int,
        highStep: Int,
        projectedDelta: Double,
    ): SnapTarget? {
        var lo = lowStep
        var hi = highStep
        while (lo < hi) {
            val mid = lo + (hi - lo) / 2
            val midDelta = evaluateStepDelta(mid)
            if (midDelta == null) {
                lo = hi
                break
            }
            if (midDelta < projectedDelta) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        val atLo = evaluateStepDelta(lo)
        val atPrev = if (lo > lowStep) evaluateStepDelta(lo - 1) else null
        val previous = atPrev != null && (atLo == null || abs(atPrev - projectedDelta) < abs(atLo - projectedDelta))
        val delta = (if (previous) atPrev else atLo) ?: return null
        val step = if (previous) lo - 1 else lo
        return SnapTarget(delta, if (circular) -1 else anchor.index + step)
    }

    private fun edgeFromPaddingFor(targetIndex: Int): Int {
        val targetExtent = (resolver as? IndexedExtentSource)?.estimatedItemExtent(targetIndex) ?: anchor.extent
        return metrics.edgeFromPadding(targetExtent)
    }

    private fun evaluateStepDelta(step: Int): Double? =
        when {
            step == 0 -> anchor.delta
            circular && period > 0L && step % totalCount == 0 ->
                anchor.delta + (step / totalCount).toDouble() * period.toDouble()
            else -> evaluateNonZeroStepDelta(step)
        }

    private fun evaluateNonZeroStepDelta(step: Int): Double? {
        val targetIndex =
            if (circular) {
                Math.floorMod(anchor.index + step, totalCount)
            } else {
                (anchor.index + step).coerceIn(0, totalCount - 1)
            }
        val visibleItem = if (circular) null else metrics.info.findVisibleItem(targetIndex)
        val rawDelta =
            if (visibleItem != null) {
                metrics.deltaToAlign(visibleItem)
            } else {
                resolver
                    ?.scrollOffsetForItem(targetIndex, edgeFromPaddingFor(targetIndex))
                    ?.let { (it - options.currentScrollOffset).toDouble() }
            }
        return rawDelta?.let { unwrapCircularDelta(it, step) }
    }

    private fun unwrapCircularDelta(
        rawDelta: Double,
        step: Int,
    ): Double {
        if (period <= 0L || step == 0) return rawDelta
        val periodD = period.toDouble()
        val fullCycles = (abs(step) - 1) / totalCount
        return if (step > 0) {
            var unwrapped = if (rawDelta <= anchor.delta) rawDelta + periodD else rawDelta
            if (unwrapped > anchor.delta + periodD) unwrapped -= periodD
            unwrapped + fullCycles.toDouble() * periodD
        } else {
            var unwrapped = if (rawDelta >= anchor.delta) rawDelta - periodD else rawDelta
            if (unwrapped < anchor.delta - periodD) unwrapped += periodD
            unwrapped - fullCycles.toDouble() * periodD
        }
    }
}

// Before an item enters the measured window its estimated position can be arbitrarily
// far past the reading line. Advance only to where the smallest possible next cell
// would align. This also protects a nested parent from receiving a reverse correction.
private class EstimatedSnap(
    private val index: Int,
    private val key: Long,
    private val config: SnapFlingConfig,
    private val initialDelta: Double,
    val coasted: Double,
) : ScrollConsumptionObserver {
    private var measured = false
    private var intercepted = 0.0

    override fun onConsumed(amount: Float) {
        intercepted -= amount
    }

    // ScrollScope includes all ancestors. Count their part as spent even when
    // the child is remeasured, rebased, or never receives the step.
    fun dispatch(
        state: ParchmentState,
        scope: ScrollScope,
        request: Float,
    ): Float {
        val engine = state.scrollEngine
        val previous = engine.consumptionObserver
        engine.consumptionObserver = this
        try {
            return scope.scrollBy(request).also { intercepted += it }
        } finally {
            engine.consumptionObserver = previous
        }
    }

    fun step(
        state: ParchmentState,
        requested: Double,
    ): Double {
        val info = state.layoutInfo
        return when {
            requested * initialDelta <= 0.0 || info.visibleItemsInfo.isEmpty() -> 0.0
            measured -> requested
            else -> limitToWindow(info, requested, state.itemSpacingPx)
        }
    }

    private fun limitToWindow(
        info: ParchmentLayoutInfo,
        requested: Double,
        spacing: Int,
    ): Double {
        val metrics = snapMetrics(info, config.alignment, config.layoutDirection)
        return if (initialDelta > 0.0) {
            val safe = metrics.earliestNextDelta(info.visibleItemsInfo.last(), spacing)
            minOf(requested, safe.coerceAtLeast(1.0))
        } else {
            val first = info.visibleItemsInfo.first()
            val safe = metrics.startFromPadding(first) - spacing - 1 + metrics.edgeFromPadding(1)
            maxOf(requested, safe.coerceAtMost(-1.0))
        }
    }

    private fun measuredDelta(state: ParchmentState): Double? {
        val info = state.layoutInfo
        val items = info.visibleItemsInfo
        for (i in items.indices) {
            if (items[i].key == key) {
                measured = true
                return snapMetrics(info, config.alignment, config.layoutDirection).deltaToAlign(items[i])
            }
        }
        return null
    }

    // An edit can replace the key at the old ordinal. Never use that replacement
    // to correct the spring. Stop once the selected key is behind us.
    fun remaining(
        state: ParchmentState,
        delivered: Double,
        projection: Double,
    ): Double {
        val exact = measuredDelta(state) ?: return estimatedDelta(state, delivered)
        val engine = state.scrollEngine
        val atEnd = if (initialDelta > 0.0) engine.offset == engine.maximum else engine.offset == 0L
        val coast = projection - coasted - delivered
        return if (atEnd && exact == 0.0 && initialDelta * coast > 0.0) {
            edgeRequest(-engine.fraction - intercepted)
        } else {
            finalRequest(exact, coasted + delivered, engine.fraction)
        }
    }

    // At the physical limit an inward Float rounding leaves the child able
    // to scroll by a tiny fraction, hiding the impact from its parent.
    private fun edgeRequest(distance: Double): Double {
        val step = distance.toFloat()
        return when {
            abs(step) >= abs(distance) -> step
            distance > 0.0 -> step.nextUp()
            else -> step.nextDown()
        }.toDouble()
    }

    // Keep the release fraction across substeps. A Float request can round to
    // the wrong side of an exact half pixel, so choose the adjacent value then.
    private fun finalRequest(
        pixels: Double,
        delivered: Double,
        fraction: Double,
    ): Double {
        val carried = fraction + intercepted
        val step = (pixels - (carried - delivered).roundToLong() - delivered).toFloat()
        val actual = (carried + step).roundToLong()
        return when {
            actual < pixels -> step.nextUp()
            actual > pixels -> step.nextDown()
            else -> step
        }.toDouble()
    }

    private fun estimatedDelta(
        state: ParchmentState,
        delivered: Double,
    ): Double {
        val resolver = state.targetResolver ?: return 0.0
        val snapshot = resolver.activeSnapshot
        val same = snapshot != null && index < snapshot.itemCount && snapshot.idAt(index) == key
        val extent = if (same && resolver is IndexedExtentSource) resolver.estimatedItemExtent(index) else null
        return if (extent != null) {
            val metrics = snapMetrics(state.layoutInfo, config.alignment, config.layoutDirection)
            val destination = resolver.scrollOffsetForItem(index, metrics.edgeFromPadding(extent))
            val delta = destination?.let { (it - state.scrollOffsetPixels).toDouble() } ?: 0.0
            if (intercepted == 0.0) delta else finalRequest(delta, coasted + delivered, state.scrollEngine.fraction)
        } else {
            // A delayed frame can arrive between a reorder and the first sight
            // of the new position. Spend only the original, still unused motion.
            if (measured || snapshot == null) 0.0 else initialDelta - delivered
        }
    }

    fun retarget(
        state: ParchmentState,
        physics: ScrollPhysicsEngine,
        delivered: Double,
        frame: Long,
    ) {
        val remaining = measuredDelta(state) ?: return
        // Measured offsets include the whole pixels already delivered. Retain the
        // fractional carry, including when an edit reset it mid-flight.
        val traveled = coasted + delivered - intercepted
        val corrected = remaining - (state.scrollEngine.fraction - traveled).roundToLong() - coasted
        if (corrected != physics.targetOffset()) {
            val distance = corrected - delivered
            val target = if (initialDelta * distance > 0.0) corrected else delivered
            val speed = physics.currentVelocity().takeIf { it * distance > 0 } ?: 0.0
            val omega = ScrollPhysicsEngine.chooseSnapOmega(distance, speed, config.densityDpi)
            // Even a subpixel correction can inherit a fast coast. Bound the
            // initial speed so the critical spring cannot cross the target.
            val maximumSpeed = abs(target - delivered) * omega
            physics.startCriticalSpring(delivered, target, speed.coerceIn(-maximumSpeed, maximumSpeed), omega, frame)
        }
    }
}

// A clipped estimate is provisional until the last item is measured. Keep the
// release paging limit while checking the remaining spline against each new window.
private class SnapSelection(
    private val state: ParchmentState,
    private val config: SnapFlingConfig,
    private val circular: Boolean,
) {
    private var lastIndex = Int.MAX_VALUE
    private var probesLeft = MAX_SNAP_STEPS_PER_FRAME

    fun select(projection: Double): SnapTarget {
        val previous = state.scrollOffsetPixels
        val candidate = resolve(projection)
        if (previous == state.scrollOffsetPixels) return candidate
        // A missing sum can rebase a finite list halfway through a target search.
        // Refresh its viewport and compare all candidates in the same coordinates.
        state.scrollEngine.host?.forceRemeasure()
        return resolve(projection)
    }

    private fun resolve(projection: Double): SnapTarget {
        val resolver = state.targetResolver
        val options = SnapDeltaOptions(config.layoutDirection, circular, resolver, state.scrollOffsetPixels, lastIndex)
        return resolveSnapTarget(state.layoutInfo, config.alignment, projection, config.maxCellsPerFling, options)
    }

    fun approach(
        info: ParchmentLayoutInfo,
        delta: Double,
    ): Double {
        val last = info.visibleItemsInfo.lastOrNull()
        val canAdvance = delta > 0.0 && probesLeft-- > 0
        if (!canAdvance || last == null || last.index == info.totalItemsCount - 1) return 0.0
        val metrics = snapMetrics(info, config.alignment, config.layoutDirection)
        val limit = config.maxCellsPerFling
        if (limit > 0 && lastIndex == Int.MAX_VALUE) {
            val anchor = metrics.scanVisibleAnchor(info.visibleItemsInfo, delta, limit)
            lastIndex = anchor.index + minOf(limit, info.totalItemsCount - 1 - anchor.index)
        }
        // A provisional end can move as soon as the next row enters the window.
        // Probe past a known gap in one step so it cannot exhaust the retry budget.
        val spacing = state.itemSpacingPx
        val step = if (spacing > 0) metrics.earliestNextDelta(last, spacing) else metrics.deltaToAlign(last)
        return minOf(delta, step.coerceAtLeast(1.0))
    }
}

/** One physics trajectory shared by list, pager, carousel and tap-to-focus snaps. */
internal class SnapFlight(
    private val state: ParchmentState,
    private val scope: ScrollScope,
    private val densityDpi: Float,
    private val circular: Boolean,
    private val initialVelocity: Float,
) {
    private val physics = ScrollPhysicsEngine()
    private val projection = projectCoastDistance(physics, initialVelocity, densityDpi)
    private var delivered = 0.0
    private var frame = CriticalSpringDriver.NO_FRAME_NANOS
    private var velocity = initialVelocity
    private var stalled = false
    private var estimate: EstimatedSnap? = null
    private val finiteList = !circular && state.targetResolver is IndexedExtentSource

    val remainingDelta: Double
        get() = if (!finiteList && finishedSpline) 0.0 else projection - delivered

    private val finishedSpline: Boolean
        get() = frame != CriticalSpringDriver.NO_FRAME_NANOS && physics.isFinished

    suspend fun fling(
        info: ParchmentLayoutInfo,
        config: SnapFlingConfig,
    ): Float {
        val viewport = ViewportItemMetrics.viewportMainExtent(info)
        val policy = config.magneticPolicy
        val unlimited = config.maxCellsPerFling == 0 && viewport > 0
        if (unlimited && abs(projection) > viewport) {
            val escaped = policy != null && abs(initialVelocity) > policy.escapeVelocityPxPerSec
            val threshold = if (escaped) 0.0 else viewport.toDouble()
            // Subpixel capture cannot justify splitting a free coast to look for a new alignment.
            val reserve = if (policy == null || policy.captureRadiusPx >= SNAP_SETTLE_EPSILON_PX) threshold else 0.0
            val impact = coastSpline(threshold, reserve)
            val latest = state.layoutInfo
            val finished = stalled || escaped || latest.visibleItemsInfo.isEmpty()
            if (finished || latest === info) {
                return if (finished || remainingDelta == 0.0) impact else coastSpline()
            }
        }

        return settleAfterCoast(config)
    }

    private suspend fun settleAfterCoast(config: SnapFlingConfig): Float {
        val selection = SnapSelection(state, config, circular)
        var snap = selection.select(remainingDelta)
        val captured = config.magneticPolicy?.shouldCapture(snap.delta - remainingDelta, initialVelocity) != false
        val probe = finiteList && captured
        while (probe && exceedsBoundary(snap.delta, remainingDelta)) {
            val before = state.layoutInfo
            val step = selection.approach(before, snap.delta)
            if (step == 0.0) break
            // Recheck after each frame so a newly exposed row can move the limit
            // before the next frame. Only split a step that would cross it.
            val impact = coastSpline(abs(remainingDelta), abs(remainingDelta) - step)
            val blocked = state.blocked(initialVelocity)
            if (blocked || stalled || before === state.layoutInfo) {
                return if (blocked) impactVelocity(initialVelocity, delivered, projection) else impact
            }
            coroutineContext.ensureActive()
            snap = selection.select(remainingDelta)
        }
        estimate = snap.estimate(state, config, delivered, circular)
        val aligned = snap.isAligned(estimate, captured)
        return if (snap.reversesProbe(probe, delivered)) {
            // A parent can share the probe, leaving the nearest row behind the
            // child. Finish the coast without pulling either of them back.
            if (delivered * remainingDelta > 0.0) coastSpline() else 0f
        } else if (aligned && exceedsBoundary(-state.scrollEngine.fraction, remainingDelta)) {
            // The estimate already owns the coast. Request only its final
            // fraction and hand off velocity only if the child reaches the edge.
            delivered = 0.0
            finishSnap(0f)
        } else {
            settleToTarget(snap.delta, config.magneticPolicy)
        }
    }

    suspend fun settleToTarget(
        delta: Double,
        policy: ParchmentMagneticSnapPolicy? = null,
    ): Float {
        val coast = remainingDelta
        val captured =
            policy == null ||
                (
                    policy.shouldCapture(delta - coast, velocity) &&
                        policy.evaluateTarget(coast, delta, velocity) == delta
                )
        return when {
            !captured && abs(coast) >= SNAP_SETTLE_EPSILON_PX -> coastSpline()
            !captured || abs(delta) < SNAP_SETTLE_EPSILON_PX -> if (state.blocked(velocity)) velocity else 0f
            exceedsBoundary(delta, coast) -> coastSpline()
            coroutineContext[MotionDurationScale]?.scaleFactor == 0f || (finiteList && finishedSpline) -> {
                delivered = 0.0
                if (estimate == null) jump(delta) else finishSnap(0f)
            }
            else -> finishSnap(animate(springDelta = delta, springTarget = estimate))
        }
    }

    private fun exceedsBoundary(
        delta: Double,
        coast: Double,
    ): Boolean {
        if (circular || state.scrollEngine.host == null || abs(coast) <= abs(delta)) return false
        val offset = state.scrollOffsetPixels
        return when {
            initialVelocity > 0f -> delta >= (state.scrollEngine.maximum - offset).toDouble()
            initialVelocity < 0f -> delta <= -offset.toDouble()
            else -> false
        }
    }

    // A jump or delayed frame may span several measured windows. Stop if the
    // scope did not advance the child (for example a nested parent took the step).
    private suspend fun finishSnap(impact: Float): Float {
        val target = estimate ?: return impact
        if (frame == CriticalSpringDriver.NO_FRAME_NANOS) delivered = 0.0
        var steps = 0
        while (!stalled && !state.blocked(initialVelocity) && steps++ < MAX_SNAP_STEPS_PER_FRAME) {
            coroutineContext.ensureActive()
            val correction = target.remaining(state, delivered, projection)
            val request = target.step(state, correction).toFloat()
            if (request == 0f) break
            val before = state.layoutInfo
            val consumed = target.dispatch(state, scope, request)
            check(consumed.isFinite())
            delivered += consumed
            stalled = before === state.layoutInfo || state.isStalled(request, consumed)
        }
        // A previously unknown limit can coincide exactly with the corrected
        // target. Compute transfer from the whole flight, never the last substep.
        return if (state.blocked(initialVelocity)) {
            impactVelocity(initialVelocity, target.coasted + delivered, projection)
        } else {
            0f
        }
    }

    private fun jump(delta: Double): Float {
        val requested = delta.toFloat()
        val consumed = scope.scrollBy(requested)
        check(consumed.isFinite())
        stalled = state.isStalled(requested, consumed)
        delivered += delta
        velocity = if (stalled) impactVelocity(initialVelocity, consumed.toDouble(), delta) else 0f
        return velocity
    }

    private suspend fun coastSpline(
        stopAt: Double = 0.0,
        reserve: Double = stopAt,
    ): Float {
        coroutineContext.ensureActive()
        val immediate = coroutineContext[MotionDurationScale]?.scaleFactor == 0f || (finiteList && finishedSpline)
        return when {
            !immediate -> animate(stopAt = stopAt, reserve = reserve)
            !finiteList || (reserve == 0.0 && delivered == 0.0) -> jump(remainingDelta)
            else -> {
                val request = limitCoast(remainingDelta, remainingDelta, reserve).toFloat()
                val consumed = scope.scrollBy(request)
                delivered += consumed
                stalled = state.isStalled(request, consumed) || state.blocked(initialVelocity)
                velocity = impactVelocity(initialVelocity, delivered, projection)
                if (stalled) velocity else 0f
            }
        }
    }

    private suspend fun animate(
        springDelta: Double? = null,
        springTarget: EstimatedSnap? = null,
        stopAt: Double = 0.0,
        reserve: Double = 0.0,
    ): Float {
        var starting = springDelta != null || frame == CriticalSpringDriver.NO_FRAME_NANOS
        do {
            val now = withFrameNanos { it }
            if (starting) {
                start(now, springDelta)
                starting = false
            }
            frame = now
            val previous = physics.currentVelocity()
            physics.step(now)
            advance(springTarget, coastReserve(projection - physics.currentOffset(), stopAt, reserve))
            val current = physics.currentVelocity()
            velocity =
                when {
                    !stalled || current != 0.0 -> current.toFloat()
                    springDelta == null -> impactVelocity(initialVelocity, delivered, projection)
                    else -> previous.toFloat()
                }
        } while (!stalled && !physics.isFinished && abs(physics.targetOffset() - physics.currentOffset()) > stopAt)
        return if (velocity.isFinite() && (stalled || !physics.isFinished)) velocity else 0f
    }

    // Preserve the original frame distance when the estimate was right. Only
    // requests crossing an unmeasured frontier need multiple synchronous steps.
    private suspend fun advance(
        target: EstimatedSnap?,
        stopAt: Double,
    ) {
        if (target != null && physics.isFinished) return
        var steps = 0
        do {
            val distance = physics.currentOffset() - delivered
            val motion = if (finiteList) limitCoast(distance, remainingDelta, stopAt) else distance
            val step = target?.step(state, motion) ?: motion
            val increment = step.toFloat()
            if (increment == 0f) return
            val before = state.layoutInfo
            val consumed = target?.dispatch(state, scope, increment) ?: scope.scrollBy(increment)
            delivered += consumed
            stalled = state.isStalled(increment, consumed)
            if (target != null) {
                coroutineContext.ensureActive()
                if (!stalled) target.retarget(state, physics, delivered, frame)
            }
            val split = step != motion && before !== state.layoutInfo
        } while (split && !stalled && ++steps < MAX_SNAP_STEPS_PER_FRAME)
    }

    private fun start(
        now: Long,
        springDelta: Double?,
    ) {
        val start =
            if (frame == CriticalSpringDriver.NO_FRAME_NANOS) {
                CriticalSpringDriver.computeInitialFrameLeadNanos(now)
            } else {
                frame
            }
        delivered = 0.0
        val speed = velocity.toDouble()
        if (springDelta == null) {
            physics.startFling(speed, ViewConfiguration.getScrollFriction().toDouble(), densityDpi, start)
        } else {
            val omega = ScrollPhysicsEngine.chooseSnapOmega(springDelta, speed, densityDpi)
            physics.startCriticalSpring(0.0, springDelta, speed, omega, start)
        }
    }
}

// Preserve ordinary spline samples. A delayed tick can otherwise spend the
// entire projection before the last window can supply a measured target.
private fun coastReserve(
    remaining: Double,
    stopAt: Double,
    reserve: Double,
): Double = if (reserve < stopAt || abs(remaining) < reserve * SNAP_CENTER_FRACTION) reserve else 0.0

private fun limitCoast(
    motion: Double,
    remaining: Double,
    reserve: Double,
): Double {
    if (reserve <= 0.0) return motion
    val available = (abs(remaining) - reserve).coerceAtLeast(0.0)
    return motion.coerceIn(-available, available)
}

private fun ParchmentState.isStalled(
    requested: Float,
    consumed: Float,
): Boolean =
    if (scrollEngine.host != null) {
        abs(requested - consumed) > BOUNDARY_TOLERANCE_PX && blocked(requested)
    } else {
        abs(requested) > STALL_MIN_INCREMENT_PX && abs(consumed) < abs(requested) * STALL_CONSUMPTION_RATIO
    }

private fun ParchmentState.blocked(direction: Float): Boolean =
    scrollEngine.host != null && ((direction > 0f && !canScrollForward) || (direction < 0f && !canScrollBackward))

private fun impactVelocity(
    launch: Float,
    consumed: Double,
    target: Double,
): Float = ScrollPhysicsEngine.splineImpactVelocity(launch.toDouble(), abs(consumed), abs(target)).toFloat()

internal fun projectCoastDistance(
    physics: ScrollPhysicsEngine,
    initialVelocity: Float,
    densityDpi: Float,
): Double {
    if (!initialVelocity.isFinite() || initialVelocity == 0f) return 0.0
    physics.startFling(
        initialVelocity.toDouble(),
        ViewConfiguration.getScrollFriction().toDouble(),
        densityDpi,
        0L,
    )
    return physics.targetOffset()
}

internal fun computeSnapDelta(
    info: ParchmentLayoutInfo,
    alignment: SnapAlignment,
    projectedDelta: Double,
    maxCellsPerFling: Int,
    options: SnapDeltaOptions = DEFAULT_SNAP_DELTA_OPTIONS,
): Double = resolveSnapTarget(info, alignment, projectedDelta, maxCellsPerFling, options).delta

private fun snapMetrics(
    info: ParchmentLayoutInfo,
    alignment: SnapAlignment,
    layoutDirection: LayoutDirection,
): SnapAxisMetrics {
    val viewportMain = ViewportItemMetrics.viewportMainExtent(info)
    val paddedExtent = (viewportMain - info.beforeContentPadding - info.afterContentPadding).coerceAtLeast(1)
    val mirrored =
        CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, layoutDirection)
    return SnapAxisMetrics(info, alignment, viewportMain, paddedExtent, mirrored)
}

private fun resolveSnapTarget(
    info: ParchmentLayoutInfo,
    alignment: SnapAlignment,
    projectedDelta: Double,
    maxCellsPerFling: Int,
    options: SnapDeltaOptions,
): SnapTarget {
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return SnapTarget(0.0)
    val metrics = snapMetrics(info, alignment, options.layoutDirection)
    val anchor = metrics.scanVisibleAnchor(visible, projectedDelta, maxCellsPerFling)
    val limit = minOf(maxCellsPerFling, options.lastIndex - anchor.index)
    val best =
        if (maxCellsPerFling > 0 && limit <= 0) {
            anchor.delta
        } else {
            metrics.bestVisibleCandidate(visible, anchor, projectedDelta, limit, options.isCircular)
        }
    val beyondVisible = projectedDelta < metrics.minVisibleDelta || projectedDelta > metrics.maxVisibleDelta
    val search = limit > 0 || (maxCellsPerFling == 0 && beyondVisible)
    val offscreen =
        if (options.targetResolver != null && search) {
            OffscreenSnapResolver(metrics, anchor, options).resolveBestDelta(projectedDelta, limit)
        } else {
            null
        }
    val bracketed = options.bracketsProjection(beyondVisible)
    return if (!bracketed && offscreen != null && abs(offscreen.delta - projectedDelta) < abs(best - projectedDelta)) {
        offscreen
    } else {
        SnapTarget(best)
    }
}
