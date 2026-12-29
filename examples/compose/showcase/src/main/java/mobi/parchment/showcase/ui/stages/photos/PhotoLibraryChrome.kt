// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.showcase.data.PhotoEntry
import mobi.parchment.showcase.domain.stages.PhotoCarouselPreset
import mobi.parchment.showcase.ui.kit.CoastalArtworkCanvas
import mobi.parchment.showcase.ui.kit.CoastalBadgePill
import mobi.parchment.showcase.ui.kit.CoastalChip
import mobi.parchment.showcase.ui.kit.CoastalWrapRow
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.PHOTO_CORNER_DP
import mobi.parchment.showcase.ui.kit.PhotoCarouselConfig
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val PHOTO_SELECTED_BORDER_DP: Int = 2
private const val PHOTO_ACCENT_BAR_HEIGHT_DP: Int = 3
private const val PHOTO_SCRIM_TOP_DP: Int = 32
private const val PHOTO_CAROUSEL_SCRIM_TOP_DP: Int = 44
private const val PHOTO_MAX_CAPTION_LINES: Int = 2

internal enum class PhotoToolbarAction {
    PREPEND,
    DROP_SELECTED,
    OPEN_DETAIL,
    ZOOM_IN,
    ZOOM_OUT,
    LASSO_DEMO,
}

@Immutable
internal data class PhotoControlsState(
    val mode: ParchmentMorphMode,
    val carousel: PhotoCarouselConfig,
    val lassoActive: Boolean,
)

@Composable
internal fun PhotoModeSelectorBar(
    activeMode: ParchmentMorphMode,
    onModeChange: (ParchmentMorphMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalCoastalTokens.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoastalChip("Pattern", selected = activeMode == ParchmentMorphMode.GRID, tag = "g2:mode_pattern") {
            onModeChange(ParchmentMorphMode.GRID)
        }
        CoastalChip("Masonry", selected = activeMode == ParchmentMorphMode.MASONRY, tag = "g2:mode_masonry") {
            onModeChange(ParchmentMorphMode.MASONRY)
        }
        CoastalChip("Justified", selected = activeMode == ParchmentMorphMode.JUSTIFIED, tag = "g2:mode_justified") {
            onModeChange(ParchmentMorphMode.JUSTIFIED)
        }
        CoastalChip("Carousel", selected = activeMode == ParchmentMorphMode.CAROUSEL, tag = "g2:mode_carousel") {
            onModeChange(ParchmentMorphMode.CAROUSEL)
        }
    }
}

@Composable
internal fun PhotoControlsSection(
    state: PhotoControlsState,
    focusRegistry: PhotoFocusRegistry,
    onCarouselChange: (PhotoCarouselConfig) -> Unit,
    onAction: (PhotoToolbarAction) -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current

    val detailTrigger = remember { FocusRequester() }
    DisposableEffect(detailTrigger, focusRegistry) {
        focusRegistry.detailTrigger = detailTrigger
        onDispose { focusRegistry.detailTrigger = null }
    }

    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
            BasicText(text = "GALLERY & GRID", style = typography.eyebrow)
            CoastalWrapRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                CoastalChip("Prepend", tag = "g2:prepend") { onAction(PhotoToolbarAction.PREPEND) }
                CoastalChip("Drop Sel", tag = "g2:drop_sel") { onAction(PhotoToolbarAction.DROP_SELECTED) }
                CoastalChip("Detail", tag = "g2:detail", modifier = Modifier.focusRequester(detailTrigger)) {
                    onAction(PhotoToolbarAction.OPEN_DETAIL)
                }
                CoastalChip("Cols -", tag = "g2:zoom_in") { onAction(PhotoToolbarAction.ZOOM_IN) }
                CoastalChip("Cols +", tag = "g2:zoom_out") { onAction(PhotoToolbarAction.ZOOM_OUT) }
                CoastalChip("Lasso 3", selected = state.lassoActive, tag = "g2:lasso_demo") {
                    onAction(PhotoToolbarAction.LASSO_DEMO)
                }
            }
        }
        if (state.mode == ParchmentMorphMode.CAROUSEL) {
            PhotoChromeParts.CarouselControls(state.carousel, onCarouselChange)
        }
    }
}

