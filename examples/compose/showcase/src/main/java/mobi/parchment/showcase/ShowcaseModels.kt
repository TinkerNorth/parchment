// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import mobi.parchment.compose.lazy.ParchmentMorphMode

internal const val SHOWCASE_MILLION_ROWS: Int = 1_000_000
internal const val SHOWCASE_MILLION_TARGET: Int = 750_000
internal const val SHOWCASE_GAP_XS_DP: Int = 4
internal const val SHOWCASE_GAP_SM_DP: Int = 8
internal const val SHOWCASE_GAP_MD_DP: Int = 12
internal const val SHOWCASE_GAP_LG_DP: Int = 16
internal const val SHOWCASE_GAP_XL_DP: Int = 24
internal const val SHOWCASE_CORNER_DP: Int = 10
internal const val SHOWCASE_CARD_CORNER_DP: Int = 16
internal const val SHOWCASE_BORDER_DP: Int = 1
internal const val SHOWCASE_CARD_WIDTH_DP: Int = 144
internal const val DEFAULT_SOCIAL_ROW_HEIGHT_DP: Int = 78
internal const val CUSTOM_STUDIO_DEFAULT_COLUMNS: Int = 2

internal const val COASTAL_CANVAS_HEX: Long = 0xFF2E3440L
internal const val COASTAL_SURFACE_HEX: Long = 0xFF3B4252L
internal const val COASTAL_RAISED_HEX: Long = 0xFF434C5EL
internal const val COASTAL_TEXT_HEX: Long = 0xFFECEFF4L
internal const val COASTAL_MUTED_HEX: Long = 0xFFB8C1D1L
internal const val COASTAL_ACCENT_HEX: Long = 0xFF88C0D0L
internal const val COASTAL_GOLD_HEX: Long = 0xFFEBCB8BL
internal const val COASTAL_OUTLINE_HEX: Long = 0xFF596579L
internal const val COASTAL_FOCUS_HEX: Long = 0x3888C0D0L
internal const val COASTAL_ATLAS_INK_HEX: Long = 0xFF112F38L
internal const val COASTAL_ATLAS_PAPER_HEX: Long = 0xFFF7EFD9L
internal const val COASTAL_ATLAS_RED_HEX: Long = 0xFF8E391FL
internal const val COASTAL_ATLAS_LEGEND_HEX: Long = 0xDB112F38L

internal const val COASTAL_ERROR_SURFACE_HEX: Long = 0xFF47252BL
internal const val COASTAL_ERROR_INK_HEX: Long = 0xFFFAD1D5L
internal const val COASTAL_LIKE_SURFACE_HEX: Long = 0xFF213C35L
internal const val COASTAL_LIKE_INK_HEX: Long = 0xFFA3BE8CL
internal const val COASTAL_NOPE_SURFACE_HEX: Long = 0xFF4A252AL
internal const val COASTAL_NOPE_INK_HEX: Long = 0xFFEB999FL
internal const val COASTAL_SUPER_SURFACE_HEX: Long = 0xFF22364CL
internal const val COASTAL_SUPER_INK_HEX: Long = 0xFF88C0D0L

internal const val COLOR_BG: Long = COASTAL_CANVAS_HEX
internal const val COLOR_SURFACE: Long = COASTAL_SURFACE_HEX
internal const val COLOR_SURFACE_ALT: Long = COASTAL_RAISED_HEX
internal const val COLOR_BORDER: Long = COASTAL_OUTLINE_HEX
internal const val COLOR_INK: Long = COASTAL_TEXT_HEX
internal const val COLOR_MUTED: Long = COASTAL_MUTED_HEX
internal const val COLOR_ACCENT: Long = COASTAL_ACCENT_HEX
internal const val COLOR_ACCENT_SOFT: Long = COASTAL_RAISED_HEX
internal const val COLOR_ERROR_BG: Long = COASTAL_ERROR_SURFACE_HEX
internal const val COLOR_ERROR_INK: Long = COASTAL_ERROR_INK_HEX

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

internal fun parsePhotoMorphMode(raw: String?): ParchmentMorphMode =
    when (raw?.trim()?.lowercase()) {
        "masonry" -> ParchmentMorphMode.MASONRY
        "justified" -> ParchmentMorphMode.JUSTIFIED
        "carousel" -> ParchmentMorphMode.CAROUSEL
        else -> ParchmentMorphMode.GRID
    }

