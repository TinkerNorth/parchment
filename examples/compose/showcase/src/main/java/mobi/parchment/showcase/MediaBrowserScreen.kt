// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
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
import mobi.parchment.compose.lazy.parchmentPlaybackFocusTarget
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.widget.adapterview.ScrollState
import kotlin.math.abs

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
private const val MEDIA_FOCUS_MIN_VISIBLE: Float = 0.5f
private const val MEDIA_FOCUS_DWELL_MS: Long = 150L
private const val MEDIA_IMPRESSION_MIN_VISIBLE: Float = 0.5f
private const val MEDIA_IMPRESSION_DWELL_MS: Long = 600L
private const val KEY_MEDIA_PAGES: String = "media_pages"
private const val KEY_MEDIA_OFFLINE: String = "media_offline"
private const val KEY_MEDIA_SELECTED_ID: String = "media_selected_id"
private const val KEY_MEDIA_EXPLICIT: String = "media_explicit"
private const val KEY_MEDIA_PREFETCH: String = "media_prefetch"
private const val KEY_MEDIA_SEEK_VERSION: String = "media_seek_version"
private const val KEY_MEDIA_IMPRESSIONS: String = "media_impressions"
private const val KEY_MEDIA_VIEW_PREFETCH: String = "media_view_prefetch"
private const val KEY_MEDIA_VIEW_SEEN: String = "media_view_seen"
private const val KEY_MEDIA_FOUNDATION_PREFETCH: String = "media_foundation_prefetch"
private const val KEY_MEDIA_FOUNDATION_SEEN: String = "media_foundation_seen"
private const val KEY_MEDIA_COALESCER: String = "media_coalescer"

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
    var playbackPaused: Boolean by mutableStateOf(false)
    var isTouchDragging: Boolean = false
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

    fun saveToBundle(): Bundle =
        Bundle().apply {
            putIntArray(KEY_MEDIA_PAGES, pages.toIntArray())
            putBoolean(KEY_MEDIA_OFFLINE, offlineCache)
            putLong(KEY_MEDIA_SELECTED_ID, selectedClipId)
            putBoolean(KEY_MEDIA_EXPLICIT, explicitSelection)
            putInt(KEY_MEDIA_PREFETCH, prefetchEvents)
            putInt(KEY_MEDIA_SEEK_VERSION, seekVersion)
            putInt(KEY_MEDIA_IMPRESSIONS, impressions)
            putInt(KEY_MEDIA_VIEW_PREFETCH, viewPrefetchEvents)
            putLongArray(KEY_MEDIA_VIEW_SEEN, seenViewClipIds.toLongArray())
            putInt(KEY_MEDIA_FOUNDATION_PREFETCH, foundationPrefetchEvents)
            putLongArray(KEY_MEDIA_FOUNDATION_SEEN, seenFoundationClipIds.toLongArray())
            putBundle(KEY_MEDIA_COALESCER, coalescer.saveToBundle())
        }

    fun restoreFromBundle(bundle: Bundle) {
        val savedPages = bundle.getIntArray(KEY_MEDIA_PAGES)
        if (savedPages != null && savedPages.isNotEmpty()) {
            pages = savedPages.toList()
        }
        offlineCache = bundle.getBoolean(KEY_MEDIA_OFFLINE, false)
        selectedClipId = bundle.getLong(KEY_MEDIA_SELECTED_ID, selectedClipId)
        explicitSelection = bundle.getBoolean(KEY_MEDIA_EXPLICIT, false)
        prefetchEvents = bundle.getInt(KEY_MEDIA_PREFETCH, 0).coerceAtLeast(0)
        seekVersion = bundle.getInt(KEY_MEDIA_SEEK_VERSION, 0).coerceAtLeast(0)
        impressions = bundle.getInt(KEY_MEDIA_IMPRESSIONS, 0).coerceAtLeast(0)
        viewPrefetchEvents = bundle.getInt(KEY_MEDIA_VIEW_PREFETCH, 0).coerceAtLeast(0)
        seenViewClipIds.clear()
        bundle.getLongArray(KEY_MEDIA_VIEW_SEEN)?.let { seenViewClipIds.addAll(it.toList()) }
        viewImpressions = seenViewClipIds.size
        foundationPrefetchEvents = bundle.getInt(KEY_MEDIA_FOUNDATION_PREFETCH, 0).coerceAtLeast(0)
        seenFoundationClipIds.clear()
        bundle.getLongArray(KEY_MEDIA_FOUNDATION_SEEN)?.let { seenFoundationClipIds.addAll(it.toList()) }
        foundationImpressions = seenFoundationClipIds.size
        coalescer.restoreFromBundle(bundle.getBundle(KEY_MEDIA_COALESCER))
    }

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
            isFocused = focus.activeKey != 0L && !playbackPaused,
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

    fun selectClip(id: Long) {
        selectedClipId = id
        explicitSelection = true
        playbackPaused = false
        coalescer.replaceSource()
        seekVersion++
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

    fun resolveViewFocus(
        clips: MediaClipList,
        controller: ParchmentListController,
    ): MediaFocusSnapshot {
        val first = controller.firstVisiblePosition
        val fast = controller.scrollState == ScrollState.settling
        val activeIndex =
            if (first !in clips.items.indices) {
                null
            } else {
                val last = controller.lastVisiblePosition.coerceIn(first, clips.items.lastIndex)
                val center = (first + last) / 2
                (first..last).filter { clips[it].isVideo }.minByOrNull { abs(it - center) }
            }
        return if (activeIndex == null) {
            MediaFocusSnapshot(0L, 0L, fast)
        } else {
            var next = 0L
            for (idx in (activeIndex + 1) until clips.size) {
                if (clips[idx].isVideo) {
                    next = clips[idx].id
                    break
                }
            }
            MediaFocusSnapshot(clips[activeIndex].id, next, fast)
        }
    }
}

