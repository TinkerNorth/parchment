// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class MediaBrowserReducerTest {
    @Test
    fun pagingWrapsBothWaysAndRetainsTwoDistinctPages() {
        val start = MediaPages()
        assertEquals(listOf(0), start.indices)
        assertEquals(listOf(3, 0), start.previous().indices)
        assertEquals(listOf(0, 1), start.previous().next().indices)
        assertEquals(listOf(1, 2), start.next().next().indices)
        assertEquals(
            listOf(3, 0),
            start
                .next()
                .next()
                .next()
                .next()
                .indices,
        )
        assertEquals(start, MediaPages.restore(intArrayOf(-1, 0, 0, 5)))
        assertEquals(start, MediaPages.restore(null))
        assertEquals(start.next(), MediaPages.restore(intArrayOf(0, 1)))
    }

    @Test
    fun impressionsAreDeduplicatedAndBoundedToOneWordAcrossEngines() {
        val state = MediaBrowserState(5001L)
        val first = state.recordImpression(5001L)
        assertEquals(first, first.recordImpression(5001L))
        assertEquals(first, first.recordImpression(5000L))
        assertEquals(first, first.recordImpression(5065L))
        var all = first
        for (id in 5001L..15000L) all = all.recordImpression(id)
        assertEquals(Long.SIZE_BITS, all.impressions)
        assertEquals(-1L, all.seenMask)
    }

    @Test
    fun coalescingDropsSupersededSeeksAndRejectsStaleGenerations() {
        val pending = MediaSeekState().request(-1L)
        assertEquals(0L, pending.pendingPositionMs)
        val latest = pending.request(30_000L)
        assertEquals(1, latest.droppedCount)
        assertEquals(latest, latest.flush(generation = 0))
        val applied = latest.flush()
        assertEquals(30_000L, applied.appliedPositionMs)
        assertNull(applied.pendingPositionMs)
        assertEquals(applied, applied.flush())
        val replaced = applied.request(15_000L).replaceSource()
        assertEquals(2, replaced.sourceGeneration)
        assertEquals(2, replaced.droppedCount)
        assertEquals(0L, replaced.appliedPositionMs)
        assertNull(replaced.pendingPositionMs)
    }

    @Test
    fun transportActionsClampAtBothEndsAndRewindTheLastRequestedPosition() {
        val start = MediaBrowserState(5001L)
        assertEquals(0L, start.applyAction(MediaToolbarAction.REWIND).seek.appliedPositionMs)
        val requested = start.applyAction(MediaToolbarAction.SEEK_LATE)
        val rewound = requested.applyAction(MediaToolbarAction.REWIND)
        assertEquals(15_000L, rewound.seek.appliedPositionMs)
        assertEquals(1, rewound.seek.droppedCount)
        assertEquals(2, rewound.seekVersion)
        val end = start.copy(seek = MediaSeekState(appliedPositionMs = Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, end.applyAction(MediaToolbarAction.FAST_FORWARD).seek.appliedPositionMs)
        assertEquals(Long.MAX_VALUE - 15_000L, end.applyAction(MediaToolbarAction.REWIND).seek.appliedPositionMs)
    }

    @Test
    fun pageAndTransportKeysLeaveIndependentPreferencesAlone() {
        val paused =
            MediaBrowserState(5001L)
                .applyAction(MediaToolbarAction.TOGGLE_OFFLINE)
                .applyAction(MediaToolbarAction.PAUSE)
        val next = paused.applyAction(MediaToolbarAction.NEXT_PAGE)
        assertTrue(next.offlineCache)
        assertTrue(next.playbackPaused)
        assertEquals(listOf(0, 1), next.pages.indices)
        assertEquals(next, next.applyAction(MediaToolbarAction.PAUSE))
        assertEquals(next.applyAction(MediaToolbarAction.PLAY), next.applyAction(MediaToolbarAction.TOGGLE_PLAYBACK))
        assertFalse(next.applyAction(MediaToolbarAction.PLAY).playbackPaused)
        assertEquals(listOf(3, 0), next.applyAction(MediaToolbarAction.PREVIOUS_PAGE).pages.indices)
    }

    @Test
    fun userSelectionSurvivesItsOwnFocusAndAnotherFocusResumesTracking() {
        val paused = MediaBrowserState(5001L).copy(playbackPaused = true)
        val selected = paused.select(5003L)
        assertTrue(selected.explicitSelection)
        assertFalse(selected.playbackPaused)
        assertEquals(5003L, selected.selectedClipId)
        assertEquals(selected, selected.focus(5003L))
        assertFalse(selected.focus(5004L).explicitSelection)
        assertFalse(selected.scrollStarted().explicitSelection)
    }

    @Test
    fun centerVideoIgnoresStillsAndOffScreenRows() {
        val videos = listOf(true, false, true, false, true)
        val visible = mediaFocus(0..2, videos.size, videos::get) { it.toLong() + 1 }
        assertEquals(1L, visible.activeKey)
        assertEquals(3L, visible.upcomingKey)
        val last = mediaFocus(3..6, videos.size, videos::get) { it.toLong() + 1 }
        assertEquals(5L, last.activeKey)
        assertEquals(0L, last.upcomingKey)
        assertEquals(MediaFocusSnapshot(), mediaFocus(1..1, videos.size, videos::get) { 1L })
        assertEquals(MediaFocusSnapshot(), mediaFocus(-1..-1, videos.size, videos::get) { 1L })
    }
}
