// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

internal object R8GeometrySpiProbe {
    fun verify(): Long {
        val ratios = FixedRatios()
        val masonry = MasonryIndex(ratios, 320, 2, 4, 4)
        masonry.ensureThrough(400L, 12)
        val justified = JustifiedIndex(ratios, 320, 120, 4)
        justified.ensureThrough(400L, 12)
        val carousel = CarouselGeometry(360, 4, 180, 48, true, 12)
        val projection = ParallaxProjection()
        val plane = FixedPlane(12, 160L, 360)
        val resolved = projection.resolve(plane, 0, -24L, SnapPosition.center, plane, ParallaxOptions.DEFAULT, false)
        check(resolved) { "ParallaxProjection failed under R8" }
        return masonry.knownHeight() + justified.knownHeight() + carousel.maxScroll() + projection.mStart
    }

    private class FixedRatios : ItemAspectRatios {
        override fun getItemAspectRatio(position: Int): Float = if (position % 2 == 0) 1.0f else 1.5f
    }

    private class FixedPlane(
        private val count: Int,
        private val cellHeight: Long,
        private val viewportHeight: Int,
    ) : ParallaxProjection.Plane {
        override fun count(): Int = count

        override fun viewport(): Int = viewportHeight

        override fun spacing(): Int = 0

        override fun circular(): Boolean = false

        override fun generation(): Long = 1L

        override fun key(cell: Int): Long = cell.toLong()

        override fun extent(cell: Int): Long = cellHeight

        override fun distance(
            first: Int,
            last: Int,
            traverse: Boolean,
        ): Long = (last - first) * cellHeight
    }
}
