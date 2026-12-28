// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentViewabilityConfig
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.widget.adapterview.ScrollState

private const val PREFETCH_LOOKAHEAD: Int = 3
private const val MAX_CACHED_PAGES: Int = 2
private const val TOTAL_PAGES: Int = 4
private const val SEEK_STEP_EARLY_MS: Long = 15_000L
private const val SEEK_STEP_LATE_MS: Long = 30_000L
private const val MEDIA_VIEW_ID: Long = 550L
private const val PREWARM_THUMB_W_DP: Int = 96
private const val PREWARM_THUMB_H_DP: Int = 76
private const val MEDIA_PARALLAX_SPEED: Float = 0.84f
private const val MEDIA_PARALLAX_TRAVEL_PX: Float = 24f

@Stable
private class MediaHostStates(
    val listState: ParchmentState,
    val viewListController: ParchmentListController,
    val foundationListState: LazyListState,
    val focusState: ParchmentPlaybackFocusState,
)

@Stable
private class MediaBrowserUiState(
    initialClipId: Long,
) {
    var pages: List<Int> by mutableStateOf(listOf(0))
    var offlineCache: Boolean by mutableStateOf(false)
    var selectedClipId: Long by mutableLongStateOf(initialClipId)
    var explicitSelection: Boolean by mutableStateOf(false)
    var prefetchEvents: Int by mutableIntStateOf(0)
    var seekVersion: Int by mutableIntStateOf(0)
    var impressions: Int by mutableIntStateOf(0)
    var viewPrefetchEvents: Int by mutableIntStateOf(0)
    var viewImpressions: Int by mutableIntStateOf(0)
    var foundationPrefetchEvents: Int by mutableIntStateOf(0)
    var foundationImpressions: Int by mutableIntStateOf(0)
    val seenViewClipIds: MutableSet<Long> = mutableSetOf()
    val seenFoundationClipIds: MutableSet<Long> = mutableSetOf()
    val coalescer: ShowcaseSeekCoalescer = ShowcaseSeekCoalescer()

    fun resolveFocus(
        engine: ShowcaseEngine,
        clips: MediaClipList,
        hosts: MediaHostStates,
    ): MediaFocusSnapshot =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE ->
                MediaFocusSnapshot(
                    activeKey = hosts.focusState.activePlaybackKey ?: 0L,
                    upcomingKey = hosts.focusState.upcomingPlaybackKey ?: 0L,
                    isScrollingFast = hosts.focusState.isScrollingTooFast,
                )
            ShowcaseEngine.PARCHMENT_VIEW -> resolveViewFocus(clips, hosts.viewListController)
            ShowcaseEngine.FOUNDATION -> resolveFoundationFocusSnapshot(clips, hosts.foundationListState)
        }

    fun resolvePoster(
        engine: ShowcaseEngine,
        clips: MediaClipList,
        hosts: MediaHostStates,
    ): MediaPosterSnapshot {
        val focus = resolveFocus(engine, clips, hosts)
        val focusedClip = clips.items.firstOrNull { it.id == focus.activeKey }
        val selectedClip = clips.items.firstOrNull { it.id == selectedClipId }
        val clip =
            if (explicitSelection && selectedClip != null) {
                selectedClip
            } else {
                focusedClip ?: selectedClip ?: clips.items.firstOrNull()
            }
        return MediaPosterSnapshot(
            clip = clip,
            isFocused = focus.activeKey != 0L,
            isScrollingFast = focus.isScrollingFast,
        )
    }

    fun formatStatus(
        engine: ShowcaseEngine,
        clips: MediaClipList,
        hosts: MediaHostStates,
    ): String {
        val focus = resolveFocus(engine, clips, hosts)
        val prefetchCount =
            when (engine) {
                ShowcaseEngine.PARCHMENT_NATIVE -> prefetchEvents
                ShowcaseEngine.PARCHMENT_VIEW -> viewPrefetchEvents
                ShowcaseEngine.FOUNDATION -> foundationPrefetchEvents
            }
        val impressionCount =
            when (engine) {
                ShowcaseEngine.PARCHMENT_NATIVE -> impressions
                ShowcaseEngine.PARCHMENT_VIEW -> viewImpressions
                ShowcaseEngine.FOUNDATION -> foundationImpressions
            }
        return "g5:${engine.code} pages=${pages.joinToString(",")} clips=${clips.size} " +
            "offline=$offlineCache gen=${coalescer.sourceGeneration} " +
            "pos=${coalescer.appliedPositionMs} drop=${coalescer.droppedCount} " +
            "pf=$prefetchCount sv=$seekVersion " +
            "focus=${focus.activeKey} next=${focus.upcomingKey} imp=$impressionCount"
    }

    fun recordViewRange(
        clips: MediaClipList,
        first: Int,
        last: Int,
    ) {
        if (first !in clips.items.indices) return
        val end = last.coerceIn(first, clips.items.lastIndex)
        viewPrefetchEvents++
        for (idx in first..end) {
            seenViewClipIds += clips[idx].id
        }
        viewImpressions = seenViewClipIds.size
    }

    fun recordFoundationIndices(
        clips: MediaClipList,
        visibleIndices: List<Int>,
    ) {
        if (visibleIndices.isEmpty()) return
        foundationPrefetchEvents++
        for (idx in visibleIndices) {
            if (idx in clips.items.indices) {
                seenFoundationClipIds += clips[idx].id
            }
        }
        foundationImpressions = seenFoundationClipIds.size
    }

    private fun resolveViewFocus(
        clips: MediaClipList,
        controller: ParchmentListController,
    ): MediaFocusSnapshot {
        val first = controller.firstVisiblePosition
        val fast = controller.scrollState == ScrollState.settling
        return if (first !in clips.items.indices) {
            MediaFocusSnapshot(0L, 0L, fast)
        } else {
            val last = controller.lastVisiblePosition.coerceIn(first, clips.items.lastIndex)
            val center = (first + last) / 2
            val active = clips[center].id
            val next = clips.items.getOrNull(center + 1)?.id ?: 0L
            MediaFocusSnapshot(active, next, fast)
        }
    }
}

