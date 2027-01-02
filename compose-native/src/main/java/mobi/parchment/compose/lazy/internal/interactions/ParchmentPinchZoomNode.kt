// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.interactions

import android.content.res.Resources
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.CriticalSpringDriver
import mobi.parchment.compose.lazy.internal.core.ParchmentA11y
import mobi.parchment.compose.lazy.internal.core.PendingScrollTarget
import mobi.parchment.compose.lazy.internal.core.discardRestore
import mobi.parchment.engine.ScrollPhysicsEngine
import kotlin.math.abs
import kotlin.math.hypot
import mobi.parchment.compose.lazy.library.R as NativeR

private const val ACTION_ZOOM_IN = "Zoom in"
private const val ACTION_ZOOM_OUT = "Zoom out"
private const val HALF = 0.5f
private const val MIN_PINCH_SPAN_PX = 1f
private const val SETTLE_EPSILON = 0.001f
private const val SPRING_SCALE_UNIT = 1_000.0

internal class PinchFocalAnchor(
    val key: Long,
    val index: Int,
    val edgeFromPadding: Int,
)

internal fun findPinchFocalAnchor(
    info: ParchmentLayoutInfo,
    centroidX: Float,
    centroidY: Float,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): PinchFocalAnchor? {
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return null
    var matched: ParchmentItemInfo? = null
    var nearest: ParchmentItemInfo = visible[0]
    var nearestDistSq = Float.POSITIVE_INFINITY
    for (index in visible.indices) {
        val item = visible[index]
        val left = item.offset.x.toFloat()
        val top = item.offset.y.toFloat()
        val right = left + item.size.width.toFloat()
        val bottom = top + item.size.height.toFloat()
        if (centroidX in left..right && centroidY in top..bottom) {
            matched = item
            break
        }
        val dx = left + item.size.width.toFloat() * HALF - centroidX
        val dy = top + item.size.height.toFloat() * HALF - centroidY
        val distSq = dx * dx + dy * dy
        if (distSq < nearestDistSq) {
            nearestDistSq = distSq
            nearest = item
        }
    }
    val chosen = matched ?: nearest
    val edge = computeLogicalEdge(info, chosen, layoutDirection)
    return PinchFocalAnchor(key = chosen.key, index = chosen.index, edgeFromPadding = edge)
}

internal fun lockFocalAnchor(
    state: ParchmentState,
    focal: PinchFocalAnchor,
) {
    val resolvedIndex =
        state.targetResolver
            ?.indexForKey(focal.key)
            ?.takeIf { it >= 0 }
            ?: focal.index
    state.discardRestore()
    state.anchor = ParchmentAnchor(focal.key, resolvedIndex, focal.edgeFromPadding)
    state.pendingTarget = PendingScrollTarget(resolvedIndex, -focal.edgeFromPadding)
}

internal fun buildPinchZoomAccessibilityActions(
    state: ParchmentState,
    zoomState: ParchmentPinchZoomState,
    layoutDirection: LayoutDirection,
    onTierChanged: ((Int) -> Unit)?,
    resources: Resources? = null,
): List<CustomAccessibilityAction> {
    val actions = ArrayList<CustomAccessibilityAction>(2)
    if (zoomState.canZoomIn) {
        val label = ParchmentA11y.string(resources, NativeR.string.parchment_compose_zoom_in, ACTION_ZOOM_IN)
        actions.add(
            CustomAccessibilityAction(label) {
                applyAccessibilityZoom(state, zoomState, layoutDirection, zoomIn = true, onTierChanged = onTierChanged)
            },
        )
    }
    if (zoomState.canZoomOut) {
        val label = ParchmentA11y.string(resources, NativeR.string.parchment_compose_zoom_out, ACTION_ZOOM_OUT)
        actions.add(
            CustomAccessibilityAction(label) {
                applyAccessibilityZoom(state, zoomState, layoutDirection, zoomIn = false, onTierChanged = onTierChanged)
            },
        )
    }
    return actions
}

private const val PINCH_HASH_MULTIPLIER = 31

internal class PinchZoomElement(
    private val state: ParchmentState,
    private val zoomState: ParchmentPinchZoomState,
    private val enabled: Boolean,
    private val onTierChanged: ((Int) -> Unit)?,
) : ModifierNodeElement<PinchZoomNode>() {
    override fun create(): PinchZoomNode = PinchZoomNode(state, zoomState, enabled, onTierChanged)

    override fun update(node: PinchZoomNode) {
        node.updateTarget(state, zoomState, enabled, onTierChanged)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentPinchToZoom"
        properties["enabled"] = enabled
        properties["columnCount"] = zoomState.columnCount
        properties["columnTiers"] = zoomState.columnTiers
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PinchZoomElement) return false
        return state == other.state &&
            zoomState == other.zoomState &&
            enabled == other.enabled &&
            onTierChanged == other.onTierChanged
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = PINCH_HASH_MULTIPLIER * result + zoomState.hashCode()
        result = PINCH_HASH_MULTIPLIER * result + enabled.hashCode()
        result = PINCH_HASH_MULTIPLIER * result + (onTierChanged?.hashCode() ?: 0)
        return result
    }
}

