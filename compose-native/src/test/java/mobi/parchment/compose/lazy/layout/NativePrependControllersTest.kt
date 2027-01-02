// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import android.os.Looper
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.fakeFixedHeightMeasurable
import mobi.parchment.compose.lazy.testing.fakeLazyLayoutMeasureScope
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativePrependControllersTest {
    @Test
    public fun listExtentSurfaceSplicePrependAndTrimPreserves100kTreeExtents() {
        val initialCount = 100_000
        val surface =
            ListExtentSurface(
                itemCount = initialCount,
                spacingPx = 4,
                provider = null,
                vertical = true,
                defaultExtentPx = 100,
            )
        assertTrue(surface.observeMeasured(0, 180))
        assertTrue(surface.observeMeasured(500, 260))
        assertTrue(surface.observeMeasured(50_000, 320))
        assertTrue(surface.observeMeasured(initialCount - 1, 220))

        assertTrue(surface.canSpliceInsertAt(0, 25))
        surface.spliceInsertAt(0, 25, 0)
        assertEquals(initialCount + 25, surface.itemCount)
        assertEquals(100, surface.extentOf(0))
        assertEquals(180, surface.extentOf(25))
        assertEquals(260, surface.extentOf(525))
        assertEquals(320, surface.extentOf(50_025))
        assertEquals(220, surface.extentOf(initialCount + 24))
        assertEquals(25L * 104L, surface.startOf(25))
        assertEquals(25L * 104L + 184L, surface.startOf(26))

        val beforeTrimCount = surface.itemCount
        assertTrue(surface.canSpliceInsertAt(0, 20, 20))
        surface.spliceInsertAt(0, 20, 20)
        assertEquals(beforeTrimCount, surface.itemCount)
        assertEquals(100, surface.extentOf(0))
        assertEquals(180, surface.extentOf(45))
        assertEquals(260, surface.extentOf(545))
        assertEquals(320, surface.extentOf(50_045))
        assertEquals(100, surface.extentOf(beforeTrimCount - 1))
    }

    @Test
    public fun listExtentSurfaceSplicePrependAndTrimShiftsPrefixDeltas() {
        val prefixProvider =
            object : ParchmentItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    vertical: Boolean,
                ): Int = 80

                override fun getItemExtentPrefix(
                    count: Int,
                    vertical: Boolean,
                ): Long = count.toLong() * 80L
            }
        val surface = ListExtentSurface(itemCount = 50, spacingPx = 0, provider = prefixProvider, vertical = true)
        assertTrue(surface.observeMeasured(5, 140))
        assertTrue(surface.observeMeasured(45, 200))

        assertTrue(surface.canSpliceInsertAt(0, 10))
        surface.spliceInsertAt(0, 10, 0)
        assertEquals(60, surface.itemCount)
        assertEquals(140, surface.extentOf(15))
        assertEquals(200, surface.extentOf(55))
        assertEquals(80, surface.extentOf(5))

        assertTrue(surface.canSpliceInsertAt(0, 10, 10))
        surface.spliceInsertAt(0, 10, 10)
        assertEquals(60, surface.itemCount)
        assertEquals(140, surface.extentOf(25))
        assertEquals(80, surface.extentOf(55))
    }

    @Test
    public fun listControllerMaintainAnchorSlidingWindowAndUpwardHealHaveZeroDrift() {
        val heightsByKey = variableHeightsByKey()
        val events = ArrayList<ParchmentPrependEvent>()
        val state = ParchmentState()
        val ids = mutableStateOf((100L until 200L).toList())
        val harness =
            ListControllerHarness(
                state = state,
                idsState = ids,
                heightsByKey = heightsByKey,
                policy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                onPrepend = { events.add(it) },
            )
        try {
            harness.measure(300, 600)
            val surfaceBefore = harness.controller.currentExtentSurface
            assertNotNull(surfaceBefore)

            ids.value = (80L until 200L).toList()
            harness.measure(300, 600)
            assertSame(surfaceBefore, harness.controller.currentExtentSurface)
            val firstAfter = state.layoutInfo.visibleItemsInfo.first()
            assertEquals(100L, firstAfter.key)
            assertEquals(20, firstAfter.index)
            assertEquals(0, firstAfter.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(20, 0, 100L)), events)
            assertEquals(120, surfaceBefore!!.extentOf(20))
            assertEquals(160, surfaceBefore.extentOf(21))

            // Scroll up 50px into unmeasured tall prepended row 19 (key=99, height=240): 0.0px drift on key=100!
            assertEquals(-50f, state.scrollEngine.consume(-50f), 0.01f)
            harness.measure(300, 600)
            val item100 = state.layoutInfo.visibleItemsInfo.first { it.key == 100L }
            val item99 = state.layoutInfo.visibleItemsInfo.first { it.key == 99L }
            assertEquals(50, item100.offset.y)
            assertEquals(240, item99.size.height)
            assertEquals(item100.offset.y, item99.offset.y + item99.size.height)

            // Constant-count sliding window (still 120 items): prepend 20, trim 20.
            events.clear()
            ids.value = (60L until 180L).toList()
            harness.measure(300, 600)
            assertSame(surfaceBefore, harness.controller.currentExtentSurface)
            val item100AfterSlide = state.layoutInfo.visibleItemsInfo.first { it.key == 100L }
            assertEquals(40, item100AfterSlide.index)
            assertEquals(50, item100AfterSlide.offset.y)
            assertEquals(1, events.size)
            assertEquals(20, events[0].prependedCount)
        } finally {
            harness.dispose()
        }
    }

    @Test
    public fun listControllerPinStartIfAtStartRevealsAtTopAndAnchorsWhenScrolled() {
        val heightsByKey = variableHeightsByKey()
        val pinEvents = ArrayList<ParchmentPrependEvent>()
        val pinState = ParchmentState()
        val pinIds = mutableStateOf((100L until 200L).toList())
        val pinHarness =
            ListControllerHarness(
                state = pinState,
                idsState = pinIds,
                heightsByKey = heightsByKey,
                policy = ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START,
                onPrepend = { pinEvents.add(it) },
            )
        try {
            pinHarness.measure(300, 600)
            pinIds.value = (90L until 200L).toList()
            pinHarness.measure(300, 600)
            assertEquals(0L, pinState.scrollOffsetPixels)
            assertEquals(
                90L,
                pinState.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )
            assertTrue(pinEvents.isEmpty())

            assertEquals(500f, pinState.scrollEngine.consume(500f), 0.01f)
            pinHarness.measure(300, 600)
            val anchorBefore = pinState.layoutInfo.visibleItemsInfo.first()
            pinIds.value = (80L until 200L).toList()
            pinHarness.measure(300, 600)
            val anchorAfter = pinState.layoutInfo.visibleItemsInfo.first { it.key == anchorBefore.key }
            assertEquals(anchorBefore.index + 10, anchorAfter.index)
            assertEquals(anchorBefore.offset.y, anchorAfter.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(10, 0, anchorBefore.key)), pinEvents)
        } finally {
            pinHarness.dispose()
        }
    }

    @Test
    public fun listControllerNonePolicyLeavesScrollOffsetUntouched() {
        val uniformHeights = HashMap<Long, Int>().apply { for (id in 0L..300L) put(id, 96) }
        val noneEvents = ArrayList<ParchmentPrependEvent>()
        val noneState = ParchmentState()
        val noneIds = mutableStateOf((100L until 200L).toList())
        val noneHarness =
            ListControllerHarness(
                state = noneState,
                idsState = noneIds,
                heightsByKey = uniformHeights,
                policy = ParchmentPrependAnchorPolicy.NONE,
                onPrepend = { noneEvents.add(it) },
            )
        try {
            noneHarness.measure(300, 600)
            assertEquals(300f, noneState.scrollEngine.consume(300f), 0.01f)
            noneHarness.measure(300, 600)
            val offsetBefore = noneState.scrollOffsetPixels
            noneIds.value = (80L until 200L).toList()
            noneHarness.measure(300, 600)
            assertEquals(offsetBefore, noneState.scrollOffsetPixels)
            assertEquals(
                83L,
                noneState.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )
            assertTrue(noneEvents.isEmpty())
        } finally {
            noneHarness.dispose()
        }
    }

    @Test
    public fun gridControllerHandlesPrependBandSpliceAndConstantCountSlidingWindow() {
        val events = ArrayList<ParchmentPrependEvent>()
        val state = ParchmentState()
        val ids = mutableStateOf((100L until 190L).toList())
        val harness = GridControllerHarness(state, ids) { events.add(it) }
        try {
            harness.measure(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR)
            val bandsBefore = harness.controller.currentBandExtents
            assertNotNull(bandsBefore)
            assertEquals(
                100L,
                state.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )

            ids.value = (88L until 190L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR)
            assertSame(bandsBefore, harness.controller.currentBandExtents)
            val item100 = state.layoutInfo.visibleItemsInfo.first { it.key == 100L }
            assertEquals(12, item100.index)
            assertEquals(0, item100.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(12, 0, 100L)), events)

            events.clear()
            ids.value = (76L until 178L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR)
            assertSame(bandsBefore, harness.controller.currentBandExtents)
            val item100AfterSlide = state.layoutInfo.visibleItemsInfo.first { it.key == 100L }
            assertEquals(24, item100AfterSlide.index)
            assertEquals(0, item100AfterSlide.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(12, 0, 100L)), events)
        } finally {
            harness.dispose()
        }
    }

    @Test
    public fun spatialGridControllerHandlesPrependPoliciesAndSlidingWindow() {
        val events = ArrayList<ParchmentPrependEvent>()
        val state = ParchmentState()
        val ids = mutableStateOf((100L until 160L).toList())
        val harness = SpatialControllerHarness(state, ids) { events.add(it) }
        try {
            harness.measure(ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START)
            assertEquals(
                100L,
                state.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )
            ids.value = (90L until 160L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START)
            assertEquals(0L, state.scrollOffsetPixels)
            assertEquals(
                90L,
                state.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )
            assertTrue(events.isEmpty())

            ids.value = (80L until 150L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR)
            val tile90 = state.layoutInfo.visibleItemsInfo.first { it.key == 90L }
            assertEquals(10, tile90.index)
            assertEquals(0, tile90.offset.y)
            assertEquals(listOf(ParchmentPrependEvent(10, 0, 90L)), events)

            events.clear()
            val offsetBeforeNone = state.scrollOffsetPixels
            ids.value = (70L until 150L).toList()
            harness.measure(ParchmentPrependAnchorPolicy.NONE)
            assertEquals(offsetBeforeNone, state.scrollOffsetPixels)
            assertTrue(events.isEmpty())
        } finally {
            harness.dispose()
        }
    }
}