@Composable
internal fun MediaBrowserScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
) {
    val uiState = remember { MediaBrowserUiState(buildMediaPage(0).items.first().id) }
    val listState = rememberParchmentState()
    val viewListController = rememberParchmentListController()
    val foundationListState = rememberLazyListState()
    val focusConfig = remember { ParchmentPlaybackFocusConfig(dwellMillis = 0L) }
    val focusState = rememberParchmentPlaybackFocusState(listState, focusConfig)
    val hosts =
        remember(listState, viewListController, foundationListState, focusState) {
            MediaHostStates(listState, viewListController, foundationListState, focusState)
        }
    val viewabilityConfig = remember { ParchmentViewabilityConfig(impressionDwellMillis = 0L) }
    rememberParchmentViewabilityTracker(listState, viewabilityConfig) { event ->
        if (event.type == ParchmentViewabilityEventType.IMPRESSION_COMMITTED) uiState.impressions++
    }
    val clips = remember(uiState.pages) { MediaClipList(uiState.pages.flatMap { buildMediaPage(it).items }) }
    MediaMetricsEffects(chrome.engine, clips, hosts, uiState)

    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "g5:status",
        statusProvider = { uiState.formatStatus(chrome.engine, clips, hosts) },
        controlsContent = {
            MediaControlsSection(uiState.offlineCache) { action ->
                applyMediaAction(uiState, action, callbacks.onSelectLoadState)
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            MediaPosterViewer(
                posterProvider = { uiState.resolvePoster(chrome.engine, clips, hosts) },
                coalescer = uiState.coalescer,
                seekVersionProvider = { uiState.seekVersion },
            )
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                MediaCatalogBody(
                    chrome = chrome,
                    clips = clips,
                    uiState = uiState,
                    hosts = hosts,
                    onSelectClip = { id ->
                        uiState.selectedClipId = id
                        uiState.explicitSelection = true
                        uiState.coalescer.replaceSource()
                        uiState.seekVersion++
                    },
                    onRetry = { callbacks.onSelectLoadState(FeedLoadState.READY) },
                )
            }
        }
    }
}

