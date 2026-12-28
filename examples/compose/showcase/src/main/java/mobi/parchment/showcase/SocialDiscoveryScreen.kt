// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentItemGestures
import mobi.parchment.compose.lazy.rememberParchmentItemGestureState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ShelfStateStore
import kotlin.math.abs

private const val FOURTH_SHELF_ID: Long = 104L
private const val CARD_ID_STRIDE: Long = 100L
private const val VIEW_CARD_WIDTH_DP: Int = SHOWCASE_CARD_WIDTH_DP
private const val VIEW_CARD_INSET_H_DP: Int = 4
private const val ROW_HEIGHT_COMPACT_DP: Int = 72
private const val SOCIAL_CARD_MAX_LINES: Int = 2
private const val NEW_POSTS_PILL_CORNER_DP: Int = 20
private const val NEW_POSTS_PILL_PAD_H_DP: Int = 14
private const val NEW_POSTS_PILL_PAD_V_DP: Int = 8

private enum class SocialToolbarAction {
    MOVE_FOURTH_TOP,
    DELETE_FIRST,
    REACT,
    TOGGLE_EDIT,
    PREPEND_50,
    RESET,
}

@Stable
private class SocialFeedUiState(
    initialShelves: List<SocialShelfSection>,
) {
    var shelves: List<SocialShelfSection> by mutableStateOf(initialShelves)
    var editedDraft: Boolean by mutableStateOf(false)
    var prependBatch: Int by mutableIntStateOf(0)
    var pendingNewCount: Int by mutableIntStateOf(0)
    var expectedAnchorKey: Long by mutableLongStateOf(-1L)
    var expectedAnchorY: Int by mutableIntStateOf(0)
    var anchoredKey: Long by mutableLongStateOf(-1L)
    var resetEpoch: Int by mutableIntStateOf(0)
    val nativeShelfStates: MutableMap<Long, ParchmentState> = mutableMapOf()
    val foundationShelfStates: MutableMap<Long, LazyListState> = mutableMapOf()

    fun formatStatus(
        engine: ShowcaseEngine,
        nativeListState: ParchmentState,
    ): String {
        val head = shelves.firstOrNull()
        val editTag = if (editedDraft) "edited" else "draft"
        val visibleItems = nativeListState.layoutInfo.visibleItemsInfo
        val anchorY = visibleItems.firstOrNull { it.key == anchoredKey }?.offset?.y
        val driftPx =
            if (anchoredKey >= 0L && anchoredKey == expectedAnchorKey && anchorY != null) {
                abs(anchorY - expectedAnchorY)
            } else {
                0
            }
        return "g1:${engine.code} shelves=${shelves.size} top=${head?.id ?: 0L} " +
            "react=${head?.reactions ?: 0} note=$editTag new=$pendingNewCount drift=$driftPx"
    }

    fun prependBatch(
        engine: ShowcaseEngine,
        nativeListState: ParchmentState,
    ) {
        val visibleItems = nativeListState.layoutInfo.visibleItemsInfo
        val visibleFirst = visibleItems.firstOrNull()
        expectedAnchorKey = visibleFirst?.key ?: -1L
        expectedAnchorY = visibleFirst?.offset?.y ?: 0
        prependBatch++
        val prepended =
            buildPrependedSocialShelves(prependBatch).map { section ->
                if (section.rowHeightDp < ROW_HEIGHT_COMPACT_DP) {
                    section.copy(rowHeightDp = ROW_HEIGHT_COMPACT_DP)
                } else {
                    section
                }
            }
        shelves = prepended + shelves
        if (engine != ShowcaseEngine.PARCHMENT_NATIVE) {
            pendingNewCount += prepended.size
        }
    }

    fun reset(shelfStore: ShelfStateStore) {
        for (section in shelves) {
            shelfStore.forget(section.id)
        }
        nativeShelfStates.clear()
        foundationShelfStates.clear()
        val initialShelves = buildSocialShelves()
        for (section in initialShelves) {
            shelfStore.forget(section.id)
        }
        shelves = initialShelves
        editedDraft = false
        prependBatch = 0
        pendingNewCount = 0
        expectedAnchorKey = -1L
        anchoredKey = -1L
        resetEpoch++
    }
}

@Stable
private class SocialFeedHostStates(
    val nativeListState: ParchmentState,
    val viewListState: LazyListState,
    val foundationListState: LazyListState,
    val shelfStore: ShelfStateStore,
)

