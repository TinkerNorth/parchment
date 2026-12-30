// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import mobi.parchment.showcase.data.MediaClip
import mobi.parchment.showcase.data.MediaClipList
import mobi.parchment.showcase.domain.stages.MediaBrowserState
import mobi.parchment.showcase.domain.stages.MediaFocusSnapshot
import mobi.parchment.showcase.domain.stages.MediaToolbarAction

internal enum class MediaRowBadgeKind {
    PLAYING,
    PAUSED,
    NEXT,
    READY,
    STILL,
}

/** Shared by the three renderers. Focus is live viewport data and is re-evaluated on attachment. */
@Stable
internal class MediaSession(
    initial: MediaBrowserState,
) {
    var state by mutableStateOf(initial)
        private set
    var focus by mutableStateOf(MediaFocusSnapshot())
        private set

    fun apply(action: MediaToolbarAction) {
        state = state.applyAction(action)
    }

    fun select(id: Long) {
        state = state.select(id)
    }

    fun focused(id: Long) {
        state = state.focus(id)
    }

    fun playbackFocus(snapshot: MediaFocusSnapshot) {
        focus = snapshot
    }

    fun prefetch() {
        state = state.copy(prefetchEvents = state.prefetchEvents + 1)
    }

    fun impression(id: Long) {
        state = state.recordImpression(id)
    }

    fun visibleRange(
        clips: MediaClipList,
        visible: IntRange,
    ) {
        val first = visible.first.coerceAtLeast(0)
        val last = visible.last.coerceAtMost(clips.size - 1)
        if (first <= last) {
            var next = state.copy(prefetchEvents = state.prefetchEvents + 1)
            for (index in first..last) next = next.recordImpression(clips[index].id)
            state = next
        }
    }

    fun scrollStarted() {
        state = state.scrollStarted()
    }

    fun badge(clip: MediaClip): MediaRowBadgeKind {
        val snapshot = focus
        return mediaBadge(clip, snapshot.activeKey, snapshot.upcomingKey, state.playbackPaused)
    }
}

internal fun mediaBadge(
    clip: MediaClip,
    activeKey: Long,
    upcomingKey: Long,
    paused: Boolean,
): MediaRowBadgeKind =
    when {
        !clip.isVideo -> MediaRowBadgeKind.STILL
        clip.id == activeKey -> if (paused) MediaRowBadgeKind.PAUSED else MediaRowBadgeKind.PLAYING
        clip.id == upcomingKey -> MediaRowBadgeKind.NEXT
        else -> MediaRowBadgeKind.READY
    }
