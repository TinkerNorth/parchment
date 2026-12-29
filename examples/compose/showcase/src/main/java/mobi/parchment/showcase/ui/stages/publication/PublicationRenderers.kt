// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.publication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentScrubberColors
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.parchmentCollapsingHeader
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.rememberParchmentChromeScrollState
import mobi.parchment.showcase.data.PublicationArticleList
import mobi.parchment.showcase.data.PublicationChapterList
import mobi.parchment.showcase.data.SHOWCASE_MILLION_ROWS
import mobi.parchment.showcase.data.ViewRowSpec
import mobi.parchment.showcase.data.ViewRowSpecList
import mobi.parchment.showcase.data.groupPublicationChapters
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.MillionArchiveSnapshot
import mobi.parchment.showcase.ui.kit.MillionRowExtentProvider
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.viewhost.ShowcaseViewAdapter
import mobi.parchment.showcase.ui.viewhost.createShowcaseMillionAdapter

@Composable
private fun Modifier.archiveFocus(
    index: Int,
    state: PublicationIssueUiState,
): Modifier {
    if (index != state.pendingArchiveFocusIndex) return this
    val requester = remember { FocusRequester() }
    LaunchedEffect(requester, index) {
        if (index == state.pendingArchiveFocusIndex) {
            requester.requestFocus()
            state.pendingArchiveFocusIndex = -1
        }
    }
    return focusRequester(requester)
}

@Composable
internal fun NativePublicationStage(
    uiState: PublicationIssueUiState,
    holders: PublicationScrollHolders,
) {
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val scaledRowDp = (MILLION_ROW_DP * density.fontScale.coerceIn(1f, MILLION_ROW_MAX_FONT_SCALE)).toInt().dp
    val rowHeightPx = with(density) { scaledRowDp.roundToPx().coerceAtLeast(1) }
    val provider = remember(rowHeightPx) { MillionRowExtentProvider(rowHeightPx) }
    val millionSnapshot = remember { MillionArchiveSnapshot(SHOWCASE_MILLION_ROWS, MILLION_KEY_BASE) }

    if (uiState.millionMode) {
        LazyParchmentList(
            modifier = Modifier.fillMaxSize().parchmentFrameRate(holders.native.million),
            state = holders.native.million,
            contentPadding =
                PaddingValues(
                    start = tokens.spacing.lg,
                    end = tokens.spacing.lg,
                    bottom = tokens.spacing.md,
                ),
            spacing = tokens.spacing.xs,
            extentProvider = provider,
        ) {
            snapshot(millionSnapshot, contentType = { MILLION_CONTENT_TYPE }) { index ->
                val rowMod = Modifier.archiveFocus(index, uiState)
                PublicationArchiveRowCard(
                    index = index,
                    subtitle = "Exact O(log K) prefix",
                    rowHeightDp = scaledRowDp,
                    modifier = rowMod,
                )
            }
        }
    } else {
        NativeIssueAccordionStage(uiState.articles, holders.native.issue, holders.accordionState)
    }
}

@Composable
private fun NativeIssueAccordionStage(
    articles: PublicationArticleList,
    nativeState: ParchmentState,
    accordionState: ParchmentAccordionState,
) {
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val expandedKeys = accordionState.expandedKeys
    val sections =
        remember(articles, expandedKeys) {
            val index = publicationIndex(articles, accordionState)
            ParchmentSectionList(
                groupPublicationChapters(articles).items.mapIndexed { ordinal, chapter ->
                    ParchmentSection(SECTION_KEY_BASE + ordinal, chapter.title, index.chapterStart(ordinal))
                },
            )
        }
    val chapters = remember(articles) { groupPublicationChapters(articles) }
    var bannerHeightPx by remember { mutableIntStateOf(0) }
    val bannerHeightDp =
        if (bannerHeightPx > 0) with(density) { bannerHeightPx.toDp() } else PUBLICATION_HERO_MIN_HEIGHT_DP.dp
    val chromeState = rememberParchmentChromeScrollState(nativeState, collapseRange = bannerHeightDp)
    val scrubberColors =
        remember(tokens.colors.surfaces.outline, tokens.colors.ink.accent, tokens.colors.ink.muted) {
            ParchmentScrubberColors(
                trackColor = tokens.colors.surfaces.outline,
                thumbColor = tokens.colors.ink.accent,
                tickColor = tokens.colors.ink.muted,
            )
        }

    PublicationArticleParts.ArticlePrefetchEffect(
        listState = nativeState,
        articles = articles,
        accordion = accordionState,
    )

    Row(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            PublicationIssueHeroBanner(
                articleCount = articles.size,
                expandedCount = expandedKeys.size,
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .onSizeChanged { bannerHeightPx = it.height }
                        .parchmentCollapsingHeader(chromeState)
                        .padding(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            )
            PublicationArticleParts.AccordionList(nativeState, chapters, accordionState, bannerHeightDp)
        }
        ParchmentSectionScrubber(
            sections = sections,
            state = nativeState,
            colors = scrubberColors,
            modifier =
                Modifier
                    .width(SCRUBBER_WIDTH_DP.dp)
                    .fillMaxHeight()
                    .padding(vertical = tokens.spacing.sm)
                    .semantics { testTag = "g3:scrubber" },
        )
    }
}