@Composable
private fun MediaMetricsEffects(
    engine: ShowcaseEngine,
    clips: MediaClipList,
    hosts: MediaHostStates,
    uiState: MediaBrowserUiState,
) {
    val artworkCache = LocalCoastalArtworkCache.current
    val density = LocalDensity.current

    LaunchedEffect(hosts.listState, clips, artworkCache, density) {
        val thumbW = with(density) { PREWARM_THUMB_W_DP.dp.roundToPx() }
        val thumbH = with(density) { PREWARM_THUMB_H_DP.dp.roundToPx() }
        val observer =
            ParchmentWorkingRangeObserver { entered, _, _ ->
                uiState.prefetchEvents++
                if (artworkCache != null) {
                    for (idx in entered) {
                        if (idx in clips.items.indices) {
                            val clip = clips[idx]
                            artworkCache.prewarm(clip.artworkRes, clip.framing, thumbW, thumbH)
                        }
                    }
                }
            }
        hosts.listState.prefetchConfig = ParchmentPrefetchConfig(PREFETCH_LOOKAHEAD, observer)
    }
    LaunchedEffect(hosts.viewListController) {
        configureViewMediaPrefetch(hosts.viewListController)
    }
    LaunchedEffect(engine, hosts.listState) {
        if (engine == ShowcaseEngine.PARCHMENT_NATIVE) {
            snapshotFlow { hosts.listState.isScrollInProgress }.collect { scrolling ->
                if (scrolling && uiState.explicitSelection) {
                    uiState.explicitSelection = false
                }
            }
        }
    }
    LaunchedEffect(engine, hosts.viewListController, clips) {
        if (engine == ShowcaseEngine.PARCHMENT_VIEW) {
            val controller = hosts.viewListController
            snapshotFlow { controller.firstVisiblePosition to controller.lastVisiblePosition }
                .collect { (first, last) -> uiState.recordViewRange(clips, first, last) }
        }
    }
    LaunchedEffect(engine, hosts.foundationListState, clips) {
        if (engine == ShowcaseEngine.FOUNDATION) {
            val foundationState = hosts.foundationListState
            snapshotFlow { foundationState.layoutInfo.visibleItemsInfo.map { it.index } }
                .collect { visibleIndices -> uiState.recordFoundationIndices(clips, visibleIndices) }
        }
    }
}

private fun applyMediaAction(
    uiState: MediaBrowserUiState,
    action: MediaToolbarAction,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    when (action) {
        MediaToolbarAction.NEXT_PAGE -> {
            val next = ((uiState.pages.lastOrNull() ?: 0) + 1) % TOTAL_PAGES
            uiState.pages = (uiState.pages + next).takeLast(MAX_CACHED_PAGES)
        }
        MediaToolbarAction.TOGGLE_OFFLINE -> {
            uiState.offlineCache = !uiState.offlineCache
        }
        MediaToolbarAction.SEEK_EARLY -> {
            uiState.coalescer.requestSeek(SEEK_STEP_EARLY_MS)
            uiState.seekVersion++
        }
        MediaToolbarAction.SEEK_LATE -> {
            uiState.coalescer.requestSeek(SEEK_STEP_LATE_MS)
            uiState.seekVersion++
        }
        MediaToolbarAction.FLUSH_SEEK -> {
            if (uiState.coalescer.flushAtRest()) uiState.seekVersion++
        }
        MediaToolbarAction.REPLACE_SOURCE -> {
            uiState.coalescer.replaceSource()
            uiState.seekVersion++
        }
        MediaToolbarAction.SIMULATE_ERROR -> {
            onLoadStateChange(FeedLoadState.ERROR)
        }
    }
}

