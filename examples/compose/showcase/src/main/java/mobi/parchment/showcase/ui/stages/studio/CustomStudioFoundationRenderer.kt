// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.data.CoastalPlateList
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.ui.kit.STUDIO_GRID_CARD_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_LIST_CARD_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_SHELF_CARD_HEIGHT_DP
import mobi.parchment.showcase.ui.kit.STUDIO_SHELF_CARD_WIDTH_DP
import mobi.parchment.showcase.ui.kit.StudioPresentation
import mobi.parchment.showcase.ui.kit.studioCardHeight
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens

internal const val STUDIO_DIVIDER_STROKE_DP: Float = 1f
internal const val STUDIO_PLATE_CONTENT_TYPE: String = "studio_plate"

@Composable
internal fun StudioFoundationStage(
    config: StudioPresentation,
    plates: CoastalPlateList,
) {
    val tokens = LocalCoastalTokens.current
    val pad = PaddingValues(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm)
    val isHorizontal = config.horizontal

    when {
        config.layout == CustomStudioLayout.MASONRY -> StudioFoundationParts.Masonry(config, plates, pad)
        config.layout == CustomStudioLayout.GRID ||
            config.layout == CustomStudioLayout.PATTERN ||
            config.layout == CustomStudioLayout.JUSTIFIED -> StudioFoundationParts.Grid(config, plates, pad)
        isHorizontal -> StudioFoundationParts.HorizontalRow(config, plates, pad)
        else -> StudioFoundationParts.VerticalColumn(config, plates, pad)
    }
}

@Immutable
private object StudioFoundationParts {
    @Composable
    fun Masonry(
        config: StudioPresentation,
        plates: CoastalPlateList,
        pad: PaddingValues,
    ) {
        val spacing = config.spacing
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(config.columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = pad,
            reverseLayout = config.reverseLayout,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalItemSpacing = spacing,
        ) {
            items(items = plates.items, key = { it.id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { plate ->
                StudioPlateCard(plate = plate, modifier = Modifier.aspectRatio(plate.aspectRatio))
            }
        }
    }

    @Composable
    fun Grid(
        config: StudioPresentation,
        plates: CoastalPlateList,
        pad: PaddingValues,
    ) {
        val spacing = config.spacing
        LazyVerticalGrid(
            columns = GridCells.Fixed(config.columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = pad,
            reverseLayout = config.reverseLayout,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            items(items = plates.items, key = { it.id }, contentType = { STUDIO_PLATE_CONTENT_TYPE }) { plate ->
                val height = studioCardHeight(STUDIO_GRID_CARD_HEIGHT_DP)
                StudioPlateCard(plate = plate, modifier = Modifier.fillMaxWidth().height(height))
            }
        }
    }

    @Composable
    fun HorizontalRow(
        config: StudioPresentation,
        plates: CoastalPlateList,
        pad: PaddingValues,
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().height(studioCardHeight(STUDIO_SHELF_CARD_HEIGHT_DP)),
                contentPadding = pad,
                reverseLayout = config.reverseLayout,
                horizontalArrangement = Arrangement.spacedBy(config.spacing),
            ) {
                itemsIndexed(
                    items = plates.items,
                    key = { _, plate -> plate.id },
                    contentType = { _, _ -> STUDIO_PLATE_CONTENT_TYPE },
                ) { _, plate ->
                    val cardMod =
                        Modifier
                            .width(STUDIO_SHELF_CARD_WIDTH_DP.dp)
                            .height(studioCardHeight(STUDIO_SHELF_CARD_HEIGHT_DP))
                    StudioPlateCard(plate = plate, modifier = cardMod)
                }
            }
        }
    }

    @Composable
    fun VerticalColumn(
        config: StudioPresentation,
        plates: CoastalPlateList,
        pad: PaddingValues,
    ) {
        val tokens = LocalCoastalTokens.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = pad,
            reverseLayout = config.reverseLayout,
            verticalArrangement = Arrangement.spacedBy(config.spacing),
        ) {
            itemsIndexed(
                items = plates.items,
                key = { _, plate -> plate.id },
                contentType = { _, _ -> STUDIO_PLATE_CONTENT_TYPE },
            ) { idx, plate ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    StudioPlateCard(
                        plate = plate,
                        modifier = Modifier.fillMaxWidth().height(studioCardHeight(STUDIO_LIST_CARD_HEIGHT_DP)),
                    )
                    if (config.showDividers && idx < plates.size - 1) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = tokens.spacing.xs)
                                    .height(STUDIO_DIVIDER_STROKE_DP.dp)
                                    .background(tokens.colors.surfaces.outline),
                        )
                    }
                }
            }
        }
    }
}
