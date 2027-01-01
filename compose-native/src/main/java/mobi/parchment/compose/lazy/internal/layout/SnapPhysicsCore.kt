// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import android.view.ViewConfiguration
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMagneticSnapPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.CriticalSpringDriver
import mobi.parchment.compose.lazy.internal.core.IndexedExtentSource
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.core.ViewportItemMetrics
import mobi.parchment.engine.ScrollPhysicsEngine
import mobi.parchment.widget.adapterview.SnapAlignment
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.ceil

internal const val SNAP_CENTER_FRACTION: Double = 0.5
internal const val SNAP_SETTLE_EPSILON_PX: Double = 0.5

private const val STALL_CONSUMPTION_RATIO = 0.5f
private const val STALL_MIN_INCREMENT_PX = 0.5f
private const val MAX_CIRCULAR_SEARCH_STEPS = 10_000
private const val BOUNDARY_TOLERANCE_PX = 1.5f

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
)

internal val DEFAULT_SNAP_DELTA_OPTIONS: SnapDeltaOptions = SnapDeltaOptions()

internal class SnapAxisMetrics(
    @JvmField val info: ParchmentLayoutInfo,
    @JvmField val alignment: SnapAlignment,
    @JvmField val viewportMain: Int,
    @JvmField val paddedExtent: Int,
    @JvmField val mirrored: Boolean,
) {
    @JvmField var minVisibleDelta: Double = Double.POSITIVE_INFINITY

    @JvmField var maxVisibleDelta: Double = Double.NEGATIVE_INFINITY

    fun deltaToAlign(item: ParchmentItemInfo): Double {
        val vertical = info.orientation == Orientation.Vertical
        val physicalStart = if (vertical) item.offset.y else item.offset.x
        val itemExtent = if (vertical) item.size.height else item.size.width
        val logicalMain = if (mirrored) viewportMain - physicalStart - itemExtent else physicalStart
        val itemStart = logicalMain - info.beforeContentPadding
        val alignedEdge = CriticalSpringDriver.alignedStart(alignment, paddedExtent, itemExtent.toLong())
        return itemStart.toDouble() - alignedEdge.toDouble()
    }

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
    ): Pair<Double, Double> {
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
        return bestDelta to bestScore
    }
}

