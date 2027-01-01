// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.internal.core.PackedTileLimit
import mobi.parchment.engine.ParallaxProjectionEngine
import mobi.parchment.widget.adapterview.ParallaxOptions

private const val HASH_MULTIPLIER = 31

internal class ParallaxSceneEntry(
    @JvmField val id: Long,
    @JvmField val heightPx: Int,
) {
    init {
        require(heightPx > 0) { "Parallax scene height must be positive." }
    }
}

internal class ParallaxPlaneStrip(
    @JvmField val viewportPx: Int,
    @JvmField val gapPx: Int,
    scenes: List<ParallaxSceneEntry>,
    @JvmField val maxSceneHeight: Int = PackedTileLimit.maxExtentPx(0),
) {
    @JvmField val entries: List<ParallaxSceneEntry> =
        scenes.map { if (it.heightPx > maxSceneHeight) ParallaxSceneEntry(it.id, maxSceneHeight) else it }

    @JvmField internal val enginePlane: ParallaxProjectionEngine.StripPlane

    @JvmField val starts: LongArray

    @JvmField val totalHeight: Long

    @JvmField val maximumScroll: Long

    init {
        val ids = LongArray(entries.size) { entries[it].id }
        val heights = IntArray(entries.size) { entries[it].heightPx }
        enginePlane = ParallaxProjectionEngine.StripPlane(viewportPx, gapPx, ids, heights)
        starts = LongArray(entries.size) { enginePlane.startOf(it) }
        totalHeight = enginePlane.totalExtent()
        maximumScroll = enginePlane.maximumScroll()
    }
}

internal class ParallaxSurface(
    @JvmField val foreground: ParallaxPlaneStrip,
    @JvmField val background: ParallaxPlaneStrip,
    options: ParallaxOptions,
) {
    private val engine: ParallaxProjectionEngine = ParallaxProjectionEngine()
    private val engineConfig: ParallaxProjectionEngine.Config =
        ParallaxOptions.Projection.configure(options, ParallaxProjectionEngine.Config())

    val poseSceneIndex: Int
        get() = engine.scene()
    val poseStartPx: Long
        get() = engine.start()
    val poseSubpixel: Double
        get() = engine.subpixel()
    val poseIsolated: Boolean
        get() = engine.isIsolated()

    fun resolve(
        scrollOffset: Long,
        reducedMotion: Boolean,
    ): Boolean =
        foreground.entries.isNotEmpty() &&
            engine.resolveStripOffset(
                foreground.enginePlane,
                scrollOffset,
                background.enginePlane,
                engineConfig,
                reducedMotion,
            )
}

internal class ParallaxStripCache {
    private var strip: ParallaxPlaneStrip? = null
    private var entries: List<ParallaxSceneEntry>? = null

    fun resolve(
        viewport: IntSize,
        gapPx: Int,
        entries: List<ParallaxSceneEntry>,
    ): ParallaxPlaneStrip {
        val current = strip
        val limit = PackedTileLimit.maxExtentPx(viewport.width)
        val geometryMatches =
            current != null &&
                current.viewportPx == viewport.height &&
                current.gapPx == gapPx &&
                current.maxSceneHeight == limit
        if (geometryMatches && entriesMatch(this.entries, entries)) {
            this.entries = entries
            return current
        }
        val built = ParallaxPlaneStrip(viewport.height, gapPx, entries, limit)
        strip = built
        this.entries = entries
        return built
    }

    fun clear() {
        strip = null
        entries = null
    }

    private fun entriesMatch(
        previous: List<ParallaxSceneEntry>?,
        next: List<ParallaxSceneEntry>,
    ): Boolean {
        if (previous === next) return true
        var matches = false
        if (previous != null && previous.size == next.size) {
            matches = true
            for (i in previous.indices) {
                if (previous[i].id != next[i].id || previous[i].heightPx != next[i].heightPx) {
                    matches = false
                    break
                }
            }
        }
        return matches
    }
}

internal class ParallaxSurfaceCache {
    private val backgroundCache = ParallaxStripCache()
    private var surface: ParallaxSurface? = null
    private var foregroundStrip: ParallaxPlaneStrip? = null
    private var backgroundStrip: ParallaxPlaneStrip? = null
    private var options: ParallaxOptions? = null

    fun clear() {
        backgroundCache.clear()
        surface = null
        foregroundStrip = null
        backgroundStrip = null
        options = null
    }

    fun resolve(
        fgStrip: ParallaxPlaneStrip,
        bgViewport: IntSize,
        bgGapPx: Int,
        bgEntries: List<ParallaxSceneEntry>,
        options: ParallaxOptions,
    ): ParallaxSurface {
        val bgStrip = backgroundCache.resolve(bgViewport, bgGapPx, bgEntries)
        val current = surface
        val stripsMatch = foregroundStrip === fgStrip && backgroundStrip === bgStrip
        if (current != null && stripsMatch && this.options == options) {
            return current
        }
        val built = ParallaxSurface(fgStrip, bgStrip, options)
        surface = built
        foregroundStrip = fgStrip
        backgroundStrip = bgStrip
        this.options = options
        return built
    }
}

