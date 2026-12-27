// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentParallaxLayer
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxSceneMap
import mobi.parchment.widget.adapterview.SectionScrubber
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout

private const val PHOTO_GRID_HERO_SPAN: Int = 2
private const val PHOTO_GRID_COL_TWO: Int = 2
private const val SECTION_KEY_BASE: Long = 800L
private const val TRAVEL_FG_HEIGHT_DP: Int = 116
private const val TRAVEL_BG_FAR_HEIGHT_DP: Int = 440
private const val TRAVEL_BG_MID_HEIGHT_DP: Int = 520
private const val TRAVEL_BG_FAR_DEPTH: Float = 0.25f
private const val TRAVEL_BG_MID_DEPTH: Float = 0.55f
private const val TRAVEL_BG_REDUCED_DEPTH: Float = 1f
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

@Immutable
internal class MillionArchiveSnapshot(
    override val itemCount: Int = SHOWCASE_MILLION_ROWS,
    private val keyBase: Long,
) : ParchmentSnapshot {
    override fun idAt(position: Int): Long {
        require(position in 0 until itemCount) { "Position $position out of bounds for $itemCount." }
        return keyBase + position.toLong()
    }

    override fun positionForStableId(stableId: Long): Int {
        val delta = stableId - keyBase
        return if (delta in 0L until itemCount.toLong()) delta.toInt() else -1
    }
}

internal fun buildPublicationSections(
    articles: List<PublicationArticle>,
    expandedKeys: Set<Long>? = null,
    leadingItemCount: Int = 0,
): ParchmentSectionList {
    val chapters = groupPublicationChapters(articles)
    var listPosition = leadingItemCount.coerceAtLeast(0)
    val sections =
        chapters.mapIndexed { idx, chapter ->
            val sectionStart = if (idx == 0) 0 else listPosition
            listPosition++
            if (expandedKeys == null || chapter.key in expandedKeys) {
                var lastSub = ""
                for (article in chapter.articles) {
                    if (article.subChapter != lastSub) {
                        lastSub = article.subChapter
                        listPosition++
                    }
                    listPosition++
                }
            }
            SectionScrubber.Section(SECTION_KEY_BASE + idx, chapter.title, sectionStart)
        }
    return ParchmentSectionList(sections)
}

internal fun publicationListIndexForArticle(
    engine: ShowcaseEngine,
    articles: List<PublicationArticle>,
    articleId: Long,
    expandedKeys: Set<Long>? = null,
    leadingItemCount: Int = 0,
): Int {
    if (engine != ShowcaseEngine.PARCHMENT_NATIVE) {
        return articles.indexOfFirst { it.id == articleId }
    }
    val chapters = groupPublicationChapters(articles)
    var listPosition = leadingItemCount.coerceAtLeast(0)
    var matched = -1
    for (chapter in chapters) {
        listPosition++
        if (expandedKeys != null && chapter.key !in expandedKeys) continue
        var lastSub = ""
        for (article in chapter.articles) {
            if (article.subChapter != lastSub) {
                lastSub = article.subChapter
                listPosition++
            }
            if (matched < 0 && article.id == articleId) {
                matched = listPosition
            }
            listPosition++
        }
    }
    return matched
}

internal fun buildTravelForegroundScenes(notes: List<TravelNote>): ParchmentSceneList =
    ParchmentSceneList(notes.map { ParchmentSceneSpec(it.id, TRAVEL_FG_HEIGHT_DP.dp) })

internal fun buildTravelParallaxOptions(
    notes: List<TravelNote>,
    motionEnabled: Boolean,
): ParallaxOptions {
    val targets = IntArray(notes.size) { index -> notes[index].chapterIndex }
    val presentation =
        if (motionEnabled) {
            ParallaxOptions.Presentation.STRIP
        } else {
            ParallaxOptions.Presentation.ONE_SCENE
        }
    return ParallaxOptions
        .Builder()
        .presentation(presentation)
        .sceneMap(ParallaxSceneMap.byPosition(targets))
        .build()
}

internal fun buildTravelBackdropLayers(
    farContent: @Composable (Long) -> Unit,
    midContent: @Composable (Long) -> Unit,
    motionEnabled: Boolean = true,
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
    val farDepth = if (motionEnabled) TRAVEL_BG_FAR_DEPTH else TRAVEL_BG_REDUCED_DEPTH
    val midDepth = if (motionEnabled) TRAVEL_BG_MID_DEPTH else TRAVEL_BG_REDUCED_DEPTH
    return ParchmentParallaxLayerList.of(
        ParchmentParallaxLayer(
            layerId = 1,
            depthFactor = farDepth,
            scenes = farScenes,
            content = farContent,
        ),
        ParchmentParallaxLayer(
            layerId = 2,
            depthFactor = midDepth,
            scenes = midScenes,
            content = midContent,
        ),
    )
}
