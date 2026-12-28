// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.ParchmentCarouselController
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import mobi.parchment.widget.adapterview.CarouselIndicatorView
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollState

internal const val PHOTO_CAROUSEL_CARD_DP: Int = 210
internal const val PHOTO_CAROUSEL_HEIGHT_DP: Int = 180
internal const val PHOTO_CORNER_DP: Int = 14
internal const val PHOTO_CAROUSEL_PARALLAX: Float = 0.5f

private const val PHOTO_DETAIL_CORNER_DP: Int = 14
private const val PHOTO_SELECTED_BORDER_DP: Int = 2
private const val PHOTO_SELECTED_PILL_CORNER_DP: Int = 12
private const val PHOTO_SELECTED_PILL_PAD_H_DP: Int = 8
private const val PHOTO_SELECTED_PILL_PAD_V_DP: Int = 3
private const val PHOTO_ACCENT_BAR_HEIGHT_DP: Int = 3
private const val VIEW_INDICATOR_HEIGHT_DP: Int = 10
private const val VIEW_AUTOPLAY_INTERVAL_MS: Long = 4_000L
private const val VIEW_AUTOPLAY_RESUME_DELAY_MS: Long = 1_500L
private const val VIEW_AUTOPLAY_POLL_MS: Long = 100L
private const val NANOS_PER_MILLI: Long = 1_000_000L
private const val CENTERED_VISIBLE_SPAN: Int = 2
private const val HALF_DIVISOR: Int = 2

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

private class IndicatorViewHolder {
    var view: CarouselIndicatorView? = null
}

@OptIn(ExperimentalLayoutApi::class)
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
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
            verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_XS_DP.dp),
        ) {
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

@OptIn(ExperimentalLayoutApi::class)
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
    val surfaceMod =
        if (captionOverlay) {
            modifier.fillMaxWidth().background(Color(photo.tint))
        } else {
            val borderColor = if (selected) Color(COLOR_ACCENT) else Color(COLOR_BORDER)
            val borderWidth = if (selected) PHOTO_SELECTED_BORDER_DP.dp else SHOWCASE_BORDER_DP.dp
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(photo.tint))
                .border(borderWidth, borderColor, shape)
        }
    Box(
        modifier =
            surfaceMod
                .clickable { onSelect(photo.id) }
                .padding(SHOWCASE_GAP_SM_DP.dp),
    ) {
        if (captionOverlay) {
            PhotoCardCaptionOverlay(photo, selected, shape)
        } else {
            BasicText(text = photo.title, style = ShowcaseBodyStyle)
        }
    }
}

@Composable
private fun BoxScope.PhotoCardCaptionOverlay(
    photo: PhotoEntry,
    selected: Boolean,
    shape: RoundedCornerShape,
) {
    if (selected) {
        val pillShape = RoundedCornerShape(PHOTO_SELECTED_PILL_CORNER_DP.dp)
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .maskClipFade()
                    .clip(pillShape)
                    .background(Color(COLOR_ACCENT))
                    .padding(
                        horizontal = PHOTO_SELECTED_PILL_PAD_H_DP.dp,
                        vertical = PHOTO_SELECTED_PILL_PAD_V_DP.dp,
                    ),
        ) {
            BasicText(text = "Selected", style = ShowcaseMutedStyle.copy(color = Color(COLOR_SURFACE)))
        }
    }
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
        if (selected) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(PHOTO_ACCENT_BAR_HEIGHT_DP.dp)
                        .clip(RoundedCornerShape(PHOTO_ACCENT_BAR_HEIGHT_DP.dp))
                        .background(Color(COLOR_ACCENT)),
            )
        }
        BasicText(text = photo.title, style = ShowcaseTitleStyle)
        BasicText(text = "Ratio ${photo.aspectRatio}", style = ShowcaseMutedStyle)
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

@Composable
internal fun PhotoViewCarousel(
    carouselId: Long,
    adapter: ShowcaseViewAdapter,
    controller: ParchmentCarouselController,
    callbacks: ParchmentItemCallbacks,
    pageCount: Int,
    carousel: PhotoCarouselConfig,
) {
    val density = LocalDensity.current
    val style =
        CarouselStyle(
            preset = carousel.preset.preset,
            preferredCardWidthPx = with(density) { PHOTO_CAROUSEL_CARD_DP.dp.roundToPx() },
            cornerRadiusPx = with(density) { PHOTO_CORNER_DP.dp.toPx() },
            itemMaskParallaxFactor = PHOTO_CAROUSEL_PARALLAX,
            tapToFocus = true,
        )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ParchmentCarousel(
            carouselId = carouselId,
            adapter = adapter,
            style = style,
            controller = controller,
            modifier = Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp),
            callbacks = callbacks,
        )
        PhotoViewCarouselIndicator(controller, pageCount, carousel.preset, carousel.autoPlayEnabled)
    }
}

