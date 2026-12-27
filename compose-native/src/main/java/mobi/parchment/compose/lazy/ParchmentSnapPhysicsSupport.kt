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

internal const val DEFAULT_SNAP_DENSITY_DPI: Float = 160f
internal const val SNAP_CENTER_FRACTION: Double = 0.5
internal const val SNAP_SETTLE_EPSILON_PX: Double = 0.5
internal const val NO_FRAME_NANOS: Long = Long.MIN_VALUE

private const val STALL_CONSUMPTION_RATIO = 0.5f
private const val STALL_MIN_INCREMENT_PX = 0.5f
private const val INITIAL_FRAME_LEAD_NANOS = 8_000_000L

internal class SnapFlingConfig(
    val alignment: SnapAlignment = SnapAlignment(SNAP_CENTER_FRACTION, SNAP_CENTER_FRACTION),
    val maxCellsPerFling: Int = 0,
    val densityDpi: Float = DEFAULT_SNAP_DENSITY_DPI,
    val magneticPolicy: ParchmentMagneticSnapPolicy? = null,
    val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    val explicitCircular: Boolean? = null,
) {
    init {
        require(maxCellsPerFling >= 0) { "maxCellsPerFling must be nonnegative." }
    }
}

internal class SnapDeltaOptions(
    val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    val isCircular: Boolean = false,
) {
    companion object {
        val Default: SnapDeltaOptions = SnapDeltaOptions()
    }
}

internal class PhysicsLoopOptions(
    val startPhysics: ((startNanos: Long) -> Unit)? = null,
    val initialStartNanos: Long = NO_FRAME_NANOS,
    val initialDelivered: Double = 0.0,
    val stopWhenRemainingAtMost: Double = 0.0,
)

internal class PhysicsLoopResult(
    val delivered: Double,
    val remainingVelocity: Float,
    val lastFrameNanos: Long,
    val stalled: Boolean,
)

private class PhysicsLoopCursor(
    var delivered: Double,
    var lastFrameNanos: Long,
)

private class SnapAxisMetrics(
    val info: ParchmentLayoutInfo,
    val alignment: SnapAlignment,
    val viewportMain: Int,
    val paddedExtent: Int,
    val mirrored: Boolean,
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
    options: SnapDeltaOptions = SnapDeltaOptions.Default,
): Double {
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return 0.0
    val viewportMain = viewportMainExtent(info)
    val paddedExtent = (viewportMain - info.beforeContentPadding - info.afterContentPadding).coerceAtLeast(1)
    val mirrored = isEffectiveReverseScrolling(info.orientation, info.reverseLayout, options.layoutDirection)
    val metrics = SnapAxisMetrics(info, alignment, viewportMain, paddedExtent, mirrored)

    var anchorIndex = visible[0].index
    var anchorDelta = Double.POSITIVE_INFINITY
    var anchorDistance = Double.POSITIVE_INFINITY
    for (item in visible) {
        val deltaToAlign = metrics.deltaToAlign(item)
        val distance = abs(deltaToAlign)
        if (distance < anchorDistance) {
            anchorDistance = distance
            anchorIndex = item.index
            anchorDelta = deltaToAlign
        }
    }

    var bestDelta = anchorDelta
    var bestScore = Double.POSITIVE_INFINITY
    for (item in visible) {
        val rawStep = abs(item.index - anchorIndex)
        val step =
            if (options.isCircular && info.totalItemsCount > 0) {
                minOf(rawStep, abs(info.totalItemsCount - rawStep))
            } else {
                rawStep
            }
        if (maxCellsPerFling > 0 && step > maxCellsPerFling) continue
        val deltaToAlign = metrics.deltaToAlign(item)
        val score = abs(deltaToAlign - projectedDelta)
        if (score < bestScore) {
            bestScore = score
            bestDelta = deltaToAlign
        }
    }
    return bestDelta
}
