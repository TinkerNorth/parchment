// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.view.View
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.flow.collectLatest
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.ParchmentCarouselController
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.showcase.data.ViewRowSpecList
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.PHOTO_CAROUSEL_CARD_DP
import mobi.parchment.showcase.ui.kit.PHOTO_CAROUSEL_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.PHOTO_CAROUSEL_PARALLAX
import mobi.parchment.showcase.ui.kit.PHOTO_CORNER_DP
import mobi.parchment.showcase.ui.kit.PhotoCarouselConfig
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.widget.adapterview.CarouselIndicatorView
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ScrollState

private const val VIEW_INDICATOR_HEIGHT_DP: Int = 12
private const val VIEW_AUTOPLAY_INTERVAL_MS: Int = 4_000
private const val MAX_PAGE_OFFSET_FRACTION: Float = 0.999f

@Immutable
internal data class ViewCarouselPageState(
    val activePage: Int,
    val offsetFraction: Float,
)

@Immutable
private data class ViewIndicatorRenderState(
    val activeArgb: Int,
    val inactiveArgb: Int,
    val viewStyle: CarouselIndicatorView.Style,
    val pageCount: Int,
    val activePage: Int,
    val offsetFraction: Float,
    val circular: Boolean,
    val autoPlayEnabled: Boolean,
    val description: String,
)

@Stable
private class IndicatorViewHolder {
    var view: CarouselIndicatorView? by mutableStateOf(null)
}

@Composable
internal fun PhotoViewCarousel(
    carouselId: Long,
    rows: ViewRowSpecList,
    controller: ParchmentCarouselController,
    callbacks: ParchmentItemCallbacks,
    carousel: PhotoCarouselConfig,
) {
    val tokens = LocalCoastalTokens.current
    val density = LocalDensity.current
    val cache = LocalCoastalArtworkCache.current
    val adapter = remember(cache) { ShowcaseViewAdapter(rows, cache) }
    SideEffect { adapter.rows = rows }
    val style =
        CarouselStyle(
            preset = MaskedCarouselView.Preset.valueOf(carousel.preset.name),
            preferredCardWidthPx = with(density) { PHOTO_CAROUSEL_CARD_DP.dp.roundToPx() },
            cornerRadiusPx = with(density) { PHOTO_CORNER_DP.dp.toPx() },
            isVertical = carousel.vertical,
            isCircular = carousel.circular,
            itemMaskParallaxFactor = PHOTO_CAROUSEL_PARALLAX,
            tapToFocus = true,
            focalSnap = true,
        )
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val carouselMod =
            if (carousel.vertical) {
                Modifier.weight(1f).fillMaxWidth()
            } else {
                Modifier.fillMaxWidth().height(PHOTO_CAROUSEL_HEIGHT_DP.dp)
            }
        ParchmentCarousel(
            carouselId = carouselId,
            adapter = adapter,
            style = style,
            controller = controller,
            modifier = carouselMod,
            callbacks = callbacks,
        )
        PhotoViewCarouselIndicator(controller, rows.items.size, carousel)
    }
}

@Composable
internal fun PhotoViewCarouselIndicator(
    controller: ParchmentCarouselController,
    pageCount: Int,
    carousel: PhotoCarouselConfig,
) {
    val tokens = LocalCoastalTokens.current
    val isInspection = LocalInspectionMode.current
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = isInspection || coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val holder = remember { IndicatorViewHolder() }
    val pageState = resolveViewCarouselPageState(controller, pageCount, carousel.circular)
    val viewStyle = toViewIndicatorStyle(carousel.indicatorStyle)
    val description = if (pageCount > 0) "Page ${pageState.activePage + 1} of $pageCount" else ""
    val renderState =
        ViewIndicatorRenderState(
            activeArgb =
                tokens.colors.ink.accent
                    .toArgb(),
            inactiveArgb =
                tokens.colors.surfaces.outline
                    .toArgb(),
            viewStyle = viewStyle,
            pageCount = pageCount,
            activePage = pageState.activePage,
            offsetFraction = pageState.offsetFraction,
            circular = carousel.circular,
            autoPlayEnabled = carousel.autoPlayEnabled,
            description = description,
        )

    val active =
        carousel.autoPlayEnabled &&
            pageCount > 1 &&
            !reducedMotion &&
            LocalWindowInfo.current.isWindowFocused &&
            controller.isAttached &&
            controller.focusedPosition < 0
    LaunchedEffect(controller, active, pageCount, carousel) {
        if (active) runViewCarouselAutoPlay(controller, pageCount, holder)
        holder.view?.segmentProgress = 0f
    }

    ViewIndicatorBox(holder = holder, state = renderState)
}

