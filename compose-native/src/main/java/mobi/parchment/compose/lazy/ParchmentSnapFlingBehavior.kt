// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.ViewConfiguration
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import mobi.parchment.widget.adapterview.ScrollPhysicsSurface
import mobi.parchment.widget.adapterview.SnapAlignment
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_DENSITY_DPI = 160f
private const val CENTER_FRACTION = 0.5
private const val SETTLE_EPSILON_PX = 0.5
private const val STALL_CONSUMPTION_RATIO = 0.5f

/**
 * Immutable opt-in magnetic capture policy for [ParchmentSnapFlingBehavior].
 *
 * When a projected coast landing falls within [captureRadiusPx] (inclusive) of the nearest snap
 * target and launch velocity is at or below [escapeVelocityPxPerSec] (inclusive) without reversing
 * direction past origin, the fling captures the target and settles with the critical spring.
 * Otherwise free spline coasting continues.
 */
@Immutable
public class ParchmentMagneticSnapPolicy(
    public val captureRadiusPx: Float,
    public val escapeVelocityPxPerSec: Float,
) {
    init {
        require(captureRadiusPx.isFinite() && captureRadiusPx > 0f) {
            "captureRadiusPx must be finite and positive."
        }
        require(escapeVelocityPxPerSec.isFinite() && escapeVelocityPxPerSec >= 0f) {
            "escapeVelocityPxPerSec must be finite and nonnegative."
        }
    }

    /** Returns `true` when [distancePx] and [velocityPxPerSec] fall within the magnetic capture envelope. */
    public fun shouldCapture(
        distancePx: Double,
        velocityPxPerSec: Float,
    ): Boolean {
        if (!distancePx.isFinite() || !velocityPxPerSec.isFinite()) return false
        return abs(velocityPxPerSec) <= escapeVelocityPxPerSec && abs(distancePx) <= captureRadiusPx.toDouble()
    }

    /** Returns [candidateDelta] when captured without reversing fling direction, else [projectedDelta]. */
    public fun evaluateTarget(
        projectedDelta: Double,
        candidateDelta: Double,
        velocityPxPerSec: Float,
    ): Double {
        val allFinite = projectedDelta.isFinite() && candidateDelta.isFinite() && velocityPxPerSec.isFinite()
        val reversesDirection =
            velocityPxPerSec != 0f && candidateDelta != 0.0 && candidateDelta * velocityPxPerSec.toDouble() < 0.0
        val captured =
            allFinite && !reversesDirection && shouldCapture(candidateDelta - projectedDelta, velocityPxPerSec)
        return if (captured) candidateDelta else projectedDelta
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentMagneticSnapPolicy) return false
        return captureRadiusPx == other.captureRadiusPx && escapeVelocityPxPerSec == other.escapeVelocityPxPerSec
    }

    override fun hashCode(): Int {
        var result = captureRadiusPx.hashCode()
        result = HASH_MULTIPLIER * result + escapeVelocityPxPerSec.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentMagneticSnapPolicy(captureRadiusPx=$captureRadiusPx, escapeVelocityPxPerSec=$escapeVelocityPxPerSec)"
}

/**
 * Critically damped, zero-overshoot snap [FlingBehavior] backed by Parchment's `ScrollPhysics`
 * and [SnapAlignment], with optional [ParchmentMagneticSnapPolicy] capture/escape support.
 *
 * Honors [maxCellsPerFling] paging bounds and settles instantaneously under reduced motion.
 */
@Stable
public class ParchmentSnapFlingBehavior(
    private val state: ParchmentState,
    private val alignment: SnapAlignment = SnapAlignment(CENTER_FRACTION, CENTER_FRACTION),
    private val maxCellsPerFling: Int = 0,
    private val densityDpi: Float = DEFAULT_DENSITY_DPI,
    private val magneticPolicy: ParchmentMagneticSnapPolicy? = null,
) : FlingBehavior {
    init {
        require(maxCellsPerFling >= 0) { "maxCellsPerFling must be nonnegative." }
    }

    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        val info = state.layoutInfo
        if (info.visibleItemsInfo.isNotEmpty()) {
            val physics = ScrollPhysicsSurface()
            val projectedDelta = projectCoastDistance(physics, initialVelocity, densityDpi)
            val snapDelta = computeSnapDelta(info, alignment, projectedDelta, maxCellsPerFling)
            val policy = magneticPolicy
            if (policy != null) {
                val evaluated = policy.evaluateTarget(projectedDelta, snapDelta, initialVelocity)
                val captured =
                    evaluated == snapDelta && policy.shouldCapture(snapDelta - projectedDelta, initialVelocity)
                if (captured && abs(snapDelta) >= SETTLE_EPSILON_PX) {
                    settleToTarget(physics, snapDelta, initialVelocity, densityDpi)
                } else if (!captured && abs(projectedDelta) >= SETTLE_EPSILON_PX) {
                    coastSpline(physics, initialVelocity, densityDpi)
                }
            } else if (abs(snapDelta) >= SETTLE_EPSILON_PX) {
                settleToTarget(physics, snapDelta, initialVelocity, densityDpi)
            }
        }
        return 0f
    }
}

