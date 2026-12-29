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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.ParchmentHostPrefetchConfig
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import kotlin.math.abs

private const val POSTER_MIN_HEIGHT_DP: Int = 140
private const val POSTER_SCRIM_TOP_PAD_DP: Int = 36
private const val CLIP_THUMB_WIDTH_DP: Int = 96
private const val CLIP_THUMB_HEIGHT_DP: Int = 76
private const val CLIP_ROW_MIN_HEIGHT_DP: Int = 92
private const val SELECTED_BORDER_DP: Int = 2
private const val VIEW_PREFETCH_COUNT: Int = 2
private const val CLIP_MAX_TITLE_LINES: Int = 2

internal enum class MediaToolbarAction {
    NEXT_PAGE,
    TOGGLE_OFFLINE,
    SEEK_EARLY,
    SEEK_LATE,
    FLUSH_SEEK,
    REPLACE_SOURCE,
    SIMULATE_ERROR,
}

internal enum class MediaRowBadgeKind {
    PLAYING,
    PAUSED,
    NEXT,
    READY,
    STILL,
}

@Immutable
internal data class MediaFocusSnapshot(
    val activeKey: Long,
    val upcomingKey: Long,
    val isScrollingFast: Boolean,
)

@Immutable
internal data class MediaPosterSnapshot(
    val clip: MediaClip?,
    val isFocused: Boolean,
    val isScrollingFast: Boolean,
)

internal fun configureViewMediaPrefetch(controller: ParchmentListController) {
    controller.prefetchConfig = ParchmentHostPrefetchConfig(itemPrefetchCount = VIEW_PREFETCH_COUNT)
}

internal fun resolveFoundationFocusSnapshot(
    clips: MediaClipList,
    listState: LazyListState,
): MediaFocusSnapshot {
    val visible = listState.layoutInfo.visibleItemsInfo
    val centerOrdinal = visible.size / 2
    val activeEntry =
        visible
            .filter { info -> clips.items.getOrNull(info.index)?.isVideo == true }
            .minByOrNull { info -> abs(visible.indexOf(info) - centerOrdinal) }
    return if (activeEntry == null) {
        MediaFocusSnapshot(0L, 0L, false)
    } else {
        val activeIdx = activeEntry.index
        var nextId = 0L
        for (idx in (activeIdx + 1) until clips.size) {
            if (clips[idx].isVideo) {
                nextId = clips[idx].id
                break
            }
        }
        MediaFocusSnapshot(clips[activeIdx].id, nextId, false)
    }
}

internal fun resolveMediaRowBadgeKind(
    clip: MediaClip,
    activeKey: Long?,
    upcomingKey: Long?,
    isPaused: Boolean = false,
): MediaRowBadgeKind =
    when {
        !clip.isVideo -> MediaRowBadgeKind.STILL
        clip.id == activeKey -> if (isPaused) MediaRowBadgeKind.PAUSED else MediaRowBadgeKind.PLAYING
        clip.id == upcomingKey -> MediaRowBadgeKind.NEXT
        else -> MediaRowBadgeKind.READY
    }

@Composable
internal fun MediaControlsSection(
    offlineCache: Boolean,
    onAction: (MediaToolbarAction) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
        BasicText(text = "SHORELINE MEDIA CONTROLS", style = typography.eyebrow)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            CoastalChip("Next Page", tag = "g5:next_page") { onAction(MediaToolbarAction.NEXT_PAGE) }
            CoastalChip("Offline", selected = offlineCache, tag = "g5:offline") {
                onAction(MediaToolbarAction.TOGGLE_OFFLINE)
            }
            CoastalChip("Seek 15s", tag = "g5:seek_15") { onAction(MediaToolbarAction.SEEK_EARLY) }
            CoastalChip("Seek 30s", tag = "g5:seek_30") { onAction(MediaToolbarAction.SEEK_LATE) }
            CoastalChip("Flush Seek", tag = "g5:flush_seek") { onAction(MediaToolbarAction.FLUSH_SEEK) }
            CoastalChip("Replace Src", tag = "g5:replace_src") { onAction(MediaToolbarAction.REPLACE_SOURCE) }
            CoastalChip("Error", tag = "g5:error") { onAction(MediaToolbarAction.SIMULATE_ERROR) }
        }
    }
}