@Immutable
internal data class ShowcaseLaunchConfig(
    val spatialMode: SpatialGalleryMode = SpatialGalleryMode.COVER_FLOW_3D,
    val photoMode: ParchmentMorphMode = ParchmentMorphMode.GRID,
    val carouselPreset: PhotoCarouselPreset = PhotoCarouselPreset.CENTERED_HERO,
    val carouselVertical: Boolean = false,
    val carouselCircular: Boolean = false,
    val carouselAutoPlay: Boolean = false,
    val stageOnly: Boolean = false,
)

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

@Immutable
internal data class CustomStudioConfig(
    val layout: CustomStudioLayout = CustomStudioLayout.LIST,
    val orientation: CustomStudioOrientation = CustomStudioOrientation.VERTICAL,
    val snap: CustomStudioSnap = CustomStudioSnap.CENTER,
    val columns: Int = CUSTOM_STUDIO_DEFAULT_COLUMNS,
    val spacingDp: Int = SHOWCASE_GAP_MD_DP,
    val circular: Boolean = false,
    val reverseLayout: Boolean = false,
    val showDividers: Boolean = false,
    val reducedMotion: Boolean = false,
)

@Immutable
internal data class HomeTopicCardModel(
    val screen: ShowcaseScreen,
    val tag: String,
    val title: String,
    val subtitle: String,
    val artworkRes: Int,
    val framing: CoastFraming = CoastFraming.Center,
)

@Immutable
internal data class CoastalPlateSpec(
    val id: Long,
    val title: String,
    val note: String,
    val indexLabel: String,
    val artworkRes: Int,
    val framing: CoastFraming,
    val aspectRatio: Float,
)

@Immutable
internal data class StringList(
    val items: List<String>,
) {
    val size: Int
        get() = items.size

    operator fun get(index: Int): String = items[index]
}

@Immutable
internal data class SocialShelfSection(
    val id: Long,
    val title: String,
    val cards: StringList,
    val reactions: Int,
    val rowHeightDp: Int = DEFAULT_SOCIAL_ROW_HEIGHT_DP,
    val artworkRes: Int = R.drawable.atlas_light,
    val framing: CoastFraming = CoastFraming.Center,
)

@Immutable
internal data class PhotoEntry(
    val id: Long,
    val title: String,
    val aspectRatio: Float,
    val tint: Long,
    val note: String = "",
    val artworkRes: Int = R.drawable.atlas_light,
    val framing: CoastFraming = CoastFraming.StandardPrimary,
)

@Immutable
internal data class PublicationArticle(
    val id: Long,
    val chapter: String,
    val subChapter: String,
    val title: String,
    val summary: String = "",
    val artworkRes: Int = R.drawable.atlas_light,
    val framing: CoastFraming = CoastFraming.Center,
)

@Immutable
internal data class PublicationChapterGroup(
    val key: Long,
    val title: String,
    val articles: PublicationArticleList,
)

@Immutable
internal data class TravelNote(
    val id: Long,
    val chapterIndex: Int,
    val phase: String,
    val caption: String,
    val place: String = "",
    val stationCode: String = "",
    val artworkRes: Int = R.drawable.atlas_light,
    val framing: CoastFraming = CoastFraming.Center,
)

@Immutable
internal data class MediaClip(
    val id: Long,
    val title: String,
    val durationMs: Long,
    val tint: Long,
    val subtitle: String = "",
    val artworkRes: Int = R.drawable.atlas_light,
    val framing: CoastFraming = CoastFraming.Center,
    val isVideo: Boolean = true,
)

@Immutable
internal data class SpatialArtifact(
    val id: Long,
    val title: String,
    val subtitle: String,
    val badge: String,
    val tint: Long,
    val accent: Long,
    val artworkRes: Int = R.drawable.atlas_light,
    val framing: CoastFraming = CoastFraming.Center,
)

@Immutable
internal data class ViewRowSpec(
    val id: Long,
    val label: String,
    val aspectRatio: Float = 1f,
    val tint: Long = COASTAL_SURFACE_HEX,
    val selected: Boolean = false,
    val subtitle: String = "",
    val artworkRes: Int = 0,
    val framing: CoastFraming = CoastFraming.Center,
    val fullBleedArtwork: Boolean = false,
    val badge: String = "",
    val badgeFillHex: Long = COASTAL_RAISED_HEX,
    val badgeInkHex: Long = COASTAL_ACCENT_HEX,
    val badgeBorderHex: Long = COASTAL_OUTLINE_HEX,
)

