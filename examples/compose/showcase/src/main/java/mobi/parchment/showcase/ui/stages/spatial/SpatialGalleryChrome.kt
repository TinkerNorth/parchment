// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.spatial

import android.widget.Button
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.data.SpatialArtifact
import mobi.parchment.showcase.domain.SpatialGalleryMode
import mobi.parchment.showcase.domain.stages.SpatialDeckCommand
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.CoastalBadgePill
import mobi.parchment.showcase.ui.kit.CoastalChip
import mobi.parchment.showcase.ui.kit.CoastalWrapRow
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvFocusHost
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.ShowcaseTvKeys
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.kit.showcaseKeyDownHandler
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val SPATIAL_HEADER_START_DP: Int = 10
private const val SPATIAL_HEADER_END_DP: Int = 4
private const val SPATIAL_HEADER_TOP_DP: Int = 4
private const val SPATIAL_SCRIM_TOP_DP: Int = 36
private const val SPATIAL_PIN_TOUCH_DP: Int = 48
private const val SPATIAL_PIN_PAD_H_DP: Int = 10
private const val SPATIAL_PIN_PAD_V_DP: Int = 5
private const val SPATIAL_MAX_LINES: Int = 2
private const val SPATIAL_HALF_DIVISOR: Int = 2

@Composable
internal fun SpatialModeStrip(
    mode: SpatialGalleryMode,
    onSelectMode: (SpatialGalleryMode) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val tvConfig = LocalShowcaseTvConfig.current
    val scrollState = rememberScrollState()
    val chipOffsets = remember { IntArray(SpatialGalleryMode.entries.size) }
    val chipWidths = remember { IntArray(SpatialGalleryMode.entries.size) }
    var viewportWidth by remember { mutableIntStateOf(0) }

    LaunchedEffect(mode, viewportWidth) {
        if (viewportWidth <= 0) return@LaunchedEffect
        val ord = mode.ordinal
        val width = chipWidths[ord]
        if (width > 0) {
            val centered = (chipOffsets[ord] + width / SPATIAL_HALF_DIVISOR - viewportWidth / SPATIAL_HALF_DIVISOR)
            scrollState.animateScrollTo(centered.coerceIn(0, scrollState.maxValue))
        }
    }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { viewportWidth = it.size.width }
                .semantics { testTag = "spatial:mode_strip" }
                .horizontalScroll(scrollState)
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(if (tvConfig.isTv) tokens.spacing.xs else tokens.spacing.sm),
    ) {
        for (candidate in SpatialGalleryMode.entries) {
            val ord = candidate.ordinal
            val label = if (tvConfig.isTv) tvModeLabel(candidate) else candidate.label
            CoastalChip(
                label = label,
                selected = candidate == mode,
                tag = candidate.testTag,
                modifier =
                    Modifier.onGloballyPositioned { coords ->
                        chipOffsets[ord] = coords.positionInParent().x.toInt()
                        chipWidths[ord] = coords.size.width
                    },
                onClick = { onSelectMode(candidate) },
            )
        }
    }
}

@Composable
internal fun SpatialDeckActionBar(
    dismissedProvider: () -> Int,
    onDeckCommand: (SpatialDeckCommand) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val dismissedCount by remember(dismissedProvider) { derivedStateOf { dismissedProvider() } }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { testTag = "spatial:deck_bar" }
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
    ) {
        CoastalChip("Nope", tag = "spatial_deck_nope") { onDeckCommand(SpatialDeckCommand.DISMISS_LEFT) }
        CoastalChip("Super", tag = "spatial_deck_super") { onDeckCommand(SpatialDeckCommand.DISMISS_UP) }
        CoastalChip("Undo ($dismissedCount)", tag = "spatial_deck_undo") { onDeckCommand(SpatialDeckCommand.UNDO) }
        CoastalChip("Like", selected = true, tag = "spatial_deck_like") {
            onDeckCommand(SpatialDeckCommand.DISMISS_RIGHT)
        }
        CoastalChip("Reset", tag = "spatial_deck_reset") { onDeckCommand(SpatialDeckCommand.RESET) }
    }
}

private fun tvModeLabel(mode: SpatialGalleryMode): String =
    when (mode) {
        SpatialGalleryMode.COVER_FLOW_3D -> "CoverFlow"
        SpatialGalleryMode.CYLINDRICAL_WHEEL -> "Cylinder"
        SpatialGalleryMode.ACCORDION -> "Accordion"
        SpatialGalleryMode.CARD_CUBE -> "Cube"
        SpatialGalleryMode.BOOK_FLIP -> "Book Flip"
        SpatialGalleryMode.HELIX_DEPTH -> "Helix"
        SpatialGalleryMode.CARD_DECK -> "Card Deck"
    }

internal class SpatialCardFocus {
    var pendingId by mutableStateOf<Long?>(null)
}

@Stable
internal class SpatialCards(
    val stage: SpatialStage,
    val focus: SpatialCardFocus,
    val onFocus: (Long) -> Unit,
)

