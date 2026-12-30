// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentTvFocusGroup

private const val FOCUS_STROKE_DP = 8
private const val SHELF_WIDTH_DP = 200
internal val tvPivot = ParchmentPivotBringIntoViewSpec()

@Composable
internal fun Tv(scene: Scene) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides tvPivot) {
        val group = Modifier.fillMaxSize().parchmentTvFocusGroup().parchmentFrameRate(scene.state)
        val tile = Modifier.fillMaxWidth().height(ROW_HEIGHT_DP.dp)
        when (scene.trial.arm) {
            "list" ->
                LazyParchmentList(modifier = group, state = scene.state, spacing = LIST_GAP_DP.dp) {
                    snapshot(scene.data) { index -> Tile(scene, index, tile.tvItem(scene, index)) }
                }
            "grid" ->
                LazyParchmentGrid(
                    columns = ParchmentGridCells.Fixed(COLUMN_COUNT),
                    modifier = group,
                    state = scene.state,
                    verticalSpacing = GRID_GAP_DP.dp,
                    horizontalSpacing = GRID_GAP_DP.dp,
                ) { snapshot(scene.data) { index -> Tile(scene, index, tile.tvItem(scene, index)) } }
            "carousel" -> Carousel(scene, group)
            "shelves" -> Shelves(scene, group)
        }
    }
}

@Composable
private fun Shelves(
    scene: Scene,
    modifier: Modifier,
) {
    LazyParchmentList(modifier = modifier, state = scene.state, spacing = LIST_GAP_DP.dp) {
        items(SHELF_COUNT) { shelf ->
            val row = scene.shelves[shelf]
            LazyParchmentShelf(
                state = row,
                spacing = LIST_GAP_DP.dp,
                modifier = Modifier.fillMaxWidth().height(ROW_HEIGHT_DP.dp).parchmentFrameRate(row),
            ) {
                items(SHELF_ITEMS) { index ->
                    val card = Modifier.width(SHELF_WIDTH_DP.dp).height(ROW_HEIGHT_DP.dp)
                    Tile(scene, index, card.tvItem(scene, index, shelf))
                }
            }
        }
    }
}

@Composable
internal fun Modifier.tvItem(
    scene: Scene,
    index: Int,
    shelf: Int = 0,
): Modifier {
    var selected by remember { mutableStateOf(false) }
    val target = if (index == 0 && shelf == 0) focusRequester(scene.initialFocus) else this
    return target
        .layout { measurable, constraints ->
            scene.measures++
            val child = measurable.measure(constraints)
            layout(child.width, child.height) { child.place(0, 0) }
        }.onFocusChanged {
            selected = it.isFocused
            if (selected) {
                scene.focusedIndex = index
                scene.focusedShelf = shelf
            } else if (scene.focusedIndex == index && scene.focusedShelf == shelf) {
                scene.focusedIndex = -1
            }
        }.focusable()
        .drawWithContent {
            drawContent()
            if (selected) {
                drawRect(Color.White, style = Stroke(FOCUS_STROKE_DP.dp.toPx()))
            }
        }
}
