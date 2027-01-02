// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.layout

import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.StickyHeaderState
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.motion.ParallaxPlaneStrip
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.ParallaxSurface
import mobi.parchment.engine.CarouselEngine
import mobi.parchment.engine.GridSpanEngine
import mobi.parchment.engine.SpatialIndexEngine
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxSceneMap
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

public class NativeLayoutsBridgeTest {
    @Test
    public fun listExtentBridgeHandlesOneMillionRowPrefixSeekAndDeltaHealing() {
        val rowCount = 1_000_000
        val provider =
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
        val spanLookup =
            object : GridSpanEngine.SpanLookup {
                override fun getSpanSize(
                    position: Int,
                    laneCount: Int,
                ): Int = lookup.getSpanSize(position, laneCount)

                override fun getHingeSpanPolicy(
                    position: Int,
                    laneCount: Int,
                ): Int = GridSpanEngine.HINGE_SPAN_ACROSS
            }
        val narrow = GridSpanEngine.adaptive(220, 10, 100, spanLookup)
        assertEquals(2, narrow.laneCount())
        assertEquals(2, narrow.span(0))
        assertEquals(0, narrow.band(0))
        assertEquals(1, narrow.band(1))
        assertEquals(1, narrow.band(2))
        assertEquals(2, narrow.band(3))
        assertEquals(220, narrow.spanWidth(0, 2))

        val wide = GridSpanEngine.adaptive(450, 10, 100, spanLookup)
        assertEquals(4, wide.laneCount())
        assertEquals(4, wide.span(0))
        assertEquals(1, wide.band(1))
        assertEquals(1, wide.band(4))
        assertEquals(2, wide.band(5))
    }

    @Test
    public fun spatialLayoutBridgeMatchesMasonryAndJustifiedEngines() {
        val ratios = ItemAspectRatios { position -> if (position % 2 == 0) 1.5f else 0.75f }
        val lookup = SpatialIndexEngine.AspectRatioLookup { position -> ratios.getItemAspectRatio(position) }
        val masonry = SpatialIndexEngine.masonry(lookup, 300, 3, 6, 6)
        val masonryCount = masonry.queryVisible(0L, 400L, 30)
        assertEquals(3, masonry.columnCount())
        assertTrue(masonryCount >= 6)
        assertEquals(0, masonry.itemCrossStart(masonry.visiblePosition(0)))

        val justified = SpatialIndexEngine.justified(lookup, 360, 120, 8)
        val justifiedCount = justified.queryVisible(0L, 400L, 24)
        assertTrue(justifiedCount > 0)
        assertTrue(justified.totalExtent() > 0L)
        justified.invalidateFrom(6)
        assertTrue(justified.packedCount() <= 6)
    }

    @Test
    public fun carouselAndParallaxBridgesPreserveGeometryAndReducedMotionCut() {
        val hero = CarouselEngine.create(400, 8, 180, 48, ParchmentCarouselPreset.HERO.enginePreset, 6, false)
        assertEquals(1, hero.largeCount())
        assertTrue(hero.fullWidth() > 200)
        assertTrue(hero.maxScroll() > 0L)
        assertEquals(hero.maxScroll(), hero.clamp(hero.maxScroll() + 500L))

        val multi = CarouselEngine.create(600, 8, 180, 48, ParchmentCarouselPreset.MULTI_BROWSE.enginePreset, 6, false)
        assertTrue(multi.largeCount() >= 2)

        val fgScenes = listOf(ParallaxSceneEntry(1L, 600), ParallaxSceneEntry(2L, 600))
        val bgScenes = listOf(ParallaxSceneEntry(10L, 400), ParallaxSceneEntry(20L, 400))
        val fg = ParallaxPlaneStrip(viewportPx = 400, gapPx = 0, scenes = fgScenes)
        val bg = ParallaxPlaneStrip(viewportPx = 400, gapPx = 0, scenes = bgScenes)
        val parallax = ParallaxSurface(fg, bg, ParallaxOptions.DEFAULT)

        assertTrue(parallax.resolve(scrollOffset = 300L, reducedMotion = false))
        assertFalse(parallax.poseIsolated)

        assertTrue(parallax.resolve(scrollOffset = 300L, reducedMotion = true))
        assertTrue(parallax.poseIsolated)
    }

    @Test
    public fun parallaxUnderfilledStripHonorsSharedStartAndEndGravity() {
        val front = ParallaxPlaneStrip(400, 0, listOf(ParallaxSceneEntry(1L, 800)))
        val back = ParallaxPlaneStrip(400, 0, listOf(ParallaxSceneEntry(10L, 200)))
        val builder = ParallaxOptions.Builder().sceneMap(ParallaxSceneMap.byPosition(intArrayOf(0)))
        val start = ParallaxSurface(front, back, builder.underfill(ParallaxOptions.Gravity.START).build())
        val end = ParallaxSurface(front, back, builder.underfill(ParallaxOptions.Gravity.END).build())
        assertTrue(start.resolve(200L, reducedMotion = false))
        assertTrue(end.resolve(200L, reducedMotion = false))
        assertEquals(0L, start.poseStartPx)
        assertEquals(200L, end.poseStartPx)
    }

    @Test
    public fun parallaxOversizedScenePansOrHoldsOneLandmarkAccordingToSharedOptions() {
        val front = ParallaxPlaneStrip(400, 0, listOf(ParallaxSceneEntry(1L, 800)))
        val back = ParallaxPlaneStrip(400, 0, listOf(ParallaxSceneEntry(10L, 600)))
        val builder = ParallaxOptions.Builder().sceneMap(ParallaxSceneMap(longArrayOf(1L), longArrayOf(10L)))
        val pan = ParallaxSurface(front, back, builder.interior(ParallaxOptions.Interior.PAN).build())
        val held = ParallaxSurface(front, back, builder.interior(ParallaxOptions.Interior.LANDMARK).build())
        assertTrue(pan.resolve(0L, reducedMotion = false))
        assertTrue(held.resolve(0L, reducedMotion = false))
        assertEquals(0L, pan.poseStartPx)
        assertEquals(-100L, held.poseStartPx)
        assertTrue(pan.resolve(400L, reducedMotion = false))
        assertTrue(held.resolve(400L, reducedMotion = false))
        assertEquals(-200L, pan.poseStartPx)
        assertEquals(-100L, held.poseStartPx)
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
