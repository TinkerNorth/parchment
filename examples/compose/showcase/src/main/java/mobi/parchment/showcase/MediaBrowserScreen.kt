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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.compose.ParchmentPrefetchConfig as ViewParchmentPrefetchConfig

private const val PREFETCH_LOOKAHEAD: Int = 3
private const val VIEW_PREFETCH_COUNT: Int = 2
private const val MAX_CACHED_PAGES: Int = 2
private const val TOTAL_PAGES: Int = 4
private const val SEEK_STEP_EARLY_MS: Long = 15_000L
private const val SEEK_STEP_LATE_MS: Long = 30_000L
private const val MEDIA_VIEW_ID: Long = 550L
private const val POSTER_HEIGHT_DP: Int = 78
private const val CLIP_ROW_HEIGHT_DP: Int = 62
private const val PLAYING_BORDER_DP: Int = 2
private const val BADGE_CORNER_DP: Int = 6
private const val BADGE_PAD_H_DP: Int = 8
private const val BADGE_PAD_V_DP: Int = 3
private const val BADGE_FONT_SP: Int = 11
private const val HALF_DIVISOR: Int = 2

private enum class MediaToolbarAction {
    NEXT_PAGE,
    TOGGLE_OFFLINE,
    SEEK_EARLY,
    SEEK_LATE,
    FLUSH_SEEK,
    REPLACE_SOURCE,
    SIMULATE_ERROR,
}

@Stable
private class MediaEngineMetrics(
    val activeFocusKey: Long,
    val upcomingFocusKey: Long,
    val prefetchEvents: Int,
    val impressions: Int,
    val isScrollingFast: Boolean,
)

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

    fun resolveMetrics(
        engine: ShowcaseEngine,
        clips: List<MediaClip>,
        hosts: MediaHostStates,
        foundationFocus: Pair<Long, Long>,
    ): MediaEngineMetrics =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE ->
                MediaEngineMetrics(
                    activeFocusKey = hosts.focusState.activePlaybackKey ?: 0L,
                    upcomingFocusKey = hosts.focusState.upcomingPlaybackKey ?: 0L,
                    prefetchEvents = prefetchEvents,
                    impressions = impressions,
                    isScrollingFast = hosts.focusState.isScrollingTooFast,
                )
            ShowcaseEngine.PARCHMENT_VIEW -> {
                val pair = resolveViewFocusPair(clips, hosts.viewListController)
                MediaEngineMetrics(
                    activeFocusKey = pair.first,
                    upcomingFocusKey = pair.second,
                    prefetchEvents = viewPrefetchEvents,
                    impressions = viewImpressions,
                    isScrollingFast = hosts.viewListController.scrollState == ScrollState.settling,
                )
            }
            ShowcaseEngine.FOUNDATION ->
                MediaEngineMetrics(
                    activeFocusKey = foundationFocus.first,
                    upcomingFocusKey = foundationFocus.second,
                    prefetchEvents = foundationPrefetchEvents,
                    impressions = foundationImpressions,
                    isScrollingFast = false,
                )
        }

    fun formatStatus(
        engine: ShowcaseEngine,
        clipCount: Int,
        metrics: MediaEngineMetrics,
    ): String =
        "g5:${engine.code} pages=${pages.joinToString(",")} clips=$clipCount " +
            "offline=$offlineCache gen=${coalescer.sourceGeneration} " +
            "pos=${coalescer.appliedPositionMs} drop=${coalescer.droppedCount} " +
            "pf=${metrics.prefetchEvents} sv=$seekVersion " +
            "focus=${metrics.activeFocusKey} next=${metrics.upcomingFocusKey} imp=${metrics.impressions}"

    fun recordViewRange(
        clips: List<MediaClip>,
        first: Int,
        last: Int,
    ) {
        if (first !in clips.indices) return
        val end = last.coerceIn(first, clips.lastIndex)
        viewPrefetchEvents++
        for (idx in first..end) {
            seenViewClipIds += clips[idx].id
        }
        viewImpressions = seenViewClipIds.size
    }

    fun recordFoundationIndices(
        clips: List<MediaClip>,
        visibleIndices: List<Int>,
    ) {
        if (visibleIndices.isEmpty()) return
        foundationPrefetchEvents++
        for (idx in visibleIndices) {
            if (idx in clips.indices) {
                seenFoundationClipIds += clips[idx].id
            }
        }
        foundationImpressions = seenFoundationClipIds.size
    }

    private fun resolveViewFocusPair(
        clips: List<MediaClip>,
        controller: ParchmentListController,
    ): Pair<Long, Long> {
        val first = controller.firstVisiblePosition
        return if (first !in clips.indices) {
            0L to 0L
        } else {
            val last = controller.lastVisiblePosition.coerceIn(first, clips.lastIndex)
            val center = (first + last) / HALF_DIVISOR
            clips[center].id to (clips.getOrNull(center + 1)?.id ?: 0L)
        }
    }
}

