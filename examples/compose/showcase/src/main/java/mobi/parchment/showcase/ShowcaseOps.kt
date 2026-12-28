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
private const val CHAPTER_KEY_BASE: Long = 100_000_000_000L
private const val SECTION_KEY_BASE: Long = 800L
private const val TRAVEL_FG_HEIGHT_DP: Int = 116
private const val OPS_TRAVEL_BG_FAR_HEIGHT_DP: Int = 440
private const val OPS_TRAVEL_BG_MID_HEIGHT_DP: Int = 520
private const val OPS_TRAVEL_BG_FAR_DEPTH: Float = 0.25f
private const val OPS_TRAVEL_BG_MID_DEPTH: Float = 0.55f
private const val OPS_TRAVEL_BG_REDUCED_DEPTH: Float = 1f
private const val OPS_TRAVEL_BG_FAR_ID_BASE: Long = 9100L
private const val OPS_TRAVEL_BG_MID_ID_BASE: Long = 9200L
private const val OPS_TRAVEL_BG_SCENE_COUNT: Int = 3

internal fun moveShelfToTop(
    shelves: SocialShelfList,
    targetId: Long,
): SocialShelfList {
    val target = shelves.items.firstOrNull { it.id == targetId } ?: return shelves
    return SocialShelfList(listOf(target) + shelves.items.filterNot { it.id == targetId })
}

internal fun incrementTopReactions(shelves: SocialShelfList): SocialShelfList {
    if (shelves.isEmpty()) return shelves
    val head = shelves.items.first()
    return SocialShelfList(listOf(head.copy(reactions = head.reactions + 1)) + shelves.items.drop(1))
}

internal fun reorderShelves(
    shelves: SocialShelfList,
    from: Int,
    to: Int,
): SocialShelfList {
    if (from !in shelves.items.indices || to !in shelves.items.indices || from == to) return shelves
    val mutable = shelves.items.toMutableList()
    val item = mutable.removeAt(from)
    mutable.add(to, item)
    return SocialShelfList(mutable)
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

internal fun chapterKeyFor(chapter: String): Long = CHAPTER_KEY_BASE + chapter.hashCode().toLong()

internal fun groupPublicationChapters(articles: PublicationArticleList): PublicationChapterList {
    val grouped = LinkedHashMap<String, MutableList<PublicationArticle>>()
    for (article in articles.items) {
        grouped.getOrPut(article.chapter) { ArrayList() } += article
    }
    val chapters =
        grouped.entries.map { (chapter, items) ->
            PublicationChapterGroup(
                key = chapterKeyFor(chapter),
                title = chapter,
                articles = PublicationArticleList(items),
            )
        }
    return PublicationChapterList(chapters)
}

internal fun buildPublicationSections(
    articles: PublicationArticleList,
    expandedKeys: PinnedIdSet? = null,
    leadingItemCount: Int = 0,
): ParchmentSectionList {
    val chapters = groupPublicationChapters(articles)
    var listPosition = leadingItemCount.coerceAtLeast(0)
    val sections =
        chapters.items.mapIndexed { idx, chapter ->
            val sectionStart = if (idx == 0) 0 else listPosition
            listPosition++
            if (expandedKeys == null || chapter.key in expandedKeys) {
                var lastSub = ""
                for (article in chapter.articles.items) {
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
    articles: PublicationArticleList,
    articleId: Long,
    expandedKeys: PinnedIdSet? = null,
    leadingItemCount: Int = 0,
): Int {
    if (engine != ShowcaseEngine.PARCHMENT_NATIVE) {
        return articles.items.indexOfFirst { it.id == articleId }
    }
    val chapters = groupPublicationChapters(articles)
    var listPosition = leadingItemCount.coerceAtLeast(0)
    var matched = -1
    for (chapter in chapters.items) {
        listPosition++
        if (expandedKeys != null && chapter.key !in expandedKeys) continue
        var lastSub = ""
        for (article in chapter.articles.items) {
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

@Immutable
internal object TravelParallaxOps {
    fun buildForegroundScenes(notes: TravelNoteList): ParchmentSceneList =
        ParchmentSceneList(notes.items.map { ParchmentSceneSpec(it.id, TRAVEL_FG_HEIGHT_DP.dp) })

    fun buildParallaxOptions(
        notes: TravelNoteList,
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

    fun buildBackdropLayers(
        farContent: @Composable (Long) -> Unit,
        midContent: @Composable (Long) -> Unit,
        motionEnabled: Boolean = true,
        sceneCount: Int = OPS_TRAVEL_BG_SCENE_COUNT,
    ): ParchmentParallaxLayerList {
        val farScenes =
            ParchmentSceneList(
                List(sceneCount) { idx ->
                    ParchmentSceneSpec(OPS_TRAVEL_BG_FAR_ID_BASE + idx, OPS_TRAVEL_BG_FAR_HEIGHT_DP.dp)
                },
            )
        val midScenes =
            ParchmentSceneList(
                List(sceneCount) { idx ->
                    ParchmentSceneSpec(OPS_TRAVEL_BG_MID_ID_BASE + idx, OPS_TRAVEL_BG_MID_HEIGHT_DP.dp)
                },
            )
        val farDepth = if (motionEnabled) OPS_TRAVEL_BG_FAR_DEPTH else OPS_TRAVEL_BG_REDUCED_DEPTH
        val midDepth = if (motionEnabled) OPS_TRAVEL_BG_MID_DEPTH else OPS_TRAVEL_BG_REDUCED_DEPTH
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
}
