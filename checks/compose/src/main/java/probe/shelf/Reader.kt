// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.shelf

import android.content.Context
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeViewContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ParallaxLayers
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.ParchmentCarouselController
import mobi.parchment.compose.ParchmentComposeRow
import mobi.parchment.compose.ParchmentGrid
import mobi.parchment.compose.ParchmentGridController
import mobi.parchment.compose.ParchmentHostController
import mobi.parchment.compose.ParchmentHostPrefetchConfig
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentJustifiedGrid
import mobi.parchment.compose.ParchmentJustifiedGridController
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.ParchmentMasonryGrid
import mobi.parchment.compose.ParchmentMasonryGridController
import mobi.parchment.compose.ParchmentNestedScroll
import mobi.parchment.compose.ParchmentParallax
import mobi.parchment.compose.ParchmentParallaxController
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.ParchmentPatternGridController
import mobi.parchment.compose.ParchmentPlaybackFocusHandle
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.ParchmentShelfController
import mobi.parchment.compose.carouselStyle
import mobi.parchment.compose.rememberCarouselStyle
import mobi.parchment.compose.rememberParchmentCarouselController
import mobi.parchment.compose.rememberParchmentGridController
import mobi.parchment.compose.rememberParchmentJustifiedGridController
import mobi.parchment.compose.rememberParchmentListController
import mobi.parchment.compose.rememberParchmentMasonryGridController
import mobi.parchment.compose.rememberParchmentParallaxController
import mobi.parchment.compose.rememberParchmentPatternGridController
import mobi.parchment.compose.rememberParchmentShelfController
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout

private const val DEFAULT_ROW_HEIGHT_DP = 120
private const val HERO_CARD_WIDTH_DP = 180
private const val HERO_CORNER_RADIUS_DP = 12
private const val MULTI_CARD_WIDTH_DP = 160
private const val MULTI_CORNER_RADIUS_DP = 8
private const val PROBE_DENSITY = 2f

@Composable
fun Reader(
    id: Long,
    adapter: Adapter,
    modifier: Modifier = Modifier,
) {
    val state: ShelfStateStore = rememberShelfStateStore()
    ParchmentShelf(id, adapter, state, modifier = modifier)
    ParchmentShelf(shelfId = id, adapter = adapter, state = rememberShelfStateStore())
    val controller: ParchmentShelfController = rememberParchmentShelfController()
    val shared: ParchmentShelfController = rememberParchmentShelfController(state)
    ParchmentShelf(id, adapter, controller, modifier = modifier, callbacks = ParchmentItemCallbacks.None)
    ParchmentShelf(shelfId = id, adapter = adapter, controller = shared)
}

@Composable
fun ListReader(
    id: Long,
    adapter: Adapter,
    modifier: Modifier = Modifier,
) {
    val state = rememberShelfStateStore()
    ParchmentList(id, adapter, state, modifier = modifier)
    ParchmentList(listId = id, adapter = adapter, state = rememberShelfStateStore())
    val controller: ParchmentListController = rememberParchmentListController()
    val shared: ParchmentListController = rememberParchmentListController(state)
    val callbacks =
        ParchmentItemCallbacks(
            onItemClick = { _, _ -> },
            onItemLongClick = { _, _ -> false },
            multiSelectEnabled = true,
            onCheckedItemsChanged = { _ -> },
        )
    ParchmentList(
        listId = id,
        adapter = adapter,
        controller = controller,
        modifier = modifier,
        callbacks = callbacks,
        nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
    )
    ParchmentList(listId = id, adapter = adapter, controller = shared, nestedScroll = ParchmentNestedScroll.DRAG)
    ParchmentList(listId = id, adapter = adapter, controller = shared, nestedScroll = ParchmentNestedScroll.NONE)
}

@Composable
fun GridReader(
    id: Long,
    adapter: Adapter,
    columns: Int,
    modifier: Modifier = Modifier,
) {
    val state = rememberShelfStateStore()
    ParchmentGrid(id, adapter, columns, state, modifier = modifier)
    ParchmentGrid(gridId = id, adapter = adapter, columns = columns, state = rememberShelfStateStore())
    val controller: ParchmentGridController = rememberParchmentGridController()
    val shared: ParchmentGridController = rememberParchmentGridController(state)
    ParchmentGrid(
        id,
        adapter,
        columns,
        controller,
        modifier = modifier,
        callbacks = ParchmentItemCallbacks.None,
        nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
    )
    ParchmentGrid(gridId = id, adapter = adapter, columns = columns, controller = shared)
}