@Stable
private class MediaCatalogInput(
    val offlineCache: Boolean,
    val clips: List<MediaClip>,
    val selectedClipId: Long,
    val hosts: MediaHostStates,
    val metrics: MediaEngineMetrics,
)

@Composable
internal fun MediaBrowserScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    val uiState = remember { MediaBrowserUiState(buildMediaPage(0).first().id) }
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
    val clips = remember(uiState.pages) { uiState.pages.flatMap { buildMediaPage(it) } }
    MediaMetricsEffects(engine, clips, hosts, uiState)
    val foundationFocus by
        remember(foundationListState, clips) {
            derivedStateOf { resolveFoundationFocusPair(clips, foundationListState) }
        }
    val metrics = uiState.resolveMetrics(engine, clips, hosts, foundationFocus)
    val activeClip = clips.firstOrNull { it.id == uiState.selectedClipId } ?: clips.firstOrNull()
    val status = uiState.formatStatus(engine, clips.size, metrics)
    val catalog = MediaCatalogInput(uiState.offlineCache, clips, activeClip?.id ?: 0L, hosts, metrics)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = status, tag = "g5:status")
        MediaToolbar(uiState.offlineCache) { action -> applyMediaAction(uiState, action, onLoadStateChange) }
        MediaPosterViewer(activeClip, uiState.coalescer, uiState.seekVersion, metrics.isScrollingFast)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MediaCatalogBody(
                engine = engine,
                loadState = loadState,
                catalog = catalog,
                onSelectClip = { id ->
                    uiState.selectedClipId = id
                    uiState.coalescer.replaceSource()
                    uiState.seekVersion++
                },
                onRetry = { onLoadStateChange(FeedLoadState.READY) },
            )
        }
    }
}

@Composable
private fun MediaMetricsEffects(
    engine: ShowcaseEngine,
    clips: List<MediaClip>,
    hosts: MediaHostStates,
    uiState: MediaBrowserUiState,
) {
    LaunchedEffect(hosts.listState) {
        val observer = ParchmentWorkingRangeObserver { _, _, _ -> uiState.prefetchEvents++ }
        hosts.listState.prefetchConfig = ParchmentPrefetchConfig(PREFETCH_LOOKAHEAD, observer)
    }
    LaunchedEffect(hosts.viewListController) {
        hosts.viewListController.prefetchConfig = ViewParchmentPrefetchConfig(itemPrefetchCount = VIEW_PREFETCH_COUNT)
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

private fun resolveFoundationFocusPair(
    clips: List<MediaClip>,
    listState: LazyListState,
): Pair<Long, Long> {
    val visible = listState.layoutInfo.visibleItemsInfo
    return if (visible.isEmpty()) {
        0L to 0L
    } else {
        val centerIndex = visible[visible.size / HALF_DIVISOR].index
        val focusId = clips.getOrNull(centerIndex)?.id ?: 0L
        val nextId = clips.getOrNull(centerIndex + 1)?.id ?: 0L
        focusId to nextId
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
private fun MediaToolbar(
    offlineCache: Boolean,
    onAction: (MediaToolbarAction) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        ShowcaseChip("Next Page", tag = "g5:next_page") { onAction(MediaToolbarAction.NEXT_PAGE) }
        ShowcaseChip("Offline", selected = offlineCache, tag = "g5:offline") {
            onAction(MediaToolbarAction.TOGGLE_OFFLINE)
        }
        ShowcaseChip("Seek 15s", tag = "g5:seek_15") { onAction(MediaToolbarAction.SEEK_EARLY) }
        ShowcaseChip("Seek 30s", tag = "g5:seek_30") { onAction(MediaToolbarAction.SEEK_LATE) }
        ShowcaseChip("Flush Seek", tag = "g5:flush_seek") { onAction(MediaToolbarAction.FLUSH_SEEK) }
        ShowcaseChip("Replace Src", tag = "g5:replace_src") { onAction(MediaToolbarAction.REPLACE_SOURCE) }
        ShowcaseChip("Error", tag = "g5:error") { onAction(MediaToolbarAction.SIMULATE_ERROR) }
    }
}

@Composable
private fun MediaPosterViewer(
    clip: MediaClip?,
    coalescer: ShowcaseSeekCoalescer,
    seekVersion: Int,
    isScrollingTooFast: Boolean,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    val bg = Color(clip?.tint ?: COLOR_SURFACE_ALT)
    val title = clip?.title ?: "No clip"
    val pendingText = coalescer.pendingPositionMs?.let { "${it}ms" } ?: "none"
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = POSTER_HEIGHT_DP.dp)
                .clip(shape)
                .background(bg)
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_ACCENT), shape)
                .padding(SHOWCASE_GAP_SM_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = "Poster Viewer: $title (gen=${coalescer.sourceGeneration})",
                style = ShowcaseTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isScrollingTooFast) {
                MediaClipBadge("FAST SCROLL", Color(COLOR_ERROR_BG), Color(COLOR_ERROR_INK))
            }
        }
        BasicText(
            text =
                "Timecode ${coalescer.appliedPositionMs}ms • pending=$pendingText • " +
                    "applied=${coalescer.appliedCount} • dropped=${coalescer.droppedCount} • v$seekVersion",
            style = ShowcaseMutedStyle,
        )
    }
}

