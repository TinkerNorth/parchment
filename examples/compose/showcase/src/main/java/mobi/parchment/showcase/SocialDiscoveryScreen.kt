// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentItemGestures
import mobi.parchment.compose.lazy.rememberParchmentItemGestureState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ShelfStateStore

private const val FOURTH_SHELF_ID: Long = 104L
private const val CARD_ID_STRIDE: Long = 100L
private const val VIEW_CARD_WIDTH_DP: Int = 132
private const val VIEW_CARD_HEIGHT_DP: Int = 72
private const val ROW_HEIGHT_DP: Int = 78

@Composable
internal fun SocialDiscoveryScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    var shelves by remember { mutableStateOf(buildSocialShelves()) }
    var editedDraft by remember { mutableStateOf(false) }
    val shelfStore = rememberShelfStateStore()
    val nativeShelfStates = remember { mutableStateMapOf<Long, ParchmentState>() }
    val foundationShelfStates = remember { mutableStateMapOf<Long, LazyListState>() }

    val topId = shelves.firstOrNull()?.id ?: 0L
    val topReactions = shelves.firstOrNull()?.reactions ?: 0
    val editTag = if (editedDraft) "edited" else "draft"
    val status = "g1:${engine.code} shelves=${shelves.size} top=$topId react=$topReactions note=$editTag"

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        ShowcaseStatusBar(status = status, tag = "g1:status")
        SocialToolbar(
            onMoveFourthTop = { shelves = moveShelfToTop(shelves, FOURTH_SHELF_ID) },
            onDeleteFirst = {
                shelves.firstOrNull()?.let { removed ->
                    shelfStore.forget(removed.id)
                    nativeShelfStates -= removed.id
                    foundationShelfStates -= removed.id
                    shelves = shelves.drop(1)
                }
            },
            onReact = { shelves = incrementTopReactions(shelves) },
            onToggleEdit = { editedDraft = !editedDraft },
            onRestore = {
                shelves = buildSocialShelves()
                editedDraft = false
                onLoadStateChange(FeedLoadState.READY)
            },
        )
        SocialFeedBody(
            engine = engine,
            loadState = loadState,
            shelves = shelves,
            editedDraft = editedDraft,
            shelfStore = shelfStore,
            nativeShelfStates = nativeShelfStates,
            foundationShelfStates = foundationShelfStates,
            onReorder = { from, to -> shelves = reorderShelves(shelves, from, to) },
            onRestore = { onLoadStateChange(FeedLoadState.READY) },
        )
    }
}

@Composable
private fun SocialToolbar(
    onMoveFourthTop: () -> Unit,
    onDeleteFirst: () -> Unit,
    onReact: () -> Unit,
    onToggleEdit: () -> Unit,
    onRestore: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        ShowcaseChip(label = "Move S4 Top", tag = "g1:move_s4", onClick = onMoveFourthTop)
        ShowcaseChip(label = "Delete First", tag = "g1:delete_first", onClick = onDeleteFirst)
        ShowcaseChip(label = "React +1", tag = "g1:react", onClick = onReact)
        ShowcaseChip(label = "Toggle Edit", tag = "g1:edit", onClick = onToggleEdit)
        ShowcaseChip(label = "Reset", tag = "g1:reset", onClick = onRestore)
    }
}

@Composable
private fun SocialFeedBody(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    shelves: List<SocialShelfSection>,
    editedDraft: Boolean,
    shelfStore: ShelfStateStore,
    nativeShelfStates: MutableMap<Long, ParchmentState>,
    foundationShelfStates: MutableMap<Long, LazyListState>,
    onReorder: (Int, Int) -> Unit,
    onRestore: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR -> {
            ShowcaseErrorPanel(message = "Offline sync paused for social feed.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || shelves.isEmpty() -> {
            ShowcaseEmptyPanel(message = "All social shelves removed.", onRestore = onRestore)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            NativeSocialFeed(shelves, editedDraft, nativeShelfStates, onReorder)
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            ViewHostSocialFeed(shelves, editedDraft, shelfStore)
        }
        else -> {
            FoundationSocialFeed(shelves, editedDraft, foundationShelfStates)
        }
    }
}