@Composable
internal fun MediaBrowserScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
) {
    val initialClipId = remember { buildMediaPage(0).items.first().id }
    val uiState =
        rememberSaveable(initialClipId, saver = MediaBrowserParts.uiStateSaver(initialClipId)) {
            MediaBrowserUiState(initialClipId)
        }
    val clips = remember(uiState.pages) { MediaClipList(uiState.pages.flatMap { buildMediaPage(it).items }) }
    val hosts = MediaBrowserParts.rememberHostStates(clips, uiState)
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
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
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .showcasePreviewKeyDownHandler { key ->
                        MediaTvKeyOps.handleMediaKey(key, uiState) { audio.playClick(view) }
                    },
        ) {
            MediaPosterViewer(
                posterProvider = { uiState.resolvePoster(chrome.engine, clips, hosts) },
                coalescer = uiState.coalescer,
                seekVersionProvider = { uiState.seekVersion },
            )
            Box(modifier = Modifier.weight(1f).fillMaxWidth().trackMediaTouchDragging(uiState)) {
                MediaCatalogBody(
                    chrome = chrome,
                    clips = clips,
                    uiState = uiState,
                    hosts = hosts,
                    onSelectClip = uiState::selectClip,
                    onRetry = { callbacks.onSelectLoadState(FeedLoadState.READY) },
                )
            }
        }
    }
}

private fun Modifier.trackMediaTouchDragging(uiState: MediaBrowserUiState): Modifier =
    pointerInput(uiState) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.pressed) uiState.isTouchDragging = true
            try {
                while (currentEvent.changes.any { it.pressed }) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.none { it.pressed }) break
                }
            } finally {
                uiState.isTouchDragging = false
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
    MediaBrowserParts.PrefetchEffects(clips, hosts, uiState)
    MediaBrowserParts.ScrollFlushEffect(engine, hosts, uiState)
    MediaBrowserParts.VisibilityTrackingEffects(engine, clips, hosts, uiState)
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
            MediaNativeCatalog(
                clips = clips,
                selectedClipId = uiState.selectedClipId,
                hosts = hosts,
                isPausedProvider = { uiState.playbackPaused },
                onSelectClip = onSelectClip,
                onFocusClip = { clipId ->
                    if (uiState.explicitSelection && clipId != uiState.selectedClipId) {
                        uiState.explicitSelection = false
                    }
                },
            )
        }
        chrome.engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            MediaViewCatalog(clips, uiState, hosts.viewListController, onSelectClip)
        }
        else -> {
            MediaFoundationCatalog(
                clips = clips,
                selectedClipId = uiState.selectedClipId,
                foundationListState = hosts.foundationListState,
                isPausedProvider = { uiState.playbackPaused },
                onSelectClip = onSelectClip,
            )
        }
    }
}

@Composable
private fun MediaNativeCatalog(
    clips: MediaClipList,
    selectedClipId: Long,
    hosts: MediaHostStates,
    isPausedProvider: () -> Boolean,
    onSelectClip: (Long) -> Unit,
    onFocusClip: (Long) -> Unit,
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
                rowModifier = Modifier.parchmentPlaybackFocusTarget(hosts.focusState, index, clip.id),
                onFocused = { onFocusClip(clip.id) },
                badgeContent = { MediaNativeFocusBadge(clip, hosts.focusState, isPausedProvider) },
            )
        }
    }
}

