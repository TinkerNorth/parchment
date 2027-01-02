// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain

import org.junit.Assert.assertEquals
import org.junit.Test

internal class ShowcaseNavigationTest {
    @Test
    fun spatialGalleryModeFromCodeParsesCanonicalNamesAndAllAliases() {
        assertEquals(SpatialGalleryMode.COVER_FLOW_3D, SpatialGalleryMode.fromCode(null))
        assertEquals(SpatialGalleryMode.COVER_FLOW_3D, SpatialGalleryMode.fromCode("   "))
        assertEquals(SpatialGalleryMode.COVER_FLOW_3D, SpatialGalleryMode.fromCode("unrecognized"))

        for (mode in SpatialGalleryMode.entries) {
            assertEquals(mode, SpatialGalleryMode.fromCode(mode.code))
            assertEquals(mode, SpatialGalleryMode.fromCode(" ${mode.code.uppercase()} "))
            assertEquals(mode, SpatialGalleryMode.fromCode(mode.name))
            assertEquals(mode, SpatialGalleryMode.fromCode(mode.name.lowercase()))
        }

        val aliases =
            mapOf(
                "coverflow3d" to SpatialGalleryMode.COVER_FLOW_3D,
                "cover-flow-3d" to SpatialGalleryMode.COVER_FLOW_3D,
                "cylinder" to SpatialGalleryMode.CYLINDRICAL_WHEEL,
                "cylindrical" to SpatialGalleryMode.CYLINDRICAL_WHEEL,
                "cylindrical-wheel" to SpatialGalleryMode.CYLINDRICAL_WHEEL,
                "accordion fold" to SpatialGalleryMode.ACCORDION,
                "fold" to SpatialGalleryMode.ACCORDION,
                "card_cube" to SpatialGalleryMode.CARD_CUBE,
                "3d-cube" to SpatialGalleryMode.CARD_CUBE,
                "book-flip" to SpatialGalleryMode.BOOK_FLIP,
                "flip" to SpatialGalleryMode.BOOK_FLIP,
                "helix-depth" to SpatialGalleryMode.HELIX_DEPTH,
                "helix_depth_wheel" to SpatialGalleryMode.HELIX_DEPTH,
                "card-deck" to SpatialGalleryMode.CARD_DECK,
                "swipe card deck" to SpatialGalleryMode.CARD_DECK,
                "swipe" to SpatialGalleryMode.CARD_DECK,
            )
        for ((raw, expected) in aliases) {
            assertEquals("Alias '$raw'", expected, SpatialGalleryMode.fromCode(raw))
        }
    }

    @Test
    fun foldPostureCyclesAndNormalizesCodes() {
        assertEquals(ShowcaseFoldPosture.BOOK, ShowcaseFoldPosture.FLAT.next())
        assertEquals(ShowcaseFoldPosture.TABLETOP, ShowcaseFoldPosture.BOOK.next())
        assertEquals(ShowcaseFoldPosture.FLAT, ShowcaseFoldPosture.TABLETOP.next())

        assertEquals(ShowcaseFoldPosture.FLAT, ShowcaseFoldPosture.fromCode(null))
        assertEquals(ShowcaseFoldPosture.FLAT, ShowcaseFoldPosture.fromCode("unknown"))
        assertEquals(ShowcaseFoldPosture.BOOK, ShowcaseFoldPosture.fromCode("  BOOK "))
        assertEquals(ShowcaseFoldPosture.TABLETOP, ShowcaseFoldPosture.fromCode("TableTop"))
    }
}
