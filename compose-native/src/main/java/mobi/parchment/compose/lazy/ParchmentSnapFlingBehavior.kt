// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.ViewConfiguration
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.widget.adapterview.ScrollPhysicsSurface
import mobi.parchment.widget.adapterview.SnapAlignment
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

private const val HASH_MULTIPLIER = 31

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

private class SnapCoastLaunch(
    val initialVelocity: Float,
    val projectedDelta: Double,
    val viewportMain: Int,
    val isCircular: Boolean,
)

private class SnapDirectLaunch(
    val initialVelocity: Float,
    val projectedDelta: Double,
    val isCircular: Boolean,
    val initialStartNanos: Long,
)

/**
 * Critically damped, zero-overshoot snap [FlingBehavior] backed by Parchment's `ScrollPhysics`
 * and [SnapAlignment], with optional [ParchmentMagneticSnapPolicy] capture/escape support.
 *
 * Honors `maxCellsPerFling` paging bounds and settles instantaneously under reduced motion.
 */
@Stable
public class ParchmentSnapFlingBehavior internal constructor(
    private val state: ParchmentState,
    private val config: SnapFlingConfig,
) : FlingBehavior {
    /**
     * Creates a critically damped snap [FlingBehavior] backed by Parchment's `ScrollPhysics`
     * and [SnapAlignment].
     */
    public constructor(
        state: ParchmentState,
        alignment: SnapAlignment = SnapAlignment(SNAP_CENTER_FRACTION, SNAP_CENTER_FRACTION),
        maxCellsPerFling: Int = 0,
        densityDpi: Float = DEFAULT_SNAP_DENSITY_DPI,
        magneticPolicy: ParchmentMagneticSnapPolicy? = null,
    ) : this(
        state = state,
        config = SnapFlingConfig(alignment, maxCellsPerFling, densityDpi, magneticPolicy),
    )

    /**
     * Creates a critically damped snap [FlingBehavior] with explicit [layoutDirection].
     */
    public constructor(
        state: ParchmentState,
        alignment: SnapAlignment = SnapAlignment(SNAP_CENTER_FRACTION, SNAP_CENTER_FRACTION),
        maxCellsPerFling: Int = 0,
        densityDpi: Float = DEFAULT_SNAP_DENSITY_DPI,
        magneticPolicy: ParchmentMagneticSnapPolicy? = null,
        layoutDirection: LayoutDirection,
    ) : this(
        state = state,
        config = SnapFlingConfig(alignment, maxCellsPerFling, densityDpi, magneticPolicy, layoutDirection),
    )

    /**
     * Creates a critically damped snap [FlingBehavior] with explicit [isCircular] wrapping behavior.
     */
    public constructor(
        state: ParchmentState,
        alignment: SnapAlignment = SnapAlignment(SNAP_CENTER_FRACTION, SNAP_CENTER_FRACTION),
        maxCellsPerFling: Int = 0,
        densityDpi: Float = DEFAULT_SNAP_DENSITY_DPI,
        magneticPolicy: ParchmentMagneticSnapPolicy? = null,
        isCircular: Boolean,
    ) : this(
        state = state,
        config =
            SnapFlingConfig(
                alignment = alignment,
                maxCellsPerFling = maxCellsPerFling,
                densityDpi = densityDpi,
                magneticPolicy = magneticPolicy,
                explicitCircular = isCircular,
            ),
    )

    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        val info = state.layoutInfo
        return when {
            !initialVelocity.isFinite() -> 0f
            info.visibleItemsInfo.isEmpty() -> initialVelocity
            else -> dispatchFling(info, initialVelocity)
        }
    }

    private suspend fun ScrollScope.dispatchFling(
        info: ParchmentLayoutInfo,
        initialVelocity: Float,
    ): Float {
        val effectiveCircular =
            config.explicitCircular ?: ((state.targetResolver as? ParchmentSemantics)?.isCircular == true)
        val physics = ScrollPhysicsSurface()
        val projectedDelta = projectCoastDistance(physics, initialVelocity, config.densityDpi)
        val viewportMain = viewportMainExtent(info)
        val shouldCoast =
            config.maxCellsPerFling == 0 && viewportMain > 0 && abs(projectedDelta) > viewportMain.toDouble()
        return if (shouldCoast) {
            val launch = SnapCoastLaunch(initialVelocity, projectedDelta, viewportMain, effectiveCircular)
            performUnboundedCoastAndSnap(physics, info, launch)
        } else {
            val launch = SnapDirectLaunch(initialVelocity, projectedDelta, effectiveCircular, NO_FRAME_NANOS)
            performDirectSnapOrCoast(physics, info, launch)
        }
    }

    private suspend fun ScrollScope.performUnboundedCoastAndSnap(
        physics: ScrollPhysicsSurface,
        initialInfo: ParchmentLayoutInfo,
        launch: SnapCoastLaunch,
    ): Float {
        val policy = config.magneticPolicy
        val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        return when {
            policy != null && abs(launch.initialVelocity) > policy.escapeVelocityPxPerSec ->
                coastSpline(physics, launch.initialVelocity, config.densityDpi)
            motionScale == 0f ->
                performReducedMotionCoastAndSnap(initialInfo, launch)
            else -> {
                val friction = ViewConfiguration.getScrollFriction().toDouble()
                val loopOptions =
                    PhysicsLoopOptions(
                        startPhysics = { startNanos ->
                            physics.startFling(
                                initialVelocityPxPerSec = launch.initialVelocity.toDouble(),
                                friction = friction,
                                densityDpi = config.densityDpi,
                                startNanos = startNanos,
                            )
                        },
                        stopWhenRemainingAtMost = launch.viewportMain.toDouble(),
                    )
                val coastResult = drivePhysicsLoop(physics, loopOptions)
                finishCoastAndSnap(physics, initialInfo, launch, coastResult)
            }
        }
    }

    private suspend fun ScrollScope.finishCoastAndSnap(
        physics: ScrollPhysicsSurface,
        initialInfo: ParchmentLayoutInfo,
        launch: SnapCoastLaunch,
        coastResult: PhysicsLoopResult,
    ): Float {
        val latestInfo = state.layoutInfo
        return when {
            coastResult.stalled || latestInfo.visibleItemsInfo.isEmpty() -> coastResult.remainingVelocity
            latestInfo === initialInfo -> {
                if (physics.isFinished()) {
                    0f
                } else {
                    val options = PhysicsLoopOptions(initialDelivered = coastResult.delivered)
                    drivePhysicsLoop(physics, options).remainingVelocity
                }
            }
            else -> {
                val remainingCoast = if (physics.isFinished()) 0.0 else launch.projectedDelta - coastResult.delivered
                val direct =
                    SnapDirectLaunch(
                        initialVelocity = coastResult.remainingVelocity,
                        projectedDelta = remainingCoast,
                        isCircular = launch.isCircular,
                        initialStartNanos = coastResult.lastFrameNanos,
                    )
                performDirectSnapOrCoast(physics, latestInfo, direct)
            }
        }
    }

    private fun ScrollScope.performReducedMotionCoastAndSnap(
        initialInfo: ParchmentLayoutInfo,
        launch: SnapCoastLaunch,
    ): Float {
        val target = launch.projectedDelta.toFloat()
        val jumped = scrollBy(target)
        check(jumped.isFinite())
        if (isJumpStalled(target, jumped)) {
            return remainingVelocityOnJumpStall(launch.initialVelocity, target, jumped)
        }
        val latestInfo = state.layoutInfo
        if (latestInfo !== initialInfo && latestInfo.visibleItemsInfo.isNotEmpty()) {
            val options = SnapDeltaOptions(config.layoutDirection, launch.isCircular)
            val snapDelta = computeSnapDelta(latestInfo, config.alignment, 0.0, 0, options)
            if (abs(snapDelta) >= SNAP_SETTLE_EPSILON_PX) {
                val snapConsumed = scrollBy(snapDelta.toFloat())
                check(snapConsumed.isFinite())
            }
        }
        return 0f
    }

    private suspend fun ScrollScope.performDirectSnapOrCoast(
        physics: ScrollPhysicsSurface,
        info: ParchmentLayoutInfo,
        launch: SnapDirectLaunch,
    ): Float {
        val options = SnapDeltaOptions(config.layoutDirection, launch.isCircular)
        val snapDelta =
            computeSnapDelta(info, config.alignment, launch.projectedDelta, config.maxCellsPerFling, options)
        val policy = config.magneticPolicy
        return if (policy != null) {
            val evaluated = policy.evaluateTarget(launch.projectedDelta, snapDelta, launch.initialVelocity)
            val withinCapture = policy.shouldCapture(snapDelta - launch.projectedDelta, launch.initialVelocity)
            val captured = evaluated == snapDelta && withinCapture
            when {
                captured && abs(snapDelta) >= SNAP_SETTLE_EPSILON_PX ->
                    settleToTarget(
                        physics = physics,
                        targetDelta = snapDelta,
                        initialVelocity = launch.initialVelocity,
                        densityDpi = config.densityDpi,
                        initialStartNanos = launch.initialStartNanos,
                    )
                !captured && abs(launch.projectedDelta) >= SNAP_SETTLE_EPSILON_PX ->
                    coastSpline(physics, launch.initialVelocity, config.densityDpi, launch.initialStartNanos)
                else -> boundaryResidualVelocity(state, launch.initialVelocity)
            }
        } else if (abs(snapDelta) >= SNAP_SETTLE_EPSILON_PX) {
            settleToTarget(physics, snapDelta, launch.initialVelocity, config.densityDpi, launch.initialStartNanos)
        } else {
            boundaryResidualVelocity(state, launch.initialVelocity)
        }
    }
}

/** Remembers a Parchment [FlingBehavior] snapping settled flings onto [alignment] via `ScrollPhysics`. */
@Composable
public fun rememberParchmentSnapFlingBehavior(
    state: ParchmentState,
    alignment: SnapAlignment = SnapAlignment(SNAP_CENTER_FRACTION, SNAP_CENTER_FRACTION),
    maxCellsPerFling: Int = 0,
    magneticPolicy: ParchmentMagneticSnapPolicy? = null,
): FlingBehavior {
    val density = LocalDensity.current
    val densityDpi = density.density * DEFAULT_SNAP_DENSITY_DPI
    val layoutDirection = LocalLayoutDirection.current
    return remember(state, alignment, maxCellsPerFling, densityDpi, magneticPolicy, layoutDirection) {
        val config =
            SnapFlingConfig(
                alignment = alignment,
                maxCellsPerFling = maxCellsPerFling,
                densityDpi = densityDpi,
                magneticPolicy = magneticPolicy,
                layoutDirection = layoutDirection,
                explicitCircular = null,
            )
        ParchmentSnapFlingBehavior(state, config)
    }
}
