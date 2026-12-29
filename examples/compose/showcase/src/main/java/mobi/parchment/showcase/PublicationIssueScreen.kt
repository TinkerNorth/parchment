// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentScrubberColors
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.parchmentCollapsingHeader
import mobi.parchment.compose.lazy.parchmentFrameRate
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
private const val ISSUE_VIEW_ID: Long = 330L
private const val MILLION_VIEW_ID: Long = 331L
private const val MILLION_KEY_BASE: Long = 40_000_000L
private const val MILLION_ROW_DP: Int = 64
private const val MILLION_ROW_MAX_FONT_SCALE: Float = 2f
private const val MILLION_STEP_ROWS: Int = 50_000
private const val PUBLICATION_FOCUS_RETRY_FRAMES: Int = 24
private const val SCRUBBER_WIDTH_DP: Int = 28
private const val PUBLICATION_PREFETCH_LOOKAHEAD: Int = 4
private const val HERO_SPACER_CONTENT_TYPE: String = "pub_hero_spacer"
private const val MILLION_CONTENT_TYPE: String = "pub_million_row"
private const val FOUNDATION_ARTICLE_CONTENT_TYPE: String = "pub_foundation_article"
private const val KEY_PUB_HAS_PREFACE: String = "pub_has_preface"
private const val KEY_PUB_REMOVED_CH2: String = "pub_removed_ch2"
private const val KEY_PUB_MILLION_MODE: String = "pub_million_mode"
private const val KEY_PUB_LAST_JUMP: String = "pub_last_jump"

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
private data class NativePublicationStates(
    val issue: ParchmentState,
    val million: ParchmentState,
) {
    fun active(millionMode: Boolean): ParchmentState = if (millionMode) million else issue
}

@Stable
private data class ViewPublicationControllers(
    val issue: ParchmentListController,
    val million: ParchmentListController,
) {
    fun active(millionMode: Boolean): ParchmentListController = if (millionMode) million else issue
}

@Stable
private data class FoundationPublicationStates(
    val issue: LazyListState,
    val million: LazyListState,
) {
    fun active(millionMode: Boolean): LazyListState = if (millionMode) million else issue
}

@Stable
private data class PublicationScrollHolders(
    val native: NativePublicationStates,
    val view: ViewPublicationControllers,
    val foundation: FoundationPublicationStates,
    val accordionState: ParchmentAccordionState,
)

@Stable
private class PublicationIssueUiState(
    initialArticles: PublicationArticleList,
) {
    var articles: PublicationArticleList by mutableStateOf(initialArticles)
    var millionMode: Boolean by mutableStateOf(false)
    var lastJump: String by mutableStateOf("idle")
    var pendingViewJump: PendingPublicationViewJump? by mutableStateOf(null)
    var pendingArchiveFocusIndex: Int by mutableIntStateOf(-1)
    var archiveFocusGeneration: Int by mutableIntStateOf(0)
    private var jumpGeneration: Int = 0

    fun requestArchiveFocus(targetIndex: Int) {
        pendingArchiveFocusIndex = targetIndex
        archiveFocusGeneration++
    }

    fun saveToBundle(): Bundle =
        Bundle().apply {
            putBoolean(KEY_PUB_HAS_PREFACE, articles.items.any { it.id == PREFACE_ID })
            putBoolean(KEY_PUB_REMOVED_CH2, articles.items.none { it.chapter == REMOVABLE_CHAPTER })
            putBoolean(KEY_PUB_MILLION_MODE, millionMode)
            putString(KEY_PUB_LAST_JUMP, lastJump)
        }

    fun restoreFromBundle(
        bundle: Bundle,
        baseArticles: PublicationArticleList,
    ) {
        val hasPreface = bundle.getBoolean(KEY_PUB_HAS_PREFACE, false)
        val removedCh2 = bundle.getBoolean(KEY_PUB_REMOVED_CH2, false)
        val filtered =
            if (removedCh2) {
                baseArticles.items.filterNot { it.chapter == REMOVABLE_CHAPTER }
            } else {
                baseArticles.items
            }
        articles =
            PublicationArticleList(
                if (hasPreface) listOf(PublicationOps.buildPrefaceArticle()) + filtered else filtered,
            )
        millionMode = bundle.getBoolean(KEY_PUB_MILLION_MODE, false)
        lastJump = bundle.getString(KEY_PUB_LAST_JUMP) ?: "idle"
    }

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
        val article = articles.items.firstOrNull { it.id == FEATURE_ARTICLE_ID }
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
                expandedKeys = PinnedIdSet(holders.accordionState.expandedKeys),
                leadingItemCount = HERO_SPACER_COUNT,
            )
        lastJump = if (target >= 0) "hit:$FEATURE_ARTICLE_ID" else "fallback:$FEATURE_ARTICLE_ID"
        if (target >= 0) {
            val request = PublicationJumpRequest(target, millionMode = false, deferFrame = needsExpand || modeChanged)
            PublicationOps.dispatchJump(engine, request, this, holders, scope)
        }
    }
}

