// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.showcase.data.buildPhotoAlbum
import mobi.parchment.showcase.domain.stages.PhotoCarouselPreset
import mobi.parchment.showcase.ui.kit.PhotoCarouselConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
