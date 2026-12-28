// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.parchmentCollapsingHeader
import mobi.parchment.compose.lazy.rememberParchmentAccordionState
import mobi.parchment.compose.lazy.rememberParchmentChromeScrollState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberParchmentListController

private const val PREFACE_ID: Long = 3000L
private const val PREFACE_CHAPTER: String = "Ch0 Intro"
private const val REMOVABLE_CHAPTER: String = "Ch2 Motion"
private const val FEATURE_ARTICLE_ID: Long = 3006L
private const val MISSING_ARTICLE_ID: Long = 999_999L
private const val HERO_SPACER_KEY: Long = 2999L
private const val HERO_SPACER_COUNT: Int = 1
private const val HERO_BANNER_DEFAULT_DP: Int = 60
private const val ISSUE_VIEW_ID: Long = 330L
private const val MILLION_VIEW_ID: Long = 331L
private const val MILLION_KEY_BASE: Long = 40_000_000L
private const val MILLION_ROW_DP: Int = 60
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

@Immutable
private data class PendingPublicationViewJump(
    val generation: Int,
    val millionMode: Boolean,
    val targetIndex: Int,
)

@Immutable
private data class PublicationJumpRequest(
    val targetIndex: Int,
    val millionMode: Boolean,
    val deferFrame: Boolean,
)

@Stable
private class PublicationIssueUiState(
    initialArticles: List<PublicationArticle>,
) {
    var articles: List<PublicationArticle> by mutableStateOf(initialArticles)
    var millionMode: Boolean by mutableStateOf(false)
    var lastJump: String by mutableStateOf("idle")
    var pendingViewJump: PendingPublicationViewJump? by mutableStateOf(null)
    private var jumpGeneration: Int = 0

    fun enqueueViewJump(
        millionMode: Boolean,
        targetIndex: Int,
    ) {
        jumpGeneration++
        pendingViewJump = PendingPublicationViewJump(jumpGeneration, millionMode, targetIndex)
    }

    fun jumpToFeature(
        engine: ShowcaseEngine,
        holders: PublicationScrollHolders,
        scope: CoroutineScope,
    ) {
        val article = articles.firstOrNull { it.id == FEATURE_ARTICLE_ID }
        val chapterKey = article?.let { chapterKeyFor(it.chapter) }
        val needsExpand = chapterKey != null && !holders.accordionState.isExpanded(chapterKey)
        if (chapterKey != null && needsExpand) {
            holders.accordionState.expand(chapterKey)
        }
        val modeChanged = article != null && millionMode
        if (modeChanged) millionMode = false
        val target =
            publicationListIndexForArticle(
                engine = engine,
                articles = articles,
                articleId = FEATURE_ARTICLE_ID,
                expandedKeys = holders.accordionState.expandedKeys,
                leadingItemCount = HERO_SPACER_COUNT,
            )
        lastJump = if (target >= 0) "hit:$FEATURE_ARTICLE_ID" else "fallback:$FEATURE_ARTICLE_ID"
        if (target >= 0) {
            val request =
                PublicationJumpRequest(
                    targetIndex = target,
                    millionMode = false,
                    deferFrame = needsExpand || modeChanged,
                )
            dispatchPublicationJump(engine, request, this, holders, scope)
        }
    }
}

@Stable
private data class EngineScrollPair<T>(
    val issue: T,
    val million: T,
) {
    fun active(millionMode: Boolean): T = if (millionMode) million else issue
}