@Stable
internal class PhotoFocusRegistry {
    private val attached = mutableMapOf<Long, MutableList<PhotoFocusTarget>>()
    var detailTrigger: FocusRequester? by mutableStateOf(null)

    fun attach(
        id: Long,
        target: PhotoFocusTarget,
    ) {
        attached.getOrPut(id) { mutableListOf() }.add(target)
    }

    fun detach(
        id: Long,
        target: PhotoFocusTarget,
    ) {
        val targets = attached[id] ?: return
        targets.remove(target)
        if (targets.isEmpty()) attached.remove(id)
    }

    fun tryRequestFocus(id: Long?): Boolean = attached[id]?.any { it.requester.requestFocus() } == true

    fun bounds(id: Long): Rect? = attached[id]?.lastOrNull()?.bounds
}

internal class PhotoFocusTarget {
    val requester = FocusRequester()
    var coordinates: LayoutCoordinates? by mutableStateOf(null)

    val bounds: Rect?
        get() = coordinates?.takeIf { it.isAttached }?.boundsInRoot()?.takeUnless { it.isEmpty }
}

@Composable
internal fun PhotoCard(
    photo: PhotoEntry,
    selected: Boolean,
    modifier: Modifier,
    onSelect: (Long) -> Unit,
    captionOverlay: Boolean = false,
    focusRegistry: PhotoFocusRegistry? = null,
) {
    val tokens = LocalCoastalTokens.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current
    val borderColor = if (selected) tokens.colors.ink.accent else tokens.colors.surfaces.outline
    val borderWidth = if (selected) PHOTO_SELECTED_BORDER_DP.dp else SHOWCASE_BORDER_DP.dp
    val focusChromeMod =
        with(PhotoCardFocus) {
            Modifier.photoCardFocusRequester(photo.id, focusRegistry)
        }.coastalTvFocusable(
            cornerRadius = if (captionOverlay) PHOTO_CORNER_DP.dp else tokens.spacing.cardRadius,
            scaleOnFocus = !captionOverlay,
        )
    val surfaceMod =
        if (captionOverlay) {
            modifier.fillMaxWidth().then(focusChromeMod).background(tokens.colors.surfaces.surface)
        } else {
            modifier
                .fillMaxWidth()
                .then(focusChromeMod)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(borderWidth, borderColor, shapes.card)
        }

    Box(
        modifier =
            surfaceMod
                .semantics {
                    testTag = "g2:photo_${photo.id}"
                    this.selected = selected
                }.clickable(role = Role.Button) {
                    audio.playClick(view)
                    onSelect(photo.id)
                },
    ) {
        CoastalArtworkCanvas(photo.artworkRes, photo.framing, Modifier.matchParentSize())
        with(PhotoChromeParts) {
            if (captionOverlay) CarouselCaptionOverlay(photo, selected) else GridCaptionOverlay(photo, selected)
        }
    }
}

@Immutable
private object PhotoCardFocus {
    @Composable
    fun Modifier.photoCardFocusRequester(
        photoId: Long,
        focusRegistry: PhotoFocusRegistry?,
    ): Modifier {
        if (focusRegistry == null) return this
        val target = remember(focusRegistry, photoId) { PhotoFocusTarget() }
        DisposableEffect(focusRegistry, target) {
            focusRegistry.attach(photoId, target)
            onDispose { focusRegistry.detach(photoId, target) }
        }
        return this.focusRequester(target.requester).onGloballyPositioned { coordinates ->
            target.coordinates = coordinates
        }
    }
}

