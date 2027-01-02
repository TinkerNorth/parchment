// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

import androidx.compose.ui.input.key.Key
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.showcase.data.PhotoAlbumList
import mobi.parchment.showcase.data.buildPhotoAlbum
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.stages.PhotoCarouselPreset
import mobi.parchment.showcase.ui.kit.PhotoCarouselConfig
import mobi.parchment.showcase.ui.kit.ShowcaseLaunchConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class PhotoStageKeyOpsTest {
    @Test
    fun shoulderKeysCycleAllMorphModesForwardAndBackward() {
        val state = PhotoLibraryUiState(buildPhotoAlbum(), initialMode = ParchmentMorphMode.GRID)
        var changes = 0

        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonR1, state) { changes++ })
        assertEquals(ParchmentMorphMode.MASONRY, state.mode)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonR1, state) { changes++ })
        assertEquals(ParchmentMorphMode.JUSTIFIED, state.mode)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonR1, state) { changes++ })
        assertEquals(ParchmentMorphMode.CAROUSEL, state.mode)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonR1, state) { changes++ })
        assertEquals(ParchmentMorphMode.GRID, state.mode)

        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonL1, state) { changes++ })
        assertEquals(ParchmentMorphMode.CAROUSEL, state.mode)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonL1, state) { changes++ })
        assertEquals(ParchmentMorphMode.JUSTIFIED, state.mode)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonL1, state) { changes++ })
        assertEquals(ParchmentMorphMode.MASONRY, state.mode)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonL1, state) { changes++ })
        assertEquals(ParchmentMorphMode.GRID, state.mode)
        assertEquals(8, changes)

        state.mode = ParchmentMorphMode.LIST
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonR1, state) { changes++ })
        assertEquals(ParchmentMorphMode.GRID, state.mode)
        state.mode = ParchmentMorphMode.LIST
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonL1, state) { changes++ })
        assertEquals(ParchmentMorphMode.GRID, state.mode)
    }

    @Test
    fun channelAndTriggerKeysCyclePresetsInCarouselAndModesOutsideCarousel() {
        val state =
            PhotoLibraryUiState(
                initialPhotos = buildPhotoAlbum(),
                initialMode = ParchmentMorphMode.GRID,
                initialCarousel = PhotoCarouselConfig(preset = PhotoCarouselPreset.CENTERED_HERO),
            )
        var changes = 0

        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ChannelUp, state) { changes++ })
        assertEquals(ParchmentMorphMode.MASONRY, state.mode)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonR2, state) { changes++ })
        assertEquals(ParchmentMorphMode.JUSTIFIED, state.mode)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ChannelDown, state) { changes++ })
        assertEquals(ParchmentMorphMode.MASONRY, state.mode)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonL2, state) { changes++ })
        assertEquals(ParchmentMorphMode.GRID, state.mode)
        assertEquals(4, changes)

        state.mode = ParchmentMorphMode.CAROUSEL
        val expectedNext = PhotoCarouselPreset.CENTERED_HERO.next()
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ChannelUp, state) { changes++ })
        assertEquals(expectedNext, state.carousel.preset)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonL2, state) { changes++ })
        assertEquals(PhotoCarouselPreset.CENTERED_HERO, state.carousel.preset)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ButtonR2, state) { changes++ })
        assertEquals(expectedNext, state.carousel.preset)
        assertTrue(PhotoStageKeyOps.handleStageKey(Key.ChannelDown, state) { changes++ })
        assertEquals(PhotoCarouselPreset.CENTERED_HERO, state.carousel.preset)
        assertEquals(4, changes)

        assertFalse(PhotoStageKeyOps.handleStageKey(Key.Spacebar, state) { changes++ })
    }

    @Test
    fun photoUiStateHandlesStatusDropSelectionDetailZoomAndLassoActions() {
        val album = buildPhotoAlbum()
        val state = PhotoLibraryUiState(album)
        val back = ParchmentBackReturnState()
        val zoom = ParchmentPinchZoomState(ParchmentPinchColumnTiers(1, 2, 3, 4), initialColumns = 2)
        val selection = ParchmentSelectionState()
        val interactions = PhotoInteractionState(zoom, selection)

        val gridStatus = state.formatStatus(ShowcaseEngine.PARCHMENT_NATIVE, back, zoom, selection)
        assertTrue(gridStatus.contains("g2:native mode=grid"))
        assertTrue(gridStatus.contains("detail=closed"))
        assertFalse(gridStatus.contains("preset="))

        applyPhotoAction(state, back, interactions, PhotoToolbarAction.PREPEND)
        assertEquals(album.size + 1, state.photos.size)
        applyPhotoAction(state, back, interactions, PhotoToolbarAction.LASSO_DEMO)
        assertEquals(LASSO_DEMO_COUNT, selection.selectedKeys.size)
        assertTrue(state.controlsState(lassoActive = true).lassoActive)

        applyPhotoAction(state, back, interactions, PhotoToolbarAction.OPEN_DETAIL)
        assertTrue(state.detailOpen)
        state.mode = ParchmentMorphMode.CAROUSEL
        val carouselStatus = state.formatStatus(ShowcaseEngine.FOUNDATION, back, zoom, selection)
        assertTrue(carouselStatus.contains("detail=open"))
        assertTrue(carouselStatus.contains("preset=centered_hero"))

        applyPhotoAction(state, back, interactions, PhotoToolbarAction.ZOOM_OUT)
        assertFalse(state.detailOpen)
        assertEquals(3, zoom.columnCount)
        applyPhotoAction(state, back, interactions, PhotoToolbarAction.OPEN_DETAIL)
        applyPhotoAction(state, back, interactions, PhotoToolbarAction.ZOOM_IN)
        assertFalse(state.detailOpen)
        assertEquals(2, zoom.columnCount)

        // Zoom no-op at min/max keeps detailOpen unchanged.
        applyPhotoAction(state, back, interactions, PhotoToolbarAction.ZOOM_IN)
        applyPhotoAction(state, back, interactions, PhotoToolbarAction.OPEN_DETAIL)
        applyPhotoAction(state, back, interactions, PhotoToolbarAction.ZOOM_IN)
        assertTrue(state.detailOpen)

        applyPhotoAction(state, back, interactions, PhotoToolbarAction.LASSO_DEMO)
        assertTrue(selection.selectedKeys.isEmpty())

        val droppedId = requireNotNull(state.selectedId)
        selection.setSelected(droppedId, true)
        applyPhotoAction(state, back, interactions, PhotoToolbarAction.DROP_SELECTED)
        assertFalse(selection.isSelected(droppedId))
        assertFalse(state.detailOpen)

        // Finish back when closed is a no-op; openDetail with missing selection is a no-op.
        state.finishBack(back, commit = true)
        state.selectedId = -99L
        state.openDetail(back)
        assertFalse(state.detailOpen)
        state.selectedId = null
        state.dropSelected(selection)
        val noSelectionStatus = state.formatStatus(ShowcaseEngine.PARCHMENT_VIEW, back, zoom, selection)
        assertTrue(noSelectionStatus.contains("sel=0"))

        applyLassoDemo(PhotoAlbumList(emptyList()), selection)
        assertTrue(selection.selectedKeys.isEmpty())
        state.resetAlbum(selection)
        assertEquals(album.size, state.photos.size)
        assertEquals(0, state.prependCount)
    }

    @Test
    fun carouselFromLaunchMatchesAutoPlayIndicatorRule() {
        val autoPlay =
            PhotoLibraryStateParts.carouselFromLaunch(
                ShowcaseLaunchConfig(
                    carouselPreset = PhotoCarouselPreset.HERO,
                    carouselAutoPlay = true,
                    carouselVertical = true,
                    carouselCircular = true,
                ),
            )
        assertTrue(autoPlay.autoPlayEnabled)
        assertEquals(PhotoCarouselPreset.HERO, autoPlay.preset)
        assertEquals(mobi.parchment.compose.lazy.ParchmentIndicatorStyle.SEGMENTED_BAR, autoPlay.indicatorStyle)

        val static = PhotoLibraryStateParts.carouselFromLaunch(ShowcaseLaunchConfig(carouselAutoPlay = false))
        assertFalse(static.autoPlayEnabled)
        assertEquals(mobi.parchment.compose.lazy.ParchmentIndicatorStyle.SCROLLING_DOTS, static.indicatorStyle)
    }

    @Test
    fun focusRegistryHandlesEmptyAndMissingDetachWithoutThrowing() {
        val registry = PhotoFocusRegistry()
        val target = PhotoFocusTarget()
        assertNull(target.bounds)
        assertNull(registry.bounds(1L))
        assertFalse(registry.tryRequestFocus(null))
        assertFalse(registry.tryRequestFocus(1L))
        registry.detach(1L, target)
        registry.attach(1L, target)
        assertNull(registry.bounds(1L))
        registry.detach(1L, PhotoFocusTarget())
        registry.detach(1L, target)
        assertNull(registry.bounds(1L))
    }
}
