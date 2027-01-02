// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.testing

import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CompletableDeferred
import java.lang.reflect.Proxy

private const val DEFAULT_FAKE_FRAME_STEP_NANOS = 16_000_000L

/** Reusable [SaverScope] allowing every value in state restoration unit tests. */
internal object AlwaysAllowSaverScope : SaverScope {
    override fun canBeSaved(value: Any): Boolean = true
}

/** Reusable [Remeasurement] counting [forceRemeasure] invocations with an optional callback. */
internal class FakeRemeasurement(
    private val onForceRemeasure: (() -> Unit)? = null,
) : Remeasurement {
    var remeasureCount: Int = 0
        private set

    override fun forceRemeasure() {
        remeasureCount++
        onForceRemeasure?.invoke()
    }
}

/**
 * Deterministic [MonotonicFrameClock] supporting fixed-step progression, explicit frame-time queues,
 * and manual waiter stepping for suspended animation or auto-play tests.
 */
internal class FakeMonotonicFrameClock(
    private val stepNanos: Long = DEFAULT_FAKE_FRAME_STEP_NANOS,
    initialNanos: Long = 0L,
    private val advanceBeforeFrame: Boolean = false,
    private val manualStepping: Boolean = false,
    private val onFrameIndex: ((Int) -> Unit)? = null,
) : MonotonicFrameClock {
    private var nowNanos: Long = initialNanos
    private val queuedTimes = ArrayDeque<Long>()
    private val waiters = ArrayDeque<CompletableDeferred<Long>>()
    private val firstRequest = CompletableDeferred<Unit>()

    var frameCount: Int = 0
        private set

    fun enqueueFrames(vararg frameTimesNanos: Long) {
        frameTimesNanos.forEach { queuedTimes.addLast(it) }
    }

    fun resetCounter() {
        frameCount = 0
    }

    suspend fun awaitFirstFrameRequest() {
        firstRequest.await()
    }

    fun step(deltaNanos: Long = stepNanos): Boolean {
        if (waiters.isEmpty()) return false
        val frameTime = if (queuedTimes.isNotEmpty()) queuedTimes.removeFirst() else nowNanos + deltaNanos
        nowNanos = frameTime
        val batch = waiters.toList()
        waiters.clear()
        for (waiter in batch) {
            if (!waiter.isCancelled) check(waiter.complete(frameTime) || waiter.isCancelled)
        }
        return true
    }

    fun advanceFrames(
        count: Int,
        deltaNanos: Long = stepNanos,
    ) {
        repeat(count) { if (!step(deltaNanos)) return }
    }

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        firstRequest.complete(Unit)
        if (manualStepping) {
            val waiter = CompletableDeferred<Long>()
            waiters.addLast(waiter)
            val frameTime = waiter.await()
            frameCount++
            onFrameIndex?.invoke(frameCount)
            return onFrame(frameTime)
        }
        val frameTime = nextFrameTime()
        frameCount++
        onFrameIndex?.invoke(frameCount)
        return onFrame(frameTime)
    }

    private fun nextFrameTime(): Long {
        if (queuedTimes.isNotEmpty()) {
            nowNanos = queuedTimes.removeFirst()
            return nowNanos
        }
        return if (advanceBeforeFrame) {
            nowNanos += stepNanos
            nowNanos
        } else {
            val current = nowNanos
            nowNanos += stepNanos
            current
        }
    }
}

/** Recording [Placeable] capturing placement coordinates, z-index, and graphics layer blocks. */
internal class FakePlaceable(
    width: Int,
    height: Int,
    override val parentData: Any? = null,
    private val onPlaceAt: ((IntOffset, Float, (GraphicsLayerScope.() -> Unit)?) -> Unit)? = null,
) : Placeable() {
    var placeCount: Int = 0
        private set
    private var lastOffset: IntOffset = IntOffset.Zero
    val placedAt: IntOffset?
        get() = if (placeCount > 0) lastOffset else null
    var zIndex: Float = Float.NaN
        private set
    var layerBlock: (GraphicsLayerScope.() -> Unit)? = null
        private set

    init {
        measurementConstraints = Constraints.fixed(width.coerceAtLeast(0), height.coerceAtLeast(0))
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        placeCount++
        lastOffset = position
        this.zIndex = zIndex
        this.layerBlock = layerBlock
        onPlaceAt?.invoke(position, zIndex, layerBlock)
    }
}

/** Configurable [Measurable] producing a [FakePlaceable] or delegating to [onMeasure]. */
internal class FakeMeasurable(
    private val width: Int = 0,
    private val height: Int = 0,
    override val parentData: Any? = null,
    private val onMeasure: ((Constraints) -> Placeable)? = null,
) : Measurable {
    override fun measure(constraints: Constraints): Placeable {
        val custom = onMeasure
        return custom?.invoke(constraints) ?: FakePlaceable(width, height, parentData)
    }

    override fun minIntrinsicWidth(height: Int): Int = width

    override fun maxIntrinsicWidth(height: Int): Int = width

    override fun minIntrinsicHeight(width: Int): Int = height

    override fun maxIntrinsicHeight(width: Int): Int = height
}

internal fun fakeMeasurableFor(placeable: Placeable): FakeMeasurable =
    FakeMeasurable(placeable.width, placeable.height, placeable.parentData) { placeable }

/** Returns a [FakeMeasurable] filling bounded width and honoring [preferredHeight] unless fixed. */
internal fun fakeFixedHeightMeasurable(
    preferredHeight: Int,
    parentData: Any? = null,
): FakeMeasurable =
    FakeMeasurable(height = preferredHeight, parentData = parentData) { constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val height =
            if (constraints.hasFixedHeight) {
                constraints.maxHeight
            } else {
                preferredHeight.coerceIn(constraints.minHeight, constraints.maxHeight)
            }
        FakePlaceable(width, height, parentData)
    }