private fun publicationIssueUiStateSaver(baseArticles: PublicationArticleList): Saver<PublicationIssueUiState, Bundle> =
    Saver(
        save = { it.saveToBundle() },
        restore = { bundle -> PublicationIssueUiState(baseArticles).apply { restoreFromBundle(bundle, baseArticles) } },
    )

private fun chapterKeys(articles: PublicationArticleList): ParchmentKeySet {
    val chapters = groupPublicationChapters(articles).items
    return ParchmentKeySet.from(LongArray(chapters.size) { chapters[it].key })
}

@Composable
internal fun PublicationIssueScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
) {
    val initialArticles = remember { buildPublicationIssue() }
    val initialChapterKeys = remember(initialArticles) { chapterKeys(initialArticles) }
    val uiState =
        rememberSaveable(initialArticles, saver = publicationIssueUiStateSaver(initialArticles)) {
            PublicationIssueUiState(initialArticles)
        }
    val nativeStates = NativePublicationStates(rememberParchmentState(), rememberParchmentState())
    val viewControllers =
        ViewPublicationControllers(rememberParchmentListController(), rememberParchmentListController())
    val foundationStates = FoundationPublicationStates(rememberLazyListState(), rememberLazyListState())
    val accordionState = rememberParchmentAccordionState(initialExpandedKeys = initialChapterKeys)
    val holders =
        remember(nativeStates, viewControllers, foundationStates, accordionState) {
            PublicationScrollHolders(nativeStates, viewControllers, foundationStates, accordionState)
        }
    val scope = rememberCoroutineScope()
    val activeViewController = holders.view.active(uiState.millionMode)

    LaunchedEffect(chrome.engine, uiState.millionMode, uiState.pendingViewJump, activeViewController.isAttached) {
        val pending = uiState.pendingViewJump
        when {
            pending == null -> Unit
            chrome.engine != ShowcaseEngine.PARCHMENT_VIEW -> uiState.pendingViewJump = null
            pending.millionMode == uiState.millionMode && activeViewController.isAttached -> {
                activeViewController.scrollToPosition(pending.targetIndex)
                uiState.pendingViewJump = null
            }
        }
    }

    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "g3:status",
        statusProvider = { PublicationOps.formatStatus(chrome.engine, uiState, holders) },
        controlsContent = {
            PublicationControlsSection(millionMode = uiState.millionMode) { action ->
                PublicationOps.applyAction(uiState, chrome.engine, holders, scope, action)
            }
        },
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .showcasePreviewKeyDownHandler { key ->
                        PublicationTvKeyOps.handleShortcutKey(key, uiState, chrome.engine, holders, scope)
                    },
        ) {
            PublicationBody(chrome.engine, chrome.loadState, uiState, holders) {
                uiState.articles = initialArticles
                uiState.millionMode = false
                uiState.pendingViewJump = null
                holders.accordionState.expandAll(initialChapterKeys)
                callbacks.onSelectLoadState(FeedLoadState.READY)
            }
        }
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
            CoastalErrorState(message = "Issue manifest failed validation.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || (!uiState.millionMode && uiState.articles.isEmpty()) -> {
            CoastalEmptyState(message = "No articles remain in this issue.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            NativePublicationStage(uiState, holders)
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            ViewPublicationStage(uiState.millionMode, uiState.articles, holders.view)
        }
        else -> {
            FoundationPublicationStage(uiState, holders.foundation)
        }
    }
}

