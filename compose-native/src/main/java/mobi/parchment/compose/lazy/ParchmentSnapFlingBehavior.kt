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
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.CarouselPageSource
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.CriticalSpringDriver
import mobi.parchment.compose.lazy.internal.core.IndexedExtentSource
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.core.ViewportItemMetrics
import mobi.parchment.compose.lazy.internal.layout.PhysicsLoopOptions
import mobi.parchment.compose.lazy.internal.layout.PhysicsLoopResult
import mobi.parchment.compose.lazy.internal.layout.SNAP_CENTER_FRACTION
import mobi.parchment.compose.lazy.internal.layout.SNAP_SETTLE_EPSILON_PX
import mobi.parchment.compose.lazy.internal.layout.SnapAxisMetrics
import mobi.parchment.compose.lazy.internal.layout.SnapDeltaOptions
import mobi.parchment.compose.lazy.internal.layout.SnapFlingConfig
import mobi.parchment.compose.lazy.internal.layout.boundaryResidualVelocity
import mobi.parchment.compose.lazy.internal.layout.coastSpline
import mobi.parchment.compose.lazy.internal.layout.computeSnapDelta
import mobi.parchment.compose.lazy.internal.layout.drivePhysicsLoop
import mobi.parchment.compose.lazy.internal.layout.isJumpStalled
import mobi.parchment.compose.lazy.internal.layout.projectCoastDistance
import mobi.parchment.compose.lazy.internal.layout.remainingVelocityOnJumpStall
import mobi.parchment.compose.lazy.internal.layout.settleToTarget
import mobi.parchment.engine.ScrollPhysicsEngine
import mobi.parchment.widget.adapterview.SnapAlignment
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.hypot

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
        densityDpi: Float = CriticalSpringDriver.DEFAULT_SNAP_DENSITY_DPI,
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
        densityDpi: Float = CriticalSpringDriver.DEFAULT_SNAP_DENSITY_DPI,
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
        densityDpi: Float = CriticalSpringDriver.DEFAULT_SNAP_DENSITY_DPI,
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

    /**
     * Creates a critically damped snap [FlingBehavior] with explicit [isCircular] wrapping
     * behavior and [layoutDirection].
     *
     * @param state Hoisted [ParchmentState] owning the layout scroll offset.
     * @param alignment Target [SnapAlignment] reading line.
     * @param maxCellsPerFling Maximum item steps allowed per fling (`0` for unbounded).
     * @param densityDpi Display density in DPI used for fling physics scaling.
     * @param isCircular Whether circular wrap snapping is explicitly enabled or disabled.
     * @param layoutDirection Layout direction used to orient horizontal snap deltas.
     */
    public constructor(
        state: ParchmentState,
        alignment: SnapAlignment = SnapAlignment(SNAP_CENTER_FRACTION, SNAP_CENTER_FRACTION),
        maxCellsPerFling: Int = 0,
        densityDpi: Float = CriticalSpringDriver.DEFAULT_SNAP_DENSITY_DPI,
        isCircular: Boolean,
        layoutDirection: LayoutDirection,
    ) : this(
        state = state,
        config =
            SnapFlingConfig(
                alignment = alignment,
                maxCellsPerFling = maxCellsPerFling,
                densityDpi = densityDpi,
                magneticPolicy = null,
                layoutDirection = layoutDirection,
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
        val effectiveCircular = config.explicitCircular ?: (state.targetResolver?.isCircular == true)
        val physics = ScrollPhysicsEngine()
        val projectedDelta = projectCoastDistance(physics, initialVelocity, config.densityDpi)
        val viewportMain = ViewportItemMetrics.viewportMainExtent(info)
        val shouldCoast =
            config.maxCellsPerFling == 0 && viewportMain > 0 && abs(projectedDelta) > viewportMain.toDouble()
        return if (shouldCoast) {
            val launch = SnapCoastLaunch(initialVelocity, projectedDelta, viewportMain, effectiveCircular)
            performUnboundedCoastAndSnap(physics, info, launch)
        } else {
            val launch =
                SnapDirectLaunch(
                    initialVelocity,
                    projectedDelta,
                    effectiveCircular,
                    CriticalSpringDriver.NO_FRAME_NANOS,
                )
            performDirectSnapOrCoast(physics, info, launch)
        }
    }

    private suspend fun ScrollScope.performUnboundedCoastAndSnap(
        physics: ScrollPhysicsEngine,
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
                                launch.initialVelocity.toDouble(),
                                friction,
                                config.densityDpi,
                                startNanos,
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
        physics: ScrollPhysicsEngine,
        initialInfo: ParchmentLayoutInfo,
        launch: SnapCoastLaunch,
        coastResult: PhysicsLoopResult,
    ): Float {
        val latestInfo = state.layoutInfo
        return when {
            coastResult.stalled || latestInfo.visibleItemsInfo.isEmpty() -> coastResult.remainingVelocity
            latestInfo === initialInfo -> {
                if (physics.isFinished) {
                    0f
                } else {
                    val options = PhysicsLoopOptions(initialDelivered = coastResult.delivered)
                    drivePhysicsLoop(physics, options).remainingVelocity
                }
            }
            else -> {
                val remainingCoast = if (physics.isFinished) 0.0 else launch.projectedDelta - coastResult.delivered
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
            val options =
                SnapDeltaOptions(
                    layoutDirection = config.layoutDirection,
                    isCircular = launch.isCircular,
                    targetResolver = state.targetResolver,
                    currentScrollOffset = state.scrollOffsetPixels,
                )
            val snapDelta = computeSnapDelta(latestInfo, config.alignment, 0.0, 0, options)
            if (abs(snapDelta) >= SNAP_SETTLE_EPSILON_PX) {
                val snapConsumed = scrollBy(snapDelta.toFloat())
                check(snapConsumed.isFinite())
            }
        }
        return 0f
    }

    private suspend fun ScrollScope.performDirectSnapOrCoast(
        physics: ScrollPhysicsEngine,
        info: ParchmentLayoutInfo,
        launch: SnapDirectLaunch,
    ): Float {
        val options =
            SnapDeltaOptions(
                layoutDirection = config.layoutDirection,
                isCircular = launch.isCircular,
                targetResolver = state.targetResolver,
                currentScrollOffset = state.scrollOffsetPixels,
            )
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
    val densityDpi = density.density * CriticalSpringDriver.DEFAULT_SNAP_DENSITY_DPI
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

/**
 * Smoothly animates [state] to align [itemIndex] with [alignment] when the user taps this item
 * within touch slop without stealing drag or scroll gestures from parent or child handlers.
 *
 * @param state Hoisted [ParchmentState] driving the enclosing native Parchment lazy layout.
 * @param itemIndex Zero-based index of the item to bring into [alignment] on tap.
 * @param alignment Target [SnapAlignment] reading line (defaults to [SnapAlignment.CENTER]).
 * @param enabled Whether tap-to-focus gesture detection is active.
 * @return A [Modifier] attaching the tap-to-focus pointer observer node.
 */
public fun Modifier.parchmentTapToFocus(
    state: ParchmentState,
    itemIndex: Int,
    alignment: SnapAlignment = SnapAlignment.CENTER,
    enabled: Boolean = true,
): Modifier {
    require(itemIndex >= 0) { "itemIndex must be nonnegative." }
    return this.then(ParchmentTapToFocusElement(state, itemIndex, alignment, enabled, triggerOnFocus = false))
}

/**
 * Smoothly animates [state] to align [itemIndex] with [alignment] whenever this item gains
 * Compose focus (for example via Android TV D-pad or keyboard traversal), acting as the
 * focus-driven sibling to [parchmentTapToFocus].
 *
 * @param state Hoisted [ParchmentState] driving the enclosing native Parchment lazy layout.
 * @param itemIndex Zero-based index of the item to bring into [alignment] on focus.
 * @param alignment Target [SnapAlignment] reading line (defaults to [SnapAlignment.CENTER]).
 * @param enabled Whether focus-to-align scrolling is active.
 * @return A [Modifier] attaching the focus-to-align observer node.
 */
public fun Modifier.parchmentFocusToAlign(
    state: ParchmentState,
    itemIndex: Int,
    alignment: SnapAlignment = SnapAlignment.CENTER,
    enabled: Boolean = true,
): Modifier {
    require(itemIndex >= 0) { "itemIndex must be nonnegative." }
    return this.then(ParchmentTapToFocusElement(state, itemIndex, alignment, enabled, triggerOnFocus = true))
}

internal fun computeTapToFocusDelta(
    state: ParchmentState,
    itemIndex: Int,
    alignment: SnapAlignment,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): Double? {
    val info = state.layoutInfo
    val viewportMain = ViewportItemMetrics.viewportMainExtent(info)
    val rawDelta =
        if (viewportMain <= 0) {
            null
        } else {
            val paddedExtent = (viewportMain - info.beforeContentPadding - info.afterContentPadding).coerceAtLeast(1)
            val mirrored =
                CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, layoutDirection)
            val metrics = SnapAxisMetrics(info, alignment, viewportMain, paddedExtent, mirrored)
            val visibleItem = info.findVisibleItem(itemIndex)
            if (visibleItem != null) {
                metrics.deltaToAlign(visibleItem)
            } else {
                resolveOffscreenFocusDelta(state, info, itemIndex, alignment, paddedExtent)
            }
        }
    return rawDelta?.let { clampFocusDeltaToScrollBounds(state, it) }
}

private fun resolveOffscreenFocusDelta(
    state: ParchmentState,
    info: ParchmentLayoutInfo,
    itemIndex: Int,
    alignment: SnapAlignment,
    paddedExtent: Int,
): Double? {
    val resolver = state.targetResolver ?: return null
    val edgeFromPadding =
        if (resolver is CarouselPageSource && resolver.usesFocalAlignment) {
            0
        } else {
            val refExtent = resolveOffscreenRefExtent(resolver, info, itemIndex, paddedExtent)
            val alignedEdge = CriticalSpringDriver.alignedStart(alignment, paddedExtent, refExtent.toLong())
            (-alignedEdge).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        }
    val targetOffset = resolver.scrollOffsetForItem(itemIndex, edgeFromPadding)
    return targetOffset?.let { (it - state.scrollOffsetPixels).toDouble() }
}

private fun resolveOffscreenRefExtent(
    resolver: ScrollTargetResolver,
    info: ParchmentLayoutInfo,
    itemIndex: Int,
    paddedExtent: Int,
): Int {
    val indexedExtent = (resolver as? IndexedExtentSource)?.estimatedItemExtent(itemIndex)
    val firstVisible = info.visibleItemsInfo.firstOrNull()
    return when {
        indexedExtent != null -> indexedExtent
        firstVisible == null -> paddedExtent
        info.orientation == Orientation.Vertical -> firstVisible.size.height
        else -> firstVisible.size.width
    }
}

private fun clampFocusDeltaToScrollBounds(
    state: ParchmentState,
    rawDelta: Double,
): Double {
    if (!rawDelta.isFinite() || state.scrollEngine.host == null) return rawDelta
    val minDelta = (-state.scrollOffsetPixels).toDouble()
    val maxDelta = (state.scrollEngine.maximum - state.scrollOffsetPixels).toDouble()
    return rawDelta.coerceIn(minDelta, maxDelta)
}

internal suspend fun animateTapToFocus(
    state: ParchmentState,
    itemIndex: Int,
    alignment: SnapAlignment,
    densityDpi: Float,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
) {
    val delta = computeTapToFocusDelta(state, itemIndex, alignment, layoutDirection)
    if (delta != null && abs(delta) >= SNAP_SETTLE_EPSILON_PX) {
        val physics = ScrollPhysicsEngine()
        state.scroll {
            val residual = settleToTarget(physics, delta, 0f, densityDpi)
            check(residual.isFinite())
        }
    } else if (delta == null && state.targetResolver != null) {
        state.animateScrollToItem(itemIndex)
    }
}

private class ParchmentTapToFocusElement(
    private val state: ParchmentState,
    private val itemIndex: Int,
    private val alignment: SnapAlignment,
    private val enabled: Boolean,
    private val triggerOnFocus: Boolean = false,
) : ModifierNodeElement<ParchmentTapToFocusNode>() {
    override fun create(): ParchmentTapToFocusNode =
        ParchmentTapToFocusNode(
            state = state,
            itemIndex = itemIndex,
            alignment = alignment,
            enabled = enabled,
            triggerOnFocus = triggerOnFocus,
        )

    override fun update(node: ParchmentTapToFocusNode) {
        node.updateTarget(state, itemIndex, alignment, enabled, triggerOnFocus)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = if (triggerOnFocus) "parchmentFocusToAlign" else "parchmentTapToFocus"
        properties["itemIndex"] = itemIndex
        properties["alignment"] = alignment
        properties["enabled"] = enabled
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentTapToFocusElement &&
            state == other.state &&
            itemIndex == other.itemIndex &&
            alignment == other.alignment &&
            enabled == other.enabled &&
            triggerOnFocus == other.triggerOnFocus
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = HASH_MULTIPLIER * result + itemIndex
        result = HASH_MULTIPLIER * result + alignment.hashCode()
        result = HASH_MULTIPLIER * result + enabled.hashCode()
        return HASH_MULTIPLIER * result + triggerOnFocus.hashCode()
    }
}

private class ParchmentTapToFocusNode(
    private var state: ParchmentState,
    private var itemIndex: Int,
    private var alignment: SnapAlignment,
    private var enabled: Boolean,
    private var triggerOnFocus: Boolean,
) : Modifier.Node(),
    PointerInputModifierNode,
    FocusEventModifierNode,
    CompositionLocalConsumerModifierNode {
    private var trackedPointerId: PointerId? = null
    private var downPosition: Offset = Offset.Zero
    private var slopExceeded: Boolean = false
    private var wasFocused: Boolean = false
    private var focusJob: Job? = null

    fun updateTarget(
        nextState: ParchmentState,
        nextItemIndex: Int,
        nextAlignment: SnapAlignment,
        nextEnabled: Boolean,
        nextTriggerOnFocus: Boolean,
    ) {
        state = nextState
        itemIndex = nextItemIndex
        alignment = nextAlignment
        enabled = nextEnabled
        triggerOnFocus = nextTriggerOnFocus
        if (!nextEnabled) {
            trackedPointerId = null
            slopExceeded = false
            focusJob?.cancel()
            focusJob = null
        }
    }

    override fun onFocusEvent(focusState: FocusState) {
        val focused = focusState.isFocused || focusState.hasFocus
        val alignEnabled = triggerOnFocus && enabled
        if (alignEnabled && focused && !wasFocused) {
            launchTapToFocus()
        }
        wasFocused = focused
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (triggerOnFocus || pass != PointerEventPass.Main || !enabled) return
        val activeId = trackedPointerId
        if (activeId == null) {
            beginTrackingDown(pointerEvent)
        } else {
            updateTrackedPointer(pointerEvent, activeId, bounds)
        }
    }

    private fun beginTrackingDown(pointerEvent: PointerEvent) {
        val down = pointerEvent.changes.singleOrNull()
        val freshDown = down != null && down.pressed && !down.previousPressed
        if (freshDown && !down.isConsumed) {
            trackedPointerId = down.id
            downPosition = down.position
            slopExceeded = false
        }
    }

    private fun updateTrackedPointer(
        pointerEvent: PointerEvent,
        activeId: PointerId,
        bounds: IntSize,
    ) {
        val changes = pointerEvent.changes
        val tracked = changes.firstOrNull { it.id == activeId }
        val touchSlop = currentValueOf(LocalViewConfiguration).touchSlop
        val invalidated = tracked == null || tracked.isConsumed || changes.size > 1
        if (invalidated) {
            trackedPointerId = null
            slopExceeded = true
            return
        }
        val dist = hypot(tracked.position.x - downPosition.x, tracked.position.y - downPosition.y)
        if (tracked.pressed) {
            if (dist > touchSlop) {
                trackedPointerId = null
                slopExceeded = true
            }
        } else {
            val inside =
                tracked.position.x in 0f..bounds.width.toFloat() &&
                    tracked.position.y in 0f..bounds.height.toFloat()
            trackedPointerId = null
            if (!slopExceeded && dist <= touchSlop && inside) {
                launchTapToFocus()
            }
        }
    }

    override fun onCancelPointerInput() {
        trackedPointerId = null
        slopExceeded = false
    }

    override fun onDetach() {
        trackedPointerId = null
        slopExceeded = false
        wasFocused = false
        focusJob?.cancel()
        focusJob = null
    }

    private fun launchTapToFocus() {
        val densityDpi = requireDensity().density * CriticalSpringDriver.DEFAULT_SNAP_DENSITY_DPI
        val layoutDirection = requireLayoutDirection()
        val targetState = state
        val targetIndex = itemIndex
        val targetAlignment = alignment
        focusJob?.cancel()
        focusJob =
            coroutineScope.launch {
                animateTapToFocus(targetState, targetIndex, targetAlignment, densityDpi, layoutDirection)
            }
    }
}
