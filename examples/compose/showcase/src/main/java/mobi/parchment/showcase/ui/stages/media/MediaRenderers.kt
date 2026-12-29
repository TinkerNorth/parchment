// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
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
import mobi.parchment.showcase.data.MediaClipList
import mobi.parchment.showcase.domain.stages.MediaFocusSnapshot
import mobi.parchment.showcase.domain.stages.mediaFocus
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.MediaScrollEffect
import mobi.parchment.showcase.ui.kit.MediaSession
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens

private const val PREFETCH_LOOKAHEAD = 3
private const val PREWARM_THUMB_W_DP = 96
private const val PREWARM_THUMB_H_DP = 76
private const val MEDIA_PARALLAX_SPEED = 0.84f
private const val MEDIA_PARALLAX_TRAVEL_PX = 24f
private const val MEDIA_FOCUS_MIN_VISIBLE = 0.5f
private const val MEDIA_FOCUS_DWELL_MS = 150L
private const val MEDIA_IMPRESSION_MIN_VISIBLE = 0.5f
private const val MEDIA_IMPRESSION_DWELL_MS = 600L

@Composable
internal fun MediaNativeCatalog(
    clips: MediaClipList,
    session: MediaSession,
) {
    val tokens = LocalCoastalTokens.current
    val state = rememberParchmentState()
    val config =
        remember {
            ParchmentPlaybackFocusConfig(
                minVisibleFraction = MEDIA_FOCUS_MIN_VISIBLE,
                dwellMillis = MEDIA_FOCUS_DWELL_MS,
            )
        }
    val focus =
        rememberParchmentPlaybackFocusState(state, config) { index, _ ->
            clips.items.getOrNull(index)?.isVideo == true
        }
    LaunchedEffect(focus, session) {
        snapshotFlow {
            MediaFocusSnapshot(
                activeKey = focus.activePlaybackKey ?: 0L,
                upcomingKey = focus.upcomingPlaybackKey ?: 0L,
                isScrollingFast = focus.isScrollingTooFast,
            )
        }.collect(session::playbackFocus)
    }
    NativeMediaTracking(state, session, clips)
    MediaScrollEffect(session) { state.isScrollInProgress }
    LazyParchmentList(
        modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
        state = state,
        contentPadding = PaddingValues(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        spacing = tokens.spacing.sm,
    ) {
        items(count = clips.size, key = { clips[it].id }) { index ->
            val clip = clips[index]
            MediaClipRow(
                clip = clip,
                selected = clip.id == session.state.selectedClipId,
                onClick = { session.select(clip.id) },
                modifier =
                    Modifier.parchmentImageParallax(
                        state = state,
                        itemIndex = index,
                        speed = MEDIA_PARALLAX_SPEED,
                        maxTravelPx = MEDIA_PARALLAX_TRAVEL_PX,
                    ),
                rowModifier = Modifier.parchmentPlaybackFocusTarget(focus, index, clip.id),
                onFocused = { session.focused(clip.id) },
                badgeContent = { MediaFocusBadge(clip, session) },
            )
        }
    }
}

@Composable
private fun NativeMediaTracking(
    state: ParchmentState,
    session: MediaSession,
    clips: MediaClipList,
) {
    val viewability =
        remember {
            ParchmentViewabilityConfig(
                minVisibleFraction = MEDIA_IMPRESSION_MIN_VISIBLE,
                impressionDwellMillis = MEDIA_IMPRESSION_DWELL_MS,
            )
        }
    rememberParchmentViewabilityTracker(state, viewability) { event ->
        if (event.type == ParchmentViewabilityEventType.IMPRESSION_COMMITTED) session.impression(event.key)
    }
    val artworkCache = LocalCoastalArtworkCache.current
    val density = LocalDensity.current
    DisposableEffect(state, clips, artworkCache, density, session) {
        val thumbW = with(density) { PREWARM_THUMB_W_DP.dp.roundToPx() }
        val thumbH = with(density) { PREWARM_THUMB_H_DP.dp.roundToPx() }
        val observer =
            ParchmentWorkingRangeObserver { entered, _, _ ->
                session.prefetch()
                for (index in entered) {
                    val clip = clips.items.getOrNull(index) ?: continue
                    artworkCache?.prewarm(clip.artworkRes, clip.framing, thumbW, thumbH)
                }
            }
        state.prefetchConfig = ParchmentPrefetchConfig(PREFETCH_LOOKAHEAD, observer)
        onDispose { state.prefetchConfig = ParchmentPrefetchConfig.Default }
    }
}

@Composable
internal fun MediaFoundationCatalog(
    clips: MediaClipList,
    session: MediaSession,
) {
    val tokens = LocalCoastalTokens.current
    val state = rememberLazyListState()
    MediaScrollEffect(session) { state.isScrollInProgress }
    LaunchedEffect(session, clips, state) {
        snapshotFlow {
            val visible = state.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull()?.index ?: 0
            val last = visible.lastOrNull()?.index ?: -1
            first..last
        }.collect { visible ->
            session.visibleRange(clips, visible)
            val focus = mediaFocus(visible, clips.size, { clips[it].isVideo }, { clips[it].id })
            session.playbackFocus(focus)
        }
    }
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
    ) {
        items(items = clips.items, key = { it.id }) { clip ->
            MediaClipRow(
                clip = clip,
                selected = clip.id == session.state.selectedClipId,
                onClick = { session.select(clip.id) },
                onFocused = { session.focused(clip.id) },
                badgeContent = { MediaFocusBadge(clip, session) },
            )
        }
    }
}