@Composable
internal fun SocialDiscoveryScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    val uiState = remember { SocialFeedUiState(buildSocialShelves()) }
    val nativeListState = rememberParchmentState()
    val viewListState = rememberLazyListState()
    val foundationListState = rememberLazyListState()
    val shelfStore = rememberShelfStateStore()
    val hosts =
        remember(nativeListState, viewListState, foundationListState, shelfStore) {
            SocialFeedHostStates(nativeListState, viewListState, foundationListState, shelfStore)
        }
    val scope = rememberCoroutineScope()
    val status = uiState.formatStatus(engine, nativeListState)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = status, tag = "g1:status")
        SocialToolbar { action ->
            applySocialAction(uiState, engine, hosts, action) {
                onLoadStateChange(FeedLoadState.READY)
                scope.launch {
                    nativeListState.scrollToItem(0)
                    viewListState.scrollToItem(0)
                    foundationListState.scrollToItem(0)
                }
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            SocialFeedBody(engine, loadState, uiState, hosts) { onLoadStateChange(FeedLoadState.READY) }
            if (uiState.pendingNewCount > 0) {
                NewPostsPill(
                    count = uiState.pendingNewCount,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = SHOWCASE_GAP_SM_DP.dp),
                ) {
                    uiState.pendingNewCount = 0
                    uiState.anchoredKey = -1L
                    scope.launch {
                        when (engine) {
                            ShowcaseEngine.PARCHMENT_NATIVE -> nativeListState.animateScrollToItem(0)
                            ShowcaseEngine.PARCHMENT_VIEW -> viewListState.animateScrollToItem(0)
                            ShowcaseEngine.FOUNDATION -> foundationListState.animateScrollToItem(0)
                        }
                    }
                }
            }
        }
    }
}

private fun applySocialAction(
    uiState: SocialFeedUiState,
    engine: ShowcaseEngine,
    hosts: SocialFeedHostStates,
    action: SocialToolbarAction,
    onRestoreReady: () -> Unit,
) {
    when (action) {
        SocialToolbarAction.MOVE_FOURTH_TOP -> {
            uiState.shelves = moveShelfToTop(uiState.shelves, FOURTH_SHELF_ID)
        }
        SocialToolbarAction.DELETE_FIRST -> {
            uiState.shelves.firstOrNull()?.let { removed ->
                hosts.shelfStore.forget(removed.id)
                uiState.nativeShelfStates -= removed.id
                uiState.foundationShelfStates -= removed.id
                uiState.shelves = uiState.shelves.drop(1)
            }
        }
        SocialToolbarAction.REACT -> uiState.shelves = incrementTopReactions(uiState.shelves)
        SocialToolbarAction.TOGGLE_EDIT -> uiState.editedDraft = !uiState.editedDraft
        SocialToolbarAction.PREPEND_50 -> uiState.prependBatch(engine, hosts.nativeListState)
        SocialToolbarAction.RESET -> {
            uiState.reset(hosts.shelfStore)
            onRestoreReady()
        }
    }
}

@Composable
private fun SocialToolbar(onAction: (SocialToolbarAction) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        ShowcaseChip("Move S4 Top", tag = "g1:move_s4") { onAction(SocialToolbarAction.MOVE_FOURTH_TOP) }
        ShowcaseChip("Delete First", tag = "g1:delete_first") { onAction(SocialToolbarAction.DELETE_FIRST) }
        ShowcaseChip("React +1", tag = "g1:react") { onAction(SocialToolbarAction.REACT) }
        ShowcaseChip("Toggle Edit", tag = "g1:edit") { onAction(SocialToolbarAction.TOGGLE_EDIT) }
        ShowcaseChip("Prepend 50", tag = "g1:prepend_50") { onAction(SocialToolbarAction.PREPEND_50) }
        ShowcaseChip("Reset", tag = "g1:reset") { onAction(SocialToolbarAction.RESET) }
    }
}

@Composable
private fun NewPostsPill(
    count: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(NEW_POSTS_PILL_CORNER_DP.dp)
    Box(
        modifier =
            modifier
                .clip(shape)
                .background(Color(COLOR_ACCENT))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_SURFACE), shape)
                .semantics { testTag = "g1:jump_new" }
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = NEW_POSTS_PILL_PAD_H_DP.dp, vertical = NEW_POSTS_PILL_PAD_V_DP.dp),
    ) {
        BasicText(
            text = "↑ $count new",
            style = ShowcaseTitleStyle.copy(color = Color(COLOR_SURFACE)),
        )
    }
}

@Composable
private fun SocialFeedBody(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    uiState: SocialFeedUiState,
    hosts: SocialFeedHostStates,
    onRestore: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR -> {
            ShowcaseErrorPanel(message = "Offline sync paused for social feed.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || uiState.shelves.isEmpty() -> {
            ShowcaseEmptyPanel(message = "All social shelves removed.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            NativeSocialFeed(uiState, hosts.nativeListState) { event ->
                uiState.pendingNewCount += event.prependedCount
                uiState.anchoredKey = event.anchorKey
            }
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            ViewHostSocialFeed(uiState, hosts.viewListState, hosts.shelfStore)
        }
        else -> {
            FoundationSocialFeed(uiState, hosts.foundationListState)
        }
    }
}