internal class PinchZoomNode(
    private var state: ParchmentState,
    private var zoomState: ParchmentPinchZoomState,
    private var enabled: Boolean,
    private var onTierChanged: ((Int) -> Unit)?,
) : Modifier.Node(),
    PointerInputModifierNode,
    LayoutModifierNode,
    SemanticsModifierNode,
    CompositionLocalConsumerModifierNode {
    private var trackingPinch: Boolean = false
    private var lastSpanPx: Float = 0f
    private var lastPressedCount: Int = 0
    private var activeFocal: PinchFocalAnchor? = null
    private var settleJob: Job? = null

    fun updateTarget(
        nextState: ParchmentState,
        nextZoomState: ParchmentPinchZoomState,
        nextEnabled: Boolean,
        nextOnTierChanged: ((Int) -> Unit)?,
    ) {
        val stateChanged = state !== nextState || zoomState !== nextZoomState
        val enabledChanged = enabled != nextEnabled
        val callbackChanged = onTierChanged !== nextOnTierChanged
        if (stateChanged || !nextEnabled) resetPinch()
        state = nextState
        zoomState = nextZoomState
        enabled = nextEnabled
        onTierChanged = nextOnTierChanged
        val placementChanged = stateChanged || enabledChanged
        val semanticsChanged = placementChanged || callbackChanged
        if (isAttached && placementChanged) {
            invalidatePlacement()
        }
        if (isAttached && semanticsChanged) {
            invalidateSemantics()
        }
    }

    override fun onDetach() = resetPinch()

    private fun resetPinch() {
        settleJob?.cancel()
        settleJob = null
        if (trackingPinch || zoomState.isPinching || zoomState.visualScale != 1f) {
            trackingPinch = false
            lastSpanPx = 0f
            lastPressedCount = 0
            activeFocal = null
            zoomState.finishSettle()
        }
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Initial) return
        if (!enabled) {
            if (trackingPinch) finishActivePinch()
            return
        }
        val changes = pointerEvent.changes
        var pressedCount = 0
        var sumX = 0f
        var sumY = 0f
        for (index in changes.indices) {
            val change = changes[index]
            if (change.pressed) {
                pressedCount++
                sumX += change.position.x
                sumY += change.position.y
            }
        }
        if (pressedCount >= 2) {
            handleMultiTouch(changes, pressedCount, sumX, sumY, bounds)
        } else if (trackingPinch) {
            finishActivePinch()
        }
    }

    override fun onCancelPointerInput() {
        if (trackingPinch) {
            finishActivePinch()
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val scale = if (reducedMotion) 1f else zoomState.visualScale
                if (scale != 1f) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(zoomState.pivotFractionX, zoomState.pivotFractionY)
                }
            }
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        if (!enabled) return
        val direction = if (isAttached) requireLayoutDirection() else LayoutDirection.Ltr
        val resources = if (isAttached) currentValueOf(LocalContext).resources else null
        val actions = buildPinchZoomAccessibilityActions(state, zoomState, direction, onTierChanged, resources)
        if (actions.isNotEmpty()) {
            customActions = actions
        }
    }

    private val reducedMotion: Boolean
        get() = isAttached && coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f

    private fun handleMultiTouch(
        changes: List<PointerInputChange>,
        pressedCount: Int,
        sumX: Float,
        sumY: Float,
        bounds: IntSize,
    ) {
        val centroidX = sumX / pressedCount.toFloat()
        val centroidY = sumY / pressedCount.toFloat()
        var spanSum = 0f
        for (index in changes.indices) {
            val change = changes[index]
            if (change.pressed) {
                spanSum += hypot(change.position.x - centroidX, change.position.y - centroidY)
                change.consume()
            }
        }
        val span = spanSum / pressedCount.toFloat()
        val pivotX = if (bounds.width > 0) centroidX / bounds.width.toFloat() else HALF
        val pivotY = if (bounds.height > 0) centroidY / bounds.height.toFloat() else HALF
        if (!trackingPinch) {
            settleJob?.cancel()
            settleJob = null
            trackingPinch = true
            lastSpanPx = span
            lastPressedCount = pressedCount
            val direction = if (isAttached) requireLayoutDirection() else LayoutDirection.Ltr
            activeFocal = findPinchFocalAnchor(state.layoutInfo, centroidX, centroidY, direction)
            zoomState.beginPinch(activeFocal?.key, pivotX, pivotY)
            return
        }
        if (pressedCount != lastPressedCount) {
            lastPressedCount = pressedCount
            lastSpanPx = span
            return
        }
        val validScale = lastSpanPx > MIN_PINCH_SPAN_PX && span > MIN_PINCH_SPAN_PX
        val scaleFactor = if (validScale) span / lastSpanPx else 1f
        lastSpanPx = span
        if (validScale && zoomState.updatePinchScale(scaleFactor, pivotX, pivotY, reducedMotion)) {
            val focal = activeFocal
            if (focal != null) {
                lockFocalAnchor(state, focal)
            }
            onTierChanged?.invoke(zoomState.columnCount)
        }
    }

    private fun finishActivePinch() {
        trackingPinch = false
        lastSpanPx = 0f
        lastPressedCount = 0
        activeFocal = null
        val startScale = zoomState.visualScale
        val startProgress = zoomState.zoomProgress
        val targetProgress = zoomState.tierIndex.toFloat()
        val alreadyRested =
            abs(startScale - 1f) < SETTLE_EPSILON &&
                abs(startProgress - targetProgress) < SETTLE_EPSILON
        if (reducedMotion || alreadyRested || !isAttached) {
            zoomState.endPinch(settleImmediately = true)
            return
        }
        zoomState.endPinch(settleImmediately = false)
        val densityDpi = requireDensity().density * CriticalSpringDriver.DEFAULT_SNAP_DENSITY_DPI
        val targetState = zoomState
        settleJob?.cancel()
        settleJob =
            coroutineScope.launch {
                animatePinchSettle(targetState, startScale, startProgress, targetProgress, densityDpi)
            }
    }
}