@Composable
internal fun MediaPosterViewer(
    posterProvider: () -> MediaPosterSnapshot,
    coalescer: ShowcaseSeekCoalescer,
    seekVersionProvider: () -> Int,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val snapshot by remember(posterProvider) { derivedStateOf { posterProvider() } }
    val clip = snapshot.clip

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm)
                .heightIn(min = POSTER_MIN_HEIGHT_DP.dp)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card),
    ) {
        if (clip != null) {
            CoastalArtworkCanvas(
                resId = clip.artworkRes,
                framing = clip.framing,
                modifier = Modifier.matchParentSize(),
            )
        }
        MediaChromeParts.LivePosterBadge(
            isFocused = snapshot.isFocused,
            isScrollingFast = snapshot.isScrollingFast,
            modifier = Modifier.align(Alignment.TopEnd).padding(tokens.spacing.sm),
        )
        MediaChromeParts.PosterOverlay(
            clip = clip,
            coalescer = coalescer,
            seekVersionProvider = seekVersionProvider,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
        )
    }
}

@Composable
internal fun MediaClipRow(
    clip: MediaClip,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rowModifier: Modifier = Modifier,
    onFocused: (() -> Unit)? = null,
    badgeContent: @Composable () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    val borderColor = if (selected) tokens.colors.ink.gold else tokens.colors.surfaces.outline
    val borderWidth = if (selected) SELECTED_BORDER_DP.dp else SHOWCASE_BORDER_DP.dp

    Row(
        modifier =
            rowModifier
                .fillMaxWidth()
                .heightIn(min = CLIP_ROW_MIN_HEIGHT_DP.dp)
                .coastalTvFocusable(cornerRadius = tokens.spacing.cardRadius, onFocused = onFocused)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(borderWidth, borderColor, shapes.card)
                .semantics { testTag = "g5:clip_${clip.id}" }
                .clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                }.padding(tokens.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaChromeParts.ClipThumbnail(clip = clip, modifier = modifier)
        MediaChromeParts.ClipMetadataColumn(clip = clip, modifier = Modifier.weight(1f))
        badgeContent()
    }
}

@Composable
internal fun MediaNativeFocusBadge(
    clip: MediaClip,
    focusState: ParchmentPlaybackFocusState,
    isPausedProvider: () -> Boolean = { false },
) {
    val kind by
        remember(focusState, clip.id, clip.isVideo, isPausedProvider) {
            derivedStateOf {
                resolveMediaRowBadgeKind(
                    clip = clip,
                    activeKey = focusState.activePlaybackKey,
                    upcomingKey = focusState.upcomingPlaybackKey,
                    isPaused = isPausedProvider(),
                )
            }
        }
    MediaChromeParts.RowStatusBadge(kind = kind)
}

@Composable
internal fun MediaSnapshotFocusBadge(
    clip: MediaClip,
    isPausedProvider: () -> Boolean = { false },
    focusProvider: () -> MediaFocusSnapshot,
) {
    val kind by
        remember(focusProvider, clip.id, clip.isVideo, isPausedProvider) {
            derivedStateOf {
                val snapshot = focusProvider()
                resolveMediaRowBadgeKind(clip, snapshot.activeKey, snapshot.upcomingKey, isPausedProvider())
            }
        }
    MediaChromeParts.RowStatusBadge(kind = kind)
}

@Immutable
private object MediaChromeParts {
    @Composable
    fun ClipThumbnail(
        clip: MediaClip,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        val shapes = LocalCoastalShapes.current
        Box(
            modifier =
                Modifier
                    .width(CLIP_THUMB_WIDTH_DP.dp)
                    .height(CLIP_THUMB_HEIGHT_DP.dp)
                    .clip(shapes.thumbnail)
                    .background(tokens.colors.surfaces.raised),
        ) {
            CoastalArtworkCanvas(
                resId = clip.artworkRes,
                framing = clip.framing,
                modifier = Modifier.matchParentSize().then(modifier),
            )
        }
    }

