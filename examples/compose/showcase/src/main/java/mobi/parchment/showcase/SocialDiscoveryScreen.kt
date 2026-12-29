// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.parchmentItemGestures
import mobi.parchment.compose.lazy.rememberParchmentItemGestureState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ShelfStateStore
import kotlin.math.abs

private const val FOURTH_SHELF_ID: Long = 104L
private const val CARD_ID_STRIDE: Long = 100L
private const val VIEW_CARD_INSET_H_DP: Int = 4
private const val ROW_HEIGHT_COMPACT_DP: Int = 72
private const val SOCIAL_PREFETCH_LOOKAHEAD: Int = 3
private const val SOCIAL_PREWARM_CARDS_PER_SHELF: Int = 4
private const val SOCIAL_TV_SHELF_PIVOT_FRACTION: Float = 0.14f
private const val SOCIAL_SHELF_CONTENT_TYPE: String = "social_shelf"
private const val SOCIAL_CARD_CONTENT_TYPE: String = "social_card"
private const val KEY_SOCIAL_SHELF_IDS: String = "social_shelf_ids"
private const val KEY_SOCIAL_REACTIONS: String = "social_reactions"
private const val KEY_SOCIAL_EDITED: String = "social_edited"
private const val KEY_SOCIAL_PREPEND_BATCH: String = "social_prepend_batch"
private const val KEY_SOCIAL_PENDING_NEW: String = "social_pending_new"
private const val KEY_SOCIAL_RESET_EPOCH: String = "social_reset_epoch"

