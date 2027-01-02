// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseFoldPosture
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val CONTROLS_SHEET_MAX_FRACTION: Float = 0.68f
private const val TV_CONTROLS_DRAWER_WIDTH_DP: Int = 360
private const val TV_CONTROLS_CORNER_DP: Int = 20
private const val SHEET_SCRIM_ALPHA: Float = 0.62f

@Composable
internal fun ShowcaseControlsSheet(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    statusTag: String,
    statusProvider: () -> String,
    controlsContent: @Composable () -> Unit,
) {
    val shapes = LocalCoastalShapes.current
    val tvConfig = LocalShowcaseTvConfig.current
    val focusHost = LocalShowcaseTvFocusHost.current
    val closeFocusRequester = remember { FocusRequester() }
    var closeAttached by remember { mutableStateOf(false) }

    DisposableEffect(focusHost) {
        focusHost.pushModal()
        onDispose { focusHost.popModal() }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        closeFocusRequester.requestFocusIfAttached(closeAttached)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val drawerShape =
            remember {
                RoundedCornerShape(topStart = TV_CONTROLS_CORNER_DP.dp, bottomStart = TV_CONTROLS_CORNER_DP.dp)
            }
        ControlsScrim(callbacks)
        val panelMod =
            if (tvConfig.isTv) {
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(TV_CONTROLS_DRAWER_WIDTH_DP.dp)
                    .fillMaxHeight()
                    .semantics { testTag = "tv:controls_drawer" }
            } else {
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val limit = (constraints.maxHeight * CONTROLS_SHEET_MAX_FRACTION).toInt()
                        val bound = maxOf(limit, constraints.minHeight)
                        val panel = measurable.measure(constraints.copy(maxHeight = bound))
                        layout(panel.width, panel.height) { panel.place(0, 0) }
                    }
            }
        ControlsPanel(
            chrome = chrome,
            callbacks = callbacks,
            statusTag = statusTag,
            statusProvider = statusProvider,
            panelShape = if (tvConfig.isTv) drawerShape else shapes.sheetTop,
            closeRequester = closeFocusRequester,
            onCloseAttachChanged = { closeAttached = it },
            modifier = panelMod,
            controlsContent = controlsContent,
        )
    }
}

@Composable
private fun ControlsScrim(callbacks: ShowcaseStageChromeCallbacks) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = SHEET_SCRIM_ALPHA))
                .focusProperties { canFocus = false }
                .semantics {
                    testTag = "controls:scrim"
                    contentDescription = "Close controls"
                }.clickable(role = Role.Button, onClickLabel = "Close controls") {
                    callbacks.onToggleControls(false)
                },
    )
}

@Composable
private fun ControlsPanel(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    statusTag: String,
    statusProvider: () -> String,
    panelShape: RoundedCornerShape,
    closeRequester: FocusRequester,
    onCloseAttachChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    controlsContent: @Composable () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val tvConfig = LocalShowcaseTvConfig.current
    Column(
        modifier =
            modifier
                .clip(panelShape)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, panelShape)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(tokens.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        DisposableEffect(Unit) {
            onCloseAttachChanged(true)
            onDispose { onCloseAttachChanged(false) }
        }
        ControlsSheetHeader(closeRequester = closeRequester, onClose = { callbacks.onToggleControls(false) })
        CoastalTelemetryStatusLeaf(statusTag = statusTag, statusProvider = statusProvider)
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = !tvConfig.isTv)
                    .semantics { testTag = "controls:sheet_scroll" }
                    .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        ) {
            EngineAndFoldSection(chrome = chrome, callbacks = callbacks)
            LoadStateSection(loadState = chrome.loadState, onSelect = callbacks.onSelectLoadState)
            controlsContent()
        }
    }
}

@Composable
private fun ControlsSheetHeader(
    closeRequester: FocusRequester,
    onClose: () -> Unit,
) {
    val typography = LocalCoastalTypography.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        BasicText(
            text = "Stage Controls",
            style = typography.cardTitle,
            modifier = Modifier.weight(1f).semantics { heading() },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        CoastalChip(
            label = "Close",
            selected = false,
            tag = "stage:controls_close",
            modifier = Modifier.focusRequester(closeRequester),
            onClick = onClose,
        )
    }
}

@Composable
private fun EngineAndFoldSection(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
        BasicText(text = "ENGINE & POSTURE", style = typography.eyebrow)
        CoastalWrapRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            for (engine in ShowcaseEngine.entries) {
                CoastalChip(
                    label = engine.label,
                    selected = chrome.engine == engine,
                    tag = "engine:${engine.code}",
                    onClick = { callbacks.onSelectEngine(engine) },
                )
            }
            CoastalChip(
                label = chrome.foldPosture.label,
                selected = chrome.foldPosture != ShowcaseFoldPosture.FLAT,
                tag = "showcase:fold_toggle",
                onClick = callbacks.onCycleFold,
            )
        }
    }
}

@Composable
private fun LoadStateSection(
    loadState: FeedLoadState,
    onSelect: (FeedLoadState) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
        BasicText(text = "LOAD STATE", style = typography.eyebrow)
        CoastalWrapRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            CoastalChip("Ready", selected = loadState == FeedLoadState.READY, tag = "load:ready") {
                onSelect(FeedLoadState.READY)
            }
            CoastalChip("Empty", selected = loadState == FeedLoadState.EMPTY, tag = "load:empty") {
                onSelect(FeedLoadState.EMPTY)
            }
            CoastalChip("Error", selected = loadState == FeedLoadState.ERROR, tag = "load:error") {
                onSelect(FeedLoadState.ERROR)
            }
        }
    }
}