internal class SnapAnchorCandidate(
    @JvmField val index: Int,
    @JvmField val delta: Double,
    @JvmField val extent: Int,
)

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
    ): Double? {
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
    ): Double? {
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
        return when {
            atLo == null -> atPrev
            atPrev == null -> atLo
            abs(atPrev - projectedDelta) < abs(atLo - projectedDelta) -> atPrev
            else -> atLo
        }
    }

    private fun edgeFromPaddingFor(targetIndex: Int): Int {
        val targetExtent = (resolver as? IndexedExtentSource)?.estimatedItemExtent(targetIndex) ?: anchor.extent
        return (-CriticalSpringDriver.alignedStart(metrics.alignment, metrics.paddedExtent, targetExtent.toLong()))
            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
            .toInt()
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

    val remainingDelta: Double
        get() = if (frame != CriticalSpringDriver.NO_FRAME_NANOS && physics.isFinished) 0.0 else projection - delivered

    suspend fun fling(
        info: ParchmentLayoutInfo,
        config: SnapFlingConfig,
    ): Float {
        val viewport = ViewportItemMetrics.viewportMainExtent(info)
        val policy = config.magneticPolicy
        val unlimited = config.maxCellsPerFling == 0 && viewport > 0
        if (unlimited && abs(projection) > viewport) {
            val escaped = policy != null && abs(initialVelocity) > policy.escapeVelocityPxPerSec
            val impact = coastSpline(if (escaped) 0.0 else viewport.toDouble())
            val latest = state.layoutInfo
            val finished = stalled || escaped || latest.visibleItemsInfo.isEmpty()
            if (finished || latest === info) {
                return if (finished || remainingDelta == 0.0) impact else coastSpline()
            }
        }

        fun snapDelta(): Double {
            val options =
                SnapDeltaOptions(config.layoutDirection, circular, state.targetResolver, state.scrollOffsetPixels)
            val limit = config.maxCellsPerFling
            return computeSnapDelta(state.layoutInfo, config.alignment, remainingDelta, limit, options)
        }

        val previous = state.scrollOffsetPixels
        var snap = snapDelta()
        // A missing sum can rebase a finite list halfway through a target search.
        // Refresh its viewport and compare all candidates in the same coordinates.
        if (state.scrollOffsetPixels != previous) {
            state.scrollEngine.host?.forceRemeasure()
            snap = snapDelta()
        }
        return settleToTarget(snap, policy)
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
            !captured || abs(delta) < SNAP_SETTLE_EPSILON_PX -> if (blocked(velocity)) velocity else 0f
            exceedsBoundary(delta, coast) -> coastSpline()
            coroutineContext[MotionDurationScale]?.scaleFactor == 0f -> jump(delta)
            else -> animate(springDelta = delta)
        }
    }

    private fun exceedsBoundary(
        delta: Double,
        coast: Double,
    ): Boolean {
        if (circular || state.scrollEngine.host == null || abs(coast) <= abs(delta)) return false
        val offset = state.scrollOffsetPixels
        return when {
            velocity > 0f -> delta >= (state.scrollEngine.maximum - offset).toDouble()
            velocity < 0f -> delta <= -offset.toDouble()
            else -> false
        }
    }

    private fun blocked(direction: Float): Boolean =
        state.scrollEngine.host != null &&
            ((direction > 0f && !state.canScrollForward) || (direction < 0f && !state.canScrollBackward))

    private fun isStalled(
        requested: Float,
        consumed: Float,
    ): Boolean =
        if (state.scrollEngine.host != null) {
            abs(requested - consumed) > BOUNDARY_TOLERANCE_PX && blocked(requested)
        } else {
            abs(requested) > STALL_MIN_INCREMENT_PX && abs(consumed) < abs(requested) * STALL_CONSUMPTION_RATIO
        }

    private fun jump(delta: Double): Float {
        val requested = delta.toFloat()
        val consumed = scope.scrollBy(requested)
        check(consumed.isFinite())
        stalled = isStalled(requested, consumed)
        delivered += delta
        velocity = if (stalled) impactVelocity(consumed.toDouble(), delta) else 0f
        return velocity
    }

    private fun impactVelocity(
        consumed: Double,
        target: Double,
    ): Float {
        val launch = initialVelocity.toDouble()
        return ScrollPhysicsEngine.splineImpactVelocity(launch, abs(consumed), abs(target)).toFloat()
    }

    private suspend fun coastSpline(stopAt: Double = 0.0): Float =
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
            jump(remainingDelta)
        } else {
            animate(stopAt = stopAt)
        }

    private suspend fun animate(
        springDelta: Double? = null,
        stopAt: Double = 0.0,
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
            val increment = (physics.currentOffset() - delivered).toFloat()
            if (increment != 0f) {
                val consumed = scope.scrollBy(increment)
                delivered += consumed.toDouble()
                stalled = isStalled(increment, consumed)
            }
            val current = physics.currentVelocity()
            velocity =
                when {
                    !stalled || current != 0.0 -> current.toFloat()
                    springDelta == null -> impactVelocity(delivered, projection)
                    else -> previous.toFloat()
                }
        } while (!stalled && !physics.isFinished && abs(physics.targetOffset() - physics.currentOffset()) > stopAt)
        return if (velocity.isFinite() && (stalled || !physics.isFinished)) velocity else 0f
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
): Double {
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return 0.0
    val viewportMain = ViewportItemMetrics.viewportMainExtent(info)
    val paddedExtent = (viewportMain - info.beforeContentPadding - info.afterContentPadding).coerceAtLeast(1)
    val mirrored =
        CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, options.layoutDirection)
    val metrics = SnapAxisMetrics(info, alignment, viewportMain, paddedExtent, mirrored)

    val anchor = metrics.scanVisibleAnchor(visible, projectedDelta, maxCellsPerFling)
    val (bestVisibleDelta, bestVisibleScore) =
        metrics.bestVisibleCandidate(visible, anchor, projectedDelta, maxCellsPerFling, options.isCircular)
    val beyondVisible = projectedDelta < metrics.minVisibleDelta || projectedDelta > metrics.maxVisibleDelta
    var bestDelta = bestVisibleDelta
    if (options.targetResolver != null && (maxCellsPerFling > 0 || beyondVisible)) {
        val offscreenDelta =
            OffscreenSnapResolver(metrics, anchor, options)
                .resolveBestDelta(projectedDelta, maxCellsPerFling)
        if (offscreenDelta != null && abs(offscreenDelta - projectedDelta) < bestVisibleScore) {
            bestDelta = offscreenDelta
        }
    }
    return bestDelta
}