internal class StageSlotKey(
    @JvmField val decorative: Boolean,
    @JvmField val sceneId: Long,
    @JvmField val layerId: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is StageSlotKey &&
            decorative == other.decorative &&
            sceneId == other.sceneId &&
            layerId == other.layerId
    }

    override fun hashCode(): Int {
        var result = decorative.hashCode()
        result = HASH_MULTIPLIER * result + sceneId.hashCode()
        return HASH_MULTIPLIER * result + layerId
    }
}

internal class TwoPlaneParallaxCache {
    @JvmField val foregroundCache = ParallaxStripCache()

    @JvmField val surfaceCache = ParallaxSurfaceCache()

    @JvmField val paneClips = HashMap<StageSlotKey, ScenePaneClip>()
    private var lastSource: List<ParallaxSceneEntry>? = null
    private var lastMaxHeight: Int = -1
    private var lastConstrained: List<ParallaxSceneEntry>? = null

    fun clearTabletop() {
        paneClips.clear()
        lastSource = null
        lastConstrained = null
    }

    fun finishTabletopFrame() {
        val clips = paneClips.values.iterator()
        while (clips.hasNext()) {
            val clip = clips.next()
            if (!clip.used) clips.remove()
            clip.used = false
        }
    }

    fun resolveTabletopBgEntries(
        entries: List<ParallaxSceneEntry>,
        maxPaneHeightPx: Int,
    ): List<ParallaxSceneEntry> {
        val cached = lastConstrained
        if (cached != null && lastSource === entries && lastMaxHeight == maxPaneHeightPx) {
            return cached
        }
        val constrained = constrainBackgroundEntriesToPane(entries, maxPaneHeightPx)
        lastSource = entries
        lastMaxHeight = maxPaneHeightPx
        lastConstrained = constrained
        return constrained
    }
}

internal class MultiLayerParallaxCache {
    @JvmField val foregroundCache: ParallaxStripCache = ParallaxStripCache()
    private val layerCaches = HashMap<Int, ParallaxSurfaceCache>()

    val cachedLayerCount: Int
        get() = layerCaches.size

    fun resolveLayerSurface(
        layerId: Int,
        fgStrip: ParallaxPlaneStrip,
        bgViewport: IntSize,
        layer: PreparedParallaxLayer,
        options: ParallaxOptions,
    ): ParallaxSurface {
        val surfaceCache = layerCaches.getOrPut(layerId) { ParallaxSurfaceCache() }
        return surfaceCache.resolve(fgStrip, bgViewport, layer.gapPx, layer.entries, options)
    }

    fun pruneInactive(activeLayerIds: Set<Int>) {
        if (layerCaches.size <= activeLayerIds.size) return
        val iterator = layerCaches.keys.iterator()
        while (iterator.hasNext()) {
            if (iterator.next() !in activeLayerIds) {
                iterator.remove()
            }
        }
    }
}

internal class TabletopStageSplit(
    @JvmField val upperPaneHeightPx: Int,
    @JvmField val lowerPaneTopPx: Int,
    @JvmField val lowerPaneHeightPx: Int,
) {
    fun upperWindow(clips: MutableMap<StageSlotKey, ScenePaneClip>): TabletopPaneWindow {
        val maxY = upperPaneHeightPx
        return TabletopPaneWindow(0, 0, maxY, clips)
    }

    fun lowerWindow(
        stageHeightPx: Int,
        clips: MutableMap<StageSlotKey, ScenePaneClip>,
    ): TabletopPaneWindow {
        val top = lowerPaneTopPx
        return TabletopPaneWindow(top, top, stageHeightPx, clips)
    }
}

internal class ScenePaneClip {
    @JvmField var used: Boolean = false
    var topPx: Float by mutableFloatStateOf(0f)
    var bottomPx: Float by mutableFloatStateOf(Float.POSITIVE_INFINITY)
}

internal class TabletopPaneWindow(
    @JvmField val yOffsetPx: Int,
    @JvmField val clipMinYPx: Int,
    @JvmField val clipMaxYPx: Int,
    @JvmField val clipStore: MutableMap<StageSlotKey, ScenePaneClip>,
) {
    fun updateClip(
        slot: StageSlotKey,
        placedYPx: Int,
        subpixelPx: Float,
        extentPx: Int,
    ): ScenePaneClip {
        val clip = clipStore.getOrPut(slot) { ScenePaneClip() }
        clip.used = true
        val visualTop = placedYPx.toFloat() + subpixelPx
        val maxExtent = extentPx.toFloat()
        val nextTop = (clipMinYPx.toFloat() - visualTop).coerceIn(0f, maxExtent)
        val nextBottom = (clipMaxYPx.toFloat() - visualTop).coerceIn(nextTop, maxExtent)
        clip.topPx = nextTop
        clip.bottomPx = nextBottom
        return clip
    }
}