internal suspend fun ScrollScope.settleToTarget(
    physics: ScrollPhysicsSurface,
    targetDelta: Double,
    initialVelocity: Float,
    densityDpi: Float,
) {
    val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    if (motionScale == 0f) {
        val jumped = scrollBy(targetDelta.toFloat())
        check(jumped.isFinite())
        return
    }
    val omega = physics.chooseSnapOmega(targetDelta, initialVelocity.toDouble(), densityDpi)
    val startNanos = withFrameNanos { it }
    physics.startCriticalSpring(0.0, targetDelta, initialVelocity.toDouble(), omega, startNanos)
    drivePhysicsLoop(physics)
}

internal suspend fun ScrollScope.coastSpline(
    physics: ScrollPhysicsSurface,
    initialVelocity: Float,
    densityDpi: Float,
) {
    if (!initialVelocity.isFinite() || initialVelocity == 0f) return
    val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val startNanos = withFrameNanos { it }
    physics.startFling(
        initialVelocityPxPerSec = initialVelocity.toDouble(),
        friction = ViewConfiguration.getScrollFriction().toDouble(),
        densityDpi = densityDpi,
        startNanos = startNanos,
    )
    if (motionScale == 0f) {
        val jumped = scrollBy(physics.targetOffset().toFloat())
        check(jumped.isFinite())
        return
    }
    drivePhysicsLoop(physics)
}

private suspend fun ScrollScope.drivePhysicsLoop(physics: ScrollPhysicsSurface) {
    var delivered = 0.0
    while (!physics.isFinished()) {
        val frameNanos = withFrameNanos { it }
        val stepped = physics.step(frameNanos)
        val increment = (physics.currentOffset() - delivered).toFloat()
        val stalled =
            if (increment != 0f) {
                val consumed = scrollBy(increment)
                delivered += consumed.toDouble()
                abs(consumed) < abs(increment) * STALL_CONSUMPTION_RATIO && abs(increment) > 1f
            } else {
                false
            }
        if (!stepped || stalled) break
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

internal fun computeSnapDelta(
    info: ParchmentLayoutInfo,
    alignment: SnapAlignment,
    projectedDelta: Double,
    maxCellsPerFling: Int,
): Double {
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return 0.0
    val vertical = info.orientation == Orientation.Vertical
    val viewportMain = if (vertical) info.viewportSize.height else info.viewportSize.width
    val paddedExtent = (viewportMain - info.beforeContentPadding - info.afterContentPadding).coerceAtLeast(1)

    var bestItem = visible[0]
    var bestDistance = Double.POSITIVE_INFINITY
    val anchorIndex = visible[0].index
    for (item in visible) {
        val rawStep = abs(item.index - anchorIndex)
        val step =
            if (info.totalItemsCount > 0) {
                minOf(rawStep, abs(info.totalItemsCount - rawStep))
            } else {
                rawStep
            }
        if (maxCellsPerFling > 0 && step > maxCellsPerFling) continue
        val itemStart = (if (vertical) item.offset.y else item.offset.x) - info.beforeContentPadding
        val itemExtent = (if (vertical) item.size.height else item.size.width).toLong()
        val alignedEdge = ScrollPhysicsSurface.alignedStart(alignment, paddedExtent, itemExtent)
        val deltaToAlign = itemStart.toDouble() - alignedEdge.toDouble()
        val score = abs(deltaToAlign - projectedDelta)
        if (score < bestDistance) {
            bestDistance = score
            bestItem = item
        }
    }
    val itemStart = (if (vertical) bestItem.offset.y else bestItem.offset.x) - info.beforeContentPadding
    val itemExtent = (if (vertical) bestItem.size.height else bestItem.size.width).toLong()
    val alignedEdge = ScrollPhysicsSurface.alignedStart(alignment, paddedExtent, itemExtent)
    return itemStart.toDouble() - alignedEdge.toDouble()
}

/** Remembers a Parchment [FlingBehavior] snapping settled flings onto [alignment] via `ScrollPhysics`. */
@Composable
public fun rememberParchmentSnapFlingBehavior(
    state: ParchmentState,
    alignment: SnapAlignment = SnapAlignment(CENTER_FRACTION, CENTER_FRACTION),
    maxCellsPerFling: Int = 0,
    magneticPolicy: ParchmentMagneticSnapPolicy? = null,
): FlingBehavior {
    val density = LocalDensity.current
    val densityDpi = density.density * DEFAULT_DENSITY_DPI
    return remember(state, alignment, maxCellsPerFling, densityDpi, magneticPolicy) {
        ParchmentSnapFlingBehavior(state, alignment, maxCellsPerFling, densityDpi, magneticPolicy)
    }
}
