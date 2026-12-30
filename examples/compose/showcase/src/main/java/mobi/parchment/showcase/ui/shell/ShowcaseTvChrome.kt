// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.parchmentTvFocusGroup
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvFocusHost
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeState
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

internal const val TV_RAIL_BREAKPOINT_DP: Int = 640
internal const val TV_RAIL_WIDE_WIDTH_DP: Int = 216
internal const val TV_RAIL_COMPACT_WIDTH_DP: Int = 132

private const val TV_RAIL_PAD_H_DP: Int = 8
private const val TV_RAIL_PAD_V_DP: Int = 6
private const val TV_RAIL_GAP_DP: Int = 3
private const val TV_RAIL_BRAND_MIN_H_DP: Int = 28
private const val TV_RAIL_MARK_DP: Int = 22
private const val TV_RAIL_ITEM_MIN_H_DP: Int = 30
private const val TV_RAIL_ITEM_PAD_V_DP: Int = 3
private const val TV_RAIL_ACCENT_BAR_W_DP: Int = 3
private const val TV_RAIL_ACCENT_BAR_H_DP: Int = 14
private const val TV_RAIL_ENGINE_MIN_H_DP: Int = 28
private const val TV_RAIL_ENGINE_PAD_H_DP: Int = 4
private const val TV_RAIL_DIVIDER_PAD_V_DP: Int = 1
private const val TV_HINT_BAR_HEIGHT_DP: Int = 36
private const val TV_HINT_KEY_PAD_H_DP: Int = 7
private const val TV_HINT_KEY_PAD_V_DP: Int = 2

@Immutable
internal data class TvHintSpec(
    val keyLabel: String,
    val actionLabel: String,
)

@Immutable
internal data class TvHintList(
    val items: List<TvHintSpec>,
)

private val homeTvHints: TvHintList =
    TvHintList(
        listOf(
            TvHintSpec("D-Pad", "Browse"),
            TvHintSpec("OK", "Open Stage"),
            TvHintSpec("Rail", "Switch Engine"),
        ),
    )

private val socialTvHints: TvHintList =
    TvHintList(
        listOf(
            TvHintSpec("D-Pad", "Shelves"),
            TvHintSpec("OK", "React"),
            TvHintSpec("Y / Alt", "Reorder"),
            TvHintSpec("Menu", "Controls"),
            TvHintSpec("Back", "Home"),
        ),
    )

private val photoTvHints: TvHintList =
    TvHintList(
        listOf(
            TvHintSpec("D-Pad", "Browse"),
            TvHintSpec("OK", "Detail"),
            TvHintSpec("L1/R1", "Mode"),
            TvHintSpec("CH+/-", "Preset"),
            TvHintSpec("Menu", "Controls"),
            TvHintSpec("Back", "Return"),
        ),
    )

private val publicationTvHints: TvHintList =
    TvHintList(
        listOf(
            TvHintSpec("D-Pad", "Articles"),
            TvHintSpec("L1/R1", "Chapter / 750K"),
            TvHintSpec("Right", "Scrubber"),
            TvHintSpec("Menu", "Controls"),
            TvHintSpec("Back", "Home"),
        ),
    )

private val travelTvHints: TvHintList =
    TvHintList(
        listOf(
            TvHintSpec("D-Pad", "Notes"),
            TvHintSpec("L1/R1", "Chapter"),
            TvHintSpec("Menu", "Controls"),
            TvHintSpec("Back", "Home"),
        ),
    )

private val mediaTvHints: TvHintList =
    TvHintList(
        listOf(
            TvHintSpec("D-Pad", "Clips"),
            TvHintSpec("Play/Pause", "Toggle"),
            TvHintSpec("Rew/FF", "Seek"),
            TvHintSpec("L1/R1", "Page"),
            TvHintSpec("Menu", "Controls"),
        ),
    )

private val spatialTvHints: TvHintList =
    TvHintList(
        listOf(
            TvHintSpec("D-Pad", "3D / Swipe"),
            TvHintSpec("OK", "Pin"),
            TvHintSpec("L1/R1", "Mode"),
            TvHintSpec("B", "Undo / Back"),
            TvHintSpec("Menu", "Controls"),
        ),
    )

private val studioTvHints: TvHintList =
    TvHintList(
        listOf(
            TvHintSpec("D-Pad", "Plates"),
            TvHintSpec("L1/R1", "Layout"),
            TvHintSpec("Menu", "Controls"),
            TvHintSpec("Back", "Home"),
        ),
    )

