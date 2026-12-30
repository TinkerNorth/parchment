// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.publication

import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.rememberParchmentAccordionState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.showcase.data.PublicationArticleList
import mobi.parchment.showcase.data.buildPublicationIssue
import mobi.parchment.showcase.data.chapterKeyFor
import mobi.parchment.showcase.data.groupPublicationChapters
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.stages.PublicationEntry
import mobi.parchment.showcase.domain.stages.PublicationIndex
import mobi.parchment.showcase.ui.kit.CoastalEmptyState
import mobi.parchment.showcase.ui.kit.CoastalErrorState
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeCallbacks
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeState
import mobi.parchment.showcase.ui.kit.ShowcaseStageScaffold
import mobi.parchment.showcase.ui.kit.showcasePreviewKeyDownHandler

internal const val PREFACE_ID: Long = 3000L
internal const val PREFACE_CHAPTER: String = "Ch0 Intro"
internal const val REMOVABLE_CHAPTER: String = "Ch2 Motion"
internal const val FEATURE_ARTICLE_ID: Long = 3006L
internal const val MISSING_ARTICLE_ID: Long = 999_999L
internal const val HERO_SPACER_KEY: Long = 2999L
internal const val ISSUE_VIEW_ID: Long = 330L
internal const val MILLION_VIEW_ID: Long = 331L
internal const val MILLION_KEY_BASE: Long = 40_000_000L
internal const val MILLION_ROW_DP: Int = 64
internal const val MILLION_ROW_MAX_FONT_SCALE: Float = 2f
internal const val MILLION_STEP_ROWS: Int = 50_000
internal const val SECTION_KEY_BASE = 800L
internal const val SCRUBBER_WIDTH_DP: Int = 28
internal const val PUBLICATION_PREFETCH_LOOKAHEAD: Int = 4
internal const val HERO_SPACER_CONTENT_TYPE: String = "pub_hero_spacer"
internal const val MILLION_CONTENT_TYPE: String = "pub_million_row"
internal const val FOUNDATION_ARTICLE_CONTENT_TYPE: String = "pub_foundation_article"
internal const val KEY_PUB_HAS_PREFACE: String = "pub_has_preface"
internal const val KEY_PUB_REMOVED_CH2: String = "pub_removed_ch2"
internal const val KEY_PUB_MILLION_MODE: String = "pub_million_mode"
internal const val KEY_PUB_LAST_JUMP: String = "pub_last_jump"

@Stable
internal data class NativePublicationStates(
    val issue: ParchmentState,
    val million: ParchmentState,
) {
    fun active(millionMode: Boolean): ParchmentState = if (millionMode) million else issue
}

@Stable
internal data class ViewPublicationControllers(
    val issue: ParchmentListController,
    val million: ParchmentListController,
) {
    fun active(millionMode: Boolean): ParchmentListController = if (millionMode) million else issue
}

@Stable
internal data class FoundationPublicationStates(
    val issue: LazyListState,
    val million: LazyListState,
) {
    fun active(millionMode: Boolean): LazyListState = if (millionMode) million else issue
}

@Stable
internal data class PublicationScrollHolders(
    val native: NativePublicationStates,
    val view: ViewPublicationControllers,
    val foundation: FoundationPublicationStates,
    val accordionState: ParchmentAccordionState,
) {
    fun index(
        engine: ShowcaseEngine,
        articles: PublicationArticleList,
    ): PublicationIndex {
        val accordion = if (engine == ShowcaseEngine.PARCHMENT_NATIVE) accordionState else null
        return publicationIndex(articles, accordion)
    }

    suspend fun jump(
        engine: ShowcaseEngine,
        request: PublicationJumpRequest,
        target: Int,
    ) {
        when (engine) {
            ShowcaseEngine.PARCHMENT_VIEW -> {
                val controller = view.active(request.millionMode)
                controller.scrollToPosition(target)
                if (request.requestFocus) controller.focusPosition(target)
            }
            ShowcaseEngine.FOUNDATION -> foundation.active(request.millionMode).scrollToItem(target)
            ShowcaseEngine.PARCHMENT_NATIVE -> native.active(request.millionMode).scrollToItem(target)
        }
    }
}

