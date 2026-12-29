// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.widget.adapterview.ParallaxSceneEntry
import mobi.parchment.widget.adapterview.gridview.GridSpanSurface

internal class GridPaneGeometry(
    @JvmField val split: ParchmentHingePaneSplit,
    @JvmField val breadthPx: Int,
    horizontalSpacingPx: Int,
    @JvmField val totalLanes: Int,
) {
    private val leftSpacing: Int = resolvePaneSpacing(split.leftPaneWidthPx, split.leftLaneCount, horizontalSpacingPx)
    private val rightSpacing: Int =
        resolvePaneSpacing(split.rightPaneWidthPx, split.rightLaneCount, horizontalSpacingPx)
    private val leftBase: Int
    private val leftExtra: Int
    private val rightBase: Int
    private val rightExtra: Int

    init {
        val leftUsable = (split.leftPaneWidthPx - leftSpacing * (split.leftLaneCount - 1)).coerceAtLeast(0)
        leftBase = leftUsable / split.leftLaneCount
        leftExtra = leftUsable % split.leftLaneCount
        val rightUsable = (split.rightPaneWidthPx - rightSpacing * (split.rightLaneCount - 1)).coerceAtLeast(0)
        rightBase = rightUsable / split.rightLaneCount
        rightExtra = rightUsable % split.rightLaneCount
    }

    fun laneLeft(laneIndex: Int): Int =
        if (laneIndex < split.leftLaneCount) {
            laneIndex * (leftBase + leftSpacing) + minOf(laneIndex, leftExtra)
        } else {
            val rightIndex = laneIndex - split.leftLaneCount
            split.rightPaneStartPx + rightIndex * (rightBase + rightSpacing) + minOf(rightIndex, rightExtra)
        }

    fun laneRight(laneIndex: Int): Int {
        val left = laneLeft(laneIndex)
        return if (laneIndex < split.leftLaneCount) {
            val width = (leftBase + if (laneIndex < leftExtra) 1 else 0).coerceAtLeast(1)
            minOf(left + width, split.leftPaneWidthPx)
        } else {
            val rightIndex = laneIndex - split.leftLaneCount
            val width = (rightBase + if (rightIndex < rightExtra) 1 else 0).coerceAtLeast(1)
            minOf(left + width, split.rightPaneStartPx + split.rightPaneWidthPx)
        }
    }

    fun spanWidth(
        laneIndex: Int,
        spanCount: Int,
    ): Int {
        if (laneIndex == 0 && spanCount >= totalLanes) return breadthPx.coerceAtLeast(1)
        val endLane = (laneIndex + spanCount - 1).coerceIn(laneIndex, totalLanes - 1)
        return (laneRight(endLane) - laneLeft(laneIndex)).coerceAtLeast(1)
    }
}

internal fun resolveGridPaneGeometry(
    hingeBounds: ParchmentHingeBounds,
    viewportWidthPx: Int,
    padding: ResolvedContentPadding,
    layoutDirection: LayoutDirection,
    spans: GridSpanSurface,
): GridPaneGeometry? {
    val active = hingeBounds.isVerticalHinge && hingeBounds.isSeparating && !hingeBounds.isEmpty && spans.laneCount >= 2
    if (!active || spans.breadthPx <= 0) return null
    val physicalLeft = hingeBounds.leftPx.coerceIn(0, viewportWidthPx)
    val physicalRight = hingeBounds.rightPx.coerceIn(physicalLeft, viewportWidthPx)
    val logicalLeft = if (layoutDirection == LayoutDirection.Rtl) viewportWidthPx - physicalRight else physicalLeft
    val logicalRight = if (layoutDirection == LayoutDirection.Rtl) viewportWidthPx - physicalLeft else physicalRight
    val localLeft = logicalLeft - padding.crossStartPx
    val localRight = logicalRight - padding.crossStartPx
    val localHinge =
        ParchmentHingeBounds(
            leftPx = localLeft,
            topPx = hingeBounds.topPx,
            rightPx = localRight,
            bottomPx = hingeBounds.bottomPx,
            isVerticalHinge = true,
            isSeparating = true,
        )
    val split = localHinge.computeBookPaneSplit(spans.breadthPx, spans.laneCount, spans.horizontalSpacingPx)
    return if (split.isSplit) {
        GridPaneGeometry(split, spans.breadthPx, spans.horizontalSpacingPx, spans.laneCount)
    } else {
        null
    }
}