private fun variableHeightsByKey(): Map<Long, Int> {
    val map = HashMap<Long, Int>()
    for (id in 0L..300L) {
        map[id] =
            if (id < 100L) {
                240
            } else if (id % 2L == 0L) {
                120
            } else {
                160
            }
    }
    return map
}

internal class ListControllerHarness(
    private val state: ParchmentState,
    private val idsState: MutableState<List<Long>>,
    private val heightsByKey: Map<Long, Int>,
    private val policy: ParchmentPrependAnchorPolicy,
    private val extentProvider: ParchmentItemExtentProvider? = null,
    private val onPrepend: (ParchmentPrependEvent) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val stickyTracker = StickyPinTracker()
    private val providerState = mutableStateOf(buildProvider(idsState.value))
    val controller: ListLayoutController =
        ListLayoutController(state, providerState, stickyTracker, scope, graphicsContext = null)

    init {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
    }

    fun measure(
        width: Int,
        height: Int,
    ) {
        val ids = idsState.value
        providerState.value = buildProvider(ids)
        val flags =
            ListLayoutFlags(
                reverseLayout = false,
                circular = false,
                prependOptions = PrependAnchorOptions(policy, onPrepend),
            )
        val config =
            ListLayoutConfig(
                orientation = Orientation.Vertical,
                spacingPx = 0,
                extentProvider = extentProvider,
                followTailPx = 48,
                contentPadding = PaddingValues(),
                flags = flags,
            )
        controller.sync(config, clip = false, inspection = true, disableAnimations = true)
        val measureScope =
            fakeLazyLayoutMeasureScope(FakeMeasureScope(parentWidth = 300)) { index ->
                listOf(fakeFixedHeightMeasurable(heightsByKey[ids[index]] ?: 96))
            }
        val result = with(controller) { measureScope.measure(Constraints.fixed(width, height)) }
        result.placeChildren()
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun dispose() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }

    private fun buildProvider(ids: List<Long>): ListItemProvider =
        ListItemProvider.collect(stickyTracker) {
            items(ids, key = { it }) { _ -> }
        }
}

