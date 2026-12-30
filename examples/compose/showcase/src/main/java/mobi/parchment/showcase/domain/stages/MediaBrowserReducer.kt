// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import kotlin.math.abs

private const val SEEK_STEP_MS = 15_000L
private const val SEEK_LATE_MS = 30_000L

internal enum class MediaToolbarAction {
    NEXT_PAGE,
    PREVIOUS_PAGE,
    TOGGLE_OFFLINE,
    SEEK_EARLY,
    SEEK_LATE,
    FLUSH_SEEK,
    REPLACE_SOURCE,
    TOGGLE_PLAYBACK,
    PLAY,
    PAUSE,
    FAST_FORWARD,
    REWIND,
    SIMULATE_ERROR,
}

internal data class MediaPages(
    val first: Int = 0,
    val second: Int? = null,
) {
    val indices: List<Int>
        get() = listOfNotNull(first, second)

    fun next(): MediaPages {
        val last = second ?: first
        return MediaPages(last, (last + 1) % TOTAL_PAGES)
    }

    fun previous(): MediaPages = MediaPages((first - 1).mod(TOTAL_PAGES), first)

    companion object {
        const val TOTAL_PAGES = 4

        fun restore(pages: IntArray?): MediaPages {
            val first = pages?.firstOrNull()?.takeIf { it in 0 until TOTAL_PAGES } ?: return MediaPages()
            val second = pages.getOrNull(1)?.takeIf { it == (first + 1) % TOTAL_PAGES }
            return MediaPages(first, second)
        }
    }
}

internal data class MediaSeekState(
    val sourceGeneration: Int = 1,
    val appliedCount: Int = 0,
    val droppedCount: Int = 0,
    val pendingPositionMs: Long? = null,
    val appliedPositionMs: Long = 0L,
) {
    private val dropsOnReplace: Int
        get() = if (pendingPositionMs == null) droppedCount else droppedCount + 1

    fun request(positionMs: Long): MediaSeekState =
        copy(
            pendingPositionMs = positionMs.coerceAtLeast(0L),
            droppedCount = dropsOnReplace,
        )

    fun flush(generation: Int = sourceGeneration): MediaSeekState =
        if (pendingPositionMs == null || generation != sourceGeneration) {
            this
        } else {
            copy(appliedCount = appliedCount + 1, appliedPositionMs = pendingPositionMs, pendingPositionMs = null)
        }

    fun replaceSource(): MediaSeekState = MediaSeekState(sourceGeneration + 1, appliedCount, dropsOnReplace)

    fun step(delta: Long): MediaSeekState {
        val base = pendingPositionMs ?: appliedPositionMs
        val position = if (delta > 0L && base > Long.MAX_VALUE - delta) Long.MAX_VALUE else base + delta
        return request(position).flush()
    }
}

internal data class MediaFocusSnapshot(
    val activeKey: Long = 0L,
    val upcomingKey: Long = 0L,
    val isScrollingFast: Boolean = false,
)

internal fun mediaFocus(
    visible: IntRange,
    count: Int,
    isVideo: (Int) -> Boolean,
    idAt: (Int) -> Long,
): MediaFocusSnapshot {
    val first = visible.first.coerceAtLeast(0)
    val last = visible.last.coerceAtMost(count - 1)
    val center = (first + last) / 2
    val active = (first..last).filter(isVideo).minByOrNull { abs(it - center) } ?: return MediaFocusSnapshot()
    val next = ((active + 1) until count).firstOrNull(isVideo)
    return MediaFocusSnapshot(idAt(active), next?.let(idAt) ?: 0L)
}

internal data class MediaBrowserState(
    val firstClipId: Long,
    val pages: MediaPages = MediaPages(),
    val offlineCache: Boolean = false,
    val selectedClipId: Long = firstClipId,
    val explicitSelection: Boolean = false,
    val playbackPaused: Boolean = false,
    val prefetchEvents: Int = 0,
    val seenMask: Long = 0L,
    val seek: MediaSeekState = MediaSeekState(),
    val seekVersion: Int = 0,
) {
    val impressions: Int
        get() = seenMask.countOneBits()

    // The four pages have consecutive stable IDs. One bit per ID bounds both RAM and the saved state.
    fun recordImpression(id: Long): MediaBrowserState {
        val offset = id - firstClipId
        if (offset !in 0L until Long.SIZE_BITS.toLong()) return this
        val mask = seenMask or (1L shl offset.toInt())
        return if (mask == seenMask) this else copy(seenMask = mask)
    }

    fun select(id: Long): MediaBrowserState =
        withSeek(seek.replaceSource()).copy(selectedClipId = id, explicitSelection = true, playbackPaused = false)

    fun focus(id: Long): MediaBrowserState = if (id == selectedClipId) this else scrollStarted()

    fun scrollStarted(): MediaBrowserState = if (explicitSelection) copy(explicitSelection = false) else this

    private fun withSeek(next: MediaSeekState): MediaBrowserState =
        if (next == seek) this else copy(seek = next, seekVersion = seekVersion + 1)

    fun applyAction(action: MediaToolbarAction): MediaBrowserState =
        when (action) {
            MediaToolbarAction.NEXT_PAGE -> copy(pages = pages.next())
            MediaToolbarAction.PREVIOUS_PAGE -> copy(pages = pages.previous())
            MediaToolbarAction.TOGGLE_OFFLINE -> copy(offlineCache = !offlineCache)
            MediaToolbarAction.TOGGLE_PLAYBACK -> copy(playbackPaused = !playbackPaused)
            MediaToolbarAction.PLAY -> copy(playbackPaused = false)
            MediaToolbarAction.PAUSE -> copy(playbackPaused = true)
            MediaToolbarAction.SEEK_EARLY -> withSeek(seek.request(SEEK_STEP_MS))
            MediaToolbarAction.SEEK_LATE -> withSeek(seek.request(SEEK_LATE_MS))
            MediaToolbarAction.FLUSH_SEEK -> withSeek(seek.flush())
            MediaToolbarAction.REPLACE_SOURCE -> withSeek(seek.replaceSource())
            MediaToolbarAction.FAST_FORWARD -> withSeek(seek.step(SEEK_STEP_MS))
            MediaToolbarAction.REWIND -> withSeek(seek.step(-SEEK_STEP_MS))
            MediaToolbarAction.SIMULATE_ERROR -> this
        }
}
