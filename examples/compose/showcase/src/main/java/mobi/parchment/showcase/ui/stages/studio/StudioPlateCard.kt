// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.showcase.data.CoastalPlateSpec
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.CoastalBadgePill
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val STUDIO_SCRIM_TOP_DP: Int = 36
private const val STUDIO_BADGE_ALPHA: Float = 0.85f
private const val STUDIO_MAX_NOTE_LINES: Int = 2

@Composable
internal fun StudioPlateCard(
    plate: CoastalPlateSpec,
    modifier: Modifier = Modifier,
    fadeCaptionWithMask: Boolean = false,
    artworkModifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val fadeMod = if (fadeCaptionWithMask) Modifier.maskClipFade() else Modifier

    Box(
        modifier =
            modifier
                .coastalTvFocusable(
                    cornerRadius = tokens.spacing.cardRadius,
                    makeFocusable = true,
                    scaleOnFocus = !fadeCaptionWithMask,
                ).clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .clearAndSetSemantics {
                    testTag = "custom:plate_${plate.id}"
                    contentDescription = "${plate.indexLabel}. ${plate.title}. ${plate.note}"
                },
    ) {
        CoastalArtworkCanvas(plate.artworkRes, plate.framing, Modifier.matchParentSize().then(artworkModifier))
        Layout(
            modifier = Modifier.matchParentSize(),
            content = {
                CoastalBadgePill(
                    label = plate.indexLabel,
                    background =
                        tokens.colors.surfaces.canvas
                            .copy(alpha = STUDIO_BADGE_ALPHA),
                    textColor = tokens.colors.ink.accent,
                    borderColor = tokens.colors.surfaces.outline,
                    modifier = Modifier.then(fadeMod).padding(tokens.spacing.sm),
                )
                StudioPlateCaption(plate, fadeMod)
            },
        ) { children, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
            val badge = children[0].measure(loose)
            val caption = children[1].measure(loose)
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            layout(width, height) {
                if (caption.height <= height) caption.placeRelative(0, height - caption.height)
                if (badge.height <= height && (caption.height > height || badge.height + caption.height <= height)) {
                    badge.placeRelative(0, 0)
                }
            }
        }
    }
}

@Composable
private fun StudioPlateCaption(
    plate: CoastalPlateSpec,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(tokens.colors.semantic.scrimBrush)
                .padding(tokens.spacing.md, STUDIO_SCRIM_TOP_DP.dp, tokens.spacing.md, tokens.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicText(
            text = plate.title,
            style = typography.cardTitle.copy(color = Color.White),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BasicText(
            text = plate.note,
            style = typography.caption.copy(color = tokens.colors.ink.muted),
            maxLines = STUDIO_MAX_NOTE_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
