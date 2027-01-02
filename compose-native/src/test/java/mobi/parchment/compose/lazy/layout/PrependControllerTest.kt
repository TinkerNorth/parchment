// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import android.os.Looper
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.layout.BaseParchmentLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutController
import mobi.parchment.compose.lazy.internal.layout.PatternLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.compose.lazy.testing.createCircularAxisMeasureScope
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class PrependControllerTest {
    private val rows = (100L until 140L).toList()

    @Test
    public fun aMillionLazyKeysStayLazyAcrossPrependAppendAndRemeasure() {
        Host(Kind.LIST, ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR).use { host ->
            val initial = CountingRows(1_000_000, 0)
            val prepended = CountingRows(1_000_020, 20)
            val appended = CountingRows(1_000_040, 20)
            host.load(initial)
            host.load(prepended)
            assertEquals(listOf(ParchmentPrependEvent(20, 0, 100L)), host.events)
            host.load(appended)
            assertTrue("Initial probes ${initial.probes}", initial.probes < 64)
            assertTrue("Prepend probes ${prepended.probes}", prepended.probes < 256)
            assertTrue("Append probes ${appended.probes}", appended.probes < 64)
            appended.probes = 0
            host.forceRemeasure()
            assertTrue("Remeasure probes ${appended.probes}", appended.probes < 32)
        }
    }

    @Test
    public fun missingPrefixDuringMeasurementRefreshesBoundsEvenWhenSizesMatchScalarEstimates() {
        Host(Kind.LIST, ParchmentPrependAnchorPolicy.NONE).use { host ->
            host.extents = Uniform(missing = 2)
            host.load(rows)
            val expected = 96L * rows.size - 288
            assertEquals(expected, host.state.scrollEngine.maximum)
            assertEquals(expected, host.controller.scrollOffsetForItem(rows.lastIndex, 0))
        }
    }

    @Test
    public fun newEstimateGenerationStillHonorsPrependAtRestAndWhileReading() {
        for (policy in ParchmentPrependAnchorPolicy.entries) {
            verifyPrepend(Kind.LIST, policy, reading = false, newGeneration = true)
            verifyPrepend(Kind.LIST, policy, reading = true, newGeneration = true)
        }
    }

    @Test
    public fun replacementProviderStillPinsAtStart() {
        for (kind in Kind.entries) {
            verifyPrepend(kind, ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START, reading = false)
        }
    }

    @Test
    public fun noneKeepsAbsoluteOffsetWhenGeometryIsRebuilt() {
        for (kind in Kind.entries) {
            verifyPrepend(kind, ParchmentPrependAnchorPolicy.NONE, reading = true)
        }
    }

    @Test
    public fun geometryRebuildStillDeliversExactlyOneEvent() {
        for (kind in Kind.entries) {
            verifyPrepend(kind, ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR, reading = false)
            verifyPrepend(kind, ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START, reading = true)
        }
    }

    @Test
    public fun prependCanReintroduceAKeyRemovedByAnEarlierReplacement() {
        val modified = rows.toMutableList().apply { set(6, 906L) }
        for (kind in Kind.entries) {
            Host(kind, ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR).use { host ->
                host.load(rows)
                host.load(modified)
                host.load(listOf(106L) + modified)
                assertEquals("$kind", listOf(ParchmentPrependEvent(1, 0, 100L)), host.events)
            }
        }
    }

    @Test
    public fun prependMayTrimRowsBeforeAStableFooter() {
        Host(Kind.LIST, ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR).use { host ->
            host.load(rows + 999L)
            host.load(listOf(98L, 99L) + rows.dropLast(2) + 999L)
            assertEquals(listOf(ParchmentPrependEvent(2, 0, 100L)), host.events)
        }
    }

    @Test
    public fun missingPrefixDuringAnAttachedJumpUpdatesBoundsBeforeClampingOrWrapping() {
        for (kind in listOf(Kind.LIST, Kind.SHELF)) {
            Host(kind, ParchmentPrependAnchorPolicy.NONE).use { host ->
                val index = if (kind == Kind.LIST) 35 else 12
                host.circular = kind == Kind.SHELF
                host.extents = Uniform(missing = index, prefixStep = 80)
                host.load(rows)
                runBlocking { host.state.scrollToItem(index, 7) }
                assertEquals(ParchmentAnchor(rows[index], index, -7), host.state.anchor)
                val total = 96L * rows.size
                val maximum = if (host.circular) CircularVirtualSpace.circularVirtualMaxScroll(total) else total - 288
                assertEquals(maximum, host.state.scrollEngine.maximum)
            }
        }
    }

    @Test
    public fun missingPrefixDuringADeferredJumpRefreshesBoundsBeforeTheFirstWindow() {
        Host(Kind.LIST, ParchmentPrependAnchorPolicy.NONE).use { host ->
            host.extents = Uniform(missing = 12)
            runBlocking { host.state.scrollToItem(12, 7) }
            host.load(rows)
            assertEquals(ParchmentAnchor(112L, 12, -7), host.state.anchor)
            assertEquals(96L * rows.size - 288, host.state.scrollEngine.maximum)
        }
    }

    @Test
    public fun missingPrefixDuringACircularJumpRefreshesTheVirtualPeriod() {
        Host(Kind.SHELF, ParchmentPrependAnchorPolicy.NONE).use { host ->
            host.circular = true
            host.extents = Uniform(missing = 12)
            runBlocking { host.state.scrollToItem(12, 7) }
            host.load(rows)
            assertEquals(ParchmentAnchor(112L, 12, -7), host.state.anchor)
            val maximum = CircularVirtualSpace.circularVirtualMaxScroll(96L * rows.size)
            assertEquals(maximum, host.state.scrollEngine.maximum)
        }
    }

    @Test
    public fun movingAnInteriorKeyToTheFrontIsNotAPrepend() {
        val reordered = rows.toMutableList().apply { add(0, removeAt(30)) }
        for (kind in Kind.entries) {
            Host(kind, ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR).use { host ->
                host.load(rows)
                host.load(reordered)
                assertTrue("$kind emitted ${host.events}", host.events.isEmpty())
                val visible = host.state.layoutInfo.visibleItemsInfo
                val retained = visible.first { it.key == 100L }
                assertEquals("$kind", 0, if (kind == Kind.SHELF) retained.offset.x else retained.offset.y)
            }
        }
    }

    @Test
    public fun replacementAboveTheReaderPreservesTheVisibleKeyAndSignedEdge() {
        Host(Kind.LIST, ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START).use { host ->
            host.tall = 106L
            host.load(rows)
            runBlocking {
                host.state.scrollToItem(6)
                host.state.scrollToItem(12, 7)
            }
            val before = requireNotNull(host.state.anchor)
            val next = rows.toMutableList().apply { set(6, 906L) }
            host.load(next + 140L)
            assertEquals(before, host.state.anchor)
        }
    }

    @Test
    public fun replacingAnOffscreenMeasuredKeyDropsOnlyItsSizeAcrossAppendAndPrepend() {
        for (estimates in listOf(null, Uniform())) {
            for (prepend in listOf(false, true)) {
                verifyReplacement(estimates, prepend)
            }
        }
    }

    private fun verifyReplacement(
        estimates: Uniform?,
        prepend: Boolean,
    ) {
        Host(Kind.LIST, ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START).use { host ->
            host.extents = estimates
            host.tall = 106L
            host.load(rows)
            runBlocking {
                host.state.scrollToItem(6)
                host.state.scrollToItem(0)
            }
            host.load(rows + 140L)
            assertEquals(1_344L, host.controller.scrollOffsetForItem(10, 0))
            val next = rows.toMutableList().apply { set(6, 906L) }
            host.load(if (prepend) listOf(99L) + next else next + listOf(140L, 141L))
            assertEquals(960L, host.controller.scrollOffsetForItem(10, 0))
            assertEquals(720f, host.state.dispatchRawDelta(720f), 0f)
            assertEquals(720L, host.state.scrollOffsetPixels)
            val visible = host.state.layoutInfo.visibleItemsInfo
            assertEquals(-48, visible.first().offset.y)
        }
    }

    private fun verifyPrepend(
        kind: Kind,
        policy: ParchmentPrependAnchorPolicy,
        reading: Boolean,
        newGeneration: Boolean = false,
    ) {
        Host(kind, policy).use { host ->
            host.load(rows)
            if (reading) runBlocking { host.state.scrollToItem(12, 7) }
            val before = requireNotNull(host.state.anchor)
            val offset = host.state.scrollOffsetPixels
            if (newGeneration) {
                requireNotNull(host.extents).generation++
            } else {
                host.extents = Uniform()
                host.spans = GridSpanSizeLookup { _, _ -> 1 }
                host.ratios = ItemAspectRatios { 1f }
                if (kind == Kind.PATTERN) host.width = 288
            }
            val next = listOf(98L, 99L) + rows
            host.load(next)
            host.load(next)
            val anchored =
                policy == ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR ||
                    (reading && policy == ParchmentPrependAnchorPolicy.PIN_START_IF_AT_START)
            if (anchored) {
                assertEquals("$kind $policy", listOf(ParchmentPrependEvent(2, 0, before.itemId)), host.events)
                assertEquals(before.itemId, host.state.anchor?.itemId)
                assertEquals(before.edgeFromPadding, host.state.anchor?.edgeFromPadding)
            } else {
                assertTrue(host.events.isEmpty())
                assertEquals("$kind $policy", offset, host.state.scrollOffsetPixels)
            }
        }
    }

    private enum class Kind { LIST, SHELF, GRID, MASONRY, JUSTIFIED, PATTERN }

    private class CountingRows(
        override val size: Int,
        private val shifted: Int,
    ) : AbstractList<Long>() {
        var probes = 0

        override fun get(index: Int): Long {
            probes++
            return 100L + index - shifted
        }
    }

    private class Uniform(
        private val missing: Int = -1,
        private val prefixStep: Long = 120L,
    ) : ParchmentItemExtentProvider {
        var generation = 0L

        override fun getItemExtent(
            position: Int,
            vertical: Boolean,
        ): Int = 96

        override fun getItemExtentPrefix(
            count: Int,
            vertical: Boolean,
        ): Long =
            when {
                count == missing -> -1L
                missing >= 0 -> prefixStep * count
                else -> 96L * count
            }

        override fun getItemExtentGeneration(vertical: Boolean): Long = generation
    }

    private class Host(
        val kind: Kind,
        policy: ParchmentPrependAnchorPolicy,
    ) : AutoCloseable,
        Remeasurement {
        val state = ParchmentState()
        val events = ArrayList<ParchmentPrependEvent>()
        var width = 192
        var circular = false
        var tall = Long.MIN_VALUE
        var extents: Uniform? = Uniform()
        var spans = GridSpanSizeLookup { _, _ -> 1 }
        var ratios = ItemAspectRatios { 1f }
        private val options = PrependAnchorOptions(policy) { events.add(it) }
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        private val tracker = StickyPinTracker()
        private var data by mutableStateOf(emptyList<Long>())
        private val list = derivedStateOf { ListItemProvider.collect(tracker) { items(data, key = { it }) { _ -> } } }
        private val patternItems = derivedStateOf { PatternItemProvider.collect { items(data, key = { it }) { _ -> } } }
        private val vertical = kind != Kind.SHELF
        private val measureScope =
            createCircularAxisMeasureScope(LayoutDirection.Ltr, vertical) { if (data[it] == tall) 480 else 96 }
        private val pattern =
            parchmentPattern(Orientation.Vertical) { group(GridPatternItemDefinition(0, 0, 1, 1)) }
        val controller: BaseParchmentLayoutController =
            when (kind) {
                Kind.LIST, Kind.SHELF -> ListLayoutController(state, list, tracker, scope, null)
                Kind.GRID -> GridLayoutController(state, patternItems, scope, null)
                Kind.MASONRY, Kind.JUSTIFIED -> SpatialGridController(state, patternItems, scope, null)
                Kind.PATTERN -> PatternLayoutController(state, patternItems, scope, null)
            }

        init {
            state.prefetchConfig = ParchmentPrefetchConfig.Disabled
            state.attach(controller, controller)
            state.scrollEngine.onRemeasurementAvailable(this)
        }

        fun load(rows: List<Long>) {
            data = rows
            forceRemeasure()
            shadowOf(Looper.getMainLooper()).idle()
        }

        override fun forceRemeasure() {
            val padding = PaddingValues()
            when (controller) {
                is ListLayoutController -> {
                    val flags = ListLayoutFlags(false, circular, options)
                    val axis = if (vertical) Orientation.Vertical else Orientation.Horizontal
                    controller.sync(ListLayoutConfig(axis, 0, extents, 0, padding, flags), false, false, true)
                }
                is GridLayoutController -> {
                    val flags = GridLayoutFlags(animationsDisabled = true, prependOptions = options)
                    controller.sync(GridLayoutConfig(2, 0, 0, 0, spans, padding), flags)
                }
                is SpatialGridController -> {
                    val flags = SpatialGridFlags(padding, false, false, false, true, options)
                    controller.sync(SpatialGridConfig(kind == Kind.MASONRY, ratios, 2, 96, 0, 0), flags)
                }
                is PatternLayoutController -> {
                    val flags = PatternLayoutFlags(false, false, prependOptions = options)
                    controller.sync(PatternLayoutConfig(pattern, 0, 1f, padding, flags), false, true)
                }
            }
            val bounds = if (vertical) Constraints.fixed(width, 288) else Constraints.fixed(288, width)
            with(controller) { measureScope.measure(bounds) }.placeChildren()
        }

        override fun close() {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }
}