@Stable
private data class PublicationScrollHolders(
    val native: EngineScrollPair<ParchmentState>,
    val view: EngineScrollPair<ParchmentListController>,
    val foundation: EngineScrollPair<LazyListState>,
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
            native = EngineScrollPair(rememberParchmentState(), rememberParchmentState()),
            view = EngineScrollPair(rememberParchmentListController(), rememberParchmentListController()),
            foundation = EngineScrollPair(rememberLazyListState(), rememberLazyListState()),
            accordionState = rememberParchmentAccordionState(initialExpandedKeys = initialChapterKeys),
        )
    val scope = rememberCoroutineScope()
    val activeViewController = holders.view.active(uiState.millionMode)

    LaunchedEffect(engine, uiState.millionMode, uiState.pendingViewJump, activeViewController.isAttached) {
        val pending = uiState.pendingViewJump
        when {
            pending == null -> Unit
            engine != ShowcaseEngine.PARCHMENT_VIEW -> uiState.pendingViewJump = null
            pending.millionMode == uiState.millionMode && activeViewController.isAttached -> {
                activeViewController.scrollToPosition(pending.targetIndex)
                uiState.pendingViewJump = null
            }
        }
    }

    val rowTotal = if (uiState.millionMode) SHOWCASE_MILLION_ROWS else uiState.articles.size

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        PublicationStatusBar(
            engine = engine,
            millionMode = uiState.millionMode,
            rowTotal = rowTotal,
            holders = holders,
            statusTail = "jump=${uiState.lastJump} exp=${holders.accordionState.expandedKeys.size}",
        )
        PublicationToolbar(millionMode = uiState.millionMode) { action ->
            applyPublicationAction(uiState, engine, holders, scope, action)
        }
        PublicationBody(engine, loadState, uiState, holders) {
            uiState.articles = initialArticles
            uiState.millionMode = false
            uiState.pendingViewJump = null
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
        PublicationToolbarAction.JUMP_FEATURE -> uiState.jumpToFeature(engine, holders, scope)
        PublicationToolbarAction.JUMP_MISSING -> {
            val found = uiState.articles.any { it.id == MISSING_ARTICLE_ID }
            uiState.lastJump = if (found) "hit:$MISSING_ARTICLE_ID" else "fallback:$MISSING_ARTICLE_ID"
        }
        PublicationToolbarAction.TOGGLE_MILLION -> {
            uiState.millionMode = !uiState.millionMode
            uiState.pendingViewJump = null
            uiState.lastJump = if (uiState.millionMode) "million_ready" else "issue_ready"
        }
        PublicationToolbarAction.JUMP_MILLION -> {
            val modeChanged = !uiState.millionMode
            uiState.millionMode = true
            uiState.lastJump = "jump:$SHOWCASE_MILLION_TARGET"
            val request =
                PublicationJumpRequest(
                    targetIndex = SHOWCASE_MILLION_TARGET,
                    millionMode = true,
                    deferFrame = modeChanged,
                )
            dispatchPublicationJump(engine, request, uiState, holders, scope)
        }
    }
}

@Composable
private fun PublicationStatusBar(
    engine: ShowcaseEngine,
    millionMode: Boolean,
    rowTotal: Int,
    holders: PublicationScrollHolders,
    statusTail: String,
) {
    val modeLabel = if (millionMode) "1M" else "issue"
    val (firstVisible, visibleCount) =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE -> {
                val active = holders.native.active(millionMode)
                active.firstVisibleItemIndex to active.layoutInfo.visibleItemsInfo.size
            }
            ShowcaseEngine.PARCHMENT_VIEW -> {
                val active = holders.view.active(millionMode)
                val first = active.firstVisiblePosition
                val last = active.lastVisiblePosition
                val vis = if (first >= 0 && last >= first) last - first + 1 else 0
                first.coerceAtLeast(0) to vis
            }
            ShowcaseEngine.FOUNDATION -> {
                val active = holders.foundation.active(millionMode)
                active.firstVisibleItemIndex to active.layoutInfo.visibleItemsInfo.size
            }
        }
    val status =
        "g3:${engine.code} mode=$modeLabel rows=$rowTotal " +
            "first=$firstVisible vis=$visibleCount $statusTail"
    ShowcaseStatusBar(status = status, tag = "g3:status")
}

private fun dispatchPublicationJump(
    engine: ShowcaseEngine,
    request: PublicationJumpRequest,
    uiState: PublicationIssueUiState,
    holders: PublicationScrollHolders,
    scope: CoroutineScope,
) {
    when (engine) {
        ShowcaseEngine.PARCHMENT_VIEW -> {
            val controller = holders.view.active(request.millionMode)
            if (!request.deferFrame && controller.isAttached) {
                controller.scrollToPosition(request.targetIndex)
            } else {
                uiState.enqueueViewJump(request.millionMode, request.targetIndex)
            }
        }
        ShowcaseEngine.FOUNDATION -> {
            val targetState = holders.foundation.active(request.millionMode)
            scope.launch { targetState.scrollToItem(request.targetIndex) }
        }
        ShowcaseEngine.PARCHMENT_NATIVE -> {
            val targetState = holders.native.active(request.millionMode)
            scope.launch {
                if (request.deferFrame) withFrameNanos { }
                targetState.scrollToItem(request.targetIndex)
            }
        }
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
            ViewPublicationStage(uiState.millionMode, uiState.articles, holders.view)
        }
        else -> {
            FoundationPublicationStage(uiState.millionMode, uiState.articles, holders.foundation)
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
        LazyParchmentList(Modifier.fillMaxSize(), holders.native.million, extentProvider = provider) {
            snapshot(millionSnapshot) { index ->
                PublicationRowCard("Archive Row #${index + 1}", "Exact O(log K) prefix", MILLION_ROW_DP)
            }
        }
    } else {
        NativeIssueAccordionStage(articles, holders.native.issue, holders.accordionState)
    }
}