@Immutable
private object PhotoChromeParts {
    @Composable
    fun CarouselControls(
        carousel: PhotoCarouselConfig,
        onCarouselChange: (PhotoCarouselConfig) -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        val indicatorLabel =
            when (carousel.indicatorStyle) {
                ParchmentIndicatorStyle.WORM -> "Indicator: Worm"
                ParchmentIndicatorStyle.EXPANDING_PILL -> "Indicator: Pill"
                ParchmentIndicatorStyle.SCROLLING_DOTS -> "Indicator: Dots"
                ParchmentIndicatorStyle.SEGMENTED_BAR -> "Indicator: Bars"
            }

        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
            BasicText(text = "CAROUSEL", style = typography.eyebrow)
            CoastalWrapRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                CoastalChip("Preset: ${carousel.preset.label}", selected = true, tag = "g2:carousel_preset") {
                    onCarouselChange(carousel.copy(preset = carousel.preset.next()))
                }
                for (option in PhotoCarouselPreset.entries) {
                    CoastalChip(option.label, selected = carousel.preset == option, tag = option.testTag) {
                        onCarouselChange(carousel.copy(preset = option))
                    }
                }
                CoastalChip(
                    label = if (carousel.vertical) "Axis: Vertical" else "Axis: Horizontal",
                    selected = carousel.vertical,
                    tag = "g2:carousel_vertical",
                    onClick = { onCarouselChange(carousel.copy(vertical = !carousel.vertical)) },
                )
                CoastalChip(
                    label = if (carousel.circular) "Wrap: Circular" else "Wrap: Finite",
                    selected = carousel.circular,
                    tag = "g2:carousel_circular",
                    onClick = { onCarouselChange(carousel.copy(circular = !carousel.circular)) },
                )
                CoastalChip(
                    label = if (carousel.autoPlayEnabled) "Pause" else "Auto-Play",
                    selected = carousel.autoPlayEnabled,
                    tag = "g2:carousel_autoplay",
                    onClick = { onCarouselChange(carousel.toggleAutoPlay()) },
                )
                CoastalChip(
                    label = indicatorLabel,
                    selected = carousel.indicatorStyle != ParchmentIndicatorStyle.SCROLLING_DOTS,
                    tag = "g2:carousel_indicator_style",
                    onClick = { onCarouselChange(carousel.cycleIndicatorStyle()) },
                )
            }
        }
    }

    @Composable
    fun BoxScope.GridCaptionOverlay(
        photo: PhotoEntry,
        selected: Boolean,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current

        if (selected) {
            CoastalBadgePill(
                label = "SELECTED",
                background = tokens.colors.ink.accent,
                textColor = tokens.colors.ink.onAccent,
                borderColor = tokens.colors.ink.accent,
                modifier = Modifier.align(Alignment.TopStart).padding(tokens.spacing.sm),
            )
        }
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.sm,
                        top = PHOTO_SCRIM_TOP_DP.dp,
                        end = tokens.spacing.sm,
                        bottom = tokens.spacing.sm,
                    ),
        ) {
            BasicText(
                text = photo.title,
                style = typography.caption.copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    fun BoxScope.CarouselCaptionOverlay(
        photo: PhotoEntry,
        selected: Boolean,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current
        if (selected) {
            CoastalBadgePill(
                label = "SELECTED",
                background = tokens.colors.ink.accent,
                textColor = tokens.colors.ink.onAccent,
                borderColor = tokens.colors.ink.accent,
                modifier = Modifier.align(Alignment.TopStart).maskClipFade().padding(tokens.spacing.md),
            )
        }
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .maskClipFade()
                    .background(tokens.colors.semantic.scrimBrush)
                    .padding(
                        start = tokens.spacing.md,
                        top = PHOTO_CAROUSEL_SCRIM_TOP_DP.dp,
                        end = tokens.spacing.md,
                        bottom = tokens.spacing.md,
                    ),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            if (selected) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(PHOTO_ACCENT_BAR_HEIGHT_DP.dp)
                            .clip(RoundedCornerShape(PHOTO_ACCENT_BAR_HEIGHT_DP.dp))
                            .background(tokens.colors.ink.accent),
                )
            }
            BasicText(
                text = photo.title,
                style = typography.cardTitle.copy(color = Color.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (photo.note.isNotEmpty()) {
                BasicText(
                    text = photo.note,
                    style = typography.caption.copy(color = tokens.colors.ink.muted),
                    maxLines = PHOTO_MAX_CAPTION_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