@Stable
private class SocialFeedUiState(
    initialShelves: SocialShelfList,
) {
    var shelves: SocialShelfList by mutableStateOf(initialShelves)
    var editedDraft: Boolean by mutableStateOf(false)
    var prependBatch: Int by mutableIntStateOf(0)
    var pendingNewCount: Int by mutableIntStateOf(0)
    var expectedAnchorKey: Long by mutableLongStateOf(-1L)
    var expectedAnchorY: Int by mutableIntStateOf(0)
    var anchoredKey: Long by mutableLongStateOf(-1L)
    var resetEpoch: Int by mutableIntStateOf(0)
    val nativeShelfStates: MutableMap<Long, ParchmentState> = mutableMapOf()
    val foundationShelfStates: MutableMap<Long, LazyListState> = mutableMapOf()

    fun saveToBundle(): Bundle =
        Bundle().apply {
            putLongArray(KEY_SOCIAL_SHELF_IDS, shelves.items.map { it.id }.toLongArray())
            putIntArray(KEY_SOCIAL_REACTIONS, shelves.items.map { it.reactions }.toIntArray())
            putBoolean(KEY_SOCIAL_EDITED, editedDraft)
            putInt(KEY_SOCIAL_PREPEND_BATCH, prependBatch)
            putInt(KEY_SOCIAL_PENDING_NEW, pendingNewCount)
            putInt(KEY_SOCIAL_RESET_EPOCH, resetEpoch)
        }

    fun restoreFromBundle(bundle: Bundle) {
        prependBatch = bundle.getInt(KEY_SOCIAL_PREPEND_BATCH, 0).coerceAtLeast(0)
        editedDraft = bundle.getBoolean(KEY_SOCIAL_EDITED, false)
        pendingNewCount = bundle.getInt(KEY_SOCIAL_PENDING_NEW, 0).coerceAtLeast(0)
        resetEpoch = bundle.getInt(KEY_SOCIAL_RESET_EPOCH, 0).coerceAtLeast(0)
        val savedIds = bundle.getLongArray(KEY_SOCIAL_SHELF_IDS) ?: return
        val savedReactions = bundle.getIntArray(KEY_SOCIAL_REACTIONS)
        val catalog = LinkedHashMap<Long, SocialShelfSection>()
        for (section in buildSocialShelves().items) {
            catalog[section.id] = section
        }
        for (batch in 1..prependBatch) {
            for (section in buildNormalizedPrependedShelves(batch)) {
                catalog[section.id] = section
            }
        }
        val restored =
            savedIds.toList().mapIndexedNotNull { idx, id ->
                val section = catalog[id] ?: return@mapIndexedNotNull null
                val reactions = savedReactions?.getOrNull(idx) ?: section.reactions
                if (reactions == section.reactions) section else section.copy(reactions = reactions)
            }
        shelves = SocialShelfList(restored)
    }

    fun formatStatus(
        engine: ShowcaseEngine,
        nativeListState: ParchmentState,
    ): String {
        val head = shelves.items.firstOrNull()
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
        val visibleFirst = nativeListState.layoutInfo.visibleItemsInfo.firstOrNull()
        expectedAnchorKey = visibleFirst?.key ?: -1L
        expectedAnchorY = visibleFirst?.offset?.y ?: 0
        prependBatch++
        val prepended = buildNormalizedPrependedShelves(prependBatch)
        shelves = SocialShelfList(prepended + shelves.items)
        if (engine != ShowcaseEngine.PARCHMENT_NATIVE) {
            pendingNewCount += prepended.size
        }
    }

    fun reset(shelfStore: ShelfStateStore) {
        for (section in shelves.items) {
            shelfStore.forget(section.id)
        }
        nativeShelfStates.clear()
        foundationShelfStates.clear()
        val initialShelves = buildSocialShelves()
        for (section in initialShelves.items) {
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

private fun buildNormalizedPrependedShelves(batch: Int): List<SocialShelfSection> =
    buildPrependedSocialShelves(batch).items.map { section ->
        if (section.rowHeightDp < ROW_HEIGHT_COMPACT_DP) {
            section.copy(rowHeightDp = ROW_HEIGHT_COMPACT_DP)
        } else {
            section
        }
    }

private fun socialFeedUiStateSaver(): Saver<SocialFeedUiState, Bundle> =
    Saver(
        save = { it.saveToBundle() },
        restore = { bundle -> SocialFeedUiState(buildSocialShelves()).apply { restoreFromBundle(bundle) } },
    )

@Composable
internal fun SocialDiscoveryScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
) {
    val uiState = rememberSaveable(saver = socialFeedUiStateSaver()) { SocialFeedUiState(buildSocialShelves()) }
    val nativeListState = rememberParchmentState()
    val viewListState = rememberLazyListState()
    val foundationListState = rememberLazyListState()
    val shelfStore = rememberShelfStateStore()
    val hosts =
        remember(nativeListState, viewListState, foundationListState, shelfStore) {
            SocialFeedHostStates(nativeListState, viewListState, foundationListState, shelfStore)
        }
    val scope = rememberCoroutineScope()

    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "g1:status",
        statusProvider = { uiState.formatStatus(chrome.engine, hosts.nativeListState) },
        controlsContent = {
            SocialControlsSection(editedDraft = uiState.editedDraft) { action ->
                applySocialAction(uiState, chrome.engine, hosts, action) {
                    callbacks.onSelectLoadState(FeedLoadState.READY)
                    scope.launch {
                        nativeListState.scrollToItem(0)
                        viewListState.scrollToItem(0)
                        foundationListState.scrollToItem(0)
                    }
                }
            }
        },
    ) {
        SocialStageSurface(
            chrome = chrome,
            uiState = uiState,
            hosts = hosts,
            onRestore = { callbacks.onSelectLoadState(FeedLoadState.READY) },
            onJumpNew = {
                uiState.pendingNewCount = 0
                uiState.anchoredKey = -1L
                scope.launch {
                    when (chrome.engine) {
                        ShowcaseEngine.PARCHMENT_NATIVE -> nativeListState.animateScrollToItem(0)
                        ShowcaseEngine.PARCHMENT_VIEW -> viewListState.animateScrollToItem(0)
                        ShowcaseEngine.FOUNDATION -> foundationListState.animateScrollToItem(0)
                    }
                }
            },
        )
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
            uiState.shelves.items.firstOrNull()?.let { removed ->
                hosts.shelfStore.forget(removed.id)
                uiState.nativeShelfStates -= removed.id
                uiState.foundationShelfStates -= removed.id
                uiState.shelves = SocialShelfList(uiState.shelves.items.drop(1))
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
private fun SocialStageSurface(
    chrome: ShowcaseStageChromeState,
    uiState: SocialFeedUiState,
    hosts: SocialFeedHostStates,
    onRestore: () -> Unit,
    onJumpNew: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val topTitle =
        uiState.shelves.items
            .firstOrNull()
            ?.title ?: "Coastal Shelf"

    Column(modifier = Modifier.fillMaxSize()) {
        if (uiState.editedDraft) {
            SocialAtlasDraftBanner(
                topShelfTitle = topTitle,
                modifier = Modifier.padding(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            )
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            SocialFeedBody(chrome.engine, chrome.loadState, uiState, hosts, onRestore)
            if (uiState.pendingNewCount > 0) {
                SocialNewPostsPill(
                    count = uiState.pendingNewCount,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = tokens.spacing.sm),
                    onClick = onJumpNew,
                )
            }
        }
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
            CoastalErrorState(message = "Offline sync paused for coastal shelves.", onRetry = onRestore)
        }
        loadState == FeedLoadState.EMPTY || uiState.shelves.isEmpty() -> {
            CoastalEmptyState(message = "All coastal shelves removed.", onRestore = onRestore)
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
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val shelves = uiState.shelves
    val gestureState = rememberParchmentItemGestureState(listState)
    val gestureConfig = remember { ParchmentItemGestureConfig(dragEnabled = true) }
    val gestureCallbacks =
        remember(uiState) {
            ParchmentItemGestureCallbacks(
                onMove = { from, to -> uiState.shelves = reorderShelves(uiState.shelves, from, to) },
            )
        }
    val cardWidthPx = with(density) { SOCIAL_CARD_WIDTH_DP.dp.roundToPx().coerceAtLeast(1) }
    val cardExtentProvider = remember(cardWidthPx) { FixedCardExtentProvider(cardWidthPx) }

    SocialFeedParts.PrefetchEffect(listState = listState, shelves = shelves)

    LazyParchmentList(
        modifier = Modifier.fillMaxSize().parchmentFrameRate(listState),
        state = listState,
        contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.md),
        spacing = tokens.spacing.md,
        prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
        onPrepend = onPrepend,
    ) {
        items(
            count = shelves.size,
            key = { shelves[it].id },
            contentType = { SOCIAL_SHELF_CONTENT_TYPE },
        ) { index ->
            val section = shelves[index]
            val cardHeightDp = resolveSocialCardHeightDp(section, density.fontScale)
            val shelfState =
                remember(section.id, uiState.resetEpoch) {
                    uiState.nativeShelfStates.getOrPut(section.id) { ParchmentState() }
                }
            SocialSectionShell(
                section = section,
                editedDraft = uiState.editedDraft && index == 0,
                canMoveUp = index > 0,
                canMoveDown = index < shelves.size - 1,
                onMoveUp = { uiState.shelves = reorderShelves(uiState.shelves, index, index - 1) },
                onMoveDown = { uiState.shelves = reorderShelves(uiState.shelves, index, index + 1) },
                onReact = { uiState.shelves = incrementShelfReactions(uiState.shelves, section.id) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .parchmentItemGestures(section.id, index, gestureState, gestureConfig, gestureCallbacks),
            ) {
                SocialFeedParts.NativeShelfRail(
                    section = section,
                    shelfState = shelfState,
                    cardHeightDp = cardHeightDp,
                    extentProvider = cardExtentProvider,
                    onReactCard = { uiState.shelves = incrementShelfReactions(uiState.shelves, section.id) },
                )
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
    val tokens = LocalCoastalTokens.current
    val shelves = uiState.shelves
    val density = LocalDensity.current
    val artworkCache = LocalCoastalArtworkCache.current
    val cardWidthPx = with(density) { SOCIAL_CARD_WIDTH_DP.dp.roundToPx() }
    val headId = shelves.items.firstOrNull()?.id

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.md),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        itemsIndexed(
            items = shelves.items,
            key = { _, section -> section.id },
            contentType = { _, _ -> SOCIAL_SHELF_CONTENT_TYPE },
        ) { index, section ->
            val cardHeightDp = resolveSocialCardHeightDp(section, density.fontScale)
            val cardHeightPx = with(density) { cardHeightDp.roundToPx().coerceAtLeast(1) }
            val adapter =
                remember(section.id, section.cards, cardWidthPx, cardHeightPx, uiState.resetEpoch, artworkCache) {
                    SocialFeedParts.buildShelfAdapter(section, artworkCache, cardWidthPx, cardHeightPx)
                }
            SocialSectionShell(
                section = section,
                editedDraft = uiState.editedDraft && headId == section.id,
                canMoveUp = index > 0,
                canMoveDown = index < shelves.size - 1,
                onMoveUp = { uiState.shelves = reorderShelves(uiState.shelves, index, index - 1) },
                onMoveDown = { uiState.shelves = reorderShelves(uiState.shelves, index, index + 1) },
                onReact = { uiState.shelves = incrementShelfReactions(uiState.shelves, section.id) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                ParchmentShelf(
                    shelfId = section.id,
                    adapter = adapter,
                    state = shelfStore,
                    modifier = Modifier.fillMaxWidth().height(cardHeightDp),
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
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val shelves = uiState.shelves
    val headId = shelves.items.firstOrNull()?.id

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.md),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        itemsIndexed(
            items = shelves.items,
            key = { _, section -> section.id },
            contentType = { _, _ -> SOCIAL_SHELF_CONTENT_TYPE },
        ) { index, section ->
            val cardHeightDp = resolveSocialCardHeightDp(section, density.fontScale)
            val rowState =
                remember(section.id, uiState.resetEpoch) {
                    uiState.foundationShelfStates.getOrPut(section.id) { LazyListState() }
                }
            SocialSectionShell(
                section = section,
                editedDraft = uiState.editedDraft && headId == section.id,
                canMoveUp = index > 0,
                canMoveDown = index < shelves.size - 1,
                onMoveUp = { uiState.shelves = reorderShelves(uiState.shelves, index, index - 1) },
                onMoveDown = { uiState.shelves = reorderShelves(uiState.shelves, index, index + 1) },
                onReact = { uiState.shelves = incrementShelfReactions(uiState.shelves, section.id) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                SocialFeedParts.FoundationShelfRail(
                    section = section,
                    rowState = rowState,
                    cardHeightDp = cardHeightDp,
                    onReactCard = { uiState.shelves = incrementShelfReactions(uiState.shelves, section.id) },
                )
            }
        }
    }
}

@Immutable
private object SocialFeedParts {
    @Composable
    fun PrefetchEffect(
        listState: ParchmentState,
        shelves: SocialShelfList,
    ) {
        val artworkCache = LocalCoastalArtworkCache.current
        val density = LocalDensity.current

        LaunchedEffect(listState, shelves, artworkCache, density) {
            val cardWidthPx = with(density) { SOCIAL_CARD_WIDTH_DP.dp.roundToPx() }
            val cardHeightPx =
                with(density) { (DEFAULT_SOCIAL_ROW_HEIGHT_DP + SOCIAL_CARD_PHOTO_EXTRA_DP).dp.roundToPx() }
            val observer =
                ParchmentWorkingRangeObserver { entered, _, _ ->
                    if (artworkCache != null) {
                        prewarmEnteredShelves(artworkCache, shelves, entered, cardWidthPx, cardHeightPx)
                    }
                }
            listState.prefetchConfig = ParchmentPrefetchConfig(SOCIAL_PREFETCH_LOOKAHEAD, observer)
        }
    }

    @Composable
    fun NativeShelfRail(
        section: SocialShelfSection,
        shelfState: ParchmentState,
        cardHeightDp: Dp,
        extentProvider: ParchmentItemExtentProvider,
        onReactCard: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val tvConfig = LocalShowcaseTvConfig.current
        val density = LocalDensity.current
        val startPadDp = if (tvConfig.isTv) tokens.spacing.sm else 0.dp
        val startPadPx = with(density) { startPadDp.roundToPx() }
        val shelfBringIntoView =
            remember(startPadPx) {
                ParchmentPivotBringIntoViewSpec(
                    pivotFraction = SOCIAL_TV_SHELF_PIVOT_FRACTION,
                    leadingInsetPx = { startPadPx.toFloat() },
                )
            }
        var focusedCardIndex by remember { mutableIntStateOf(-1) }
        var focusRevealGeneration by remember { mutableIntStateOf(0) }

        LaunchedEffect(tvConfig.isTv, focusedCardIndex, focusRevealGeneration) {
            if (!tvConfig.isTv || focusedCardIndex < 0) return@LaunchedEffect
            withFrameNanos { }
            withFrameNanos { }
            val info = shelfState.layoutInfo
            val focusedItem = info.visibleItemsInfo.firstOrNull { it.index == focusedCardIndex }
            if (focusedItem != null && focusedItem.offset.x < startPadPx) {
                shelfState.animateScrollToItem(focusedCardIndex)
            }
        }

        val activeBringIntoView = if (tvConfig.isTv) shelfBringIntoView else LocalBringIntoViewSpec.current
        CompositionLocalProvider(LocalBringIntoViewSpec provides activeBringIntoView) {
            LazyParchmentShelf(
                modifier = Modifier.fillMaxWidth().height(cardHeightDp).parchmentFrameRate(shelfState),
                state = shelfState,
                contentPadding = PaddingValues(horizontal = startPadDp),
                spacing = tokens.spacing.sm,
                extentProvider = extentProvider,
            ) {
                items(
                    count = section.cards.size,
                    key = { section.id * CARD_ID_STRIDE + it },
                    contentType = { SOCIAL_CARD_CONTENT_TYPE },
                ) { cardIndex ->
                    SocialPhotoCard(
                        title = section.cards[cardIndex],
                        indexLabel = CoastalDatasetStyle.twoDigit(cardIndex + 1),
                        plate = resolveSocialCardPlate(section, cardIndex),
                        heightDp = cardHeightDp,
                        artworkModifier = Modifier.parchmentImageParallax(shelfState, cardIndex),
                        tag = "g1:card_${section.id}_$cardIndex",
                        onFocused = {
                            focusedCardIndex = cardIndex
                            focusRevealGeneration++
                        },
                        onClick = onReactCard,
                    )
                }
            }
        }
    }

    @Composable
    fun FoundationShelfRail(
        section: SocialShelfSection,
        rowState: LazyListState,
        cardHeightDp: Dp,
        onReactCard: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth().height(cardHeightDp),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            items(
                count = section.cards.size,
                key = { section.id * CARD_ID_STRIDE + it },
                contentType = { SOCIAL_CARD_CONTENT_TYPE },
            ) { cardIndex ->
                SocialPhotoCard(
                    title = section.cards[cardIndex],
                    indexLabel = CoastalDatasetStyle.twoDigit(cardIndex + 1),
                    plate = resolveSocialCardPlate(section, cardIndex),
                    heightDp = cardHeightDp,
                    tag = "g1:card_${section.id}_$cardIndex",
                    onClick = onReactCard,
                )
            }
        }
    }

    fun buildShelfAdapter(
        section: SocialShelfSection,
        artworkCache: CoastalArtworkCache?,
        cardWidthPx: Int,
        cardHeightPx: Int,
    ): ShowcaseViewAdapter {
        val specs =
            ViewRowSpecList(
                section.cards.items.mapIndexed { idx, label ->
                    val plate = resolveSocialCardPlate(section, idx)
                    ViewRowSpec(
                        id = section.id * CARD_ID_STRIDE + idx,
                        label = label,
                        aspectRatio = plate.aspectRatio,
                        tint = CoastalDatasetStyle.tintForIndex(idx),
                        subtitle = plate.note,
                        artworkRes = plate.artworkRes,
                        framing = plate.framing,
                        fullBleedArtwork = true,
                    )
                },
            )
        return ShowcaseViewAdapter(
            rows = specs,
            artworkCache = artworkCache,
            fixedWidthPx = cardWidthPx,
            fixedHeightPx = cardHeightPx,
            horizontalInsetDp = VIEW_CARD_INSET_H_DP,
            verticalInsetDp = 0,
        )
    }

    private fun prewarmEnteredShelves(
        cache: CoastalArtworkCache,
        shelves: SocialShelfList,
        entered: IntArray,
        cardWidthPx: Int,
        cardHeightPx: Int,
    ) {
        for (index in entered) {
            if (index !in shelves.items.indices) continue
            val section = shelves[index]
            val warmCount = minOf(section.cards.size, SOCIAL_PREWARM_CARDS_PER_SHELF)
            for (cardIdx in 0 until warmCount) {
                val plate = resolveSocialCardPlate(section, cardIdx)
                cache.prewarm(plate.artworkRes, plate.framing, cardWidthPx, cardHeightPx)
            }
        }
    }
}
