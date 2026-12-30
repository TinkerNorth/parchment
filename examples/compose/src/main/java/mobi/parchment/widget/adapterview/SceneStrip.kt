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

internal class SceneSizes(
    val gap: Int,
    scenes: List<SceneCell>,
) {
    private val cells = scenes.toList()
    private val positions = HashMap<Long, Int>()
    private val starts = LongArray(cells.size)
    val count = cells.size
    val height: Long

    init {
        require(gap >= 0) { "Negative scene spacing" }
        var end = 0L
        cells.forEachIndexed { index, item ->
            require(positions.put(item.id, index) == null) { "Duplicate scene key ${item.id}" }
            starts[index] = if (index == 0) 0L else end + gap
            end = starts[index] + item.height
        }
        height = end
    }

    operator fun get(index: Int): SceneCell = cells[index]

    fun indexAt(offset: Long): Int {
        val result = starts.binarySearch(offset)
        return if (result >= 0) result else result.inv() - 1
    }

    fun start(index: Int): Long = starts[index]

    fun restore(
        previous: SceneSizes,
        offset: Long,
    ): Long {
        if (previous.count == 0 || count == 0) return 0L
        val leading = previous.indexAt(offset).coerceAtLeast(0)
        val inGap = offset >= previous.start(leading) + previous[leading].height
        val anchor = if (inGap && leading + 1 < previous.count) leading + 1 else leading
        val position = positions[previous[anchor].id] ?: anchor.coerceAtMost(count - 1)
        val clipped = offset - previous.start(anchor)
        return start(position) + clipped.coerceAtMost(cells[position].height - 1L)
    }
}

internal class SceneStrip private constructor(
    private val viewport: Int,
    val sizes: SceneSizes,
) : ParallaxProjection.ViewPlane {
    constructor(viewport: Int, gap: Int, scenes: List<SceneCell>) : this(viewport, SceneSizes(gap, scenes))

    init {
        require(viewport >= 0) { "Negative viewport height" }
    }

    val maximum = (sizes.height - viewport).coerceAtLeast(0)

    fun resized(height: Int): SceneStrip = if (viewport == height) this else SceneStrip(height, sizes)

    override fun count(): Int = sizes.count

    override fun viewport(): Int = viewport

    override fun spacing(): Int = sizes.gap

    override fun circular(): Boolean = false

    override fun generation(): Long = 0L

    override fun key(cell: Int): Long = sizes[cell].id

    override fun extent(cell: Int): Long = sizes[cell].height.toLong()

    override fun distance(
        first: Int,
        last: Int,
        traverse: Boolean,
    ): Long = sizes.start(last) - sizes.start(first)
}

internal class PairedScenes(
    val foreground: SceneStrip,
    val background: SceneStrip,
    private val options: ParallaxOptions = ParallaxOptions.DEFAULT,
) {
    private val projection = ParallaxProjection()

    fun resized(height: Int): PairedScenes =
        if (height == foreground.viewport() && height == background.viewport()) {
            this
        } else {
            PairedScenes(foreground.resized(height), background.resized(height), options)
        }

    fun at(
        requested: Long,
        reducedMotion: Boolean = false,
    ): ScenePosition? {
        val offset = requested.coerceIn(0L, foreground.maximum)
        val cell = foreground.sizes.indexAt(offset)
        if (cell < 0) return null
        val resolved =
            projection.resolve(
                foreground,
                cell,
                foreground.sizes.start(cell) - offset,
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
