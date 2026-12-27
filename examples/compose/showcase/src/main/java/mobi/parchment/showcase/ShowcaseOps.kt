// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentParallaxLayer
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.widget.adapterview.SectionScrubber
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout

private const val PHOTO_GRID_HERO_SPAN: Int = 2
private const val PHOTO_GRID_COL_TWO: Int = 2
private const val SECTION_KEY_BASE: Long = 800L
private const val TRAVEL_FG_HEIGHT_DP: Int = 110
private const val TRAVEL_BG_FAR_HEIGHT_DP: Int = 180
private const val TRAVEL_BG_MID_HEIGHT_DP: Int = 220
private const val TRAVEL_BG_FAR_DEPTH: Float = 0.25f
private const val TRAVEL_BG_MID_DEPTH: Float = 0.55f
private const val TRAVEL_BG_FAR_ID_BASE: Long = 9100L
private const val TRAVEL_BG_MID_ID_BASE: Long = 9200L
private const val TRAVEL_BG_SCENE_COUNT: Int = 3

internal fun moveShelfToTop(
    shelves: List<SocialShelfSection>,
    targetId: Long,
): List<SocialShelfSection> {
    val target = shelves.firstOrNull { it.id == targetId } ?: return shelves
    return listOf(target) + shelves.filterNot { it.id == targetId }
}

internal fun incrementTopReactions(shelves: List<SocialShelfSection>): List<SocialShelfSection> {
    if (shelves.isEmpty()) return shelves
    val head = shelves.first()
    return listOf(head.copy(reactions = head.reactions + 1)) + shelves.drop(1)
}

internal fun reorderShelves(
    shelves: List<SocialShelfSection>,
    from: Int,
    to: Int,
): List<SocialShelfSection> {
    if (from !in shelves.indices || to !in shelves.indices || from == to) return shelves
    val mutable = shelves.toMutableList()
    val item = mutable.removeAt(from)
    mutable.add(to, item)
    return mutable
}

internal fun buildPhotoPattern(): ParchmentPattern =
    parchmentPattern {
        group(
            GridPatternItemDefinition(0, 0, PHOTO_GRID_HERO_SPAN, PHOTO_GRID_HERO_SPAN),
            GridPatternItemDefinition(0, PHOTO_GRID_COL_TWO, 1, 1),
            GridPatternItemDefinition(1, PHOTO_GRID_COL_TWO, 1, 1),
        )
    }

internal fun buildPhotoViewLayout(): SectionLayout {
    val tiles =
        listOf(
            GridPatternItemDefinition(0, 0, PHOTO_GRID_HERO_SPAN, PHOTO_GRID_HERO_SPAN),
            GridPatternItemDefinition(0, PHOTO_GRID_COL_TWO, 1, 1),
            GridPatternItemDefinition(1, PHOTO_GRID_COL_TWO, 1, 1),
        )
    return SectionLayout.mosaic(GridPatternGroupDefinition(true, tiles))
}

internal fun buildPublicationSections(articles: List<PublicationArticle>): ParchmentSectionList {
    val seen = LinkedHashMap<String, Int>()
    articles.forEachIndexed { index, article ->
        if (!seen.containsKey(article.chapter)) {
            seen[article.chapter] = index
        }
    }
    val sections =
        seen.entries.mapIndexed { idx, entry ->
            SectionScrubber.Section(SECTION_KEY_BASE + idx, entry.key, entry.value)
        }
    return ParchmentSectionList(sections)
}

internal fun buildTravelForegroundScenes(notes: List<TravelNote>): ParchmentSceneList =
    ParchmentSceneList(notes.map { ParchmentSceneSpec(it.id, TRAVEL_FG_HEIGHT_DP.dp) })

internal fun buildTravelBackdropLayers(
    farContent: @Composable (Long) -> Unit,
    midContent: @Composable (Long) -> Unit,
): ParchmentParallaxLayerList {
    val farScenes =
        ParchmentSceneList(
            List(TRAVEL_BG_SCENE_COUNT) { idx ->
                ParchmentSceneSpec(TRAVEL_BG_FAR_ID_BASE + idx, TRAVEL_BG_FAR_HEIGHT_DP.dp)
            },
        )
    val midScenes =
        ParchmentSceneList(
            List(TRAVEL_BG_SCENE_COUNT) { idx ->
                ParchmentSceneSpec(TRAVEL_BG_MID_ID_BASE + idx, TRAVEL_BG_MID_HEIGHT_DP.dp)
            },
        )
    return ParchmentParallaxLayerList.of(
        ParchmentParallaxLayer(
            layerId = 1,
            depthFactor = TRAVEL_BG_FAR_DEPTH,
            scenes = farScenes,
            content = farContent,
        ),
        ParchmentParallaxLayer(
            layerId = 2,
            depthFactor = TRAVEL_BG_MID_DEPTH,
            scenes = midScenes,
            content = midContent,
        ),
    )
}
