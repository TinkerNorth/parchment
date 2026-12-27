// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberShelfStateStore

private const val PREFACE_ID: Long = 3000L
private const val FEATURE_ARTICLE_ID: Long = 3006L
private const val MISSING_ARTICLE_ID: Long = 999_999L
private const val ISSUE_VIEW_ID: Long = 330L
private const val MILLION_VIEW_ID: Long = 331L
private const val HEADER_KEY_BASE: Long = 35_000L
private const val SUBHEADER_KEY_BASE: Long = 36_000L
private const val MILLION_KEY_BASE: Long = 40_000_000L
private const val MILLION_ROW_DP: Int = 52
private const val SCRUBBER_WIDTH_DP: Int = 24
private const val ARTICLE_HEIGHT_DP: Int = 64

@Composable
internal fun PublicationIssueScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    var articles by remember { mutableStateOf(buildPublicationIssue()) }
    var millionMode by remember { mutableStateOf(false) }
    var lastJump by remember { mutableStateOf("idle") }
    val nativeState = rememberParchmentState()
    val millionState = rememberParchmentState()
    val foundationState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val activeState = if (millionMode) millionState else nativeState
    val rowTotal = if (millionMode) SHOWCASE_MILLION_ROWS else articles.size

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        PublicationStatusBar(engine, millionMode, rowTotal, activeState, lastJump)
        PublicationToolbar(
            millionMode = millionMode,
            onAddPreface = {
                if (articles.none { it.id == PREFACE_ID }) {
                    val preface = PublicationArticle(PREFACE_ID, "Ch0 Intro", "0.1 Note", "Preface")
                    articles = listOf(preface) + articles
                    lastJump = "preface"
                }
            },
            onRemoveCh2 = {
                articles = articles.filterNot { it.chapter == "Ch2 Motion" }
                lastJump = "drop_ch2"
            },
            onJumpFeature = {
                val target = publicationListIndexForArticle(engine, articles, FEATURE_ARTICLE_ID)
                lastJump = if (target >= 0) "hit:$FEATURE_ARTICLE_ID" else "fallback:$FEATURE_ARTICLE_ID"
                if (target >= 0) scope.launch { jumpList(engine, target, nativeState, foundationState) }
            },
            onJumpMissing = {
                val found = articles.any { it.id == MISSING_ARTICLE_ID }
                lastJump = if (found) "hit:$MISSING_ARTICLE_ID" else "fallback:$MISSING_ARTICLE_ID"
            },
            onToggleMillion = {
                millionMode = !millionMode
                lastJump = if (millionMode) "million_ready" else "issue_ready"
            },
            onJumpMillion = {
                millionMode = true
                lastJump = "jump:$SHOWCASE_MILLION_TARGET"
                scope.launch { jumpList(engine, SHOWCASE_MILLION_TARGET, millionState, foundationState) }
            },
        )
        PublicationBody(engine, loadState, millionMode, articles, nativeState, millionState, foundationState) {
            articles = buildPublicationIssue()
            millionMode = false
            onLoadStateChange(FeedLoadState.READY)
        }
    }
}

@Composable
private fun PublicationStatusBar(
    engine: ShowcaseEngine,
    millionMode: Boolean,
    rowTotal: Int,
    activeState: ParchmentState,
    lastJump: String,
) {
    val modeLabel = if (millionMode) "1M" else "issue"
    val status =
        "g3:${engine.code} mode=$modeLabel rows=$rowTotal " +
            "first=${activeState.firstVisibleItemIndex} vis=${activeState.layoutInfo.visibleItemsInfo.size} " +
            "jump=$lastJump"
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
    onAddPreface: () -> Unit,
    onRemoveCh2: () -> Unit,
    onJumpFeature: () -> Unit,
    onJumpMissing: () -> Unit,
    onToggleMillion: () -> Unit,
    onJumpMillion: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        ShowcaseChip("Add Preface", tag = "g3:preface", onClick = onAddPreface)
        ShowcaseChip("Remove Ch2", tag = "g3:remove_ch2", onClick = onRemoveCh2)
        ShowcaseChip("Jump Feature", tag = "g3:jump_feature", onClick = onJumpFeature)
        ShowcaseChip("Jump Missing", tag = "g3:jump_missing", onClick = onJumpMissing)
        ShowcaseChip("1M Mode", selected = millionMode, tag = "g3:million", onClick = onToggleMillion)
        ShowcaseChip("Jump 750K", tag = "g3:jump_750k", onClick = onJumpMillion)
    }
}

