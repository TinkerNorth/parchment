// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import androidx.compose.runtime.Immutable
import mobi.parchment.showcase.R
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.ShowcaseScreen

private const val SOCIAL_SHELF_COUNT: Int = 6
private const val SOCIAL_CARD_COUNT: Int = 8
private const val SOCIAL_ID_BASE: Long = 101L
private const val PREPEND_SHELF_COUNT: Int = 50
private const val PREPEND_ID_BASE: Long = 10_000L
private const val PREPEND_BATCH_STRIDE: Long = 100L
private const val PREPEND_MIN_CARDS: Int = 3
private const val PREPEND_CARD_VARIATION: Int = 5
private const val ROW_HEIGHT_COMPACT_DP: Int = 64
private const val ROW_HEIGHT_MEDIUM_DP: Int = 84
private const val ROW_HEIGHT_TALL_DP: Int = 104
private const val ROW_HEIGHT_FEATURE_DP: Int = 124
private const val HEIGHT_CYCLE: Int = 4
private const val COASTAL_SCENE_COUNT: Int = 6
private const val COASTAL_CROP_TIERS: Int = 3
private const val PHOTO_ID_BASE: Long = 2001L
private const val PLATE_ID_BASE: Long = 2500L
private const val ISSUE_ID_BASE: Long = 3001L
private const val TRAVEL_ID_BASE: Long = 4001L
private const val MEDIA_PAGE_SIZE: Int = 8
private const val MEDIA_STILL_INTERVAL: Int = 4
private const val MEDIA_ID_BASE: Long = 5001L
private const val SPATIAL_ID_BASE: Long = 6001L
private const val MEDIA_DURATION_BASE_MS: Long = 24_000L
private const val MEDIA_DURATION_STEP_MS: Long = 6_000L
private const val RATIO_WIDE: Float = 1.45f
private const val RATIO_TALL: Float = 0.78f
private const val RATIO_SQUARE: Float = 1.05f
private const val RATIO_CYCLE: Int = 3
private const val TINT_CYCLE: Int = 4
private const val DOUBLE_DIGIT_MIN: Int = 10

private const val TINT_SLATE_A: Long = 0xFF3B4252L
private const val TINT_SLATE_B: Long = 0xFF434C5EL
private const val TINT_SLATE_C: Long = 0xFF364252L
private const val TINT_SLATE_D: Long = 0xFF3B4754L
private const val ACCENT_FROST: Long = 0xFF88C0D0L
private const val ACCENT_GOLD: Long = 0xFFEBCB8BL
private const val ACCENT_SAGE: Long = 0xFFA3BE8CL
private const val ACCENT_GLACIER: Long = 0xFF81A1C1L

private val canonicalPlateTitles: List<String> =
    listOf(
        "Signal Point",
        "Fog Arch",
        "Spruce Reach",
        "Red Wharf",
        "Needle Sound",
        "The tide pool",
        "Lantern glass",
        "Stone vault",
        "Needle canopy",
        "Gable roof",
        "Gull flight",
        "Surface light",
        "Breaking surf",
        "Blue channel",
        "Rock shelf",
        "Jetty pilings",
        "Sea spires",
        "Pool floor",
    )

private val canonicalCoastalPlatesCache: CoastalPlateList =
    CoastalPlateList(
        List(COASTAL_SCENE_COUNT * COASTAL_CROP_TIERS) { position ->
            val scene = position % COASTAL_SCENE_COUNT
            val crop = position / COASTAL_SCENE_COUNT
            val meta = CoastalPlates.AllMeta[scene]
            CoastalPlateSpec(
                id = PLATE_ID_BASE + position,
                title = canonicalPlateTitles[position],
                note = meta.caption,
                indexLabel = CoastalDatasetStyle.twoDigit(position),
                artworkRes = meta.resId,
                framing = CoastFraming.standardAt(crop),
                aspectRatio = meta.aspectRatio,
            )
        },
    )

