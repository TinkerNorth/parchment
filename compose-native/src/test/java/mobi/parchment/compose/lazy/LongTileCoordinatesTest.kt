// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.internal.focus.ItemElement
import mobi.parchment.compose.lazy.internal.layout.BaseParchmentLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

private const val BREADTH = 1024
private const val VIEWPORT = 1080
private const val PADDING = 36
private const val FAR_INDEX = 32_768

public class LongTileCoordinatesTest {
    @Test
    public fun densePeriodBeyondSignedIntOnlyMeasuresTheFirstVisibleTile() {
        val pattern = ParchmentPattern(listOf(GridPatternItemDefinition(0, 0, 64, 1)))
        TileHost(pattern, FAR_INDEX + 1, circular = true).use { host ->
            host.measure()
            assertEquals(listOf(0), host.measured.keys.toList())
            assertEquals(listOf(0), host.visible)
        }
    }

    @Test
    public fun distantPeriodDoesNotCreateASeamButLeadingPaddingCanExposeThePreviousTile() {
        for (axis in Orientation.entries) {
            val last =
                if (axis == Orientation.Vertical) {
                    GridPatternItemDefinition(16_383, 0, 1, 1)
                } else {
                    GridPatternItemDefinition(0, 16_383, 1, 1)
                }
            val pattern = ParchmentPattern(listOf(GridPatternItemDefinition(0, 0, 1, 1), last), axis)
            forEachPlacement { direction, reverse, clip ->
                TileHost(pattern, 258, true, direction, reverse, clip).use { host ->
                    host.measure()
                    val expected = if (clip) listOf(0) else listOf(257, 0)
                    assertEquals(expected, host.visible)
                    assertEquals(expected, host.measured.keys.toList())
                    host.jump(0, -128)
                    assertEquals(listOf(257, 0), host.visible)
                    host.jump(0, 0)
                    assertEquals(expected, host.visible)
                }
            }
        }
    }

    @Test
    public fun pinnedPatternItemsCannotWrapBackOverTheViewportAfterAJourneyOfFourBillionPixels() {
        for (axis in Orientation.entries) {
            val tile =
                if (axis == Orientation.Vertical) {
                    GridPatternItemDefinition(0, 0, 128, 1)
                } else {
                    GridPatternItemDefinition(0, 0, 1, 128)
                }
            verifyPins(ParchmentPattern(listOf(tile), axis))
        }
    }

    @Test
    public fun pinnedMasonryItemsRemainOutsideTheViewportInBothDirections() {
        verifyPins(null)
    }

    private fun forEachPlacement(check: (LayoutDirection, Boolean, Boolean) -> Unit) {
        for (direction in LayoutDirection.entries) {
            for (reverse in listOf(false, true)) {
                check(direction, reverse, false)
                check(direction, reverse, true)
            }
        }
    }

    private fun verifyPins(pattern: ParchmentPattern?) {
        forEachPlacement { direction, reverse, clip ->
            TileHost(pattern, FAR_INDEX + 1, false, direction, reverse, clip).use { host ->
                host.measure()
                host.pin(0)
                host.jump(FAR_INDEX)
                host.assertOutside(0, earlier = true)
                host.pin(FAR_INDEX)
                host.jump(0)
                host.assertOutside(FAR_INDEX, earlier = false)
            }
        }
    }
}

private class TileHost(
    pattern: ParchmentPattern?,
    count: Int,
    circular: Boolean,
    direction: LayoutDirection = LayoutDirection.Ltr,
    reverse: Boolean = false,
    clip: Boolean = true,
) : AutoCloseable {
    val measured = linkedMapOf<Int, TestFixedPlaceable>()
    private val state = ParchmentState()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val provider =
        derivedStateOf {
            PatternItemProvider.collect(state.pinnedItems) { items(count, key = { it.toLong() }) { } }
        }
    private val vertical = pattern == null || pattern.orientation == Orientation.Vertical
    private val mirrored = reverse xor (!vertical && direction == LayoutDirection.Rtl)
    private val measureScope = recordingScope(direction)
    private val controller: BaseParchmentLayoutController
    val visible: List<Int> get() = state.layoutInfo.visibleItemsInfo.map { it.index }

    init {
        val padding =
            if (vertical) {
                PaddingValues(top = PADDING.dp, bottom = PADDING.dp)
            } else {
                PaddingValues(start = PADDING.dp, end = PADDING.dp)
            }
        controller =
            if (pattern == null) {
                SpatialGridController(state, provider, scope, null).apply {
                    val config = SpatialGridConfig(true, ItemAspectRatios { 1f / 128 }, 1, 96, 0, 0)
                    sync(config, SpatialGridFlags(padding, reverse, clip, false, true))
                }
            } else {
                PatternLayoutController(state, provider, scope, null).apply {
                    val flags = PatternLayoutFlags(reverse, clip, circular)
                    sync(PatternLayoutConfig(pattern, 0, 1f, padding, flags), false, true)
                }
            }
        state.attach(controller, controller)
        state.scrollEngine.layoutDirection = direction
        state.scrollEngine.onRemeasurementAvailable(TestNoopRemeasurement())
    }

    fun measure() {
        measured.clear()
        val size = if (vertical) Constraints.fixed(BREADTH, VIEWPORT) else Constraints.fixed(VIEWPORT, BREADTH)
        with(controller) { measureScope.measure(size) }.placeChildren()
    }

    fun pin(index: Int) {
        val id = index.toLong()
        val node = ItemElement(controller, id, index, null).create()
        state.focusMemory.setRestorationEnabled(true)
        state.focusMemory.onFocusChanged(id, node, true)
        state.focusMemory.onFocusChanged(id, node, false)
    }

    fun jump(
        index: Int,
        delta: Int = 0,
    ) {
        runBlocking { state.scrollToItem(index, delta) }
        measure()
        assertTrue(index in visible)
    }

    fun assertOutside(
        index: Int,
        earlier: Boolean,
    ) {
        val child = measured.getValue(index)
        val offset = checkNotNull(child.placedPosition)
        val start = if (vertical) offset.y else offset.x
        val extent = if (vertical) child.height else child.width
        val end = start.toLong() + extent
        assertTrue("Unrepresentable trailing edge: $end", end <= Int.MAX_VALUE)
        val outside = if (earlier xor mirrored) end <= 0 else start >= VIEWPORT
        assertTrue("Unexpected placement of $index at $start", outside)
        assertTrue(index !in visible)
    }

    override fun close() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }

    private fun recordingScope(direction: LayoutDirection): LazyLayoutMeasureScope {
        val delegate = CircularHardeningMeasureScope(direction, density = 1f)
        val type = LazyLayoutMeasureScope::class.java
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            val parameters = args ?: emptyArray()
            if (method.name == "compose") {
                listOf(TileMeasurable(parameters.single() as Int))
            } else {
                val target = delegate.javaClass.getMethod(method.name, *method.parameterTypes)
                target.invoke(delegate, *parameters)
            }
        } as LazyLayoutMeasureScope
    }

    private inner class TileMeasurable(
        private val index: Int,
    ) : Measurable by CircularHardeningMeasurable(1, vertical) {
        override fun measure(constraints: Constraints): Placeable {
            val child = TestFixedPlaceable(constraints.maxWidth, constraints.maxHeight)
            check(measured.put(index, child) == null)
            return child
        }
    }
}
