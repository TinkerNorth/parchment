// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.travel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.showcase.data.TravelNote
import mobi.parchment.showcase.data.TravelNoteList
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.CoastalChip
import mobi.parchment.showcase.ui.kit.CoastalWrapRow
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_BORDER_ALPHA
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_CORNER_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_MARGIN_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_MAX_OBS_W_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_PAD_BOTTOM_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_PAD_END_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_PAD_START_DP
import mobi.parchment.showcase.ui.theme.ATLAS_NOTE_PAD_TOP_DP
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val TRAVEL_NOTE_LINES = 4
private const val FILMSTRIP_MIN_HEIGHT_DP: Int = 72
private const val FILMSTRIP_BASE_PAD_DP: Int = 26
private const val FILMSTRIP_TEXT_HEIGHT_DP: Int = 46
private const val FILMSTRIP_TILE_W_DP: Int = 136
private const val FILMSTRIP_ACTIVE_BORDER_DP: Int = 2
private const val FILMSTRIP_SCRIM_TOP_PAD_DP: Int = 18

internal const val TRAVEL_FG_SCENE_HEIGHT_DP: Int = 156
internal const val TRAVEL_BG_FAR_HEIGHT_DP: Int = 460
internal const val TRAVEL_BG_MID_HEIGHT_DP: Int = 540
internal const val TRAVEL_BG_FAR_DEPTH: Float = 0.28f
internal const val TRAVEL_BG_MID_DEPTH: Float = 0.58f
internal const val TRAVEL_BG_REDUCED_DEPTH: Float = 1f
internal const val TRAVEL_BG_FAR_ID_BASE: Long = 9100L
internal const val TRAVEL_BG_MID_ID_BASE: Long = 9200L

@Composable
internal fun TravelControlsSection(
    motionEnabled: Boolean,
    onJumpStart: () -> Unit,
    onJumpMid: () -> Unit,
    onJumpEnd: () -> Unit,
    onReverseStep: () -> Unit,
    onToggleMotion: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
        BasicText(text = "TIDAL ATLAS CONTROLS", style = typography.eyebrow)
        CoastalWrapRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            CoastalChip("Start", tag = "g4:start", onClick = onJumpStart)
            CoastalChip("Mid", tag = "g4:mid", onClick = onJumpMid)
            CoastalChip("End", tag = "g4:end", onClick = onJumpEnd)
            CoastalChip("Reverse", tag = "g4:reverse", onClick = onReverseStep)
            CoastalChip("Motion", selected = motionEnabled, tag = "g4:motion", onClick = onToggleMotion)
        }
    }
}

@Composable
internal fun TravelFilmstripShelf(
    notes: TravelNoteList,
    activeIndexProvider: () -> Int,
    stripState: ParchmentState,
    onSelect: (Int) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val shelfHeightDp =
        maxOf(
            FILMSTRIP_MIN_HEIGHT_DP.toFloat(),
            FILMSTRIP_BASE_PAD_DP + FILMSTRIP_TEXT_HEIGHT_DP * fontScale,
        ).dp
    LazyParchmentShelf(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(shelfHeightDp)
                .background(tokens.colors.surfaces.canvas)
                .parchmentFrameRate(stripState),
        state = stripState,
        contentPadding = PaddingValues(horizontal = tokens.spacing.md, vertical = tokens.spacing.xs),
        spacing = tokens.spacing.sm,
    ) {
        items(count = notes.size, key = { notes[it].id }) { idx ->
            TravelFilmstripTile(
                note = notes[idx],
                index = idx,
                activeIndexProvider = activeIndexProvider,
                onClick = { onSelect(idx) },
            )
        }
    }
}

@Composable
private fun TravelFilmstripTile(
    note: TravelNote,
    index: Int,
    activeIndexProvider: () -> Int,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    val active by remember(activeIndexProvider, index) { derivedStateOf { activeIndexProvider() == index } }
    val borderColor = if (active) tokens.colors.ink.accent else tokens.colors.surfaces.outline
    val borderWidth = if (active) FILMSTRIP_ACTIVE_BORDER_DP.dp else SHOWCASE_BORDER_DP.dp

    Box(
        modifier =
            Modifier
                .width((FILMSTRIP_TILE_W_DP * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp)
                .fillMaxHeight()
                .coastalTvFocusable(cornerRadius = tokens.spacing.sm)
                .clip(shapes.thumbnail)
                .background(tokens.colors.surfaces.surface)
                .border(borderWidth, borderColor, shapes.thumbnail)
                .semantics(mergeDescendants = true) { selected = active }
                .clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                },
    ) {
        CoastalArtworkCanvas(
            resId = note.artworkRes,
            framing = note.framing,
            modifier = Modifier.matchParentSize(),
        )
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.sm,
                        top = FILMSTRIP_SCRIM_TOP_PAD_DP.dp,
                        end = tokens.spacing.sm,
                        bottom = tokens.spacing.xs,
                    ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BasicText(
                text = note.place.ifEmpty { "Chapter ${note.chapterIndex + 1}" },
                style = typography.caption.copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = "Ch${note.chapterIndex + 1} · ${note.phase}",
                style = typography.monoBadge.copy(color = tokens.colors.ink.gold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun TravelAtlasNoteCard(
    note: TravelNote,
    onFocused: (() -> Unit)? = null,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val stationText = note.stationCode.ifEmpty { "FIELD NOTE  /  0${note.chapterIndex + 1}" }
    val placeText = note.place.ifEmpty { "Chapter ${note.chapterIndex + 1}" }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(ATLAS_NOTE_MARGIN_DP.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        Column(
            modifier =
                Modifier
                    .coastalTvFocusable(
                        cornerRadius = ATLAS_NOTE_CORNER_DP.dp,
                        makeFocusable = true,
                        onFocused = onFocused,
                    ).clip(shapes.atlasNote)
                    .background(tokens.colors.atlas.paper)
                    .border(
                        SHOWCASE_BORDER_DP.dp,
                        tokens.colors.atlas.ink
                            .copy(alpha = ATLAS_NOTE_BORDER_ALPHA),
                        shapes.atlasNote,
                    ).semantics(mergeDescendants = true) { testTag = "g4:note_${note.id}" }
                    .padding(
                        start = ATLAS_NOTE_PAD_START_DP.dp,
                        end = ATLAS_NOTE_PAD_END_DP.dp,
                        top = ATLAS_NOTE_PAD_TOP_DP.dp,
                        bottom = ATLAS_NOTE_PAD_BOTTOM_DP.dp,
                    ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BasicText(
                text = stationText,
                style = typography.atlasStation,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = placeText,
                style = typography.atlasPlace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = note.caption,
                maxLines = TRAVEL_NOTE_LINES,
                overflow = TextOverflow.Ellipsis,
                style = typography.atlasObservation,
                modifier = Modifier.widthIn(max = ATLAS_NOTE_MAX_OBS_W_DP.dp),
            )
        }
    }
}