    @Composable
    fun ClipMetadataColumn(
        clip: MediaClip,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs)) {
            BasicText(
                text = clip.title,
                style = typography.cardTitle,
                maxLines = CLIP_MAX_TITLE_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = if (clip.isVideo) "${clip.durationMs}ms · ${clip.subtitle}" else "Still · ${clip.subtitle}",
                style = typography.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    fun LivePosterBadge(
        isFocused: Boolean,
        isScrollingFast: Boolean,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        when {
            isScrollingFast ->
                CoastalBadgePill(
                    label = "FAST SCROLL",
                    modifier = modifier,
                    background = tokens.colors.semantic.errorSurface,
                    textColor = tokens.colors.semantic.errorInk,
                    borderColor = tokens.colors.semantic.errorInk,
                )
            isFocused ->
                CoastalBadgePill(
                    label = "PLAYING",
                    modifier = modifier,
                    background = tokens.colors.ink.accent,
                    textColor = tokens.colors.ink.onAccent,
                    borderColor = tokens.colors.ink.accent,
                )
            else ->
                CoastalBadgePill(
                    label = "PAUSED",
                    modifier = modifier,
                    background = tokens.colors.surfaces.raised,
                    textColor = tokens.colors.ink.muted,
                    borderColor = tokens.colors.surfaces.outline,
                )
        }
    }

    @Composable
    fun PosterOverlay(
        clip: MediaClip?,
        coalescer: ShowcaseSeekCoalescer,
        seekVersionProvider: () -> Int,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val seekVersion by remember(seekVersionProvider) { derivedStateOf { seekVersionProvider() } }
        val pendingText = coalescer.pendingPositionMs?.let { "${it}ms" } ?: "none"
        val title = clip?.title ?: "No clip"
        val subtitle = clip?.subtitle ?: "Coastal shoreline feed"

        Column(
            modifier =
                modifier
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.md,
                        top = POSTER_SCRIM_TOP_PAD_DP.dp,
                        end = tokens.spacing.md,
                        bottom = tokens.spacing.md,
                    ),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            BasicText(
                text = "$title · gen=${coalescer.sourceGeneration}",
                style = typography.cardTitle.copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = subtitle,
                style = typography.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text =
                    "TC ${coalescer.appliedPositionMs}ms · pending=$pendingText · " +
                        "applied=${coalescer.appliedCount} · drop=${coalescer.droppedCount} · v$seekVersion",
                style = typography.monoBadge.copy(color = tokens.colors.ink.gold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    fun RowStatusBadge(kind: MediaRowBadgeKind) {
        val tokens = LocalCoastalTokens.current
        when (kind) {
            MediaRowBadgeKind.PLAYING ->
                CoastalBadgePill(
                    label = "PLAYING",
                    background = tokens.colors.ink.accent,
                    textColor = tokens.colors.ink.onAccent,
                    borderColor = tokens.colors.ink.accent,
                )
            MediaRowBadgeKind.PAUSED ->
                CoastalBadgePill(
                    label = "PAUSED",
                    background = tokens.colors.surfaces.raised,
                    textColor = tokens.colors.ink.muted,
                    borderColor = tokens.colors.surfaces.outline,
                )
            MediaRowBadgeKind.NEXT ->
                CoastalBadgePill(
                    label = "NEXT",
                    background = tokens.colors.surfaces.raised,
                    textColor = tokens.colors.ink.gold,
                    borderColor = tokens.colors.ink.gold,
                )
            MediaRowBadgeKind.READY ->
                CoastalBadgePill(
                    label = "READY",
                    background = tokens.colors.surfaces.raised,
                    textColor = tokens.colors.ink.accent,
                    borderColor = tokens.colors.surfaces.outline,
                )
            MediaRowBadgeKind.STILL ->
                CoastalBadgePill(
                    label = "STILL",
                    background = tokens.colors.surfaces.canvas,
                    textColor = tokens.colors.ink.muted,
                    borderColor = tokens.colors.surfaces.outline,
                )
        }
    }
}