@Immutable
internal object SpatialCardChrome {
    @Composable
    fun ControlsSheetSection(
        pinnedCount: Int,
        isDeckMode: Boolean,
        onClearPins: () -> Unit,
        onResetDeck: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
            BasicText(text = "SPATIAL FOLIO ACTIONS", style = typography.eyebrow)
            CoastalWrapRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                CoastalChip(
                    label = "Clear Pins ($pinnedCount)",
                    selected = pinnedCount > 0,
                    tag = "g6:clear_pins",
                    onClick = onClearPins,
                )
                if (isDeckMode) {
                    CoastalChip(label = "Reset Deck", tag = "g6:controls_reset_deck", onClick = onResetDeck)
                }
            }
        }
    }

    @Composable
    fun EmptyDeck(
        totalCount: Int,
        onReset: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm, Alignment.CenterVertically),
        ) {
            BasicText(text = "All $totalCount cards reviewed", style = typography.cardTitle)
            CoastalChip(label = "Reset Deck", selected = true, tag = "spatial_deck_empty_reset", onClick = onReset)
        }
    }

    @Composable
    fun ArtifactCard(
        artifact: SpatialArtifact,
        cards: SpatialCards,
        modifier: Modifier = Modifier,
        showCaption: Boolean = true,
    ) {
        val isPinned = artifact.id in cards.stage.ui.pinnedIds
        val onTogglePin = { cards.stage.ui.togglePin(artifact.id) }
        val tokens = LocalCoastalTokens.current
        val shapes = LocalCoastalShapes.current
        val audio = LocalShowcaseTvAudio.current
        val view = LocalView.current
        val accentColor = Color(artifact.accent)
        val borderColor = if (isPinned) accentColor else tokens.colors.surfaces.outline
        val requester = remember { FocusRequester() }
        val host = LocalShowcaseTvFocusHost.current
        val pending = cards.focus.pendingId == artifact.id
        LaunchedEffect(pending, showCaption) {
            if (!pending || !showCaption || host.isModalActive) return@LaunchedEffect
            if (requester.requestFocus()) {
                cards.focus.pendingId = null
            }
        }

        Box(
            modifier =
                modifier
                    .focusRequester(requester)
                    .coastalTvFocusable(
                        cornerRadius = tokens.spacing.cardRadius,
                        makeFocusable = showCaption,
                        onFocused = { cards.onFocus(artifact.id) },
                        scaleOnFocus = false,
                    ).clip(shapes.card)
                    .background(tokens.colors.surfaces.surface)
                    .border(SHOWCASE_BORDER_DP.dp, borderColor, shapes.card)
                    .semantics { testTag = "spatial_card_${artifact.id}" }
                    .showcaseKeyDownHandler { key ->
                        val confirm = ShowcaseTvKeys.isConfirmKey(key)
                        if (confirm) {
                            audio.playClick(view)
                            onTogglePin()
                        }
                        confirm
                    },
        ) {
            CoastalArtworkCanvas(artifact.artworkRes, artifact.framing, Modifier.matchParentSize())
            if (showCaption) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    CardHeader(artifact, accentColor, isPinned, onTogglePin, Modifier.fillMaxWidth())
                    CardCaption(artifact, Modifier.fillMaxWidth())
                }
            }
        }
    }

    @Composable
    private fun CardCaption(
        artifact: SpatialArtifact,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        Column(
            modifier =
                modifier
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.md,
                        top = SPATIAL_SCRIM_TOP_DP.dp,
                        end = tokens.spacing.md,
                        bottom = tokens.spacing.md,
                    ),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            BasicText(
                text = artifact.title,
                style = typography.cardTitle.copy(color = Color.White),
                maxLines = SPATIAL_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = artifact.subtitle,
                style = typography.caption,
                maxLines = SPATIAL_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    private fun CardHeader(
        artifact: SpatialArtifact,
        accentColor: Color,
        isPinned: Boolean,
        onTogglePin: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val tokens = LocalCoastalTokens.current
        Row(
            modifier =
                modifier.padding(
                    start = SPATIAL_HEADER_START_DP.dp,
                    top = SPATIAL_HEADER_TOP_DP.dp,
                    end = SPATIAL_HEADER_END_DP.dp,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoastalBadgePill(
                label = artifact.badge,
                modifier = Modifier.weight(1f, fill = false),
                background = tokens.colors.atlas.legend,
                textColor = Color.White,
                borderColor = accentColor,
            )
            PinButton(
                artifact = artifact,
                accentColor = accentColor,
                isPinned = isPinned,
                onTogglePin = onTogglePin,
            )
        }
    }

    @Composable
    private fun PinButton(
        artifact: SpatialArtifact,
        accentColor: Color,
        isPinned: Boolean,
        onTogglePin: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current
        val tvConfig = LocalShowcaseTvConfig.current
        val audio = LocalShowcaseTvAudio.current
        val view = LocalView.current
        val pinBg = if (isPinned) accentColor else tokens.colors.atlas.legend
        val pinInk = if (isPinned) tokens.colors.ink.onAccent else Color.White
        val pinLabel = if (isPinned) "★ Pinned" else "★ Pin"
        val pinDescription = if (isPinned) "Pinned ${artifact.title}" else "Pin ${artifact.title}"

        Box(
            modifier =
                Modifier
                    .widthIn(min = SPATIAL_PIN_TOUCH_DP.dp)
                    .heightIn(min = SPATIAL_PIN_TOUCH_DP.dp)
                    .coastalTvFocusable(scaleOnFocus = false)
                    .focusProperties { canFocus = !tvConfig.isTv }
                    .semantics(mergeDescendants = true) {
                        testTag = "spatial_card_star_${artifact.id}"
                        contentDescription = pinDescription
                    }.clickable(role = Role.Button) {
                        audio.playClick(view)
                        onTogglePin()
                    },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .clip(shapes.pill)
                        .background(pinBg)
                        .border(SHOWCASE_BORDER_DP.dp, accentColor, shapes.pill)
                        .padding(horizontal = SPATIAL_PIN_PAD_H_DP.dp, vertical = SPATIAL_PIN_PAD_V_DP.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = pinLabel,
                    style = typography.monoBadge.copy(color = pinInk),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
