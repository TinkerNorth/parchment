// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.parchmentCollapsingHeader
import mobi.parchment.compose.lazy.rememberParchmentAccordionState
import mobi.parchment.compose.lazy.rememberParchmentChromeScrollState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberShelfStateStore

private const val PREFACE_ID: Long = 3000L
private const val PREFACE_CHAPTER: String = "Ch0 Intro"
private const val REMOVABLE_CHAPTER: String = "Ch2 Motion"
private const val FEATURE_ARTICLE_ID: Long = 3006L
private const val MISSING_ARTICLE_ID: Long = 999_999L
private const val ISSUE_VIEW_ID: Long = 330L
private const val MILLION_VIEW_ID: Long = 331L
private const val MILLION_KEY_BASE: Long = 40_000_000L
private const val MILLION_ROW_DP: Int = 52
private const val SCRUBBER_WIDTH_DP: Int = 24
private const val ARTICLE_HEIGHT_DP: Int = 64

private enum class PublicationToolbarAction {
    ADD_PREFACE,
    REMOVE_CH2,
    JUMP_FEATURE,
    JUMP_MISSING,
    TOGGLE_MILLION,
    JUMP_MILLION,
}

@Stable
private class PublicationIssueUiState(
    initialArticles: List<PublicationArticle>,
) {
    var articles: List<PublicationArticle> by mutableStateOf(initialArticles)
    var millionMode: Boolean by mutableStateOf(false)
    var lastJump: String by mutableStateOf("idle")
}

@Stable
private data class PublicationScrollHolders(
    val nativeState: ParchmentState,
    val millionState: ParchmentState,
    val foundationState: LazyListState,
    val accordionState: ParchmentAccordionState,
)

@Composable
internal fun PublicationIssueScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    val initialArticles = remember { buildPublicationIssue() }
    val initialChapterKeys =
        remember(initialArticles) { groupPublicationChapters(initialArticles).map { it.key }.toSet() }
    val uiState = remember(initialArticles) { PublicationIssueUiState(initialArticles) }
    val holders =
        PublicationScrollHolders(
            nativeState = rememberParchmentState(),
            millionState = rememberParchmentState(),
            foundationState = rememberLazyListState(),
            accordionState = rememberParchmentAccordionState(initialExpandedKeys = initialChapterKeys),
        )
    val scope = rememberCoroutineScope()

    val activeState = if (uiState.millionMode) holders.millionState else holders.nativeState
    val rowTotal = if (uiState.millionMode) SHOWCASE_MILLION_ROWS else uiState.articles.size

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        PublicationStatusBar(
            engine = engine,
            millionMode = uiState.millionMode,
            rowTotal = rowTotal,
            activeState = activeState,
            statusTail = "jump=${uiState.lastJump} exp=${holders.accordionState.expandedKeys.size}",
        )
        PublicationToolbar(millionMode = uiState.millionMode) { action ->
            applyPublicationAction(uiState, engine, holders, scope, action)
        }
        PublicationBody(engine, loadState, uiState, holders) {
            uiState.articles = initialArticles
            uiState.millionMode = false
            holders.accordionState.expandAll(initialChapterKeys)
            onLoadStateChange(FeedLoadState.READY)
        }
    }
}