@Composable
private fun MediaCatalogBody(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    catalog: MediaCatalogInput,
    onSelectClip: (Long) -> Unit,
    onRetry: () -> Unit,
) {
    val clips = catalog.clips
    when {
        loadState == FeedLoadState.ERROR && !catalog.offlineCache -> {
            ShowcaseErrorPanel(message = "Remote media page failed; retry or enable offline cache.", onRetry = onRetry)
        }
        loadState == FeedLoadState.EMPTY || clips.isEmpty() -> {
            ShowcaseEmptyPanel(message = "No cached clips available.", onRestore = onRetry)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            LazyParchmentList(Modifier.fillMaxSize(), catalog.hosts.listState, spacing = SHOWCASE_GAP_XS_DP.dp) {
                items(count = clips.size, key = { clips[it].id }) { index ->
                    val clip = clips[index]
                    val focus = catalog.hosts.focusState
                    val isPlaying by remember(focus, clip.id) { derivedStateOf { focus.activePlaybackKey == clip.id } }
                    val isNext by remember(focus, clip.id) { derivedStateOf { focus.upcomingPlaybackKey == clip.id } }
                    MediaClipRow(clip, clip.id == catalog.selectedClipId, isPlaying, isNext) { onSelectClip(clip.id) }
                }
            }
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            MediaViewCatalog(clips, catalog.selectedClipId, catalog.hosts.viewListController, onSelectClip)
        }
        else -> {
            LazyColumn(
                state = catalog.hosts.foundationListState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            ) {
                items(items = clips, key = { it.id }) { clip ->
                    MediaClipRow(
                        clip = clip,
                        selected = clip.id == catalog.selectedClipId,
                        isPlaying = clip.id == catalog.metrics.activeFocusKey,
                        isNext = clip.id == catalog.metrics.upcomingFocusKey,
                    ) {
                        onSelectClip(clip.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaViewCatalog(
    clips: List<MediaClip>,
    selectedClipId: Long,
    controller: ParchmentListController,
    onSelectClip: (Long) -> Unit,
) {
    val callbacks = remember(onSelectClip) { ParchmentItemCallbacks(onItemClick = { _, id -> onSelectClip(id) }) }
    val adapter =
        remember(clips, selectedClipId) {
            val specs =
                clips.map { clip ->
                    ViewRowSpec(
                        id = clip.id,
                        label = "${clip.title} (${clip.durationMs}ms)",
                        aspectRatio = 1f,
                        tint = clip.tint,
                        selected = clip.id == selectedClipId,
                    )
                }
            ShowcaseViewAdapter(specs)
        }
    ParchmentList(MEDIA_VIEW_ID, adapter, controller, Modifier.fillMaxSize(), callbacks)
}

@Composable
private fun MediaClipRow(
    clip: MediaClip,
    selected: Boolean,
    isPlaying: Boolean,
    isNext: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    val borderColor = if (isPlaying || selected) Color(COLOR_ACCENT) else Color(COLOR_BORDER)
    val borderWidth = if (isPlaying || selected) PLAYING_BORDER_DP.dp else SHOWCASE_BORDER_DP.dp
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = CLIP_ROW_HEIGHT_DP.dp)
                .clip(shape)
                .background(Color(clip.tint))
                .border(borderWidth, borderColor, shape)
                .clickable(onClick = onClick)
                .padding(SHOWCASE_GAP_SM_DP.dp),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = "${clip.title} • ${clip.durationMs}ms",
            style = ShowcaseBodyStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        when {
            isPlaying -> MediaClipBadge("PLAYING", Color(COLOR_ACCENT), Color(COLOR_SURFACE))
            isNext -> MediaClipBadge("NEXT", Color(COLOR_ACCENT_SOFT), Color(COLOR_ACCENT))
        }
    }
}

@Composable
private fun MediaClipBadge(
    label: String,
    background: Color,
    textColor: Color,
) {
    val shape = RoundedCornerShape(BADGE_CORNER_DP.dp)
    Box(
        modifier =
            Modifier
                .clip(shape)
                .background(background)
                .padding(horizontal = BADGE_PAD_H_DP.dp, vertical = BADGE_PAD_V_DP.dp),
    ) {
        BasicText(
            text = label,
            style = TextStyle(color = textColor, fontSize = BADGE_FONT_SP.sp, fontWeight = FontWeight.Bold),
        )
    }
}
