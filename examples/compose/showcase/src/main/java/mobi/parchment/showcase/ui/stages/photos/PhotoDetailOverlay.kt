// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import mobi.parchment.showcase.data.PhotoEntry
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.CoastalChip
import mobi.parchment.showcase.ui.kit.CoastalTelemetryStatusLeaf
import mobi.parchment.showcase.ui.kit.CoastalWrapRow
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvFocusHost
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.requestFocusIfAttached
import mobi.parchment.showcase.ui.kit.tvFocusTrapGroup
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val PHOTO_DETAIL_SHEET_MAX_FRACTION: Float = 0.48f
private const val PHOTO_DETAIL_CLOSE_PAD_DP: Int = 12

@Composable
internal fun PhotoDetailOverlay(
    photo: PhotoEntry,
    backState: ParchmentBackReturnState,
    targetBounds: Rect?,
    showStatus: Boolean,
    statusProvider: () -> String,
    onBackCancel: () -> Unit,
    onBackCommit: () -> Unit,
    onClose: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val focusHost = LocalShowcaseTvFocusHost.current
    val closeFocusRequester = remember { FocusRequester() }
    var closeAttached by remember { mutableStateOf(false) }

    DisposableEffect(focusHost) {
        focusHost.pushModal()
        onDispose { focusHost.popModal() }
    }
    LaunchedEffect(closeAttached) {
        closeFocusRequester.requestFocusIfAttached(closeAttached)
    }

    Box(modifier = Modifier.fillMaxSize().tvFocusTrapGroup().semantics { testTag = "g2:detail_overlay" }) {
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .focusProperties { canFocus = false }
                    .semantics { contentDescription = "Close photo detail" }
                    .clickable(role = Role.Button, onClick = onClose),
        )
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .parchmentBackReturnTransition(backState, targetBounds)
                    .background(tokens.colors.surfaces.canvas),
        ) {
            PhotoDetailParts.DetailArtworkPane(
                photo = photo,
                closeRequester = closeFocusRequester,
                onCloseAttachChanged = { closeAttached = it },
                onClose = onClose,
                modifier = Modifier.weight(1f - PHOTO_DETAIL_SHEET_MAX_FRACTION).fillMaxWidth(),
            )
            PhotoDetailParts.DetailAtlasSheet(
                photo = photo,
                showStatus = showStatus,
                statusProvider = statusProvider,
                onBackCancel = onBackCancel,
                onBackCommit = onBackCommit,
                modifier =
                    Modifier
                        .weight(PHOTO_DETAIL_SHEET_MAX_FRACTION)
                        .fillMaxWidth()
                        .clip(shapes.sheetTop),
            )
        }
    }
}

@Immutable
private object PhotoDetailParts {
    @Composable
    fun DetailArtworkPane(
        photo: PhotoEntry,
        closeRequester: FocusRequester,
        onCloseAttachChanged: (Boolean) -> Unit,
        onClose: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        Box(modifier = modifier) {
            CoastalArtworkCanvas(
                resId = photo.artworkRes,
                framing = photo.framing,
                modifier = Modifier.matchParentSize(),
                contentDescription = photo.title,
            )
            DisposableEffect(Unit) {
                onCloseAttachChanged(true)
                onDispose { onCloseAttachChanged(false) }
            }
            CoastalChip(
                label = "Close",
                selected = false,
                tag = "g2:detail_close",
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(PHOTO_DETAIL_CLOSE_PAD_DP.dp)
                        .focusRequester(closeRequester),
                onClick = onClose,
            )
        }
    }

    @Composable
    fun DetailAtlasSheet(
        photo: PhotoEntry,
        showStatus: Boolean,
        statusProvider: () -> String,
        onBackCancel: () -> Unit,
        onBackCommit: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val isTv = LocalShowcaseTvConfig.current.isTv
        val observation = photo.note.ifEmpty { "Coastal study plate captured along the headland." }
        val returnHint =
            if (isTv) {
                "Press Back to return to gallery."
            } else {
                "Swipe back edge to scrub predictive return transition."
            }

        Column(
            modifier =
                modifier
                    .background(tokens.colors.atlas.paper)
                    .border(SHOWCASE_BORDER_DP.dp, tokens.colors.atlas.red, LocalCoastalShapes.current.sheetTop)
                    .verticalScroll(rememberScrollState())
                    .padding(tokens.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            BasicText(
                text = "COASTAL PLATE  /  #${photo.id}",
                style = typography.atlasStation,
            )
            BasicText(
                text = photo.title,
                style = typography.atlasPlace,
            )
            BasicText(
                text = observation,
                style = typography.atlasObservation,
            )
            BasicText(
                text = returnHint,
                style = typography.caption.copy(color = tokens.colors.atlas.legend),
            )
            if (showStatus) {
                CoastalTelemetryStatusLeaf(statusTag = "g2:status", statusProvider = statusProvider)
            }
            CoastalWrapRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                CoastalChip("Back Cancel", tag = "g2:back_cancel", onClick = onBackCancel)
                CoastalChip("Back Commit", selected = true, tag = "g2:back_commit", onClick = onBackCommit)
            }
        }
    }
}