@Composable
private fun NativeIssueAccordionStage(
    articles: List<PublicationArticle>,
    nativeState: ParchmentState,
    accordionState: ParchmentAccordionState,
) {
    val density = LocalDensity.current
    val expandedKeys = accordionState.expandedKeys
    val sections =
        remember(articles, expandedKeys) {
            buildPublicationSections(articles, expandedKeys, leadingItemCount = HERO_SPACER_COUNT)
        }
    val chapters = remember(articles) { groupPublicationChapters(articles) }
    var bannerHeightPx by remember { mutableIntStateOf(0) }
    val bannerHeightDp =
        if (bannerHeightPx > 0) with(density) { bannerHeightPx.toDp() } else HERO_BANNER_DEFAULT_DP.dp
    val chromeState = rememberParchmentChromeScrollState(nativeState, collapseRange = bannerHeightDp)
    val bannerMod =
        Modifier
            .onSizeChanged { bannerHeightPx = it.height }
            .parchmentCollapsingHeader(chromeState)

    Row(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            PublicationIssueHeroBanner(
                articleCount = articles.size,
                expandedCount = expandedKeys.size,
                modifier = Modifier.align(Alignment.TopStart).then(bannerMod),
            )
            LazyParchmentList(
                modifier = Modifier.fillMaxSize(),
                state = nativeState,
                spacing = SHOWCASE_GAP_XS_DP.dp,
                clipToPadding = false,
            ) {
                item(key = HERO_SPACER_KEY) { Spacer(Modifier.fillMaxWidth().height(bannerHeightDp)) }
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
                    ) { emitPublicationChapterItems(chapter) }
                }
            }
        }
        ParchmentSectionScrubber(sections, nativeState, Modifier.width(SCRUBBER_WIDTH_DP.dp).fillMaxHeight())
    }
}

@Composable
private fun ViewPublicationStage(
    millionMode: Boolean,
    articles: List<PublicationArticle>,
    controllers: EngineScrollPair<ParchmentListController>,
) {
    val density = LocalDensity.current
    val rowPx = with(density) { MILLION_ROW_DP.dp.roundToPx().coerceAtLeast(1) }
    if (millionMode) {
        val adapter = remember(rowPx) { ShowcaseMillionAdapter(rowPx) }
        ParchmentList(MILLION_VIEW_ID, adapter, controllers.million, Modifier.fillMaxSize())
    } else {
        val adapter =
            remember(articles) {
                val specs = articles.map { ViewRowSpec(it.id, "${it.chapter} — ${it.title}", 1f, COLOR_SURFACE) }
                ShowcaseViewAdapter(specs)
            }
        ParchmentList(ISSUE_VIEW_ID, adapter, controllers.issue, Modifier.fillMaxSize())
    }
}

@Composable
private fun FoundationPublicationStage(
    millionMode: Boolean,
    articles: List<PublicationArticle>,
    states: EngineScrollPair<LazyListState>,
) {
    if (millionMode) {
        LazyColumn(
            state = states.million,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        ) {
            items(count = SHOWCASE_MILLION_ROWS, key = { MILLION_KEY_BASE + it.toLong() }) { index ->
                PublicationRowCard("Archive Row #${index + 1}", "Foundation baseline", MILLION_ROW_DP)
            }
        }
    } else {
        LazyColumn(
            state = states.issue,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        ) {
            items(items = articles, key = { it.id }) { article ->
                PublicationRowCard(article.title, "${article.chapter} • ${article.subChapter}", ARTICLE_HEIGHT_DP)
            }
        }
    }
}