internal fun tvHintsForScreen(screen: ShowcaseScreen): TvHintList =
    when (screen) {
        ShowcaseScreen.HOME -> homeTvHints
        ShowcaseScreen.G1_SOCIAL -> socialTvHints
        ShowcaseScreen.G2_PHOTOS -> photoTvHints
        ShowcaseScreen.G3_PUBLICATION -> publicationTvHints
        ShowcaseScreen.G4_TRAVEL -> travelTvHints
        ShowcaseScreen.G5_MEDIA -> mediaTvHints
        ShowcaseScreen.SPATIAL_GALLERY -> spatialTvHints
        ShowcaseScreen.CUSTOM_STUDIO -> studioTvHints
    }

@Composable
internal fun ShowcaseTvNavigationRail(
    chrome: ShowcaseStageChromeState,
    railWidth: Dp,
    onSelectScreen: (ShowcaseScreen) -> Unit,
    onSelectEngine: (ShowcaseEngine) -> Unit,
    onToggleControls: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current

    Column(
        modifier =
            modifier
                .width(railWidth)
                .fillMaxHeight()
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics { testTag = "tv:nav_rail" }
                .parchmentTvFocusGroup()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = TV_RAIL_PAD_H_DP.dp, vertical = TV_RAIL_PAD_V_DP.dp),
        verticalArrangement = Arrangement.spacedBy(TV_RAIL_GAP_DP.dp),
    ) {
        TvRailParts.BrandHeader()
        for (destination in ShowcaseScreen.entries) {
            TvRailParts.DestinationItem(
                screen = destination,
                active = chrome.screen == destination,
                onClick = {
                    audio.playClick(view)
                    onSelectScreen(destination)
                },
            )
        }
        TvRailParts.SectionDivider()
        TvRailParts.EngineSelector(
            activeEngine = chrome.engine,
            onSelectEngine = { engine ->
                audio.playClick(view)
                onSelectEngine(engine)
            },
        )
        TvRailParts.SectionDivider()
        TvRailParts.ControlsAndSoundFooter(chrome = chrome, onToggleControls = onToggleControls)
    }
}

