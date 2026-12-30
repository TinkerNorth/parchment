// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain

internal enum class ShowcaseScreen(
    val code: String,
    val label: String,
) {
    HOME("home", "Parchment"),
    G1_SOCIAL("g1", "Coastal Shelves"),
    G2_PHOTOS("g2", "Coastal Gallery"),
    G3_PUBLICATION("g3", "Editorial Issue"),
    G4_TRAVEL("g4", "Tidal Atlas"),
    G5_MEDIA("g5", "Coastal Cinema"),
    SPATIAL_GALLERY("g6", "Spatial 3D Folio"),
    CUSTOM_STUDIO("custom", "Custom Studio"),
    ;

    companion object {
        fun fromCode(raw: String?): ShowcaseScreen = entries.firstOrNull { it.code == raw } ?: HOME
    }
}

internal enum class ShowcaseEngine(
    val code: String,
    val label: String,
) {
    PARCHMENT_NATIVE("native", "Native"),
    PARCHMENT_VIEW("view", "View Host"),
    FOUNDATION("foundation", "Foundation"),
    ;

    fun next(): ShowcaseEngine =
        when (this) {
            PARCHMENT_NATIVE -> PARCHMENT_VIEW
            PARCHMENT_VIEW -> FOUNDATION
            FOUNDATION -> PARCHMENT_NATIVE
        }

    companion object {
        fun fromCode(raw: String?): ShowcaseEngine = entries.firstOrNull { it.code == raw } ?: PARCHMENT_NATIVE
    }
}

internal enum class FeedLoadState(
    val code: String,
) {
    READY("ready"),
    EMPTY("empty"),
    ERROR("error"),
    ;

    companion object {
        fun fromCode(raw: String?): FeedLoadState = entries.firstOrNull { it.code == raw } ?: READY
    }
}

internal enum class ShowcaseFoldPosture(
    val code: String,
    val label: String,
) {
    FLAT("flat", "Fold: Flat"),
    BOOK("book", "Fold: Book"),
    TABLETOP("tabletop", "Fold: Tabletop"),
    ;

    fun next(): ShowcaseFoldPosture =
        when (this) {
            FLAT -> BOOK
            BOOK -> TABLETOP
            TABLETOP -> FLAT
        }

    companion object {
        fun fromCode(raw: String?): ShowcaseFoldPosture {
            val normalized = raw?.trim()?.lowercase()
            return entries.firstOrNull { it.code == normalized } ?: FLAT
        }
    }
}

internal enum class SpatialGalleryMode(
    val code: String,
    val label: String,
    val testTag: String,
    val isCircular: Boolean = false,
) {
    COVER_FLOW_3D("coverflow", "CoverFlow 3D", "spatial_mode_coverflow"),
    CYLINDRICAL_WHEEL("wheel", "Cylindrical Wheel", "spatial_mode_wheel", isCircular = true),
    ACCORDION("accordion", "Accordion Fold", "spatial_mode_accordion"),
    CARD_CUBE("cube", "3D Cube", "spatial_mode_cube"),
    BOOK_FLIP("book", "Book Flip", "spatial_mode_book"),
    HELIX_DEPTH("helix", "Helix Depth", "spatial_mode_helix"),
    CARD_DECK("deck", "Swipe Card Deck", "spatial_mode_deck"),
    ;

    companion object {
        fun fromCode(raw: String?): SpatialGalleryMode {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return COVER_FLOW_3D
            val lowered = trimmed.lowercase()
            val direct = entries.firstOrNull { it.code == lowered || it.name.equals(trimmed, ignoreCase = true) }
            return direct
                ?: when (lowered.replace("_", "").replace("-", "").replace(" ", "")) {
                    "coverflow3d" -> COVER_FLOW_3D
                    "cylinder", "cylindrical", "cylindricalwheel" -> CYLINDRICAL_WHEEL
                    "accordionfold", "fold" -> ACCORDION
                    "cardcube", "3dcube" -> CARD_CUBE
                    "bookflip", "flip" -> BOOK_FLIP
                    "helixdepth", "helixdepthwheel" -> HELIX_DEPTH
                    "carddeck", "swipecarddeck", "swipe" -> CARD_DECK
                    else -> COVER_FLOW_3D
                }
        }
    }
}

internal enum class CustomStudioLayout(
    val code: String,
    val label: String,
) {
    LIST("list", "List"),
    GRID("grid", "Grid"),
    PATTERN("pattern", "Pattern"),
    MASONRY("masonry", "Masonry"),
    JUSTIFIED("justified", "Justified"),
    CAROUSEL("carousel", "Carousel"),
    PAGER("pager", "Pager"),
}

internal enum class CustomStudioOrientation(
    val code: String,
    val label: String,
) {
    VERTICAL("vertical", "Vertical"),
    HORIZONTAL("horizontal", "Horizontal"),
}

internal enum class CustomStudioSnap(
    val code: String,
    val label: String,
) {
    NONE("none", "Free"),
    START("start", "Start"),
    CENTER("center", "Center"),
    END("end", "End"),
}
