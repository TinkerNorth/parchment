// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

import android.os.Bundle
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.showcase.data.buildPhotoAlbum
import mobi.parchment.showcase.domain.stages.PhotoCarouselPreset
import mobi.parchment.showcase.ui.kit.PhotoCarouselConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class PhotoLibraryStateTest {
    @Test
    fun restoredDetailRetainsPrependedSelectionAndSupportsCancelThenCommit() {
        val album = buildPhotoAlbum()
        val carousel = PhotoCarouselConfig(PhotoCarouselPreset.HERO, vertical = true, circular = true).toggleAutoPlay()
        val original = PhotoLibraryUiState(album, ParchmentMorphMode.CAROUSEL, carousel)
        original.prependNewPhoto()
        original.selectedId = original.photos[0].id
        original.openDetail(ParchmentBackReturnState())
        val restored = PhotoLibraryUiState(album)
        restored.restoreFromBundle(original.saveToBundle(), album)
        assertEquals(original.photos, restored.photos)
        assertEquals(original.selectedId, restored.selectedId)
        assertEquals(original.mode, restored.mode)
        assertEquals(carousel, restored.carousel)
        assertTrue(restored.detailOpen)
        val back = ParchmentBackReturnState()
        restored.finishBack(back, commit = false)
        assertTrue(restored.detailOpen)
        assertFalse(back.isCommitted)
        restored.finishBack(back, commit = true)
        assertFalse(restored.detailOpen)
        assertTrue(back.isCommitted)
    }

    @Test
    fun restoreFromBundleHandlesMissingIdsInvalidValuesAndSelectionFallbacks() {
        val album = buildPhotoAlbum()
        val state = PhotoLibraryUiState(album)

        // Empty bundle preserves base photos, clears selection when NO_PHOTO_SELECTED_ID, and closes detail.
        state.restoreFromBundle(
            Bundle().apply {
                putString(KEY_PHOTO_INDICATOR, "NOT_A_STYLE")
                putInt(KEY_PHOTO_PREPEND_COUNT, -4)
                putBoolean(KEY_PHOTO_DETAIL_OPEN, true)
            },
            album,
        )
        assertEquals(album, state.photos)
        assertEquals(0, state.prependCount)
        assertEquals(ParchmentIndicatorStyle.SCROLLING_DOTS, state.carousel.indicatorStyle)
        assertNull(state.selectedId)
        assertFalse(state.detailOpen)

        // Deduplicates IDs, rebuilds valid prepended IDs, ignores out-of-range/unknown IDs, falls back selection.
        val validPrependedId = PHOTO_PREPEND_ID_BASE + 1L
        val outOfRangePrependedId = PHOTO_PREPEND_ID_BASE + 9L
        val bundle =
            Bundle().apply {
                putString(KEY_PHOTO_MODE, "masonry")
                putString(KEY_PHOTO_INDICATOR, ParchmentIndicatorStyle.WORM.name)
                putInt(KEY_PHOTO_PREPEND_COUNT, 1)
                putLongArray(
                    KEY_PHOTO_IDS,
                    longArrayOf(
                        validPrependedId,
                        validPrependedId,
                        outOfRangePrependedId,
                        -123L,
                        album[0].id,
                    ),
                )
                putLong(KEY_PHOTO_SELECTED_ID, 999_999L)
                putBoolean(KEY_PHOTO_DETAIL_OPEN, true)
            }
        state.restoreFromBundle(bundle, album)
        assertEquals(ParchmentMorphMode.MASONRY, state.mode)
        assertEquals(ParchmentIndicatorStyle.WORM, state.carousel.indicatorStyle)
        assertEquals(listOf(validPrependedId, album[0].id), state.photos.items.map { it.id })
        assertEquals(validPrependedId, state.selectedId)
        assertTrue(state.detailOpen)

        // Empty saved ID list forces null selectedId and closed detail.
        state.restoreFromBundle(
            Bundle().apply {
                putLongArray(KEY_PHOTO_IDS, LongArray(0))
                putLong(KEY_PHOTO_SELECTED_ID, album[0].id)
                putBoolean(KEY_PHOTO_DETAIL_OPEN, true)
            },
            album,
        )
        assertTrue(state.photos.isEmpty())
        assertNull(state.selectedId)
        assertFalse(state.detailOpen)
    }

    @Test
    fun saveToBundleWritesSentinelWhenSelectionIsNull() {
        val album = buildPhotoAlbum()
        val state = PhotoLibraryUiState(album)
        state.selectedId = null
        val bundle = state.saveToBundle()
        assertEquals(NO_PHOTO_SELECTED_ID, bundle.getLong(KEY_PHOTO_SELECTED_ID))
    }
}