private fun applyPublicationAction(
    uiState: PublicationIssueUiState,
    engine: ShowcaseEngine,
    holders: PublicationScrollHolders,
    scope: CoroutineScope,
    action: PublicationToolbarAction,
) {
    when (action) {
        PublicationToolbarAction.ADD_PREFACE -> {
            if (uiState.articles.none { it.id == PREFACE_ID }) {
                val preface = PublicationArticle(PREFACE_ID, PREFACE_CHAPTER, "0.1 Note", "Preface")
                uiState.articles = listOf(preface) + uiState.articles
                holders.accordionState.expand(chapterKeyFor(PREFACE_CHAPTER))
                uiState.lastJump = "preface"
            }
        }
        PublicationToolbarAction.REMOVE_CH2 -> {
            uiState.articles = uiState.articles.filterNot { it.chapter == REMOVABLE_CHAPTER }
            holders.accordionState.collapse(chapterKeyFor(REMOVABLE_CHAPTER))
            uiState.lastJump = "drop_ch2"
        }
        PublicationToolbarAction.JUMP_FEATURE -> {
            val target = publicationListIndexForArticle(engine, uiState.articles, FEATURE_ARTICLE_ID)
            uiState.lastJump = if (target >= 0) "hit:$FEATURE_ARTICLE_ID" else "fallback:$FEATURE_ARTICLE_ID"
            if (target >= 0) {
                scope.launch { jumpList(engine, target, holders.nativeState, holders.foundationState) }
            }
        }
        PublicationToolbarAction.JUMP_MISSING -> {
            val found = uiState.articles.any { it.id == MISSING_ARTICLE_ID }
            uiState.lastJump = if (found) "hit:$MISSING_ARTICLE_ID" else "fallback:$MISSING_ARTICLE_ID"
        }
        PublicationToolbarAction.TOGGLE_MILLION -> {
            uiState.millionMode = !uiState.millionMode
            uiState.lastJump = if (uiState.millionMode) "million_ready" else "issue_ready"
        }
        PublicationToolbarAction.JUMP_MILLION -> {
            uiState.millionMode = true
            uiState.lastJump = "jump:$SHOWCASE_MILLION_TARGET"
            scope.launch {
                jumpList(engine, SHOWCASE_MILLION_TARGET, holders.millionState, holders.foundationState)
            }
        }
    }
}

@Composable
private fun PublicationStatusBar(
    engine: ShowcaseEngine,
    millionMode: Boolean,
    rowTotal: Int,
    activeState: ParchmentState,
    statusTail: String,
) {
    val modeLabel = if (millionMode) "1M" else "issue"
    val status =
        "g3:${engine.code} mode=$modeLabel rows=$rowTotal " +
            "first=${activeState.firstVisibleItemIndex} vis=${activeState.layoutInfo.visibleItemsInfo.size} " +
            statusTail
    ShowcaseStatusBar(status = status, tag = "g3:status")
}

private suspend fun jumpList(
    engine: ShowcaseEngine,
    targetIndex: Int,
    parchmentState: ParchmentState,
    foundationState: LazyListState,
) {
    if (engine == ShowcaseEngine.FOUNDATION) {
        foundationState.scrollToItem(targetIndex)
    } else {
        parchmentState.scrollToItem(targetIndex)
    }
}

@Composable
private fun PublicationToolbar(
    millionMode: Boolean,
    onAction: (PublicationToolbarAction) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        ShowcaseChip("Add Preface", tag = "g3:preface") { onAction(PublicationToolbarAction.ADD_PREFACE) }
        ShowcaseChip("Remove Ch2", tag = "g3:remove_ch2") { onAction(PublicationToolbarAction.REMOVE_CH2) }
        ShowcaseChip("Jump Feature", tag = "g3:jump_feature") { onAction(PublicationToolbarAction.JUMP_FEATURE) }
        ShowcaseChip("Jump Missing", tag = "g3:jump_missing") { onAction(PublicationToolbarAction.JUMP_MISSING) }
        ShowcaseChip("1M Mode", selected = millionMode, tag = "g3:million") {
            onAction(PublicationToolbarAction.TOGGLE_MILLION)
        }
        ShowcaseChip("Jump 750K", tag = "g3:jump_750k") { onAction(PublicationToolbarAction.JUMP_MILLION) }
    }
}