@Immutable
internal data class SocialShelfList(
    val items: List<SocialShelfSection>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): SocialShelfSection = items[index]
}

@Immutable
internal data class PhotoAlbumList(
    val items: List<PhotoEntry>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): PhotoEntry = items[index]
}

@Immutable
internal data class PublicationArticleList(
    val items: List<PublicationArticle>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): PublicationArticle = items[index]
}

@Immutable
internal data class PublicationChapterList(
    val items: List<PublicationChapterGroup>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): PublicationChapterGroup = items[index]
}

@Immutable
internal data class TravelNoteList(
    val items: List<TravelNote>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): TravelNote = items[index]
}

@Immutable
internal data class MediaClipList(
    val items: List<MediaClip>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): MediaClip = items[index]
}

@Immutable
internal data class SpatialArtifactList(
    val items: List<SpatialArtifact>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): SpatialArtifact = items[index]
}

@Immutable
internal data class PinnedIdSet(
    val ids: Set<Long> = emptySet(),
) {
    val size: Int
        get() = ids.size

    fun isEmpty(): Boolean = ids.isEmpty()

    operator fun contains(id: Long): Boolean = id in ids
}

@Immutable
internal data class CoastalPlateList(
    val items: List<CoastalPlateSpec>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): CoastalPlateSpec = items[index]
}

@Immutable
internal data class HomeTopicList(
    val items: List<HomeTopicCardModel>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): HomeTopicCardModel = items[index]
}

@Immutable
internal data class ViewRowSpecList(
    val items: List<ViewRowSpec>,
) {
    val size: Int
        get() = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    operator fun get(index: Int): ViewRowSpec = items[index]
}

@Immutable
internal data class ShowcaseStageChromeState(
    val screen: ShowcaseScreen,
    val engine: ShowcaseEngine,
    val loadState: FeedLoadState,
    val foldPosture: ShowcaseFoldPosture,
    val controlsOpen: Boolean,
    val stageOnly: Boolean = false,
)

@Immutable
internal data class ShowcaseStageChromeCallbacks(
    val onBackToHome: () -> Unit,
    val onSelectEngine: (ShowcaseEngine) -> Unit,
    val onCycleFold: () -> Unit,
    val onSelectLoadState: (FeedLoadState) -> Unit,
    val onToggleControls: (Boolean) -> Unit,
)

@Stable
internal interface ShowcaseBackInterceptor {
    val isActive: Boolean

    fun onBackStarted() {
        // Default no-op when stage only handles committed back press.
    }

    fun onBackProgressed(progress: Float) {
        check(progress.isFinite())
    }

    fun onBackCancelled() {
        // Default no-op when stage has no scrub state to restore.
    }

    fun onBackPressed(): Boolean
}

@Stable
internal class ShowcasePredictiveBackRegistry {
    var activeInterceptor: ShowcaseBackInterceptor? by mutableStateOf(null)
        private set

    fun register(interceptor: ShowcaseBackInterceptor) {
        activeInterceptor = interceptor
    }

    fun unregister(interceptor: ShowcaseBackInterceptor) {
        if (activeInterceptor === interceptor) {
            activeInterceptor = null
        }
    }

    fun hasActiveInterceptor(): Boolean = activeInterceptor?.isActive == true

    fun dispatchStarted(): Boolean {
        val interceptor = activeInterceptor
        return if (interceptor != null && interceptor.isActive) {
            interceptor.onBackStarted()
            true
        } else {
            false
        }
    }

    fun dispatchProgressed(progress: Float): Boolean {
        val interceptor = activeInterceptor
        return if (interceptor != null && interceptor.isActive) {
            interceptor.onBackProgressed(progress)
            true
        } else {
            false
        }
    }

    fun dispatchCancelled(): Boolean {
        val interceptor = activeInterceptor
        return if (interceptor != null && interceptor.isActive) {
            interceptor.onBackCancelled()
            true
        } else {
            false
        }
    }

    fun dispatchPressed(): Boolean {
        val interceptor = activeInterceptor
        return interceptor != null && interceptor.isActive && interceptor.onBackPressed()
    }
}
