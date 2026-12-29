// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.ViewConfiguration
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.widget.adapterview.ScrollPhysicsSurface
import mobi.parchment.widget.adapterview.SnapAlignment
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.ceil

internal const val DEFAULT_SNAP_DENSITY_DPI: Float = 160f
internal const val SNAP_CENTER_FRACTION: Double = 0.5
internal const val SNAP_SETTLE_EPSILON_PX: Double = 0.5
internal const val NO_FRAME_NANOS: Long = Long.MIN_VALUE

private const val STALL_CONSUMPTION_RATIO = 0.5f
private const val STALL_MIN_INCREMENT_PX = 0.5f
private const val INITIAL_FRAME_LEAD_NANOS = 8_000_000L
private const val MAX_CIRCULAR_SEARCH_STEPS = 10_000

internal class SnapFlingConfig(
    @JvmField val alignment: SnapAlignment = SnapAlignment(SNAP_CENTER_FRACTION, SNAP_CENTER_FRACTION),
    @JvmField val maxCellsPerFling: Int = 0,
    @JvmField val densityDpi: Float = DEFAULT_SNAP_DENSITY_DPI,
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

internal class PhysicsLoopOptions(
    @JvmField val startPhysics: ((startNanos: Long) -> Unit)? = null,
    @JvmField val initialStartNanos: Long = NO_FRAME_NANOS,
    @JvmField val initialDelivered: Double = 0.0,
    @JvmField val stopWhenRemainingAtMost: Double = 0.0,
)

internal class PhysicsLoopResult(
    @JvmField val delivered: Double,
    @JvmField val remainingVelocity: Float,
    @JvmField val lastFrameNanos: Long,
    @JvmField val stalled: Boolean,
)

private class PhysicsLoopCursor(
    @JvmField var delivered: Double,
    @JvmField var lastFrameNanos: Long,
)

internal class SnapAxisMetrics(
    @JvmField val info: ParchmentLayoutInfo,
    @JvmField val alignment: SnapAlignment,
    @JvmField val viewportMain: Int,
    @JvmField val paddedExtent: Int,
    @JvmField val mirrored: Boolean,
) {
    fun deltaToAlign(item: ParchmentItemInfo): Double {
        val vertical = info.orientation == Orientation.Vertical
        val physicalStart = if (vertical) item.offset.y else item.offset.x
        val itemExtent = if (vertical) item.size.height else item.size.width
        val logicalMain = if (mirrored) viewportMain - physicalStart - itemExtent else physicalStart
        val itemStart = logicalMain - info.beforeContentPadding
        val alignedEdge = ScrollPhysicsSurface.alignedStart(alignment, paddedExtent, itemExtent.toLong())
        return itemStart.toDouble() - alignedEdge.toDouble()
    }

    fun itemMainExtent(item: ParchmentItemInfo): Int =
        when (info.orientation) {
            Orientation.Vertical -> item.size.height
            Orientation.Horizontal -> item.size.width
        }

    fun scanVisibleAnchor(
        visible: List<ParchmentItemInfo>,
        projectedDelta: Double,
        maxCellsPerFling: Int,
    ): VisibleAnchorScan {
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
        val chosen = selectAnchor(nearest, floor, ceil, projectedDelta, maxCellsPerFling)
        return VisibleAnchorScan(anchor = chosen, minVisibleDelta = minDelta, maxVisibleDelta = maxDelta)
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

internal class VisibleAnchorScan(
    @JvmField val anchor: SnapAnchorCandidate,
    @JvmField val minVisibleDelta: Double,
    @JvmField val maxVisibleDelta: Double,
)

private class OffscreenSnapResolver(
    private val metrics: SnapAxisMetrics,
    private val anchor: SnapAnchorCandidate,
    private val options: SnapDeltaOptions,
) {
    private val resolver: ScrollTargetResolver? = options.targetResolver
    private val totalCount: Int = resolver?.itemCount?.takeIf { it > 0 } ?: metrics.info.totalItemsCount
    private val circular: Boolean = options.isCircular && totalCount > 1
    private val period: Long = if (circular) (resolver as? ParchmentSemantics)?.circularPeriod ?: 0L else 0L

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
        val listSurface = (resolver as? ListLayoutController)?.currentExtentSurface
        val targetExtent =
            if (listSurface != null && targetIndex in 0 until listSurface.itemCount) {
                listSurface.extentOf(targetIndex)
            } else {
                anchor.extent
            }
        return (-ScrollPhysicsSurface.alignedStart(metrics.alignment, metrics.paddedExtent, targetExtent.toLong()))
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

internal fun boundaryResidualVelocity(
    state: ParchmentState,
    velocity: Float,
): Float {
    val active = velocity.isFinite() && velocity != 0f && state.scrollEngine.host != null
    val blockedForward = active && velocity > 0f && !state.canScrollForward
    val blockedBackward = active && velocity < 0f && !state.canScrollBackward
    return if (blockedForward || blockedBackward) velocity else 0f
}

internal fun isJumpStalled(
    target: Float,
    consumed: Float,
): Boolean = abs(target) > STALL_MIN_INCREMENT_PX && abs(consumed) < abs(target) * STALL_CONSUMPTION_RATIO

internal fun remainingVelocityOnJumpStall(
    initialVelocity: Float,
    target: Float,
    consumed: Float,
): Float {
    val valid = initialVelocity.isFinite() && target != 0f
    val unconsumedRatio = if (valid) ((abs(target) - abs(consumed)) / abs(target)).coerceIn(0f, 1f) else 0f
    return if (valid) initialVelocity * unconsumedRatio else 0f
}

internal suspend fun ScrollScope.settleToTarget(
    physics: ScrollPhysicsSurface,
    targetDelta: Double,
    initialVelocity: Float,
    densityDpi: Float,
    initialStartNanos: Long = NO_FRAME_NANOS,
): Float {
    val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    return if (motionScale == 0f) {
        val target = targetDelta.toFloat()
        val jumped = scrollBy(target)
        check(jumped.isFinite())
        if (isJumpStalled(target, jumped)) remainingVelocityOnJumpStall(initialVelocity, target, jumped) else 0f
    } else {
        val omega = physics.chooseSnapOmega(targetDelta, initialVelocity.toDouble(), densityDpi)
        val options =
            PhysicsLoopOptions(
                startPhysics = { startNanos ->
                    physics.startCriticalSpring(0.0, targetDelta, initialVelocity.toDouble(), omega, startNanos)
                },
                initialStartNanos = initialStartNanos,
            )
        val result = drivePhysicsLoop(physics, options)
        if (result.stalled) result.remainingVelocity else 0f
    }
}

internal suspend fun ScrollScope.coastSpline(
    physics: ScrollPhysicsSurface,
    initialVelocity: Float,
    densityDpi: Float,
    initialStartNanos: Long = NO_FRAME_NANOS,
): Float {
    if (!initialVelocity.isFinite() || initialVelocity == 0f) return 0f
    val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val friction = ViewConfiguration.getScrollFriction().toDouble()
    return if (motionScale == 0f) {
        physics.startFling(initialVelocity.toDouble(), friction, densityDpi, startNanos = 0L)
        val target = physics.targetOffset().toFloat()
        val jumped = scrollBy(target)
        check(jumped.isFinite())
        if (isJumpStalled(target, jumped)) remainingVelocityOnJumpStall(initialVelocity, target, jumped) else 0f
    } else {
        val options =
            PhysicsLoopOptions(
                startPhysics = { startNanos ->
                    physics.startFling(initialVelocity.toDouble(), friction, densityDpi, startNanos)
                },
                initialStartNanos = initialStartNanos,
            )
        val result = drivePhysicsLoop(physics, options)
        if (result.stalled) result.remainingVelocity else 0f
    }
}

internal suspend fun ScrollScope.drivePhysicsLoop(
    physics: ScrollPhysicsSurface,
    options: PhysicsLoopOptions,
): PhysicsLoopResult {
    val starter = options.startPhysics
    var started = starter == null || options.initialStartNanos != NO_FRAME_NANOS
    if (starter != null && options.initialStartNanos != NO_FRAME_NANOS) {
        starter(options.initialStartNanos)
    }
    val cursor = PhysicsLoopCursor(options.initialDelivered, options.initialStartNanos)
    var terminal: PhysicsLoopResult? = null
    while (terminal == null && (!started || !physics.isFinished())) {
        val frameNanos = withFrameNanos { it }
        if (!started && starter != null) {
            val leadAllowed = frameNanos > Long.MIN_VALUE + INITIAL_FRAME_LEAD_NANOS
            starter(if (leadAllowed) frameNanos - INITIAL_FRAME_LEAD_NANOS else frameNanos)
            started = true
        }
        terminal = stepPhysicsFrame(physics, cursor, frameNanos, options.stopWhenRemainingAtMost)
    }
    return terminal ?: PhysicsLoopResult(cursor.delivered, 0f, cursor.lastFrameNanos, stalled = false)
}

private fun ScrollScope.stepPhysicsFrame(
    physics: ScrollPhysicsSurface,
    cursor: PhysicsLoopCursor,
    frameNanos: Long,
    stopWhenRemainingAtMost: Double,
): PhysicsLoopResult? {
    cursor.lastFrameNanos = frameNanos
    val velocityBeforeStep = physics.currentVelocity()
    val stepped = physics.step(frameNanos)
    val increment = (physics.currentOffset() - cursor.delivered).toFloat()
    val stalled =
        if (increment != 0f) {
            val consumed = scrollBy(increment)
            cursor.delivered += consumed.toDouble()
            isJumpStalled(increment, consumed)
        } else {
            false
        }
    val reachedStopThreshold =
        stopWhenRemainingAtMost > 0.0 &&
            abs(physics.targetOffset() - physics.currentOffset()) <= stopWhenRemainingAtMost
    return when {
        stalled -> {
            val currentVel = physics.currentVelocity()
            val residual = if (currentVel != 0.0) currentVel else velocityBeforeStep
            val safeResidual = if (residual.isFinite()) residual.toFloat() else 0f
            PhysicsLoopResult(cursor.delivered, safeResidual, frameNanos, stalled = true)
        }
        !stepped -> PhysicsLoopResult(cursor.delivered, 0f, frameNanos, stalled = false)
        reachedStopThreshold -> {
            val vel = physics.currentVelocity()
            val safeVel = if (vel.isFinite()) vel.toFloat() else 0f
            PhysicsLoopResult(cursor.delivered, safeVel, frameNanos, stalled = false)
        }
        else -> null
    }
}

internal fun projectCoastDistance(
    physics: ScrollPhysicsSurface,
    initialVelocity: Float,
    densityDpi: Float,
): Double {
    if (!initialVelocity.isFinite() || initialVelocity == 0f) return 0.0
    physics.startFling(
        initialVelocityPxPerSec = initialVelocity.toDouble(),
        friction = ViewConfiguration.getScrollFriction().toDouble(),
        densityDpi = densityDpi,
        startNanos = 0L,
    )
    return physics.targetOffset()
}

internal fun viewportMainExtent(info: ParchmentLayoutInfo): Int =
    if (info.orientation == Orientation.Vertical) info.viewportSize.height else info.viewportSize.width

internal fun computeSnapDelta(
    info: ParchmentLayoutInfo,
    alignment: SnapAlignment,
    projectedDelta: Double,
    maxCellsPerFling: Int,
    options: SnapDeltaOptions = DEFAULT_SNAP_DELTA_OPTIONS,
): Double {
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return 0.0
    val viewportMain = viewportMainExtent(info)
    val paddedExtent = (viewportMain - info.beforeContentPadding - info.afterContentPadding).coerceAtLeast(1)
    val mirrored = isEffectiveReverseScrolling(info.orientation, info.reverseLayout, options.layoutDirection)
    val metrics = SnapAxisMetrics(info, alignment, viewportMain, paddedExtent, mirrored)

    val scan = metrics.scanVisibleAnchor(visible, projectedDelta, maxCellsPerFling)
    val (bestVisibleDelta, bestVisibleScore) =
        metrics.bestVisibleCandidate(visible, scan.anchor, projectedDelta, maxCellsPerFling, options.isCircular)
    val beyondVisible = projectedDelta < scan.minVisibleDelta || projectedDelta > scan.maxVisibleDelta
    var bestDelta = bestVisibleDelta
    if (options.targetResolver != null && (maxCellsPerFling > 0 || beyondVisible)) {
        val offscreenDelta =
            OffscreenSnapResolver(metrics, scan.anchor, options)
                .resolveBestDelta(projectedDelta, maxCellsPerFling)
        if (offscreenDelta != null && abs(offscreenDelta - projectedDelta) < bestVisibleScore) {
            bestDelta = offscreenDelta
        }
    }
    return bestDelta
}
