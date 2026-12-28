// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.runtime.Immutable

internal const val SHOWCASE_MILLION_ROWS: Int = 1_000_000
internal const val SHOWCASE_MILLION_TARGET: Int = 750_000
internal const val SHOWCASE_GAP_XS_DP: Int = 4
internal const val SHOWCASE_GAP_SM_DP: Int = 8
internal const val SHOWCASE_GAP_MD_DP: Int = 12
internal const val SHOWCASE_CORNER_DP: Int = 10
internal const val SHOWCASE_BORDER_DP: Int = 1
internal const val SHOWCASE_CARD_WIDTH_DP: Int = 144
internal const val DEFAULT_SOCIAL_ROW_HEIGHT_DP: Int = 78

internal const val COLOR_BG: Long = 0xFFF7F4EE
internal const val COLOR_SURFACE: Long = 0xFFFFFFFF
internal const val COLOR_SURFACE_ALT: Long = 0xFFECE6DA
internal const val COLOR_BORDER: Long = 0xFFD2C7B5
internal const val COLOR_INK: Long = 0xFF1F1C18
internal const val COLOR_MUTED: Long = 0xFF5D564C
internal const val COLOR_ACCENT: Long = 0xFF1A5F7A
internal const val COLOR_ACCENT_SOFT: Long = 0xFFD7EAF2
internal const val COLOR_ERROR_BG: Long = 0xFFFCE6E4
internal const val COLOR_ERROR_INK: Long = 0xFF8C1D18

internal enum class ShowcaseScreen(
    val code: String,
    val label: String,
) {
    G1_SOCIAL("g1", "G1 Social"),
    G2_PHOTOS("g2", "G2 Photos"),
    G3_PUBLICATION("g3", "G3 Issue"),
    G4_TRAVEL("g4", "G4 Travel"),
    G5_MEDIA("g5", "G5 Media"),
    SPATIAL_GALLERY("g6", "G6 · 3D Spatial"),
    ;

    companion object {
        fun fromCode(raw: String?): ShowcaseScreen = entries.firstOrNull { it.code == raw } ?: G1_SOCIAL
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

@Immutable
internal data class SocialShelfSection(
    val id: Long,
    val title: String,
    val cards: List<String>,
    val reactions: Int,
    val rowHeightDp: Int = DEFAULT_SOCIAL_ROW_HEIGHT_DP,
)

@Immutable
internal data class PhotoEntry(
    val id: Long,
    val title: String,
    val aspectRatio: Float,
    val tint: Long,
)

@Immutable
internal data class PublicationArticle(
    val id: Long,
    val chapter: String,
    val subChapter: String,
    val title: String,
)

@Immutable
internal data class TravelNote(
    val id: Long,
    val chapterIndex: Int,
    val phase: String,
    val caption: String,
)

@Immutable
internal data class MediaClip(
    val id: Long,
    val title: String,
    val durationMs: Long,
    val tint: Long,
)

@Immutable
internal data class ViewRowSpec(
    val id: Long,
    val label: String,
    val aspectRatio: Float = 1f,
    val tint: Long = COLOR_SURFACE,
    val selected: Boolean = false,
)

internal enum class SpatialGalleryMode(
    val code: String,
    val label: String,
    val testTag: String,
    val isCircular: Boolean = false,
) {
    COVER_FLOW_3D("coverflow", "CoverFlow 3D", "spatial_mode_coverflow"),
    CYLINDRICAL_WHEEL("wheel", "Cylindrical Wheel", "spatial_mode_wheel", isCircular = true),
    CARD_CUBE("cube", "3D Cube", "spatial_mode_cube"),
    BOOK_FLIP("book", "Book Flip", "spatial_mode_book"),
    HELIX_DEPTH("helix", "Helix Depth", "spatial_mode_helix"),
    CARD_DECK("deck", "Swipe Card Deck", "spatial_mode_deck"),
}

@Immutable
internal data class SpatialArtifact(
    val id: Long,
    val title: String,
    val subtitle: String,
    val badge: String,
    val tint: Long,
    val accent: Long,
)
