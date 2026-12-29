// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.parchmentTvFocusGroup
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseFoldPosture
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val TOP_BAR_MIN_HEIGHT_DP: Int = 52
private const val TOUCH_TARGET_MIN_DP: Int = 48
private const val CONTROLS_SHEET_MAX_FRACTION: Float = 0.68f
private const val TV_CONTROLS_DRAWER_WIDTH_DP: Int = 360
private const val TV_CONTROLS_CORNER_DP: Int = 20
private const val SHEET_SCRIM_ALPHA: Float = 0.62f
private const val CHIP_PAD_H_DP: Int = 14
private const val CHIP_PAD_V_DP: Int = 10
private const val CHIP_PILL_CORNER_DP: Int = 20
private const val BADGE_PAD_H_DP: Int = 8
private const val BADGE_PAD_V_DP: Int = 4
private const val CHEVRON_SIZE_DP: Int = 18
private const val CHEVRON_STROKE_DP: Float = 1.8f
private const val CHEVRON_START_X: Float = 0.36f
private const val CHEVRON_END_X: Float = 0.66f
private const val CHEVRON_TOP_Y: Float = 0.22f
private const val CHEVRON_MID_Y: Float = 0.50f
private const val CHEVRON_BOTTOM_Y: Float = 0.78f

internal enum class CoastalChevronDirection {
    BACK,
    FORWARD,
}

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

    StageChromeParts.ControlsFocusRestoreEffect(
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
            StageChromeParts.BackButton(onClick = callbacks.onBackToHome)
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
            StageChromeParts.ControlsToggleButton(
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
        StageChromeParts.ControlsScrim(callbacks)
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
        StageChromeParts.ControlsPanel(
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
internal fun CoastalChip(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    tag: String = label,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    val backgroundColor = if (selected) tokens.colors.ink.accent else tokens.colors.surfaces.raised
    val textColor = if (selected) tokens.colors.ink.onAccent else tokens.colors.ink.text
    val borderColor = if (selected) tokens.colors.ink.accent else tokens.colors.surfaces.outline

    Box(
        modifier =
            modifier
                .widthIn(min = TOUCH_TARGET_MIN_DP.dp)
                .heightIn(min = TOUCH_TARGET_MIN_DP.dp)
                .coastalTvFocusable(cornerRadius = CHIP_PILL_CORNER_DP.dp)
                .clip(shapes.pill)
                .background(backgroundColor)
                .border(SHOWCASE_BORDER_DP.dp, borderColor, shapes.pill)
                .semantics {
                    testTag = tag
                    this.selected = selected
                }.clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                }.padding(horizontal = CHIP_PAD_H_DP.dp, vertical = CHIP_PAD_V_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = typography.caption.copy(color = textColor),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun CoastalEmptyState(
    message: String,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Nothing to display",
    actionLabel: String = "Load Demo Data",
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(tokens.spacing.lg)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .padding(tokens.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        BasicText(text = title, style = typography.cardTitle)
        BasicText(text = message, style = typography.body)
        CoastalChip(label = actionLabel, selected = true, tag = "action:restore", onClick = onRestore)
    }
}

@Composable
internal fun CoastalErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Unable to load content",
    actionLabel: String = "Retry",
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val semantic = tokens.colors.semantic

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(tokens.spacing.lg)
                .clip(shapes.card)
                .background(semantic.errorSurface)
                .border(SHOWCASE_BORDER_DP.dp, semantic.errorInk, shapes.card)
                .padding(tokens.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        BasicText(text = title, style = typography.cardTitle.copy(color = semantic.errorInk))
        BasicText(text = message, style = typography.body)
        CoastalChip(label = actionLabel, selected = true, tag = "action:retry", onClick = onRetry)
    }
}

@Composable
internal fun CoastalChevronIcon(
    direction: CoastalChevronDirection,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pointRight = (direction == CoastalChevronDirection.FORWARD) != isRtl

    Canvas(modifier = modifier.size(CHEVRON_SIZE_DP.dp)) {
        val strokePx = CHEVRON_STROKE_DP.dp.toPx()
        val tipX = if (pointRight) size.width * CHEVRON_END_X else size.width * CHEVRON_START_X
        val baseX = if (pointRight) size.width * CHEVRON_START_X else size.width * CHEVRON_END_X
        val topY = size.height * CHEVRON_TOP_Y
        val midY = size.height * CHEVRON_MID_Y
        val bottomY = size.height * CHEVRON_BOTTOM_Y
        drawLine(tint, Offset(baseX, topY), Offset(tipX, midY), strokeWidth = strokePx, cap = StrokeCap.Round)
        drawLine(tint, Offset(tipX, midY), Offset(baseX, bottomY), strokeWidth = strokePx, cap = StrokeCap.Round)
    }
}

@Composable
internal fun CoastalBadgePill(
    label: String,
    modifier: Modifier = Modifier,
    background: Color = LocalCoastalTokens.current.colors.surfaces.raised,
    textColor: Color = LocalCoastalTokens.current.colors.ink.accent,
    borderColor: Color = LocalCoastalTokens.current.colors.surfaces.outline,
) {
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Box(
        modifier =
            modifier
                .clip(shapes.badge)
                .background(background)
                .border(SHOWCASE_BORDER_DP.dp, borderColor, shapes.badge)
                .padding(horizontal = BADGE_PAD_H_DP.dp, vertical = BADGE_PAD_V_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = typography.monoBadge.copy(color = textColor),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun CoastalTelemetryStatusLeaf(
    statusTag: String,
    statusProvider: () -> String,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val status by remember(statusProvider) { derivedStateOf { statusProvider() } }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shapes.badge)
                .background(tokens.colors.surfaces.canvas)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.badge)
                .semantics(mergeDescendants = true) { testTag = statusTag }
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
    ) {
        BasicText(
            text = status,
            style = typography.monoBadge.copy(color = tokens.colors.ink.muted),
        )
    }
}

@Immutable
private object StageChromeParts {
    @Composable
    fun ControlsFocusRestoreEffect(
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
    fun ControlsScrim(callbacks: ShowcaseStageChromeCallbacks) {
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
    fun ControlsPanel(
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
                    .tvFocusTrapGroup()
                    .padding(tokens.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        ) {
            DisposableEffect(Unit) {
                onCloseAttachChanged(true)
                onDispose { onCloseAttachChanged(false) }
            }
            SheetHeader(closeRequester = closeRequester, onClose = { callbacks.onToggleControls(false) })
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
    fun BackButton(onClick: () -> Unit) {
        val tokens = LocalCoastalTokens.current
        val shapes = LocalCoastalShapes.current
        val audio = LocalShowcaseTvAudio.current
        val view = LocalView.current
        Box(
            modifier =
                Modifier
                    .size(TOUCH_TARGET_MIN_DP.dp)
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
    fun ControlsToggleButton(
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
                    .widthIn(min = TOUCH_TARGET_MIN_DP.dp)
                    .heightIn(min = TOUCH_TARGET_MIN_DP.dp)
                    .coastalTvFocusable(cornerRadius = CHIP_PILL_CORNER_DP.dp)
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

    @Composable
    fun SheetHeader(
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
    fun EngineAndFoldSection(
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
    fun LoadStateSection(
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
}
