// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.ScrollState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private const val CHIP_PAD_H_DP: Int = 10
private const val CHIP_PAD_V_DP: Int = 6
private const val TITLE_SP: Int = 15
private const val BODY_SP: Int = 13
private const val CAPTION_SP: Int = 12
private const val PANEL_PAD_DP: Int = 16
private const val CHIP_HALF_DIVISOR: Int = 2
private const val FOLD_CHIP_KEY: String = "showcase:fold_toggle"

private data class ChipSpan(
    val leftPx: Int,
    val widthPx: Int,
)

internal val ShowcaseTitleStyle: TextStyle =
    TextStyle(color = Color(COLOR_INK), fontSize = TITLE_SP.sp, fontWeight = FontWeight.SemiBold)

internal val ShowcaseBodyStyle: TextStyle =
    TextStyle(color = Color(COLOR_INK), fontSize = BODY_SP.sp)

internal val ShowcaseMutedStyle: TextStyle =
    TextStyle(color = Color(COLOR_MUTED), fontSize = CAPTION_SP.sp)

private fun <K> Modifier.recordChipSpan(
    key: K,
    spans: MutableMap<K, ChipSpan>,
): Modifier =
    onGloballyPositioned { coords ->
        val next = ChipSpan(coords.positionInParent().x.roundToInt(), coords.size.width)
        if (spans[key] != next) {
            spans[key] = next
        }
    }

@Composable
private fun AutoScrollChipEffect(
    activeSpan: ChipSpan?,
    viewportWidthPx: Int,
    scrollState: ScrollState,
) {
    LaunchedEffect(activeSpan, viewportWidthPx, scrollState.maxValue) {
        if (activeSpan != null && viewportWidthPx > 0 && scrollState.maxValue > 0) {
            val chipCenter = activeSpan.leftPx + activeSpan.widthPx / CHIP_HALF_DIVISOR
            val target = (chipCenter - viewportWidthPx / CHIP_HALF_DIVISOR).coerceIn(0, scrollState.maxValue)
            if (target != scrollState.value) {
                scrollState.animateScrollTo(target)
            }
        }
    }
}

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
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun ShowcaseScreenBar(
    active: ShowcaseScreen,
    onSelect: (ShowcaseScreen) -> Unit,
) {
    val scrollState = rememberScrollState()
    var viewportWidth by remember { mutableIntStateOf(0) }
    val chipSpans = remember { mutableStateMapOf<ShowcaseScreen, ChipSpan>() }

    AutoScrollChipEffect(chipSpans[active], viewportWidth, scrollState)

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .onSizeChanged { viewportWidth = it.width }
                .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        for (screen in ShowcaseScreen.entries) {
            Box(modifier = Modifier.recordChipSpan(screen, chipSpans)) {
                ShowcaseChip(
                    label = screen.label,
                    selected = screen == active,
                    tag = "screen:${screen.code}",
                    onClick = { onSelect(screen) },
                )
            }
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
    val scrollState = rememberScrollState()
    var viewportWidth by remember { mutableIntStateOf(0) }
    val chipSpans = remember { mutableStateMapOf<String, ChipSpan>() }
    var focusKey by remember { mutableStateOf("engine:${active.code}") }

    LaunchedEffect(active) { focusKey = "engine:${active.code}" }
    AutoScrollChipEffect(chipSpans[focusKey], viewportWidth, scrollState)

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .onSizeChanged { viewportWidth = it.width }
                .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        for (engine in ShowcaseEngine.entries) {
            val key = "engine:${engine.code}"
            Box(modifier = Modifier.recordChipSpan(key, chipSpans)) {
                ShowcaseChip(
                    label = engine.label,
                    selected = engine == active,
                    tag = key,
                    onClick = {
                        focusKey = key
                        onSelect(engine)
                    },
                )
            }
        }
        Box(modifier = Modifier.recordChipSpan(FOLD_CHIP_KEY, chipSpans)) {
            ShowcaseChip(
                label = foldPosture.label,
                selected = foldPosture != ShowcaseFoldPosture.FLAT,
                tag = FOLD_CHIP_KEY,
                onClick = {
                    focusKey = FOLD_CHIP_KEY
                    onCycleFold()
                },
            )
        }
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