@Composable
private fun NativeSocialFeed(
    uiState: SocialFeedUiState,
    listState: ParchmentState,
    onPrepend: (ParchmentPrependEvent) -> Unit,
) {
    val shelves = uiState.shelves
    val gestureState = rememberParchmentItemGestureState(listState)
    val gestureConfig = remember { ParchmentItemGestureConfig(dragEnabled = true) }
    val gestureCallbacks =
        remember(uiState) {
            ParchmentItemGestureCallbacks(
                onMove = { from, to -> uiState.shelves = reorderShelves(uiState.shelves, from, to) },
            )
        }
    LazyParchmentList(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        spacing = SHOWCASE_GAP_SM_DP.dp,
        prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
        onPrepend = onPrepend,
    ) {
        items(count = shelves.size, key = { shelves[it].id }) { index ->
            val section = shelves[index]
            val shelfState =
                remember(section.id, uiState.resetEpoch) {
                    uiState.nativeShelfStates.getOrPut(section.id) { ParchmentState() }
                }
            SocialSectionShell(
                section = section,
                editedDraft = uiState.editedDraft && index == 0,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .parchmentItemGestures(
                            key = section.id,
                            index = index,
                            gestureState = gestureState,
                            config = gestureConfig,
                            callbacks = gestureCallbacks,
                        ),
            ) {
                LazyParchmentShelf(
                    modifier = Modifier.fillMaxWidth().height(section.rowHeightDp.dp),
                    state = shelfState,
                    spacing = SHOWCASE_GAP_SM_DP.dp,
                ) {
                    items(count = section.cards.size, key = { section.id * CARD_ID_STRIDE + it }) { cardIndex ->
                        SocialCardTile(section.cards[cardIndex], tintForIndex(cardIndex), section.rowHeightDp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewHostSocialFeed(
    uiState: SocialFeedUiState,
    listState: LazyListState,
    shelfStore: ShelfStateStore,
) {
    val shelves = uiState.shelves
    val density = LocalDensity.current
    val cardWidthPx = with(density) { VIEW_CARD_WIDTH_DP.dp.roundToPx() }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        items(items = shelves, key = { it.id }) { section ->
            val heightDp = section.rowHeightDp.coerceAtLeast(1)
            val cardHeightPx = with(density) { heightDp.dp.roundToPx() }
            val adapter =
                remember(section.id, section.cards, cardWidthPx, cardHeightPx, uiState.resetEpoch) {
                    val specs =
                        section.cards.mapIndexed { idx, label ->
                            ViewRowSpec(section.id * CARD_ID_STRIDE + idx, label, 1f, tintForIndex(idx))
                        }
                    ShowcaseViewAdapter(
                        rows = specs,
                        fixedWidthPx = cardWidthPx,
                        fixedHeightPx = cardHeightPx,
                        horizontalInsetDp = VIEW_CARD_INSET_H_DP,
                        verticalInsetDp = 0,
                    )
                }
            SocialSectionShell(
                section = section,
                editedDraft = uiState.editedDraft && shelves.firstOrNull()?.id == section.id,
                modifier = Modifier.fillMaxWidth(),
            ) {
                ParchmentShelf(
                    shelfId = section.id,
                    adapter = adapter,
                    state = shelfStore,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(section.rowHeightDp.dp),
                )
            }
        }
    }
}

@Composable
private fun FoundationSocialFeed(
    uiState: SocialFeedUiState,
    listState: LazyListState,
) {
    val shelves = uiState.shelves
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        items(items = shelves, key = { it.id }) { section ->
            val rowState =
                remember(section.id, uiState.resetEpoch) {
                    uiState.foundationShelfStates.getOrPut(section.id) { LazyListState() }
                }
            SocialSectionShell(
                section = section,
                editedDraft = uiState.editedDraft && shelves.firstOrNull()?.id == section.id,
                modifier = Modifier.fillMaxWidth(),
            ) {
                LazyRow(
                    state = rowState,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(section.rowHeightDp.dp),
                    horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
                ) {
                    items(count = section.cards.size, key = { section.id * CARD_ID_STRIDE + it }) { cardIndex ->
                        SocialCardTile(
                            title = section.cards[cardIndex],
                            tint = tintForIndex(cardIndex),
                            heightDp = section.rowHeightDp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialSectionShell(
    section: SocialShelfSection,
    editedDraft: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    val noteSuffix = if (editedDraft) " • Note edited" else ""
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(Color(COLOR_SURFACE))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_BORDER), shape)
                .padding(SHOWCASE_GAP_SM_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        BasicText(
            text = "${section.title} (id=${section.id}, reactions=${section.reactions})$noteSuffix",
            style = ShowcaseTitleStyle,
        )
        content()
    }
}

@Composable
private fun SocialCardTile(
    title: String,
    tint: Long,
    heightDp: Int,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Box(
        modifier =
            Modifier
                .width(SHOWCASE_CARD_WIDTH_DP.dp)
                .height(heightDp.dp)
                .clip(shape)
                .background(Color(tint))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_BORDER), shape)
                .padding(SHOWCASE_GAP_SM_DP.dp),
    ) {
        BasicText(
            text = title,
            style = ShowcaseBodyStyle,
            maxLines = SOCIAL_CARD_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