@Composable
private fun NativePublicationStage(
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
        val jumpFocusRequester = remember { FocusRequester() }
        var jumpFocusAttached by remember { mutableStateOf(false) }
        PublicationTvKeyOps.ArchiveFocusRestoreEffect(
            uiState = uiState,
            requester = jumpFocusRequester,
            isAttached = { jumpFocusAttached },
        )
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
                val rowMod =
                    with(PublicationTvKeyOps) {
                        Modifier.archiveRowFocusModifier(
                            index = index,
                            targetIndex = uiState.pendingArchiveFocusIndex,
                            generation = uiState.archiveFocusGeneration,
                            requester = jumpFocusRequester,
                            onAttachChanged = { jumpFocusAttached = it },
                        )
                    }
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
            buildPublicationSections(articles, PinnedIdSet(expandedKeys), leadingItemCount = HERO_SPACER_COUNT)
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

    PublicationOps.ArticlePrefetchEffect(
        listState = nativeState,
        chapters = chapters,
        expandedKeys = PinnedIdSet(expandedKeys),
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
            PublicationOps.AccordionList(nativeState, chapters, accordionState, bannerHeightDp)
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
private fun ViewPublicationStage(
    millionMode: Boolean,
    articles: PublicationArticleList,
    controllers: ViewPublicationControllers,
) {
    val density = LocalDensity.current
    val artworkCache = LocalCoastalArtworkCache.current
    val scaledRowDp = (MILLION_ROW_DP * density.fontScale.coerceIn(1f, MILLION_ROW_MAX_FONT_SCALE)).toInt().dp
    val rowPx = with(density) { scaledRowDp.roundToPx().coerceAtLeast(1) }
    if (millionMode) {
        val adapter = remember(rowPx) { ShowcaseMillionAdapter(rowPx) }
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
                                tint = COASTAL_SURFACE_HEX,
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
private fun FoundationPublicationStage(
    uiState: PublicationIssueUiState,
    states: FoundationPublicationStates,
) {
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)

    if (uiState.millionMode) {
        val scaledRowDp = (MILLION_ROW_DP * density.fontScale.coerceIn(1f, MILLION_ROW_MAX_FONT_SCALE)).toInt().dp
        val jumpFocusRequester = remember { FocusRequester() }
        var jumpFocusAttached by remember { mutableStateOf(false) }
        PublicationTvKeyOps.ArchiveFocusRestoreEffect(
            uiState = uiState,
            requester = jumpFocusRequester,
            isAttached = { jumpFocusAttached },
        )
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
                val rowMod =
                    with(PublicationTvKeyOps) {
                        Modifier.archiveRowFocusModifier(
                            index = index,
                            targetIndex = uiState.pendingArchiveFocusIndex,
                            generation = uiState.archiveFocusGeneration,
                            requester = jumpFocusRequester,
                            onAttachChanged = { jumpFocusAttached = it },
                        )
                    }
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
private object PublicationTvKeyOps {
    @Composable
    fun Modifier.archiveRowFocusModifier(
        index: Int,
        targetIndex: Int,
        generation: Int,
        requester: FocusRequester,
        onAttachChanged: (Boolean) -> Unit,
    ): Modifier {
        if (index != targetIndex) return this
        DisposableEffect(index, generation) {
            onAttachChanged(true)
            onDispose { onAttachChanged(false) }
        }
        return this.focusRequester(requester)
    }

    @Composable
    fun ArchiveFocusRestoreEffect(
        uiState: PublicationIssueUiState,
        requester: FocusRequester,
        isAttached: () -> Boolean,
    ) {
        LaunchedEffect(uiState.archiveFocusGeneration, uiState.pendingArchiveFocusIndex, uiState.millionMode) {
            if (!uiState.millionMode || uiState.pendingArchiveFocusIndex < 0) return@LaunchedEffect
            repeat(PUBLICATION_FOCUS_RETRY_FRAMES) {
                withFrameNanos { }
                if (isAttached() && requester.requestFocus()) {
                    uiState.pendingArchiveFocusIndex = -1
                    return@LaunchedEffect
                }
            }
        }
    }

    fun handleShortcutKey(
        key: Key,
        uiState: PublicationIssueUiState,
        engine: ShowcaseEngine,
        holders: PublicationScrollHolders,
        scope: CoroutineScope,
    ): Boolean {
        val direction =
            when {
                ShowcaseTvKeys.isNextModeKey(key) -> 1
                ShowcaseTvKeys.isPrevModeKey(key) -> -1
                else -> 0
            }
        return when {
            direction == 0 -> false
            uiState.millionMode -> jumpMillionStep(direction, uiState, engine, holders, scope)
            else -> jumpIssueChapter(direction, uiState, engine, holders, scope)
        }
    }

    private fun jumpMillionStep(
        direction: Int,
        uiState: PublicationIssueUiState,
        engine: ShowcaseEngine,
        holders: PublicationScrollHolders,
        scope: CoroutineScope,
    ): Boolean {
        val (firstVisible, _) = PublicationOps.resolveVisibleWindow(engine, millionMode = true, holders)
        val target =
            if (direction > 0) {
                if (firstVisible < SHOWCASE_MILLION_TARGET) {
                    SHOWCASE_MILLION_TARGET
                } else {
                    (firstVisible + MILLION_STEP_ROWS).coerceAtMost(SHOWCASE_MILLION_ROWS - 1)
                }
            } else {
                (firstVisible - MILLION_STEP_ROWS).coerceAtLeast(0)
            }
        uiState.lastJump = "jump:$target"
        uiState.requestArchiveFocus(target)
        val request = PublicationJumpRequest(target, millionMode = true, deferFrame = false)
        PublicationOps.dispatchJump(engine, request, uiState, holders, scope)
        return true
    }

    private fun jumpIssueChapter(
        direction: Int,
        uiState: PublicationIssueUiState,
        engine: ShowcaseEngine,
        holders: PublicationScrollHolders,
        scope: CoroutineScope,
    ): Boolean {
        val sections =
            buildPublicationSections(
                articles = uiState.articles,
                expandedKeys = PinnedIdSet(holders.accordionState.expandedKeys),
                leadingItemCount = HERO_SPACER_COUNT,
            )
        if (sections.size == 0) return false
        val (firstVisible, _) = PublicationOps.resolveVisibleWindow(engine, millionMode = false, holders)
        val currentIdx = sections.indexForPosition(firstVisible).coerceIn(0, sections.size - 1)
        val nextIdx = (currentIdx + direction).mod(sections.size)
        val targetPos = sections[nextIdx].firstPosition.coerceAtLeast(0)
        uiState.lastJump = "chapter:$nextIdx"
        val request = PublicationJumpRequest(targetPos, millionMode = false, deferFrame = false)
        PublicationOps.dispatchJump(engine, request, uiState, holders, scope)
        return true
    }
}

@Immutable
private object PublicationOps {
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
        chapters: PublicationChapterList,
        expandedKeys: PinnedIdSet,
    ) {
        val artworkCache = LocalCoastalArtworkCache.current
        val density = LocalDensity.current

        LaunchedEffect(listState, chapters, expandedKeys, artworkCache, density) {
            val thumbPx = with(density) { PUBLICATION_THUMB_DP.dp.roundToPx() }
            val slotArticles = buildSlotArticleTable(chapters, expandedKeys)
            val observer =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    if (artworkCache != null) {
                        prewarmEnteredArticles(artworkCache, slotArticles, entered, thumbPx)
                    }
                }
            listState.prefetchConfig = ParchmentPrefetchConfig(PUBLICATION_PREFETCH_LOOKAHEAD, observer)
        }
    }

    fun formatStatus(
        engine: ShowcaseEngine,
        uiState: PublicationIssueUiState,
        holders: PublicationScrollHolders,
    ): String {
        val modeLabel = if (uiState.millionMode) "1M" else "issue"
        val rowTotal = if (uiState.millionMode) SHOWCASE_MILLION_ROWS else uiState.articles.size
        val (firstVisible, visibleCount) = resolveVisibleWindow(engine, uiState.millionMode, holders)
        return "g3:${engine.code} mode=$modeLabel rows=$rowTotal " +
            "first=$firstVisible vis=$visibleCount jump=${uiState.lastJump} " +
            "exp=${holders.accordionState.expandedKeys.size}"
    }

    fun applyAction(
        uiState: PublicationIssueUiState,
        engine: ShowcaseEngine,
        holders: PublicationScrollHolders,
        scope: CoroutineScope,
        action: PublicationToolbarAction,
    ) {
        when (action) {
            PublicationToolbarAction.ADD_PREFACE -> addPreface(uiState, holders)
            PublicationToolbarAction.REMOVE_CH2 -> {
                uiState.articles =
                    PublicationArticleList(uiState.articles.items.filterNot { it.chapter == REMOVABLE_CHAPTER })
                holders.accordionState.collapse(chapterKeyFor(REMOVABLE_CHAPTER))
                uiState.lastJump = "drop_ch2"
            }
            PublicationToolbarAction.JUMP_FEATURE -> uiState.jumpToFeature(engine, holders, scope)
            PublicationToolbarAction.JUMP_MISSING -> {
                val found = uiState.articles.items.any { it.id == MISSING_ARTICLE_ID }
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
                dispatchJump(engine, request, uiState, holders, scope)
            }
        }
    }

    fun dispatchJump(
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

    fun buildPrefaceArticle(): PublicationArticle =
        PublicationArticle(
            id = PREFACE_ID,
            chapter = PREFACE_CHAPTER,
            subChapter = "0.1 Note",
            title = "Preface",
            summary = "Opening field note from Signal Point archive.",
            artworkRes = R.drawable.atlas_light,
            framing = CoastFraming.Top,
        )

    private fun addPreface(
        uiState: PublicationIssueUiState,
        holders: PublicationScrollHolders,
    ) {
        if (uiState.articles.items.none { it.id == PREFACE_ID }) {
            uiState.articles = PublicationArticleList(listOf(buildPrefaceArticle()) + uiState.articles.items)
            holders.accordionState.expand(chapterKeyFor(PREFACE_CHAPTER))
            uiState.lastJump = "preface"
        }
    }

    fun resolveVisibleWindow(
        engine: ShowcaseEngine,
        millionMode: Boolean,
        holders: PublicationScrollHolders,
    ): Pair<Int, Int> =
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

    private fun buildSlotArticleTable(
        chapters: PublicationChapterList,
        expandedKeys: PinnedIdSet,
    ): List<PublicationArticle?> =
        buildList {
            repeat(HERO_SPACER_COUNT) { add(null) }
            for (chapter in chapters.items) {
                add(null)
                if (chapter.key !in expandedKeys) continue
                var lastSub = ""
                for (article in chapter.articles.items) {
                    if (article.subChapter != lastSub) {
                        lastSub = article.subChapter
                        add(null)
                    }
                    add(article)
                }
            }
        }

    private fun prewarmEnteredArticles(
        cache: CoastalArtworkCache,
        slotArticles: List<PublicationArticle?>,
        entered: IntArray,
        thumbPx: Int,
    ) {
        for (rawIndex in entered) {
            val article = slotArticles.getOrNull(rawIndex) ?: continue
            cache.prewarm(article.artworkRes, article.framing, thumbPx, thumbPx)
        }
    }
}
