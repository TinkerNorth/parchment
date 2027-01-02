// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.media

import androidx.compose.ui.input.key.Key
import mobi.parchment.showcase.data.MediaClip
import mobi.parchment.showcase.data.MediaClipList
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.stages.MediaBrowserState
import mobi.parchment.showcase.domain.stages.MediaFocusSnapshot
import mobi.parchment.showcase.domain.stages.MediaToolbarAction
import mobi.parchment.showcase.ui.kit.MediaSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class MediaBrowserLogicTest {
    @Test
    fun mediaShortcutMapsPlaybackTransportAndPageKeys() {
        assertEquals(MediaToolbarAction.TOGGLE_PLAYBACK, mediaShortcut(Key.MediaPlayPause))
        assertEquals(MediaToolbarAction.PLAY, mediaShortcut(Key.MediaPlay))
        assertEquals(MediaToolbarAction.PAUSE, mediaShortcut(Key.MediaPause))
        assertEquals(MediaToolbarAction.FAST_FORWARD, mediaShortcut(Key.MediaFastForward))
        assertEquals(MediaToolbarAction.REWIND, mediaShortcut(Key.MediaRewind))
        assertEquals(MediaToolbarAction.NEXT_PAGE, mediaShortcut(Key.ButtonR1))
        assertEquals(MediaToolbarAction.NEXT_PAGE, mediaShortcut(Key.ChannelUp))
        assertEquals(MediaToolbarAction.PREVIOUS_PAGE, mediaShortcut(Key.ButtonL1))
        assertEquals(MediaToolbarAction.PREVIOUS_PAGE, mediaShortcut(Key.ChannelDown))
        assertNull(mediaShortcut(Key.Spacebar))
    }

    @Test
    fun mediaPosterPrioritizesExplicitSelectionThenActiveFocusThenFallback() {
        val video1 = MediaClip(10L, "Video 1", 10_000L, 0L, isVideo = true)
        val video2 = MediaClip(20L, "Video 2", 20_000L, 0L, isVideo = true)
        val still = MediaClip(30L, "Still 3", 0L, 0L, isVideo = false)
        val clips = MediaClipList(listOf(video1, video2, still))
        val session = MediaSession(MediaBrowserState(firstClipId = 999L))

        // Unknown selected ID and no active focus falls back to first clip.
        val fallback = mediaPoster(session, clips)
        assertEquals(video1, fallback.clip)
        assertFalse(fallback.isFocused)

        // Active video focus drives poster when no explicit selection exists.
        session.playbackFocus(
            MediaFocusSnapshot(activeKey = video2.id, upcomingKey = video1.id, isScrollingFast = true),
        )
        val active = mediaPoster(session, clips)
        assertEquals(video2, active.clip)
        assertTrue(active.isFocused)
        assertTrue(active.isScrollingFast)

        // Explicit selection overrides active focus; still clips are never focused for playback.
        session.select(still.id)
        val explicitStill = mediaPoster(session, clips)
        assertEquals(still, explicitStill.clip)
        assertFalse(explicitStill.isFocused)

        // Pausing clears focused playback indicator even for active video.
        session.scrollStarted()
        session.apply(MediaToolbarAction.PAUSE)
        val paused = mediaPoster(session, clips)
        assertEquals(video2, paused.clip)
        assertFalse(paused.isFocused)

        // Empty clip list yields null clip safely.
        val empty = mediaPoster(session, MediaClipList(emptyList()))
        assertNull(empty.clip)
        assertFalse(empty.isFocused)

        val status = mediaStatus(session, ShowcaseEngine.PARCHMENT_NATIVE, clips.size)
        assertTrue(status.startsWith("g5:native pages=0 clips=3"))
        assertTrue(status.contains("paused=true"))
        assertTrue(status.contains("focus=20 next=10"))
    }
}
