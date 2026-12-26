// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

/**
 * Thin bridge over package-private [CarouselGeometry].
 */
internal class CarouselSurface(
    widthPx: Int,
    spacingPx: Int,
    preferredCardWidthPx: Int,
    previewPx: Int,
    multiBrowse: Boolean,
    val itemCount: Int,
) {
    private val geometry =
        CarouselGeometry(
            widthPx,
            spacingPx,
            preferredCardWidthPx,
            previewPx,
            multiBrowse,
            itemCount,
        )

    val fullWidth: Int
        get() = geometry.fullWidth()

    val largeCount: Int
        get() = geometry.largeCount()

    val step: Int
        get() = geometry.step()

    val maxScroll: Long
        get() = geometry.maxScroll()

    fun clamp(scroll: Long): Long = geometry.clamp(scroll)

    fun focalScroll(position: Int): Long = geometry.focalScroll(position)

    fun first(scroll: Long): Int = geometry.first(scroll)

    fun endExclusive(scroll: Long): Int = geometry.endExclusive(scroll)

    fun start(
        position: Int,
        scroll: Long,
    ): Int = geometry.start(position, scroll)

    fun end(
        position: Int,
        scroll: Long,
    ): Int = geometry.end(position, scroll)
}
