// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.media

import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.data.MediaClipList
import mobi.parchment.showcase.data.buildMediaPage
import mobi.parchment.showcase.data.restoreMediaState
import mobi.parchment.showcase.data.toBundle
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.stages.MediaBrowserState
import mobi.parchment.showcase.domain.stages.MediaFocusSnapshot
import mobi.parchment.showcase.domain.stages.MediaToolbarAction
import mobi.parchment.showcase.ui.kit.CoastalEmptyState
import mobi.parchment.showcase.ui.kit.CoastalErrorState
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.MediaSession
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeCallbacks
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeState
import mobi.parchment.showcase.ui.kit.ShowcaseStageScaffold
import mobi.parchment.showcase.ui.kit.ShowcaseTvKeys
import mobi.parchment.showcase.ui.kit.showcasePreviewKeyDownHandler
import mobi.parchment.showcase.ui.viewhost.MediaViewCatalog

private const val MIN_CATALOG_HEIGHT_DP = 146
private const val POSTER_HEIGHT_DP = 164

@Composable
internal fun MediaBrowserScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
) {
    val session = rememberMediaSession()
    val pages = session.state.pages
    val clips = remember(pages) { MediaClipList(pages.indices.flatMap { buildMediaPage(it).items }) }
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "g5:status",
        statusProvider = { mediaStatus(session, chrome.engine, clips.size) },
        controlsContent = {
            MediaControlsSection(session.state.offlineCache) { action ->
                if (action == MediaToolbarAction.SIMULATE_ERROR) {
                    callbacks.onSelectLoadState(FeedLoadState.ERROR)
                } else {
                    session.apply(action)
                }
            }
        },
    ) {
        val density = LocalDensity.current
        val minHeight =
            with(density) {
                (POSTER_HEIGHT_DP.dp + MIN_CATALOG_HEIGHT_DP.dp * fontScale.coerceAtLeast(1f)).roundToPx()
            }
        var stageHeight by remember { mutableIntStateOf(0) }
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { stageHeight = it.height }
                    .showcasePreviewKeyDownHandler { key ->
                        val action = mediaShortcut(key)
                        if (action != null) {
                            session.apply(action)
                            audio.playClick(view)
                        }
                        action != null
                    },
        ) {
            if (stageHeight >= minHeight) {
                MediaPosterViewer(
                    posterProvider = { mediaPoster(session, clips) },
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                MediaCatalog(chrome, clips, session) { callbacks.onSelectLoadState(FeedLoadState.READY) }
            }
        }
    }
}

@Composable
private fun MediaCatalog(
    chrome: ShowcaseStageChromeState,
    clips: MediaClipList,
    session: MediaSession,
    onRetry: () -> Unit,
) {
    val states = rememberSaveableStateHolder()
    when {
        chrome.loadState == FeedLoadState.ERROR && !session.state.offlineCache ->
            CoastalErrorState(message = "Remote media page failed. Retry or enable offline cache.", onRetry = onRetry)
        chrome.loadState == FeedLoadState.EMPTY || clips.isEmpty() ->
            CoastalEmptyState(message = "No cached clips available.", onRestore = onRetry)
        else ->
            states.SaveableStateProvider(chrome.engine.code) {
                DisposableEffect(session) {
                    onDispose { session.playbackFocus(MediaFocusSnapshot()) }
                }
                when (chrome.engine) {
                    ShowcaseEngine.PARCHMENT_NATIVE -> MediaNativeCatalog(clips, session)
                    ShowcaseEngine.PARCHMENT_VIEW -> MediaViewCatalog(clips, session)
                    ShowcaseEngine.FOUNDATION -> MediaFoundationCatalog(clips, session)
                }
            }
    }
}

internal fun mediaShortcut(key: Key): MediaToolbarAction? =
    when {
        key == Key.MediaPlayPause -> MediaToolbarAction.TOGGLE_PLAYBACK
        key == Key.MediaPlay -> MediaToolbarAction.PLAY
        key == Key.MediaPause -> MediaToolbarAction.PAUSE
        key == Key.MediaFastForward -> MediaToolbarAction.FAST_FORWARD
        key == Key.MediaRewind -> MediaToolbarAction.REWIND
        ShowcaseTvKeys.isNextModeKey(key) -> MediaToolbarAction.NEXT_PAGE
        ShowcaseTvKeys.isPrevModeKey(key) -> MediaToolbarAction.PREVIOUS_PAGE
        else -> null
    }

internal fun mediaPoster(
    session: MediaSession,
    clips: MediaClipList,
): MediaPosterSnapshot {
    val state = session.state
    val focus = session.focus
    val selected = clips.items.firstOrNull { it.id == state.selectedClipId }
    val active = clips.items.firstOrNull { it.id == focus.activeKey }
    val explicit = if (state.explicitSelection) selected else null
    val clip = explicit ?: active ?: selected ?: clips.items.firstOrNull()
    return MediaPosterSnapshot(
        clip = clip,
        isFocused = active != null && !state.playbackPaused && clip?.isVideo == true,
        isScrollingFast = focus.isScrollingFast,
        seek = state.seek,
        seekVersion = state.seekVersion,
    )
}

internal fun mediaStatus(
    session: MediaSession,
    engine: ShowcaseEngine,
    clipCount: Int,
): String =
    with(session.state) {
        val focus = session.focus
        "g5:${engine.code} pages=${pages.indices.joinToString(",")} clips=$clipCount " +
            "offline=$offlineCache gen=${seek.sourceGeneration} " +
            "pos=${seek.appliedPositionMs} drop=${seek.droppedCount} " +
            "pf=$prefetchEvents sv=$seekVersion paused=$playbackPaused " +
            "focus=${focus.activeKey} next=${focus.upcomingKey} imp=$impressions"
    }

@Composable
private fun rememberMediaSession(): MediaSession {
    val firstId = remember { buildMediaPage(0)[0].id }
    return rememberSaveable(
        saver =
            Saver<MediaSession, Bundle>(
                save = { it.state.toBundle() },
                restore = { MediaSession(restoreMediaState(it, firstId)) },
            ),
    ) { MediaSession(MediaBrowserState(firstId)) }
}