@Immutable
private data class IssueArticleSeed(
    val chapter: String,
    val subChapter: String,
    val title: String,
    val summary: String,
    val artworkRes: Int,
    val framing: CoastFraming,
)

@Immutable
private data class TravelNoteSeed(
    val chapterIndex: Int,
    val phase: String,
    val place: String,
    val caption: String,
    val artworkRes: Int,
    val framing: CoastFraming,
)

@Immutable
private data class SpatialArtifactSeed(
    val title: String,
    val subtitle: String,
    val artworkRes: Int,
    val framing: CoastFraming,
)

private val publicationSeeds: List<IssueArticleSeed> =
    listOf(
        IssueArticleSeed(
            "Ch1 Craft",
            "1.1 Layout",
            "Cover Story",
            "Signal Point beacon measured cleanly across viewports.",
            R.drawable.atlas_light,
            CoastFraming.Top,
        ),
        IssueArticleSeed(
            "Ch1 Craft",
            "1.1 Layout",
            "Measure Passes",
            "Single-pass intrinsics across Fog Arch contact strips.",
            R.drawable.atlas_arch,
            CoastFraming.StandardPrimary,
        ),
        IssueArticleSeed(
            "Ch1 Craft",
            "1.2 Recycling",
            "Pool Stability",
            "Zero-jank slot reuse beneath Spruce Reach canopy.",
            R.drawable.atlas_spruce,
            CoastFraming.StandardUpper,
        ),
        IssueArticleSeed(
            "Ch1 Craft",
            "1.2 Recycling",
            "Anchor Drift",
            "Sub-pixel anchor stability along Red Wharf pilings.",
            R.drawable.atlas_wharf,
            CoastFraming.StandardLower,
        ),
        IssueArticleSeed(
            "Ch2 Motion",
            "2.1 Parallax",
            "Depth Planes",
            "Multi-plane coastal horizons over Needle Sound stacks.",
            R.drawable.atlas_stacks,
            CoastFraming.StandardPrimary,
        ),
        IssueArticleSeed(
            "Ch2 Motion",
            "2.1 Parallax",
            "Feature Essay",
            "Descent through sunlit surface light into the tide pool.",
            R.drawable.atlas_pool,
            CoastFraming.Top,
        ),
        IssueArticleSeed(
            "Ch2 Motion",
            "2.2 Springs",
            "Settling Clocks",
            "Critical spring snap alignment at Signal Point surf.",
            R.drawable.atlas_light,
            CoastFraming.StandardLower,
        ),
        IssueArticleSeed(
            "Ch3 Scale",
            "3.1 Sparse",
            "Million Rows",
            "O(log K) Fenwick sum tree over one million coastal plates.",
            R.drawable.atlas_arch,
            CoastFraming.StandardUpper,
        ),
        IssueArticleSeed(
            "Ch3 Scale",
            "3.1 Sparse",
            "Exact Prefix",
            "Direct jump healing with zero linear layout scans.",
            R.drawable.atlas_spruce,
            CoastFraming.StandardLower,
        ),
        IssueArticleSeed(
            "Ch3 Scale",
            "3.2 Access",
            "TalkBack Order",
            "Semantic heading landmarks and RTL directional parity.",
            R.drawable.atlas_wharf,
            CoastFraming.StandardPrimary,
        ),
    )

private val travelSeeds: List<TravelNoteSeed> =
    listOf(
        TravelNoteSeed(
            0,
            "intro",
            "Signal Point",
            "A light above the breakers marks dawn departure from the headland.",
            R.drawable.atlas_light,
            CoastFraming.Top,
        ),
        TravelNoteSeed(
            0,
            "hold",
            "Fog Arch",
            "Mist slips beneath a bridge of stone as the morning tide turns.",
            R.drawable.atlas_arch,
            CoastFraming.StandardPrimary,
        ),
        TravelNoteSeed(
            1,
            "reveal",
            "Spruce Reach",
            "Spruce roots hold the headland above the granite rock shelf.",
            R.drawable.atlas_spruce,
            CoastFraming.StandardPrimary,
        ),
        TravelNoteSeed(
            1,
            "hold",
            "Red Wharf",
            "A skiff waits beside jetty pilings for the slack water window.",
            R.drawable.atlas_wharf,
            CoastFraming.StandardPrimary,
        ),
        TravelNoteSeed(
            2,
            "reveal",
            "Needle Sound",
            "Gulls wheel above a row of sea stacks in afternoon spray.",
            R.drawable.atlas_stacks,
            CoastFraming.StandardPrimary,
        ),
        TravelNoteSeed(
            2,
            "cut",
            "The tide pool",
            "Sea stars shelter beneath the kelp on the sunlit pool floor.",
            R.drawable.atlas_pool,
            CoastFraming.Top,
        ),
    )