internal fun toViewIndicatorStyle(style: ParchmentIndicatorStyle): CarouselIndicatorView.Style =
    when (style) {
        ParchmentIndicatorStyle.WORM -> CarouselIndicatorView.Style.WORM
        ParchmentIndicatorStyle.EXPANDING_PILL -> CarouselIndicatorView.Style.EXPANDING_PILL
        ParchmentIndicatorStyle.SCROLLING_DOTS -> CarouselIndicatorView.Style.SCROLLING_DOTS
        ParchmentIndicatorStyle.SEGMENTED_BAR -> CarouselIndicatorView.Style.SEGMENTED_BAR
    }

@Composable
private fun ViewIndicatorBox(
    holder: IndicatorViewHolder,
    state: ViewIndicatorRenderState,
) {
    val tokens = LocalCoastalTokens.current
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = tokens.spacing.xs)
                .height(VIEW_INDICATOR_HEIGHT_DP.dp),
    ) {
        AndroidView(
            factory = { context ->
                CarouselIndicatorView(context).apply {
                    activeColor = state.activeArgb
                    inactiveColor = state.inactiveArgb
                    isCircular = state.circular
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    holder.view = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { holder.view = null },
            update = { view ->
                holder.view = view
                view.activeColor = state.activeArgb
                view.inactiveColor = state.inactiveArgb
                view.style = state.viewStyle
                view.isCircular = state.circular
                view.setPageState(state.pageCount, state.activePage, state.offsetFraction)
                view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                if (!state.autoPlayEnabled) view.segmentProgress = 0f
            },
        )
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .semantics {
                        testTag = "g2:carousel_indicator"
                        if (state.description.isNotEmpty()) contentDescription = state.description
                    },
        )
    }
}

internal fun resolveViewCarouselPageState(
    controller: ParchmentCarouselController,
    pageCount: Int,
    circular: Boolean,
): ViewCarouselPageState {
    val page = controller.currentFocalPosition.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    if (pageCount < 2 || !controller.isAttached) return ViewCarouselPageState(page, 0f)
    val position = controller.scrollOffsetPx
    val focal = controller.focalOffsetForPosition(page)
    val first = if (position < focal) page - 1 else page
    return if (first < 0 || (!circular && first == pageCount - 1)) {
        ViewCarouselPageState(page, 0f)
    } else {
        interpolatePage(controller, first, page, pageCount)
    }
}

private fun interpolatePage(
    controller: ParchmentCarouselController,
    first: Int,
    page: Int,
    pageCount: Int,
): ViewCarouselPageState {
    val position = controller.scrollOffsetPx
    val start = controller.focalOffsetForPosition(first)
    val end = controller.focalOffsetForPosition((first + 1) % pageCount)
    if (end <= start) return ViewCarouselPageState(page, 0f)
    val fraction = ((position - start).toFloat() / (end - start)).coerceIn(0f, MAX_PAGE_OFFSET_FRACTION)
    return ViewCarouselPageState(first, fraction)
}

private suspend fun runViewCarouselAutoPlay(
    controller: ParchmentCarouselController,
    pageCount: Int,
    holder: IndicatorViewHolder,
) {
    snapshotFlow { controller.scrollState == ScrollState.idle }.collectLatest { idle ->
        if (!idle) {
            holder.view?.segmentProgress = 0f
            return@collectLatest
        }
        while (controller.scrollState == ScrollState.idle) {
            animate(0f, 1f, animationSpec = tween(VIEW_AUTOPLAY_INTERVAL_MS, easing = LinearEasing)) { value, _ ->
                holder.view?.segmentProgress = value
            }
            holder.view?.segmentProgress = 0f
            val next = (controller.currentFocalPosition.coerceAtLeast(0) + 1) % pageCount
            controller.smoothScrollToPosition(next)
        }
    }
}
