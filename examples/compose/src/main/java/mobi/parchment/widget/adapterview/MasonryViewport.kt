// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

internal interface MasonryPhotos : ItemAspectRatios {
    val itemCount: Int
}

internal data class MasonryTile(
    val position: Int,
    val lane: Int,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

internal class MasonryViewport(
    val width: Int,
    minimumLane: Int,
    gap: Int,
    photos: MasonryPhotos,
) {
    private var album = photos
    private val index: MasonryIndex

    init {
        require(minimumLane > 0 && gap >= 0) { "Expected a positive minimum width and nonnegative spacing" }
        require(photos.itemCount >= 0) { "Negative photo count" }
        val lanes = ((width.toLong() + gap) / (minimumLane.toLong() + gap)).coerceAtLeast(1L)
        index = MasonryIndex({ album.getItemAspectRatio(it) }, width, lanes.toInt(), gap, gap)
    }

    /** Positions before firstChanged must retain their original order and aspect ratios. */
    fun replace(
        next: MasonryPhotos,
        firstChanged: Int,
    ) {
        require(firstChanged in 0..minOf(album.itemCount, next.itemCount)) { "Invalid unchanged prefix" }
        index.invalidateFrom(firstChanged)
        album = next
    }

    fun offsetFor(
        position: Int,
        edge: Int,
        extent: Int,
    ): Long {
        require(position in 0 until album.itemCount) { "Unavailable photo" }
        if (extent <= 0 || width == 0) return 0L
        return constrain(index.top(position) - edge, extent)
    }

    fun constrain(
        requested: Long,
        extent: Int,
    ): Long {
        if (extent <= 0 || width == 0) return 0L
        val offset = requested.coerceIn(0L, Long.MAX_VALUE - extent)
        index.ensureThrough(offset + extent, album.itemCount)
        val maximum = (index.knownHeight() - extent).coerceAtLeast(0L)
        return if (index.packedCount() < album.itemCount) offset else offset.coerceAtMost(maximum)
    }

    fun visible(
        offset: Long,
        extent: Int,
    ): List<MasonryTile> {
        if (extent <= 0) return emptyList()
        val count = collect(offset, extent)
        return List(count) { slot -> tile(index.visiblePosition(slot), offset) }
    }

    fun leadingTile(
        offset: Long,
        extent: Int,
    ): MasonryTile? {
        if (collect(offset, extent) == 0) return gapTile(offset)
        return tile(index.visiblePosition(0), offset)
    }

    private fun collect(
        offset: Long,
        extent: Int,
    ): Int {
        val end = offset.coerceAtMost(Long.MAX_VALUE - extent) + extent
        return index.collectVisible(offset, end, album.itemCount)
    }

    fun gapTile(offset: Long): MasonryTile? {
        val position = index.gapAnchor(offset, album.itemCount)
        return if (position < 0) null else tile(position, offset)
    }

    private fun tile(
        position: Int,
        offset: Long,
    ): MasonryTile {
        val top = index.top(position)
        return MasonryTile(
            position,
            index.lane(position),
            index.left(position),
            (top - offset).toInt(),
            index.width(position),
            (index.bottom(position) - top).toInt(),
        )
    }
}
