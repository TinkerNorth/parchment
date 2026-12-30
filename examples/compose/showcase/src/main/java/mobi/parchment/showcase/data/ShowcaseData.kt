// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import androidx.compose.runtime.Immutable
import mobi.parchment.showcase.R
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.ShowcaseScreen

internal const val SHOWCASE_MILLION_ROWS: Int = 1_000_000
internal const val SHOWCASE_MILLION_TARGET: Int = 750_000
internal const val DEFAULT_SOCIAL_ROW_HEIGHT_DP: Int = 78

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