internal class GridControllerHarness(
    private val state: ParchmentState,
    private val idsState: MutableState<List<Long>>,
    private val onPrepend: (ParchmentPrependEvent) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val providerState = mutableStateOf(buildProvider(idsState.value))
    val controller: GridLayoutController =
        GridLayoutController(state, providerState, scope, graphicsContext = null)

    init {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
    }

    fun measure(policy: ParchmentPrependAnchorPolicy) {
        val ids = idsState.value
        providerState.value = buildProvider(ids)
        controller.sync(
            GridLayoutConfig(3, 0, 0, 0, null, PaddingValues()),
            GridLayoutFlags(
                reverseLayout = false,
                clipToPadding = false,
                isInspection = true,
                animationsDisabled = true,
                prependOptions = PrependAnchorOptions(policy, onPrepend),
            ),
        )
        val measureScope =
            fakeLazyLayoutMeasureScope(FakeMeasureScope(parentWidth = 300)) { index ->
                listOf(fakeFixedHeightMeasurable(if ((ids[index] / 3L) % 2L == 0L) 110 else 150))
            }
        val result = with(controller) { measureScope.measure(Constraints.fixed(300, 600)) }
        result.placeChildren()
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun dispose() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }

    private fun buildProvider(ids: List<Long>): PatternItemProvider =
        PatternItemProvider.collect {
            items(ids, key = { it }) { _ -> }
        }
}