@Composable
private fun MediaViewCatalog(
    clips: MediaClipList,
    uiState: MediaBrowserUiState,
    controller: ParchmentListController,
    onSelectClip: (Long) -> Unit,
) {
    val artworkCache = LocalCoastalArtworkCache.current
    val callbacks = remember(onSelectClip) { ParchmentItemCallbacks(onItemClick = { _, id -> onSelectClip(id) }) }
    val focus = uiState.resolveViewFocus(clips, controller)
    val specs =
        remember(clips, uiState.selectedClipId, focus, uiState.playbackPaused) {
            MediaBrowserParts.buildMediaViewSpecs(clips, uiState.selectedClipId, focus, uiState.playbackPaused)
        }
    val adapter = remember(artworkCache) { ShowcaseViewAdapter(specs, artworkCache = artworkCache) }
    SideEffect {
        adapter.rows = specs
    }
    ParchmentList(MEDIA_VIEW_ID, adapter, controller, Modifier.fillMaxSize(), callbacks)
}

@Immutable
private data class ViewBadgeStyle(
    val label: String,
    val fillHex: Long,
    val inkHex: Long,
    val borderHex: Long,
)

@Immutable
private object MediaTvKeyOps {
    fun handleMediaKey(
        key: Key,
        uiState: MediaBrowserUiState,
        onClickCue: () -> Unit,
    ): Boolean {
        val handled = handleTransportKey(key, uiState) || handlePageKey(key, uiState)
        if (handled) onClickCue()
        return handled
    }

    private fun handleTransportKey(
        key: Key,
        uiState: MediaBrowserUiState,
    ): Boolean =
        when (key) {
            Key.MediaPlayPause -> {
                uiState.playbackPaused = !uiState.playbackPaused
                true
            }
            Key.MediaPlay -> {
                uiState.playbackPaused = false
                true
            }
            Key.MediaPause -> {
                uiState.playbackPaused = true
                true
            }
            Key.MediaFastForward -> {
                applyCoalescedMediaSeek(uiState, SEEK_STEP_EARLY_MS)
                true
            }
            Key.MediaRewind -> {
                applyCoalescedMediaSeek(uiState, -SEEK_STEP_EARLY_MS)
                true
            }
            else -> false
        }

    private fun applyCoalescedMediaSeek(
        uiState: MediaBrowserUiState,
        deltaMs: Long,
    ) {
        val baseMs = uiState.coalescer.pendingPositionMs ?: uiState.coalescer.appliedPositionMs
        uiState.coalescer.requestSeek((baseMs + deltaMs).coerceAtLeast(0L))
        if (uiState.coalescer.flushAtRest()) uiState.seekVersion++
    }

    private fun handlePageKey(
        key: Key,
        uiState: MediaBrowserUiState,
    ): Boolean =
        when {
            ShowcaseTvKeys.isNextModeKey(key) -> {
                val next = ((uiState.pages.lastOrNull() ?: 0) + 1) % TOTAL_PAGES
                uiState.pages = (uiState.pages + next).takeLast(MAX_CACHED_PAGES)
                true
            }
            ShowcaseTvKeys.isPrevModeKey(key) -> {
                val prev = ((uiState.pages.firstOrNull() ?: 0) - 1).mod(TOTAL_PAGES)
                uiState.pages = (listOf(prev) + uiState.pages).take(MAX_CACHED_PAGES)
                true
            }
            else -> false
        }
}

@Immutable
private object MediaBrowserParts {
    fun uiStateSaver(initialClipId: Long): Saver<MediaBrowserUiState, Bundle> =
        Saver(
            save = { it.saveToBundle() },
            restore = { bundle -> MediaBrowserUiState(initialClipId).apply { restoreFromBundle(bundle) } },
        )

    @Composable
    fun rememberHostStates(
        clips: MediaClipList,
        uiState: MediaBrowserUiState,
    ): MediaHostStates {
        val listState = rememberParchmentState()
        val viewListController = rememberParchmentListController()
        val foundationListState = rememberLazyListState()
        val focusConfig =
            remember {
                ParchmentPlaybackFocusConfig(
                    minVisibleFraction = MEDIA_FOCUS_MIN_VISIBLE,
                    dwellMillis = MEDIA_FOCUS_DWELL_MS,
                )
            }
        val focusState =
            rememberParchmentPlaybackFocusState(listState, focusConfig) { idx, _ ->
                clips.items.getOrNull(idx)?.isVideo == true
            }
        val viewabilityConfig =
            remember {
                ParchmentViewabilityConfig(
                    minVisibleFraction = MEDIA_IMPRESSION_MIN_VISIBLE,
                    impressionDwellMillis = MEDIA_IMPRESSION_DWELL_MS,
                )
            }
        rememberParchmentViewabilityTracker(listState, viewabilityConfig) { event ->
            if (event.type == ParchmentViewabilityEventType.IMPRESSION_COMMITTED) uiState.impressions++
        }
        return remember(listState, viewListController, foundationListState, focusState) {
            MediaHostStates(listState, viewListController, foundationListState, focusState)
        }
    }