internal fun publicationIndex(
    articles: PublicationArticleList,
    accordion: ParchmentAccordionState?,
): PublicationIndex {
    val entries = articles.items.map { PublicationEntry(it.id, it.chapter, it.subChapter) }
    if (accordion == null) return PublicationIndex.flat(entries)
    val expanded = entries.map { it.chapter }.filter { accordion.isExpanded(chapterKeyFor(it)) }.toSet()
    return PublicationIndex.accordion(entries, expanded)
}

@Stable
internal class PublicationIssueUiState(
    initialArticles: PublicationArticleList,
) {
    var articles: PublicationArticleList by mutableStateOf(initialArticles)
    var millionMode: Boolean by mutableStateOf(false)
    var lastJump: String by mutableStateOf("idle")
    var pendingJump: PublicationJumpRequest? by mutableStateOf(null)
        private set
    var pendingArchiveFocusIndex: Int by mutableIntStateOf(-1)

    fun queueJump(request: PublicationJumpRequest?) {
        pendingArchiveFocusIndex = -1
        pendingJump = request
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

    fun jumpToFeature(accordion: ParchmentAccordionState) {
        val article = articles.items.firstOrNull { it.id == FEATURE_ARTICLE_ID }
        if (article == null) {
            queueJump(null)
            lastJump = "fallback:$FEATURE_ARTICLE_ID"
            return
        }
        val chapterKey = chapterKeyFor(article.chapter)
        val needsExpand = !accordion.isExpanded(chapterKey)
        if (needsExpand) accordion.expand(chapterKey)
        queueJump(PublicationJumpRequest.Article(article.id, deferFrame = needsExpand || millionMode))
        millionMode = false
        lastJump = "hit:$FEATURE_ARTICLE_ID"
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
    PublicationJumpEffect(chrome, holders, uiState)

    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "g3:status",
        statusProvider = { PublicationOps.formatStatus(chrome.engine, uiState, holders) },
        controlsContent = {
            PublicationControlsSection(millionMode = uiState.millionMode) { action ->
                PublicationOps.applyAction(uiState, holders, action)
            }
        },
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .showcasePreviewKeyDownHandler { key ->
                        PublicationTvKeyOps.handleShortcutKey(key, uiState, chrome.engine, holders)
                    },
        ) {
            PublicationBody(chrome.engine, chrome.loadState, uiState, holders) {
                uiState.articles = initialArticles
                uiState.millionMode = false
                uiState.queueJump(null)
                holders.accordionState.expandAll(initialChapterKeys)
                callbacks.onSelectLoadState(FeedLoadState.READY)
            }
        }
    }
}

@Composable
private fun PublicationJumpEffect(
    chrome: ShowcaseStageChromeState,
    holders: PublicationScrollHolders,
    uiState: PublicationIssueUiState,
) {
    val request = uiState.pendingJump ?: return
    val target = request.resolve(chrome.engine, uiState.articles, holders)
    val engine = chrome.engine
    val attached = engine != ShowcaseEngine.PARCHMENT_VIEW || holders.view.active(request.millionMode).isAttached
    LaunchedEffect(request, target, engine, chrome.loadState, attached) {
        if (target == null || request.millionMode != uiState.millionMode) {
            uiState.queueJump(null)
            return@LaunchedEffect
        }
        if (!attached || chrome.loadState != FeedLoadState.READY) return@LaunchedEffect
        if (request.deferFrame && engine == ShowcaseEngine.PARCHMENT_NATIVE) withFrameNanos { }
        if (request !== uiState.pendingJump) return@LaunchedEffect
        holders.jump(engine, request, target)
        if (request === uiState.pendingJump) {
            uiState.queueJump(null)
            if (request.requestFocus && engine != ShowcaseEngine.PARCHMENT_VIEW) {
                uiState.pendingArchiveFocusIndex = target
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
