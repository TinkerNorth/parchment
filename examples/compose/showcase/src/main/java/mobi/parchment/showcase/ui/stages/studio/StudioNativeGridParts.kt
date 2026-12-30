// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.studio

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import mobi.parchment.compose.lazy.LazyHorizontalParchmentPattern
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentJustifiedGrid
import mobi.parchment.compose.lazy.LazyParchmentMasonryGrid
import mobi.parchment.compose.lazy.LazyParchmentPattern
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentFrameRate
import mobi.parchment.compose.lazy.parchmentPattern
import mobi.parchment.showcase.data.CoastalPlateList
import mobi.parchment.showcase.ui.kit.STUDIO_GRID_CARD_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_JUSTIFIED_ROW_DP
import mobi.parchment.showcase.ui.kit.StudioPresentation
import mobi.parchment.showcase.ui.kit.studioCardHeight
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.viewhost.buildPhotoPattern
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition

private const val STUDIO_PATTERN_SPAN: Int = 2

@Immutable
internal object StudioNativeGridParts {
    @Composable
    fun Grid(
        state: ParchmentState,
        config: StudioPresentation,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val spacing = config.spacing
        LazyParchmentGrid(
            columns = ParchmentGridCells.Fixed(config.columns),
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            reverseLayout = config.reverseLayout,
            verticalSpacing = spacing,
            horizontalSpacing = spacing,
            flingBehavior = flingBehavior,
        ) {
            items(count = plates.size, key = { plates[it].id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { idx ->
                val height = studioCardHeight(STUDIO_GRID_CARD_HEIGHT_DP)
                StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxWidth().height(height))
            }
        }
    }

    @Composable
    fun Masonry(
        state: ParchmentState,
        config: StudioPresentation,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val spacing = config.spacing
        val ratios = remember(plates) { ItemAspectRatios { pos -> plates[pos].aspectRatio } }
        LazyParchmentMasonryGrid(
            columns = ParchmentGridCells.Fixed(config.columns),
            aspectRatios = ratios,
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            reverseLayout = config.reverseLayout,
            horizontalSpacing = spacing,
            verticalSpacing = spacing,
            flingBehavior = flingBehavior,
        ) {
            items(count = plates.size, key = { plates[it].id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { idx ->
                StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize())
            }
        }
    }

    @Composable
    fun Justified(
        state: ParchmentState,
        config: StudioPresentation,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val ratios = remember(plates) { ItemAspectRatios { pos -> plates[pos].aspectRatio } }
        LazyParchmentJustifiedGrid(
            targetRowHeight = studioCardHeight(STUDIO_JUSTIFIED_ROW_DP),
            aspectRatios = ratios,
            modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
            state = state,
            contentPadding = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            reverseLayout = config.reverseLayout,
            spacing = config.spacing,
            flingBehavior = flingBehavior,
        ) {
            items(count = plates.size, key = { plates[it].id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { idx ->
                StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize())
            }
        }
    }

    @Composable
    fun Pattern(
        state: ParchmentState,
        config: StudioPresentation,
        plates: CoastalPlateList,
        flingBehavior: FlingBehavior,
    ) {
        val tokens = LocalCoastalTokens.current
        val spacing = config.spacing
        val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)
        val verticalPattern = remember { buildPhotoPattern() }
        val horizontalPattern = remember { buildHorizontalPattern() }

        if (!config.horizontal) {
            LazyParchmentPattern(
                pattern = verticalPattern,
                modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
                state = state,
                contentPadding = pad,
                spacing = spacing,
                circular = config.circular,
                flingBehavior = flingBehavior,
            ) {
                items(
                    count = plates.size,
                    key = { plates[it].id },
                    contentType = { STUDIO_PLATE_CONTENT_TYPE },
                ) { idx ->
                    StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize())
                }
            }
        } else {
            LazyHorizontalParchmentPattern(
                pattern = horizontalPattern,
                modifier = Modifier.fillMaxSize().parchmentFrameRate(state),
                state = state,
                contentPadding = pad,
                spacing = spacing,
                circular = config.circular,
                flingBehavior = flingBehavior,
            ) {
                items(
                    count = plates.size,
                    key = { plates[it].id },
                    contentType = { STUDIO_PLATE_CONTENT_TYPE },
                ) { idx ->
                    StudioPlateCard(plate = plates[idx], modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

private fun buildHorizontalPattern(): ParchmentPattern =
    parchmentPattern(orientation = Orientation.Horizontal) {
        group(
            GridPatternItemDefinition(0, 0, STUDIO_PATTERN_SPAN, STUDIO_PATTERN_SPAN),
            GridPatternItemDefinition(0, STUDIO_PATTERN_SPAN, 1, 1),
            GridPatternItemDefinition(1, STUDIO_PATTERN_SPAN, 1, 1),
        )
    }