private val spatialSeeds: List<SpatialArtifactSeed> =
    listOf(
        SpatialArtifactSeed(
            "Signal Point",
            "Perspective Z-order & focal sheen",
            R.drawable.atlas_light,
            CoastFraming.Top,
        ),
        SpatialArtifactSeed(
            "Fog Arch",
            "Trigonometric inward overlap pull",
            R.drawable.atlas_arch,
            CoastFraming.StandardPrimary,
        ),
        SpatialArtifactSeed(
            "Spruce Reach",
            "Alternating V-fold accordion hinge",
            R.drawable.atlas_spruce,
            CoastFraming.StandardPrimary,
        ),
        SpatialArtifactSeed(
            "Red Wharf",
            "Zero-seam 90-degree cube edge",
            R.drawable.atlas_wharf,
            CoastFraming.StandardPrimary,
        ),
        SpatialArtifactSeed(
            "Needle Sound",
            "Spine-pivoted 180-degree leaf turn",
            R.drawable.atlas_stacks,
            CoastFraming.StandardPrimary,
        ),
        SpatialArtifactSeed(
            "The tide pool",
            "Sinusoidal depth arc & radial roll",
            R.drawable.atlas_pool,
            CoastFraming.Top,
        ),
        SpatialArtifactSeed(
            "Lantern Glass",
            "Circular wheel back-face culling",
            R.drawable.atlas_light,
            CoastFraming.StandardUpper,
        ),
        SpatialArtifactSeed(
            "Stone Vault",
            "Depth-dimmed receding planes",
            R.drawable.atlas_arch,
            CoastFraming.StandardUpper,
        ),
        SpatialArtifactSeed(
            "Needle Canopy",
            "2D peel torque & critical spring",
            R.drawable.atlas_spruce,
            CoastFraming.StandardUpper,
        ),
        SpatialArtifactSeed(
            "Gable Roof",
            "O(1) bounded multi-step undo",
            R.drawable.atlas_wharf,
            CoastFraming.StandardUpper,
        ),
        SpatialArtifactSeed(
            "Gull Flight",
            "Reduced-motion identity fallback",
            R.drawable.atlas_stacks,
            CoastFraming.StandardUpper,
        ),
        SpatialArtifactSeed(
            "Pool Floor",
            "Shared coastal plate bitmap cache",
            R.drawable.atlas_pool,
            CoastFraming.StandardLower,
        ),
    )