private fun applyAccessibilityZoom(
    state: ParchmentState,
    zoomState: ParchmentPinchZoomState,
    layoutDirection: LayoutDirection,
    zoomIn: Boolean,
    onTierChanged: ((Int) -> Unit)?,
): Boolean {
    val info = state.layoutInfo
    val centerX = info.viewportSize.width.toFloat() * HALF
    val centerY = info.viewportSize.height.toFloat() * HALF
    val focal = findPinchFocalAnchor(info, centerX, centerY, layoutDirection)
    val changed = if (zoomIn) zoomState.zoomIn() else zoomState.zoomOut()
    if (changed) {
        if (focal != null) {
            lockFocalAnchor(state, focal)
        }
        onTierChanged?.invoke(zoomState.columnCount)
    }
    return changed
}

private fun computeLogicalEdge(
    info: ParchmentLayoutInfo,
    item: ParchmentItemInfo,
    layoutDirection: LayoutDirection,
): Int {
    val logicalMain =
        if (info.orientation == Orientation.Vertical) {
            if (info.reverseLayout) {
                info.viewportSize.height - item.offset.y - item.size.height
            } else {
                item.offset.y
            }
        } else {
            val mirrored = (layoutDirection == LayoutDirection.Rtl) xor info.reverseLayout
            if (mirrored) {
                info.viewportSize.width - item.offset.x - item.size.width
            } else {
                item.offset.x
            }
        }
    return logicalMain - info.beforeContentPadding
}

private suspend fun animatePinchSettle(
    zoomState: ParchmentPinchZoomState,
    startScale: Float,
    startProgress: Float,
    targetProgress: Float,
    densityDpi: Float,
) {
    val physics = ScrollPhysicsEngine()
    val startDisplacement = (startScale - 1f).toDouble() * SPRING_SCALE_UNIT
    val omega = ScrollPhysicsEngine.chooseSnapOmega(abs(startDisplacement), 0.0, densityDpi)
    var started = false
    try {
        while (!started || !physics.isFinished) {
            val frameNanos = withFrameNanos { it }
            if (!started) {
                val leadNanos = CriticalSpringDriver.computeInitialFrameLeadNanos(frameNanos)
                physics.startCriticalSpring(startDisplacement, 0.0, 0.0, omega, leadNanos)
                started = true
            }
            val active = physics.step(frameNanos)
            val currentDisp = physics.currentOffset()
            val nextScale = 1f + (currentDisp / SPRING_SCALE_UNIT).toFloat()
            val fraction =
                if (startDisplacement != 0.0) {
                    (1.0 - currentDisp / startDisplacement).coerceIn(0.0, 1.0).toFloat()
                } else {
                    1f
                }
            val nextProgress = startProgress + (targetProgress - startProgress) * fraction
            zoomState.applySettlingScale(nextScale, nextProgress)
            if (!active) break
        }
    } finally {
        if (!zoomState.isPinching) zoomState.finishSettle()
    }
}
