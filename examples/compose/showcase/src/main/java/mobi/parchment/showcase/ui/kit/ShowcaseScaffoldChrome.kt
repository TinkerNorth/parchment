// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.parchmentTvFocusGroup
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val TOP_BAR_MIN_HEIGHT_DP: Int = 52

@Composable
internal fun ShowcaseStageScaffold(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    statusTag: String,
    statusProvider: () -> String,
    controlsContent: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val tvConfig = LocalShowcaseTvConfig.current
    val focusHost = LocalShowcaseTvFocusHost.current
    val topControlsRequester = remember { FocusRequester() }
    var topControlsAttached by remember { mutableStateOf(false) }

    ControlsFocusRestoreEffect(
        controlsOpen = chrome.controlsOpen,
        isTv = tvConfig.isTv,
        focusHost = focusHost,
        topControlsRequester = topControlsRequester,
        topControlsAttached = { topControlsAttached },
    )
    DisposableEffect(focusHost) {
        focusHost.stageContentAttached = true
        onDispose { focusHost.stageContentAttached = false }
    }
    LaunchedEffect(chrome.screen, tvConfig.isTv) {
        if (tvConfig.isTv && !chrome.controlsOpen) {
            withFrameNanos { }
            focusHost.requestStageContentFocus()
        }
    }
    ShowcaseStageOverlay(
        layer = ShowcaseOverlay.CONTROLS,
        visible = chrome.controlsOpen && !chrome.stageOnly,
        modifier = Modifier.background(tokens.colors.surfaces.canvas),
        background = {
            Column(modifier = Modifier.fillMaxSize()) {
                if (!chrome.stageOnly && !tvConfig.isTv) {
                    DisposableEffect(Unit) {
                        topControlsAttached = true
                        onDispose { topControlsAttached = false }
                    }
                    ShowcaseStageTopBar(
                        chrome = chrome,
                        callbacks = callbacks,
                        controlsRequester = topControlsRequester,
                        onControlsTriggered = { focusHost.armControls(fromTrigger = true) },
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .focusRequester(focusHost.stageContentRequester)
                            .parchmentTvFocusGroup(),
                ) {
                    content()
                }
            }
        },
        overlay = {
            ShowcaseControlsSheet(chrome, callbacks, statusTag, statusProvider, controlsContent)
        },
    )
}

@Composable
internal fun ShowcaseStageTopBar(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    modifier: Modifier = Modifier,
    controlsRequester: FocusRequester? = null,
    onControlsTriggered: () -> Unit = {},
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(tokens.colors.surfaces.canvas),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = TOP_BAR_MIN_HEIGHT_DP.dp)
                    .padding(horizontal = tokens.spacing.xs, vertical = tokens.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            StageBackButton(onClick = callbacks.onBackToHome)
            BasicText(
                text = chrome.screen.label,
                style = typography.stageTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            CoastalBadgePill(
                label = chrome.engine.label,
                modifier = Modifier.semantics { testTag = "stage:engine_badge" },
            )
            StageControlsToggleButton(
                controlsOpen = chrome.controlsOpen,
                modifier =
                    if (controlsRequester != null) {
                        Modifier.focusRequester(controlsRequester)
                    } else {
                        Modifier
                    },
                onClick = {
                    onControlsTriggered()
                    callbacks.onToggleControls(!chrome.controlsOpen)
                },
            )
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(SHOWCASE_BORDER_DP.dp)
                    .background(tokens.colors.surfaces.outline),
        )
    }
}

@Composable
private fun ControlsFocusRestoreEffect(
    controlsOpen: Boolean,
    isTv: Boolean,
    focusHost: ShowcaseTvFocusHost,
    topControlsRequester: FocusRequester,
    topControlsAttached: () -> Boolean,
) {
    var wasControlsOpen by remember { mutableStateOf(controlsOpen) }
    LaunchedEffect(controlsOpen, isTv) {
        if (wasControlsOpen && !controlsOpen) {
            withFrameNanos { }
            val restored =
                if (focusHost.controlsOpenedFromTrigger) {
                    if (isTv) {
                        focusHost.requestRailControlsFocus()
                    } else if (topControlsAttached()) {
                        topControlsRequester.requestFocus()
                    } else {
                        false
                    }
                } else {
                    focusHost.restoreStageFocusAfterControls()
                }
            if (!restored && isTv && focusHost.controlsOpenedFromTrigger) {
                focusHost.restoreStageFocusAfterControls()
            }
            focusHost.finishControls()
        }
        wasControlsOpen = controlsOpen
    }
}

@Composable
private fun StageBackButton(onClick: () -> Unit) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    Box(
        modifier =
            Modifier
                .size(SHOWCASE_TOUCH_TARGET_MIN_DP.dp)
                .coastalTvFocusable(cornerRadius = tokens.spacing.sm)
                .clip(shapes.badge)
                .semantics {
                    testTag = "stage:back"
                    contentDescription = "Back to Home"
                }.clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                },
        contentAlignment = Alignment.Center,
    ) {
        CoastalChevronIcon(direction = CoastalChevronDirection.BACK, tint = tokens.colors.ink.accent)
    }
}

@Composable
private fun StageControlsToggleButton(
    controlsOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    val bg = if (controlsOpen) tokens.colors.ink.accent else tokens.colors.surfaces.raised
    val border = if (controlsOpen) tokens.colors.ink.accent else tokens.colors.surfaces.outline
    val textColor = if (controlsOpen) tokens.colors.ink.onAccent else tokens.colors.ink.text

    Box(
        modifier =
            modifier
                .widthIn(min = SHOWCASE_TOUCH_TARGET_MIN_DP.dp)
                .heightIn(min = SHOWCASE_TOUCH_TARGET_MIN_DP.dp)
                .coastalTvFocusable(cornerRadius = SHOWCASE_PILL_CORNER_DP.dp)
                .clip(shapes.pill)
                .background(bg)
                .border(SHOWCASE_BORDER_DP.dp, border, shapes.pill)
                .semantics {
                    testTag = "stage:controls_toggle"
                    selected = controlsOpen
                }.clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                }.padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = "Controls",
            style = typography.caption.copy(color = textColor),
            maxLines = 1,
            softWrap = false,
        )
    }
}