/** Returns a [FakeMeasurable] sized along the primary scroll axis given by [vertical]. */
internal fun fakeAxisMeasurable(
    mainExtent: Int,
    vertical: Boolean,
    parentData: Any? = null,
): FakeMeasurable =
    FakeMeasurable(if (vertical) 0 else mainExtent, if (vertical) mainExtent else 0, parentData) { c ->
        val width =
            when {
                c.hasFixedWidth -> c.maxWidth
                !vertical -> mainExtent.coerceIn(c.minWidth, c.maxWidth)
                c.hasBoundedWidth -> c.maxWidth
                else -> c.minWidth
            }
        val height =
            when {
                c.hasFixedHeight -> c.maxHeight
                vertical -> mainExtent.coerceIn(c.minHeight, c.maxHeight)
                c.hasBoundedHeight -> c.maxHeight
                else -> c.minHeight
            }
        FakePlaceable(width, height, parentData)
    }

/** Minimal [Placeable.PlacementScope] for host-side layout tests. */
internal class FakePlacementScope(
    override val parentWidth: Int = 0,
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr,
) : Placeable.PlacementScope()

/** Reusable [MeasureScope] recording the most recent [MeasureResult] and delegating placement. */
internal class FakeMeasureScope(
    override val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    override val density: Float = 1f,
    override val fontScale: Float = 1f,
    override val isLookingAhead: Boolean = false,
    private val parentWidth: Int = 0,
) : MeasureScope {
    private val placementScope = FakePlacementScope(parentWidth, layoutDirection)
    var lastMeasureResult: MeasureResult? = null
        private set

    override fun layout(
        width: Int,
        height: Int,
        alignmentLines: Map<AlignmentLine, Int>,
        rulers: (RulerScope.() -> Unit)?,
        placementBlock: Placeable.PlacementScope.() -> Unit,
    ): MeasureResult {
        val result =
            object : MeasureResult {
                override val width: Int = width
                override val height: Int = height
                override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

                override fun placeChildren() {
                    placementScope.placementBlock()
                }
            }
        lastMeasureResult = result
        return result
    }
}

/** Creates a [LazyLayoutMeasureScope] backed by [delegate] whose `compose(index)` calls [onCompose]. */
internal fun fakeLazyLayoutMeasureScope(
    delegate: MeasureScope = FakeMeasureScope(),
    onCompose: (Int) -> List<Measurable>,
): LazyLayoutMeasureScope =
    Proxy.newProxyInstance(
        LazyLayoutMeasureScope::class.java.classLoader,
        arrayOf(LazyLayoutMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "compose" && safeArgs.size == 1 && safeArgs[0] is Int) {
            onCompose(safeArgs[0] as Int)
        } else {
            delegate.javaClass.getMethod(method.name, *method.parameterTypes).invoke(delegate, *safeArgs)
        }
    } as LazyLayoutMeasureScope

/** Creates a [SubcomposeMeasureScope] backed by [delegate] whose `subcompose` calls [onSubcompose]. */
internal fun fakeSubcomposeMeasureScope(
    delegate: MeasureScope = FakeMeasureScope(),
    onSubcompose: (Any?) -> List<Measurable>,
): SubcomposeMeasureScope =
    Proxy.newProxyInstance(
        SubcomposeMeasureScope::class.java.classLoader,
        arrayOf(SubcomposeMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "subcompose") {
            onSubcompose(safeArgs.firstOrNull())
        } else {
            delegate.javaClass.getMethod(method.name, *method.parameterTypes).invoke(delegate, *safeArgs)
        }
    } as SubcomposeMeasureScope

internal fun createFakeLazyMeasureScope(
    direction: LayoutDirection,
    heightForIndex: (Int) -> Int,
): LazyLayoutMeasureScope =
    fakeLazyLayoutMeasureScope(FakeMeasureScope(layoutDirection = direction, parentWidth = 1000)) { index ->
        listOf(fakeFixedHeightMeasurable(heightForIndex(index)))
    }

internal fun createFakeSubcomposeScope(
    placedPositions: MutableList<Pair<Int, Int>>,
    direction: LayoutDirection = LayoutDirection.Ltr,
): SubcomposeMeasureScope =
    fakeSubcomposeMeasureScope(FakeMeasureScope(layoutDirection = direction, parentWidth = 1000)) {
        listOf(
            FakeMeasurable { constraints ->
                val height = constraints.maxHeight
                FakePlaceable(constraints.maxWidth, height) { position, _, _ ->
                    check(placedPositions.add(position.y to height))
                }
            },
        )
    }

internal fun FakeMeasureScope.axisScope(
    vertical: Boolean,
    parentData: Any? = null,
    mainExtentForIndex: (Int) -> Int,
): LazyLayoutMeasureScope =
    fakeLazyLayoutMeasureScope(this) { index ->
        listOf(fakeAxisMeasurable(mainExtentForIndex(index), vertical, parentData))
    }

internal fun createCircularAxisMeasureScope(
    layoutDirection: LayoutDirection,
    vertical: Boolean,
    density: Float = 1f,
    parentData: Any? = null,
    mainExtentForIndex: (Int) -> Int,
): LazyLayoutMeasureScope =
    FakeMeasureScope(layoutDirection = layoutDirection, density = density, parentWidth = 1038)
        .axisScope(vertical, parentData, mainExtentForIndex)