internal class TabletopStageSplit(
    @JvmField val upperPaneHeightPx: Int,
    @JvmField val lowerPaneTopPx: Int,
    @JvmField val lowerPaneHeightPx: Int,
) {
    fun upperWindow(clips: MutableMap<StageSlotKey, ScenePaneClip>): TabletopPaneWindow =
        TabletopPaneWindow(
            yOffsetPx = 0,
            clipMinYPx = 0,
            clipMaxYPx = upperPaneHeightPx,
            clipStore = clips,
        )

    fun lowerWindow(
        stageHeightPx: Int,
        clips: MutableMap<StageSlotKey, ScenePaneClip>,
    ): TabletopPaneWindow = TabletopPaneWindow(lowerPaneTopPx, lowerPaneTopPx, stageHeightPx, clips)
}

internal class ScenePaneClip {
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
        val visualTop = placedYPx.toFloat() + subpixelPx
        val maxExtent = extentPx.toFloat()
        val nextTop = (clipMinYPx.toFloat() - visualTop).coerceIn(0f, maxExtent)
        val nextBottom = (clipMaxYPx.toFloat() - visualTop).coerceIn(nextTop, maxExtent)
        clip.topPx = nextTop
        clip.bottomPx = nextBottom
        return clip
    }
}

internal class TabletopBgEntriesCache {
    private var lastSource: List<ParallaxSceneEntry>? = null
    private var lastMaxHeight: Int = -1
    private var lastConstrained: List<ParallaxSceneEntry>? = null

    fun resolve(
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

internal fun resolveTabletopStageSplit(
    hingeBounds: ParchmentHingeBounds,
    stageHeightPx: Int,
): TabletopStageSplit? {
    val active = !hingeBounds.isVerticalHinge && hingeBounds.isSeparating && !hingeBounds.isEmpty && stageHeightPx > 0
    if (!active) return null
    val upperHeight = hingeBounds.topPx.coerceIn(0, stageHeightPx)
    val lowerTop = hingeBounds.bottomPx.coerceIn(upperHeight, stageHeightPx)
    val lowerHeight = stageHeightPx - lowerTop
    return if (upperHeight > 0 && lowerHeight > 0) {
        TabletopStageSplit(upperHeight, lowerTop, lowerHeight)
    } else {
        null
    }
}

internal fun constrainBackgroundEntriesToPane(
    entries: List<ParallaxSceneEntry>,
    maxPaneHeightPx: Int,
): List<ParallaxSceneEntry> {
    val safeLimit = maxPaneHeightPx.coerceAtLeast(1)
    var needsClamp = false
    for (i in entries.indices) {
        if (entries[i].heightPx > safeLimit) {
            needsClamp = true
            break
        }
    }
    return if (!needsClamp) {
        entries
    } else {
        List(entries.size) { index ->
            val entry = entries[index]
            val clamped = entry.heightPx.coerceAtMost(safeLimit).coerceAtLeast(1)
            if (clamped == entry.heightPx) entry else ParallaxSceneEntry(entry.id, clamped)
        }
    }
}

private fun resolvePaneSpacing(
    paneWidthPx: Int,
    laneCount: Int,
    requestedSpacingPx: Int,
): Int {
    if (laneCount <= 1 || requestedSpacingPx <= 0) return 0
    val maxTotalGap = (paneWidthPx - laneCount).coerceAtLeast(0)
    return minOf(requestedSpacingPx, maxTotalGap / (laneCount - 1))
}
