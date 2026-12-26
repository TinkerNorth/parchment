// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.ViewGroup
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.CarouselSurface
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxPlaneStrip
import mobi.parchment.widget.adapterview.ParallaxSceneEntry
import mobi.parchment.widget.adapterview.ParallaxSurface
import mobi.parchment.widget.adapterview.SpatialIndexSurface
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.adapterview.gridview.GridSpanSurface
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ListExtentSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class NativeLayoutsBridgeTest {
    @Test
    public fun listExtentBridgeHandlesOneMillionRowPrefixSeekAndDeltaHealing() {
        val rowCount = 1_000_000
        val provider =
            object : ItemExtentProvider {
                override fun getItemExtent(
                    position: Int,
                    viewport: ViewGroup?,
                    vertical: Boolean,
                ): Int = 80

                override fun getItemExtentPrefix(
                    exclusiveEnd: Int,
                    viewport: ViewGroup?,
                    vertical: Boolean,
                ): Long = exclusiveEnd.toLong() * 80L
            }
        val surface = ListExtentSurface(rowCount, spacingPx = 10, provider = provider, vertical = true)
        assertEquals(90_000_000L - 10L, surface.totalContentExtent())
        assertEquals(45_000_000L, surface.startOf(500_000))
        assertEquals(500_000, surface.firstIndexAt(45_000_000L))

        // Measured row healing updates subsequent starts in O(log K) via SparseDeltaTree.
        assertTrue(surface.observeMeasured(500_000, 120))
        assertEquals(120, surface.extentOf(500_000))
        assertEquals(45_000_130L, surface.startOf(500_001))
        assertFalse(surface.observeMeasured(500_000, 120))
    }

    @Test
    public fun listExtentBridgeHealsVariableRowsInExtentSumTreeMode() {
        val surface =
            ListExtentSurface(
                itemCount = 1_000,
                spacingPx = 4,
                provider = null,
                vertical = true,
                defaultExtentPx = 50,
            )
        assertEquals(54_000L - 4L, surface.totalContentExtent())
        assertTrue(surface.observeMeasured(0, 100))
        assertEquals(104L, surface.startOf(1))
        assertEquals(1, surface.firstIndexAt(104L))
        assertEquals(0, surface.firstIndexAt(99L))
    }

    @Test
    public fun gridSpanBridgeResolvesAdaptiveBreakpointsAndVariableSpans() {
        val lookup = GridSpanSizeLookup { position, lanes -> if (position == 0) lanes else 1 }
        val narrow =
            GridSpanSurface(
                breadthPx = 220,
                horizontalSpacingPx = 10,
                fixedLanes = 1,
                minLaneSizePx = 100,
                lookup = lookup,
            )
        assertEquals(2, narrow.laneCount)
        assertEquals(2, narrow.span(0))
        assertEquals(0, narrow.band(0))
        assertEquals(1, narrow.band(1))
        assertEquals(1, narrow.band(2))
        assertEquals(2, narrow.band(3))
        assertEquals(220, narrow.spanWidth(0, 2))

        val wide =
            GridSpanSurface(
                breadthPx = 450,
                horizontalSpacingPx = 10,
                fixedLanes = 1,
                minLaneSizePx = 100,
                lookup = lookup,
            )
        assertEquals(4, wide.laneCount)
        assertEquals(4, wide.span(0))
        assertEquals(1, wide.band(1))
        assertEquals(1, wide.band(4))
        assertEquals(2, wide.band(5))
    }

    @Test
    public fun spatialLayoutBridgeMatchesMasonryAndJustifiedEngines() {
        val ratios = ItemAspectRatios { position -> if (position % 2 == 0) 1.5f else 0.75f }
        val masonry =
            SpatialIndexSurface.masonry(
                ratios = ratios,
                widthPx = 300,
                columns = 3,
                horizontalGapPx = 6,
                verticalGapPx = 6,
            )
        val masonryVisible = masonry.visible(0L, 400, itemCount = 30)
        assertEquals(3, masonry.columnCount)
        assertTrue(masonryVisible.size >= 6)
        assertEquals(0, masonryVisible[0].left)

        val justified = SpatialIndexSurface.justified(ratios, widthPx = 360, targetRowHeightPx = 120, gapPx = 8)
        val justifiedVisible = justified.visible(0L, 400, itemCount = 24)
        assertTrue(justifiedVisible.isNotEmpty())
        assertTrue(justified.knownHeight() > 0L)
        justified.invalidateFrom(6)
        assertTrue(justified.packedCount() <= 6)
    }

    @Test
    public fun carouselAndParallaxBridgesPreserveGeometryAndReducedMotionCut() {
        val hero =
            CarouselSurface(
                widthPx = 400,
                spacingPx = 8,
                preferredCardWidthPx = 180,
                previewPx = 48,
                multiBrowse = false,
                itemCount = 6,
            )
        assertEquals(1, hero.largeCount)
        assertTrue(hero.fullWidth > 200)
        assertTrue(hero.maxScroll > 0L)
        assertEquals(hero.maxScroll, hero.clamp(hero.maxScroll + 500L))

        val multi =
            CarouselSurface(
                widthPx = 600,
                spacingPx = 8,
                preferredCardWidthPx = 180,
                previewPx = 48,
                multiBrowse = true,
                itemCount = 6,
            )
        assertTrue(multi.largeCount >= 2)

        val fgScenes = listOf(ParallaxSceneEntry(1L, 600), ParallaxSceneEntry(2L, 600))
        val bgScenes = listOf(ParallaxSceneEntry(10L, 400), ParallaxSceneEntry(20L, 400))
        val fg = ParallaxPlaneStrip(viewportPx = 400, gapPx = 0, scenes = fgScenes)
        val bg = ParallaxPlaneStrip(viewportPx = 400, gapPx = 0, scenes = bgScenes)
        val parallax = ParallaxSurface(fg, bg, ParallaxOptions.DEFAULT)

        val continuous = parallax.resolve(scrollOffset = 300L, reducedMotion = false)
        assertNotNull(continuous)
        assertFalse(continuous!!.isolated)

        val reduced = parallax.resolve(scrollOffset = 300L, reducedMotion = true)
        assertNotNull(reduced)
        assertTrue(reduced!!.isolated)
    }

    @Test
    public fun valueEqualityHoldsForPublicGridCellsStickyStateAndSceneSpecs() {
        assertEquals(ParchmentGridCells.Fixed(3), ParchmentGridCells.Fixed(3))
        assertNotEquals(ParchmentGridCells.Fixed(3), ParchmentGridCells.Fixed(4))
        assertEquals(ParchmentGridCells.Adaptive(120.dp), ParchmentGridCells.Adaptive(120.dp))
        assertEquals(StickyHeaderState(1L, 0, 0.5f), StickyHeaderState(1L, 0, 0.5f))
        assertEquals(
            ParchmentSceneList.of(ParchmentSceneSpec(1L, 200.dp)),
            ParchmentSceneList.of(ParchmentSceneSpec(1L, 200.dp)),
        )
    }
}