@Composable
internal fun PhotoViewCarouselIndicator(
    controller: ParchmentCarouselController,
    pageCount: Int,
    preset: PhotoCarouselPreset,
    autoPlayEnabled: Boolean,
) {
    val isInspection = LocalInspectionMode.current
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = isInspection || coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val holder = remember { IndicatorViewHolder() }
    val activePage = resolveViewCarouselPage(controller, pageCount, preset)
    val style =
        if (autoPlayEnabled) CarouselIndicatorView.Style.SEGMENTED_BAR else CarouselIndicatorView.Style.SCROLLING_DOTS
    val description = if (pageCount > 0) "Page ${activePage + 1} of $pageCount" else ""

    LaunchedEffect(controller, autoPlayEnabled, pageCount, preset, reducedMotion) {
        if (autoPlayEnabled && pageCount > 1 && !reducedMotion) {
            runViewCarouselAutoPlay(controller, pageCount, preset) { holder.view?.segmentProgress = it }
        } else {
            holder.view?.segmentProgress = 0f
        }
    }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = SHOWCASE_GAP_XS_DP.dp)
                .height(VIEW_INDICATOR_HEIGHT_DP.dp),
    ) {
        AndroidView(
            factory = { context ->
                CarouselIndicatorView(context).apply {
                    activeColor = COLOR_ACCENT.toInt()
                    inactiveColor = COLOR_BORDER.toInt()
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    holder.view = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { holder.view = null },
            update = { view ->
                holder.view = view
                view.style = style
                view.setPageState(pageCount, activePage, 0f)
                view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                if (!autoPlayEnabled) view.segmentProgress = 0f
            },
        )
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .semantics {
                        testTag = "g2:carousel_indicator"
                        if (description.isNotEmpty()) contentDescription = description
                    },
        )
    }
}

private fun resolveViewCarouselPage(
    controller: ParchmentCarouselController,
    pageCount: Int,
    preset: PhotoCarouselPreset,
): Int =
    if (pageCount <= 1 || controller.firstVisiblePosition < 0) {
        0
    } else {
        val first = controller.firstVisiblePosition.coerceIn(0, pageCount - 1)
        val last = controller.lastVisiblePosition.coerceIn(first, pageCount - 1)
        when {
            preset != PhotoCarouselPreset.CENTERED_HERO -> first
            first == 0 && controller.scrollOffsetPx <= 0L -> 0
            last - first >= CENTERED_VISIBLE_SPAN -> (first + last) / HALF_DIVISOR
            last == pageCount - 1 && first > 0 -> last
            else -> first
        }
    }

private suspend fun runViewCarouselAutoPlay(
    controller: ParchmentCarouselController,
    pageCount: Int,
    preset: PhotoCarouselPreset,
    onProgress: (Float) -> Unit,
) {
    val intervalNanos = VIEW_AUTOPLAY_INTERVAL_MS * NANOS_PER_MILLI
    while (true) {
        if (controller.scrollState != ScrollState.idle) {
            onProgress(0f)
            delay(VIEW_AUTOPLAY_POLL_MS)
        } else {
            val completed =
                tickViewAutoPlayInterval(intervalNanos, { controller.scrollState != ScrollState.idle }, onProgress)
            onProgress(0f)
            val next = (resolveViewCarouselPage(controller, pageCount, preset) + 1) % pageCount
            val interrupted =
                completed && controller.smoothScrollToPosition(next) == ScrollCompletion.Outcome.INTERRUPTED
            if (!completed || interrupted) {
                delay(VIEW_AUTOPLAY_RESUME_DELAY_MS)
            }
        }
    }
}

private suspend fun tickViewAutoPlayInterval(
    intervalNanos: Long,
    isPaused: () -> Boolean,
    onProgress: (Float) -> Unit,
): Boolean {
    onProgress(0f)
    var lastFrameNanos = withFrameNanos { it }
    var elapsedNanos = 0L
    while (!isPaused() && elapsedNanos < intervalNanos) {
        val frameNanos = withFrameNanos { it }
        val delta = (frameNanos - lastFrameNanos).coerceAtLeast(0L)
        lastFrameNanos = frameNanos
        elapsedNanos += delta
        onProgress((elapsedNanos.toDouble() / intervalNanos.toDouble()).toFloat().coerceIn(0f, 1f))
    }
    return !isPaused() && elapsedNanos >= intervalNanos
}
