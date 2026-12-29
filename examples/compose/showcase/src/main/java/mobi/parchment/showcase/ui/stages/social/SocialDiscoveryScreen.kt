// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.social

import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.showcase.data.SocialShelfList
import mobi.parchment.showcase.data.SocialShelfSection
import mobi.parchment.showcase.data.buildPrependedSocialShelves
import mobi.parchment.showcase.data.buildSocialShelves
import mobi.parchment.showcase.data.incrementTopReactions
import mobi.parchment.showcase.data.moveShelfToTop
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.ui.kit.CoastalEmptyState
import mobi.parchment.showcase.ui.kit.CoastalErrorState
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeCallbacks
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeState
import mobi.parchment.showcase.ui.kit.ShowcaseStageScaffold
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.widget.adapterview.ShelfStateStore
import kotlin.math.abs

private const val FOURTH_SHELF_ID: Long = 104L
private const val ROW_HEIGHT_COMPACT_DP: Int = 72
private const val KEY_SOCIAL_SHELF_IDS: String = "social_shelf_ids"
private const val KEY_SOCIAL_REACTIONS: String = "social_reactions"
private const val KEY_SOCIAL_EDITED: String = "social_edited"
private const val KEY_SOCIAL_PREPEND_BATCH: String = "social_prepend_batch"
private const val KEY_SOCIAL_PENDING_NEW: String = "social_pending_new"
private const val KEY_SOCIAL_HISTORY = "social_shelf_history"
private const val KEY_SOCIAL_RESET_EPOCH: String = "social_reset_epoch"

@Stable
internal class SocialFeedUiState(
    initialShelves: SocialShelfList,
) {
    var shelves: SocialShelfList by mutableStateOf(initialShelves)
    var editedDraft: Boolean by mutableStateOf(false)
    var prependBatch: Int by mutableIntStateOf(0)
    var pendingNewCount: Int by mutableIntStateOf(0)
    var expectedAnchorKey: Long by mutableLongStateOf(-1L)
    var expectedAnchorY: Int by mutableIntStateOf(0)
    var anchorEngine: ShowcaseEngine? by mutableStateOf(null)
    var resetEpoch: Int by mutableIntStateOf(0)
    val shelfStates = SocialShelfStates()

    fun saveToBundle(scope: SaverScope): Bundle =
        Bundle().apply {
            putLongArray(KEY_SOCIAL_SHELF_IDS, shelves.items.map { it.id }.toLongArray())
            putIntArray(KEY_SOCIAL_REACTIONS, shelves.items.map { it.reactions }.toIntArray())
            putBoolean(KEY_SOCIAL_EDITED, editedDraft)
            putInt(KEY_SOCIAL_PREPEND_BATCH, prependBatch)
            putInt(KEY_SOCIAL_PENDING_NEW, pendingNewCount)
            putInt(KEY_SOCIAL_RESET_EPOCH, resetEpoch)
            putBundle(KEY_SOCIAL_HISTORY, shelfStates.save(scope))
        }

    fun restoreFromBundle(bundle: Bundle) {
        prependBatch = bundle.getInt(KEY_SOCIAL_PREPEND_BATCH, 0).coerceAtLeast(0)
        editedDraft = bundle.getBoolean(KEY_SOCIAL_EDITED, false)
        pendingNewCount = bundle.getInt(KEY_SOCIAL_PENDING_NEW, 0).coerceAtLeast(0)
        resetEpoch = bundle.getInt(KEY_SOCIAL_RESET_EPOCH, 0).coerceAtLeast(0)
        bundle.getBundle(KEY_SOCIAL_HISTORY)?.let(shelfStates::restore)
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
                val section = catalog.remove(id) ?: return@mapIndexedNotNull null
                val reactions = savedReactions?.getOrNull(idx) ?: section.reactions
                if (reactions == section.reactions) section else section.copy(reactions = reactions)
            }
        shelves = SocialShelfList(restored)
    }

    fun formatStatus(
        engine: ShowcaseEngine,
        hosts: SocialFeedHostStates,
    ): String {
        val head = shelves.items.firstOrNull()
        val editTag = if (editedDraft) "edited" else "draft"
        val anchorY = hosts.anchor(engine, expectedAnchorKey)?.second
        val driftPx = if (engine == anchorEngine && anchorY != null) abs(anchorY - expectedAnchorY) else 0
        return "g1:${engine.code} shelves=${shelves.size} top=${head?.id ?: 0L} " +
            "react=${head?.reactions ?: 0} note=$editTag new=$pendingNewCount drift=$driftPx"
    }

    fun prependBatch(
        engine: ShowcaseEngine,
        hosts: SocialFeedHostStates,
    ) {
        val anchor = hosts.anchor(engine)
        anchorEngine = engine
        expectedAnchorKey = anchor?.first ?: -1L
        expectedAnchorY = anchor?.second ?: 0
        prependBatch++
        val prepended = buildNormalizedPrependedShelves(prependBatch)
        shelves = SocialShelfList(prepended + shelves.items)
        pendingNewCount += prepended.size
    }

    fun reset(shelfStore: ShelfStateStore) {
        for (section in shelves.items) {
            shelfStore.forget(section.id)
        }
        shelfStates.clear()
        val initialShelves = buildSocialShelves()
        for (section in initialShelves.items) {
            shelfStore.forget(section.id)
        }
        shelves = initialShelves
        editedDraft = false
        prependBatch = 0
        pendingNewCount = 0
        expectedAnchorKey = -1L
        anchorEngine = null
        resetEpoch++
    }
}