@Composable
internal fun ViewPublicationStage(
    millionMode: Boolean,
    articles: PublicationArticleList,
    controllers: ViewPublicationControllers,
) {
    val density = LocalDensity.current
    val artworkCache = LocalCoastalArtworkCache.current
    val scaledRowDp = (MILLION_ROW_DP * density.fontScale.coerceIn(1f, MILLION_ROW_MAX_FONT_SCALE)).toInt().dp
    val rowPx = with(density) { scaledRowDp.roundToPx().coerceAtLeast(1) }
    if (millionMode) {
        val adapter = remember(rowPx) { createShowcaseMillionAdapter(rowPx) }
        ParchmentList(MILLION_VIEW_ID, adapter, controllers.million, Modifier.fillMaxSize())
    } else {
        val adapter =
            remember(articles, artworkCache) {
                val specs =
                    ViewRowSpecList(
                        articles.items.map { article ->
                            ViewRowSpec(
                                id = article.id,
                                label = "${article.chapter} — ${article.title}",
                                aspectRatio = 1f,
                                subtitle = article.summary.ifEmpty { article.subChapter },
                                artworkRes = article.artworkRes,
                                framing = article.framing,
                            )
                        },
                    )
                ShowcaseViewAdapter(rows = specs, artworkCache = artworkCache)
            }
        ParchmentList(ISSUE_VIEW_ID, adapter, controllers.issue, Modifier.fillMaxSize())
    }
}

@Composable
internal fun FoundationPublicationStage(
    uiState: PublicationIssueUiState,
    states: FoundationPublicationStates,
) {
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)

    if (uiState.millionMode) {
        val scaledRowDp = (MILLION_ROW_DP * density.fontScale.coerceIn(1f, MILLION_ROW_MAX_FONT_SCALE)).toInt().dp
        LazyColumn(
            state = states.million,
            modifier = Modifier.fillMaxSize(),
            contentPadding = pad,
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            items(
                count = SHOWCASE_MILLION_ROWS,
                key = { MILLION_KEY_BASE + it.toLong() },
                contentType = { MILLION_CONTENT_TYPE },
            ) { index ->
                val rowMod = Modifier.archiveFocus(index, uiState)
                PublicationArchiveRowCard(
                    index = index,
                    subtitle = "Foundation baseline",
                    rowHeightDp = scaledRowDp,
                    modifier = rowMod,
                )
            }
        }
    } else {
        LazyColumn(
            state = states.issue,
            modifier = Modifier.fillMaxSize(),
            contentPadding = pad,
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            items(
                items = uiState.articles.items,
                key = { it.id },
                contentType = { FOUNDATION_ARTICLE_CONTENT_TYPE },
            ) { article ->
                PublicationArticleCard(article = article)
            }
        }
    }
}

@Immutable
private object PublicationArticleParts {
    @Composable
    fun AccordionList(
        nativeState: ParchmentState,
        chapters: PublicationChapterList,
        accordionState: ParchmentAccordionState,
        bannerHeightDp: Dp,
    ) {
        val tokens = LocalCoastalTokens.current
        LazyParchmentList(
            modifier = Modifier.fillMaxSize().parchmentFrameRate(nativeState),
            state = nativeState,
            contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            spacing = tokens.spacing.sm,
            clipToPadding = false,
        ) {
            item(key = HERO_SPACER_KEY, contentType = HERO_SPACER_CONTENT_TYPE) {
                Spacer(Modifier.fillMaxWidth().height(bannerHeightDp))
            }
            chapters.items.forEachIndexed { chapterOrdinal, chapter ->
                expandableSection(
                    sectionKey = chapter.key,
                    accordionState = accordionState,
                    stickyHeader = true,
                    header = { isExpanded, headerModifier ->
                        PublicationChapterHeader(
                            modifier = headerModifier,
                            label = chapter.title,
                            articleCount = chapter.articles.size,
                            isExpanded = isExpanded,
                            tag = "g3:chapter_$chapterOrdinal",
                            onToggle = {
                                val toggled = accordionState.toggle(chapter.key)
                                check(toggled == accordionState.isExpanded(chapter.key))
                            },
                        )
                    },
                ) { emitPublicationChapterItems(chapter) }
            }
        }
    }

    @Composable
    fun ArticlePrefetchEffect(
        listState: ParchmentState,
        articles: PublicationArticleList,
        accordion: ParchmentAccordionState,
    ) {
        val artworkCache = LocalCoastalArtworkCache.current
        val density = LocalDensity.current

        LaunchedEffect(listState, articles, accordion.expandedKeys, artworkCache, density) {
            val thumbPx = with(density) { PUBLICATION_THUMB_DP.dp.roundToPx() }
            val index = publicationIndex(articles, accordion)
            val byId = articles.items.associateBy { it.id }
            val observer =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    if (artworkCache != null) {
                        for (position in entered) {
                            val article = byId[index.articleIdAt(position)] ?: continue
                            artworkCache.prewarm(article.artworkRes, article.framing, thumbPx, thumbPx)
                        }
                    }
                }
            listState.prefetchConfig = ParchmentPrefetchConfig(PUBLICATION_PREFETCH_LOOKAHEAD, observer)
        }
    }
}