private val homeTopicsCache: HomeTopicList =
    HomeTopicList(
        listOf(
            HomeTopicCardModel(
                screen = ShowcaseScreen.G1_SOCIAL,
                tag = "home:topic_g1",
                title = "Coastal Shelves",
                subtitle = "Nested horizontal rails, prepend anchor & drag reorder",
                artworkRes = R.drawable.atlas_spruce,
                framing = CoastFraming.Center,
            ),
            HomeTopicCardModel(
                screen = ShowcaseScreen.G2_PHOTOS,
                tag = "home:topic_g2",
                title = "Coastal Gallery",
                subtitle = "Pattern, masonry, justified, carousel & predictive back",
                artworkRes = R.drawable.atlas_arch,
                framing = CoastFraming.Center,
            ),
            HomeTopicCardModel(
                screen = ShowcaseScreen.G3_PUBLICATION,
                tag = "home:topic_g3",
                title = "Editorial Issue",
                subtitle = "Sticky chapters, collapsible hero & 1M archive rows",
                artworkRes = R.drawable.atlas_light,
                framing = CoastFraming.Center,
            ),
            HomeTopicCardModel(
                screen = ShowcaseScreen.G4_TRAVEL,
                tag = "home:topic_g4",
                title = "Tidal Atlas",
                subtitle = "Multi-layer parallax, field notes & tabletop fold split",
                artworkRes = R.drawable.atlas_pool,
                framing = CoastFraming.Top,
            ),
            HomeTopicCardModel(
                screen = ShowcaseScreen.G5_MEDIA,
                tag = "home:topic_g5",
                title = "Coastal Cinema",
                subtitle = "Playback focus, viewability impressions & seek coalescing",
                artworkRes = R.drawable.atlas_wharf,
                framing = CoastFraming.Center,
            ),
            HomeTopicCardModel(
                screen = ShowcaseScreen.SPATIAL_GALLERY,
                tag = "home:topic_g6",
                title = "Spatial 3D Folio",
                subtitle = "CoverFlow, wheel, accordion fold, cube, book & swipe deck",
                artworkRes = R.drawable.atlas_stacks,
                framing = CoastFraming.Center,
            ),
            HomeTopicCardModel(
                screen = ShowcaseScreen.CUSTOM_STUDIO,
                tag = "home:topic_custom",
                title = "Custom Studio",
                subtitle = "Configure layouts, snapping, loops, dividers & motion live",
                artworkRes = R.drawable.atlas_light,
                framing = CoastFraming.StandardUpper,
            ),
        ),
    )

@Immutable
internal object CoastalDatasetStyle {
    fun aspectRatioForIndex(index: Int): Float =
        when (index.mod(RATIO_CYCLE)) {
            0 -> RATIO_WIDE
            1 -> RATIO_TALL
            else -> RATIO_SQUARE
        }

    fun tintForIndex(index: Int): Long =
        when (index.mod(TINT_CYCLE)) {
            0 -> TINT_SLATE_A
            1 -> TINT_SLATE_B
            2 -> TINT_SLATE_C
            else -> TINT_SLATE_D
        }

    fun spatialAccentForIndex(index: Int): Long =
        when (index.mod(TINT_CYCLE)) {
            0 -> ACCENT_FROST
            1 -> ACCENT_GOLD
            2 -> ACCENT_SAGE
            else -> ACCENT_GLACIER
        }

    fun twoDigit(value: Int): String = if (value in 0 until DOUBLE_DIGIT_MIN) "0$value" else value.toString()
}

internal fun buildSocialShelves(): SocialShelfList =
    SocialShelfList(
        List(SOCIAL_SHELF_COUNT) { index ->
            val number = index + 1
            val meta = CoastalPlates.AllMeta[index.mod(CoastalPlates.AllMeta.size)]
            val cards =
                List(SOCIAL_CARD_COUNT) { card ->
                    "S$number · ${coastalPlateForIndex(index + card).title}"
                }
            SocialShelfSection(
                id = SOCIAL_ID_BASE + index,
                title = "Shelf $number · ${meta.title}",
                cards = StringList(cards),
                reactions = number,
                artworkRes = meta.resId,
                framing = CoastFraming.StandardPrimary,
            )
        },
    )

internal fun buildPrependedSocialShelves(batch: Int): SocialShelfList =
    SocialShelfList(
        List(PREPEND_SHELF_COUNT) { index ->
            val id = PREPEND_ID_BASE + batch.toLong() * PREPEND_BATCH_STRIDE + index.toLong()
            val cardCount = PREPEND_MIN_CARDS + (index % PREPEND_CARD_VARIATION)
            val rowHeightDp =
                when (index % HEIGHT_CYCLE) {
                    0 -> ROW_HEIGHT_COMPACT_DP
                    1 -> ROW_HEIGHT_MEDIUM_DP
                    2 -> ROW_HEIGHT_TALL_DP
                    else -> ROW_HEIGHT_FEATURE_DP
                }
            val plate = coastalPlateForIndex(batch + index)
            SocialShelfSection(
                id = id,
                title = "New #$batch-${index + 1}",
                cards = StringList(List(cardCount) { card -> "B$batch·${index + 1} Card ${card + 1}" }),
                reactions = (index % HEIGHT_CYCLE) + 1,
                rowHeightDp = rowHeightDp,
                artworkRes = plate.artworkRes,
                framing = plate.framing,
            )
        },
    )

