// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

internal class ParallaxSceneEntry(
    val id: Long,
    val heightPx: Int,
) {
    init {
        require(heightPx > 0) { "Parallax scene height must be positive." }
    }
}

internal class ParallaxPoseResult(
    val sceneIndex: Int,
    val startPx: Long,
    val subpixel: Double,
    val isolated: Boolean,
)

internal class ParallaxPlaneStrip(
    val viewportPx: Int,
    val gapPx: Int,
    scenes: List<ParallaxSceneEntry>,
) : ParallaxProjection.Plane {
    val entries: List<ParallaxSceneEntry> = scenes.toList()
    val starts: LongArray = LongArray(entries.size)
    val totalHeight: Long
    val maximumScroll: Long

    init {
        var cursor = 0L
        for (index in entries.indices) {
            starts[index] = if (index == 0) 0L else cursor + gapPx.toLong()
            cursor = starts[index] + entries[index].heightPx.toLong()
        }
        totalHeight = cursor
        maximumScroll = (totalHeight - viewportPx.toLong()).coerceAtLeast(0L)
    }

    override fun count(): Int = entries.size

    override fun viewport(): Int = viewportPx

    override fun spacing(): Int = gapPx

    override fun circular(): Boolean = false

    override fun generation(): Long = 0L

    override fun key(cell: Int): Long = entries[cell].id

    override fun extent(cell: Int): Long = entries[cell].heightPx.toLong()

    override fun distance(
        first: Int,
        last: Int,
        traverse: Boolean,
    ): Long = starts[last] - starts[first]
}

/**
 * Thin bridge over package-private [ParallaxProjection].
 */
internal class ParallaxSurface(
    val foreground: ParallaxPlaneStrip,
    val background: ParallaxPlaneStrip,
    private val options: ParallaxOptions,
) {
    private val projection = ParallaxProjection()

    fun resolve(
        scrollOffset: Long,
        reducedMotion: Boolean,
    ): ParallaxPoseResult? {
        if (foreground.entries.isEmpty()) return null
        val clamped = scrollOffset.coerceIn(0L, foreground.maximumScroll)
        val cell = findSceneAt(foreground.starts, clamped)
        val ok =
            projection.resolve(
                foreground,
                cell,
                foreground.starts[cell] - clamped,
                SnapPosition.center,
                background,
                options,
                reducedMotion,
            )
        return if (ok) {
            ParallaxPoseResult(projection.mScene, projection.mStart, projection.mSubpixel, projection.mIsolated)
        } else {
            null
        }
    }

    private fun findSceneAt(
        starts: LongArray,
        offset: Long,
    ): Int {
        var low = 0
        var high = starts.lastIndex
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            if (starts[mid] <= offset) low = mid else high = mid - 1
        }
        return low
    }
}
