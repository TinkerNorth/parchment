// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

internal const val SHOWCASE_TOUCH_TARGET_MIN_DP: Int = 48
internal const val SHOWCASE_PILL_CORNER_DP: Int = 20

private const val CHIP_PAD_H_DP: Int = 14
private const val CHIP_PAD_V_DP: Int = 10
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
                .widthIn(min = SHOWCASE_TOUCH_TARGET_MIN_DP.dp)
                .heightIn(min = SHOWCASE_TOUCH_TARGET_MIN_DP.dp)
                .coastalTvFocusable(cornerRadius = SHOWCASE_PILL_CORNER_DP.dp)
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
