// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.r8

import mobi.parchment.engine.CarouselEngine
import mobi.parchment.engine.ExtentSumEngine
import mobi.parchment.engine.GridSpanEngine
import mobi.parchment.engine.ParallaxProjectionEngine
import mobi.parchment.engine.PatternViewportEngine
import mobi.parchment.engine.ScrollPhysicsEngine
import mobi.parchment.engine.SpatialIndexEngine

internal object R8EngineSpiProbe {
    fun verify(): Long {
        val ratios = SpatialIndexEngine.AspectRatioLookup { pos -> if (pos % 2 == 0) 1.0f else 1.5f }
        val masonry = SpatialIndexEngine.masonry(ratios, 320, 2, 4, 4)
        masonry.ensureThrough(400L, 12)
        val justified = SpatialIndexEngine.justified(ratios, 320, 120, 4)
        justified.ensureThrough(400L, 12)
        val carousel = CarouselEngine.create(360, 4, 180, 48, CarouselEngine.Preset.MULTI_BROWSE, 12, false)
        val projection = ParallaxProjectionEngine()
        val plane = ParallaxProjectionEngine.StripPlane(360, 0, LongArray(12) { it.toLong() }, IntArray(12) { 160 })
        val resolved =
            projection.resolveStripOffset(plane, 24L, plane, ParallaxProjectionEngine.Config(), false)
        check(resolved) { "ParallaxProjectionEngine failed under R8" }
        val group =
            PatternViewportEngine.GroupSpec.of(
                true,
                listOf(
                    PatternViewportEngine.TileSpec(0, 0, 2, 2),
                    PatternViewportEngine.TileSpec(0, 2, 1, 1),
                    PatternViewportEngine.TileSpec(1, 2, 1, 1),
                ),
            )
        val template = PatternViewportEngine.Template.of(true, listOf(group))
        val pattern = PatternViewportEngine.forChapters(template, intArrayOf(0), 12, 320, 4, 1f)
        val extents = ExtentSumEngine()
        extents.appendRun(12, 96L)
        val spans = GridSpanEngine.fixed(320, 4, 2, null)
        val omega = ScrollPhysicsEngine.chooseSnapOmega(120.0, 400.0, 320f)
        return masonry.totalExtent() +
            justified.totalExtent() +
            carousel.maxScroll() +
            projection.start() +
            pattern.totalLength() +
            extents.totalExtent() +
            spans.spanWidth(0, 2).toLong() +
            omega.toLong()
    }
}