@Composable
fun PatternGridReader(
    id: Long,
    adapter: Adapter,
    layout: SectionLayout,
    modifier: Modifier = Modifier,
) {
    val state = rememberShelfStateStore()
    ParchmentPatternGrid(id, adapter, layout, state, modifier = modifier)
    ParchmentPatternGrid(gridId = id, adapter = adapter, layout = layout, state = rememberShelfStateStore())
    val controller: ParchmentPatternGridController = rememberParchmentPatternGridController()
    val shared: ParchmentPatternGridController = rememberParchmentPatternGridController(state)
    ParchmentPatternGrid(
        id,
        adapter,
        layout,
        controller,
        modifier = modifier,
        callbacks = ParchmentItemCallbacks.None,
        nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
    )
    ParchmentPatternGrid(gridId = id, adapter = adapter, layout = layout, controller = shared)
}

@Composable
fun MasonryGridReader(
    id: Long,
    adapter: Adapter,
    columns: Int,
    modifier: Modifier = Modifier,
) {
    val state = rememberShelfStateStore()
    ParchmentMasonryGrid(id, adapter, columns, state, modifier = modifier)
    ParchmentMasonryGrid(gridId = id, adapter = adapter, columns = columns, state = rememberShelfStateStore())
    val controller: ParchmentMasonryGridController = rememberParchmentMasonryGridController()
    val shared: ParchmentMasonryGridController = rememberParchmentMasonryGridController(state)
    ParchmentMasonryGrid(
        id,
        adapter,
        columns,
        controller,
        modifier = modifier,
        callbacks = ParchmentItemCallbacks.None,
        nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
    )
    ParchmentMasonryGrid(gridId = id, adapter = adapter, columns = columns, controller = shared)
}

@Composable
fun JustifiedGridReader(
    id: Long,
    adapter: Adapter,
    targetRowHeightPx: Int,
    targetRowHeight: Dp = DEFAULT_ROW_HEIGHT_DP.dp,
    modifier: Modifier = Modifier,
) {
    val state = rememberShelfStateStore()
    ParchmentJustifiedGrid(id, adapter, targetRowHeightPx, state, modifier = modifier)
    ParchmentJustifiedGrid(
        gridId = id,
        adapter = adapter,
        targetRowHeightPx = targetRowHeightPx,
        state = rememberShelfStateStore(),
    )
    val controller: ParchmentJustifiedGridController = rememberParchmentJustifiedGridController()
    val shared: ParchmentJustifiedGridController = rememberParchmentJustifiedGridController(state)
    ParchmentJustifiedGrid(
        id,
        adapter,
        targetRowHeightPx,
        controller,
        modifier,
        ParchmentItemCallbacks.None,
        ParchmentNestedScroll.DRAG_AND_FLING,
    )
    ParchmentJustifiedGrid(id, adapter, targetRowHeight, state, modifier = modifier)
    ParchmentJustifiedGrid(
        id,
        adapter,
        targetRowHeight,
        shared,
        modifier,
        ParchmentItemCallbacks.None,
        ParchmentNestedScroll.DRAG,
    )
}

@Composable
fun CarouselReader(
    id: Long,
    adapter: Adapter,
    preferredCardWidthPx: Int,
    modifier: Modifier = Modifier,
) {
    val state = rememberShelfStateStore()
    val style = CarouselStyle(preset = Preset.MULTI_BROWSE, preferredCardWidthPx = preferredCardWidthPx)
    ParchmentCarousel(id, adapter, style, state, modifier = modifier)
    ParchmentCarousel(carouselId = id, adapter = adapter, style = style, state = rememberShelfStateStore())
    val dpStyle =
        rememberCarouselStyle(
            Preset.HERO,
            HERO_CARD_WIDTH_DP.dp,
            HERO_CORNER_RADIUS_DP.dp,
            hardwareShaderMasking = false,
        )
    val manualStyle =
        Density(PROBE_DENSITY).carouselStyle(
            Preset.MULTI_BROWSE,
            MULTI_CARD_WIDTH_DP.dp,
            MULTI_CORNER_RADIUS_DP.dp,
        )
    val controller: ParchmentCarouselController = rememberParchmentCarouselController()
    val shared: ParchmentCarouselController = rememberParchmentCarouselController(state)
    ParchmentCarousel(
        id,
        adapter,
        dpStyle,
        controller,
        modifier = modifier,
        callbacks = ParchmentItemCallbacks.None,
        nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
    )
    ParchmentCarousel(carouselId = id, adapter = adapter, style = manualStyle, controller = shared)
}