@Composable
internal fun ShowcaseTvHintBar(
    hints: TvHintList,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = TV_HINT_BAR_HEIGHT_DP.dp)
                .clip(shapes.badge)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.badge)
                .semantics(mergeDescendants = true) { testTag = "tv:hint_bar" }
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (hint in hints.items) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .clip(shapes.badge)
                            .background(tokens.colors.surfaces.raised)
                            .border(SHOWCASE_BORDER_DP.dp, tokens.colors.ink.accent, shapes.badge)
                            .padding(horizontal = TV_HINT_KEY_PAD_H_DP.dp, vertical = TV_HINT_KEY_PAD_V_DP.dp),
                ) {
                    BasicText(
                        text = hint.keyLabel,
                        style = typography.monoBadge.copy(color = tokens.colors.ink.gold),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                BasicText(
                    text = hint.actionLabel,
                    style = typography.caption.copy(color = tokens.colors.ink.text),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Immutable
private object TvRailParts {
    @Composable
    fun BrandHeader() {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = TV_RAIL_BRAND_MIN_H_DP.dp)
                    .padding(horizontal = tokens.spacing.xs, vertical = TV_RAIL_DIVIDER_PAD_V_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            Image(
                painter = painterResource(tokens.markDrawableRes),
                contentDescription = null,
                modifier = Modifier.size(TV_RAIL_MARK_DP.dp),
            )
            BasicText(
                text = "Parchment",
                style = typography.cardTitle,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier =
                    Modifier
                        .clip(shapes.badge)
                        .background(tokens.colors.surfaces.raised)
                        .border(SHOWCASE_BORDER_DP.dp, tokens.colors.ink.gold, shapes.badge)
                        .padding(horizontal = TV_RAIL_ENGINE_PAD_H_DP.dp, vertical = TV_RAIL_DIVIDER_PAD_V_DP.dp),
            ) {
                BasicText(
                    text = "TV",
                    style = typography.monoBadge.copy(color = tokens.colors.ink.gold),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }

    @Composable
    fun DestinationItem(
        screen: ShowcaseScreen,
        active: Boolean,
        onClick: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current
        val bg = if (active) tokens.colors.surfaces.raised else tokens.colors.surfaces.canvas
        val border = if (active) tokens.colors.ink.accent else tokens.colors.surfaces.outline
        val textColor = if (active) tokens.colors.ink.accent else tokens.colors.ink.text
        val label = if (screen == ShowcaseScreen.HOME) "Home" else screen.label

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = TV_RAIL_ITEM_MIN_H_DP.dp)
                    .coastalTvFocusable(cornerRadius = tokens.spacing.sm, trackStageRestore = false)
                    .clip(shapes.badge)
                    .background(bg)
                    .border(SHOWCASE_BORDER_DP.dp, border, shapes.badge)
                    .semantics {
                        testTag = "tv:nav_${screen.code}"
                        selected = active
                    }.clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = tokens.spacing.sm, vertical = TV_RAIL_ITEM_PAD_V_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            if (active) {
                Box(
                    modifier =
                        Modifier
                            .width(TV_RAIL_ACCENT_BAR_W_DP.dp)
                            .height(TV_RAIL_ACCENT_BAR_H_DP.dp)
                            .clip(shapes.badge)
                            .background(tokens.colors.ink.accent),
                )
            }
            BasicText(
                text = label,
                style = typography.caption.copy(color = textColor),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    fun EngineSelector(
        activeEngine: ShowcaseEngine,
        onSelectEngine: (ShowcaseEngine) -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current

        Column(verticalArrangement = Arrangement.spacedBy(TV_RAIL_GAP_DP.dp)) {
            BasicText(
                text = "ENGINE",
                style = typography.eyebrow,
                modifier = Modifier.padding(horizontal = tokens.spacing.xs),
                maxLines = 1,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
            ) {
                for (engine in ShowcaseEngine.entries) {
                    val isSelected = activeEngine == engine
                    val bg = if (isSelected) tokens.colors.ink.accent else tokens.colors.surfaces.raised
                    val ink = if (isSelected) tokens.colors.ink.onAccent else tokens.colors.ink.text
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .heightIn(min = TV_RAIL_ENGINE_MIN_H_DP.dp)
                                .coastalTvFocusable(cornerRadius = tokens.spacing.sm, trackStageRestore = false)
                                .clip(shapes.badge)
                                .background(bg)
                                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.badge)
                                .semantics {
                                    testTag = "tv:engine_${engine.code}"
                                    selected = isSelected
                                    contentDescription = "Engine ${engine.label}"
                                }.clickable(role = Role.Button) { onSelectEngine(engine) }
                                .padding(horizontal = TV_RAIL_ENGINE_PAD_H_DP.dp, vertical = TV_RAIL_ITEM_PAD_V_DP.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = compactEngineLabel(engine),
                            style = typography.monoBadge.copy(color = ink),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }

    private fun compactEngineLabel(engine: ShowcaseEngine): String =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE -> "Native"
            ShowcaseEngine.PARCHMENT_VIEW -> "View"
            ShowcaseEngine.FOUNDATION -> "Found."
        }

    @Composable
    fun ActionItem(
        label: String,
        selected: Boolean,
        tag: String,
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current
        val bg = if (selected) tokens.colors.ink.accent else tokens.colors.surfaces.raised
        val ink = if (selected) tokens.colors.ink.onAccent else tokens.colors.ink.text

        Box(
            modifier =
                modifier
                    .fillMaxWidth()
                    .heightIn(min = TV_RAIL_ITEM_MIN_H_DP.dp)
                    .coastalTvFocusable(cornerRadius = tokens.spacing.sm, trackStageRestore = false)
                    .clip(shapes.badge)
                    .background(bg)
                    .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.badge)
                    .semantics {
                        testTag = tag
                        this.selected = selected
                    }.clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = tokens.spacing.sm, vertical = TV_RAIL_ITEM_PAD_V_DP.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicText(
                text = label,
                style = typography.caption.copy(color = ink),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    fun ControlsAndSoundFooter(
        chrome: ShowcaseStageChromeState,
        onToggleControls: (Boolean) -> Unit,
    ) {
        val audio = LocalShowcaseTvAudio.current
        val focusHost = LocalShowcaseTvFocusHost.current
        val view = LocalView.current
        if (chrome.screen != ShowcaseScreen.HOME) {
            DisposableEffect(focusHost) {
                focusHost.railControlsAttached = true
                onDispose { focusHost.railControlsAttached = false }
            }
            ActionItem(
                label = if (chrome.controlsOpen) "Close Controls" else "Controls",
                selected = chrome.controlsOpen,
                tag = "stage:controls_toggle",
                modifier = Modifier.focusRequester(focusHost.railControlsRequester),
                onClick = {
                    audio.playClick(view)
                    focusHost.armControls(fromTrigger = true)
                    onToggleControls(!chrome.controlsOpen)
                },
            )
        }
        ActionItem(
            label = if (audio.enabled) "Sound: On" else "Sound: Off",
            selected = audio.enabled,
            tag = "tv:sound_toggle",
            onClick = {
                audio.toggle()
                audio.playClick(view)
            },
        )
    }

    @Composable
    fun SectionDivider() {
        val tokens = LocalCoastalTokens.current
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = TV_RAIL_DIVIDER_PAD_V_DP.dp)
                    .height(SHOWCASE_BORDER_DP.dp)
                    .background(tokens.colors.surfaces.outline),
        )
    }
}