@Composable
private fun PublicationBody(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    uiState: PublicationIssueUiState,
    holders: PublicationScrollHolders,
    onRestore: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR -> {
            ShowcaseErrorPanel(message = "Issue manifest failed validation.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || (!uiState.millionMode && uiState.articles.isEmpty()) -> {
            ShowcaseEmptyPanel(message = "No articles remain in this issue.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            NativePublicationStage(uiState.millionMode, uiState.articles, holders)
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            ViewPublicationStage(uiState.millionMode, uiState.articles)
        }
        else -> {
            FoundationPublicationStage(uiState.millionMode, uiState.articles, holders.foundationState)
        }
    }
}

@Composable
private fun NativePublicationStage(
    millionMode: Boolean,
    articles: List<PublicationArticle>,
    holders: PublicationScrollHolders,
) {
    val density = LocalDensity.current
    val rowHeightPx = with(density) { MILLION_ROW_DP.dp.roundToPx().coerceAtLeast(1) }
    val provider = remember(rowHeightPx) { MillionRowExtentProvider(rowHeightPx) }
    val millionSnapshot = remember { MillionArchiveSnapshot(SHOWCASE_MILLION_ROWS, MILLION_KEY_BASE) }

    if (millionMode) {
        LazyParchmentList(Modifier.fillMaxSize(), holders.millionState, extentProvider = provider) {
            snapshot(millionSnapshot) { index ->
                PublicationRowCard("Archive Row #${index + 1}", "Exact O(log K) prefix", MILLION_ROW_DP)
            }
        }
    } else {
        NativeIssueAccordionStage(articles, holders.nativeState, holders.accordionState)
    }
}

@Composable
private fun NativeIssueAccordionStage(
    articles: List<PublicationArticle>,
    nativeState: ParchmentState,
    accordionState: ParchmentAccordionState,
) {
    val sections = remember(articles) { buildPublicationSections(articles) }
    val chapters = remember(articles) { groupPublicationChapters(articles) }
    val chromeState = rememberParchmentChromeScrollState(nativeState)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        PublicationIssueHeroBanner(
            articleCount = articles.size,
            expandedCount = accordionState.expandedKeys.size,
            modifier = Modifier.parchmentCollapsingHeader(chromeState),
        )
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyParchmentList(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                state = nativeState,
                spacing = SHOWCASE_GAP_XS_DP.dp,
            ) {
                chapters.forEachIndexed { chapterOrdinal, chapter ->
                    expandableSection(
                        sectionKey = chapter.key,
                        accordionState = accordionState,
                        stickyHeader = true,
                        header = { isExpanded ->
                            PublicationChapterHeader(
                                label = chapter.title,
                                articleCount = chapter.articles.size,
                                isExpanded = isExpanded,
                                tag = "g3:chapter_$chapterOrdinal",
                                onToggle = { accordionState.toggle(chapter.key) },
                            )
                        },
                    ) {
                        emitPublicationChapterItems(chapter)
                    }
                }
            }
            ParchmentSectionScrubber(sections, nativeState, Modifier.width(SCRUBBER_WIDTH_DP.dp).fillMaxHeight())
        }
    }
}

@Composable
private fun ViewPublicationStage(
    millionMode: Boolean,
    articles: List<PublicationArticle>,
) {
    val store = rememberShelfStateStore()
    val density = LocalDensity.current
    val rowPx = with(density) { MILLION_ROW_DP.dp.roundToPx().coerceAtLeast(1) }
    if (millionMode) {
        val adapter = remember(rowPx) { ShowcaseMillionAdapter(rowPx) }
        ParchmentList(MILLION_VIEW_ID, adapter, store, Modifier.fillMaxSize())
    } else {
        val adapter =
            remember(articles) {
                val specs = articles.map { ViewRowSpec(it.id, "${it.chapter} — ${it.title}", 1f, COLOR_SURFACE) }
                ShowcaseViewAdapter(specs)
            }
        ParchmentList(ISSUE_VIEW_ID, adapter, store, Modifier.fillMaxSize())
    }
}

@Composable
private fun FoundationPublicationStage(
    millionMode: Boolean,
    articles: List<PublicationArticle>,
    foundationState: LazyListState,
) {
    LazyColumn(
        state = foundationState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        if (millionMode) {
            items(count = SHOWCASE_MILLION_ROWS, key = { MILLION_KEY_BASE + it.toLong() }) { index ->
                PublicationRowCard("Archive Row #${index + 1}", "Foundation baseline", MILLION_ROW_DP)
            }
        } else {
            items(items = articles, key = { it.id }) { article ->
                PublicationRowCard(article.title, "${article.chapter} • ${article.subChapter}", ARTICLE_HEIGHT_DP)
            }
        }
    }
}
