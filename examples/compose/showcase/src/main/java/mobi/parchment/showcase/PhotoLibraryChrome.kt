// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import mobi.parchment.widget.adapterview.MaskedCarouselView

private const val PHOTO_DETAIL_CORNER_DP: Int = 14

internal enum class PhotoToolbarAction {
    PREPEND,
    DROP_SELECTED,
    OPEN_DETAIL,
    BACK_CANCEL,
    BACK_COMMIT,
    ZOOM_IN,
    ZOOM_OUT,
    LASSO_DEMO,
}

internal enum class PhotoCarouselPreset(
    val preset: MaskedCarouselView.Preset,
    val label: String,
) {
    CENTERED_HERO(MaskedCarouselView.Preset.CENTERED_HERO, "Centered Hero"),
    HERO(MaskedCarouselView.Preset.HERO, "Hero"),
    MULTI_BROWSE(MaskedCarouselView.Preset.MULTI_BROWSE, "Multi-Browse"),
    UNCONTAINED(MaskedCarouselView.Preset.UNCONTAINED, "Uncontained"),
    FULL_SCREEN(MaskedCarouselView.Preset.FULL_SCREEN, "Full Screen"),
    ;

    val code: String
        get() = preset.name.lowercase()

    val testTag: String
        get() = "g2:preset_$code"
}

@Immutable
internal data class PhotoCarouselConfig(
    val preset: PhotoCarouselPreset = PhotoCarouselPreset.CENTERED_HERO,
    val autoPlayEnabled: Boolean = false,
)

@Immutable
internal data class PhotoToolbarState(
    val mode: ParchmentMorphMode,
    val carousel: PhotoCarouselConfig,
    val lassoActive: Boolean,
)

@Composable
internal fun PhotoToolbar(
    state: PhotoToolbarState,
    onModeChange: (ParchmentMorphMode) -> Unit,
    onCarouselChange: (PhotoCarouselConfig) -> Unit,
    onAction: (PhotoToolbarAction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        ) {
            ShowcaseChip("Pattern", state.mode == ParchmentMorphMode.GRID, "g2:mode_pattern") {
                onModeChange(ParchmentMorphMode.GRID)
            }
            ShowcaseChip("Masonry", state.mode == ParchmentMorphMode.MASONRY, "g2:mode_masonry") {
                onModeChange(ParchmentMorphMode.MASONRY)
            }
            ShowcaseChip("Justified", state.mode == ParchmentMorphMode.JUSTIFIED, "g2:mode_justified") {
                onModeChange(ParchmentMorphMode.JUSTIFIED)
            }
            ShowcaseChip("Carousel", state.mode == ParchmentMorphMode.CAROUSEL, "g2:mode_carousel") {
                onModeChange(ParchmentMorphMode.CAROUSEL)
            }
            ShowcaseChip("Prepend", tag = "g2:prepend") { onAction(PhotoToolbarAction.PREPEND) }
            ShowcaseChip("Drop Sel", tag = "g2:drop_sel") { onAction(PhotoToolbarAction.DROP_SELECTED) }
            ShowcaseChip("Detail", tag = "g2:detail") { onAction(PhotoToolbarAction.OPEN_DETAIL) }
            ShowcaseChip("Back Cancel", tag = "g2:back_cancel") { onAction(PhotoToolbarAction.BACK_CANCEL) }
            ShowcaseChip("Back Commit", tag = "g2:back_commit") { onAction(PhotoToolbarAction.BACK_COMMIT) }
            ShowcaseChip("Cols -", tag = "g2:zoom_in") { onAction(PhotoToolbarAction.ZOOM_IN) }
            ShowcaseChip("Cols +", tag = "g2:zoom_out") { onAction(PhotoToolbarAction.ZOOM_OUT) }
            ShowcaseChip("Lasso 3", selected = state.lassoActive, tag = "g2:lasso_demo") {
                onAction(PhotoToolbarAction.LASSO_DEMO)
            }
        }
        if (state.mode == ParchmentMorphMode.CAROUSEL) {
            PhotoCarouselToolbar(state.carousel, onCarouselChange)
        }
    }
}

@Composable
private fun PhotoCarouselToolbar(
    carousel: PhotoCarouselConfig,
    onCarouselChange: (PhotoCarouselConfig) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
    ) {
        for (option in PhotoCarouselPreset.entries) {
            ShowcaseChip(
                label = option.label,
                selected = carousel.preset == option,
                tag = option.testTag,
                onClick = { onCarouselChange(carousel.copy(preset = option)) },
            )
        }
        ShowcaseChip(
            label = if (carousel.autoPlayEnabled) "Pause" else "Auto-Play",
            selected = carousel.autoPlayEnabled,
            tag = "g2:carousel_autoplay",
            onClick = { onCarouselChange(carousel.copy(autoPlayEnabled = !carousel.autoPlayEnabled)) },
        )
    }
}

@Composable
internal fun PhotoCard(
    photo: PhotoEntry,
    selected: Boolean,
    modifier: Modifier,
    onSelect: (Long) -> Unit,
    captionOverlay: Boolean = false,
) {
    val shape = RoundedCornerShape(SHOWCASE_CORNER_DP.dp)
    val borderColor = if (selected) Color(COLOR_ACCENT) else Color(COLOR_BORDER)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(photo.tint))
                .border(SHOWCASE_BORDER_DP.dp, borderColor, shape)
                .clickable { onSelect(photo.id) }
                .padding(SHOWCASE_GAP_SM_DP.dp),
    ) {
        if (captionOverlay) {
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .maskClipFade()
                        .clip(shape)
                        .background(Color(COLOR_SURFACE))
                        .padding(SHOWCASE_GAP_SM_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            ) {
                BasicText(text = photo.title, style = ShowcaseTitleStyle)
                BasicText(text = "Ratio ${photo.aspectRatio}", style = ShowcaseMutedStyle)
            }
        } else {
            BasicText(text = photo.title, style = ShowcaseBodyStyle)
        }
    }
}

@Composable
internal fun PhotoDetailOverlay(
    photo: PhotoEntry,
    backState: ParchmentBackReturnState,
    onClose: () -> Unit,
) {
    val shape = RoundedCornerShape(PHOTO_DETAIL_CORNER_DP.dp)
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .parchmentBackReturnTransition(backState)
                .clip(shape)
                .background(Color(photo.tint))
                .border(SHOWCASE_BORDER_DP.dp, Color(COLOR_ACCENT), shape)
                .padding(SHOWCASE_GAP_MD_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        BasicText(text = "Detail: ${photo.title} (id=${photo.id})", style = ShowcaseTitleStyle)
        BasicText(
            text = "Aspect ratio ${photo.aspectRatio} • Back progress ${backState.progress}",
            style = ShowcaseBodyStyle,
        )
        ShowcaseChip(label = "Close Detail", tag = "g2:close_detail", onClick = onClose)
    }
}