    @Composable
    fun PrefetchEffects(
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
                            val clip = clips.items.getOrNull(idx) ?: continue
                            artworkCache.prewarm(clip.artworkRes, clip.framing, thumbW, thumbH)
                        }
                    }
                }
            hosts.listState.prefetchConfig = ParchmentPrefetchConfig(PREFETCH_LOOKAHEAD, observer)
        }
        LaunchedEffect(hosts.viewListController) {
            configureViewMediaPrefetch(hosts.viewListController)
        }
    }

    @Composable
    fun ScrollFlushEffect(
        engine: ShowcaseEngine,
        hosts: MediaHostStates,
        uiState: MediaBrowserUiState,
    ) {
        LaunchedEffect(engine, hosts) {
            var wasScrolling = false
            snapshotFlow { isEngineScrolling(engine, hosts) }.collect { scrolling ->
                if (scrolling && uiState.isTouchDragging && uiState.explicitSelection) {
                    uiState.explicitSelection = false
                }
                if (wasScrolling && !scrolling && uiState.coalescer.flushAtRest()) uiState.seekVersion++
                wasScrolling = scrolling
            }
        }
    }

    @Composable
    fun VisibilityTrackingEffects(
        engine: ShowcaseEngine,
        clips: MediaClipList,
        hosts: MediaHostStates,
        uiState: MediaBrowserUiState,
    ) {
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

    fun buildMediaViewSpecs(
        clips: MediaClipList,
        selectedClipId: Long,
        focus: MediaFocusSnapshot,
        playbackPaused: Boolean,
    ): ViewRowSpecList =
        ViewRowSpecList(
            clips.items.map { clip ->
                val kind = resolveMediaRowBadgeKind(clip, focus.activeKey, focus.upcomingKey, playbackPaused)
                val style = resolveViewBadgeColors(kind)
                val subtitle =
                    if (clip.isVideo) "${clip.durationMs}ms · ${clip.subtitle}" else "Still · ${clip.subtitle}"
                ViewRowSpec(
                    id = clip.id,
                    label = clip.title,
                    aspectRatio = 1f,
                    tint = clip.tint,
                    selected = clip.id == selectedClipId,
                    subtitle = subtitle,
                    artworkRes = clip.artworkRes,
                    framing = clip.framing,
                    badge = style.label,
                    badgeFillHex = style.fillHex,
                    badgeInkHex = style.inkHex,
                    badgeBorderHex = style.borderHex,
                )
            },
        )

    private fun isEngineScrolling(
        engine: ShowcaseEngine,
        hosts: MediaHostStates,
    ): Boolean =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE -> hosts.listState.isScrollInProgress
            ShowcaseEngine.PARCHMENT_VIEW -> hosts.viewListController.scrollState != ScrollState.idle
            ShowcaseEngine.FOUNDATION -> hosts.foundationListState.isScrollInProgress
        }

    private fun resolveViewBadgeColors(kind: MediaRowBadgeKind): ViewBadgeStyle =
        when (kind) {
            MediaRowBadgeKind.PLAYING ->
                ViewBadgeStyle("PLAYING", COASTAL_ACCENT_HEX, COASTAL_CANVAS_HEX, COASTAL_ACCENT_HEX)
            MediaRowBadgeKind.PAUSED ->
                ViewBadgeStyle("PAUSED", COASTAL_RAISED_HEX, COASTAL_MUTED_HEX, COASTAL_OUTLINE_HEX)
            MediaRowBadgeKind.NEXT ->
                ViewBadgeStyle("NEXT", COASTAL_RAISED_HEX, COASTAL_GOLD_HEX, COASTAL_GOLD_HEX)
            MediaRowBadgeKind.READY ->
                ViewBadgeStyle("READY", COASTAL_RAISED_HEX, COASTAL_ACCENT_HEX, COASTAL_OUTLINE_HEX)
            MediaRowBadgeKind.STILL ->
                ViewBadgeStyle("STILL", COASTAL_CANVAS_HEX, COASTAL_MUTED_HEX, COASTAL_OUTLINE_HEX)
        }
}

@Composable
private fun MediaFoundationCatalog(
    clips: MediaClipList,
    selectedClipId: Long,
    foundationListState: LazyListState,
    isPausedProvider: () -> Boolean,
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
                    MediaSnapshotFocusBadge(clip, isPausedProvider) {
                        resolveFoundationFocusSnapshot(clips, foundationListState)
                    }
                },
            )
        }
    }
}
