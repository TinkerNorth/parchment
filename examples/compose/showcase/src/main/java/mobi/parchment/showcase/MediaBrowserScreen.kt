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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.rememberShelfStateStore

private const val PREFETCH_LOOKAHEAD: Int = 3
private const val MAX_CACHED_PAGES: Int = 2
private const val TOTAL_PAGES: Int = 4
private const val SEEK_STEP_EARLY_MS: Long = 15_000L
private const val SEEK_STEP_LATE_MS: Long = 30_000L
private const val MEDIA_VIEW_ID: Long = 550L
private const val POSTER_HEIGHT_DP: Int = 78
private const val CLIP_ROW_HEIGHT_DP: Int = 62

@Composable
internal fun MediaBrowserScreen(
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    var pages by remember { mutableStateOf(listOf(0)) }
    var offlineCache by remember { mutableStateOf(false) }
    var selectedClipId by remember { mutableLongStateOf(buildMediaPage(0).first().id) }
    var prefetchEvents by remember { mutableIntStateOf(0) }
    var seekVersion by remember { mutableIntStateOf(0) }
    val coalescer = remember { ShowcaseSeekCoalescer() }
    val listState = rememberParchmentState()

    LaunchedEffect(listState) {
        val observer = ParchmentWorkingRangeObserver { _, _, _ -> prefetchEvents++ }
        listState.prefetchConfig = ParchmentPrefetchConfig(PREFETCH_LOOKAHEAD, observer)
    }

    val clips = remember(pages) { pages.flatMap { buildMediaPage(it) } }
    val activeClip = clips.firstOrNull { it.id == selectedClipId } ?: clips.firstOrNull()
    val status =
        "g5:${engine.code} pages=${pages.joinToString(",")} clips=${clips.size} " +
            "offline=$offlineCache gen=${coalescer.sourceGeneration} " +
            "pos=${coalescer.appliedPositionMs} drop=${coalescer.droppedCount} " +
            "pf=$prefetchEvents sv=$seekVersion"
    val requestSeek: (Long) -> Unit = { ms ->
        coalescer.requestSeek(ms)
        seekVersion++
    }
    val replaceSource: () -> Unit = {
        coalescer.replaceSource()
        seekVersion++
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp)) {
        ShowcaseStatusBar(status = status, tag = "g5:status")
        MediaToolbar(
            offlineCache = offlineCache,
            onLoadNextPage = {
                val next = ((pages.lastOrNull() ?: 0) + 1) % TOTAL_PAGES
                pages = (pages + next).takeLast(MAX_CACHED_PAGES)
            },
            onToggleOffline = { offlineCache = !offlineCache },
            onScrubEarly = { requestSeek(SEEK_STEP_EARLY_MS) },
            onScrubLate = { requestSeek(SEEK_STEP_LATE_MS) },
            onFlushSeek = { if (coalescer.flushAtRest()) seekVersion++ },
            onReplaceSource = replaceSource,
            onSimulateError = { onLoadStateChange(FeedLoadState.ERROR) },
        )
        MediaPosterViewer(activeClip, coalescer, seekVersion)
        MediaCatalogBody(
            engine,
            loadState,
            offlineCache,
            clips,
            activeClip?.id ?: 0L,
            listState,
            onSelectClip = { id ->
                selectedClipId = id
                replaceSource()
            },
            onRetry = { onLoadStateChange(FeedLoadState.READY) },
        )
    }
}

@Composable
private fun MediaToolbar(
    offlineCache: Boolean,
    onLoadNextPage: () -> Unit,
    onToggleOffline: () -> Unit,
    onScrubEarly: () -> Unit,
    onScrubLate: () -> Unit,
    onFlushSeek: () -> Unit,
    onReplaceSource: () -> Unit,
    onSimulateError: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        ShowcaseChip("Next Page", tag = "g5:next_page", onClick = onLoadNextPage)
        ShowcaseChip("Offline", selected = offlineCache, tag = "g5:offline", onClick = onToggleOffline)
        ShowcaseChip("Seek 15s", tag = "g5:seek_15", onClick = onScrubEarly)
        ShowcaseChip("Seek 30s", tag = "g5:seek_30", onClick = onScrubLate)
        ShowcaseChip("Flush Seek", tag = "g5:flush_seek", onClick = onFlushSeek)
        ShowcaseChip("Replace Src", tag = "g5:replace_src", onClick = onReplaceSource)
        ShowcaseChip("Error", tag = "g5:error", onClick = onSimulateError)
    }
}

@Composable
private fun MediaPosterViewer(
    clip: MediaClip?,
    coalescer: ShowcaseSeekCoalescer,
    seekVersion: Int,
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
        BasicText(text = "Poster Viewer: $title (gen=${coalescer.sourceGeneration})", style = ShowcaseTitleStyle)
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
    offlineCache: Boolean,
    clips: List<MediaClip>,
    selectedClipId: Long,
    listState: ParchmentState,
    onSelectClip: (Long) -> Unit,
    onRetry: () -> Unit,
) {
    when {
        loadState == FeedLoadState.ERROR && !offlineCache -> {
            ShowcaseErrorPanel(message = "Remote media page failed; retry or enable offline cache.", onRetry = onRetry)
        }
        loadState == FeedLoadState.EMPTY || clips.isEmpty() -> {
            ShowcaseEmptyPanel(message = "No cached clips available.", onRestore = onRetry)
        }
        engine == ShowcaseEngine.PARCHMENT_NATIVE -> {
            LazyParchmentList(Modifier.fillMaxSize(), listState, spacing = SHOWCASE_GAP_XS_DP.dp) {
                items(count = clips.size, key = { clips[it].id }) { index ->
                    val clip = clips[index]
                    MediaClipRow(clip, clip.id == selectedClipId) { onSelectClip(clip.id) }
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
                    MediaClipRow(clip, clip.id == selectedClipId) { onSelectClip(clip.id) }
                }
            }
        }
    }
}

@Composable
private fun MediaClipRow(
    clip: MediaClip,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    val border = if (selected) Color(COLOR_ACCENT) else Color(COLOR_BORDER)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(CLIP_ROW_HEIGHT_DP.dp)
                .clip(shape)
                .background(Color(clip.tint))
                .border(SHOWCASE_BORDER_DP.dp, border, shape)
                .clickable(onClick = onClick)
                .padding(SHOWCASE_GAP_SM_DP.dp),
    ) {
        BasicText(text = "${clip.title} • ${clip.durationMs}ms", style = ShowcaseBodyStyle)
    }
}
