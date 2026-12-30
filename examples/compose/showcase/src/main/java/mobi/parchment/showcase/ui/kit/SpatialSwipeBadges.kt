// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val BADGE_GAIN: Float = 1.6f
private const val BADGE_TILT_DEG: Float = 12f
private const val BADGE_BORDER_DP: Int = 2
private const val BADGE_PAD_H_DP: Int = 12
private const val BADGE_PAD_V_DP: Int = 6
private const val BADGE_INSET_DP: Int = 16

@Composable
internal fun SpatialSwipeBadges(
    progressX: () -> Float,
    progressY: () -> Float,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalCoastalTokens.current.colors.semantic
    Box(modifier = modifier.padding(BADGE_INSET_DP.dp)) {
        SpatialSwipeBadgePill(
            label = "LIKE",
            backgroundColor = semantic.likeSurface,
            inkColor = semantic.likeInk,
            modifier =
                Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .graphicsLayer {
                        alpha = (progressX() * BADGE_GAIN).coerceIn(0f, 1f)
                        rotationZ = -BADGE_TILT_DEG
                    },
        )
        SpatialSwipeBadgePill(
            label = "NOPE",
            backgroundColor = semantic.nopeSurface,
            inkColor = semantic.nopeInk,
            modifier =
                Modifier
                    .align(AbsoluteAlignment.TopRight)
                    .graphicsLayer {
                        alpha = (-progressX() * BADGE_GAIN).coerceIn(0f, 1f)
                        rotationZ = BADGE_TILT_DEG
                    },
        )
        SpatialSwipeBadgePill(
            label = "SUPER LIKE",
            backgroundColor = semantic.superLikeSurface,
            inkColor = semantic.superLikeInk,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        alpha = (-progressY() * BADGE_GAIN).coerceIn(0f, 1f)
                    },
        )
    }
}

@Composable
private fun SpatialSwipeBadgePill(
    label: String,
    backgroundColor: Color,
    inkColor: Color,
    modifier: Modifier = Modifier,
) {
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    Box(
        modifier =
            modifier
                .clip(shapes.badge)
                .background(backgroundColor)
                .border(BADGE_BORDER_DP.dp, inkColor, shapes.badge)
                .padding(horizontal = BADGE_PAD_H_DP.dp, vertical = BADGE_PAD_V_DP.dp),
    ) {
        BasicText(
            text = label,
            style = typography.stageTitle.copy(color = inkColor),
        )
    }
}
