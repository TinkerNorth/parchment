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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mobi.parchment.compose.ParchmentList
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
import mobi.parchment.compose.rememberShelfStateStore

private const val PREFETCH_LOOKAHEAD: Int = 3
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
private class MediaBrowserUiState(
    initialClipId: Long,
) {
    var pages: List<Int> by mutableStateOf(listOf(0))
    var offlineCache: Boolean by mutableStateOf(false)
    var selectedClipId: Long by mutableLongStateOf(initialClipId)
    var prefetchEvents: Int by mutableIntStateOf(0)
    var seekVersion: Int by mutableIntStateOf(0)
    var impressions: Int by mutableIntStateOf(0)
    val coalescer: ShowcaseSeekCoalescer = ShowcaseSeekCoalescer()
}

@Stable
private class MediaCatalogInput(
    val offlineCache: Boolean,
    val clips: List<MediaClip>,
    val selectedClipId: Long,
    val listState: ParchmentState,
    val focusState: ParchmentPlaybackFocusState,
)

@Composable
internal fun MediaBrowserScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    val uiState = remember { MediaBrowserUiState(buildMediaPage(0).first().id) }
    val listState = rememberParchmentState()
    val focusConfig = remember { ParchmentPlaybackFocusConfig(dwellMillis = 0L) }
    val focusState = rememberParchmentPlaybackFocusState(listState, focusConfig)
    val viewabilityConfig = remember { ParchmentViewabilityConfig(impressionDwellMillis = 0L) }
    rememberParchmentViewabilityTracker(listState, viewabilityConfig) { event ->
        if (event.type == ParchmentViewabilityEventType.IMPRESSION_COMMITTED) {
            uiState.impressions++
        }
    }

    LaunchedEffect(listState) {
        val observer = ParchmentWorkingRangeObserver { _, _, _ -> uiState.prefetchEvents++ }
        listState.prefetchConfig = ParchmentPrefetchConfig(PREFETCH_LOOKAHEAD, observer)
    }

    val clips = remember(uiState.pages) { uiState.pages.flatMap { buildMediaPage(it) } }
    val activeClip = clips.firstOrNull { it.id == uiState.selectedClipId } ?: clips.firstOrNull()
    val status =
        "g5:${engine.code} pages=${uiState.pages.joinToString(",")} clips=${clips.size} " +
            "offline=${uiState.offlineCache} gen=${uiState.coalescer.sourceGeneration} " +
            "pos=${uiState.coalescer.appliedPositionMs} drop=${uiState.coalescer.droppedCount} " +
            "pf=${uiState.prefetchEvents} sv=${uiState.seekVersion} " +
            "focus=${focusState.activePlaybackKey ?: 0L} " +
            "next=${focusState.upcomingPlaybackKey ?: 0L} imp=${uiState.impressions}"
    val catalog = MediaCatalogInput(uiState.offlineCache, clips, activeClip?.id ?: 0L, listState, focusState)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = status, tag = "g5:status")
        MediaToolbar(uiState.offlineCache) { action -> applyMediaAction(uiState, action, onLoadStateChange) }
        MediaPosterViewer(activeClip, uiState.coalescer, uiState.seekVersion, focusState.isScrollingTooFast)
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
                .height(POSTER_HEIGHT_DP.dp)
                .clip(shape)
                .background(bg)
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_ACCENT), shape)
                .padding(SHOWCASE_GAP_SM_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(text = "Poster Viewer: $title (gen=${coalescer.sourceGeneration})", style = ShowcaseTitleStyle)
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
            LazyParchmentList(Modifier.fillMaxSize(), catalog.listState, spacing = SHOWCASE_GAP_XS_DP.dp) {
                items(count = clips.size, key = { clips[it].id }) { index ->
                    val clip = clips[index]
                    val isPlaying by
                        remember(catalog.focusState, clip.id) {
                            derivedStateOf { catalog.focusState.activePlaybackKey == clip.id }
                        }
                    val isNext by
                        remember(catalog.focusState, clip.id) {
                            derivedStateOf { catalog.focusState.upcomingPlaybackKey == clip.id }
                        }
                    MediaClipRow(clip, clip.id == catalog.selectedClipId, isPlaying, isNext) {
                        onSelectClip(clip.id)
                    }
                }
            }
        }
        engine == ShowcaseEngine.PARCHMENT_VIEW -> {
            val store = rememberShelfStateStore()
            val adapter =
                remember(clips) {
                    val specs = clips.map { ViewRowSpec(it.id, "${it.title} (${it.durationMs}ms)", 1f, it.tint) }
                    ShowcaseViewAdapter(specs)
                }
            ParchmentList(MEDIA_VIEW_ID, adapter, store, Modifier.fillMaxSize())
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            ) {
                items(items = clips, key = { it.id }) { clip ->
                    MediaClipRow(clip, clip.id == catalog.selectedClipId, isPlaying = false, isNext = false) {
                        onSelectClip(clip.id)
                    }
                }
            }
        }
    }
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
    val borderWidth = if (isPlaying) PLAYING_BORDER_DP.dp else SHOWCASE_BORDER_DP.dp
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(CLIP_ROW_HEIGHT_DP.dp)
                .clip(shape)
                .background(Color(clip.tint))
                .border(borderWidth, borderColor, shape)
                .clickable(onClick = onClick)
                .padding(SHOWCASE_GAP_SM_DP.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = "${clip.title} • ${clip.durationMs}ms", style = ShowcaseBodyStyle)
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
