// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.social

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.showcase.data.CoastalPlateSpec
import mobi.parchment.showcase.data.DEFAULT_SOCIAL_ROW_HEIGHT_DP
import mobi.parchment.showcase.data.SocialShelfSection
import mobi.parchment.showcase.data.coastalPlateForIndex
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.CoastalBadgePill
import mobi.parchment.showcase.ui.kit.CoastalChip
import mobi.parchment.showcase.ui.kit.CoastalWrapRow
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

internal const val SOCIAL_CARD_WIDTH_DP: Int = 156
internal const val SOCIAL_CARD_PHOTO_EXTRA_DP: Int = 58
internal const val SOCIAL_CARD_MAX_FONT_SCALE: Float = 2f
internal const val SOCIAL_CARD_FONT_GROWTH_DP: Int = 36

private const val SOCIAL_BASE_ID: Long = 101L
private const val SOCIAL_TOUCH_TARGET_DP: Int = 48
private const val SOCIAL_PILL_CORNER_DP: Int = 20
private const val SOCIAL_ACTION_MIN_DP: Int = 48
private const val SOCIAL_PILL_PAD_H_DP: Int = 18
private const val SOCIAL_PILL_PAD_V_DP: Int = 10
private const val SOCIAL_CARD_SCRIM_TOP_DP: Int = 28
private const val SOCIAL_CARD_MAX_LINES: Int = 2
private const val SOCIAL_TITLE_MAX_LINES: Int = 2
private const val SOCIAL_BADGE_INSET_DP: Int = 8
private const val SOCIAL_BADGE_ALPHA: Float = 0.85f

internal enum class SocialToolbarAction {
    MOVE_FOURTH_TOP,
    DELETE_FIRST,
    REACT,
    TOGGLE_EDIT,
    PREPEND_50,
    RESET,
}

@Immutable
internal class FixedCardExtentProvider(
    private val extentPx: Int,
) : ParchmentItemExtentProvider {
    override fun getItemExtent(
        position: Int,
        vertical: Boolean,
    ): Int = extentPx

    override fun getItemExtentPrefix(
        count: Int,
        vertical: Boolean,
    ): Long = count.toLong() * extentPx.toLong()
}

internal fun resolveSocialCardPlate(
    section: SocialShelfSection,
    cardIndex: Int,
): CoastalPlateSpec {
    val offset = (section.id - SOCIAL_BASE_ID).toInt()
    return coastalPlateForIndex(offset + cardIndex)
}

internal fun resolveSocialCardHeightDp(
    section: SocialShelfSection,
    fontScale: Float,
): Dp {
    val base = section.rowHeightDp.coerceAtLeast(DEFAULT_SOCIAL_ROW_HEIGHT_DP) + SOCIAL_CARD_PHOTO_EXTRA_DP
    val scaleDelta = (fontScale.coerceIn(1f, SOCIAL_CARD_MAX_FONT_SCALE) - 1f) * SOCIAL_CARD_FONT_GROWTH_DP
    return (base + scaleDelta.toInt()).dp
}

@Composable
internal fun SocialControlsSection(
    editedDraft: Boolean,
    onAction: (SocialToolbarAction) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current

    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
        BasicText(text = "SHELF ACTIONS", style = typography.eyebrow)
        CoastalWrapRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            CoastalChip("Move S4 Top", tag = "g1:move_s4") { onAction(SocialToolbarAction.MOVE_FOURTH_TOP) }
            CoastalChip("Delete First", tag = "g1:delete_first") { onAction(SocialToolbarAction.DELETE_FIRST) }
            CoastalChip("React +1", tag = "g1:react") { onAction(SocialToolbarAction.REACT) }
            CoastalChip("Toggle Edit", selected = editedDraft, tag = "g1:edit") {
                onAction(SocialToolbarAction.TOGGLE_EDIT)
            }
            CoastalChip("Prepend 50", tag = "g1:prepend_50") { onAction(SocialToolbarAction.PREPEND_50) }
            CoastalChip("Reset", tag = "g1:reset") { onAction(SocialToolbarAction.RESET) }
        }
    }
}

