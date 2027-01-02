// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.testing.createFakeLazyMeasureScope
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

internal class SpatialReflowTest {
    @Test
    fun masonryReflowsOnlyTheGeometryOfAnUnchangedSnapshot() = verifyReflow(masonry = true)

    @Test
    fun justifiedReflowsOnlyTheGeometryOfAnUnchangedSnapshot() = verifyReflow(masonry = false)

    @Test
    fun newSnapshotStillValidatesTheReverseLookupForAnUnmovedKey() {
        val invalid =
            object : ParchmentSnapshot {
                override val itemCount = 10

                override fun idAt(position: Int): Long = position.toLong()

                override fun positionForStableId(stableId: Long): Int = stableId.toInt() + 1
            }
        assertThrows(IllegalArgumentException::class.java) {
            ParchmentAnchor(2L, 2, 0).positionIn(invalid)
        }
    }

    private fun verifyReflow(masonry: Boolean) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val state = ParchmentState(72, 12)
        val data = Data()
        val provider = mutableStateOf(PatternItemProvider.collect { snapshot(data) {} })
        val controller = SpatialGridController(state, provider, scope, null)
        val measureScope = createFakeLazyMeasureScope(LayoutDirection.Ltr) { 1 }
        val reads = IntArray(data.itemCount)
        val ratios =
            ItemAspectRatios {
                reads[it]++
                1f
            }

        fun measure(
            width: Int,
            lookup: ItemAspectRatios = ratios,
        ): List<ParchmentItemInfo> {
            controller.sync(
                SpatialGridConfig(masonry, lookup, 3, 300, 0, 0),
                SpatialGridFlags(PaddingValues(), false, false, false, true),
            )
            with(controller) { measureScope.measure(Constraints.fixed(width, 1200)) }.placeChildren()
            return state.layoutInfo.visibleItemsInfo
        }

        state.attach(controller, controller)
        try {
            val wide = measure(900)
            val first = wide.first()
            assertEquals(-12, first.offset.y)
            data.lookups = 0
            val narrow = measure(600)
            assertEquals(first.offset.y, narrow.single { it.key == first.key }.offset.y)
            assertEquals(wide, measure(900))
            assertEquals(0, data.lookups)
            assertEquals(1, reads.max())
            assertTrue(reads.sum() < data.itemCount)

            reads.fill(0)
            provider.value = PatternItemProvider.collect { snapshot(Data()) {} }
            assertEquals(narrow, measure(600))
            assertEquals(1, reads[0])
            val changed = ItemAspectRatios { 2f }
            assertTrue(measure(900, changed).first().size != wide.first().size)
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }

    private class Data : ParchmentSnapshot {
        override val itemCount = 10_000
        var lookups = 0

        override fun idAt(position: Int): Long = position.toLong()

        override fun positionForStableId(stableId: Long): Int {
            lookups++
            return if (stableId in 0L until itemCount.toLong()) stableId.toInt() else -1
        }
    }
}