internal fun buildCoastalPlates(): CoastalPlateList = canonicalCoastalPlatesCache

internal fun coastalPlateForIndex(index: Int): CoastalPlateSpec {
    val items = canonicalCoastalPlatesCache.items
    return items[index.mod(items.size)]
}

internal fun buildPhotoAlbum(): PhotoAlbumList =
    PhotoAlbumList(
        canonicalCoastalPlatesCache.items.mapIndexed { index, plate ->
            PhotoEntry(
                id = PHOTO_ID_BASE + index,
                title = plate.title,
                aspectRatio = CoastalDatasetStyle.aspectRatioForIndex(index),
                tint = CoastalDatasetStyle.tintForIndex(index),
                note = plate.note,
                artworkRes = plate.artworkRes,
                framing = plate.framing,
            )
        },
    )

internal fun buildPublicationIssue(): PublicationArticleList =
    PublicationArticleList(
        publicationSeeds.mapIndexed { index, seed ->
            PublicationArticle(
                id = ISSUE_ID_BASE + index,
                chapter = seed.chapter,
                subChapter = seed.subChapter,
                title = seed.title,
                summary = seed.summary,
                artworkRes = seed.artworkRes,
                framing = seed.framing,
            )
        },
    )

internal fun buildTravelNotes(): TravelNoteList =
    TravelNoteList(
        travelSeeds.mapIndexed { index, seed ->
            TravelNote(
                id = TRAVEL_ID_BASE + index,
                chapterIndex = seed.chapterIndex,
                phase = seed.phase,
                caption = seed.caption,
                place = seed.place,
                stationCode = "FIELD NOTE  /  ${CoastalDatasetStyle.twoDigit(index + 1)}",
                artworkRes = seed.artworkRes,
                framing = seed.framing,
            )
        },
    )

internal fun buildMediaPage(page: Int): MediaClipList =
    MediaClipList(
        List(MEDIA_PAGE_SIZE) { offset ->
            val ordinal = page * MEDIA_PAGE_SIZE + offset
            val plate = coastalPlateForIndex(ordinal)
            val isVideo = ((ordinal + 1) % MEDIA_STILL_INTERVAL) != 0
            MediaClip(
                id = MEDIA_ID_BASE + ordinal,
                title = "Clip P${page + 1}-${offset + 1} · ${plate.title}",
                durationMs = if (isVideo) MEDIA_DURATION_BASE_MS + (offset * MEDIA_DURATION_STEP_MS) else 0L,
                tint = CoastalDatasetStyle.tintForIndex(ordinal),
                subtitle = if (isVideo) plate.note else "Still photo interstitial · ${plate.note}",
                artworkRes = plate.artworkRes,
                framing = plate.framing,
                isVideo = isVideo,
            )
        },
    )

internal fun buildSpatialArtifacts(): SpatialArtifactList =
    SpatialArtifactList(
        spatialSeeds.mapIndexed { index, seed ->
            val number = CoastalDatasetStyle.twoDigit(index + 1)
            SpatialArtifact(
                id = SPATIAL_ID_BASE + index,
                title = seed.title,
                subtitle = seed.subtitle,
                badge = "CARD $number",
                tint = CoastalDatasetStyle.tintForIndex(index),
                accent = CoastalDatasetStyle.spatialAccentForIndex(index),
                artworkRes = seed.artworkRes,
                framing = seed.framing,
            )
        },
    )

internal fun buildHomeTopics(): HomeTopicList = homeTopicsCache