@Composable
internal fun SocialAtlasDraftBanner(
    topShelfTitle: String,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = SOCIAL_TOUCH_TARGET_DP.dp)
                .clip(shapes.atlasNote)
                .background(tokens.colors.atlas.paper)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.atlas.red, shapes.atlasNote)
                .semantics(mergeDescendants = true) { testTag = "g1:draft_banner" }
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        BasicText(
            text = "ATLAS DRAFT · EDIT MODE ACTIVE",
            style = typography.atlasStation,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BasicText(
            text = "Annotating $topShelfTitle — long-press shelves to reorder",
            style = typography.atlasObservation,
            maxLines = SOCIAL_TITLE_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SocialNewPostsPill(
    count: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current

    Box(
        modifier =
            modifier
                .widthIn(min = SOCIAL_TOUCH_TARGET_DP.dp)
                .heightIn(min = SOCIAL_TOUCH_TARGET_DP.dp)
                .coastalTvFocusable(cornerRadius = SOCIAL_PILL_CORNER_DP.dp)
                .clip(shapes.pill)
                .background(tokens.colors.ink.accent)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.canvas, shapes.pill)
                .semantics { testTag = "g1:jump_new" }
                .clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                }.padding(horizontal = SOCIAL_PILL_PAD_H_DP.dp, vertical = SOCIAL_PILL_PAD_V_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = "↑ $count new",
            style = typography.cardTitle.copy(color = tokens.colors.ink.onAccent),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun SocialSectionShell(
    section: SocialShelfSection,
    editedDraft: Boolean,
    modifier: Modifier = Modifier,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onReact: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Column(
        modifier =
            modifier
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .padding(tokens.spacing.md),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
    ) {
        CoastalWrapRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        ) {
            BasicText(
                text = section.title,
                style = typography.cardTitle,
                maxLines = SOCIAL_TITLE_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            if (editedDraft) {
                CoastalBadgePill(
                    label = "DRAFT",
                    background = tokens.colors.atlas.paper,
                    textColor = tokens.colors.atlas.ink,
                    borderColor = tokens.colors.atlas.red,
                )
            }
            SocialChromeParts.HeaderActions(section, canMoveUp, canMoveDown, onMoveUp, onMoveDown, onReact)
        }
        content()
    }
}

@Composable
internal fun SocialPhotoCard(
    title: String,
    indexLabel: String,
    plate: CoastalPlateSpec,
    heightDp: Dp,
    modifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    tag: String? = null,
    onFocused: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    val interactionMod =
        if (onClick != null) {
            Modifier.clickable(role = Role.Button) {
                audio.playClick(view)
                onClick()
            }
        } else {
            Modifier
        }

    Box(
        modifier =
            modifier
                .width(SOCIAL_CARD_WIDTH_DP.dp)
                .height(heightDp)
                .coastalTvFocusable(
                    cornerRadius = tokens.spacing.cardRadius,
                    makeFocusable = onClick == null,
                    onFocused = onFocused,
                ).clip(shapes.card)
                .background(tokens.colors.surfaces.raised)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .semantics(mergeDescendants = true) {
                    if (tag != null) testTag = tag
                    contentDescription = "$title, card $indexLabel"
                }.then(interactionMod),
    ) {
        CoastalArtworkCanvas(
            resId = plate.artworkRes,
            framing = plate.framing,
            modifier = Modifier.matchParentSize().then(artworkModifier),
        )
        with(SocialChromeParts) { CardBadgesAndCaption(title = title, indexLabel = indexLabel) }
    }
}

@Immutable
private object SocialChromeParts {
    @Composable
    fun HeaderActions(
        section: SocialShelfSection,
        canMoveUp: Boolean,
        canMoveDown: Boolean,
        onMoveUp: (() -> Unit)?,
        onMoveDown: (() -> Unit)?,
        onReact: (() -> Unit)?,
    ) {
        val tokens = LocalCoastalTokens.current
        val tvConfig = LocalShowcaseTvConfig.current
        val audio = LocalShowcaseTvAudio.current
        val view = LocalView.current

        if (tvConfig.isTv && canMoveUp && onMoveUp != null) {
            HeaderActionButton("↑", "Move ${section.title} up", "g1:shelf_up_${section.id}") {
                audio.playClick(view)
                onMoveUp()
            }
        }
        if (tvConfig.isTv && canMoveDown && onMoveDown != null) {
            HeaderActionButton("↓", "Move ${section.title} down", "g1:shelf_down_${section.id}") {
                audio.playClick(view)
                onMoveDown()
            }
        }
        if (tvConfig.isTv && onReact != null) {
            HeaderActionButton(
                label = "★ ${section.reactions}",
                description = "React to ${section.title}",
                tag = "g1:shelf_react_${section.id}",
                accentGold = true,
            ) {
                audio.playClick(view)
                onReact()
            }
        } else {
            CoastalBadgePill(label = "★ ${section.reactions}", textColor = tokens.colors.ink.gold)
        }
    }

    @Composable
    private fun HeaderActionButton(
        label: String,
        description: String,
        tag: String,
        accentGold: Boolean = false,
        onClick: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val shapes = LocalCoastalShapes.current
        val textColor = if (accentGold) tokens.colors.ink.gold else tokens.colors.ink.accent

        Box(
            modifier =
                Modifier
                    .widthIn(min = SOCIAL_ACTION_MIN_DP.dp)
                    .heightIn(min = SOCIAL_ACTION_MIN_DP.dp)
                    .coastalTvFocusable(cornerRadius = tokens.spacing.sm)
                    .clip(shapes.badge)
                    .background(tokens.colors.surfaces.raised)
                    .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.badge)
                    .semantics {
                        testTag = tag
                        contentDescription = description
                    }.clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = tokens.spacing.sm, vertical = tokens.spacing.xs),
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
    fun androidx.compose.foundation.layout.BoxScope.CardBadgesAndCaption(
        title: String,
        indexLabel: String,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        CoastalBadgePill(
            label = indexLabel,
            background =
                tokens.colors.surfaces.canvas
                    .copy(alpha = SOCIAL_BADGE_ALPHA),
            textColor = tokens.colors.ink.accent,
            borderColor = tokens.colors.surfaces.outline,
            modifier = Modifier.align(Alignment.TopStart).padding(SOCIAL_BADGE_INSET_DP.dp),
        )
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.sm,
                        top = SOCIAL_CARD_SCRIM_TOP_DP.dp,
                        end = tokens.spacing.sm,
                        bottom = tokens.spacing.sm,
                    ),
        ) {
            BasicText(
                text = title,
                style = typography.caption.copy(color = Color.White),
                maxLines = SOCIAL_CARD_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