@Composable
private fun PublicationBody(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    millionMode: Boolean,
    articles: List<PublicationArticle>,
    nativeState: ParchmentState,
    millionState: ParchmentState,
    foundationState: LazyListState,
    onRestore: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR -> {
            ShowcaseErrorPanel(message = "Issue manifest failed validation.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || (!millionMode && articles.isEmpty()) -> {
            ShowcaseEmptyPanel(message = "No articles remain in this issue.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            NativePublicationStage(millionMode, articles, nativeState, millionState)
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            ViewPublicationStage(millionMode, articles)
        }
        else -> {
            FoundationPublicationStage(millionMode, articles, foundationState)
        }
    }
}

@Composable
private fun NativePublicationStage(
    millionMode: Boolean,
    articles: List<PublicationArticle>,
    nativeState: ParchmentState,
    millionState: ParchmentState,
) {
    val density = LocalDensity.current
    val rowHeightPx = with(density) { MILLION_ROW_DP.dp.roundToPx().coerceAtLeast(1) }
    val provider = remember(rowHeightPx) { MillionRowExtentProvider(rowHeightPx) }
    val millionSnapshot = remember { MillionArchiveSnapshot(SHOWCASE_MILLION_ROWS, MILLION_KEY_BASE) }
    val sections = remember(articles) { buildPublicationSections(articles) }

    if (millionMode) {
        LazyParchmentList(Modifier.fillMaxSize(), millionState, extentProvider = provider) {
            snapshot(millionSnapshot) { index ->
                PublicationRowCard("Archive Row #${index + 1}", "Exact O(log K) prefix", MILLION_ROW_DP)
            }
        }
    } else {
        Row(modifier = Modifier.fillMaxSize()) {
            LazyParchmentList(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                state = nativeState,
                spacing = SHOWCASE_GAP_XS_DP.dp,
            ) {
                var lastChapter = ""
                var lastSub = ""
                articles.forEachIndexed { idx, article ->
                    if (article.chapter != lastChapter) {
                        lastChapter = article.chapter
                        stickyHeader(key = HEADER_KEY_BASE + idx) { PublicationStickyBanner(article.chapter, true) }
                    }
                    if (article.subChapter != lastSub) {
                        lastSub = article.subChapter
                        nestedStickyHeader(key = SUBHEADER_KEY_BASE + idx) {
                            PublicationStickyBanner(article.subChapter, false)
                        }
                    }
                    item(key = article.id) {
                        val subtitle = "${article.chapter} • ${article.subChapter}"
                        PublicationRowCard(article.title, subtitle, ARTICLE_HEIGHT_DP)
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

@Composable
private fun PublicationStickyBanner(
    label: String,
    isParent: Boolean,
) {
    val bg = if (isParent) Color(COLOR_ACCENT) else Color(COLOR_ACCENT_SOFT)
    val ink = if (isParent) Color(COLOR_SURFACE) else Color(COLOR_INK)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(bg)
                .semantics { heading() }
                .padding(horizontal = SHOWCASE_GAP_SM_DP.dp, vertical = SHOWCASE_GAP_XS_DP.dp),
    ) {
        BasicText(text = label, style = ShowcaseTitleStyle.copy(color = ink))
    }
}

@Composable
private fun PublicationRowCard(
    title: String,
    subtitle: String,
    heightDp: Int,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(heightDp.dp)
                .clip(shape)
                .background(Color(COLOR_SURFACE))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_BORDER), shape)
                .padding(SHOWCASE_GAP_SM_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        BasicText(text = title, style = ShowcaseTitleStyle)
        BasicText(text = subtitle, style = ShowcaseMutedStyle)
    }
}