@Composable
fun ParallaxReader(
    id: Long,
    background: Adapter,
    foreground: Adapter,
    modifier: Modifier = Modifier,
) {
    val state = rememberShelfStateStore()
    val layers = ParallaxLayers(background = background, foreground = foreground)
    ParchmentParallax(id, layers, state, modifier = modifier)
    ParchmentParallax(pairId = id, layers = layers, state = rememberShelfStateStore())
    val controller: ParchmentParallaxController = rememberParchmentParallaxController()
    val shared: ParchmentParallaxController = rememberParchmentParallaxController(state)
    ParchmentParallax(id, layers, controller, modifier = modifier, callbacks = ParchmentItemCallbacks.None)
    ParchmentParallax(pairId = id, layers = layers, controller = shared)
}

suspend fun probeControllers(state: ShelfStateStore): List<ScrollCompletion.Outcome?> = ControllerProbe.probe(state)

private object ControllerProbe {
    suspend fun probe(state: ShelfStateStore): List<ScrollCompletion.Outcome?> {
        val host: ParchmentHostController = ParchmentShelfController(state)
        val list = ParchmentListController(state)
        val grid = ParchmentGridController(state)
        val pattern = ParchmentPatternGridController(state)
        val parallax = ParchmentParallaxController(state)
        val moved = exerciseDetachedCommands(host, list, grid, pattern, parallax)
        return if (verifyDetachedDefaults(host, state, grid, parallax, moved)) {
            listOf(
                host.smoothScrollToPosition(0),
                list.smoothScrollToItemId(0L, null),
                grid.smoothScrollToItemId(0L, SnapAlignment(0.0, 0.0)),
                pattern.smoothScrollToItemId(0L, null),
                parallax.smoothScrollToItemId(0L, null),
            )
        } else {
            emptyList()
        }
    }

    private fun exerciseDetachedCommands(
        host: ParchmentHostController,
        list: ParchmentListController,
        grid: ParchmentGridController,
        pattern: ParchmentPatternGridController,
        parallax: ParchmentParallaxController,
    ): Int {
        host.scrollToPosition(0)
        host.scrollToPositionWithOffset(0, 0)
        val moved = host.scrollByPixels(0)
        host.stopScroll()
        host.selectPosition(0)
        host.setItemChecked(0, false)
        host.restoreCheckedItemIds(longArrayOf())
        host.clearChoices()
        host.prefetchConfig = ParchmentHostPrefetchConfig(itemPrefetchCount = 1)
        host.prefetchConfig = ParchmentHostPrefetchConfig.Disabled
        host.prefetchConfig = null
        val playbackHandle: ParchmentPlaybackFocusHandle =
            host.observePlaybackFocus(listener = OnActivePlaybackItemListener { _, _, _, _, _ -> })
        playbackHandle.close()
        list.followTailThresholdPx = 0
        list.followTailThresholdPx = null
        list.snapAlignment = null
        list.useLogicalDirection = false
        grid.minLaneSizePx = 1
        grid.minLaneSizePx = null
        grid.spanSizeLookup = null
        grid.snapAlignment = SnapAlignment(0.0, 0.0)
        pattern.snapAlignment = null
        parallax.snapAlignment = null
        return moved
    }

    private fun verifyDetachedDefaults(
        host: ParchmentHostController,
        state: ShelfStateStore,
        grid: ParchmentGridController,
        parallax: ParchmentParallaxController,
        moved: Int,
    ): Boolean {
        val masonry = ParchmentMasonryGridController(state)
        val justified = ParchmentJustifiedGridController(state)
        val carousel = ParchmentCarouselController(state)
        val focalOffset: Long = carousel.focalOffsetForPosition(0)
        return listOf(
            !host.isAttached,
            host.viewport.itemCount >= 0,
            host.firstVisiblePosition >= -1,
            host.lastVisiblePosition >= -1,
            host.firstVisibleEdgePx == 0,
            host.scrollOffsetPx == AbstractAdapterView.UNKNOWN_SCROLL_OFFSET,
            host.itemCount >= 0,
            host.scrollState.name.isNotEmpty(),
            host.checkedItemIds.isEmpty(),
            !host.isCheckedItemRestoreRequired,
            !host.isItemChecked(0),
            moved == 0,
            grid.resolvedLaneCount >= 0,
            masonry.laneCount >= 0,
            justified.targetRowHeightPx >= 0,
            !carousel.isHardwareShaderMaskingActive,
            focalOffset == 0L,
            !parallax.isHardwareBackgroundPlaneActive,
        ).all { it }
    }
}

fun probeComposeRow(
    context: Context,
    composeViewContext: ComposeViewContext?,
    itemKey: Long,
): ParchmentComposeRow {
    val row = ParchmentComposeRow(context)
    row.setComposeViewContext(composeViewContext)
    row.bindContent(itemKey) {}
    if (row.hasComposition) {
        row.onRowReleased()
    }
    return row
}
