// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

private const val SOCIAL_SHELF_COUNT: Int = 6
private const val SOCIAL_CARD_COUNT: Int = 8
private const val SOCIAL_ID_BASE: Long = 101L
private const val PHOTO_COUNT: Int = 18
private const val PHOTO_ID_BASE: Long = 2001L
private const val ISSUE_ID_BASE: Long = 3001L
private const val TRAVEL_ID_BASE: Long = 4001L
private const val MEDIA_PAGE_SIZE: Int = 8
private const val MEDIA_ID_BASE: Long = 5001L
private const val MEDIA_DURATION_BASE_MS: Long = 24_000L
private const val MEDIA_DURATION_STEP_MS: Long = 6_000L
private const val RATIO_WIDE: Float = 1.45f
private const val RATIO_TALL: Float = 0.78f
private const val RATIO_SQUARE: Float = 1.05f
private const val RATIO_CYCLE: Int = 3
private const val TINT_CYCLE: Int = 4
private const val TINT_A: Long = 0xFFE3EFEA
private const val TINT_B: Long = 0xFFE8E6F4
private const val TINT_C: Long = 0xFFF5E9DC
private const val TINT_D: Long = 0xFFE6EEF6

internal fun buildSocialShelves(): List<SocialShelfSection> =
    List(SOCIAL_SHELF_COUNT) { index ->
        val number = index + 1
        SocialShelfSection(
            id = SOCIAL_ID_BASE + index,
            title = "Shelf $number",
            cards = List(SOCIAL_CARD_COUNT) { card -> "S$number Card ${card + 1}" },
            reactions = number,
        )
    }

internal fun buildPhotoAlbum(): List<PhotoEntry> =
    List(PHOTO_COUNT) { index ->
        PhotoEntry(
            id = PHOTO_ID_BASE + index,
            title = "Print ${index + 1}",
            aspectRatio = aspectRatioForIndex(index),
            tint = tintForIndex(index),
        )
    }

internal fun buildPublicationIssue(): List<PublicationArticle> =
    listOf(
        "Ch1 Craft" to ("1.1 Layout" to "Cover Story"),
        "Ch1 Craft" to ("1.1 Layout" to "Measure Passes"),
        "Ch1 Craft" to ("1.2 Recycling" to "Pool Stability"),
        "Ch1 Craft" to ("1.2 Recycling" to "Anchor Drift"),
        "Ch2 Motion" to ("2.1 Parallax" to "Depth Planes"),
        "Ch2 Motion" to ("2.1 Parallax" to "Feature Essay"),
        "Ch2 Motion" to ("2.2 Springs" to "Settling Clocks"),
        "Ch3 Scale" to ("3.1 Sparse" to "Million Rows"),
        "Ch3 Scale" to ("3.1 Sparse" to "Exact Prefix"),
        "Ch3 Scale" to ("3.2 Access" to "TalkBack Order"),
    ).mapIndexed { index, (chapter, pair) ->
        PublicationArticle(ISSUE_ID_BASE + index, chapter, pair.first, pair.second)
    }

internal fun buildTravelNotes(): List<TravelNote> =
    listOf(
        0 to ("intro" to "Dawn departure from valley station"),
        0 to ("hold" to "Pine ridge mist clears along trail"),
        1 to ("reveal" to "Glacier tarn opens above timberline"),
        1 to ("hold" to "Stone cairn marks upper pass"),
        2 to ("reveal" to "Afternoon light across granite ridge"),
        2 to ("cut" to "Evening descent toward coastal ferry"),
    ).mapIndexed { index, (chapter, pair) ->
        TravelNote(TRAVEL_ID_BASE + index, chapter, pair.first, pair.second)
    }

internal fun buildMediaPage(page: Int): List<MediaClip> =
    List(MEDIA_PAGE_SIZE) { offset ->
        val ordinal = page * MEDIA_PAGE_SIZE + offset
        MediaClip(
            id = MEDIA_ID_BASE + ordinal,
            title = "Clip P${page + 1}-${offset + 1}",
            durationMs = MEDIA_DURATION_BASE_MS + (offset * MEDIA_DURATION_STEP_MS),
            tint = tintForIndex(ordinal),
        )
    }

internal fun aspectRatioForIndex(index: Int): Float =
    when (index % RATIO_CYCLE) {
        0 -> RATIO_WIDE
        1 -> RATIO_TALL
        else -> RATIO_SQUARE
    }

internal fun tintForIndex(index: Int): Long =
    when (index % TINT_CYCLE) {
        0 -> TINT_A
        1 -> TINT_B
        2 -> TINT_C
        else -> TINT_D
    }
