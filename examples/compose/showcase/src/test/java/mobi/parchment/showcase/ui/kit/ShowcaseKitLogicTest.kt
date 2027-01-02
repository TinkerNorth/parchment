// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.ui.input.key.Key
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.showcase.data.MediaClip
import mobi.parchment.showcase.data.MediaClipList
import mobi.parchment.showcase.data.SHOWCASE_MILLION_ROWS
import mobi.parchment.showcase.domain.CustomStudioConfig
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioOrientation
import mobi.parchment.showcase.domain.stages.MediaBrowserState
import mobi.parchment.showcase.domain.stages.MediaFocusSnapshot
import mobi.parchment.showcase.domain.stages.MediaToolbarAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class ShowcaseKitLogicTest {
    @Test
    fun millionArchiveSnapshotMapsStableIdsAndRejectsOutOfBoundsPositions() {
        val base = 40_000_000L
        val snapshot = MillionArchiveSnapshot(keyBase = base)
        assertEquals(SHOWCASE_MILLION_ROWS, snapshot.itemCount)
        assertEquals(base, snapshot.idAt(0))
        assertEquals(base + SHOWCASE_MILLION_ROWS - 1L, snapshot.idAt(SHOWCASE_MILLION_ROWS - 1))
        assertEquals(0, snapshot.positionForStableId(base))
        assertEquals(SHOWCASE_MILLION_ROWS - 1, snapshot.positionForStableId(base + SHOWCASE_MILLION_ROWS - 1L))
        assertEquals(-1, snapshot.positionForStableId(base - 1L))
        assertEquals(-1, snapshot.positionForStableId(base + SHOWCASE_MILLION_ROWS.toLong()))

        assertThrowsIllegalArgument { snapshot.idAt(-1) }
        assertThrowsIllegalArgument { snapshot.idAt(SHOWCASE_MILLION_ROWS) }

        val empty = MillionArchiveSnapshot(itemCount = 0, keyBase = base)
        assertEquals(-1, empty.positionForStableId(base))
        assertThrowsIllegalArgument { empty.idAt(0) }
    }

    @Test
    fun millionRowExtentProviderComputesUniformExtentAndPrefix() {
        val provider = MillionRowExtentProvider(rowHeightPx = 96)
        assertEquals(96, provider.getItemExtent(0, vertical = true))
        assertEquals(96, provider.getItemExtent(750_000, vertical = false))
        assertEquals(0L, provider.getItemExtentPrefix(0, vertical = true))
        assertEquals(72_000_000L, provider.getItemExtentPrefix(750_000, vertical = false))
    }

    @Test
    fun photoCarouselConfigTogglesAutoPlayAndCyclesIndicators() {
        val initial = PhotoCarouselConfig()
        assertFalse(initial.autoPlayEnabled)
        assertEquals(ParchmentIndicatorStyle.SCROLLING_DOTS, initial.indicatorStyle)

        val playing = initial.toggleAutoPlay()
        assertTrue(playing.autoPlayEnabled)
        assertEquals(ParchmentIndicatorStyle.SEGMENTED_BAR, playing.indicatorStyle)

        val paused = playing.toggleAutoPlay()
        assertFalse(paused.autoPlayEnabled)
        assertEquals(ParchmentIndicatorStyle.SCROLLING_DOTS, paused.indicatorStyle)

        val step1 = initial.cycleIndicatorStyle()
        val step2 = step1.cycleIndicatorStyle()
        val step3 = step2.cycleIndicatorStyle()
        val step4 = step3.cycleIndicatorStyle()
        assertEquals(ParchmentIndicatorStyle.SEGMENTED_BAR, step1.indicatorStyle)
        assertEquals(ParchmentIndicatorStyle.WORM, step2.indicatorStyle)
        assertEquals(ParchmentIndicatorStyle.EXPANDING_PILL, step3.indicatorStyle)
        assertEquals(ParchmentIndicatorStyle.SCROLLING_DOTS, step4.indicatorStyle)
    }

    @Test
    fun parsePhotoMorphModeMapsAllModesAndDefaultsToGrid() {
        assertEquals(ParchmentMorphMode.GRID, parsePhotoMorphMode(null))
        assertEquals(ParchmentMorphMode.GRID, parsePhotoMorphMode(""))
        assertEquals(ParchmentMorphMode.GRID, parsePhotoMorphMode("unknown"))
        assertEquals(ParchmentMorphMode.MASONRY, parsePhotoMorphMode("  Masonry "))
        assertEquals(ParchmentMorphMode.JUSTIFIED, parsePhotoMorphMode("JUSTIFIED"))
        assertEquals(ParchmentMorphMode.CAROUSEL, parsePhotoMorphMode("carousel"))
    }

    @Test
    fun showcaseTvKeysClassifiesEveryBindingAndIgnoresUnboundKeys() {
        assertTrue(ShowcaseTvKeys.isNextModeKey(Key.ButtonR1))
        assertTrue(ShowcaseTvKeys.isNextModeKey(Key.ChannelUp))
        assertFalse(ShowcaseTvKeys.isNextModeKey(Key.ButtonL1))

        assertTrue(ShowcaseTvKeys.isPrevModeKey(Key.ButtonL1))
        assertTrue(ShowcaseTvKeys.isPrevModeKey(Key.ChannelDown))
        assertFalse(ShowcaseTvKeys.isPrevModeKey(Key.ButtonR1))

        assertTrue(ShowcaseTvKeys.isMenuKey(Key.Menu))
        assertTrue(ShowcaseTvKeys.isMenuKey(Key.ButtonStart))
        assertFalse(ShowcaseTvKeys.isMenuKey(Key.Spacebar))

        assertTrue(ShowcaseTvKeys.isBackKey(Key.Escape))
        assertTrue(ShowcaseTvKeys.isBackKey(Key.ButtonB))
        assertFalse(ShowcaseTvKeys.isBackKey(Key.Enter))

        assertTrue(ShowcaseTvKeys.isConfirmKey(Key.DirectionCenter))
        assertTrue(ShowcaseTvKeys.isConfirmKey(Key.Enter))
        assertTrue(ShowcaseTvKeys.isConfirmKey(Key.NumPadEnter))
        assertTrue(ShowcaseTvKeys.isConfirmKey(Key.ButtonA))
        assertFalse(ShowcaseTvKeys.isConfirmKey(Key.Escape))
    }

    @Test
    fun studioPresentationReflectsMotionAndLayoutNavigation() {
        val standard =
            StudioPresentation(
                CustomStudioConfig(
                    layout = CustomStudioLayout.GRID,
                    orientation = CustomStudioOrientation.HORIZONTAL,
                    spacingDp = 12,
                    reducedMotion = false,
                ),
            )
        assertTrue(standard.horizontal)
        assertEquals(6, standard.insetDp)
        assertEquals(STUDIO_CAROUSEL_PARALLAX, standard.carouselParallax)
        assertEquals(CustomStudioLayout.PATTERN, standard.nextLayout(forward = true))
        assertEquals(CustomStudioLayout.LIST, standard.nextLayout(forward = false))

        val reduced = StudioPresentation(CustomStudioConfig(reducedMotion = true))
        assertFalse(reduced.horizontal)
        assertEquals(0f, reduced.carouselParallax)
    }

    @Test
    fun mediaSessionTracksActionsVisibleRangeAndBadges() {
        val video1 = MediaClip(1L, "Clip 1", 12_000L, 0L, isVideo = true)
        val video2 = MediaClip(2L, "Clip 2", 18_000L, 0L, isVideo = true)
        val video3 = MediaClip(3L, "Clip 3", 24_000L, 0L, isVideo = true)
        val still = MediaClip(4L, "Still 4", 0L, 0L, isVideo = false)
        val clips = MediaClipList(listOf(video1, video2, video3, still))
        val session = MediaSession(MediaBrowserState(video1.id))

        session.playbackFocus(MediaFocusSnapshot(activeKey = video1.id, upcomingKey = video2.id))
        assertEquals(MediaRowBadgeKind.PLAYING, session.badge(video1))
        assertEquals(MediaRowBadgeKind.NEXT, session.badge(video2))
        assertEquals(MediaRowBadgeKind.READY, session.badge(video3))
        assertEquals(MediaRowBadgeKind.STILL, session.badge(still))

        session.apply(MediaToolbarAction.PAUSE)
        assertEquals(MediaRowBadgeKind.PAUSED, session.badge(video1))

        session.select(video2.id)
        assertEquals(video2.id, session.state.selectedClipId)
        assertTrue(session.state.explicitSelection)
        session.focused(video3.id)
        assertFalse(session.state.explicitSelection)

        session.prefetch()
        assertEquals(1, session.state.prefetchEvents)
        session.impression(video1.id)
        assertEquals(1, session.state.impressions)

        session.visibleRange(clips, -2..1)
        assertEquals(2, session.state.prefetchEvents)
        assertEquals(2, session.state.impressions)

        session.visibleRange(clips, 5..10)
        assertEquals(2, session.state.prefetchEvents)

        session.scrollStarted()
        assertFalse(session.state.explicitSelection)
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected IllegalArgumentException", threw)
    }
}
