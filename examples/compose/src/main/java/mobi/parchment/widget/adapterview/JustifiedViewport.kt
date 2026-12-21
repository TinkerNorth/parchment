// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

internal interface JustifiedPhotos : ItemAspectRatios {
    val itemCount: Int
}

internal data class VisiblePhoto(
    val position: Int,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

internal class JustifiedViewport(
    val width: Int,
    targetHeight: Int,
    gap: Int,
    photos: JustifiedPhotos,
) {
    private var album = photos
    private val index = JustifiedIndex(::aspectRatio, width, targetHeight, gap)

    init {
        require(photos.itemCount >= 0) { "Negative photo count" }
    }

    private fun aspectRatio(position: Int): Float = album.getItemAspectRatio(position)

    /** The next snapshot must preserve the order and ratios of the existing prefix. */
    fun append(next: JustifiedPhotos) {
        require(next.itemCount > album.itemCount) { "Expected additional photos" }
        index.invalidateFrom(album.itemCount)
        album = next
    }

    fun offsetFor(
        position: Int,
        edge: Int,
        extent: Int,
    ): Long {
        index.ensurePosition(position, album.itemCount)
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
    ): List<VisiblePhoto> {
        if (extent <= 0) return emptyList()
        val end = offset.coerceAtMost(Long.MAX_VALUE - extent) + extent
        val count = index.collectVisible(offset, end, album.itemCount)
        return List(count) { slot -> photo(index.visiblePosition(slot), offset) }
    }

    fun gapPhoto(offset: Long): VisiblePhoto? {
        val position = index.gapAnchor(offset, album.itemCount)
        return if (position < 0) null else photo(position, offset)
    }

    private fun photo(
        position: Int,
        offset: Long,
    ): VisiblePhoto {
        val top = index.top(position)
        return VisiblePhoto(
            position,
            index.left(position),
            (top - offset).toInt(),
            index.width(position),
            (index.bottom(position) - top).toInt(),
        )
    }
}
