// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val CHIP_PAD_H_DP: Int = 10
private const val CHIP_PAD_V_DP: Int = 6
private const val TITLE_SP: Int = 15
private const val BODY_SP: Int = 13
private const val CAPTION_SP: Int = 12
private const val PANEL_PAD_DP: Int = 16

internal val ShowcaseTitleStyle: TextStyle =
    TextStyle(color = Color(COLOR_INK), fontSize = TITLE_SP.sp, fontWeight = FontWeight.SemiBold)

internal val ShowcaseBodyStyle: TextStyle =
    TextStyle(color = Color(COLOR_INK), fontSize = BODY_SP.sp)

internal val ShowcaseMutedStyle: TextStyle =
    TextStyle(color = Color(COLOR_MUTED), fontSize = CAPTION_SP.sp)

@Composable
internal fun ShowcaseChip(
    label: String,
    selected: Boolean = false,
    tag: String = label,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    val bg = if (selected) Color(COLOR_ACCENT) else Color(COLOR_SURFACE)
    val textColor = if (selected) Color(COLOR_SURFACE) else Color(COLOR_INK)
    val borderColor = if (selected) Color(COLOR_ACCENT) else Color(COLOR_BORDER)
    Box(
        modifier =
            Modifier
                .clip(shape)
                .background(bg)
                .border(SHOWCASE_BORDER_DP.dp, borderColor, shape)
                .semantics { testTag = tag }
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = CHIP_PAD_H_DP.dp, vertical = CHIP_PAD_V_DP.dp),
    ) {
        BasicText(
            text = label,
            style = TextStyle(color = textColor, fontSize = CAPTION_SP.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
internal fun ShowcaseScreenBar(
    active: ShowcaseScreen,
    onSelect: (ShowcaseScreen) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        for (screen in ShowcaseScreen.entries) {
            ShowcaseChip(
                label = screen.label,
                selected = screen == active,
                tag = "screen:${screen.code}",
                onClick = { onSelect(screen) },
            )
        }
    }
}

@Composable
internal fun ShowcaseEngineBar(
    active: ShowcaseEngine,
    foldPosture: ShowcaseFoldPosture,
    onSelect: (ShowcaseEngine) -> Unit,
    onCycleFold: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        for (engine in ShowcaseEngine.entries) {
            ShowcaseChip(
                label = engine.label,
                selected = engine == active,
                tag = "engine:${engine.code}",
                onClick = { onSelect(engine) },
            )
        }
        ShowcaseChip(
            label = foldPosture.label,
            selected = foldPosture != ShowcaseFoldPosture.FLAT,
            tag = "showcase:fold_toggle",
            onClick = onCycleFold,
        )
    }
}

@Composable
internal fun ShowcaseStatusBar(
    status: String,
    tag: String = "showcase:status",
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(COLOR_SURFACE_ALT))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_BORDER), shape)
                .semantics(mergeDescendants = true) { testTag = tag }
                .padding(horizontal = CHIP_PAD_H_DP.dp, vertical = CHIP_PAD_V_DP.dp),
    ) {
        BasicText(text = status, style = ShowcaseMutedStyle)
    }
}

@Composable
internal fun ShowcaseEmptyPanel(
    message: String,
    onRestore: () -> Unit,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(COLOR_SURFACE))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_BORDER), shape)
                .padding(PANEL_PAD_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        BasicText(text = "Empty fixture", style = ShowcaseTitleStyle)
        BasicText(text = message, style = ShowcaseBodyStyle)
        ShowcaseChip(label = "Load Demo Data", tag = "action:restore", onClick = onRestore)
    }
}

@Composable
internal fun ShowcaseErrorPanel(
    message: String,
    onRetry: () -> Unit,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(COLOR_ERROR_BG))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_ERROR_INK), shape)
                .padding(PANEL_PAD_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        BasicText(
            text = "Error fixture",
            style = TextStyle(color = Color(COLOR_ERROR_INK), fontSize = TITLE_SP.sp, fontWeight = FontWeight.SemiBold),
        )
        BasicText(text = message, style = ShowcaseBodyStyle)
        ShowcaseChip(label = "Retry", tag = "action:retry", onClick = onRetry)
    }
}