@Composable
private fun NativeSocialFeed(
    shelves: List<SocialShelfSection>,
    editedDraft: Boolean,
    nativeShelfStates: MutableMap<Long, ParchmentState>,
    onReorder: (Int, Int) -> Unit,
) {
    val listState = rememberParchmentState()
    val gestureState = rememberParchmentItemGestureState(listState)
    val gestureConfig = remember { ParchmentItemGestureConfig(dragEnabled = true) }
    val gestureCallbacks =
        remember(onReorder) {
            ParchmentItemGestureCallbacks(onMove = { from, to -> onReorder(from, to) })
        }
    LazyParchmentList(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        spacing = SHOWCASE_GAP_SM_DP.dp,
    ) {
        items(count = shelves.size, key = { shelves[it].id }) { index ->
            val section = shelves[index]
            val shelfState = nativeShelfStates.getOrPut(section.id) { ParchmentState() }
            SocialSectionShell(
                section = section,
                editedDraft = editedDraft && index == 0,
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
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(ROW_HEIGHT_DP.dp),
                    state = shelfState,
                    spacing = SHOWCASE_GAP_SM_DP.dp,
                ) {
                    items(count = section.cards.size, key = { section.id * CARD_ID_STRIDE + it }) { cardIndex ->
                        SocialCardTile(title = section.cards[cardIndex], tint = tintForIndex(cardIndex))
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewHostSocialFeed(
    shelves: List<SocialShelfSection>,
    editedDraft: Boolean,
    shelfStore: ShelfStateStore,
) {
    val density = LocalDensity.current
    val cardWidthPx = with(density) { VIEW_CARD_WIDTH_DP.dp.roundToPx() }
    val cardHeightPx = with(density) { VIEW_CARD_HEIGHT_DP.dp.roundToPx() }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        items(items = shelves, key = { it.id }) { section ->
            val adapter =
                remember(section.id, section.cards, cardWidthPx, cardHeightPx) {
                    val specs =
                        section.cards.mapIndexed { idx, label ->
                            ViewRowSpec(section.id * CARD_ID_STRIDE + idx, label, 1f, tintForIndex(idx))
                        }
                    ShowcaseViewAdapter(specs, fixedWidthPx = cardWidthPx, fixedHeightPx = cardHeightPx)
                }
            SocialSectionShell(
                section = section,
                editedDraft = editedDraft && shelves.firstOrNull()?.id == section.id,
                modifier = Modifier.fillMaxWidth(),
            ) {
                ParchmentShelf(
                    shelfId = section.id,
                    adapter = adapter,
                    state = shelfStore,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(ROW_HEIGHT_DP.dp),
                )
            }
        }
    }
}

@Composable
private fun FoundationSocialFeed(
    shelves: List<SocialShelfSection>,
    editedDraft: Boolean,
    foundationShelfStates: MutableMap<Long, LazyListState>,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        items(items = shelves, key = { it.id }) { section ->
            val rowState = foundationShelfStates.getOrPut(section.id) { LazyListState() }
            SocialSectionShell(
                section = section,
                editedDraft = editedDraft && shelves.firstOrNull()?.id == section.id,
                modifier = Modifier.fillMaxWidth(),
            ) {
                LazyRow(
                    state = rowState,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(ROW_HEIGHT_DP.dp),
                    horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
                ) {
                    items(count = section.cards.size, key = { section.id * CARD_ID_STRIDE + it }) { cardIndex ->
                        SocialCardTile(title = section.cards[cardIndex], tint = tintForIndex(cardIndex))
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
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Box(
        modifier =
            Modifier
                .width(SHOWCASE_CARD_WIDTH_DP.dp)
                .height(ROW_HEIGHT_DP.dp)
                .clip(shape)
                .background(Color(tint))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_BORDER), shape)
                .padding(SHOWCASE_GAP_SM_DP.dp),
    ) {
        BasicText(text = title, style = ShowcaseBodyStyle)
    }
}