@Composable
private fun MediaCatalogBody(
    chrome: ShowcaseStageChromeState,
    clips: MediaClipList,
    uiState: MediaBrowserUiState,
    hosts: MediaHostStates,
    onSelectClip: (Long) -> Unit,
    onRetry: () -> Unit,
) {
    when {
        chrome.loadState == FeedLoadState.ERROR && !uiState.offlineCache -> {
            CoastalErrorState(
                message = "Remote media page failed; retry or enable offline cache.",
                onRetry = onRetry,
            )
        }
        chrome.loadState == FeedLoadState.EMPTY || clips.isEmpty() -> {
            CoastalEmptyState(message = "No cached clips available.", onRestore = onRetry)
        }
        chrome.engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            MediaNativeCatalog(clips, uiState.selectedClipId, hosts, onSelectClip)
        }
        chrome.engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            MediaViewCatalog(clips, uiState.selectedClipId, hosts.viewListController, onSelectClip)
        }
        else -> {
            MediaFoundationCatalog(clips, uiState.selectedClipId, hosts.foundationListState, onSelectClip)
        }
    }
}

@Composable
private fun MediaNativeCatalog(
    clips: MediaClipList,
    selectedClipId: Long,
    hosts: MediaHostStates,
    onSelectClip: (Long) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    LazyParchmentList(
        modifier = Modifier.fillMaxSize().parchmentFrameRate(hosts.listState),
        state = hosts.listState,
        contentPadding = PaddingValues(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        spacing = tokens.spacing.sm,
    ) {
        items(count = clips.size, key = { clips[it].id }) { index ->
            val clip = clips[index]
            MediaClipRow(
                clip = clip,
                selected = clip.id == selectedClipId,
                onClick = { onSelectClip(clip.id) },
                modifier =
                    Modifier.parchmentImageParallax(
                        state = hosts.listState,
                        itemIndex = index,
                        speed = MEDIA_PARALLAX_SPEED,
                        maxTravelPx = MEDIA_PARALLAX_TRAVEL_PX,
                    ),
                badgeContent = { MediaNativeFocusBadge(clip.id, hosts.focusState) },
            )
        }
    }
}

@Composable
private fun MediaViewCatalog(
    clips: MediaClipList,
    selectedClipId: Long,
    controller: ParchmentListController,
    onSelectClip: (Long) -> Unit,
) {
    val artworkCache = LocalCoastalArtworkCache.current
    val callbacks = remember(onSelectClip) { ParchmentItemCallbacks(onItemClick = { _, id -> onSelectClip(id) }) }
    val adapter =
        remember(clips, selectedClipId, artworkCache) {
            val specs =
                clips.items.map { clip ->
                    ViewRowSpec(
                        id = clip.id,
                        label = clip.title,
                        aspectRatio = 1f,
                        tint = clip.tint,
                        selected = clip.id == selectedClipId,
                        subtitle = "${clip.durationMs}ms · ${clip.subtitle}",
                        artworkRes = clip.artworkRes,
                        framing = clip.framing,
                    )
                }
            ShowcaseViewAdapter(ViewRowSpecList(specs), artworkCache = artworkCache)
        }
    ParchmentList(MEDIA_VIEW_ID, adapter, controller, Modifier.fillMaxSize(), callbacks)
}

@Composable
private fun MediaFoundationCatalog(
    clips: MediaClipList,
    selectedClipId: Long,
    foundationListState: LazyListState,
    onSelectClip: (Long) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    LazyColumn(
        state = foundationListState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
    ) {
        items(items = clips.items, key = { it.id }) { clip ->
            MediaClipRow(
                clip = clip,
                selected = clip.id == selectedClipId,
                onClick = { onSelectClip(clip.id) },
                badgeContent = {
                    MediaSnapshotFocusBadge(clip.id) {
                        resolveFoundationFocusSnapshot(clips, foundationListState)
                    }
                },
            )
        }
    }
}