private class SpatialControllerHarness(
    private val state: ParchmentState,
    private val idsState: MutableState<List<Long>>,
    private val onPrepend: (ParchmentPrependEvent) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val ratios = ItemAspectRatios { pos -> if (pos % 2 == 0) 1.0f else 0.75f }
    private val providerState = mutableStateOf(buildProvider(idsState.value))
    val controller: SpatialGridController =
        SpatialGridController(state, providerState, scope, graphicsContext = null)

    init {
        state.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
        state.attach(controller, controller)
    }

    fun measure(policy: ParchmentPrependAnchorPolicy) {
        providerState.value = buildProvider(idsState.value)
        controller.sync(
            SpatialGridConfig(true, ratios, fixedLanes = 2, 0, 0, 0),
            SpatialGridFlags(
                contentPadding = PaddingValues(),
                reverseLayout = false,
                clipToPadding = false,
                isInspection = true,
                animationsDisabled = true,
                prependOptions = PrependAnchorOptions(policy, onPrepend),
            ),
        )
        val measureScope =
            fakeLazyLayoutMeasureScope(FakeMeasureScope(parentWidth = 300)) {
                listOf(fakeFixedHeightMeasurable(150))
            }
        val result = with(controller) { measureScope.measure(Constraints.fixed(300, 600)) }
        result.placeChildren()
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun dispose() {
        controller.dispose()
        state.detach(controller)
        scope.cancel()
    }

    private fun buildProvider(ids: List<Long>): PatternItemProvider =
        PatternItemProvider.collect {
            items(ids, key = { it }) { _ -> }
        }
}
