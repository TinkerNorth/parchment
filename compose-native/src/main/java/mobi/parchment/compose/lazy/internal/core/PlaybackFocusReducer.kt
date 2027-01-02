// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.computeItemVisibleFraction
import kotlin.math.abs

private const val HALF = 0.5f

/** Keeps a reference to the winning layout item. No candidate objects escape the scan. */
private class PlaybackCandidate {
    @JvmField var item: ParchmentItemInfo? = null

    @JvmField var distance = 0f
    private var fraction = 0f

    fun consider(
        candidate: ParchmentItemInfo,
        normalizedDistance: Float,
        visibleFraction: Float,
    ) {
        val current = item
        val tied = normalizedDistance == distance
        val preferIndex = visibleFraction == fraction && current != null && candidate.index < current.index
        val winsTie = tied && (visibleFraction > fraction || preferIndex)
        if (current == null || normalizedDistance < distance || winsTie) {
            item = candidate
            distance = normalizedDistance
            fraction = visibleFraction
        }
    }
}

/** Selects a winner from layout values alone, independently of snapshot, lifecycle and timer ownership. */
internal class PlaybackFocusReducer(
    private val config: ParchmentPlaybackFocusConfig,
) {
    private val best = PlaybackCandidate()
    private val closest = PlaybackCandidate()
    private var activeDistance = 0f
    private var focused: ParchmentItemInfo? = null
    private var pendingKey = 0L
    private var pendingSince = NO_DEADLINE
    private var focusedKey = 0L
    private var hasFocus = false
    private var lastFocusedIndex = -1
    private var travelDirection = 0

    @JvmField var active: ParchmentItemInfo? = null

    fun reportFocus(
        index: Int,
        key: Long,
    ): Boolean {
        if (hasFocus && lastFocusedIndex == index && focusedKey == key) return false
        if (lastFocusedIndex >= 0 && lastFocusedIndex != index) {
            travelDirection = index.compareTo(lastFocusedIndex)
        }
        focusedKey = key
        hasFocus = true
        lastFocusedIndex = index
        return true
    }

    fun clearReportedFocus(key: Long = focusedKey): Boolean {
        val changed = hasFocus && focusedKey == key
        if (changed) hasFocus = false
        return changed
    }

    fun clear() {
        active = null
        pendingSince = NO_DEADLINE
        resetScan()
    }

    fun evaluate(
        info: ParchmentLayoutInfo,
        layoutDirection: LayoutDirection,
        tooFast: Boolean,
        nowMillis: Long,
        isPlayable: ParchmentPlaybackEligibility,
    ): Long {
        val previous = active
        active = null
        resetScan()
        val vertical = info.orientation == Orientation.Vertical
        val viewport = if (vertical) info.viewportSize.height else info.viewportSize.width
        if (viewport <= 0) return transition(null, nowMillis)
        val mirrored =
            CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, layoutDirection)
        val target = if (mirrored) 1f - config.targetFocusFraction else config.targetFocusFraction
        val line = viewport * target
        val visible = info.visibleItemsInfo
        for (i in visible.indices) {
            val item = visible[i]
            if (isPlayable(item.index, item.key)) {
                val start = if (vertical) item.offset.y else item.offset.x
                val extent = if (vertical) item.size.height else item.size.width
                val distance = abs(start + extent * HALF - line) / viewport
                consider(item, distance, computeItemVisibleFraction(info, item), previous)
            }
        }
        val desired = if (tooFast) null else focused ?: selectWinner()
        return transition(desired, nowMillis)
    }

    fun anchorIndex(): Int = (focused ?: active ?: best.item ?: closest.item)?.index ?: -1

    fun direction(scrollDirection: Int): Int {
        val navigating = focused != null && travelDirection != 0
        return if (navigating) travelDirection else scrollDirection
    }

    private fun resetScan() {
        best.item = null
        closest.item = null
        focused = null
    }

    private fun consider(
        item: ParchmentItemInfo,
        distance: Float,
        fraction: Float,
        previous: ParchmentItemInfo?,
    ) {
        closest.consider(item, distance, fraction)
        val focusPreferred = config.preferFocusedItem && hasFocus && item.key == focusedKey
        if (focusPreferred && fraction > 0f) focused = item
        val eligible = fraction >= config.minVisibleFraction
        val canRetain = eligible || item === focused
        if (previous != null && item.key == previous.key && canRetain) {
            active = item
            activeDistance = distance
        }
        if (eligible) best.consider(item, distance, fraction)
    }

    private fun selectWinner(): ParchmentItemInfo? =
        if (active == null || activeDistance - best.distance > config.hysteresisFraction) best.item else active

    private fun transition(
        desired: ParchmentItemInfo?,
        now: Long,
    ): Long {
        val current = active
        val challenger = desired != null && (current == null || current.key != desired.key)
        if (challenger && config.dwellMillis != 0L) {
            if (pendingSince == NO_DEADLINE || pendingKey != desired.key) {
                pendingKey = desired.key
                pendingSince = now
            }
            val elapsed = (now - pendingSince).coerceAtLeast(0L)
            if (elapsed < config.dwellMillis) return config.dwellMillis - elapsed
        }
        active = desired
        pendingSince = NO_DEADLINE
        return NO_DEADLINE
    }
}