@Stable
internal class SocialFeedHostStates(
    val nativeListState: ParchmentState,
    val viewListState: LazyListState,
    val foundationListState: LazyListState,
    val shelfStore: ShelfStateStore,
) {
    fun anchor(
        engine: ShowcaseEngine,
        key: Long? = null,
    ): Pair<Long, Int>? =
        if (engine == ShowcaseEngine.PARCHMENT_NATIVE) {
            val visible = nativeListState.layoutInfo.visibleItemsInfo
            visible.firstOrNull { key == null || it.key == key }?.let { it.key to it.offset.y }
        } else {
            val state = if (engine == ShowcaseEngine.PARCHMENT_VIEW) viewListState else foundationListState
            val visible = state.layoutInfo.visibleItemsInfo
            val item = visible.firstOrNull { key == null || it.key == key }
            (item?.key as? Long)?.let { it to item.offset }
        }
}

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
        save = { it.saveToBundle(this) },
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
        statusProvider = { uiState.formatStatus(chrome.engine, hosts) },
        controlsContent = {
            SocialControlsSection(editedDraft = uiState.editedDraft) { action ->
                applySocialAction(uiState, chrome.engine, hosts, action) {
                    callbacks.onSelectLoadState(FeedLoadState.READY)
                    scope.launch {
                        nativeListState.scrollToItem(0)
                        viewListState.requestScrollToItem(0)
                        foundationListState.requestScrollToItem(0)
                    }
                }
            }
        },
    ) {
        SocialStageSurface(
            chrome = chrome,
            uiState = uiState,
            hosts = hosts,
            onRestore = {
                if (uiState.shelves.isEmpty()) uiState.reset(hosts.shelfStore)
                callbacks.onSelectLoadState(FeedLoadState.READY)
            },
            onJumpNew = {
                uiState.pendingNewCount = 0
                uiState.anchorEngine = null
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
                uiState.shelfStates.forget(removed.id)
                uiState.shelves = SocialShelfList(uiState.shelves.items.drop(1))
            }
        }
        SocialToolbarAction.REACT -> uiState.shelves = incrementTopReactions(uiState.shelves)
        SocialToolbarAction.TOGGLE_EDIT -> uiState.editedDraft = !uiState.editedDraft
        SocialToolbarAction.PREPEND_50 -> uiState.prependBatch(engine, hosts)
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
            NativeSocialFeed(uiState, hosts.nativeListState)
        }
        else -> {
            SocialColumn(uiState, hosts, useView = engine == ShowcaseEngine.PARCHMENT_VIEW)
        }
    }
}
