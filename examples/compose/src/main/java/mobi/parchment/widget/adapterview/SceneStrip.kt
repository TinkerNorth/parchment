// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

internal data class SceneCell(
    val id: Long,
    val height: Int,
) {
    init {
        require(height > 0) { "Scene height must be positive" }
    }
}

internal data class ScenePosition(
    val index: Int,
    val top: Long,
    val fraction: Double,
    val isolated: Boolean,
)

internal class SceneStrip(
    private val viewport: Int,
    private val gap: Int,
    scenes: List<SceneCell>,
) : ParallaxProjection.Plane {
    private val cells = scenes.toList()
    private val starts = LongArray(cells.size)
    val maximum: Long

    init {
        require(viewport >= 0 && gap >= 0) { "Negative viewport or spacing" }
        val keys = HashSet<Long>()
        var end = 0L
        cells.forEachIndexed { index, item ->
            require(keys.add(item.id)) { "Duplicate scene key ${item.id}" }
            starts[index] = if (index == 0) 0L else end + gap
            end = starts[index] + item.height
        }
        maximum = (end - viewport).coerceAtLeast(0)
    }

    fun indexAt(offset: Long): Int {
        val result = starts.binarySearch(offset)
        return if (result >= 0) result else result.inv() - 1
    }

    fun start(index: Int): Long = starts[index]

    override fun count(): Int = cells.size

    override fun viewport(): Int = viewport

    override fun spacing(): Int = gap

    override fun circular(): Boolean = false

    override fun generation(): Long = 0L

    override fun key(cell: Int): Long = cells[cell].id

    override fun extent(cell: Int): Long = cells[cell].height.toLong()

    override fun distance(
        first: Int,
        last: Int,
        traverse: Boolean,
    ): Long = starts[last] - starts[first]
}

internal class PairedScenes(
    val foreground: SceneStrip,
    val background: SceneStrip,
    private val options: ParallaxOptions = ParallaxOptions.DEFAULT,
) {
    private val projection = ParallaxProjection()

    fun at(
        requested: Long,
        reducedMotion: Boolean = false,
    ): ScenePosition? {
        val offset = requested.coerceIn(0L, foreground.maximum)
        val cell = foreground.indexAt(offset)
        if (cell < 0) return null
        val resolved =
            projection.resolve(
                foreground,
                cell,
                foreground.start(cell) - offset,
                SnapPosition.center,
                background,
                options,
                reducedMotion,
            )
        return if (resolved) {
            ScenePosition(projection.mScene, projection.mStart, projection.mSubpixel, projection.mIsolated)
        } else {
            null
        }
    }
}
